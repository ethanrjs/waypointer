package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogPublication;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublishedRoutesUiStateTest {
    @Test
    void loadAndPostDeleteRefreshKeepOnlyTheCurrentApiRoot() {
        CatalogPublication first = publication("one", "https://one");
        CatalogPublication second = publication("two", "https://two");

        assertEquals(List.of(first), PublishedRoutesUiState.forApiRoot(
                List.of(first, second), "https://one"));
        assertTrue(PublishedRoutesUiState.forApiRoot(null, "https://one").isEmpty());
        assertTrue(PublishedRoutesUiState.forApiRoot(List.of(first), null).isEmpty());
    }

    @Test
    void actionsFollowSelectionIdentityBusyAndTheLinkToThisDevice() {
        var changed = PublishedRoutesUiState.actions(true, true, false, PublishedRoutesScreen.LinkState.CHANGED);
        assertTrue(changed.copy() && changed.edit() && changed.delete() && changed.publish());
        assertFalse(changed.chooseRoutes());

        var same = PublishedRoutesUiState.actions(true, true, false, PublishedRoutesScreen.LinkState.SAME);
        assertTrue(same.edit());
        assertFalse(same.publish(), "nothing to publish when the copy matches");
        assertFalse(PublishedRoutesUiState.actions(true, true, false,
                PublishedRoutesScreen.LinkState.UNKNOWN).publish());
        assertFalse(PublishedRoutesUiState.actions(true, true, false, null).publish());

        var unlinked = PublishedRoutesUiState.actions(true, true, false, PublishedRoutesScreen.LinkState.NOT_LINKED);
        assertTrue(unlinked.publish() && unlinked.chooseRoutes());
        assertTrue(PublishedRoutesUiState.actions(true, true, false,
                PublishedRoutesScreen.LinkState.MISSING).chooseRoutes());

        var noIdentity = PublishedRoutesUiState.actions(true, false, false, PublishedRoutesScreen.LinkState.CHANGED);
        assertTrue(noIdentity.copy(), "a share code needs no signing key");
        assertFalse(noIdentity.edit() || noIdentity.delete() || noIdentity.publish());

        var busy = PublishedRoutesUiState.actions(true, true, true, PublishedRoutesScreen.LinkState.CHANGED);
        assertFalse(busy.copy() || busy.edit() || busy.delete() || busy.publish());
        var none = PublishedRoutesUiState.actions(false, true, false, PublishedRoutesScreen.LinkState.CHANGED);
        assertFalse(none.copy() || none.edit() || none.delete() || none.publish());
    }

    @Test
    void everyLinkStateHasANoticeThatExplainsPublishChanges() {
        assertEquals(PublishedRoutesUiState.Notice.CHECKING, PublishedRoutesUiState.notice(null));
        assertEquals(PublishedRoutesUiState.Notice.CHECKING,
                PublishedRoutesUiState.notice(PublishedRoutesScreen.LinkState.UNKNOWN));
        assertEquals(PublishedRoutesUiState.Notice.SAME,
                PublishedRoutesUiState.notice(PublishedRoutesScreen.LinkState.SAME));
        assertEquals(PublishedRoutesUiState.Notice.CHANGED,
                PublishedRoutesUiState.notice(PublishedRoutesScreen.LinkState.CHANGED));
        assertEquals(PublishedRoutesUiState.Notice.MISSING,
                PublishedRoutesUiState.notice(PublishedRoutesScreen.LinkState.MISSING));
        assertEquals(PublishedRoutesUiState.Notice.NOT_LINKED,
                PublishedRoutesUiState.notice(PublishedRoutesScreen.LinkState.NOT_LINKED));
    }

    private static CatalogPublication publication(String routeId, String apiRoot) {
        return new CatalogPublication(
                routeId, "publisher", "Publisher", "Title " + routeId,
                "A route description.",
                CatalogPublishRequest.Visibility.PUBLIC,
                "crystal_hollows", 1, 9, "2026-01-01T00:00:00Z",
                "/r/" + routeId, apiRoot, "sha256", Instant.EPOCH);
    }
}
