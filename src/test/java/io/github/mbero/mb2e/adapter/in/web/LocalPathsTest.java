package io.github.mbero.mb2e.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalPathsTest {

    @TempDir
    Path temp;

    @Test
    void aSymbolicLinkAlsoHidesTheRealFolderBehindIt() throws Exception {
        Path real = Files.createDirectory(temp.resolve("real-workspace"));
        Path link = Files.createSymbolicLink(temp.resolve("link"), real);
        List<String> spellings = LocalPaths.spellings(List.of(link.toString()), null);
        assertThat(spellings).contains(link.toString(), real.toRealPath().toString());
        assertThat(hide("git failed in " + real.toRealPath() + "/target", spellings))
                .isEqualTo("git failed in <local path>/target");
    }

    @Test
    void theTemporaryFolderIsHiddenWithOrWithoutItsTrailingSlash() {
        List<String> spellings = LocalPaths.spellings(List.of(), "/tmp/");
        assertThat(spellings).contains("/tmp");
        assertThat(hide("cannot write /tmp/mb2e-123/site.zip", spellings))
                .isEqualTo("cannot write <local path>/mb2e-123/site.zip");
    }

    @Test
    void aRelativeFolderAlsoHidesItsAbsolutePathAndTheLongestPathGoesFirst() {
        List<String> spellings = LocalPaths.spellings(List.of("work", "work/inner"), null);
        String absolute = Path.of("work").toAbsolutePath().normalize().toString();
        assertThat(spellings).contains(absolute);
        assertThat(spellings.getFirst().length()).isGreaterThanOrEqualTo(spellings.getLast().length());
        assertThat(hide("lost " + absolute + "/inner/x", spellings)).isEqualTo("lost <local path>/x");
    }

    @Test
    void emptyRootAndMissingValuesAreSkipped() {
        assertThat(LocalPaths.spellings(java.util.Arrays.asList(null, "", " ", "/"), null)).isEmpty();
        assertThat(LocalPaths.spellings(List.of("a\0b"), null)).containsExactly("a\0b");
        assertThat(LocalPaths.spellings(List.of())).isNotEmpty();
    }

    private static String hide(String text, List<String> spellings) {
        String out = text;
        for (String path : new DashboardSettings("me/notes", null, 3, spellings).hiddenPaths()) {
            out = out.replace(path, "<local path>");
        }
        return out;
    }
}
