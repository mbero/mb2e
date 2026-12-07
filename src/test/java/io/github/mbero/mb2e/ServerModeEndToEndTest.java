package io.github.mbero.mb2e;

import io.github.mbero.mb2e.adapter.out.persistence.TestDatabase;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.mbero.mb2e.domain.model.Deployment;
import io.github.mbero.mb2e.domain.port.out.DeploymentHistory;
import jakarta.jms.JMSConsumer;
import jakarta.jms.JMSContext;
import jakarta.jms.Message;
import jakarta.jms.TextMessage;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.apache.activemq.artemis.core.config.impl.ConfigurationImpl;
import org.apache.activemq.artemis.core.server.embedded.EmbeddedActiveMQ;
import org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.security.web.SecurityFilterChain;

/**
 * A signed webhook to a commit in a bare target repository: the real server context, real git, and two bare
 * repositories reached by {@code file://} URLs, and an embedded broker for the video hand-over. The tests share one
 * running server and run in order.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ServerModeEndToEndTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private static final String SUBJECT = "chore(content): refresh Knowledge Hub";
    private static final Pattern FINISHED = Pattern.compile("\"finishedAt\":\"([^\"]+)\"");
    private static final Pattern OUTCOME = Pattern.compile("\"outcome\":\"([a-z_]+)\"");
    private static final String VIDEO_NOTE = "---\ntags: [blog-ready, video-ready]\nvideo.lang: en\nvideo.revision: 2\n"
            + "---\n# MCP\n\nMCP connects tools.\n";

    @TempDir
    static Path temp;

    private static Path sourceBare;
    private static Path targetBare;
    private static Path sourceWork;
    private static int port;
    private static int managementPort;
    private static int brokerPort;
    private static EmbeddedActiveMQ broker;
    private static ConfigurableApplicationContext context;
    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static String lastFinished = "";

    private static String git(Path in, String... arguments) throws Exception {
        List<String> command = new ArrayList<>(List.of("git", "-c", "user.name=seed", "-c", "user.email=s@example.com",
                "-c", "commit.gpgsign=false", "-c", "core.quotepath=off"));
        command.addAll(List.of(arguments));
        Process process = new ProcessBuilder(command).directory(in.toFile()).redirectErrorStream(true).start();
        String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor()).as(String.join(" ", arguments) + ": " + out).isZero();
        return out.trim();
    }

    private static String sourceCommit(String message, String file, String content) throws Exception {
        Files.writeString(sourceWork.resolve(file), content, StandardCharsets.UTF_8);
        git(sourceWork, "add", "-A");
        git(sourceWork, "commit", "-q", "-m", message);
        git(sourceWork, "push", "-q", "origin", "HEAD:refs/heads/main");
        return git(sourceWork, "rev-parse", "HEAD");
    }

    private static String note(String title, boolean tagged) {
        return "---\ntags: [" + (tagged ? "blog-ready" : "private") + "]\n---\n# " + title + "\n\nBody of " + title + ".\n";
    }

    @BeforeAll
    static void startServer() throws Exception {
        sourceBare = temp.resolve("source.git");
        targetBare = temp.resolve("target.git");
        git(temp, "init", "-q", "--bare", "-b", "main", sourceBare.toString());
        git(temp, "init", "-q", "--bare", "-b", "main", targetBare.toString());
        sourceWork = temp.resolve("source-work");
        git(temp, "clone", "-q", sourceBare.toUri().toString(), sourceWork.toString());
        Files.writeString(sourceWork.resolve("about.md"), note("About", true), StandardCharsets.UTF_8);
        Files.createDirectories(sourceWork.resolve("ai"));
        Files.writeString(sourceWork.resolve("ai/mcp.md"), VIDEO_NOTE, StandardCharsets.UTF_8);
        Files.writeString(sourceWork.resolve("plan.md"), "---\ntags: [video-ready]\nvideo.revision: 1\n---\n"
                + "Secret plan.\n", StandardCharsets.UTF_8);
        git(sourceWork, "add", "-A");
        git(sourceWork, "commit", "-q", "-m", "first note");
        git(sourceWork, "push", "-q", "origin", "HEAD:refs/heads/main");
        Path targetWork = temp.resolve("target-work");
        git(temp, "clone", "-q", targetBare.toUri().toString(), targetWork.toString());
        Files.writeString(targetWork.resolve("CNAME"), "blog.example.com\n");
        git(targetWork, "add", "-A");
        git(targetWork, "commit", "-q", "-m", "custom domain");
        git(targetWork, "push", "-q", "origin", "HEAD:refs/heads/main");

        Map<String, String> env = new HashMap<>();
        env.put("MB2E_SOURCE_REPO_URL", "https://github.com/me/notes");
        env.put("MB2E_TARGET_REPO_URL", "https://github.com/me/me.github.io");
        env.put("MB2E_WEBHOOK_SECRET", SECRET);
        env.put("MB2E_GITHUB_TOKEN", "unused-for-file-urls");
        env.put("MB2E_GIT_USER_NAME", "Mb2e Bot");
        env.put("MB2E_GIT_USER_EMAIL", "bot@example.com");
        env.put("MB2E_WORKSPACE", temp.resolve("workspace").toString());
        env.put("MB2E_TEMPLATE_PATH", Path.of("src/main/resources/template/mbs-blog").toAbsolutePath().toString());
        env.put("MB2E_SYNC_ON_START", "false");
        env.put("MB2E_LOG_FILE", temp.resolve("mb2e.log").toString());
        env.put("MB2E_DB_URL", TestDatabase.url());
        env.put("MB2E_DB_USER", TestDatabase.user());
        env.put("MB2E_DB_PASSWORD", TestDatabase.password());
        env.put("MB2E_DB_SCHEMA", TestDatabase.newSchema());
        try (ServerSocket free = new ServerSocket(0)) {
            brokerPort = free.getLocalPort();
        }
        broker = new EmbeddedActiveMQ().setConfiguration(new ConfigurationImpl().setPersistenceEnabled(false)
                .setSecurityEnabled(false).addAcceptorConfiguration("tcp", "tcp://127.0.0.1:" + brokerPort));
        broker.start();
        env.put("MB2E_VIDEO_BROKER_URL", "tcp://127.0.0.1:" + brokerPort);
        Map<String, Object> properties = new HashMap<>(ServerEnvironment.properties(env, path -> null));
        // ServerEnvironment refuses a file URL, so the test sets the two URLs after the validation; the
        // repository name that webhooks carry still comes from the https URL above.
        properties.put("mb2e.server.source.url", sourceBare.toUri().toString());
        properties.put("mb2e.server.target.url", targetBare.toUri().toString());
        // The target is not a Pages repository by name, so the remote check is relaxed to a warning.
        properties.put("mb2e.force", true);
        try (ServerSocket free = new ServerSocket(0)) {
            port = free.getLocalPort();
        }
        properties.put("server.port", port);
        try (ServerSocket free = new ServerSocket(0)) {
            managementPort = free.getLocalPort();
        }
        properties.put("management.server.port", managementPort);
        context = new SpringApplicationBuilder(Mb2eApplication.class)
                .environment(Mb2eEnvironment.forServer(null, properties)).bannerMode(Banner.Mode.OFF).run();
    }

    @AfterAll
    static void stopServer() throws Exception {
        if (context != null) {
            context.close();
        }
        if (broker != null) {
            broker.stop();
        }
    }

    private static String sign(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    private static int push(String after) throws Exception {
        String body = "{\"ref\":\"refs/heads/main\",\"after\":\"" + after + "\",\"deleted\":false,"
                + "\"repository\":{\"full_name\":\"me/notes\"}}";
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/webhook/github"))
                .header("X-GitHub-Event", "push").header("X-GitHub-Delivery", "d-" + after)
                .header("X-Hub-Signature-256", sign(body)).POST(HttpRequest.BodyPublishers.ofString(body)).build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
    }

    private static String health() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/healthz")).build();
        return HTTP.send(request, HttpResponse.BodyHandlers.ofString()).body();
    }

    /** Waits until a deployment newer than the last seen one has finished, and returns its outcome. */
    private static String awaitNewDeployment() throws Exception {
        for (int i = 0; i < 300; i++) {
            String body = health();
            Matcher finished = FINISHED.matcher(body);
            Matcher outcome = OUTCOME.matcher(body);
            if (finished.find() && outcome.find() && !finished.group(1).equals(lastFinished)) {
                lastFinished = finished.group(1);
                return outcome.group(1);
            }
            Thread.sleep(100);
        }
        throw new AssertionError("No deployment finished within 30 s. Health: " + health());
    }

    private static int targetCommits() throws Exception {
        return Integer.parseInt(git(targetBare, "rev-list", "--count", "main"));
    }

    private static String targetFile(String path) throws Exception {
        return git(targetBare, "show", "main:" + path);
    }

    @Test
    @Order(0)
    void theRealServerAnswersErrorsWithoutAStackTrace() throws Exception {
        URI webhook = URI.create("http://127.0.0.1:" + port + "/webhook/github");
        List<HttpResponse<String>> answers = List.of(
                HTTP.send(HttpRequest.newBuilder(webhook).build(), HttpResponse.BodyHandlers.ofString()),
                HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/nothing")).build(),
                        HttpResponse.BodyHandlers.ofString()),
                HTTP.send(HttpRequest.newBuilder(webhook).header("X-GitHub-Event", "push")
                        .POST(HttpRequest.BodyPublishers.ofString("{")).build(), HttpResponse.BodyHandlers.ofString()));
        assertThat(answers).extracting(HttpResponse::statusCode).containsExactly(404, 404, 401);
        assertThat(answers).allSatisfy(answer -> assertThat(answer.body()).doesNotContain("Exception", "at org.",
                "at io.", "trace"));
    }

    @Test
    @Order(0)
    void aBrowserGetsAShortHtmlPageForAMissingPathThatNamesOnlyTheStatus() throws Exception {
        HttpResponse<String> page = HTTP.send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/no-such-page?q=%3Cscript%3E"))
                .header("Accept", "text/html").build(), HttpResponse.BodyHandlers.ofString());
        assertThat(page.statusCode()).isEqualTo(404);
        assertThat(page.headers().firstValue("Content-Type")).hasValueSatisfying(type -> assertThat(type)
                .startsWith("text/html"));
        assertThat(page.body()).contains("<h1>404 Not Found</h1>")
                .doesNotContain("Tomcat", "Exception", "no-such-page", "<script>");
    }

    @Test
    @Order(1)
    void aSignedPushBuildsTheSiteAndCommitsItToTheTargetWithoutTouchingOtherFiles() throws Exception {
        String source = git(sourceWork, "rev-parse", "HEAD");
        assertThat(push(source)).isEqualTo(202);
        assertThat(awaitNewDeployment()).isEqualTo("deployed");
        assertThat(targetCommits()).isEqualTo(2);
        assertThat(git(targetBare, "ls-tree", "-r", "--name-only", "main")).contains("index.html", ".nojekyll",
                "assets/js/data.js", "CNAME");
        assertThat(targetFile("CNAME")).isEqualTo("blog.example.com");
        assertThat(git(targetBare, "log", "-1", "--format=%s", "main")).isEqualTo(SUBJECT);
        assertThat(git(targetBare, "log", "-1", "--format=%b", "main")).contains("Source commit: " + source);
        assertThat(git(targetBare, "log", "-1", "--format=%an", "main")).isEqualTo("Mb2e Bot");
    }

    @Test
    @Order(2)
    void theDeploymentPutsOneSnapshotWithTheVideoCandidateOnTheQueue() throws Exception {
        try (ActiveMQConnectionFactory factory = new ActiveMQConnectionFactory("tcp://127.0.0.1:" + brokerPort);
                JMSContext jms = factory.createContext();
                JMSConsumer consumer = jms.createConsumer(jms.createQueue("mb2e.video.snapshots"))) {
            Message message = consumer.receive(10_000);
            assertThat(message).as("one snapshot after the deployment").isInstanceOf(TextMessage.class);
            String body = ((TextMessage) message).getText();
            assertThat(body).contains("\"schemaVersion\":1", "\"note\":\"ai/mcp.md\"", "\"revision\":2",
                    "\"text\":\"# MCP\\n\\nMCP connects tools.\"", "\"note\":\"plan.md\"")
                    .doesNotContain("Secret plan", "Body of About");
            assertThat(consumer.receive(500)).as("only one snapshot for one deployment").isNull();
        }
    }

    @Test
    @Order(3)
    void aSecondPushWithNoSourceChangeIsUpToDateAndAddsNoCommit() throws Exception {
        int before = targetCommits();
        assertThat(push(git(sourceWork, "rev-parse", "HEAD"))).isEqualTo(202);
        assertThat(awaitNewDeployment()).isEqualTo("up_to_date");
        assertThat(targetCommits()).isEqualTo(before);
    }

    @Test
    @Order(4)
    void aNoteWithNonAsciiNameAppearsInTheSite() throws Exception {
        String after = sourceCommit("add a note with Polish letters", "zażółć.md",
                note("Zażółć gęślą jaźń", true));
        assertThat(push(after)).isEqualTo(202);
        assertThat(awaitNewDeployment()).isEqualTo("deployed");
        assertThat(targetFile("assets/js/data.js")).contains("zażółć");
    }

    @Test
    @Order(5)
    void tenParallelPushesGiveTenAcceptedAnswersAndAtMostTwoMoreCommits() throws Exception {
        String after = sourceCommit("change the about note", "about.md", note("About again", true));
        int before = targetCommits();
        List<CompletableFuture<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            calls.add(CompletableFuture.supplyAsync(() -> {
                try {
                    return push(after);
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            }));
        }
        for (CompletableFuture<Integer> call : calls) {
            assertThat(call.get()).isEqualTo(202);
        }
        assertThat(awaitNewDeployment()).isIn("deployed", "up_to_date");
        Thread.sleep(3000);
        assertThat(targetCommits()).isBetween(before + 1, before + 2);
        assertThat(targetFile("assets/js/data.js")).contains("About again");
    }

    @Test
    @Order(6)
    void removingEveryTagIsRefusedAndTheTargetStaysAsItIs() throws Exception {
        sourceCommit("untag the about note", "about.md", note("About", false));
        sourceCommit("untag the video note", "ai/mcp.md", note("MCP", false));
        String after = sourceCommit("untag the polish note", "zażółć.md", note("Zażółć", false));
        int before = targetCommits();
        String head = git(targetBare, "rev-parse", "main");
        assertThat(push(after)).isEqualTo(202);
        String outcome = awaitNewDeployment();
        // The burst of the previous test can leave one waiting run; the last outcome decides.
        if (!outcome.equals("refused")) {
            outcome = awaitNewDeployment();
        }
        assertThat(outcome).isEqualTo("refused");
        assertThat(targetCommits()).isEqualTo(before);
        assertThat(git(targetBare, "rev-parse", "main")).isEqualTo(head);
        assertThat(health()).contains("\"status\":\"up\"");
    }

    @Test
    @Order(7)
    void everyRunIsInTheDatabaseHistoryAndWithoutTheDashboardVariablesNoApiExists() throws Exception {
        List<Deployment> newest = context.getBean(DeploymentHistory.class).newest(500);
        assertThat(newest).first().extracting(Deployment::outcome).isEqualTo("refused");
        assertThat(newest).extracting(Deployment::outcome).contains("deployed", "up_to_date");
        assertThat(temp.resolve("workspace").resolve("history.db")).doesNotExist();
        for (String path : new String[] {"/api/status", "/api/deployments", "/api/me"}) {
            assertThat(HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode()).as(path).isEqualTo(404);
        }
        assertThat(context.getBeanNamesForType(SecurityFilterChain.class)).isEmpty();
    }

    @Test
    @Order(7)
    void theMetricsAnswerOnlyOnTheManagementPortWithTheJvmHttpAndDeploymentSeries() throws Exception {
        HttpResponse<String> metrics = HTTP.send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + managementPort + "/actuator/prometheus")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(metrics.body()).contains("jvm_memory_used_bytes{", "jvm_gc_", "jvm_threads_live_threads",
                "http_server_requests_seconds_bucket{", "mb2e_deploy_run_seconds_count{",
                "mb2e_deploy_latency_seconds_bucket{", "mb2e_deploy_queue_state", "application=\"mb2e\"");
        assertThat(HTTP.send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + managementPort + "/actuator/env")).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(404);
        for (String path : new String[] {"/actuator/prometheus", "/actuator/health", "/actuator"}) {
            assertThat(HTTP.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(),
                    HttpResponse.BodyHandlers.ofString()).statusCode()).as(path).isEqualTo(404);
        }
    }

    @Test
    @Order(8)
    void theLogFileHasTheStartLineOneLinePerDeliveryAndNoSecret() throws Exception {
        String log = Files.readString(temp.resolve("mb2e.log"));
        assertThat(log).contains("step=start outcome=started port=" + port + " source=me/notes@main"
                + " target=me/me.github.io@main syncOnStart=false pollSeconds=0 dashboard=off"
                + " video=on queue=mb2e.video.snapshots");
        assertThat(log.lines().filter(line -> line.contains("step=webhook outcome=")).count()).isGreaterThanOrEqualTo(14);
        assertThat(log).contains("step=webhook outcome=queued delivery=", "step=deploy outcome=deployed",
                        "step=video-handoff outcome=sent traceId=")
                .doesNotContain(SECRET, "unused-for-file-urls");
    }
}
