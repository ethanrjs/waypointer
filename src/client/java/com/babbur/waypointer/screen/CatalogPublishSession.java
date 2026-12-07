package com.babbur.waypointer.screen;

import com.babbur.waypointer.catalog.CatalogFailures;
import com.babbur.waypointer.catalog.CatalogPublicationRegistry;
import com.babbur.waypointer.catalog.CatalogProtocol;
import com.babbur.waypointer.catalog.CatalogPublishLifecycle;
import com.babbur.waypointer.catalog.CatalogPublishRequest;
import com.babbur.waypointer.catalog.CatalogPublishResult;
import com.babbur.waypointer.catalog.MinecraftAccountLinker;
import com.babbur.waypointer.catalog.PublishedSources;
import com.babbur.waypointer.catalog.PublisherIdentity;
import com.babbur.waypointer.catalog.PublisherIdentityStore;
import com.babbur.waypointer.catalog.RouteCatalogClient;
import com.babbur.waypointer.core.WaypointGroup;
import com.babbur.waypointer.catalog.CatalogWorker;

import java.nio.file.Files;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class CatalogPublishSession {
    private final Supplier<PublisherIdentity> identityLoader;
    private final Supplier<PublisherIdentity> knownIdentityLoader;
    private final PublishOperation publisher;
    private final Executor worker;
    private final CopyOnWriteArrayList<Consumer<Snapshot>> listeners =
            new CopyOnWriteArrayList<>();
    private final CatalogPublishFormModel form;

    private Phase phase = Phase.IDLE;
    private PublisherIdentity identity;
    private CatalogPublishResult result;
    private String publishedPayload;
    private Throwable failure;
    private boolean publicationSaveFailed;
    private boolean responseMismatch;
    private boolean copied;
    private boolean bodySent;
    private long attempt;

    CatalogPublishSession(
            WaypointGroup group,
            RouteCatalogClient client,
            PublisherIdentityStore identityStore,
            CatalogPublicationRegistry publicationRegistry) {
        this(group, client, identityStore, publicationRegistry,
                MinecraftAccountLinker.production(client, identityStore, publicationRegistry),
                CatalogWorker.executor());
    }

    CatalogPublishSession(
            WaypointGroup group,
            RouteCatalogClient client,
            PublisherIdentityStore identityStore,
            CatalogPublicationRegistry publicationRegistry,
            MinecraftAccountLinker linker,
            Executor worker) {
        this(group, identityStore::loadOrCreate,
                () -> Files.isRegularFile(identityStore.file()) ? identityStore.load() : null,
                (request, identity, prepared, progress, bodySent) ->
                        CatalogPublishLifecycle.publishPreparedAndPersist(
                                client, linker, request, identity, prepared,
                                publicationRegistry, progress, bodySent),
                worker);
        Objects.requireNonNull(client, "client");
        Objects.requireNonNull(identityStore, "identityStore");
        Objects.requireNonNull(publicationRegistry, "publicationRegistry");
    }

    CatalogPublishSession(
            WaypointGroup group,
            Supplier<PublisherIdentity> identityLoader,
            PublishOperation publisher,
            Executor worker) {
        this(group, identityLoader, () -> null, publisher, worker);
    }

    private CatalogPublishSession(
            WaypointGroup group,
            Supplier<PublisherIdentity> identityLoader,
            Supplier<PublisherIdentity> knownIdentityLoader,
            PublishOperation publisher,
            Executor worker) {
        this.identityLoader = Objects.requireNonNull(identityLoader, "identityLoader");
        this.knownIdentityLoader = Objects.requireNonNull(
                knownIdentityLoader, "knownIdentityLoader");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.form = new CatalogPublishFormModel(group, this::formEdited);
        loadKnownIdentity();
    }

    CatalogPublishFormModel form() {
        return form;
    }

    synchronized Snapshot snapshot() {
        return snapshotLocked();
    }

    Runnable addListener(Consumer<Snapshot> listener) {
        Objects.requireNonNull(listener, "listener");
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    void beginPublish() {
        long token;
        Draft draft;
        synchronized (this) {
            if (!form.valid() || phase.busy()) return;
            // Routes are live client-thread objects, so they are copied here rather than on the worker.
            draft = new Draft(
                    form.groups().stream().map(WaypointGroup::exportSnapshot).toList(),
                    form.zoneId(), form.normalizedTitle(), form.normalizedDescription(),
                    form.visibility());
            clearOutcomeLocked();
            phase = Phase.LOADING_IDENTITY;
            token = ++attempt;
        }
        notifyListeners(snapshot());
        CompletableFuture.supplyAsync(identityLoader, worker)
                .whenComplete((loaded, loadFailure) -> identityLoaded(
                        token, draft, loaded, loadFailure));
    }

    void markCopied() {
        synchronized (this) {
            if (result == null || publishedPayload == null) return;
            copied = true;
        }
        notifyListeners(snapshot());
    }

    /**
     * Moves from LOADING_IDENTITY to PUBLISHING or FAILED in one step, so no outcome of the identity
     * load (an exception, a null identity) can leave the session stuck loading.
     */
    private void identityLoaded(
            long token, Draft draft, PublisherIdentity loaded, Throwable loadFailure) {
        boolean publish;
        synchronized (this) {
            if (token != attempt || phase != Phase.LOADING_IDENTITY) return;
            if (loadFailure != null || loaded == null) {
                phase = Phase.FAILED;
                failure = loadFailure != null ? loadFailure
                        : new IllegalStateException("No publisher identity is available");
                publish = false;
            } else {
                identity = loaded;
                phase = Phase.PUBLISHING;
                failure = null;
                bodySent = false;
                publish = true;
            }
        }
        notifyListeners(snapshot());
        if (publish) startPublishing(token, draft, loaded);
    }

    private void startPublishing(long token, Draft draft, PublisherIdentity signer) {
        CompletableFuture.supplyAsync(
                        () -> CatalogProtocol.prepareCatalogPayload(draft.routes()), worker)
                .thenCompose(prepared -> {
                    CatalogPublishRequest request = new CatalogPublishRequest(
                            prepared.payload(), draft.title(), draft.description(),
                            draft.visibility(), draft.zoneId());
                    return publisher.publish(request, signer, prepared,
                                    active -> verifying(token, active), () -> bodySent(token))
                            .thenApply(completion -> new Published(
                                    completion, prepared.payload()));
                })
                .whenComplete((published, publishFailure) -> finishPublish(
                        token, draft, published, publishFailure));
    }

    /** The account check runs before the upload, and again if the catalog asks for a fresh one. */
    private void verifying(long token, boolean active) {
        synchronized (this) {
            if (token != attempt || !phase.busy() || phase == Phase.LOADING_IDENTITY) return;
            if (active) {
                phase = Phase.VERIFYING_ACCOUNT;
                bodySent = false;
            } else if (phase == Phase.VERIFYING_ACCOUNT) {
                phase = Phase.PUBLISHING;
            } else {
                return;
            }
        }
        notifyListeners(snapshot());
    }

    private void bodySent(long token) {
        synchronized (this) {
            if (token != attempt || phase != Phase.PUBLISHING) return;
            bodySent = true;
            phase = Phase.AWAITING_REVIEW;
        }
        notifyListeners(snapshot());
    }

    private void finishPublish(
            long token, Draft draft, Published published, Throwable publishFailure) {
        synchronized (this) {
            if (token != attempt || !phase.busy() || phase == Phase.LOADING_IDENTITY) return;
            if (publishFailure == null && (published == null || published.completion() == null)) {
                publishFailure = new IllegalStateException("The publish finished without a result");
            }
            if (publishFailure != null) {
                phase = Phase.FAILED;
                failure = publishFailure;
                CatalogFailures.record("publish", "new route", publishFailure);
            } else {
                CatalogPublishLifecycle.Completion completion = published.completion();
                var sources = PublishedSources.active();
                if (sources != null && completion.result() != null && completion.result().route() != null) {
                    sources.remember(completion.result().route().id(),
                            draft.routes().stream().map(WaypointGroup::id).toList());
                }
                phase = Phase.SUCCEEDED;
                result = completion.result();
                publishedPayload = published.payload();
                identity = completion.identity();
                publicationSaveFailed = completion.publicationSaveFailed();
                responseMismatch = completion.responseMismatch();
            }
        }
        notifyListeners(snapshot());
    }

    private void formEdited() {
        synchronized (this) {
            if (phase.busy()) return;
            ++attempt;
            phase = Phase.IDLE;
            clearOutcomeLocked();
        }
        notifyListeners(snapshot());
    }

    private void loadKnownIdentity() {
        CompletableFuture.supplyAsync(knownIdentityLoader, worker)
                .whenComplete((loaded, ignoredFailure) -> {
                    if (ignoredFailure != null || loaded == null) return;
                    synchronized (this) {
                        if (identity == null) identity = loaded;
                    }
                    notifyListeners(snapshot());
                });
    }

    private void clearOutcomeLocked() {
        result = null;
        publishedPayload = null;
        failure = null;
        publicationSaveFailed = false;
        responseMismatch = false;
        copied = false;
        bodySent = false;
    }

    private Snapshot snapshotLocked() {
        return new Snapshot(
                phase, identity, result, publishedPayload, failure,
                publicationSaveFailed, responseMismatch, copied, bodySent, attempt);
    }

    private void notifyListeners(Snapshot snapshot) {
        for (Consumer<Snapshot> listener : listeners) listener.accept(snapshot);
    }

    enum Phase {
        IDLE,
        LOADING_IDENTITY,
        /** Proving the signed-in Minecraft account to the catalog before the upload. */
        VERIFYING_ACCOUNT,
        PUBLISHING,
        /** The request body has left the client; the catalog reviews it before answering. */
        AWAITING_REVIEW,
        SUCCEEDED,
        FAILED;

        boolean busy() {
            return this == LOADING_IDENTITY || this == VERIFYING_ACCOUNT
                    || this == PUBLISHING || this == AWAITING_REVIEW;
        }
    }

    record Snapshot(
            Phase phase,
            PublisherIdentity identity,
            CatalogPublishResult result,
            String publishedPayload,
            Throwable failure,
            boolean publicationSaveFailed,
            /** The route is live, but the catalog's answer differs from what was sent. */
            boolean responseMismatch,
            boolean copied,
            boolean bodySent,
            long attempt) {
    }

    private record Published(
            CatalogPublishLifecycle.Completion completion, String payload) {
    }

    private record Draft(
            List<WaypointGroup> routes, String zoneId, String title, String description,
            CatalogPublishRequest.Visibility visibility) {
    }

    @FunctionalInterface
    interface PublishOperation {
        CompletableFuture<CatalogPublishLifecycle.Completion> publish(
                CatalogPublishRequest request,
                PublisherIdentity identity,
                CatalogProtocol.PreparedCatalogPayload prepared,
                MinecraftAccountLinker.Progress progress,
                Runnable bodySent);
    }
}
