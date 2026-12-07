package com.babbur.waypointer.catalog;

import com.babbur.waypointer.debug.DebugSignals;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

public final class CatalogPublicationManager {
    private CatalogPublicationManager() {
    }

    /**
     * Deletes once the Minecraft account is proven; {@code progress} may be null. Like every
     * catalog call, invalid input fails the returned future rather than throwing.
     */
    public static CompletableFuture<Void> delete(
            RouteCatalogClient client,
            MinecraftAccountLinker linker,
            PublisherIdentity identity,
            CatalogPublicationRegistry registry,
            CatalogPublication publication,
            MinecraftAccountLinker.Progress progress) {
        if (client == null || linker == null || identity == null || registry == null
                || publication == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Publication deletion dependencies are required"));
        }
        if (!sameService(client, publication)) return differentService();
        return linker.write(identity, progress, signer -> {
                    requireOwner(signer, publication);
                    // The record files lock and sync: on the catalog worker, not an HTTP thread.
                    return client.deleteRoute(publication.routeId(), signer)
                            .handleAsync((ignored, failure) -> {
                                if (failure != null && !routeAlreadyMissing(failure)) {
                                    throw new CompletionException(CatalogErrors.unwrap(failure));
                                }
                                registry.remove(publication.routeId(), owners(signer, publication));
                                return (Void) null;
                            }, CatalogWorker.executor());
                });
    }

    /** Updates once the Minecraft account is proven; {@code progress} and {@code bodySent} may be null. */
    public static CompletableFuture<CatalogPublication> update(
            RouteCatalogClient client,
            MinecraftAccountLinker linker,
            PublisherIdentity identity,
            CatalogPublicationRegistry registry,
            CatalogPublication publication,
            CatalogRouteUpdate update,
            String payloadSha256,
            MinecraftAccountLinker.Progress progress,
            Runnable bodySent) {
        if (client == null || linker == null || identity == null || registry == null
                || publication == null || update == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Publication update dependencies are required"));
        }
        if (!sameService(client, publication)) return differentService();
        return linker.write(identity, progress, signer -> {
                    requireOwner(signer, publication);
                    return client.updateRoute(publication.routeId(), update, signer, bodySent)
                            .thenApplyAsync(route -> {
                                try {
                                    CatalogPublication updated = registry.recordUpdate(
                                            publication.routeId(), owners(signer, publication),
                                            route, payloadSha256);
                                    return updated == null ? publication : updated;
                                } catch (RuntimeException failure) {
                                    DebugSignals.recordCatalogFailure("PATCH", 200, "local_record_error");
                                    throw failure;
                                }
                            }, CatalogWorker.executor());
                });
    }

    /**
     * An administrator's edit of someone else's route. Nothing is recorded locally: the route is
     * not this publisher's and must not appear among their own publications.
     */
    public static CompletableFuture<CatalogRouteSummary> adminUpdate(
            RouteCatalogClient client,
            MinecraftAccountLinker linker,
            PublisherIdentity identity,
            String routeId,
            CatalogRouteUpdate update,
            MinecraftAccountLinker.Progress progress) {
        if (client == null || linker == null || identity == null || routeId == null || update == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Admin update dependencies are required"));
        }
        return linker.write(identity, progress, signer -> client.updateRouteAsAdmin(routeId, update, signer, null));
    }

    private static boolean sameService(RouteCatalogClient client, CatalogPublication publication) {
        return client.apiRoot().equals(publication.apiRoot());
    }

    private static <T> CompletableFuture<T> differentService() {
        return CompletableFuture.failedFuture(new IllegalArgumentException(
                "The publication belongs to a different catalog service"));
    }

    /** Checked after linking, against the account that will sign the request. */
    private static void requireOwner(PublisherIdentity signer, CatalogPublication publication) {
        if (!signer.owns(publication.publisherId())) {
            throw new MinecraftLinkException(MinecraftLinkException.Reason.WRONG_ACCOUNT,
                    "This route belongs to a different Minecraft account");
        }
    }

    /** The IDs the local record may still be filed under (before and after its move to the account). */
    private static List<String> owners(PublisherIdentity signer, CatalogPublication publication) {
        return List.of(signer.accountPublisherId(), publication.publisherId());
    }

    static boolean routeAlreadyMissing(Throwable failure) {
        Throwable cause = CatalogErrors.unwrap(failure);
        return cause instanceof CatalogApiException api
                && api.status() == 404
                && api.kind() == CatalogApiException.Kind.NOT_FOUND;
    }

}
