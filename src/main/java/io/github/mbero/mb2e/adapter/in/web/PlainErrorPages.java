package io.github.mbero.mb2e.adapter.in.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.boot.autoconfigure.web.servlet.error.ErrorViewResolver;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.View;

/**
 * Answers a browser error with a short HTML page that names only the status, for example "404 Not Found".
 * Without it, Spring looks for a view named {@code error}, finds none and logs a stack trace for each request.
 */
public final class PlainErrorPages implements ErrorViewResolver {

    @Override
    public ModelAndView resolveErrorView(HttpServletRequest request, HttpStatus status, Map<String, Object> model) {
        ModelAndView page = new ModelAndView(page(status.value() + " " + status.getReasonPhrase()));
        page.setStatus(status);
        return page;
    }

    private static View page(String title) {
        String html = "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><title>" + title
                + "</title></head><body><h1>" + title + "</h1></body></html>";
        return new View() {
            @Override
            public String getContentType() {
                return "text/html;charset=UTF-8";
            }

            @Override
            public void render(Map<String, ?> model, HttpServletRequest request,
                    HttpServletResponse response) throws IOException {
                response.setContentType(getContentType());
                response.getOutputStream().write(html.getBytes(StandardCharsets.UTF_8));
            }
        };
    }
}
