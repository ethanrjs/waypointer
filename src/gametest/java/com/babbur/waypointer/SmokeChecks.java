package com.babbur.waypointer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Runs the smoke checks one after another so a failing check does not hide the ones after it.
 * Between checks it closes any open screen and restores the GUI scale; {@link #finish()} then
 * fails the run with every failed check.
 */
@SuppressWarnings("UnstableApiUsage")
final class SmokeChecks {
    private record Failure(String check, Throwable cause) {}

    private final ClientGameTestContext context;
    private final int guiScale;
    private final List<Failure> failures = new ArrayList<>();
    private int run;

    SmokeChecks(ClientGameTestContext context) {
        this.context = context;
        this.guiScale = context.computeOnClient(client -> client.options.guiScale().get());
    }

    /**
     * Screenshots the smoke suite keeps for people to look at; nothing compares them. build.gradle's
     * retainLaunchLogs copies them to build/reports for manual review.
     */
    static void screenshot(ClientGameTestContext context, String name) {
        context.takeScreenshot(name);
    }

    void run(String name, Consumer<ClientGameTestContext> check) {
        run++;
        Waypointer.LOGGER.info("Smoke check {}", name);
        try {
            check.accept(context);
        } catch (AssertionError | RuntimeException | LinkageError failure) {
            Waypointer.LOGGER.error("Smoke check {} failed", name, failure);
            failures.add(new Failure(name, failure));
        }
        try {
            restore();
        } catch (AssertionError | RuntimeException failure) {
            failures.add(new Failure(name + " (restoring state afterwards)", failure));
            throw summary();
        }
    }

    void finish() {
        if (!failures.isEmpty()) throw summary();
    }

    private void restore() {
        context.setScreen(() -> null);
        context.runOnClient(client -> {
            if (client.options.guiScale().get() != guiScale) {
                client.options.guiScale().set(guiScale);
                client.resizeGui();
            }
        });
        context.waitTick();
    }

    private AssertionError summary() {
        StringBuilder message = new StringBuilder()
                .append(failures.size()).append(" of ").append(run).append(" smoke checks failed:");
        for (Failure failure : failures) {
            message.append("\n  ").append(failure.check()).append(": ").append(failure.cause());
        }
        AssertionError summary = new AssertionError(message.toString(), failures.getFirst().cause());
        for (Failure failure : failures.subList(1, failures.size())) summary.addSuppressed(failure.cause());
        return summary;
    }
}
