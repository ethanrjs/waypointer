package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogApiExceptions;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogPublishResult;
import com.babbur.waypointer.catalog.CatalogRouteSummary;
import com.babbur.waypointer.core.Waypoint;
import com.babbur.waypointer.core.WaypointGroup;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;

import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.AWAITING_REVIEW;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.FAILED;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.IDLE;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.LOADING_IDENTITY;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.VERIFYING_ACCOUNT;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.PUBLISHING;
import static com.babbur.waypointer.screen.CatalogPublishSession.Phase.SUCCEEDED;
import static com.babbur.waypointer.screen.RoutePublishFlow.Page.DETAILS;
import static com.babbur.waypointer.screen.RoutePublishFlow.Page.PROGRESS;
import static com.babbur.waypointer.screen.RoutePublishFlow.Page.VISIBILITY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoutePublishFlowTest {
    @Test
    void theFlowStartsOnDetailsWithPublicChosen() {
        RoutePublishFlow flow = new RoutePublishFlow();
        assertEquals(DETAILS, flow.page());
        WaypointGroup route = WaypointGroup.create("Route", "hub");
        route.add(Waypoint.at(1, 64, 2));
        CatalogPublishFormModel form = new CatalogPublishFormModel(route, null);
        assertEquals(CatalogPublishRequest.Visibility.PUBLIC, form.visibility());
    }

    @Test
    void nextNeedsAValidFormAndOnlyLeavesDetails() {
        RoutePublishFlow flow = new RoutePublishFlow();
        RoutePublishFlow.Footer invalid = RoutePublishFlow.footer(DETAILS, snapshot(IDLE, null, null), false);
        assertEquals(RoutePublishFlow.Back.CLOSE, invalid.back());
        assertTrue(invalid.backEnabled());
        assertEquals(RoutePublishFlow.Primary.NEXT, invalid.primary());
        assertFalse(invalid.primaryEnabled());

        assertFalse(flow.next(false));
        assertEquals(DETAILS, flow.page());
        assertTrue(flow.next(true));
        assertEquals(VISIBILITY, flow.page());
        assertFalse(flow.next(true), "next does nothing off the details page");
        assertEquals(VISIBILITY, flow.page());
    }

    @Test
    void visibilityPageGoesBackToDetailsOrPublishes() {
        RoutePublishFlow.Footer fresh = RoutePublishFlow.footer(VISIBILITY, snapshot(IDLE, null, null), true);
        assertEquals(RoutePublishFlow.Back.DETAILS, fresh.back());
        assertEquals(RoutePublishFlow.Primary.PUBLISH, fresh.primary());
        assertTrue(fresh.primaryEnabled());
        assertEquals(DETAILS, RoutePublishFlow.target(fresh.back()));

        RoutePublishFlow.Footer afterSuccess = RoutePublishFlow.footer(
                VISIBILITY, snapshot(SUCCEEDED, null, result()), true);
        assertEquals(RoutePublishFlow.Primary.PUBLISH_AGAIN, afterSuccess.primary());
        assertFalse(RoutePublishFlow.footer(VISIBILITY, snapshot(IDLE, null, null), false)
                .primaryEnabled());
    }

    @Test
    void aRunningPublishAlwaysShowsProgressAndLocksNavigation() {
        RoutePublishFlow flow = new RoutePublishFlow();
        flow.next(true);
        for (CatalogPublishSession.Phase phase : new CatalogPublishSession.Phase[]{
                LOADING_IDENTITY, PUBLISHING, AWAITING_REVIEW}) {
            flow.goTo(DETAILS);
            assertTrue(flow.sync(phase));
            assertEquals(PROGRESS, flow.page());
            RoutePublishFlow.Footer busy = RoutePublishFlow.footer(PROGRESS, snapshot(phase, null, null), true);
            assertFalse(busy.backEnabled());
            assertEquals(RoutePublishFlow.Primary.BUSY, busy.primary());
            assertFalse(busy.primaryEnabled());
            assertNull(RoutePublishFlow.escape(PROGRESS, snapshot(phase, null, null)), "esc is blocked");
        }
    }

    @Test
    void anEditReturnsToVisibilityAndTheResultStaysPut() {
        RoutePublishFlow flow = new RoutePublishFlow();
        assertTrue(flow.sync(LOADING_IDENTITY));
        assertEquals(PROGRESS, flow.page());
        assertFalse(flow.sync(VERIFYING_ACCOUNT), "verifying the account is part of the progress page");
        assertTrue(flow.sync(IDLE));
        assertEquals(VISIBILITY, flow.page());
        assertTrue(flow.sync(PUBLISHING));
        assertEquals(PROGRESS, flow.page());
        assertFalse(flow.sync(SUCCEEDED));
        assertEquals(PROGRESS, flow.page());

        flow.goTo(DETAILS);
        assertFalse(flow.sync(FAILED), "a past result never pulls the player off another page");
        assertFalse(flow.sync(IDLE));
        assertEquals(DETAILS, flow.page());

        flow.goTo(PROGRESS);
        assertTrue(flow.sync(IDLE));
        assertEquals(VISIBILITY, flow.page());
        flow.goTo(null);
        assertEquals(VISIBILITY, flow.page());
    }

    @Test
    void successOffersEditingAndClosing() {
        CatalogPublishSession.Snapshot done = snapshot(SUCCEEDED, null, result());
        RoutePublishFlow.Footer footer = RoutePublishFlow.footer(PROGRESS, done, true);
        assertEquals(RoutePublishFlow.Back.EDIT_DETAILS, footer.back());
        assertTrue(footer.backEnabled());
        assertEquals(DETAILS, RoutePublishFlow.target(footer.back()));
        assertEquals(RoutePublishFlow.Primary.DONE, footer.primary());
        assertTrue(footer.primaryEnabled());
        assertEquals(RoutePublishFlow.Back.CLOSE, RoutePublishFlow.escape(PROGRESS, done));
        assertNull(RoutePublishFlow.target(RoutePublishFlow.Back.CLOSE));
        assertEquals(RoutePublishFlow.Back.DETAILS,
                RoutePublishFlow.escape(VISIBILITY, snapshot(IDLE, null, null)));
        assertEquals(RoutePublishFlow.Back.CLOSE,
                RoutePublishFlow.escape(DETAILS, snapshot(IDLE, null, null)));
        assertEquals(RoutePublishFlow.Back.CLOSE, RoutePublishFlow.escape(DETAILS, null));
    }

    @Test
    void failuresSendThePlayerWhereTheyCanFixThem() {
        assertPrimary(RoutePublishFlow.Primary.EDIT_DETAILS,
                CatalogApiExceptions.withCode(422, "content_flagged", "flagged"));
        assertPrimary(RoutePublishFlow.Primary.EDIT_DETAILS,
                new CompletionException(CatalogApiExceptions.withCode(409, "title_taken", "taken")));
        assertPrimary(RoutePublishFlow.Primary.EDIT_DETAILS,
                CatalogApiExceptions.withCode(413, "route_too_large", "big"));
        assertPrimary(RoutePublishFlow.Primary.CHANGE_VISIBILITY,
                CatalogApiExceptions.withCode(429, "daily_limit", "three a day"));
        assertPrimary(RoutePublishFlow.Primary.RETRY,
                CatalogApiExceptions.withCode(429, "rate_limited", "slow down"));
        assertPrimary(RoutePublishFlow.Primary.RETRY,
                CatalogApiExceptions.withCode(503, "publishing_disabled", "off"));
        assertPrimary(RoutePublishFlow.Primary.RETRY, new CompletionException(new TimeoutException()));
        assertPrimary(RoutePublishFlow.Primary.RETRY, new IOException("connection reset"));
        assertPrimary(RoutePublishFlow.Primary.DONE,
                CatalogApiExceptions.withCode(201, "publish_response_mismatch", "other route"));
        assertPrimary(RoutePublishFlow.Primary.DONE,
                CatalogApiExceptions.withCode(409, "publisher_name_locked", "permanent"));

        RoutePublishFlow.Footer flagged = RoutePublishFlow.footer(PROGRESS, snapshot(FAILED,
                CatalogApiExceptions.withCode(422, "content_flagged", "flagged"), null), false);
        assertEquals(RoutePublishFlow.Back.VISIBILITY, flagged.back());
        assertTrue(flagged.primaryEnabled(), "fixing details does not need a valid form first");
        RoutePublishFlow.Footer retryInvalid = RoutePublishFlow.footer(PROGRESS, snapshot(FAILED,
                new IOException("reset"), null), false);
        assertFalse(retryInvalid.primaryEnabled());
        assertEquals(RoutePublishFlow.Back.VISIBILITY,
                RoutePublishFlow.escape(PROGRESS, snapshot(FAILED, new IOException("reset"), null)));
    }

    @Test
    void progressWithoutAPublishCanStillStartOne() {
        RoutePublishFlow.Footer idle = RoutePublishFlow.footer(PROGRESS, null, true);
        assertEquals(RoutePublishFlow.Primary.PUBLISH, idle.primary());
        assertTrue(idle.primaryEnabled());
    }

    private static void assertPrimary(RoutePublishFlow.Primary expected, Throwable failure) {
        RoutePublishFlow.Footer footer = RoutePublishFlow.footer(PROGRESS, snapshot(FAILED, failure, null), true);
        assertEquals(expected, footer.primary(), () -> failure + " offered the wrong recovery");
        assertTrue(footer.backEnabled());
    }

    private static CatalogPublishSession.Snapshot snapshot(
            CatalogPublishSession.Phase phase, Throwable failure, CatalogPublishResult result) {
        return new CatalogPublishSession.Snapshot(phase, null, result, result == null ? null : "WP:x",
                failure, false, false, phase == AWAITING_REVIEW, 1);
    }

    private static CatalogPublishResult result() {
        return new CatalogPublishResult(new CatalogRouteSummary(
                "AAAAAAAAAAAAAAAAAAAAAA", "Route", "Description", "Tester", "", false,
                "public", "hub", "Hub", 1, 1, 9, 1,
                0, "", "", "/r/AAAAAAAAAAAAAAAAAAAAAA"), "manage-token");
    }
}
