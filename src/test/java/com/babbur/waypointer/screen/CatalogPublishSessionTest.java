package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogApiExceptions;
import com.babbur.waypointer.catalog.CatalogPublishLifecycle;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogPublishResult;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.catalog.PublisherIdentity;
import com.babbur.waypointer.catalog.PublisherIdentityStore;
import com.babbur.waypointer.codec.WaypointCodec;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogPublishSessionTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void onePublishRequestContainsEverySelectedRouteAndItsOriginalZone() {
        PublisherIdentity named = namedIdentity("bundle", "Tester_1");
        AtomicReference<CatalogPublishRequest> sent = new AtomicReference<>();
        CatalogPublishSession session = new CatalogPublishSession(route(), () -> named,
                (request, identity, prepared, bodySent) -> {
                    sent.set(request);
                    return CompletableFuture.completedFuture(completion(identity));
                }, Runnable::run);
        completeForm(session.form());
        WaypointGroup garden = WaypointGroup.create("Garden", "garden");
        garden.add(Waypoint.at(3, 70, 4));
        session.form().addGroups(List.of(garden));
        session.beginPublish();

        assertEquals(CatalogPublishSession.Phase.SUCCEEDED, session.snapshot().phase());
        assertEquals("multiple", sent.get().zoneId());
        var payload = WaypointCodec.decodeCanonicalV9(sent.get().payload());
        assertEquals(List.of("hub", "garden"), payload.groups().stream()
                .map(WaypointGroup::zoneId).toList());
        assertEquals("Published route", sent.get().title());
        assertEquals("A useful route description.", sent.get().description());
    }

    @Test
    void firstPublishPausesForANameThenKeepsItsResultWithoutAView() {
        PublisherIdentityStore identityStore = new PublisherIdentityStore(
                temporaryDirectory.resolve("anonymous/identity.json"));
        PublisherIdentity anonymous = identityStore.loadOrCreate();
        CompletableFuture<CatalogPublishLifecycle.Completion> network =
                new CompletableFuture<>();
        AtomicReference<CatalogPublishRequest> sent = new AtomicReference<>();
        CatalogPublishSession session = new CatalogPublishSession(
                route(), () -> anonymous, (request, ignoredIdentity, prepared, bodySent) -> {
                    sent.set(request);
                    assertEquals(request.payload(), prepared.payload());
                    return network;
                }, Runnable::run);
        completeForm(session.form());

        session.beginPublish();
        assertEquals(CatalogPublishSession.Phase.NEEDS_PUBLISHER_NAME,
                session.snapshot().phase());
        assertNull(sent.get());

        session.confirmPublisherName("Tester_1");
        assertEquals(CatalogPublishSession.Phase.PUBLISHING,
                session.snapshot().phase());
        assertEquals("Tester_1", sent.get().publisherName());
        assertTrue(sent.get().payload().startsWith("WP:"));

        PublisherIdentity named = identityStore.savePublisherName(anonymous, "Tester_1");
        network.complete(completion(named));

        CatalogPublishSession.Snapshot completed = session.snapshot();
        assertEquals(CatalogPublishSession.Phase.SUCCEEDED, completed.phase());
        assertNotNull(completed.result());
        assertNotNull(completed.publishedPayload());
        assertEquals("Tester_1", completed.identity().publisherName());

        session.markCopied();
        assertTrue(session.snapshot().copied());
    }

    @Test
    void editingAfterSuccessStartsANewSessionWithoutChangingTheIdentity() {
        PublisherIdentity named = namedIdentity("existing", "Tester_1");
        CatalogPublishSession session = new CatalogPublishSession(
                route(), () -> named,
                (request, identity, prepared, bodySent) -> CompletableFuture.completedFuture(
                        completion(identity)), Runnable::run);
        completeForm(session.form());

        session.beginPublish();
        assertEquals(CatalogPublishSession.Phase.SUCCEEDED, session.snapshot().phase());

        session.form().setTitle("Changed route");

        CatalogPublishSession.Snapshot edited = session.snapshot();
        assertEquals(CatalogPublishSession.Phase.IDLE, edited.phase());
        assertNull(edited.result());
        assertNull(edited.publishedPayload());
        assertEquals(named.publisherId(), edited.identity().publisherId());
    }

    @Test
    void aStoredPublisherNameIsAlwaysClaimedOnTheWire() {
        PublisherIdentity named = namedIdentity("named", "Tester_1");
        AtomicReference<CatalogPublishRequest> sent = new AtomicReference<>();
        CatalogPublishSession session = new CatalogPublishSession(
                route(), () -> named, (request, identity, prepared, bodySent) -> {
                    sent.set(request);
                    return CompletableFuture.completedFuture(completion(identity));
                }, Runnable::run);

        session.beginPublish();
        assertEquals(CatalogPublishSession.Phase.IDLE, session.snapshot().phase());
        assertNull(sent.get());

        AtomicInteger notifications = new AtomicInteger();
        Runnable removeListener = session.addListener(
                snapshot -> notifications.incrementAndGet());
        completeForm(session.form());
        session.beginPublish();
        removeListener.run();

        assertTrue(notifications.get() >= 2, "form edits and publish must notify");
        assertEquals(CatalogPublishSession.Phase.SUCCEEDED, session.snapshot().phase());
        assertEquals("Tester_1", sent.get().publisherName());
    }

    @Test
    void aCatalogThatForgotThePublisherNameAsksForItAgain() {
        PublisherIdentity named = namedIdentity("wiped", "Tester_1");
        AtomicReference<CatalogPublishRequest> sent = new AtomicReference<>();
        AtomicInteger publishes = new AtomicInteger();
        CatalogPublishSession session = new CatalogPublishSession(
                route(), () -> named, (request, identity, prepared, bodySent) -> {
                    sent.set(request);
                    if (publishes.incrementAndGet() == 1) {
                        return CompletableFuture.failedFuture(
                                CatalogApiExceptions.withCode(401,
                                        "publisher_name_required", "name unknown"));
                    }
                    return CompletableFuture.completedFuture(completion(identity));
                }, Runnable::run);
        completeForm(session.form());

        long beforePublish = session.snapshot().attempt();
        session.beginPublish();

        CatalogPublishSession.Snapshot needsName = session.snapshot();
        assertEquals(CatalogPublishSession.Phase.NEEDS_PUBLISHER_NAME,
                needsName.phase());
        assertNotNull(needsName.failure());
        assertTrue(needsName.attempt() > beforePublish,
                "a new attempt lets the view reopen its name prompt");

        session.beginPublish();
        assertEquals(CatalogPublishSession.Phase.NEEDS_PUBLISHER_NAME,
                session.snapshot().phase());
        session.markCopied();
        assertFalse(session.snapshot().copied());

        session.confirmPublisherName("Tester_1");

        assertEquals(CatalogPublishSession.Phase.SUCCEEDED, session.snapshot().phase());
        assertEquals("Tester_1", sent.get().publisherName());
        assertEquals(2, publishes.get());
    }

    @Test
    void takenPublisherNameImmediatelyReopensPromptAndRetriesWithTheSameKeyAndDraft() {
        PublisherIdentity named = namedIdentity("taken", "TakenName");
        AtomicInteger publishes = new AtomicInteger();
        AtomicReference<CatalogPublishRequest> sent = new AtomicReference<>();
        CatalogPublishSession session = new CatalogPublishSession(route(), () -> named,
                (request, signer, prepared, bodySent) -> {
                    sent.set(request);
                    assertEquals(named.publicKeyBase64(), signer.publicKeyBase64());
                    if (publishes.incrementAndGet() <= 2) {
                        return CompletableFuture.failedFuture(CatalogApiExceptions.withCode(
                                409, "publisher_name_taken", "name taken"));
                    }
                    assertNull(signer.publisherName(), "retry may claim a different name with the same key");
                    return CompletableFuture.completedFuture(completion(signer));
                }, Runnable::run);
        completeForm(session.form());
        session.beginPublish();

        var firstPrompt = session.snapshot();
        assertEquals(CatalogPublishSession.Phase.NEEDS_PUBLISHER_NAME, firstPrompt.phase());
        assertTrue(CatalogPublishSession.publisherNameNeedsEntry(firstPrompt.failure()));
        assertTrue(RoutePublishUiState.shouldPromptPublisherName(-1, firstPrompt));
        session.confirmPublisherName("AlsoTaken");
        assertTrue(RoutePublishUiState.shouldPromptPublisherName(
                firstPrompt.attempt(), session.snapshot()), "another collision must reopen the modal");
        session.confirmPublisherName("AvailableName");

        assertEquals(CatalogPublishSession.Phase.SUCCEEDED, session.snapshot().phase());
        assertNull(session.snapshot().failure(), "a successful retry clears the old rejection");
        assertEquals("AvailableName", sent.get().publisherName());
        assertEquals("Published route", sent.get().title());
        assertEquals("A useful route description.", sent.get().description());
        assertEquals(CatalogPublishRequest.Visibility.UNLISTED, sent.get().visibility());
        assertEquals(1, session.form().groups().size());
        assertEquals(named.publisherId(), session.snapshot().identity().publisherId());
    }

    @Test
    void publisherNameEntryDetectionUnwrapsAsyncWrappers() {
        RuntimeException required = CatalogApiExceptions.withCode(
                401, "publisher_name_required", "name unknown");
        assertTrue(CatalogPublishSession.publisherNameNeedsEntry(required));
        assertTrue(CatalogPublishSession.publisherNameNeedsEntry(
                CatalogApiExceptions.withCode(400, "invalid_publisher_name", "invalid name")));
        assertTrue(CatalogPublishSession.publisherNameNeedsEntry(
                new CompletionException(
                        new ExecutionException(required))));
        assertFalse(CatalogPublishSession.publisherNameNeedsEntry(
                CatalogApiExceptions.withCode(429, "rate_limited", "slow down")));
        assertFalse(CatalogPublishSession.publisherNameNeedsEntry(
                CatalogApiExceptions.withCode(409, "publisher_name_locked", "name permanent")));
        assertFalse(CatalogPublishSession.publisherNameNeedsEntry(
                new IllegalStateException("boom")));
        assertFalse(CatalogPublishSession.publisherNameNeedsEntry(
                new CompletionException(
                        new IllegalStateException("boom"))));
    }

    @Test
    void sentBodyMovesThePublishToReviewAndIsRememberedOnFailure() {
        PublisherIdentity named = namedIdentity("review", "Tester_1");
        CompletableFuture<CatalogPublishLifecycle.Completion> network = new CompletableFuture<>();
        AtomicReference<Runnable> sentSignal = new AtomicReference<>();
        CatalogPublishSession session = new CatalogPublishSession(route(), () -> named,
                (request, identity, prepared, bodySent) -> {
                    sentSignal.set(bodySent);
                    return network;
                }, Runnable::run);
        completeForm(session.form());
        AtomicReference<CatalogPublishSession.Phase> notified = new AtomicReference<>();
        session.addListener(snapshot -> notified.set(snapshot.phase()));

        session.beginPublish();
        assertEquals(CatalogPublishSession.Phase.PUBLISHING, session.snapshot().phase());
        assertFalse(session.snapshot().bodySent());

        sentSignal.get().run();
        assertEquals(CatalogPublishSession.Phase.AWAITING_REVIEW, session.snapshot().phase());
        assertEquals(CatalogPublishSession.Phase.AWAITING_REVIEW, notified.get());
        assertTrue(session.snapshot().bodySent());
        assertTrue(session.snapshot().phase().busy());
        assertFalse(RoutePublishUiState.controls(session.snapshot(), true).backEnabled());

        network.completeExceptionally(CatalogApiExceptions.withCode(
                422, "content_flagged", "The route text was flagged."));
        CatalogPublishSession.Snapshot failed = session.snapshot();
        assertEquals(CatalogPublishSession.Phase.FAILED, failed.phase());
        assertTrue(failed.bodySent(), "the stepper needs to know the review was reached");
        assertEquals(PublishStepper.Step.REVIEW, PublishStepper.target(failed).failedAt());

        sentSignal.get().run();
        assertEquals(CatalogPublishSession.Phase.FAILED, session.snapshot().phase());

        session.form().setTitle("Edited route");
        assertFalse(session.snapshot().bodySent());
    }

    @Test
    void aSentSignalFromAnEarlierAttemptCannotMoveTheNextOne() {
        PublisherIdentity named = namedIdentity("stale", "Tester_1");
        List<Runnable> signals = new ArrayList<>();
        List<CompletableFuture<CatalogPublishLifecycle.Completion>> requests = new ArrayList<>();
        CatalogPublishSession session = new CatalogPublishSession(route(), () -> named,
                (request, identity, prepared, bodySent) -> {
                    signals.add(bodySent);
                    CompletableFuture<CatalogPublishLifecycle.Completion> network =
                            new CompletableFuture<>();
                    requests.add(network);
                    return network;
                }, Runnable::run);
        completeForm(session.form());

        session.beginPublish();
        requests.getFirst().completeExceptionally(new IllegalStateException("connection reset"));
        CatalogPublishSession.Snapshot firstFailure = session.snapshot();
        assertEquals(CatalogPublishSession.Phase.FAILED, firstFailure.phase());
        assertFalse(firstFailure.bodySent());
        assertEquals(PublishStepper.Step.UPLOAD, PublishStepper.target(firstFailure).failedAt());

        session.beginPublish();
        assertEquals(2, signals.size());
        signals.getFirst().run();
        assertEquals(CatalogPublishSession.Phase.PUBLISHING, session.snapshot().phase(),
                "the first request's late signal belongs to an abandoned attempt");
        assertFalse(session.snapshot().bodySent());

        signals.getLast().run();
        assertEquals(CatalogPublishSession.Phase.AWAITING_REVIEW, session.snapshot().phase());
        requests.getLast().complete(completion(named));
        assertEquals(CatalogPublishSession.Phase.SUCCEEDED, session.snapshot().phase());
        assertEquals(PublishStepper.Stage.PUBLISHED,
                PublishStepper.target(session.snapshot()).stage());
    }

    @Test
    void loadFailureBecomesAStableTerminalState() {
        CatalogPublishSession session = new CatalogPublishSession(
                route(), () -> { throw new IllegalStateException("identity unavailable"); },
                (request, identity, prepared, bodySent) -> {
                    throw new AssertionError("publish must not run");
                }, Runnable::run);
        completeForm(session.form());

        session.beginPublish();

        assertEquals(CatalogPublishSession.Phase.FAILED, session.snapshot().phase());
        assertNotNull(session.snapshot().failure());
    }

    private static void completeForm(CatalogPublishFormModel form) {
        form.setTitle("Published route");
        form.setDescription("A useful route description.");
        form.setVisibility(CatalogPublishRequest.Visibility.UNLISTED);
    }

    private static WaypointGroup route() {
        WaypointGroup group = WaypointGroup.create("Route", "hub");
        group.add(new Waypoint(1, 64, 2, "Start", 0x44AA66, 0, 0.0));
        return group;
    }

    private static CatalogPublishLifecycle.Completion completion(
            PublisherIdentity identity) {
        String id = "Abcdefghijklmnopqrstuv";
        CatalogPublishResult result = new CatalogPublishResult(
                new CatalogRouteSummary(
                        id, "Published route", "A useful route description.",
                        identity.publisherName(), identity.publisherId(), true,
                        "unlisted", "hub", "Hub", 1, 1, 9, 1,
                        0, "", "", "/r/" + id), "");
        return new CatalogPublishLifecycle.Completion(
                result, identity, null, false, false);
    }

    private PublisherIdentity identity(String name) {
        return new PublisherIdentityStore(
                temporaryDirectory.resolve(name).resolve("identity.json"))
                .loadOrCreate();
    }

    private PublisherIdentity namedIdentity(String directory, String name) {
        PublisherIdentityStore store = new PublisherIdentityStore(
                temporaryDirectory.resolve(directory).resolve("identity.json"));
        return store.savePublisherName(store.loadOrCreate(), name);
    }
}
