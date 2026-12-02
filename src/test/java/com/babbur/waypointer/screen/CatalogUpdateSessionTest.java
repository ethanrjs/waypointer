package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogApiExceptions;
import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.AWAITING_REVIEW;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.FAILED;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.IDLE;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.PUBLISHING;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.SUCCEEDED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogUpdateSessionTest {
    @Test
    void anUpdateWalksUploadReviewAndPublishedLikeAFirstPublish() {
        List<Runnable> signals = new ArrayList<>();
        List<CompletableFuture<CatalogPublication>> requests = new ArrayList<>();
        CatalogUpdateSession session = new CatalogUpdateSession((progress, bodySent) -> {
            signals.add(bodySent);
            CompletableFuture<CatalogPublication> request = new CompletableFuture<>();
            requests.add(request);
            return request;
        });
        List<CatalogPublishSession.Phase> seen = new ArrayList<>();
        session.setListener(state -> seen.add(state.phase()));
        assertEquals(IDLE, session.state().phase());
        assertEquals(RoutePublishFlow.Primary.PUBLISH, CatalogUpdateSession.primary(session.state()));

        session.start();
        assertEquals(PUBLISHING, session.state().phase());
        assertEquals(RoutePublishFlow.Primary.BUSY, CatalogUpdateSession.primary(session.state()));
        assertFalse(CatalogUpdateSession.canGoBack(session.state()));
        session.start();
        assertEquals(1, requests.size(), "a running update is never started twice");

        signals.getFirst().run();
        assertEquals(AWAITING_REVIEW, session.state().phase());
        assertTrue(session.state().bodySent());
        assertEquals(PublishStepper.Stage.REVIEWING, PublishStepper.target(
                session.state().phase(), session.state().failure(), session.state().bodySent()).stage());

        CatalogPublication updated = publication(4);
        requests.getFirst().complete(updated);
        assertEquals(SUCCEEDED, session.state().phase());
        assertSame(updated, session.state().result());
        assertEquals(RoutePublishFlow.Primary.DONE, CatalogUpdateSession.primary(session.state()));
        assertFalse(CatalogUpdateSession.canGoBack(session.state()), "the new version already exists");
        assertEquals(List.of(PUBLISHING, AWAITING_REVIEW, SUCCEEDED), seen);

        session.start();
        assertEquals(1, requests.size(), "a finished update is not sent again");
    }

    @Test
    void failuresOfferTheSameRecoveriesAsAFirstPublishAndRetriesIgnoreStaleSignals() {
        List<Runnable> signals = new ArrayList<>();
        List<CompletableFuture<CatalogPublication>> requests = new ArrayList<>();
        CatalogUpdateSession session = new CatalogUpdateSession((progress, bodySent) -> {
            signals.add(bodySent);
            CompletableFuture<CatalogPublication> request = new CompletableFuture<>();
            requests.add(request);
            return request;
        });

        session.start();
        signals.getFirst().run();
        requests.getFirst().completeExceptionally(
                CatalogApiExceptions.withCode(422, "content_flagged", "flagged"));
        CatalogUpdateSession.State flagged = session.state();
        assertEquals(FAILED, flagged.phase());
        assertTrue(flagged.bodySent());
        assertEquals(PublishStepper.Step.REVIEW,
                PublishStepper.target(flagged.phase(), flagged.failure(), flagged.bodySent()).failedAt());
        assertEquals(RoutePublishFlow.Primary.EDIT_DETAILS, CatalogUpdateSession.primary(flagged));
        assertTrue(CatalogUpdateSession.canGoBack(flagged));

        session.start();
        assertEquals(PUBLISHING, session.state().phase());
        assertFalse(session.state().bodySent());
        assertNull(session.state().failure());
        signals.getFirst().run();
        requests.getFirst().complete(publication(9));
        assertEquals(PUBLISHING, session.state().phase(), "the first request's late answers are ignored");

        requests.getLast().completeExceptionally(new IOException("connection reset"));
        assertEquals(RoutePublishFlow.Primary.RETRY, CatalogUpdateSession.primary(session.state()));
        assertEquals(RoutePublishFlow.Primary.CHANGE_VISIBILITY, CatalogUpdateSession.primary(
                new CatalogUpdateSession.State(FAILED, true,
                        CatalogApiExceptions.withCode(429, "daily_limit", "limit"), null, 3)));
        assertEquals(RoutePublishFlow.Primary.DONE, CatalogUpdateSession.primary(
                new CatalogUpdateSession.State(FAILED, true,
                        CatalogApiExceptions.withCode(200, "invalid_response", "odd"), null, 3)));
        assertEquals(RoutePublishFlow.Primary.PUBLISH, CatalogUpdateSession.primary(null));
        assertTrue(CatalogUpdateSession.canGoBack(null));
    }

    @Test
    void verifyingTheAccountComesFirstAndALinkFailureOffersARetry() {
        List<com.babbur.waypointer.catalog.MinecraftAccountLinker.Progress> progress = new ArrayList<>();
        List<Runnable> signals = new ArrayList<>();
        List<CompletableFuture<CatalogPublication>> requests = new ArrayList<>();
        CatalogUpdateSession session = new CatalogUpdateSession((verifying, bodySent) -> {
            progress.add(verifying);
            signals.add(bodySent);
            CompletableFuture<CatalogPublication> request = new CompletableFuture<>();
            requests.add(request);
            return request;
        });
        List<CatalogPublishSession.Phase> seen = new ArrayList<>();
        session.setListener(state -> seen.add(state.phase()));

        session.start();
        progress.getFirst().verifying(true);
        assertEquals(CatalogPublishSession.Phase.VERIFYING_ACCOUNT, session.state().phase());
        assertTrue(session.state().busy());
        signals.getFirst().run();
        assertEquals(CatalogPublishSession.Phase.VERIFYING_ACCOUNT, session.state().phase(),
                "nothing is uploaded before the account is verified");
        progress.getFirst().verifying(false);
        assertEquals(PUBLISHING, session.state().phase());
        progress.getFirst().verifying(false);
        signals.getFirst().run();
        assertEquals(AWAITING_REVIEW, session.state().phase());
        progress.getFirst().verifying(true);
        assertEquals(CatalogPublishSession.Phase.VERIFYING_ACCOUNT, session.state().phase(),
                "a relink after the catalog asked for one shows again");
        assertFalse(session.state().bodySent());
        requests.getFirst().completeExceptionally(new com.babbur.waypointer.catalog.MinecraftLinkException(
                com.babbur.waypointer.catalog.MinecraftLinkException.Reason.SERVICES_UNAVAILABLE, "down"));
        assertEquals(FAILED, session.state().phase());
        assertEquals(RoutePublishFlow.Primary.RETRY, CatalogUpdateSession.primary(session.state()));
        progress.getFirst().verifying(true);
        assertEquals(FAILED, session.state().phase(), "a finished attempt ignores late progress");
        assertEquals(RoutePublishFlow.Primary.DONE, CatalogUpdateSession.primary(
                new CatalogUpdateSession.State(FAILED, false, new com.babbur.waypointer.catalog.MinecraftLinkException(
                        com.babbur.waypointer.catalog.MinecraftLinkException.Reason.WRONG_ACCOUNT, "other"), null, 2)));
        assertTrue(seen.contains(CatalogPublishSession.Phase.VERIFYING_ACCOUNT));
    }

    @Test
    void anOperationThatThrowsBecomesAFailureInsteadOfEscaping() {
        CatalogUpdateSession session = new CatalogUpdateSession((progress, bodySent) -> {
            throw new IllegalArgumentException("no routes");
        });
        session.start();
        assertEquals(FAILED, session.state().phase());
        assertFalse(session.state().bodySent());
        assertEquals(PublishStepper.Step.UPLOAD, PublishStepper.target(
                session.state().phase(), session.state().failure(), false).failedAt());
        session.setListener(null);
        session.start();
        assertEquals(FAILED, session.state().phase());
    }

    private static CatalogPublication publication(int version) {
        return new CatalogPublication("AAAAAAAAAAAAAAAAAAAAA1", "publisher", "Publisher", "Route",
                "A route description.", CatalogPublishRequest.Visibility.PUBLIC, "hub", version, 9,
                "2026-01-01T00:00:00Z", "/r/AAAAAAAAAAAAAAAAAAAAA1", "https://catalog.example/api/",
                "sha", Instant.EPOCH);
    }
}
