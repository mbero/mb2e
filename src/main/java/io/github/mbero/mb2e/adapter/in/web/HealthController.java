package io.github.mbero.mb2e.adapter.in.web;

import org.springframework.http.MediaType;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * Answers the health probe. A refused or failed deployment never makes the state {@code down}:
 * a restart does not repair a wrong note or a wrong token. The answer shows no path, URL or detail,
 * only the commit of the running image, or {@code dev} outside an image.
 */
public class HealthController {

    /** The JSON answer: the state of the service, its version and the newest finished deployment, or null. */
    record Health(String status, String version, LastDeploy lastDeploy) {
    }

    /** The newest deployment: its outcome, its finish time and its trace id. */
    record LastDeploy(String outcome, String finishedAt, String traceId) {
    }

    private static final java.util.regex.Pattern COMMIT = java.util.regex.Pattern.compile("[0-9a-f]{40}");

    private final LatestDeploy history;
    private final String version;

    /** Creates the probe; {@code version} is the commit of the image, and any other value shows as {@code dev}. */
    public HealthController(LatestDeploy history, String version) {
        this.history = history;
        this.version = version != null && COMMIT.matcher(version).matches() ? version : "dev";
    }

    public ServerResponse health() {
        LastDeploy last = history.last().map(item -> new LastDeploy(item.report().outcome(),
                item.finishedAt().toString(), item.report().traceId())).orElse(null);
        return ServerResponse.ok().contentType(MediaType.APPLICATION_JSON).body(new Health("up", version, last));
    }
}
