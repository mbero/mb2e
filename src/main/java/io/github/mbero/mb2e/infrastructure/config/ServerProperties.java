package io.github.mbero.mb2e.infrastructure.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Configuration of the server mode under {@code mb2e.server}; the launcher fills it from validated
 * {@code MB2E_*} variables. Secrets have the type {@link Secret}, so no text form shows them.
 */
@ConfigurationProperties(prefix = "mb2e.server")
public record ServerProperties(
        @DefaultValue(ServerProperties.DEFAULT_WORKSPACE) String workspace,
        @DefaultValue("true") boolean syncOnStart,
        @DefaultValue("0") int pollIntervalSeconds,
        @DefaultValue Source source,
        @DefaultValue Target target,
        @DefaultValue Webhook webhook,
        @DefaultValue Git git,
        @DefaultValue Dashboard dashboard,
        @DefaultValue Database database,
        @DefaultValue Video video) {

    /** The default of each setting that the launcher also needs; one literal for both. */
    public static final String DEFAULT_WORKSPACE = "/var/lib/mb2e";
    public static final String DEFAULT_DASHBOARD_FILES = "/opt/mb2e/dashboard";
    public static final String DEFAULT_BRANCH = "main";
    public static final String DEFAULT_MAX_BODY_BYTES = "26214400";
    public static final String DEFAULT_NETWORK_TIMEOUT_SECONDS = "120";
    public static final String DEFAULT_DB_SCHEMA = "mb2e";

    /** The repository that holds the notes; {@code repository} is its {@code owner/name}, which webhooks carry. */
    public record Source(String url, String repository, @DefaultValue(DEFAULT_BRANCH) String branch,
            @DefaultValue("") String subdir, Secret token) {
    }

    /** The repository that GitHub Pages serves; {@code repository} is its {@code owner/name}. */
    public record Target(String url, String repository, @DefaultValue(DEFAULT_BRANCH) String branch, Secret token) {
    }

    /** The webhook endpoint. */
    public record Webhook(Secret secret, @DefaultValue(DEFAULT_MAX_BODY_BYTES) long maxBodyBytes) {
    }

    /**
     * The dashboard: the one GitHub login (and optionally its numeric account id) that may sign in, the OAuth App
     * and the folder of the built UI. The two GitHub addresses have fixed defaults; only a test points them at a fake.
     */
    public record Dashboard(@DefaultValue("false") boolean enabled, String allowedLogin, String allowedId,
            String clientId,
            Secret clientSecret, @DefaultValue("https://github.com") String githubUrl,
            @DefaultValue("https://api.github.com") String githubApiUrl,
            @DefaultValue(DEFAULT_DASHBOARD_FILES) String files) {
    }

    /** The PostgreSQL database of the deployment history; mb2e uses only its own schema. */
    public record Database(String url, String user, Secret password,
            @DefaultValue(DEFAULT_DB_SCHEMA) String schema) {
    }

    /** The queue that receives the video snapshots when the operator sets no other name. */
    public static final String DEFAULT_VIDEO_QUEUE = "mb2e.video.snapshots";

    /** The hand-over of the video candidates to the video engine: the broker, its login and the queue. */
    public record Video(@DefaultValue("false") boolean enabled, String brokerUrl, String brokerUser,
            Secret brokerPassword, @DefaultValue(DEFAULT_VIDEO_QUEUE) String queue) {
    }

    /** The author of the target commits and the time budget of a network command. */
    public record Git(String userName, String userEmail,
            @DefaultValue(DEFAULT_NETWORK_TIMEOUT_SECONDS) int networkTimeoutSeconds) {
    }
}
