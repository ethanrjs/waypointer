package com.babbur.waypointer.screen;

import com.babbur.waypointer.screen.ui.RequestGate;

/**
 * The community browser's request gates: one {@link RequestGate} per kind of request (list, detail,
 * preview), so a new search does not cancel an install or a preview. An install is accepted only
 * while it is the latest attempt and the selection has not moved since it started.
 */
final class CatalogScreenRequestTracker {
    private final RequestGate list = new RequestGate();
    private final RequestGate detail = new RequestGate();
    private final RequestGate preview = new RequestGate();
    private long installAttempt;

    record InstallTicket(long attempt, long detailTicket) {
    }

    void activate() {
        list.activate();
        detail.activate();
        preview.activate();
    }

    boolean active() {
        return list.active();
    }

    void invalidateForSearch() {
        list.invalidate();
        detail.invalidate();
    }

    long beginList(boolean resetsSelection) {
        long ticket = list.next();
        if (resetsSelection) detail.invalidate();
        return ticket;
    }

    boolean acceptsList(long ticket) {
        return list.accepts(ticket);
    }

    void selectionChanged() {
        detail.invalidate();
    }

    InstallTicket beginInstall() {
        return new InstallTicket(++installAttempt, detail.next());
    }

    boolean latestInstallAttempt(InstallTicket ticket) {
        return ticket != null && ticket.attempt() == installAttempt;
    }

    boolean acceptsInstall(InstallTicket ticket, boolean sameTarget) {
        return latestInstallAttempt(ticket) && detail.accepts(ticket.detailTicket()) && sameTarget;
    }

    long previewTicket() {
        return preview.current();
    }

    boolean acceptsPreview(long ticket) {
        return preview.accepts(ticket);
    }

    void deactivate() {
        list.deactivate();
        detail.deactivate();
        preview.deactivate();
    }
}
