package com.babbur.waypointer.api;

import com.babbur.waypointer.api.internal.DefaultWaypointerApi;
import com.babbur.waypointer.core.ActiveGroupManager;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WaypointerApiEntrypointsTest {

    @Test
    void entrypointInvokerContinuesAfterFailures() {
        ActiveGroupManager manager = new ActiveGroupManager();
        WaypointerApi api = new DefaultWaypointerApi(manager);
        List<String> failures = new ArrayList<>();
        AtomicInteger successful = new AtomicInteger();

        int invoked = WaypointerApiEntrypoints.invokeEntrypoints(List.of(
                WaypointerApiEntrypoints.named("ok-a", ignored -> successful.incrementAndGet()),
                WaypointerApiEntrypoints.named("bad", ignored -> {
                    throw new IllegalStateException("boom");
                }),
                WaypointerApiEntrypoints.named("ok-b", ignored -> successful.incrementAndGet())
        ), api, (modId, error) -> failures.add(modId + ":" + error.getMessage()));

        assertEquals(2, invoked);
        assertEquals(2, successful.get());
        assertEquals(List.of("bad:boom"), failures);
    }
}
