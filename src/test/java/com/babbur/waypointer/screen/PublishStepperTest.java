package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogApiExceptions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

import static com.babbur.waypointer.screen.PublishStepper.MIN_DWELL_MS;
import static com.babbur.waypointer.screen.PublishStepper.StepState.ACTIVE;
import static com.babbur.waypointer.screen.PublishStepper.StepState.DONE;
import static com.babbur.waypointer.screen.PublishStepper.StepState.FAILED;
import static com.babbur.waypointer.screen.PublishStepper.StepState.PENDING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublishStepperTest {
    private static final PublishStepper.Target UPLOADING =
            new PublishStepper.Target(PublishStepper.Stage.UPLOADING, null, PublishStepper.Label.NONE);
    private static final PublishStepper.Target REVIEWING =
            new PublishStepper.Target(PublishStepper.Stage.REVIEWING, null, PublishStepper.Label.NONE);
    private static final PublishStepper.Target PUBLISHED =
            new PublishStepper.Target(PublishStepper.Stage.PUBLISHED, null, PublishStepper.Label.NONE);

    @Test
    void sessionPhasesMapToTheStepTheRequestIsReallyOn() {
        assertEquals(PublishStepper.Target.IDLE, PublishStepper.target(null));
        assertEquals(PublishStepper.Target.IDLE, PublishStepper.target(
                snapshot(CatalogPublishSession.Phase.IDLE, null, false)));
        PublishStepper.Target verifying = PublishStepper.target(
                snapshot(CatalogPublishSession.Phase.VERIFYING_ACCOUNT, null, false));
        assertEquals(PublishStepper.Stage.UPLOADING, verifying.stage());
        assertTrue(verifying.verifying());
        assertEquals(UPLOADING, PublishStepper.target(
                snapshot(CatalogPublishSession.Phase.LOADING_IDENTITY, null, false)));
        assertEquals(UPLOADING, PublishStepper.target(
                snapshot(CatalogPublishSession.Phase.PUBLISHING, null, false)));
        assertEquals(REVIEWING, PublishStepper.target(
                snapshot(CatalogPublishSession.Phase.AWAITING_REVIEW, null, true)));
        assertEquals(PUBLISHED, PublishStepper.target(
                snapshot(CatalogPublishSession.Phase.SUCCEEDED, null, true)));

        PublishStepper.Target flagged = PublishStepper.target(snapshot(
                CatalogPublishSession.Phase.FAILED,
                CatalogApiExceptions.withCode(422, "content_flagged", "text flagged"), true));
        assertEquals(PublishStepper.Stage.FAILED, flagged.stage());
        assertEquals(PublishStepper.Step.REVIEW, flagged.failedAt());
        assertEquals(PublishStepper.Label.FLAGGED, flagged.failure());
    }

    @Test
    void failuresLandOnlyOnTheStepTheClientCanVouchFor() {
        assertFailure(PublishStepper.Step.REVIEW, PublishStepper.Label.FLAGGED,
                new CompletionException(CatalogApiExceptions.withCode(
                        422, "content_flagged", "preview flagged")), true);
        for (String code : List.of("title_taken", "rate_limited", "invalid_route", "daily_limit")) {
            int status = code.equals("rate_limited") ? 429 : 409;
            assertFailure(PublishStepper.Step.UPLOAD, PublishStepper.Label.REJECTED,
                    CatalogApiExceptions.withCode(status, code, code), true);
        }
        assertFailure(PublishStepper.Step.UPLOAD, PublishStepper.Label.REJECTED,
                CatalogApiExceptions.withCode(503, "publishing_disabled", "off"), true);
        assertFailure(PublishStepper.Step.REVIEW, PublishStepper.Label.FAILED,
                CatalogApiExceptions.withCode(500, "internal_error", "boom"), true);
        assertFailure(PublishStepper.Step.UPLOAD, PublishStepper.Label.FAILED,
                CatalogApiExceptions.withCode(502, "bad_gateway", "boom"), false);
        assertFailure(PublishStepper.Step.PUBLISHED, PublishStepper.Label.UNCONFIRMED,
                CatalogApiExceptions.withCode(201, "publish_response_mismatch", "other route"), true);

        assertFailure(PublishStepper.Step.REVIEW, PublishStepper.Label.NO_RESPONSE,
                new CompletionException(new TimeoutException()), true);
        assertFailure(PublishStepper.Step.REVIEW, PublishStepper.Label.NO_RESPONSE,
                new HttpTimeoutException("request timed out"), true);
        assertFailure(PublishStepper.Step.REVIEW, PublishStepper.Label.FAILED,
                new IOException("connection reset"), true);
        assertFailure(PublishStepper.Step.UPLOAD, PublishStepper.Label.FAILED,
                new HttpTimeoutException("connect timed out"), false);
        assertFailure(PublishStepper.Step.UPLOAD, PublishStepper.Label.FAILED,
                new IllegalStateException("identity unavailable"), false);
    }

    @Test
    void eachStepIsHeldForTheMinimumDwellBeforeTheNextShows() {
        PublishStepper stepper = new PublishStepper();
        assertTrue(stepper.view().idle());
        assertEquals(List.of(PENDING, PENDING, PENDING), stepper.view().steps());

        assertTrue(stepper.update(UPLOADING, 1_000));
        assertEquals(PublishStepper.Stage.UPLOADING, stepper.shownStage());
        assertEquals(PublishStepper.Label.PUBLISHING, stepper.view().label());

        // The real request finished almost at once; the display still walks 1 -> 2 -> 3.
        assertFalse(stepper.update(PUBLISHED, 1_010));
        assertFalse(stepper.update(PUBLISHED, 1_000 + MIN_DWELL_MS - 1));
        assertTrue(stepper.update(PUBLISHED, 1_000 + MIN_DWELL_MS));
        PublishStepper.View reviewing = stepper.view();
        assertEquals(List.of(DONE, ACTIVE, PENDING), reviewing.steps());
        assertEquals(PublishStepper.Step.REVIEW, reviewing.labelStep());
        assertEquals(PublishStepper.Label.WAITING_FOR_REVIEW, reviewing.label());
        assertTrue(reviewing.live());
        assertTrue(reviewing.connectorReached(PublishStepper.Step.UPLOAD));
        assertFalse(reviewing.connectorReached(PublishStepper.Step.REVIEW));

        assertFalse(stepper.update(PUBLISHED, 1_000 + MIN_DWELL_MS * 2 - 1));
        assertTrue(stepper.update(PUBLISHED, 1_000 + MIN_DWELL_MS * 2));
        PublishStepper.View published = stepper.view();
        assertEquals(List.of(DONE, DONE, ACTIVE), published.steps());
        assertEquals(PublishStepper.Label.PUBLISHED, published.label());
        assertEquals(PublishStepper.Step.PUBLISHED, published.labelStep());
        assertFalse(published.live(), "the finished row stops pulsing");
        assertTrue(published.connectorReached(PublishStepper.Step.REVIEW));
        assertFalse(published.connectorReached(PublishStepper.Step.PUBLISHED));
        assertFalse(stepper.update(PUBLISHED, 9_999));
    }

    @Test
    void aFailureSkipsTheRemainingDwellAndANewAttemptStartsOver() {
        PublishStepper stepper = new PublishStepper();
        stepper.update(UPLOADING, 0);
        stepper.update(REVIEWING, 10);
        assertEquals(PublishStepper.Stage.UPLOADING, stepper.shownStage());

        PublishStepper.Target flagged = PublishStepper.failure(
                CatalogApiExceptions.withCode(422, "content_flagged", "flagged"), true);
        assertTrue(stepper.update(flagged, 20));
        PublishStepper.View failed = stepper.view();
        assertEquals(PublishStepper.Stage.FAILED, stepper.shownStage());
        assertEquals(List.of(DONE, FAILED, PENDING), failed.steps());
        assertEquals(PublishStepper.Label.FLAGGED, failed.label());
        assertEquals(PublishStepper.Step.REVIEW, failed.labelStep());
        assertFalse(failed.live());
        assertTrue(failed.connectorReached(PublishStepper.Step.UPLOAD));

        PublishStepper.View rejected = viewAfter(PublishStepper.failure(
                CatalogApiExceptions.withCode(409, "title_taken", "taken"), true));
        assertEquals(List.of(FAILED, PENDING, PENDING), rejected.steps());
        assertFalse(rejected.connectorReached(PublishStepper.Step.UPLOAD));

        assertTrue(stepper.update(UPLOADING, 30));
        assertEquals(List.of(ACTIVE, PENDING, PENDING), stepper.view().steps());
        assertTrue(stepper.update(PublishStepper.Target.IDLE, 40));
        assertTrue(stepper.view().idle());
        assertNull(stepper.view().labelStep());
        assertFalse(stepper.update(null, 50));
    }

    @Test
    void publishingAgainAfterSuccessRestartsAtTheUploadStep() {
        PublishStepper stepper = new PublishStepper();
        long now = 0;
        stepper.update(UPLOADING, now);
        for (int i = 0; i < 3; i++) stepper.update(PUBLISHED, now += MIN_DWELL_MS);
        assertEquals(PublishStepper.Stage.PUBLISHED, stepper.shownStage());

        assertTrue(stepper.update(UPLOADING, now + 1));
        assertEquals(PublishStepper.Stage.UPLOADING, stepper.shownStage());
        assertFalse(stepper.update(REVIEWING, now + 2), "the new upload step gets its own dwell");
    }

    @Test
    void theLargestTileSizeThatFitsIsChosen() {
        PublishStepper.Size xl = PublishStepper.Size.XL;
        PublishStepper.Size large = PublishStepper.Size.LARGE;
        PublishStepper.Size compact = PublishStepper.Size.COMPACT;
        for (PublishStepper.Size size : PublishStepper.Size.values()) {
            assertEquals(Icons.SIZE * size.iconScale + 8, size.tile, size + " keeps a 4px inset");
        }
        assertEquals(xl, PublishStepper.Size.fitting(392, 200));
        assertEquals(large, PublishStepper.Size.fitting(xl.width() - 1, 200));
        assertEquals(large, PublishStepper.Size.fitting(392, xl.height() - 1));
        assertEquals(compact, PublishStepper.Size.fitting(392, large.height() - 1));
        assertEquals(compact, PublishStepper.Size.fitting(10, 10), "never nothing");
        assertTrue(large.width() <= 176, "fits the narrowest publish form");
    }

    private static PublishStepper.View viewAfter(PublishStepper.Target target) {
        PublishStepper stepper = new PublishStepper();
        stepper.update(target, 0);
        return stepper.view();
    }

    @Test
    void theUploadStepSaysWhileTheAccountIsBeingVerified() {
        PublishStepper stepper = new PublishStepper();
        assertTrue(stepper.update(PublishStepper.target(CatalogPublishSession.Phase.VERIFYING_ACCOUNT, null, false), 0));
        assertEquals(PublishStepper.Label.VERIFYING, stepper.view().label());
        assertEquals(ACTIVE, stepper.view().state(PublishStepper.Step.UPLOAD));
        assertTrue(stepper.update(PublishStepper.target(CatalogPublishSession.Phase.PUBLISHING, null, false), 1));
        assertEquals(PublishStepper.Label.PUBLISHING, stepper.view().label());
        assertNull(PublishStepperView.label(PublishStepper.Label.NONE));

        assertFailure(PublishStepper.Step.UPLOAD, PublishStepper.Label.UNVERIFIED,
                new CompletionException(new com.babbur.waypointer.catalog.MinecraftLinkException(
                        com.babbur.waypointer.catalog.MinecraftLinkException.Reason.ACCOUNT_REQUIRED, "offline")),
                false);
    }

    private static void assertFailure(
            PublishStepper.Step step, PublishStepper.Label label, Throwable failure, boolean bodySent) {
        PublishStepper.Target target = PublishStepper.failure(failure, bodySent);
        assertEquals(PublishStepper.Stage.FAILED, target.stage());
        assertEquals(step, target.failedAt(), () -> failure + " placed on the wrong step");
        assertEquals(label, target.failure(), () -> failure + " got the wrong label");
    }

    private static CatalogPublishSession.Snapshot snapshot(
            CatalogPublishSession.Phase phase, Throwable failure, boolean bodySent) {
        return new CatalogPublishSession.Snapshot(
                phase, null, null, null, failure, false, false, bodySent, 1);
    }
}
