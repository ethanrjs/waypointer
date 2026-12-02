package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogApiException;
import com.babbur.waypointer.catalog.MinecraftLinkException;

import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * Which page of the three-page publish flow is showing, and what its footer buttons do. The
 * publish session stays the source of truth: a running publish always shows the progress page,
 * and a publish that stops short of a result (an edit) returns to the visibility page where it
 * can be started again.
 */
final class RoutePublishFlow {
    enum Page { DETAILS, VISIBILITY, PROGRESS }

    /** The footer's left button. */
    enum Back { CLOSE, DETAILS, VISIBILITY, EDIT_DETAILS }

    /** The footer's right button. */
    enum Primary { NEXT, PUBLISH, PUBLISH_AGAIN, BUSY, DONE, RETRY, EDIT_DETAILS, CHANGE_VISIBILITY }

    /** What the player can do about a failed publish. */
    enum Recovery { RETRY, EDIT_DETAILS, CHANGE_VISIBILITY, NONE }

    record Footer(Back back, boolean backEnabled, Primary primary, boolean primaryEnabled) {
    }

    private static final Set<String> FIX_IN_DETAILS = Set.of(
            "content_flagged", "title_taken", "duplicate_route", "empty_route", "zone_required",
            "payload_too_large", "request_too_large", "route_too_large", "invalid_route",
            "invalid_request");

    private Page page = Page.DETAILS;

    Page page() {
        return page;
    }

    void goTo(Page next) {
        if (next != null) page = next;
    }

    /** Follows the session; returns whether the page changed. */
    boolean sync(CatalogPublishSession.Phase phase) {
        Page before = page;
        if (phase != null && phase.busy()) {
            page = Page.PROGRESS;
        } else if (page == Page.PROGRESS && (phase == null
                || phase == CatalogPublishSession.Phase.IDLE)) {
            page = Page.VISIBILITY;
        }
        return page != before;
    }

    /** Next on the details page; returns whether the page changed. */
    boolean next(boolean formValid) {
        if (page != Page.DETAILS || !formValid) return false;
        page = Page.VISIBILITY;
        return true;
    }

    /** Esc: like the back button, except a finished publish simply closes. Null means blocked. */
    static Back escape(Page page, CatalogPublishSession.Snapshot state) {
        CatalogPublishSession.Phase phase = phase(state);
        if (phase.busy()) return null;
        if (page == Page.PROGRESS && phase == CatalogPublishSession.Phase.SUCCEEDED) return Back.CLOSE;
        return footer(page, state, true).back();
    }

    static Page target(Back back) {
        return switch (back) {
            case CLOSE -> null;
            case DETAILS, EDIT_DETAILS -> Page.DETAILS;
            case VISIBILITY -> Page.VISIBILITY;
        };
    }

    static Footer footer(Page page, CatalogPublishSession.Snapshot state, boolean formValid) {
        CatalogPublishSession.Phase phase = phase(state);
        boolean busy = phase.busy();
        return switch (page) {
            case DETAILS -> new Footer(Back.CLOSE, !busy, Primary.NEXT, formValid && !busy);
            case VISIBILITY -> new Footer(Back.DETAILS, !busy,
                    state != null && state.result() != null ? Primary.PUBLISH_AGAIN : Primary.PUBLISH,
                    formValid && !busy);
            case PROGRESS -> {
                if (busy) yield new Footer(Back.VISIBILITY, false, Primary.BUSY, false);
                if (phase == CatalogPublishSession.Phase.SUCCEEDED) {
                    yield new Footer(Back.EDIT_DETAILS, true, Primary.DONE, true);
                }
                if (phase == CatalogPublishSession.Phase.FAILED) {
                    Primary primary = switch (recovery(state.failure())) {
                        case RETRY -> Primary.RETRY;
                        case EDIT_DETAILS -> Primary.EDIT_DETAILS;
                        case CHANGE_VISIBILITY -> Primary.CHANGE_VISIBILITY;
                        case NONE -> Primary.DONE;
                    };
                    yield new Footer(Back.VISIBILITY, true, primary,
                            primary != Primary.RETRY || formValid);
                }
                yield new Footer(Back.VISIBILITY, true, Primary.PUBLISH, formValid);
            }
        };
    }

    /**
     * Rejections of the route's own content send the player back to fix it, the public daily
     * limit to the visibility choice, and anything transient (timeouts, dropped connections,
     * rate limits, a catalog outage) offers a retry. A 2xx reply that could not be confirmed is
     * not retried: the route may already exist.
     */
    static Recovery recovery(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof MinecraftLinkException link) {
            return link.reason() == MinecraftLinkException.Reason.WRONG_ACCOUNT ? Recovery.NONE : Recovery.RETRY;
        }
        if (!(cause instanceof CatalogApiException api)) return Recovery.RETRY;
        if (api.status() >= 200 && api.status() < 300) return Recovery.NONE;
        if ("daily_limit".equals(api.code())) return Recovery.CHANGE_VISIBILITY;
        if ("publisher_name_locked".equals(api.code())) return Recovery.NONE;
        if (FIX_IN_DETAILS.contains(api.code())) return Recovery.EDIT_DETAILS;
        return Recovery.RETRY;
    }

    private static CatalogPublishSession.Phase phase(CatalogPublishSession.Snapshot state) {
        return state == null ? CatalogPublishSession.Phase.IDLE : state.phase();
    }
}
