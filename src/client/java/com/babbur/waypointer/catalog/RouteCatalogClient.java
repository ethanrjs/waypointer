package com.babbur.waypointer.catalog;

import com.babbur.waypointer.core.CatalogRouteProvenance;
import com.babbur.waypointer.debug.DebugSignals;
import com.babbur.waypointer.update.WaypointerUserAgent;
import com.babbur.waypointer.util.BoundedBody;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;

public final class RouteCatalogClient implements MinecraftAccountLinker.Api {
    static final URI PRODUCTION_API = URI.create("https://waypointermod.com/api/");
    private static final String PRODUCTION_AUDIENCE =
            CatalogRequestSigner.PRODUCTION_AUDIENCE;
    /** One page of the public catalog: up to {@link CatalogJson#MAX_ROUTES} summaries. */
    static final int MAX_PAGE_BYTES = 256 * 1024;
    /** A route's map preview, at most {@code CatalogJson.MAX_PREVIEW_POINTS} points. */
    static final int MAX_PREVIEW_BYTES = 256 * 1024;
    /** One route with its code. */
    static final int MAX_ROUTE_BYTES = 512 * 1024;
    /**
     * Every route of an account in one answer (the endpoint has no paging): up to
     * {@link CatalogJson#MAX_PUBLISHER_ROUTES} summaries whose title and description may be
     * four-byte characters throughout, about 3 KB each at worst.
     */
    static final int MAX_PUBLISHER_ROUTES_BYTES = 1024 * 1024;
    /** Answers that carry one route summary or less: publish, update, delete, link, challenge. */
    static final int MAX_SMALL_RESPONSE_BYTES = 64 * 1024;
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    /** The request timeout plus slack for connecting and reading a body that is still arriving. */
    private static final Duration RESPONSE_TIMEOUT = REQUEST_TIMEOUT.plusSeconds(2);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final int MAX_SEARCH_CODE_POINTS = 80;
    static final String INSTALL_TOKEN_HEADER = "X-Waypointer-Install-Token";
    public static final List<String> SORTS =
            List.of("recommended", "popular", "newest", "updated", "waypoints", "name");

    interface Transport {
        CompletableFuture<Response> send(HttpRequest request, int maximumBytes);
    }

    record Response(int status, String contentType, byte[] body) {
    }

    private final URI apiRoot;
    private final String signatureAudience;
    private final Transport transport;
    private final String userAgent;

    public RouteCatalogClient(String version) {
        this(PRODUCTION_API, new HttpTransport(), WaypointerUserAgent.forVersion(version));
    }

    public static RouteCatalogClient production() {
        return Production.CLIENT;
    }

    /** Created on first use, once: class initialisation is the lock. */
    private static final class Production {
        private static final RouteCatalogClient CLIENT =
                new RouteCatalogClient(WaypointerUserAgent.modVersion());
    }

    RouteCatalogClient(URI apiRoot, Transport transport, String userAgent) {
        this(apiRoot, transport, userAgent, PRODUCTION_AUDIENCE);
    }

    RouteCatalogClient(
            URI apiRoot, Transport transport, String userAgent,
            String signatureAudience) {
        this.apiRoot = requireApiRoot(apiRoot);
        this.transport = transport;
        this.userAgent = userAgent;
        this.signatureAudience = requireSignatureAudience(signatureAudience);
    }

    public CompletableFuture<CatalogPage> listRoutes() {
        return listRoutes(null, null, null);
    }

    public CompletableFuture<CatalogPage> listRoutes(
            String query, String zone, String cursor) {
        return listRoutes(query, zone, null, null, cursor);
    }

    public CompletableFuture<CatalogPage> listRoutes(
            String query, String zone, String tag, String sort, String cursor) {
        return orFailed(() -> {
            StringBuilder relative = new StringBuilder("routes?limit=").append(CatalogJson.MAX_ROUTES);
            appendQuery(relative, "q", normalizeSearch(query));
            appendQuery(relative, "zone", normalizeZone(zone));
            appendQuery(relative, "tag", normalizeTag(tag));
            appendQuery(relative, "sort", normalizeSort(sort));
            appendQuery(relative, "cursor", normalizeCursor(cursor));
            HttpRequest request = request(relative.toString()).GET().build();
            return sendJson(request, MAX_PAGE_BYTES, 200, CatalogJson::parsePage);
        });
    }

    public CompletableFuture<CatalogRoutePreviewData> getRoutePreview(String routeId) {
        return getRoutePreview(routeId, 0);
    }

    /**
     * The map preview of one route version. Naming the version lets the catalog serve it from
     * its edge cache; 0 asks for whatever is current.
     */
    public CompletableFuture<CatalogRoutePreviewData> getRoutePreview(String routeId, int version) {
        return orFailed(() -> {
            requireRouteId(routeId);
            String path = "routes/" + routeId + "/preview" + (version > 0 ? "?v=" + version : "");
            HttpRequest request = request(path).GET().build();
            return sendJson(request, MAX_PREVIEW_BYTES, 200, CatalogJson::parsePreview);
        });
    }

    public CompletableFuture<CatalogRouteDetails> getRoute(String routeId) {
        return getRoute(routeId, MAX_ROUTE_BYTES);
    }

    /** Speculative reads stop at 64 KiB even if a summary understates the route size. */
    public CompletableFuture<CatalogRouteDetails> getSmallRoute(String routeId) {
        return getRoute(routeId, MAX_SMALL_RESPONSE_BYTES);
    }

    private CompletableFuture<CatalogRouteDetails> getRoute(String routeId, int maximumBytes) {
        return orFailed(() -> {
            requireRouteId(routeId);
            HttpRequest request = request("routes/" + routeId).GET().build();
            return sendJson(request, maximumBytes, 200, json -> {
                CatalogRouteDetails details = CatalogJson.parseDetails(json);
                if (!routeId.equals(details.summary().id())) {
                    throw new CatalogApiException(200, "route_id_mismatch",
                            "The catalog returned a different route than requested.");
                }
                return details;
            });
        });
    }

    /**
     * Publishes a payload made by {@link CatalogProtocol#prepareCatalogPayload}. {@code bodySent}
     * (may be null) runs at most once, on an HTTP thread, when the whole request body has been
     * handed to the network; the catalog's review happens after that, before it answers.
     */
    CompletableFuture<CatalogPublishReceipt> publishPreparedRoute(
            CatalogPublishRequest publish,
            PublisherIdentity identity,
            CatalogProtocol.PreparedCatalogPayload prepared,
            Runnable bodySent) {
        return orFailed(() -> {
            requireArgument(publish != null, "Publish request is required");
            requireIdentity(identity);
            CatalogProtocol.PublishExpectation expectation =
                    CatalogProtocol.validatePreparedPublishRequest(publish, identity, prepared);
            byte[] body = CatalogJson.publishBody(publish).getBytes(StandardCharsets.UTF_8);
            HttpRequest.Builder builder = request("routes")
                    .header("Content-Type", "application/json")
                    .POST(bodyPublisher(body, bodySent));
            addSignature(builder, identity, "POST", "/api/routes", body);
            return sendJson(builder.build(), MAX_SMALL_RESPONSE_BYTES, 201,
                    json -> CatalogProtocol.validatePublishResponse(
                            CatalogJson.parsePublishResult(json), publish, identity, expectation));
        });
    }

    @Override
    public String signatureAudience() {
        return signatureAudience;
    }

    public String apiRoot() {
        return apiRoot.toString();
    }

    public CompletableFuture<Void> deleteRoute(
            String routeId, PublisherIdentity identity) {
        return orFailed(() -> {
            requireRouteId(routeId);
            requireIdentity(identity);
            HttpRequest.Builder builder = request("routes/" + routeId).DELETE();
            addSignature(builder, identity, "DELETE", "/api/routes/" + routeId, new byte[0]);
            return sendEmpty(builder.build(), 204);
        });
    }

    public CompletableFuture<CatalogRouteSummary> updateRoute(
            String routeId, CatalogRouteUpdate update, PublisherIdentity identity) {
        return updateRoute(routeId, update, identity, null);
    }

    /** Like a publish, {@code bodySent} runs at most once when the body has left the client. */
    public CompletableFuture<CatalogRouteSummary> updateRoute(
            String routeId, CatalogRouteUpdate update, PublisherIdentity identity, Runnable bodySent) {
        return orFailed(() -> {
            requireRouteId(routeId);
            requireIdentity(identity);
            requireArgument(update != null && !update.isEmpty(), "Route update has no changes");
            byte[] body = CatalogJson.updateBody(update).getBytes(StandardCharsets.UTF_8);
            HttpRequest.Builder builder = request("routes/" + routeId)
                    .header("Content-Type", "application/json")
                    .method("PATCH", bodyPublisher(body, bodySent));
            addSignature(builder, identity, "PATCH", "/api/routes/" + routeId, body);
            return sendJson(builder.build(), MAX_SMALL_RESPONSE_BYTES, 200,
                    json -> confirmedUpdate(json, routeId, identity));
        });
    }

    /**
     * An administrator's edit of a route someone else published: signed like the owner's, but the
     * route keeps its publisher, so only the route id is checked in the reply.
     */
    public CompletableFuture<CatalogRouteSummary> updateRouteAsAdmin(
            String routeId, CatalogRouteUpdate update, PublisherIdentity identity, Runnable bodySent) {
        return orFailed(() -> {
            requireRouteId(routeId);
            requireIdentity(identity);
            requireArgument(update != null && !update.isEmpty(), "Route update has no changes");
            byte[] body = CatalogJson.updateBody(update).getBytes(StandardCharsets.UTF_8);
            HttpRequest.Builder builder = request("routes/" + routeId)
                    .header("Content-Type", "application/json")
                    .method("PATCH", bodyPublisher(body, bodySent));
            addSignature(builder, identity, "PATCH", "/api/routes/" + routeId, body);
            return sendJson(builder.build(), MAX_SMALL_RESPONSE_BYTES, 200, json -> {
                CatalogRouteSummary route;
                try {
                    route = CatalogJson.parseRouteResponse(json);
                } catch (RuntimeException failure) {
                    throw new CatalogApiException(200, "invalid_response", "The catalog returned an invalid route.");
                }
                if (!routeId.equals(route.id())) {
                    throw new CatalogApiException(200, "invalid_response", "The catalog confirmed a different route.");
                }
                return route;
            });
        });
    }

    /**
     * Whether the catalog lets this publisher manage other people's routes. A signed GET with an
     * empty body; a catalog without the check answers no.
     */
    public CompletableFuture<Boolean> checkAdmin(PublisherIdentity identity) {
        return orFailed(() -> {
            requireIdentity(identity);
            HttpRequest.Builder builder = request("publisher/admin").GET();
            addSignature(builder, identity, "GET", "/api/publisher/admin", new byte[0]);
            return sendJson(builder.build(), MAX_SMALL_RESPONSE_BYTES, 200, CatalogJson::parseAdminStatus);
        });
    }

    private static CatalogRouteSummary confirmedUpdate(
            String json, String routeId, PublisherIdentity identity) {
        try {
            CatalogRouteSummary route = CatalogJson.parseRouteResponse(json);
            if (!routeId.equals(route.id())) {
                throw new CatalogApiException(200, "invalid_response",
                        "The catalog confirmed a different route.");
            }
            if (!identity.accountPublisherId().equals(route.publisherId())) {
                throw new CatalogApiException(200, "invalid_response",
                        "The catalog confirmed a different publisher.");
            }
            return route;
        } catch (RuntimeException failure) {
            DebugSignals.recordCatalogFailure("PATCH", 200, "invalid_response");
            if (failure instanceof CatalogApiException) throw failure;
            throw new CatalogApiException(200, "invalid_response", "The catalog returned an invalid route.");
        }
    }

    /**
     * Every active route (public and unlisted) of the account this device is linked to, newest
     * first, including routes published from other computers. A signed GET with an empty body.
     */
    @Override
    public CompletableFuture<List<CatalogRouteSummary>> listPublisherRoutes(PublisherIdentity identity) {
        return orFailed(() -> {
            requireIdentity(identity);
            HttpRequest.Builder builder = request("publisher/routes").GET();
            addSignature(builder, identity, "GET", "/api/publisher/routes", new byte[0]);
            return sendJson(builder.build(), MAX_PUBLISHER_ROUTES_BYTES, 200,
                    CatalogJson::parsePublisherRoutes);
        });
    }

    /** Asks the catalog for a one-time server ID to prove the Minecraft account against. */
    @Override
    public CompletableFuture<String> requestMinecraftChallenge(PublisherIdentity identity) {
        return orFailed(() -> {
            requireIdentity(identity);
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            HttpRequest.Builder builder = request("publisher/minecraft/challenge")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
            addSignature(builder, identity, "POST", "/api/publisher/minecraft/challenge", body);
            return sendJson(builder.build(), MAX_SMALL_RESPONSE_BYTES, 200,
                    CatalogJson::parseMinecraftChallenge);
        });
    }

    /**
     * Sends the offline-verifiable account proof and asks the catalog to map this device to that
     * Minecraft account. {@code sessionName} is only remembered locally, to notice a rename.
     */
    @Override
    public CompletableFuture<MinecraftLink> linkMinecraftAccount(
            PublisherIdentity identity, MinecraftLinkProof proof, String sessionName) {
        return orFailed(() -> {
            requireIdentity(identity);
            byte[] body = CatalogJson.minecraftLinkBody(proof).getBytes(StandardCharsets.UTF_8);
            HttpRequest.Builder builder = request("publisher/minecraft/link")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body));
            addSignature(builder, identity, "POST", "/api/publisher/minecraft/link", body);
            return sendJson(builder.build(), MAX_SMALL_RESPONSE_BYTES, 200,
                    json -> CatalogJson.parseMinecraftLink(json, sessionName, Instant.now()));
        });
    }

    /**
     * Counts an install. {@code installToken} (may be null) lets the catalog count repeats from
     * this device once; it is not a credential.
     */
    public CompletableFuture<Void> recordInstall(String routeId, String installToken) {
        return orFailed(() -> {
            requireRouteId(routeId);
            HttpRequest.Builder builder = request("routes/" + routeId + "/install")
                    .POST(HttpRequest.BodyPublishers.noBody());
            if (installToken != null && !installToken.isBlank()) {
                builder.header(INSTALL_TOKEN_HEADER, installToken);
            }
            return sendEmpty(builder.build(), 204);
        });
    }

    /** Whatever {@code call} throws before its request is sent fails the returned future instead. */
    private static <T> CompletableFuture<T> orFailed(Supplier<CompletableFuture<T>> call) {
        try {
            return call.get();
        } catch (RuntimeException invalid) {
            return CompletableFuture.failedFuture(invalid);
        }
    }

    /** {@code source.thenApply(map)}, except that cancelling the result also cancels {@code source}. */
    static <T, R> CompletableFuture<R> thenApplyCancelling(
            CompletableFuture<T> source, Function<? super T, ? extends R> map) {
        CompletableFuture<R> mapped = source.thenApply(map);
        mapped.whenComplete((ignored, failure) -> {
            if (mapped.isCancelled()) source.cancel(true);
        });
        return mapped;
    }

    private HttpRequest.Builder request(String relative) {
        return HttpRequest.newBuilder(apiRoot.resolve(relative))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("User-Agent", userAgent);
    }

    private <T> CompletableFuture<T> sendJson(
            HttpRequest request, int maximumBytes, int expectedStatus, Function<String, T> parse) {
        return send(request, maximumBytes, response -> {
            String json = new String(response.body(), StandardCharsets.UTF_8);
            if (response.status() != expectedStatus) {
                throw CatalogJson.parseError(response.status(), json);
            }
            String contentType = response.contentType() == null ? "" : response.contentType();
            if (!isJsonMediaType(contentType)) {
                throw new CatalogApiException(response.status(), "invalid_response",
                        "The catalog returned non-JSON data.");
            }
            return parse.apply(json);
        });
    }

    private CompletableFuture<Void> sendEmpty(HttpRequest request, int expectedStatus) {
        return send(request, MAX_SMALL_RESPONSE_BYTES, response -> {
            if (response.status() != expectedStatus) {
                String json = new String(response.body(), StandardCharsets.UTF_8);
                throw CatalogJson.parseError(response.status(), json);
            }
            return (Void) null;
        });
    }

    /**
     * Sends {@code request} and maps its answer. The returned future is the only stage: when it
     * times out after {@link #RESPONSE_TIMEOUT} or its caller cancels it, the exchange itself is
     * cancelled, so the connection does not keep running in the background.
     */
    private <T> CompletableFuture<T> send(
            HttpRequest request, int maximumBytes, Function<Response, T> map) {
        CompletableFuture<Response> network = transport.send(request, maximumBytes);
        CompletableFuture<T> result = network.thenApply(map)
                .orTimeout(RESPONSE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        result.whenComplete((ignored, failure) -> {
            if (failure == null) return;
            network.cancel(true);
            if (!(failure instanceof CancellationException)) recordFailure(request, failure);
        });
        return result;
    }

    private static boolean isJsonMediaType(String contentType) {
        int separator = contentType.indexOf(';');
        String mediaType = (separator < 0 ? contentType : contentType.substring(0, separator))
                .trim().toLowerCase(Locale.ROOT);
        return mediaType.equals("application/json")
                || (mediaType.startsWith("application/") && mediaType.endsWith("+json"));
    }

    private static void recordFailure(HttpRequest request, Throwable failure) {
        Throwable cause = CatalogErrors.unwrap(failure);
        int status = cause instanceof CatalogApiException api ? api.status() : 0;
        String code = cause instanceof CatalogApiException api ? api.code()
                : cause instanceof TimeoutException ? "timeout" : "transport_error";
        DebugSignals.recordCatalogFailure(request.method(), status, code);
        // A route without a stored preview answers 404 here and is then decoded instead.
        String path = request.uri().getPath();
        if (path == null || !path.endsWith("/preview")) {
            CatalogFailures.record(request.method() + " request", path, cause);
        }
    }

    private static HttpRequest.BodyPublisher bodyPublisher(byte[] body, Runnable bodySent) {
        HttpRequest.BodyPublisher bytes = HttpRequest.BodyPublishers.ofByteArray(body);
        return bodySent == null ? bytes : new SentSignalBodyPublisher(bytes, bodySent);
    }

    private void addSignature(
            HttpRequest.Builder builder, PublisherIdentity identity,
            String method, String path, byte[] body) {
        for (Map.Entry<String, String> header : CatalogRequestSigner.sign(
                identity, signatureAudience, method, path, body).entrySet()) {
            builder.header(header.getKey(), header.getValue());
        }
    }

    private static void appendQuery(StringBuilder relative, String name, String value) {
        if (value == null) return;
        relative.append('&').append(name).append('=').append(
                URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20"));
    }

    private static String normalizeSearch(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        requireArgument(trimmed.codePointCount(0, trimmed.length()) <= MAX_SEARCH_CODE_POINTS,
                "Catalog search is too long");
        return trimmed;
    }

    private static String normalizeZone(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        requireArgument(CatalogIds.zoneId(trimmed), "Invalid catalog zone ID");
        return trimmed;
    }

    private static String normalizeTag(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        requireArgument(CatalogIds.TAG.matcher(trimmed).matches(), "Invalid catalog tag");
        return trimmed;
    }

    private static String normalizeSort(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        return SORTS.contains(trimmed) && !trimmed.equals("recommended") ? trimmed : null;
    }

    private static String normalizeCursor(String value) {
        if (value == null || value.isBlank()) return null;
        String trimmed = value.trim();
        requireArgument(CatalogIds.CURSOR.matcher(trimmed).matches(), "Invalid catalog cursor");
        return trimmed;
    }

    private static URI requireApiRoot(URI uri) {
        requireArgument(uri != null, "Catalog API must use a plain HTTPS origin");
        return URI.create(CatalogRouteProvenance.normalizeApiRoot(uri.toString()));
    }

    private static String requireSignatureAudience(String audience) {
        requireArgument(audience != null && CatalogIds.SIGNATURE_AUDIENCE.matcher(audience).matches(),
                "Invalid catalog signature audience");
        return audience;
    }

    public static boolean isValidRouteId(String routeId) {
        return CatalogIds.routeId(routeId);
    }

    private static void requireRouteId(String routeId) {
        requireArgument(isValidRouteId(routeId), "Invalid catalog route ID");
    }

    private static void requireIdentity(PublisherIdentity identity) {
        requireArgument(identity != null, "Publisher identity is required");
    }

    private static void requireArgument(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }

    private static final class HttpTransport implements Transport {
        // One client for the whole game session: its pooled HTTP/2 connection makes every
        // catalog screen after the first skip DNS, TCP and TLS.
        private static final HttpClient SHARED = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        private final HttpClient client = SHARED;

        @Override
        public CompletableFuture<Response> send(HttpRequest request, int maximumBytes) {
            return thenApplyCancelling(client.sendAsync(request, BoundedBody.handler(maximumBytes,
                            () -> new IllegalStateException("Catalog response is too large"))),
                    response -> new Response(
                            response.statusCode(),
                            response.headers().firstValue("Content-Type").orElse(""),
                            response.body()));
        }
    }
}
