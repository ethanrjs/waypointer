package com.babbur.waypointer.update;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;

/** The one HTTP client for update checks and downloads: pooled connections, no redirects. */
final class UpdateHttp {
    static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private UpdateHttp() {
    }

    static HttpRequest.Builder githubHeaders(HttpRequest.Builder request) {
        return request.header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28");
    }
}
