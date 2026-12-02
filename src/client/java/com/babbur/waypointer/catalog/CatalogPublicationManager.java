package com.babbur.waypointer.catalog;

import com.babbur.waypointer.debug.DebugSignals;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

public final class CatalogPublicationManager {
    private CatalogPublicationManager() {
    }

    /** Deletes once the Minecraft account is proven; {@code progress} may be null. */
    public static CompletableFuture<Void> delete(
            RouteCatalogClient client,
            MinecraftAccountLinker linker,
            PublisherIdentity identity,
            CatalogPublicationRegistry registry,
            CatalogPublication publication,
            MinecraftAccountLinker.Progress progress) {
        if (client == null || linker == null || identity == null || registry == null
                || publication == null) {
            throw new IllegalArgumentException("Publication deletion dependencies are required");
        }
        requireSameService(client, publication);
        return linker.write(identity, progress, signer -> {
                    requireOwner(signer, publication);
                    return client.deleteRoute(publication.routeId(), signer)
                            .handle((ignored, failure) -> {
                                if (failure != null && !routeAlreadyMissing(failure)) {
                                    throw new CompletionException(unwrap(failure));
                                }
                                registry.remove(publication.routeId(), owners(signer, publication));
                                return (Void) null;
                            });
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
            throw new IllegalArgumentException("Publication update dependencies are required");
        }
        requireSameService(client, publication);
        return linker.write(identity, progress, signer -> {
                    requireOwner(signer, publication);
                    return client.updateRoute(publication.routeId(), update, signer, bodySent)
                            .thenApply(route -> {
                                try {
                                    CatalogPublication updated = registry.recordUpdate(
                                            publication.routeId(), owners(signer, publication),
                                            route, payloadSha256);
                                    return updated == null ? publication : updated;
                                } catch (RuntimeException failure) {
                                    DebugSignals.recordCatalogFailure("PATCH", 200, "local_record_error");
                                    throw failure;
                                }
                            });
                });
    }

    private static void requireSameService(RouteCatalogClient client, CatalogPublication publication) {
        if (!client.apiRoot().equals(publication.apiRoot())) {
            throw new IllegalArgumentException(
                    "The publication belongs to a different catalog service");
        }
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
        Throwable cause = unwrap(failure);
        return cause instanceof CatalogApiException api
                && api.status() == 404
                && "route_not_found".equals(api.code());
    }

    private static Throwable unwrap(Throwable failure) {
        Throwable cause = failure;
        while ((cause instanceof CompletionException
                || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }
}
