package com.babbur.waypointer.update;

import com.babbur.waypointer.util.BoundedBody;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/** Reads the GitHub release listing to tell a player how far behind their version is. */
final class GitHubReleaseClient {

    private static final int PAGE_SIZE = 100;
    private static final int MAX_PAGES = 10;
    private static final int MAX_PAGE_BYTES = 4 * 1024 * 1024;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(8);
    private static final String RELEASES_ENDPOINT =
            "https://api.github.com/repos/ethanrjs/waypointer/releases";

    private final URI releasesEndpoint;
    private final Transport transport;
    private final String userAgent;

    GitHubReleaseClient(String currentVersion) {
        this(currentVersion, URI.create(RELEASES_ENDPOINT), request -> UpdateHttp.CLIENT
                .sendAsync(request, BoundedBody.handler(MAX_PAGE_BYTES,
                        () -> new IllegalStateException("GitHub release page is too large")))
                .thenApply(response -> new Response(response.statusCode(),
                        new String(response.body(), StandardCharsets.UTF_8))));
    }

    GitHubReleaseClient(String currentVersion, URI releasesEndpoint, Transport transport) {
        this.releasesEndpoint = releasesEndpoint;
        this.transport = transport;
        userAgent = WaypointerUserAgent.forVersion(currentVersion);
    }

    /**
     * The newest stable release, if it is newer than {@code currentVersion}. A version that is not
     * a plain release number (a development or pre-release build) is never checked.
     */
    CompletableFuture<Optional<AvailableUpdate>> findUpdate(String currentVersion) {
        if (StableVersion.parse(currentVersion).isEmpty()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        GitHubReleaseIndex.Releases releases = new GitHubReleaseIndex.Releases();
        return fetchPage(1, releases).thenApply(ignored -> releases.findUpdate(currentVersion));
    }

    private CompletableFuture<Void> fetchPage(int page, GitHubReleaseIndex.Releases releases) {
        URI uri = URI.create(releasesEndpoint + "?per_page=" + PAGE_SIZE + "&page=" + page);
        HttpRequest request = UpdateHttp.githubHeaders(HttpRequest.newBuilder(uri))
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", userAgent)
                .GET()
                .build();

        return transport.send(request)
                .thenCompose(response -> {
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        return CompletableFuture.failedFuture(new IllegalStateException(
                                "GitHub returned HTTP " + response.statusCode()));
                    }
                    if (releases.add(response.body()) < PAGE_SIZE) {
                        return CompletableFuture.completedFuture(null);
                    }
                    if (page >= MAX_PAGES) {
                        // Newest first: what was read is enough unless the install is older still.
                        return CompletableFuture.completedFuture(null);
                    }
                    return fetchPage(page + 1, releases);
                });
    }

    @FunctionalInterface
    interface Transport {
        CompletableFuture<Response> send(HttpRequest request);
    }

    record Response(int statusCode, String body) {
    }
}
