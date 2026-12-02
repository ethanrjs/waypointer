package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogApiException;
import com.babbur.waypointer.catalog.MinecraftLinkException;

import java.net.http.HttpTimeoutException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;

/**
 * What the publish screen's three-step progress row shows. The session reports where the real
 * request is; this model walks the display towards it one step at a time, holding each step for
 * at least {@link #MIN_DWELL_MS} so a millisecond-long upload still reads as its own step.
 * Failures and resets skip the walk. Only the display is delayed, never the request or result.
 */
final class PublishStepper {
    static final long MIN_DWELL_MS = 650L;

    enum Step { UPLOAD, REVIEW, PUBLISHED }

    enum StepState { PENDING, ACTIVE, DONE, FAILED }

    enum Label {
        NONE, VERIFYING, PUBLISHING, WAITING_FOR_REVIEW, PUBLISHED,
        FLAGGED, REJECTED, NO_RESPONSE, UNCONFIRMED, UNVERIFIED, FAILED
    }

    enum Stage { IDLE, UPLOADING, REVIEWING, PUBLISHED, FAILED }

    /** Tile sizes, largest first; the progress page uses the largest that fits. */
    enum Size {
        XL(56, 3, 40),
        LARGE(40, 2, 28),
        COMPACT(24, 1, 16);

        static final int LABEL_GAP = 4;
        static final int LABEL_H = 9;

        final int tile;
        final int iconScale;
        final int connector;

        Size(int tile, int iconScale, int connector) {
            this.tile = tile;
            this.iconScale = iconScale;
            this.connector = connector;
        }

        int height() {
            return tile + LABEL_GAP + LABEL_H;
        }

        int width() {
            return tile * 3 + connector * 2;
        }

        /** The largest size that fits, falling back to the smallest. */
        static Size fitting(int width, int height) {
            for (Size size : values()) {
                if (size.width() <= width && size.height() <= height) return size;
            }
            return COMPACT;
        }
    }

    /** {@code verifying}: the upload step is still proving the Minecraft account. */
    record Target(Stage stage, Step failedAt, Label failure, boolean verifying) {
        static final Target IDLE = new Target(Stage.IDLE, null, Label.NONE);

        Target(Stage stage, Step failedAt, Label failure) {
            this(stage, failedAt, failure, false);
        }
    }

    record View(List<StepState> steps, Step labelStep, Label label, boolean live) {
        StepState state(Step step) {
            return steps.get(step.ordinal());
        }

        /** The connector after {@code step} turns green once the next step is reached. */
        boolean connectorReached(Step step) {
            int next = step.ordinal() + 1;
            return next < steps.size() && steps.get(next) != StepState.PENDING;
        }

        boolean idle() {
            return label == Label.NONE;
        }
    }

    private static final Set<String> REJECTED_BEFORE_REVIEW = Set.of("publishing_disabled");

    private int shown = -1;
    private long shownSince;
    private Target failed;
    private boolean verifying;

    /** Moves the display at most one step towards {@code target}; returns whether it changed. */
    boolean update(Target target, long nowMillis) {
        Target goal = target == null ? Target.IDLE : target;
        int before = shown;
        Target failedBefore = failed;
        boolean verifyingBefore = verifying;
        verifying = goal.verifying();
        switch (goal.stage()) {
            case IDLE -> {
                shown = -1;
                failed = null;
            }
            case FAILED -> failed = goal;
            default -> {
                if (failed != null) {
                    failed = null;
                    shown = -1;
                }
                int wanted = goal.stage().ordinal() - Stage.UPLOADING.ordinal();
                if (shown < 0 || shown > wanted) {
                    shown = shown < 0 ? 0 : wanted;
                    shownSince = nowMillis;
                } else if (shown < wanted && nowMillis - shownSince >= MIN_DWELL_MS) {
                    shown++;
                    shownSince = nowMillis;
                }
            }
        }
        return shown != before || !Objects.equals(failed, failedBefore) || verifying != verifyingBefore;
    }

    /** The step the display currently stands on, or {@link Stage#IDLE}/{@link Stage#FAILED}. */
    Stage shownStage() {
        if (failed != null) return Stage.FAILED;
        return shown < 0 ? Stage.IDLE : Stage.values()[Stage.UPLOADING.ordinal() + shown];
    }

    View view() {
        Step[] steps = Step.values();
        StepState[] states = new StepState[steps.length];
        if (failed != null) {
            int at = failed.failedAt().ordinal();
            for (int i = 0; i < states.length; i++) {
                states[i] = i < at ? StepState.DONE : i == at ? StepState.FAILED : StepState.PENDING;
            }
            return new View(List.of(states), failed.failedAt(), failed.failure(), false);
        }
        if (shown < 0) {
            Arrays.fill(states, StepState.PENDING);
            return new View(List.of(states), null, Label.NONE, false);
        }
        for (int i = 0; i < states.length; i++) {
            states[i] = i < shown ? StepState.DONE : i == shown ? StepState.ACTIVE : StepState.PENDING;
        }
        Step active = steps[shown];
        Label label = switch (active) {
            case UPLOAD -> verifying ? Label.VERIFYING : Label.PUBLISHING;
            case REVIEW -> Label.WAITING_FOR_REVIEW;
            case PUBLISHED -> Label.PUBLISHED;
        };
        return new View(List.of(states), active, label, active != Step.PUBLISHED);
    }

    static Target target(CatalogPublishSession.Snapshot state) {
        if (state == null) return Target.IDLE;
        return target(state.phase(), state.failure(), state.bodySent());
    }

    /** Shared by a first publish and an update, which run through the same catalog review. */
    static Target target(CatalogPublishSession.Phase phase, Throwable failure, boolean bodySent) {
        if (phase == null) return Target.IDLE;
        return switch (phase) {
            case IDLE -> Target.IDLE;
            case LOADING_IDENTITY, PUBLISHING -> new Target(Stage.UPLOADING, null, Label.NONE);
            case VERIFYING_ACCOUNT -> new Target(Stage.UPLOADING, null, Label.NONE, true);
            case AWAITING_REVIEW -> new Target(Stage.REVIEWING, null, Label.NONE);
            case SUCCEEDED -> new Target(Stage.PUBLISHED, null, Label.NONE);
            case FAILED -> failure(failure, bodySent);
        };
    }

    /**
     * Places a failure on the step the client can vouch for. The catalog answers moderation
     * refusals with {@code content_flagged}; every other 4xx (and a disabled catalog) is raised
     * while checking the upload, before any review. A dropped connection or timeout can only be
     * pinned to where the request was: after the body left, that is the review wait.
     */
    static Target failure(Throwable failure, boolean bodySent) {
        Throwable cause = unwrap(failure);
        Step step;
        Label label;
        if (cause instanceof MinecraftLinkException) {
            step = Step.UPLOAD;
            label = Label.UNVERIFIED;
        } else if (cause instanceof CatalogApiException api) {
            if ("content_flagged".equals(api.code())) {
                step = Step.REVIEW;
                label = Label.FLAGGED;
            } else if (api.status() >= 200 && api.status() < 300) {
                step = Step.PUBLISHED;
                label = Label.UNCONFIRMED;
            } else if ((api.status() >= 400 && api.status() < 500)
                    || REJECTED_BEFORE_REVIEW.contains(api.code())) {
                step = Step.UPLOAD;
                label = Label.REJECTED;
            } else {
                step = bodySent ? Step.REVIEW : Step.UPLOAD;
                label = Label.FAILED;
            }
        } else if (bodySent) {
            step = Step.REVIEW;
            label = timeout(cause) ? Label.NO_RESPONSE : Label.FAILED;
        } else {
            step = Step.UPLOAD;
            label = Label.FAILED;
        }
        return new Target(Stage.FAILED, step, label);
    }

    private static boolean timeout(Throwable cause) {
        return cause instanceof TimeoutException || cause instanceof HttpTimeoutException;
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }
}
