package com.babbur.waypointer.catalog;

import com.babbur.waypointer.Waypointer;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Proves the signed-in Minecraft account to the catalog before signed writes. The catalog hands
 * out a one-time challenge; the game's Mojang-certified profile key signs it (bound to this
 * device and catalog) and a freshly fetched Mojang-signed profile names the account, so the
 * catalog can check everything offline and map this device key to that account. The device key
 * keeps signing every request.
 */
public final class MinecraftAccountLinker {
    /** A link that runs out within this margin is renewed before the next write. */
    static final Duration RENEW_MARGIN = Duration.ofDays(1);

    /**
     * Answers that mean "prove the account again". The name codes come from catalogs that still
     * expected a typed publisher name; linking now settles those too.
     */
    private static final Set<String> RELINK_CODES = Set.of(
            "minecraft_link_expired", "minecraft_link_required",
            "publisher_name_required", "publisher_name_taken", "invalid_publisher_name");

    /** Told when the account check starts and when it is done, so screens can label the step. */
    @FunctionalInterface
    public interface Progress {
        Progress NONE = active -> { };

        void verifying(boolean active);
    }

    interface Api {
        CompletableFuture<String> requestMinecraftChallenge(PublisherIdentity identity);

        CompletableFuture<MinecraftLink> linkMinecraftAccount(
                PublisherIdentity identity, MinecraftLinkProof proof, String sessionName);

        String signatureAudience();

        CompletableFuture<List<CatalogRouteSummary>> listPublisherRoutes(PublisherIdentity identity);

        String apiRoot();
    }

    @FunctionalInterface
    interface Persistence {
        PublisherIdentity save(PublisherIdentity identity, MinecraftLink link);
    }

    private final Api api;
    private final MinecraftSession session;
    private final Persistence persistence;
    private final CatalogPublicationRegistry registry;
    private final Executor worker;
    private final Clock clock;
    private volatile PublisherIdentity latest;
    /** The newest link any game-backed linker made, so screens opened earlier see a background link. */
    private static volatile PublisherIdentity sharedLatest;
    private boolean shareLatest;
    /** Signing, the Mojang profile fetch and the record files block, so they stay off the common pool. */
    static final Executor PRODUCTION_WORKER = productionWorker();
    private static final Map<String, CompletableFuture<PublisherIdentity>> SHARED_LINKS = new ConcurrentHashMap<>();
    /** Links in flight by device key and account; every game-backed linker shares one map. */
    private Map<String, CompletableFuture<PublisherIdentity>> links = new ConcurrentHashMap<>();

    MinecraftAccountLinker(Api api, MinecraftSession session, Persistence persistence,
                           CatalogPublicationRegistry registry, Executor worker, Clock clock) {
        this.api = Objects.requireNonNull(api, "api");
        this.session = Objects.requireNonNull(session, "session");
        this.persistence = Objects.requireNonNull(persistence, "persistence");
        this.registry = registry;
        this.worker = Objects.requireNonNull(worker, "worker");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** The game's session; a missing identity store keeps a new link in memory only. */
    public static MinecraftAccountLinker production(
            RouteCatalogClient client, PublisherIdentityStore identityStore,
            CatalogPublicationRegistry registry) {
        Persistence persistence = identityStore == null
                ? PublisherIdentity::withMinecraftLink : identityStore::saveMinecraftLink;
        MinecraftAccountLinker linker = new MinecraftAccountLinker(client, MinecraftClientSession.INSTANCE,
                persistence, registry, PRODUCTION_WORKER, Clock.systemUTC());
        linker.shareLatest = true;
        linker.links = SHARED_LINKS;
        return linker;
    }

    private static Executor productionWorker() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, "Waypointer catalog");
                    thread.setDaemon(true);
                    return thread;
                });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    public MinecraftSession.Account currentAccount() {
        try {
            return session.current();
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** {@code identity}, or the same key's newer link if this linker made one since. */
    public PublisherIdentity latest(PublisherIdentity identity) {
        PublisherIdentity known = shareLatest ? newerOf(latest, sharedLatest) : latest;
        if (identity == null) return known;
        if (known == null || !known.publisherId().equals(identity.publisherId())) return identity;
        return MinecraftLink.newer(known.minecraftLink(), identity.minecraftLink()) ? known : identity;
    }

    /**
     * Whether a write must prove the account first: never linked, linked for another Minecraft
     * account, the account was renamed since, or the link runs out within a day.
     */
    static boolean needsLink(PublisherIdentity identity, MinecraftSession.Account account, Instant now) {
        MinecraftLink link = identity.minecraftLink();
        if (link == null) return true;
        if (account != null && (!link.belongsTo(account.profileId())
                || !link.minecraftName().equals(account.name()))) {
            return true;
        }
        return link.expiresWithin(now, RENEW_MARGIN);
    }

    public boolean needsLink(PublisherIdentity identity) {
        return identity == null || needsLink(identity, currentAccount(), clock.instant());
    }

    /**
     * Runs one signed write: links first when needed, and when the catalog still answers that
     * the link is missing or expired, links again and repeats the write once. If linking fails
     * the write is not sent.
     */
    public <T> CompletableFuture<T> write(
            PublisherIdentity identity, Progress progress,
            Function<PublisherIdentity, CompletableFuture<T>> call) {
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(call, "call");
        Progress shown = progress == null ? Progress.NONE : progress;
        PublisherIdentity start = latest(identity);
        CompletableFuture<PublisherIdentity> ready = needsLink(start)
                ? link(start, shown) : CompletableFuture.completedFuture(start);
        return ready.thenCompose(signer -> invoke(call, signer)
                .handle((value, failure) -> {
                    if (failure == null) return CompletableFuture.completedFuture(value);
                    Throwable cause = unwrap(failure);
                    if (!relinkRequested(cause)) return CompletableFuture.<T>failedFuture(cause);
                    return link(signer, shown).thenCompose(relinked -> invoke(call, relinked));
                })
                .thenCompose(Function.identity()));
    }

    /**
     * Proves the current session to the catalog and stores the resulting link. When the catalog
     * rejects the proof (a just-expired certificate or stale profile also cause that), the whole
     * proof is built once more from freshly fetched data before the failure is reported. A call
     * made while the same device and account are already being linked joins that round trip.
     */
    public CompletableFuture<PublisherIdentity> link(PublisherIdentity identity, Progress progress) {
        Objects.requireNonNull(identity, "identity");
        Progress shown = progress == null ? Progress.NONE : progress;
        shown.verifying(true);
        MinecraftSession.Account account = currentAccount();
        if (account == null || account.profileId() == null
                || account.name() == null || account.name().isBlank()) {
            return CompletableFuture.failedFuture(new MinecraftLinkException(
                    MinecraftLinkException.Reason.ACCOUNT_REQUIRED, "No Minecraft account is signed in"));
        }
        String key = identity.publisherId() + ':' + account.profileId();
        CompletableFuture<PublisherIdentity> started = new CompletableFuture<>();
        CompletableFuture<PublisherIdentity> running = links.putIfAbsent(key, started);
        if (running == null) {
            running = started;
            proveOnce(identity, account)
                    .exceptionallyCompose(failure -> verificationFailed(failure)
                            ? proveOnce(identity, account) : CompletableFuture.failedFuture(unwrap(failure)))
                    .handle((link, failure) -> {
                        if (failure != null) throw translate(failure);
                        return link;
                    })
                    .thenApplyAsync(link -> adopt(identity, account, link), worker)
                    .whenComplete((linked, failure) -> {
                        links.remove(key, started);
                        if (failure == null) started.complete(linked);
                        else started.completeExceptionally(failure);
                    });
        }
        return running.whenComplete((ignored, failure) -> {
            if (failure == null) shown.verifying(false);
        });
    }

    /** Challenge, then the profile key and a fresh signed profile (off-thread), then the link. */
    private CompletableFuture<MinecraftLink> proveOnce(PublisherIdentity identity, MinecraftSession.Account account) {
        try {
            return api.requestMinecraftChallenge(identity)
                    .thenApplyAsync(challenge -> MinecraftLinkProof.create(challenge, api.signatureAudience(),
                            identity.publisherId(), account.profileId(), session.profileKey(),
                            session.signedProfile(account.profileId())), worker)
                    .thenCompose(proof -> api.linkMinecraftAccount(identity, proof, account.name()));
        } catch (RuntimeException thrown) {
            return CompletableFuture.failedFuture(thrown);
        }
    }

    private static boolean verificationFailed(Throwable failure) {
        return unwrap(failure) instanceof CatalogApiException api
                && "minecraft_verification_failed".equals(api.code());
    }

    private PublisherIdentity adopt(
            PublisherIdentity identity, MinecraftSession.Account account, MinecraftLink link) {
        if (!link.belongsTo(account.profileId())) {
            throw new MinecraftLinkException(MinecraftLinkException.Reason.FAILED,
                    "The catalog linked a different Minecraft account");
        }
        MinecraftLink merged = MinecraftLink.merge(identity.minecraftLink(), link);
        PublisherIdentity saved;
        try {
            saved = persistence.save(identity, merged);
        } catch (RuntimeException failure) {
            Waypointer.LOGGER.warn("Could not save the Minecraft account link; "
                    + "this session keeps using it", failure);
            saved = identity.withMinecraftLink(merged);
        }
        if (registry != null && saved.linked()) {
            MinecraftLink kept = saved.minecraftLink();
            try {
                registry.adoptAccount(saved.publisherId(), kept.deviceRoutesOwner(),
                        kept.accountPublisherId(), kept.publisherName());
            } catch (RuntimeException failure) {
                Waypointer.LOGGER.warn("Could not move published route records to the Minecraft account", failure);
            }
        }
        latest = saved;
        if (shareLatest) sharedLatest = saved;
        if (registry != null && saved.linked()) syncAccountRoutes(saved);
        return saved;
    }

    /**
     * Fetches the linked account's routes (including those published from other computers) and
     * folds them into the local records; with a fresh link if the catalog asks for one. Failures
     * leave the local records as they are.
     */
    public CompletableFuture<Integer> syncAccountRoutes(PublisherIdentity identity, Progress progress) {
        if (registry == null || identity == null) return CompletableFuture.completedFuture(0);
        return write(identity, progress, signer -> api.listPublisherRoutes(signer)
                .thenApplyAsync(routes -> reconcile(signer, routes), worker));
    }

    /** After a link: best effort, never holds up the write that needed the link. */
    private void syncAccountRoutes(PublisherIdentity linked) {
        try {
            api.listPublisherRoutes(linked)
                    .thenAcceptAsync(routes -> reconcile(linked, routes), worker)
                    .exceptionally(failure -> {
                        Waypointer.LOGGER.warn("Could not refresh the account's routes after linking: {}",
                                unwrap(failure).toString());
                        return null;
                    });
        } catch (RuntimeException failure) {
            Waypointer.LOGGER.warn("Could not refresh the account's routes after linking", failure);
        }
    }

    private int reconcile(PublisherIdentity signer, List<CatalogRouteSummary> routes) {
        MinecraftLink link = signer.minecraftLink();
        if (link == null) return 0;
        return registry.reconcileAccountRoutes(signer.publisherId(), link.accountPublisherId(),
                link.publisherName(), routes, api.apiRoot(), clock.instant());
    }

    /** Whether a signed call's failure asks for a fresh account proof. */
    public static boolean relinkRequested(Throwable failure) {
        return unwrap(failure) instanceof CatalogApiException api && RELINK_CODES.contains(api.code());
    }

    private static PublisherIdentity newerOf(PublisherIdentity own, PublisherIdentity shared) {
        if (shared == null) return own;
        if (own == null) return shared;
        if (!own.publisherId().equals(shared.publisherId())) return own;
        return MinecraftLink.newer(shared.minecraftLink(), own.minecraftLink()) ? shared : own;
    }

    static MinecraftLinkException translate(Throwable failure) {
        Throwable cause = unwrap(failure);
        if (cause instanceof MinecraftLinkException link) return link;
        if (cause instanceof CatalogApiException api) {
            return new MinecraftLinkException(MinecraftLinkException.reasonFor(api),
                    "The catalog could not verify the Minecraft account", api);
        }
        return new MinecraftLinkException(MinecraftLinkException.Reason.FAILED,
                "Could not verify the Minecraft account", cause);
    }

    private static <T> CompletableFuture<T> invoke(
            Function<PublisherIdentity, CompletableFuture<T>> call, PublisherIdentity signer) {
        try {
            return Objects.requireNonNull(call.apply(signer), "write result");
        } catch (RuntimeException thrown) {
            return CompletableFuture.failedFuture(thrown);
        }
    }

    static Throwable unwrap(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }
}
