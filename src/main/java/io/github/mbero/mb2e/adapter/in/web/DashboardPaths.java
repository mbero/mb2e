package io.github.mbero.mb2e.adapter.in.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;

/** Names the paths of the dashboard that take part in the CSRF protection of its single-page app. */
public final class DashboardPaths {

    private static final String API = "/api/";
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private DashboardPaths() {
    }

    /** Tells whether a response to {@code path} hands out the {@code XSRF-TOKEN} cookie. */
    public static boolean needsCsrfCookie(String path) {
        return path != null && (path.equals("/dashboard") || path.startsWith("/dashboard/") || path.startsWith(API));
    }

    /** Tells whether a request must carry the CSRF token: a request that changes state in the dashboard API. */
    public static boolean needsCsrfToken(HttpServletRequest request) {
        String path = request.getRequestURI();
        return !SAFE_METHODS.contains(request.getMethod()) && path != null && path.startsWith(API);
    }
}
