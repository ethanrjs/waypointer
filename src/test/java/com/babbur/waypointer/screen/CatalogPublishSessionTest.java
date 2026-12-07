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
                (request, identity, prepared, progress, bodySent) -> {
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
    void editingAfterSuccessStartsANewSessionWithoutChangingTheIdentity() {
        PublisherIdentity named = namedIdentity("existing", "Tester_1");
        CatalogPublishSession session = new CatalogPublishSession(
                route(), () -> named,
                (request, identity, prepared, progress, bodySent) -> CompletableFuture.completedFuture(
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
                route(), () -> named, (request, identity, prepared, progress, bodySent) -> {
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
        assertFalse(CatalogPublishSession.Phase.SUCCEEDED.busy());
    }

    @Test
    void theAccountCheckShowsBeforeTheUploadAndAgainWhenTheCatalogAsksForIt() {
        PublisherIdentity signer = identity("verify");
        AtomicReference<com.babbur.waypointer.catalog.MinecraftAccountLinker.Progress> progressRef =
                new AtomicReference<>();
        AtomicReference<Runnable> sentRef = new AtomicReference<>();
        CompletableFuture<CatalogPublishLifecycle.Completion> network = new CompletableFuture<>();
        CatalogPublishSession session = new CatalogPublishSession(route(), () -> signer,
                (request, identity, prepared, progress, bodySent) -> {
                    progressRef.set(progress);
                    sentRef.set(bodySent);
                    return network;
                }, Runnable::run);
        completeForm(session.form());
        List<CatalogPublishSession.Phase> seen = new ArrayList<>();
        session.addListener(snapshot -> seen.add(snapshot.phase()));

        session.beginPublish();
        progressRef.get().verifying(true);
        assertEquals(CatalogPublishSession.Phase.VERIFYING_ACCOUNT, session.snapshot().phase());
        assertTrue(session.snapshot().phase().busy());
        assertFalse(RoutePublishUiState.controls(session.snapshot(), true).editable());
        sentRef.get().run();
        assertEquals(CatalogPublishSession.Phase.VERIFYING_ACCOUNT, session.snapshot().phase());
        progressRef.get().verifying(false);
        assertEquals(CatalogPublishSession.Phase.PUBLISHING, session.snapshot().phase());
        progressRef.get().verifying(false);
        assertEquals(CatalogPublishSession.Phase.PUBLISHING, session.snapshot().phase());
        sentRef.get().run();
        assertTrue(session.snapshot().bodySent());
        progressRef.get().verifying(true);
        assertEquals(CatalogPublishSession.Phase.VERIFYING_ACCOUNT, session.snapshot().phase());
        assertFalse(session.snapshot().bodySent(), "a relinked retry uploads again");

        network.completeExceptionally(new com.babbur.waypointer.catalog.MinecraftLinkException(
                com.babbur.waypointer.catalog.MinecraftLinkException.Reason.ACCOUNT_REQUIRED, "offline"));
        CatalogPublishSession.Snapshot failed = session.snapshot();
        assertEquals(CatalogPublishSession.Phase.FAILED, failed.phase());
        assertEquals(RoutePublishFlow.Primary.RETRY,
                RoutePublishFlow.footer(RoutePublishFlow.Page.PROGRESS, failed, true).primary());
        assertEquals(PublishStepper.Label.UNVERIFIED, PublishStepper.target(failed).failure());
        progressRef.get().verifying(true);
        assertEquals(CatalogPublishSession.Phase.FAILED, session.snapshot().phase());
        assertTrue(seen.contains(CatalogPublishSession.Phase.VERIFYING_ACCOUNT));
    }

    @Test
    void sentBodyMovesThePublishToReviewAndIsRememberedOnFailure() {
        PublisherIdentity named = namedIdentity("review", "Tester_1");
        CompletableFuture<CatalogPublishLifecycle.Completion> network = new CompletableFuture<>();
        AtomicReference<Runnable> sentSignal = new AtomicReference<>();
        CatalogPublishSession session = new CatalogPublishSession(route(), () -> named,
                (request, identity, prepared, progress, bodySent) -> {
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
                (request, identity, prepared, progress, bodySent) -> {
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
                (request, identity, prepared, progress, bodySent) -> {
                    throw new AssertionError("publish must not run");
                }, Runnable::run);
        completeForm(session.form());

        session.beginPublish();

        assertEquals(CatalogPublishSession.Phase.FAILED, session.snapshot().phase());
        assertNotNull(session.snapshot().failure());
    }

    @Test
    void aMissingIdentityOrResultFailsInsteadOfStayingBusy() {
        CatalogPublishSession noIdentity = new CatalogPublishSession(
                route(), () -> null,
                (request, identity, prepared, progress, bodySent) -> {
                    throw new AssertionError("publish must not run");
                }, Runnable::run);
        completeForm(noIdentity.form());
        noIdentity.beginPublish();
        assertEquals(CatalogPublishSession.Phase.FAILED, noIdentity.snapshot().phase());

        PublisherIdentity named = namedIdentity("no-result", "Tester_1");
        CatalogPublishSession noResult = new CatalogPublishSession(
                route(), () -> named,
                (request, identity, prepared, progress, bodySent) ->
                        CompletableFuture.completedFuture(null), Runnable::run);
        completeForm(noResult.form());
        noResult.beginPublish();
        assertEquals(CatalogPublishSession.Phase.FAILED, noResult.snapshot().phase());
        assertNotNull(noResult.snapshot().failure());
    }

    @Test
    void aRouteChangedWhileTheIdentityLoadsPublishesWhatWasConfirmedInsteadOfStalling() {
        PublisherIdentity named = namedIdentity("snapshot", "Tester_1");
        List<Runnable> queued = new ArrayList<>();
        AtomicReference<CatalogPublishRequest> sent = new AtomicReference<>();
        WaypointGroup route = route();
        CatalogPublishSession session = new CatalogPublishSession(route, () -> named,
                (request, identity, prepared, progress, bodySent) -> {
                    sent.set(request);
                    return CompletableFuture.completedFuture(completion(identity));
                }, queued::add);
        completeForm(session.form());

        session.beginPublish();
        assertEquals(CatalogPublishSession.Phase.LOADING_IDENTITY, session.snapshot().phase());
        route.add(Waypoint.at(9, 70, 9));
        route.setTemp(true);
        while (!queued.isEmpty()) queued.removeFirst().run();

        assertEquals(CatalogPublishSession.Phase.SUCCEEDED, session.snapshot().phase());
        assertEquals(1, WaypointCodec.decodeCanonicalV9(sent.get().payload())
                .groups().getFirst().size());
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
                        "Tester_1", identity.accountPublisherId(), true,
                        CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub", 1, 1, 9, 1,
                        0, "", "", "/r/" + id, List.of(), "", "", false));
        return new CatalogPublishLifecycle.Completion(
                result, identity, null, false);
    }

    private PublisherIdentity identity(String name) {
        return new PublisherIdentityStore(
                temporaryDirectory.resolve(name).resolve("identity.json"))
                .loadOrCreate();
    }

    private PublisherIdentity namedIdentity(String directory, String ignoredName) {
        return identity(directory);
    }
}
