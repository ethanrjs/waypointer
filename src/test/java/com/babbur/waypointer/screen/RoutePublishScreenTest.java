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
    void descriptionRequiresTenToFiveHundredTrimmedCharacters() {
        assertFalse(RoutePublishScreen.descriptionLengthValid(null));
        assertFalse(RoutePublishScreen.descriptionLengthValid("         "));
        assertFalse(RoutePublishScreen.descriptionLengthValid("123456789"));
        assertTrue(RoutePublishScreen.descriptionLengthValid("1234567890"));
        assertTrue(RoutePublishScreen.descriptionLengthValid("  1234567890  "));
        assertTrue(RoutePublishScreen.descriptionLengthValid("x".repeat(500)));
        assertFalse(RoutePublishScreen.descriptionLengthValid("x".repeat(501)));
        assertTrue(RoutePublishScreen.descriptionLengthValid("😀".repeat(500)));
        assertFalse(RoutePublishScreen.descriptionLengthValid("😀".repeat(501)));
    }

    @Test
    void multilineDescriptionPreservesLinesAndCountsDownAfterOneHundred() {
        assertTrue(RoutePublishScreen.normalizeDescriptionInput("line one\r\nline two")
                .equals("line one\nline two"));
        assertTrue(RoutePublishScreen.normalizeDescriptionInput("😀".repeat(501))
                .equals("😀".repeat(500)));
        assertTrue(RoutePublishScreen.descriptionCharactersRemaining("x".repeat(99)) < 0);
        assertTrue(RoutePublishScreen.descriptionCharactersRemaining("x".repeat(100)) == 400);
        assertTrue(RoutePublishScreen.descriptionCharactersRemaining("😀".repeat(500)) == 0);
    }

    @Test
    void anInsertThatOverflowsTheDescriptionIsRefusedInsteadOfCuttingItsEnd() {
        String full = "a".repeat(499) + "z";
        assertEquals(full, RoutePublishScreen.descriptionAfterEdit(
                full, "a".repeat(10) + "X" + full.substring(10)));
        assertEquals(full, RoutePublishScreen.descriptionAfterEdit(full, full + "X"));
        assertEquals("b".repeat(500), RoutePublishScreen.descriptionAfterEdit("", "b".repeat(600)));
        assertEquals("abXc", RoutePublishScreen.descriptionAfterEdit("abc", "abXc"));
        assertEquals(full.substring(1), RoutePublishScreen.descriptionAfterEdit(full, full.substring(1)));
    }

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
