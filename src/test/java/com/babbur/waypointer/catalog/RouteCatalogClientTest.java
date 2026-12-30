package com.babbur.waypointer.catalog;

import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.debug.DebugSignals;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Flow;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RouteCatalogClientTest {
    private static final String ID = "Abcdefghijklmnopqrstuv";
    private static final CatalogProtocol.PreparedCatalogPayload PREPARED =
            CatalogProtocol.prepareCatalogPayload(List.of(catalogRoute()));
    private static final String PAYLOAD = PREPARED.payload();

    @Test
    void malformedUpdateReceiptRecordsSuccessfulHttpWithInvalidResponse() {
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", "{\"route\":{}}".getBytes(StandardCharsets.UTF_8)));
        CompletionException failure = assertThrows(CompletionException.class, () -> client(transport).updateRoute(ID,
                CatalogRouteUpdate.metadata(null, null, CatalogPublishRequest.Visibility.UNLISTED),
                PublisherIdentity.generate(Instant.EPOCH)).join());
        assertEquals("invalid_response", assertInstanceOf(CatalogApiException.class, failure.getCause()).code());
        assertEquals(new DebugSignals.CatalogFailure("PATCH", 200, "invalid_response"),
                DebugSignals.catalogFailure());
    }

    @Test
    void failedUpdateRecordsOnlySafeMethodStatusAndCode() {
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                403, "application/json", "{\"error\":{\"code\":\"route_not_found\",\"message\":\"private detail\"}}"
                        .getBytes(StandardCharsets.UTF_8)));
        assertThrows(CompletionException.class, () -> client(transport).updateRoute(ID,
                CatalogRouteUpdate.metadata(null, null, CatalogPublishRequest.Visibility.UNLISTED),
                PublisherIdentity.generate(Instant.EPOCH)).join());
        assertEquals(new DebugSignals.CatalogFailure("PATCH", 403, "route_not_found"),
                DebugSignals.catalogFailure());
        DebugSignals.recordCatalogFailure("private method", 500, "private token=secret");
        assertEquals(new DebugSignals.CatalogFailure("REQUEST", 500, "unknown"),
                DebugSignals.catalogFailure());
    }

    @Test
    void listUsesBoundedJsonRequestAndParsesRoutes() {
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json; charset=utf-8", ("""
                {"routes":[{
                  "id":"Abcdefghijklmnopqrstuv","title":"Route",
                  "zoneId":"hub","zoneLabel":"Hub",
                  "waypointCount":1,"groupCount":1,"codecVersion":8
                }],"hasMore":false}
                """).getBytes(StandardCharsets.UTF_8)));
        RouteCatalogClient client = client(transport);

        CatalogPage page = client.listRoutes().join();

        assertEquals(1, page.routes().size());
        assertEquals("https://catalog.example/api/routes?limit=50",
                transport.request.uri().toString());
        assertEquals("application/json",
                transport.request.headers().firstValue("Accept").orElseThrow());
        assertEquals(RouteCatalogClient.MAX_PAGE_BYTES, transport.maximumBytes);
    }

    @Test
    void rejectsJsonpMediaType() {
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/jsonp", "{\"routes\":[]}".getBytes(StandardCharsets.UTF_8)));
        CompletionException error = assertThrows(CompletionException.class,
                () -> client(transport).listRoutes("", "", null).join());
        CatalogApiException cause = (CatalogApiException) error.getCause();
        assertEquals("invalid_response", cause.code());
    }

    @Test
    void listEncodesServerFiltersAndCursor() {
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", "{\"routes\":[]}".getBytes(StandardCharsets.UTF_8)));
        RouteCatalogClient client = client(transport);

        client.listRoutes(" magma & coal ", " CRYSTAL_HOLLOWS ", "eyJwYWdlIjoyfQ").join();

        assertEquals(
                "https://catalog.example/api/routes?limit=50&q=magma%20%26%20coal"
                        + "&zone=crystal_hollows&cursor=eyJwYWdlIjoyfQ",
                transport.request.uri().toString());
    }

    @Test
    void listSendsTagAndSortButKeepsTheDefaultOrderUrlUnchanged() {
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", "{\"routes\":[]}".getBytes(StandardCharsets.UTF_8)));
        RouteCatalogClient client = client(transport);

        client.listRoutes("gems", null, "Mining-Cult", "popular", null).join();
        assertEquals("https://catalog.example/api/routes?limit=50&q=gems&tag=mining-cult&sort=popular",
                transport.request.uri().toString());
        client.listRoutes(null, "hub", null, "recommended", null).join();
        assertEquals("https://catalog.example/api/routes?limit=50&zone=hub", transport.request.uri().toString());
        client.listRoutes(null, null, null, "sideways", null).join();
        assertEquals("https://catalog.example/api/routes?limit=50", transport.request.uri().toString());
        assertInvalidArgument(client.listRoutes(null, null, "Not A Tag", null, null));
    }

    @Test
    void previewReadsTheLightEndpoint() {
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", ("{\"version\":3,\"totalPoints\":2,\"truncated\":false,"
                + "\"groups\":[{\"kind\":\"regular\",\"points\":[[1,70,-2,16711680,0],[5,71,3,255,1]]}]}")
                .getBytes(StandardCharsets.UTF_8)));

        CatalogRoutePreviewData preview = client(transport).getRoutePreview("Abcdefghijklmnopqrstuv").join();

        assertEquals("https://catalog.example/api/routes/Abcdefghijklmnopqrstuv/preview",
                transport.request.uri().toString());
        assertEquals(3, preview.version());
        assertEquals(1, preview.groups().size());
        assertEquals(new CatalogRoutePreviewData.Point(5, 71, 3, 0x0000FF, true),
                preview.groups().getFirst().points().get(1));

        client(transport).getRoutePreview("Abcdefghijklmnopqrstuv", 3).join();
        assertEquals("https://catalog.example/api/routes/Abcdefghijklmnopqrstuv/preview?v=3",
                transport.request.uri().toString());
    }

    @Test
    void listRejectsInvalidFiltersBeforeNetworkAccess() {
        RecordingTransport transport = new RecordingTransport(null);
        RouteCatalogClient client = client(transport);

        assertInvalidArgument(client.listRoutes("route", "../admin", null));
        assertInvalidArgument(client.listRoutes("route", "hub", "bad cursor"));
        assertNull(transport.request);
    }

    @Test
    void invalidDetailsReturnFailedFuturesBeforeNetworkAccess() {
        RecordingTransport transport = new RecordingTransport(null);
        RouteCatalogClient client = client(transport);

        for (String invalidId : new String[] {"a", "../admin", null}) {
            CompletableFuture<CatalogRouteDetails> failure = assertDoesNotThrow(
                    () -> client.getRoute(invalidId));
            CompletionException joined = assertThrows(
                    CompletionException.class, failure::join);
            assertInstanceOf(IllegalArgumentException.class, joined.getCause());
        }
        assertNull(transport.request);
    }

    @Test
    void signedCallsReportInvalidArgumentsThroughTheFutureBeforeNetworkAccess() {
        RecordingTransport transport = new RecordingTransport(null);
        RouteCatalogClient client = client(transport);
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        CatalogRouteUpdate update = CatalogRouteUpdate.metadata(
                null, null, CatalogPublishRequest.Visibility.UNLISTED);

        for (CompletableFuture<?> invalid : List.<CompletableFuture<?>>of(
                client.deleteRoute("../admin", identity),
                client.deleteRoute(ID, null),
                client.updateRoute(null, update, identity),
                client.updateRoute(ID, update, null),
                client.updateRoute(ID, null, identity),
                client.listPublisherRoutes(null),
                client.recordInstall("a", null),
                client.publishPreparedRoute(null, identity, PREPARED, null))) {
            assertInvalidArgument(invalid);
        }
        assertNull(transport.request);
    }

    @Test
    void cancellingAResponseCancelsTheExchangeBehindIt() {
        CompletableFuture<String> exchange = new CompletableFuture<>();
        CompletableFuture<Integer> response = RouteCatalogClient.thenApplyCancelling(exchange, String::length);

        response.cancel(true);

        assertTrue(exchange.isCancelled());

        CompletableFuture<String> answered = new CompletableFuture<>();
        CompletableFuture<Integer> length = RouteCatalogClient.thenApplyCancelling(answered, String::length);
        answered.complete("four");
        assertEquals(4, length.join());
        assertFalse(answered.isCancelled());
    }

    @Test
    void speculativeRouteReadsUseASmallerTransportLimit() {
        var transport = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", ("""
                {"route":{"id":"Abcdefghijklmnopqrstuv","title":"Route",
                  "zoneId":"hub","zoneLabel":"Hub","waypointCount":1,
                  "groupCount":1,"codecVersion":9,"payload":"WP:test"}}
                """).getBytes(StandardCharsets.UTF_8)));
        var client = client(transport);
        assertEquals("WP:test", client.getSmallRoute(ID).join().payload());
        assertEquals(64 * 1024, transport.maximumBytes);
        client.getRoute(ID).join();
        assertEquals(RouteCatalogClient.MAX_ROUTE_BYTES, transport.maximumBytes);
    }

    @Test
    void detailsRejectAResponseForAnotherRoute() {
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", ("""
                {"route":{
                  "id":"Zbcdefghijklmnopqrstuv","title":"Other route",
                  "zoneId":"hub","zoneLabel":"Hub",
                  "waypointCount":1,"groupCount":1,"codecVersion":9,
                  "payload":"WP:test"
                }}
                """).getBytes(StandardCharsets.UTF_8)));
        RouteCatalogClient client = client(transport);

        Exception joined = assertThrows(Exception.class, () -> client.getRoute(ID).join());
        CatalogApiException failure = (CatalogApiException) joined.getCause();
        assertEquals("route_id_mismatch", failure.code());
    }

    @Test
    void exposesServerErrorCodeAndMessage() {
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                503, "application/json", ("""
                {"error":{"code":"publishing_disabled",
                "message":"Route publishing is unavailable."}}
                """).getBytes(StandardCharsets.UTF_8)));
        RouteCatalogClient client = client(transport);

        Exception joined = assertThrows(Exception.class, () -> client.getRoute(ID).join());
        CatalogApiException failure = (CatalogApiException) joined.getCause();
        assertEquals(503, failure.status());
        assertEquals("publishing_disabled", failure.code());
    }

    @Test
    void publishSignsTheExactJsonBody() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        RecordingTransport transport = publishTransport(identity, "Tester");
        RouteCatalogClient client = client(transport);
        CatalogPublishRequest request = new CatalogPublishRequest(
                PAYLOAD, "Route", "Description",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");

        CatalogPublishReceipt receipt = client.publishPreparedRoute(request, identity, PREPARED, null).join();
        CatalogPublishResult result = receipt.result();

        assertEquals(ID, result.route().id());
        assertEquals(List.of(), receipt.mismatches());
        assertEquals("POST", transport.request.method());
        assertEquals(identity.publisherId(), transport.request.headers()
                .firstValue("X-Waypointer-Publisher").orElseThrow());
        assertNotNull(transport.request.headers()
                .firstValue("X-Waypointer-Signature").orElse(null));
        assertTrue(transport.request.bodyPublisher().isPresent());
    }

    @Test
    void publishAcceptsItsOwnTitleAndDescriptionAfterTheResponseIsCleaned() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        String title = "Ro\u200Bute \u8DEF\u7DDA\u3000";
        String description = "Descr\u200Biption\u3000";
        String echoed = publishResponse(identity, "Tester")
                .replace("\"title\":\"Route\"", "\"title\":\"" + title + "\"")
                .replace("\"description\":\"Description\"", "\"description\":\"" + description + "\"");
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                201, "application/json", echoed.getBytes(StandardCharsets.UTF_8)));
        CatalogPublishRequest request = new CatalogPublishRequest(
                PAYLOAD, title, description, CatalogPublishRequest.Visibility.UNLISTED, "hub");

        CatalogPublishReceipt receipt = publish(transport, request, identity);

        assertEquals(ID, receipt.result().route().id());
        assertEquals(List.of(), receipt.mismatches());
    }

    @Test
    void preparedPublishUsesTheSameValidatedRequestPath() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        RecordingTransport transport = publishTransport(identity, "Tester");
        RouteCatalogClient client = client(transport);
        CatalogProtocol.PreparedCatalogPayload prepared =
                CatalogProtocol.prepareCatalogPayload(List.of(catalogRoute()));
        CatalogPublishRequest request = new CatalogPublishRequest(
                prepared.payload(), "Route", "Description",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");

        CatalogPublishReceipt receipt = client.publishPreparedRoute(
                request, identity, prepared, null).join();

        assertEquals(ID, receipt.result().route().id());
        assertEquals(CatalogProtocol.payloadHash(prepared.payload()),
                receipt.payloadSha256());
        assertEquals("POST", transport.request.method());
        assertNotNull(transport.request.headers()
                .firstValue("X-Waypointer-Signature").orElse(null));
    }

    @Test
    void preparedPublishSignalsOnceTheUnchangedBodyHasBeenTaken() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        CatalogProtocol.PreparedCatalogPayload prepared =
                CatalogProtocol.prepareCatalogPayload(List.of(catalogRoute()));
        CatalogPublishRequest request = new CatalogPublishRequest(
                prepared.payload(), "Route", "Description",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");
        RecordingTransport plain = publishTransport(identity, "Tester");
        client(plain).publishPreparedRoute(request, identity, prepared, null).join();
        RecordingTransport signalled = publishTransport(identity, "Tester");
        AtomicInteger sent = new AtomicInteger();

        client(signalled).publishPreparedRoute(request, identity, prepared, sent::incrementAndGet).join();

        assertEquals(0, sent.get(), "nothing has read the body yet");
        byte[] body = bodyOf(signalled.request);
        assertEquals(1, sent.get());
        assertArrayEquals(bodyOf(plain.request), body);
        assertEquals(body.length, signalled.request.bodyPublisher().orElseThrow().contentLength());
        assertValidSignature(signalled.request, identity, "POST", "/api/routes", body);
        bodyOf(signalled.request);
        assertEquals(1, sent.get(), "a resent body does not signal twice");
    }

    @Test
    void sentSignalWaitsForTheLastBufferAndSurvivesAFailingCallback() {
        AtomicInteger sent = new AtomicInteger();
        List<String> events = new ArrayList<>();
        HttpRequest.BodyPublisher publisher = new SentSignalBodyPublisher(
                HttpRequest.BodyPublishers.ofByteArray(new byte[]{1, 2, 3}),
                () -> {
                    events.add("signal");
                    sent.incrementAndGet();
                    throw new IllegalStateException("display went away");
                });
        AtomicReference<Flow.Subscription> subscription = new AtomicReference<>();
        publisher.subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override public void onSubscribe(Flow.Subscription value) { subscription.set(value); }
            @Override public void onNext(ByteBuffer item) { events.add("bytes:" + item.remaining()); }
            @Override public void onError(Throwable error) { events.add("error"); }
            @Override public void onComplete() { events.add("complete"); }
        });
        assertEquals(List.of(), events);

        subscription.get().request(1);

        assertEquals(List.of("bytes:3", "complete", "signal"), events);
        assertEquals(1, sent.get());
        assertEquals(3, publisher.contentLength());
    }

    @Test
    void preparedPublishRejectsChangedBytesBeforeNetworkAccess() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        CatalogPublishRequest changed = new CatalogPublishRequest(
                PAYLOAD + " ", "Route", "Description",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");
        RecordingTransport transport = new RecordingTransport(null);

        assertInvalidArgument(client(transport).publishPreparedRoute(changed, identity, PREPARED, null));
        assertNull(transport.request);
    }

    @Test
    void deleteSignsTheExactRoutePath() {
        RecordingTransport transport = emptyTransport();
        RouteCatalogClient client = client(transport);
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);

        client.deleteRoute(ID, identity).join();

        assertEquals("DELETE", transport.request.method());
        assertEquals("https://catalog.example/api/routes/" + ID,
                transport.request.uri().toString());
        assertValidSignature(transport.request, identity, "DELETE", "/api/routes/" + ID);
    }

    @Test
    void updateSignsThePatchBodyAndBindsTheConfirmedRoute() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        String json = """
                {"route":{
                  "id":"%s","title":"Renamed",
                  "description":"A longer description text.",
                  "authorName":"Tester","publisherId":"%s",
                  "publisherVerified":false,"visibility":"public",
                  "zoneId":"hub","zoneLabel":"Hub",
                  "waypointCount":1,"groupCount":1,"codecVersion":9,"version":3,
                  "downloads":12,
                  "createdAt":"2026-08-13T00:00:00Z","updatedAt":"2026-09-12T00:00:00Z",
                  "sharePath":"/r/%s"
                }}
                """.formatted(ID, identity.publisherId(), ID);
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", json.getBytes(StandardCharsets.UTF_8)));
        RouteCatalogClient client = client(transport);

        CatalogRouteSummary route = client.updateRoute(ID, CatalogRouteUpdate.metadata(
                "Renamed", "A longer description text.",
                CatalogPublishRequest.Visibility.PUBLIC), identity).join();

        assertEquals("PATCH", transport.request.method());
        assertEquals("https://catalog.example/api/routes/" + ID,
                transport.request.uri().toString());
        assertEquals("application/json",
                transport.request.headers().firstValue("Content-Type").orElseThrow());
        byte[] bodyBytes = bodyOf(transport.request);
        String body = new String(bodyBytes, StandardCharsets.UTF_8);
        assertTrue(body.contains("\"title\":\"Renamed\""));
        assertTrue(body.contains("\"visibility\":\"public\""));
        assertTrue(!body.contains("payload"));
        assertValidSignature(transport.request, identity, "PATCH", "/api/routes/" + ID, bodyBytes);
        assertEquals(3, route.version());
        assertEquals(12, route.downloads());
        assertEquals("Renamed", route.title());

        RecordingTransport wrongRoute = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", json.replace(ID, "Bbcdefghijklmnopqrstuv")
                        .getBytes(StandardCharsets.UTF_8)));
        CompletionException error = assertThrows(CompletionException.class, () ->
                client(wrongRoute).updateRoute(ID, CatalogRouteUpdate.replacePayload(PAYLOAD, "hub"), identity).join());
        assertEquals("invalid_response", ((CatalogApiException) error.getCause()).code());
        assertTrue(new String(bodyOf(wrongRoute.request), StandardCharsets.UTF_8).contains("\"zoneId\":\"hub\""));
        assertInvalidArgument(
                client.updateRoute(ID, CatalogRouteUpdate.metadata(null, null, null), identity));
    }

    @Test
    void updateSignalsOnceTheUnchangedPatchBodyHasBeenTaken() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        String json = """
                {"route":{
                  "id":"%s","title":"Renamed","description":"A longer description text.",
                  "authorName":"Tester","publisherId":"%s","visibility":"public",
                  "zoneId":"hub","zoneLabel":"Hub","waypointCount":1,"groupCount":1,
                  "codecVersion":9,"version":3,"sharePath":"/r/%s"
                }}
                """.formatted(ID, identity.publisherId(), ID);
        CatalogRouteUpdate update = CatalogRouteUpdate.metadata(
                "Renamed", "A longer description text.", CatalogPublishRequest.Visibility.PUBLIC);
        RecordingTransport plain = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", json.getBytes(StandardCharsets.UTF_8)));
        RecordingTransport signalled = new RecordingTransport(new RouteCatalogClient.Response(
                200, "application/json", json.getBytes(StandardCharsets.UTF_8)));
        AtomicInteger sent = new AtomicInteger();

        client(plain).updateRoute(ID, update, identity).join();
        client(signalled).updateRoute(ID, update, identity, sent::incrementAndGet).join();

        assertEquals(0, sent.get());
        byte[] body = bodyOf(signalled.request);
        assertEquals(1, sent.get());
        assertArrayEquals(bodyOf(plain.request), body);
        assertValidSignature(signalled.request, identity, "PATCH", "/api/routes/" + ID, body);
    }

    @Test
    void installsAreNeverSigned() {
        RecordingTransport anonymous = emptyTransport();

        client(anonymous).recordInstall(ID, null).join();

        assertEquals("POST", anonymous.request.method());
        assertEquals("https://catalog.example/api/routes/" + ID + "/install",
                anonymous.request.uri().toString());
        assertTrue(anonymous.request.headers()
                .firstValue("X-Waypointer-Signature").isEmpty());
    }

    @Test
    void installSendsTheDedupeTokenOnlyWhenMinted() {
        RecordingTransport withToken = emptyTransport();
        client(withToken).recordInstall(ID, "a".repeat(64)).join();
        assertEquals("a".repeat(64), withToken.request.headers()
                .firstValue("x-waypointer-install-token").orElseThrow());

        RecordingTransport withoutToken = emptyTransport();
        client(withoutToken).recordInstall(ID, null).join();
        assertTrue(withoutToken.request.headers()
                .firstValue("x-waypointer-install-token").isEmpty());
    }

    private static void assertInvalidArgument(CompletableFuture<?> future) {
        CompletionException joined = assertThrows(CompletionException.class, future::join);
        assertInstanceOf(IllegalArgumentException.class, joined.getCause());
    }

    private static RecordingTransport emptyTransport() {
        return new RecordingTransport(new RouteCatalogClient.Response(
                204, "", new byte[0]));
    }

    private static void assertValidSignature(
            HttpRequest request, PublisherIdentity identity, String method, String path) {
        assertValidSignature(request, identity, method, path, new byte[0]);
    }

    private static byte[] bodyOf(HttpRequest request) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CompletableFuture<Void> done = new CompletableFuture<>();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override public void onSubscribe(Flow.Subscription subscription) { subscription.request(Long.MAX_VALUE); }
            @Override public void onNext(ByteBuffer value) {
                byte[] block = new byte[value.remaining()]; value.get(block); bytes.writeBytes(block);
            }
            @Override public void onError(Throwable error) { done.completeExceptionally(error); }
            @Override public void onComplete() { done.complete(null); }
        });
        done.join();
        return bytes.toByteArray();
    }

    private static void assertValidSignature(
            HttpRequest request, PublisherIdentity identity, String method, String path, byte[] body) {
        long timestamp = Long.parseLong(request.headers()
                .firstValue("X-Waypointer-Timestamp").orElseThrow());
        String nonce = request.headers()
                .firstValue("X-Waypointer-Nonce").orElseThrow();
        byte[] signature = Base64.getUrlDecoder().decode(request.headers()
                .firstValue("X-Waypointer-Signature").orElseThrow());
        byte[] preimage = CatalogRequestSigner.preimage(
                CatalogRequestSigner.PRODUCTION_AUDIENCE,
                method, path, identity.publisherId(), timestamp, nonce, body);
        assertTrue(identity.verifies(preimage, signature));
    }

    @Test
    void aResponseForAnotherPublisherIsAcceptedButFlagged() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        PublisherIdentity other = PublisherIdentity.generate(Instant.EPOCH);
        CatalogPublishRequest request = new CatalogPublishRequest(
                PAYLOAD, "Route", "Description",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");

        CatalogPublishReceipt receipt = publish(publishTransport(other, "Tester"), request, identity);

        assertEquals(ID, receipt.result().route().id(), "the route is live, so it is kept");
        assertEquals(List.of("publisher"), receipt.mismatches());
    }

    @Test
    void aResponseWithAnotherPublisherNameIsAcceptedButFlagged() {
        PublisherIdentity identity = TestMinecraftLinks.linkedIdentity(TestMinecraftLinks.ACCOUNT);
        CatalogPublishRequest request = new CatalogPublishRequest(
                PAYLOAD, "Route", "Description",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");

        CatalogPublishReceipt receipt = publish(publishTransport(identity, "WrongName"), request, identity);

        assertEquals(List.of("publisher"), receipt.mismatches());
    }

    @Test
    void anAcceptedPublishWithoutARouteFails() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        CatalogPublishRequest request = new CatalogPublishRequest(
                PAYLOAD, "Route", "Description",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(
                201, "application/json", "{}".getBytes(StandardCharsets.UTF_8)));

        assertThrows(CompletionException.class,
                () -> client(transport).publishPreparedRoute(request, identity, PREPARED, null).join());
    }

    @Test
    void everyChangedPayloadFieldIsReportedAsAMismatch() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        CatalogPublishRequest request = new CatalogPublishRequest(
                PAYLOAD, "Route", "Description",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");
        String valid = publishResponse(identity, "Tester");

        for (String changed : List.of(
                valid.replace("\"title\":\"Route\"", "\"title\":\"Other\""),
                valid.replace("\"description\":\"Description\"",
                        "\"description\":\"Other description\""),
                valid.replace("\"visibility\":\"unlisted\"",
                        "\"visibility\":\"public\""),
                valid.replace("\"zoneId\":\"hub\"", "\"zoneId\":\"garden\""),
                valid.replace("\"waypointCount\":1", "\"waypointCount\":2"),
                valid.replace("\"groupCount\":1", "\"groupCount\":2"),
                valid.replace("\"codecVersion\":9", "\"codecVersion\":8"),
                valid.replace("\"sharePath\":\"/r/" + ID + "\"",
                        "\"sharePath\":\"/r/Zbcdefghijklmnopqrstuv\""))) {
            RecordingTransport transport = new RecordingTransport(
                    new RouteCatalogClient.Response(201, "application/json",
                            changed.getBytes(StandardCharsets.UTF_8)));
            CatalogPublishReceipt receipt = publish(transport, request, identity);
            assertFalse(receipt.mismatches().isEmpty(), changed);
        }
    }

    @Test
    void aLinkedPublisherExpectsItsAccountAndMinecraftNameWhileTheDeviceKeySigns() {
        PublisherIdentity identity = TestMinecraftLinks.linkedIdentity(TestMinecraftLinks.ACCOUNT);
        CatalogPublishRequest request = new CatalogPublishRequest(
                PAYLOAD, "Route", "Description",
                CatalogPublishRequest.Visibility.UNLISTED, "hub");
        RecordingTransport accepted = publishTransport(identity, TestMinecraftLinks.NAME);

        CatalogPublishReceipt receipt = publish(accepted, request, identity);

        assertEquals(TestMinecraftLinks.ACCOUNT, receipt.result().route().publisherId());
        assertEquals(List.of(), receipt.mismatches());
        assertEquals(identity.publisherId(), accepted.request.headers()
                .firstValue("X-Waypointer-Publisher").orElseThrow());
        assertValidSignature(accepted.request, identity, "POST", "/api/routes", bodyOf(accepted.request));

        RecordingTransport deviceRoute = new RecordingTransport(new RouteCatalogClient.Response(
                201, "application/json", publishResponse(identity.publisherId(), TestMinecraftLinks.NAME)
                        .getBytes(StandardCharsets.UTF_8)));
        assertEquals(List.of("publisher"), publish(deviceRoute, request, identity).mismatches(),
                "once linked, a route filed under the device is not this account's");
    }

    @Test
    void updatesAreConfirmedForTheLinkedAccount() {
        PublisherIdentity identity = TestMinecraftLinks.linkedIdentity(TestMinecraftLinks.ACCOUNT);
        CatalogRouteUpdate update = CatalogRouteUpdate.metadata(
                null, null, CatalogPublishRequest.Visibility.UNLISTED);
        RecordingTransport accepted = new RecordingTransport(new RouteCatalogClient.Response(200,
                "application/json", publishResponse(TestMinecraftLinks.ACCOUNT, TestMinecraftLinks.NAME)
                        .getBytes(StandardCharsets.UTF_8)));
        assertEquals(TestMinecraftLinks.ACCOUNT,
                client(accepted).updateRoute(ID, update, identity).join().publisherId());

        RecordingTransport device = new RecordingTransport(new RouteCatalogClient.Response(200,
                "application/json", publishResponse(identity.publisherId(), TestMinecraftLinks.NAME)
                        .getBytes(StandardCharsets.UTF_8)));
        CompletionException failure = assertThrows(CompletionException.class,
                () -> client(device).updateRoute(ID, update, identity).join());
        assertEquals("invalid_response", ((CatalogApiException) failure.getCause()).code());
    }

    @Test
    void minecraftChallengeIsASignedEmptyPost() {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(200,
                "application/json", ("{\"challenge\":\"" + TestMinecraftLinks.CHALLENGE + "\",\"expiresIn\":120}")
                        .getBytes(StandardCharsets.UTF_8)));

        assertEquals(TestMinecraftLinks.CHALLENGE, client(transport).requestMinecraftChallenge(identity).join());

        assertEquals("POST", transport.request.method());
        assertEquals("https://catalog.example/api/publisher/minecraft/challenge",
                transport.request.uri().toString());
        assertEquals("{}", new String(bodyOf(transport.request), StandardCharsets.UTF_8));
        assertValidSignature(transport.request, identity, "POST",
                "/api/publisher/minecraft/challenge", "{}".getBytes(StandardCharsets.UTF_8));

        for (String bad : List.of("{\"challenge\":\"ABC\"}", "{\"challenge\":\"" + "G".repeat(40) + "\"}", "{}", "{\"serverId\":\"" + TestMinecraftLinks.CHALLENGE + "\"}")) {
            RecordingTransport invalid = new RecordingTransport(new RouteCatalogClient.Response(200,
                    "application/json", bad.getBytes(StandardCharsets.UTF_8)));
            assertThrows(CompletionException.class,
                    () -> client(invalid).requestMinecraftChallenge(identity).join());
        }
        assertInvalidArgument(client(transport).requestMinecraftChallenge(null));
    }

    @Test
    void minecraftLinkSendsTheProofAndReadsTheAccount() throws Exception {
        PublisherIdentity identity = PublisherIdentity.generate(Instant.EPOCH);
        String uuid = MinecraftLink.uuidHex(TestMinecraftLinks.PROFILE);
        String response = """
                {"publisherId":"%s","minecraftUuid":"%s","publisherName":"Player_1a2b3c",
                 "verified":true,"linkExpiresAt":1800000000}
                """.formatted(TestMinecraftLinks.ACCOUNT, uuid);
        RecordingTransport transport = new RecordingTransport(new RouteCatalogClient.Response(200,
                "application/json", response.getBytes(StandardCharsets.UTF_8)));

        MinecraftLink link = client(transport).linkMinecraftAccount(
                identity, proof(identity), "Tester_1").join();

        assertEquals(TestMinecraftLinks.ACCOUNT, link.accountPublisherId());
        assertEquals(uuid, link.minecraftUuid());
        assertEquals("Tester_1", link.minecraftName());
        assertEquals("Player_1a2b3c", link.publisherName());
        assertTrue(link.verified());
        assertEquals(1_800_000_000L, link.linkExpiresAt());
        assertEquals(TestMinecraftLinks.ACCOUNT, link.deviceRoutesOwner());
        byte[] body = bodyOf(transport.request);
        com.google.gson.JsonObject sent = com.google.gson.JsonParser.parseString(
                new String(body, StandardCharsets.UTF_8)).getAsJsonObject();
        MinecraftLinkProof proof = proof(identity);
        assertEquals(List.of("challenge", "uuid", "certificate", "challengeSignature", "profile"),
                List.copyOf(sent.keySet()));
        assertEquals(TestMinecraftLinks.CHALLENGE, sent.get("challenge").getAsString());
        assertEquals(uuid, sent.get("uuid").getAsString());
        var certificate = sent.getAsJsonObject("certificate");
        assertEquals(java.util.Base64.getEncoder().encodeToString(
                TestMinecraftLinks.PROFILE_KEYS.getPublic().getEncoded()), certificate.get("publicKey").getAsString());
        assertTrue(certificate.get("expiresAt").getAsJsonPrimitive().isNumber());
        assertEquals(proof.certificateExpiresAt(), certificate.get("expiresAt").getAsLong());
        assertEquals("AQIDBAU=", certificate.get("signature").getAsString());
        assertEquals(TestMinecraftLinks.PROFILE_VALUE, sent.getAsJsonObject("profile").get("value").getAsString());
        assertEquals(TestMinecraftLinks.PROFILE_SIGNATURE,
                sent.getAsJsonObject("profile").get("signature").getAsString());
        java.security.Signature verifier = java.security.Signature.getInstance("SHA256withRSA");
        verifier.initVerify(TestMinecraftLinks.PROFILE_KEYS.getPublic());
        verifier.update(("WAYPOINTER-MINECRAFT-LINK-V1\nwaypointer-catalog:production\n" + identity.publisherId()
                + "\n" + TestMinecraftLinks.CHALLENGE + "\n").getBytes(StandardCharsets.US_ASCII));
        assertTrue(verifier.verify(java.util.Base64.getDecoder().decode(sent.get("challengeSignature").getAsString())));
        assertEquals("https://catalog.example/api/publisher/minecraft/link", transport.request.uri().toString());
        assertValidSignature(transport.request, identity, "POST", "/api/publisher/minecraft/link", body);
        assertFalse(transport.request.headers().map().toString().toLowerCase(java.util.Locale.ROOT)
                .contains("token"), "nothing about the game session goes to the catalog");

        for (String bad : List.of(
                response.replace(TestMinecraftLinks.ACCOUNT, "wp_short"),
                response.replace(uuid, uuid.toUpperCase(java.util.Locale.ROOT)),
                response.replace("Player_1a2b3c", "two words"),
                response.replace("1800000000", "0"),
                response.replace(",\"linkExpiresAt\":1800000000", ""))) {
            RecordingTransport invalid = new RecordingTransport(new RouteCatalogClient.Response(200,
                    "application/json", bad.getBytes(StandardCharsets.UTF_8)));
            assertThrows(CompletionException.class, () -> client(invalid).linkMinecraftAccount(
                    identity, proof(identity), "Tester_1").join(), bad);
        }
        MinecraftLinkProof good = proof(identity);
        for (MinecraftLinkProof bad : List.of(
                new MinecraftLinkProof("not-a-challenge", good.uuid(), good.publicKey(), good.certificateExpiresAt(),
                        good.certificateSignature(), good.challengeSignature(), good.profileValue(), good.profileSignature()),
                new MinecraftLinkProof(good.challenge(), TestMinecraftLinks.PROFILE.toString(), good.publicKey(),
                        good.certificateExpiresAt(), good.certificateSignature(), good.challengeSignature(),
                        good.profileValue(), good.profileSignature()),
                new MinecraftLinkProof(good.challenge(), good.uuid(), "url_safe-base64", good.certificateExpiresAt(),
                        good.certificateSignature(), good.challengeSignature(), good.profileValue(), good.profileSignature()),
                new MinecraftLinkProof(good.challenge(), good.uuid(), good.publicKey(), 0L,
                        good.certificateSignature(), good.challengeSignature(), good.profileValue(), good.profileSignature()))) {
            assertInvalidArgument(client(transport).linkMinecraftAccount(identity, bad, "Tester_1"));
        }

        RecordingTransport refused = new RecordingTransport(new RouteCatalogClient.Response(403,
                "application/json", "{\"error\":{\"code\":\"minecraft_verification_failed\",\"message\":\"no\"}}"
                        .getBytes(StandardCharsets.UTF_8)));
        CompletionException failure = assertThrows(CompletionException.class, () -> client(refused)
                .linkMinecraftAccount(identity, proof(identity), "Tester_1").join());
        CatalogApiException api = (CatalogApiException) failure.getCause();
        assertEquals(403, api.status());
        assertEquals("minecraft_verification_failed", api.code());
    }

    private static MinecraftLinkProof proof(PublisherIdentity identity) {
        TestMinecraftLinks.FakeSession session = new TestMinecraftLinks.FakeSession();
        return MinecraftLinkProof.create(TestMinecraftLinks.CHALLENGE, CatalogRequestSigner.PRODUCTION_AUDIENCE,
                identity.publisherId(), TestMinecraftLinks.PROFILE, session.profileKey(),
                session.signedProfile(TestMinecraftLinks.PROFILE));
    }

    private static CatalogPublishReceipt publish(
            RecordingTransport transport, CatalogPublishRequest request, PublisherIdentity identity) {
        return client(transport).publishPreparedRoute(request, identity, PREPARED, null).join();
    }

    private static RouteCatalogClient client(RecordingTransport transport) {
        return new RouteCatalogClient(
                URI.create("https://catalog.example/api/"), transport, "Waypointer/Test");
    }

    private static RecordingTransport publishTransport(
            PublisherIdentity identity, String publisherName) {
        return new RecordingTransport(new RouteCatalogClient.Response(
                201, "application/json",
                publishResponse(identity, publisherName).getBytes(StandardCharsets.UTF_8)));
    }

    private static String publishResponse(PublisherIdentity identity, String publisherName) {
        return publishResponse(identity.accountPublisherId(), publisherName);
    }

    private static String publishResponse(String publisherId, String publisherName) {
        return """
                {"route":{
                  "id":"%s","title":"Route","description":"Description",
                  "authorName":"%s","publisherId":"%s",
                  "visibility":"unlisted","zoneId":"hub","zoneLabel":"Hub",
                  "waypointCount":1,"groupCount":1,"codecVersion":9,"version":1,
                  "sharePath":"/r/%s"
                }}
                """.formatted(ID, publisherName, publisherId, ID);
    }

    private static WaypointGroup catalogRoute() {
        WaypointGroup group = WaypointGroup.create("Route", "hub");
        group.add(new Waypoint(1, 64, 2, "Start", 0x44AA66, 0, 0.0));
        return group;
    }

    private static final class RecordingTransport implements RouteCatalogClient.Transport {
        private final RouteCatalogClient.Response response;
        private HttpRequest request;
        private int maximumBytes;

        private RecordingTransport(RouteCatalogClient.Response response) {
            this.response = response;
        }

        @Override
        public CompletableFuture<RouteCatalogClient.Response> send(
                HttpRequest request, int maximumBytes) {
            this.request = request;
            this.maximumBytes = maximumBytes;
            return CompletableFuture.completedFuture(response);
        }
    }
}
