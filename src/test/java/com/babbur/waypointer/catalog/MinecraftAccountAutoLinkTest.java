package com.babbur.waypointer.catalog;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinecraftAccountAutoLinkTest {

    @Test
    void startupVerifiesOnlyInstallationsThatAlreadyPublish() {
        PublisherIdentity fresh = PublisherIdentity.generate(Instant.parse("2026-12-01T00:00:00Z"));

        assertFalse(MinecraftAccountAutoLink.wanted(false, null));
        assertFalse(MinecraftAccountAutoLink.wanted(false, fresh), "never published: nothing to migrate");
        assertTrue(MinecraftAccountAutoLink.wanted(false, fresh.withPublisherName("OldName")),
                "a self-chosen name means routes may need to move to the account");
    }

    @Test
    void openingAPublishingScreenAlwaysVerifies() {
        PublisherIdentity fresh = PublisherIdentity.generate(Instant.parse("2026-12-01T00:00:00Z"));

        assertTrue(MinecraftAccountAutoLink.wanted(true, fresh));
        assertFalse(MinecraftAccountAutoLink.wanted(true, null));
    }

    @Test
    void onlyAnUnusableSessionIsReportedAsNeedingAnAccount() {
        assertEquals(MinecraftAccountAutoLink.State.ACCOUNT_REQUIRED,
                MinecraftAccountAutoLink.stateFor(MinecraftLinkException.Reason.ACCOUNT_REQUIRED));
        for (MinecraftLinkException.Reason reason : MinecraftLinkException.Reason.values()) {
            if (reason == MinecraftLinkException.Reason.ACCOUNT_REQUIRED) continue;
            assertEquals(MinecraftAccountAutoLink.State.FAILED, MinecraftAccountAutoLink.stateFor(reason));
        }
    }
}
