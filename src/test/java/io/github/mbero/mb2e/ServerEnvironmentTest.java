package io.github.mbero.mb2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class ServerEnvironmentTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    private static Map<String, String> complete() {
        Map<String, String> env = new HashMap<>();
        env.put("MB2E_SOURCE_REPO_URL", "https://github.com/me/notes");
        env.put("MB2E_TARGET_REPO_URL", "https://github.com/me/me.github.io.git");
        env.put("MB2E_WEBHOOK_SECRET", SECRET);
        env.put("MB2E_GITHUB_TOKEN", "ghp_token");
        env.put("MB2E_GIT_USER_NAME", "Mb2e Bot");
        env.put("MB2E_GIT_USER_EMAIL", "bot@example.com");
        env.put("MB2E_DB_URL", "jdbc:postgresql://postgres:5432/apps");
        env.put("MB2E_DB_USER", "mb2e");
        env.put("MB2E_DB_PASSWORD", "db-password");
        return env;
    }

    private static Map<String, Object> properties(Map<String, String> env) {
        return ServerEnvironment.properties(env, path -> {
            throw new IllegalStateException("no file expected");
        });
    }

    @Test
    void aCompleteEnvironmentGivesTheDerivedPropertiesAndTheDefaults() {
        Map<String, Object> p = properties(complete());
        assertThat(p).containsEntry("mb2e.vault.path", "/var/lib/mb2e/source")
                .containsEntry("mb2e.target.path", "/var/lib/mb2e/target")
                .containsEntry("mb2e.template.path", "/opt/mb2e/template/mbs-blog")
                .containsEntry("server.port", 8080L)
                .containsEntry("mb2e.server.source.branch", "main")
                .containsEntry("mb2e.server.git.network-timeout-seconds", 120L)
                .containsEntry("mb2e.server.sync-on-start", true)
                .containsEntry("mb2e.server.poll-interval-seconds", 0L)
                .containsEntry("mb2e.tag", "blog-ready")
                .containsEntry("mb2e.server.source.repository", "me/notes")
                .doesNotContainKey("mb2e.commit-message");
    }

    @Test
    void theRepositoryNameKeepsItsCaseButTheSameRepositoryInAnotherCaseIsRefused() {
        Map<String, String> env = complete();
        env.put("MB2E_TARGET_REPO_URL", "https://github.com/Me/MyBlog");
        env.put("MB2E_FORCE", "true");
        assertThat(properties(env)).containsEntry("mb2e.server.target.repository", "Me/MyBlog");
        env.put("MB2E_TARGET_REPO_URL", "https://github.com/ME/Notes");
        assertThatThrownBy(() -> properties(env)).isInstanceOf(Mb2eEnvironment.Refused.class)
                .hasMessageContaining("the same repository");
    }

    @Test
    void eachRequiredVariableIsNamedWhenItIsMissing() {
        for (String name : new String[] {"MB2E_SOURCE_REPO_URL", "MB2E_TARGET_REPO_URL", "MB2E_WEBHOOK_SECRET",
                "MB2E_GIT_USER_NAME", "MB2E_GIT_USER_EMAIL", "MB2E_DB_URL", "MB2E_DB_USER", "MB2E_DB_PASSWORD"}) {
            Map<String, String> env = complete();
            env.remove(name);
            assertThatThrownBy(() -> properties(env)).isInstanceOf(Mb2eEnvironment.Refused.class)
                    .hasMessageContaining(name);
        }
        Map<String, String> noToken = complete();
        noToken.remove("MB2E_GITHUB_TOKEN");
        assertThatThrownBy(() -> properties(noToken)).hasMessageContaining("MB2E_SOURCE_TOKEN");
        noToken.put("MB2E_SOURCE_TOKEN", "s");
        assertThatThrownBy(() -> properties(noToken)).hasMessageContaining("MB2E_TARGET_TOKEN");
    }

    @Test
    void theDatabaseSettingsHaveTheSchemaOfMb2eByDefaultAndThePasswordMayComeFromAFile() {
        assertThat(properties(complete())).containsEntry("mb2e.server.database.url",
                "jdbc:postgresql://postgres:5432/apps").containsEntry("mb2e.server.database.user", "mb2e")
                .containsEntry("mb2e.server.database.password", "db-password")
                .containsEntry("mb2e.server.database.schema", "mb2e");
        Map<String, String> env = complete();
        env.remove("MB2E_DB_PASSWORD");
        env.put("MB2E_DB_PASSWORD_FILE", "/run/secrets/db");
        env.put("MB2E_DB_SCHEMA", "blog_history");
        env.put("MB2E_DB_URL", "jdbc:postgresql://[::1]/apps");
        assertThat(ServerEnvironment.properties(env, path -> "from-file\n"))
                .containsEntry("mb2e.server.database.password", "from-file")
                .containsEntry("mb2e.server.database.schema", "blog_history");
    }

    @Test
    void aDatabaseUrlWithParametersOrAnotherDriverAndBadNamesAreRefusedWithoutPrintingThem() {
        for (String url : new String[] {"jdbc:postgresql://db:5432/apps?password=leak", "jdbc:mysql://db/apps",
                "postgresql://db/apps", "jdbc:postgresql://user:leak@db/apps"}) {
            Map<String, String> env = complete();
            env.put("MB2E_DB_URL", url);
            assertThatThrownBy(() -> properties(env)).isInstanceOf(Mb2eEnvironment.Refused.class)
                    .hasMessageContaining("MB2E_DB_URL").hasMessageNotContaining("leak");
        }
        for (String name : new String[] {"MB2E_DB_USER", "MB2E_DB_SCHEMA"}) {
            Map<String, String> env = complete();
            env.put(name, "Mb2e; DROP");
            assertThatThrownBy(() -> properties(env)).hasMessageContaining(name);
        }
    }

    @Test
    void aVariableAndItsFileTwinTogetherAreRefusedByName() {
        Map<String, String> env = complete();
        env.put("MB2E_WEBHOOK_SECRET_FILE", "/run/secrets/hook");
        assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_WEBHOOK_SECRET")
                .hasMessageContaining("MB2E_WEBHOOK_SECRET_FILE");
    }

    @Test
    void aSecretFileIsReadAndStripped() {
        Map<String, String> env = complete();
        env.remove("MB2E_WEBHOOK_SECRET");
        env.put("MB2E_WEBHOOK_SECRET_FILE", "/run/secrets/hook");
        Function<Path, String> reader = path -> path.toString().equals("/run/secrets/hook") ? SECRET + "\n" : null;
        assertThat(ServerEnvironment.properties(env, reader)).containsEntry("mb2e.server.webhook.secret", SECRET);
        assertThatThrownBy(() -> ServerEnvironment.properties(env, path -> {
            throw new IllegalStateException(SECRET);
        })).hasMessageContaining("MB2E_WEBHOOK_SECRET_FILE").hasMessageNotContaining(SECRET);
        assertThatThrownBy(() -> ServerEnvironment.properties(env, path -> "  \n"))
                .hasMessageContaining("MB2E_WEBHOOK_SECRET_FILE is empty");
    }

    @Test
    void theGithubTokenFillsBothAndTheSpecificTokenWins() {
        Map<String, Object> both = properties(complete());
        assertThat(both).containsEntry("mb2e.server.source.token", "ghp_token")
                .containsEntry("mb2e.server.target.token", "ghp_token");
        Map<String, String> env = complete();
        env.put("MB2E_SOURCE_TOKEN", "source-only");
        Map<String, Object> mixed = properties(env);
        assertThat(mixed).containsEntry("mb2e.server.source.token", "source-only")
                .containsEntry("mb2e.server.target.token", "ghp_token");
    }

    @Test
    void equalRepositoriesAreRefusedWhateverTheCaseOrSuffix() {
        Map<String, String> env = complete();
        env.put("MB2E_TARGET_REPO_URL", "https://github.com/ME/Notes.git");
        assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_SOURCE_REPO_URL")
                .hasMessageContaining("MB2E_TARGET_REPO_URL");
    }

    @Test
    void aUrlWithUserInformationOrAnotherHostIsRefusedWithoutPrintingIt() {
        for (String url : new String[] {"https://user:pw@github.com/o/r", "http://github.com/o/r",
                "git@github.com:o/r.git", "https://example.com/o/r", "https://github.com/o"}) {
            Map<String, String> env = complete();
            env.put("MB2E_SOURCE_REPO_URL", url);
            assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_SOURCE_REPO_URL")
                    .hasMessageNotContaining("user").hasMessageNotContaining("pw")
                    .hasMessageNotContaining("example.com");
        }
    }

    @Test
    void aSubdirectoryMustBeRelativeAndStayInsideTheRepository() {
        for (String bad : new String[] {"../x", "/x", "a/../b", "a\\b"}) {
            Map<String, String> env = complete();
            env.put("MB2E_SOURCE_SUBDIR", bad);
            assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_SOURCE_SUBDIR");
        }
        Map<String, String> env = complete();
        env.put("MB2E_SOURCE_SUBDIR", "vault/notes/");
        assertThat(properties(env)).containsEntry("mb2e.vault.path", "/var/lib/mb2e/source/vault/notes")
                .containsEntry("mb2e.server.source.subdir", "vault/notes");
    }

    @Test
    void aBranchMustBeANameAndNeverAnOptionOrAFullReference() {
        for (String bad : new String[] {"-x", "--upload-pack=x", "refs/heads/main", "a..b", "main.lock", "a b", "x/"}) {
            Map<String, String> env = complete();
            env.put("MB2E_TARGET_BRANCH", bad);
            assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_TARGET_BRANCH");
        }
        Map<String, String> env = complete();
        env.put("MB2E_TARGET_BRANCH", "gh-pages");
        assertThat(properties(env)).containsEntry("mb2e.server.target.branch", "gh-pages");
    }

    @Test
    void aShortWebhookSecretIsRefusedWithoutPrintingIt() {
        Map<String, String> env = complete();
        env.put("MB2E_WEBHOOK_SECRET", SECRET.substring(1));
        assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_WEBHOOK_SECRET")
                .hasMessageNotContaining(SECRET.substring(1));
    }

    @Test
    void numbersAndFlagsAreRangeChecked() {
        Map<String, String> bad = new HashMap<>();
        bad.put("MB2E_HTTP_PORT", "0");
        bad.put("MB2E_GIT_NETWORK_TIMEOUT_SECONDS", "9");
        bad.put("MB2E_POLL_INTERVAL_SECONDS", "59");
        bad.put("MB2E_SYNC_ON_START", "yes");
        bad.put("MB2E_FORCE", "1");
        bad.put("MB2E_WEBHOOK_MAX_BODY_BYTES", "-1");
        bad.put("MB2E_COMMIT_MESSAGE", "two\nlines");
        for (Map.Entry<String, String> entry : bad.entrySet()) {
            Map<String, String> env = complete();
            env.put(entry.getKey(), entry.getValue());
            assertThatThrownBy(() -> properties(env)).hasMessageContaining(entry.getKey());
        }
        Map<String, String> huge = complete();
        huge.put("MB2E_WEBHOOK_MAX_BODY_BYTES", String.valueOf(Long.MAX_VALUE));
        assertThatThrownBy(() -> properties(huge)).hasMessageContaining("MB2E_WEBHOOK_MAX_BODY_BYTES");
        Map<String, String> good = complete();
        good.put("MB2E_HTTP_PORT", "9999");
        good.put("MB2E_POLL_INTERVAL_SECONDS", "60");
        good.put("MB2E_SYNC_ON_START", "false");
        assertThat(properties(good)).containsEntry("server.port", 9999L)
                .containsEntry("mb2e.server.poll-interval-seconds", 60L)
                .containsEntry("mb2e.server.sync-on-start", false);
    }

    @Test
    void theManagementPortIsOffUnlessSetAndMustDifferFromTheHttpPort() {
        assertThat(properties(complete())).containsEntry("management.server.port", -1L);
        Map<String, String> set = complete();
        set.put("MB2E_MANAGEMENT_PORT", "8081");
        assertThat(properties(set)).containsEntry("management.server.port", 8081L);
        Map<String, String> same = complete();
        same.put("MB2E_MANAGEMENT_PORT", "8080");
        assertThatThrownBy(() -> properties(same)).hasMessageContaining("MB2E_MANAGEMENT_PORT");
        Map<String, String> bad = complete();
        bad.put("MB2E_MANAGEMENT_PORT", "0");
        assertThatThrownBy(() -> properties(bad)).hasMessageContaining("MB2E_MANAGEMENT_PORT");
    }

    @Test
    void thePathsMustBeAbsoluteAndTheTemplateMustStayOutsideTheWorkspace() {
        Map<String, String> env = complete();
        env.put("MB2E_WORKSPACE", "relative/dir");
        assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_WORKSPACE");
        env.put("MB2E_WORKSPACE", "/");
        assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_WORKSPACE");
        env.put("MB2E_WORKSPACE", "/data");
        env.put("MB2E_TEMPLATE_PATH", "/data/template");
        assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_TEMPLATE_PATH");
    }

    @Test
    void onlyTheListedVariablesAreReadSoServerPortHasNoEffect() {
        Map<String, String> env = complete();
        env.put("SERVER_PORT", "9999");
        env.put("MB2E_UNKNOWN", "x");
        env.put("SPRING_PROFILES_ACTIVE", "evil");
        assertThat(properties(env)).containsEntry("server.port", 8080L).doesNotContainKey("spring.profiles.active");
    }

    @Test
    void withoutTheDashboardVariablesTheDashboardIsOff() {
        assertThat(properties(complete())).containsEntry("mb2e.server.dashboard.enabled", false)
                .doesNotContainKey("mb2e.server.dashboard.allowed-login");
    }

    @Test
    void allThreeDashboardVariablesSwitchItOn() {
        Map<String, String> env = complete();
        env.put("MB2E_DASHBOARD_ALLOWED_LOGIN", "my-login");
        env.put("MB2E_DASHBOARD_OAUTH_CLIENT_ID", "id-1");
        env.put("MB2E_DASHBOARD_OAUTH_CLIENT_SECRET_FILE", "/run/secrets/oauth");
        Map<String, Object> p = ServerEnvironment.properties(env, path -> "oauth-secret\n");
        assertThat(p).containsEntry("mb2e.server.dashboard.enabled", true)
                .containsEntry("mb2e.server.dashboard.allowed-login", "my-login")
                .containsEntry("mb2e.server.dashboard.client-id", "id-1")
                .containsEntry("mb2e.server.dashboard.client-secret", "oauth-secret")
                .containsEntry("mb2e.server.dashboard.files", "/opt/mb2e/dashboard")
                .doesNotContainKey("mb2e.server.dashboard.allowed-id");
    }

    @Test
    void theOptionalAccountIdMustBeANumber() {
        Map<String, String> env = complete();
        env.put("MB2E_DASHBOARD_ALLOWED_LOGIN", "me");
        env.put("MB2E_DASHBOARD_OAUTH_CLIENT_ID", "id");
        env.put("MB2E_DASHBOARD_OAUTH_CLIENT_SECRET", "s");
        env.put("MB2E_DASHBOARD_ALLOWED_ID", "1234567");
        assertThat(properties(env)).containsEntry("mb2e.server.dashboard.allowed-id", "1234567");
        env.put("MB2E_DASHBOARD_ALLOWED_ID", "me");
        assertThatThrownBy(() -> properties(env))
                .hasMessageContaining("MB2E_DASHBOARD_ALLOWED_ID must be the numeric id");
    }

    @Test
    void theFolderOfTheBuiltUiMustBeAnAbsolutePath() {
        Map<String, String> env = complete();
        env.put("MB2E_DASHBOARD_ALLOWED_LOGIN", "me");
        env.put("MB2E_DASHBOARD_OAUTH_CLIENT_ID", "id");
        env.put("MB2E_DASHBOARD_OAUTH_CLIENT_SECRET", "s");
        env.put("MB2E_DASHBOARD_FILES", "/srv/ui/../dashboard");
        assertThat(properties(env)).containsEntry("mb2e.server.dashboard.files", "/srv/dashboard");
        env.put("MB2E_DASHBOARD_FILES", "ui/dist");
        assertThatThrownBy(() -> properties(env)).hasMessageContaining("MB2E_DASHBOARD_FILES must be an absolute path");
    }

    @Test
    void aPartialDashboardSetIsRefusedAndNamesTheMissingVariable() {
        Map<String, String> env = complete();
        env.put("MB2E_DASHBOARD_ALLOWED_LOGIN", "me");
        env.put("MB2E_DASHBOARD_OAUTH_CLIENT_SECRET", "s");
        assertThatThrownBy(() -> properties(env)).isInstanceOf(Mb2eEnvironment.Refused.class)
                .hasMessageContaining("Missing: MB2E_DASHBOARD_OAUTH_CLIENT_ID").hasMessageNotContaining("s\"");
    }

    @Test
    void anAllowedLoginThatIsNoGithubLoginIsRefused() {
        for (String login : new String[] {"me,you", "-me", "me-", "a--b", "x".repeat(40), "me you"}) {
            Map<String, String> env = complete();
            env.put("MB2E_DASHBOARD_ALLOWED_LOGIN", login);
            env.put("MB2E_DASHBOARD_OAUTH_CLIENT_ID", "id");
            env.put("MB2E_DASHBOARD_OAUTH_CLIENT_SECRET", "s");
            assertThatThrownBy(() -> properties(env)).as(login).hasMessageContaining("one GitHub login");
        }
    }

    @Test
    void withoutABrokerTheHandoffIsOffAndTheVideoTagStillHasItsDefault() {
        Map<String, Object> p = properties(complete());
        assertThat(p).containsEntry("mb2e.server.video.enabled", false).containsEntry("mb2e.video.tag", "video-ready")
                .doesNotContainKey("mb2e.server.video.broker-url");
    }

    @Test
    void aBrokerSwitchesTheHandoffOnWithTheDefaultQueueAndItsLogin() {
        Map<String, String> env = complete();
        env.put("MB2E_VIDEO_BROKER_URL", "tcp://artemis:61616");
        env.put("MB2E_VIDEO_TAG", "clip");
        Map<String, Object> open = properties(env);
        assertThat(open).containsEntry("mb2e.server.video.enabled", true)
                .containsEntry("mb2e.server.video.broker-url", "tcp://artemis:61616")
                .containsEntry("mb2e.server.video.queue", "mb2e.video.snapshots").containsEntry("mb2e.video.tag", "clip")
                .doesNotContainKey("mb2e.server.video.broker-user");

        env.put("MB2E_VIDEO_BROKER_USER", "mb2e");
        env.put("MB2E_VIDEO_BROKER_PASSWORD", "broker-password");
        env.put("MB2E_VIDEO_QUEUE", "notes.videos");
        assertThat(properties(env)).containsEntry("mb2e.server.video.broker-user", "mb2e")
                .containsEntry("mb2e.server.video.broker-password", "broker-password")
                .containsEntry("mb2e.server.video.queue", "notes.videos");
    }

    @Test
    void aWrongBrokerSettingIsRefusedByNameWithoutShowingThePassword() {
        Map<String, String> env = complete();
        env.put("MB2E_VIDEO_BROKER_URL", "http://artemis:8161");
        assertThatThrownBy(() -> properties(env)).isInstanceOf(Mb2eEnvironment.Refused.class)
                .hasMessage("MB2E_VIDEO_BROKER_URL must look like tcp://host:61616.");

        env.put("MB2E_VIDEO_BROKER_URL", "tcp://[::1]:61616");
        env.put("MB2E_VIDEO_BROKER_PASSWORD", "broker-password");
        assertThatThrownBy(() -> properties(env)).isInstanceOf(Mb2eEnvironment.Refused.class)
                .hasMessage("Set both MB2E_VIDEO_BROKER_USER and MB2E_VIDEO_BROKER_PASSWORD, or neither.");

        env.put("MB2E_VIDEO_BROKER_USER", "mb2e");
        env.put("MB2E_VIDEO_QUEUE", "bad queue");
        assertThatThrownBy(() -> properties(env)).isInstanceOf(Mb2eEnvironment.Refused.class)
                .hasMessageStartingWith("MB2E_VIDEO_QUEUE must be one queue name").hasMessageNotContaining("broker-password");
    }
}
