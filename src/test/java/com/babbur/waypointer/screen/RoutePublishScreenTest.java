package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.MinecraftAccountAutoLink;
import com.babbur.waypointer.catalog.MinecraftSession;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.core.WaypointPaint;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RoutePublishScreenTest {

    @Test
    void backCannotDestroyAnInFlightPublishSession() {
        assertFalse(RoutePublishScreen.canNavigateBack(
                CatalogPublishSession.Phase.LOADING_IDENTITY));
        assertFalse(RoutePublishScreen.canNavigateBack(
                CatalogPublishSession.Phase.PUBLISHING));
        assertFalse(RoutePublishScreen.canNavigateBack(
                CatalogPublishSession.Phase.AWAITING_REVIEW));
        assertTrue(RoutePublishScreen.canNavigateBack(CatalogPublishSession.Phase.IDLE));
        assertFalse(RoutePublishScreen.canNavigateBack(
                CatalogPublishSession.Phase.VERIFYING_ACCOUNT));
        assertTrue(RoutePublishScreen.canNavigateBack(CatalogPublishSession.Phase.SUCCEEDED));
        assertTrue(RoutePublishScreen.canNavigateBack(CatalogPublishSession.Phase.FAILED));
    }

    @Test
    void warnsOnlyWhenAnEffectiveCustomPaintWouldBeOmitted() {
        WaypointGroup route = WaypointGroup.create("Painted", "hub");
        assertFalse(RoutePublishScreen.customPaintOmitted(route));

        route.setPaint(WaypointPaint.solid(0x123456));
        assertTrue(RoutePublishScreen.customPaintOmitted(route));

        route.setPaintEnabled(false);
        assertFalse(RoutePublishScreen.customPaintOmitted(route));
        assertFalse(RoutePublishScreen.customPaintOmitted(null));
    }

    @Test
    void accountLineNamesTheSignedInAccountBeforeVerificationFinishes() {
        var account = new MinecraftSession.Account(UUID.randomUUID(), "Babbur");

        // Verification is automatic, so the line never asks the player to verify anything.
        assertEquals("Babbur", RoutePublishScreen.accountName(null, account, MinecraftAccountAutoLink.State.IDLE));
        assertEquals("Babbur", RoutePublishScreen.accountName(null, account, MinecraftAccountAutoLink.State.RUNNING));
        assertEquals("Babbur", RoutePublishScreen.accountName(null, account, MinecraftAccountAutoLink.State.FAILED));
        // Only a session that cannot be verified gets the "sign in" message instead of a name.
        assertNull(RoutePublishScreen.accountName(null, account, MinecraftAccountAutoLink.State.ACCOUNT_REQUIRED));
        assertNull(RoutePublishScreen.accountName(null, null, MinecraftAccountAutoLink.State.IDLE));
        assertNull(RoutePublishScreen.accountName(
                null, new MinecraftSession.Account(UUID.randomUUID(), " "), MinecraftAccountAutoLink.State.IDLE));
    }
}
