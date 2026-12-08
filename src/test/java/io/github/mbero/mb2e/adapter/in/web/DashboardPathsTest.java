package io.github.mbero.mb2e.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class DashboardPathsTest {

    @Test
    void theCookieGoesOnlyToTheDashboardAndItsApi() {
        assertThat(DashboardPaths.needsCsrfCookie("/dashboard")).isTrue();
        assertThat(DashboardPaths.needsCsrfCookie("/dashboard/denied")).isTrue();
        assertThat(DashboardPaths.needsCsrfCookie("/api/me")).isTrue();
        assertThat(DashboardPaths.needsCsrfCookie("/dashboardx")).isFalse();
        assertThat(DashboardPaths.needsCsrfCookie("/healthz")).isFalse();
        assertThat(DashboardPaths.needsCsrfCookie("/webhook/github")).isFalse();
        assertThat(DashboardPaths.needsCsrfCookie(null)).isFalse();
    }

    @Test
    void onlyAStateChangingRequestToTheApiNeedsTheToken() {
        assertThat(DashboardPaths.needsCsrfToken(new MockHttpServletRequest("POST", "/api/logout"))).isTrue();
        assertThat(DashboardPaths.needsCsrfToken(new MockHttpServletRequest("DELETE", "/api/x"))).isTrue();
        assertThat(DashboardPaths.needsCsrfToken(new MockHttpServletRequest("GET", "/api/me"))).isFalse();
        assertThat(DashboardPaths.needsCsrfToken(new MockHttpServletRequest("HEAD", "/api/me"))).isFalse();
        assertThat(DashboardPaths.needsCsrfToken(new MockHttpServletRequest("POST", "/webhook/github"))).isFalse();
        assertThat(DashboardPaths.needsCsrfToken(new MockHttpServletRequest("POST", "/no-such-path"))).isFalse();
        assertThat(DashboardPaths.needsCsrfToken(new MockHttpServletRequest("POST", null))).isFalse();
    }
}
