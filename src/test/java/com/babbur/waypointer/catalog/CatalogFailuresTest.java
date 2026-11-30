package com.babbur.waypointer.catalog;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CatalogFailuresTest {

    @BeforeEach
    void clear() {
        CatalogFailures.clearRecent();
    }

    @Test
    void oneFailureReportedTwiceIsOneEntryNamedByTheScreen() {
        CatalogApiException failure = new CatalogApiException(404, "not_found", "Gone");
        CatalogFailures.record("GET request", "/v1/routes/abc", failure);
        CatalogFailures.record("install", "abc", new CompletionException(failure));

        assertEquals(1, CatalogFailures.recent().size());
        CatalogFailures.Recent recent = CatalogFailures.recent().getFirst();
        assertEquals("install", recent.action());
        assertEquals("abc", recent.subject());
        assertTrue(recent.detail().contains("HTTP 404, not_found"), recent.detail());
    }

    @Test
    void unreadableRouteKeepsItsCauseAndCodeDetailsWithoutTheCode() {
        CatalogRouteDetails details = new CatalogRouteDetails(null, "WP:secretroutecode");
        IllegalArgumentException failure = new IllegalArgumentException("catalog route is not canonical wire-v9");
        CatalogFailures.attachPayload(failure, details);
        CatalogFailures.record("install", "abc", new CompletionException(failure));

        String detail = CatalogFailures.recent().getFirst().detail();
        assertTrue(detail.contains("not canonical wire-v9"), detail);
        assertTrue(detail.contains("code 18 chars, sha256 "), detail);
        assertTrue(detail.contains("CatalogFailuresTest.java:"), detail);
        assertFalse(detail.contains("secretroutecode"), detail);
    }

    @Test
    void repeatsCountUpAndOldEntriesDrop() {
        CatalogFailures.record("browse", "page", new IllegalStateException("x") {
            @Override public StackTraceElement[] getStackTrace() { return new StackTraceElement[0]; }
        });
        CatalogFailures.record("browse", "page", new IllegalStateException("x") {
            @Override public StackTraceElement[] getStackTrace() { return new StackTraceElement[0]; }
        });
        for (int i = 0; i < 20; i++) CatalogFailures.record("preview", "r" + i, new RuntimeException("y"));
        assertEquals(12, CatalogFailures.recent().size());
        assertEquals("r19", CatalogFailures.recent().getFirst().subject());
    }
}
