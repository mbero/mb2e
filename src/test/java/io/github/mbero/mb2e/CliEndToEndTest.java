package io.github.mbero.mb2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the CLI as a separate Java process, as a user does, against a temporary vault, the packaged
 * site template and a temporary git working copy of a Pages repository.
 * <p>The process gets only the environment of this test, so local settings of the machine never leak in.
 */
class CliEndToEndTest {

    private static final Path TEMPLATE = Path.of("src/main/resources/template/mbs-blog").toAbsolutePath();
    private static final byte[] IMAGE = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};

    private record Run(int exit, String out, String err) {
    }

    @TempDir
    Path root;

    private Path vault;
    private Path target;

    @BeforeEach
    void createVaultAndTarget() throws Exception {
        vault = Files.createDirectories(root.resolve("vault"));
        write(vault.resolve("about.md"), "---\ntitle: About me\ntags: [blog-ready]\n---\nHello.\n");
        write(vault.resolve("java/streams.md"), "---\ntitle: Streams\ntags:\n  - blog-ready\n---\n"
                + "# Streams\n\nSee [[about]] and ![[diagram.png]].\n");
        write(vault.resolve("private/diary.md"), "---\ntitle: Diary\ntags: [personal]\n---\nSecret entry.\n");
        Files.write(vault.resolve("java/diagram.png"), IMAGE);
        target = Files.createDirectories(root.resolve("owner.github.io"));
        git(target, "init", "-q", "-b", "main");
        git(target, "remote", "add", "origin", "https://github.com/owner/owner.github.io.git");
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static String git(Path directory, String... args) throws Exception {
        List<String> command = Stream.concat(Stream.of("git"), Stream.of(args)).toList();
        Process process = new ProcessBuilder(command).directory(directory.toFile()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        return output;
    }

    /** Starts {@code java Mb2eApplication <args>} in the temporary root with a paths file there. */
    private Run mb2e(String... args) throws Exception {
        write(root.resolve("application_local_paths.yaml"), "mb2e:\n  vault:\n    path: \"" + vault + "\"\n"
                + "  template:\n    path: \"" + TEMPLATE + "\"\n  target:\n    path: \"" + target + "\"\n");
        List<String> command = Stream.concat(Stream.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-cp", System.getProperty("java.class.path"), Mb2eApplication.class.getName()), Stream.of(args)).toList();
        ProcessBuilder builder = new ProcessBuilder(command).directory(root.toFile());
        builder.environment().keySet().removeIf(name -> name.startsWith("MB2E_") || name.startsWith("SPRING_"));
        Path out = root.resolve("stdout.txt");
        Path err = root.resolve("stderr.txt");
        Process process = builder.redirectOutput(out.toFile()).redirectError(err.toFile()).start();
        assertThat(process.waitFor(120, TimeUnit.SECONDS)).as("mb2e finished").isTrue();
        Run run = new Run(process.exitValue(), Files.readString(out), Files.readString(err));
        Files.delete(out);
        Files.delete(err);
        return run;
    }

    /** Every file below the folder, except the git metadata, with a hash of its content. */
    private static Map<String, String> snapshot(Path folder) throws Exception {
        Map<String, String> files = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(folder)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                String name = folder.relativize(file).toString().replace('\\', '/');
                if (!name.startsWith(".git/")) {
                    files.put(name, HexFormat.of().formatHex(
                            MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file))));
                }
            }
        }
        return files;
    }

    @Test
    void buildReportsTheSelectedNotesAsJsonAndWritesNothing() throws Exception {
        Map<String, String> vaultBefore = snapshot(vault);
        Run run = mb2e("build", "--json");
        assertThat(run.exit()).as(run.err()).isZero();
        assertThat(run.out().strip()).startsWith("{\"outcome\":\"ok\"").contains("\"scannedCount\":3",
                "\"noteCount\":2", "\"attachments\":[\"java/diagram.png\"]", "\"missingLinkCount\":0",
                "\"defaultNote\":\"about\"").endsWith("}");
        assertThat(snapshot(target)).isEmpty();
        assertThat(snapshot(vault)).isEqualTo(vaultBefore);
    }

    @Test
    void runDryRunPlansThePublicationAndWritesNothing() throws Exception {
        Run run = mb2e("run", "--dry-run");
        assertThat(run.exit()).as(run.err()).isZero();
        assertThat(run.out()).contains("[dry run]", "assets/js/data.js", "Trace id:");
        assertThat(snapshot(target)).isEmpty();
    }

    @Test
    void runPublishesTheSiteWithoutPrivateNotesAndLeavesTheCommitToTheUser() throws Exception {
        Map<String, String> vaultBefore = snapshot(vault);
        Run run = mb2e("run");
        assertThat(run.exit()).as(run.err()).isZero();
        assertThat(run.out()).contains("To publish, run these commands yourself (mb2e runs none of them):",
                " add -A", " commit -m \"chore(content): refresh Knowledge Hub\"", " push origin main");

        assertThat(target.resolve("index.html")).exists();
        assertThat(target.resolve(".nojekyll")).exists();
        String data = Files.readString(target.resolve("assets/js/data.js"));
        assertThat(data).startsWith("window.BLOG_DATA").contains("About me", "Streams", "java/streams")
                .doesNotContain("Diary", "Secret entry");
        try (Stream<Path> files = Files.walk(target.resolve("assets/img/notes"))) {
            List<Path> images = files.filter(Files::isRegularFile).toList();
            assertThat(images).hasSize(1);
            assertThat(Files.readAllBytes(images.get(0))).isEqualTo(IMAGE);
        }
        assertThat(git(target, "rev-list", "--all")).as("mb2e never commits").isBlank();
        assertThat(snapshot(vault)).isEqualTo(vaultBefore);
    }

    @Test
    void aSecondRunWithoutChangesChangesNoFile() throws Exception {
        assertThat(mb2e("run").exit()).isZero();
        Map<String, String> first = snapshot(target);
        Run second = mb2e("run");
        assertThat(second.exit()).as(second.err()).isZero();
        assertThat(second.out()).contains("Changed files:       0");
        assertThat(snapshot(target)).isEqualTo(first);
    }

    @Test
    void removingTheTagFromANoteRemovesItFromTheSite() throws Exception {
        assertThat(mb2e("run").exit()).isZero();
        write(vault.resolve("java/streams.md"), "---\ntitle: Streams\ntags: [draft]\n---\nNot ready.\n");
        Run run = mb2e("run");
        assertThat(run.exit()).as(run.err()).isZero();
        assertThat(Files.readString(target.resolve("assets/js/data.js"))).contains("About me")
                .doesNotContain("Streams");
        assertThat(target.resolve("assets/img/notes")).satisfiesAnyOf(
                folder -> assertThat(folder).doesNotExist(),
                folder -> assertThat(folder).isEmptyDirectory());
    }

    @Test
    void aVaultWithoutTaggedNotesIsRefusedWithExitOneAndTheTargetStaysEmpty() throws Exception {
        write(vault.resolve("about.md"), "---\ntitle: About me\n---\nHello.\n");
        write(vault.resolve("java/streams.md"), "---\ntitle: Streams\n---\nText.\n");
        Run run = mb2e("run");
        assertThat(run.exit()).isEqualTo(1);
        assertThat(run.err()).contains("No note carries the selection tag").doesNotContain("Exception", "\tat ");
        assertThat(snapshot(target)).isEmpty();
    }

    @Test
    void videoDryRunListsTheCandidatesAndRejectedNotesWithoutTheirContentAndWritesNothing() throws Exception {
        write(vault.resolve("ai/mcp.md"), "---\ntitle: MCP\ntags: [blog-ready, video-ready]\nvideo.lang: en\n"
                + "video.length: short\nvideo.revision: 2\n---\nPublic text.\n");
        write(vault.resolve("private/plan.md"), "---\ntitle: Plan\ntags: [video-ready]\nvideo.revision: 1\n---\n"
                + "Secret plan.\n");
        Map<String, String> vaultBefore = snapshot(vault);
        Run run = mb2e("video", "--dry-run", "--json");
        assertThat(run.exit()).as(run.err()).isZero();
        assertThat(run.out().strip()).startsWith("{\"outcome\":\"ok\"").contains("\"scannedCount\":5",
                "\"candidates\":[{\"note\":\"ai/mcp.md\",\"lang\":\"en\",\"length\":\"short\",\"voice\":null,"
                        + "\"revision\":2}]",
                "\"rejected\":[{\"note\":\"private/plan.md\",\"reason\":\"not on the site: the note does not carry"
                        + " the tag 'blog-ready'\"}]")
                .doesNotContain("Secret plan", "Public text");
        assertThat(snapshot(vault)).isEqualTo(vaultBefore);
        assertThat(snapshot(target)).isEmpty();

        Run withoutDryRun = mb2e("video");
        assertThat(withoutDryRun.exit()).isEqualTo(1);
        assertThat(withoutDryRun.err()).contains("works only with --dry-run");
    }

    @Test
    void aTargetWithAWrongRemoteIsRefusedBeforeAnyWrite() throws Exception {
        git(target, "remote", "set-url", "origin", "https://github.com/owner/notes.git");
        Run run = mb2e("run");
        assertThat(run.exit()).isEqualTo(1);
        assertThat(run.err()).contains("owner/notes");
        assertThat(snapshot(target)).isEmpty();
    }
}
