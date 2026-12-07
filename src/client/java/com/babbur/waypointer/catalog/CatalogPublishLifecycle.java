package com.babbur.waypointer.catalog;

import com.babbur.waypointer.Waypointer;

import java.time.Instant;
import java.util.concurrent.CompletableFuture;

public final class CatalogPublishLifecycle {
    private CatalogPublishLifecycle() {
    }

    /**
     * Publishes once the Minecraft account is proven (see {@link MinecraftAccountLinker#write}),
     * then records the route locally. {@code progress} and {@code bodySent} may be null; see
     * {@link RouteCatalogClient} for when {@code bodySent} runs.
     */
    public static CompletableFuture<Completion> publishPreparedAndPersist(
            RouteCatalogClient client,
            MinecraftAccountLinker linker,
            CatalogPublishRequest request,
            PublisherIdentity identity,
            CatalogProtocol.PreparedCatalogPayload prepared,
            CatalogPublicationRegistry publicationRegistry,
            MinecraftAccountLinker.Progress progress,
            Runnable bodySent) {
        if (client == null || linker == null || request == null || identity == null
                || prepared == null || publicationRegistry == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("Publish lifecycle dependencies are required"));
        }
        return linker.write(identity, progress,
                        signer -> client.publishPreparedRoute(request, signer, prepared, bodySent))
                // Saving the record locks and syncs a file: not on the HTTP client's own thread.
                .thenApplyAsync(receipt -> persist(
                        receipt, publicationRegistry, client.apiRoot(), Instant.now()),
                        CatalogWorker.executor());
    }

    /**
     * Records an accepted publish. The route is live by now, so nothing here fails the publish:
     * a record that cannot be saved, or an answer that differs from the request, is reported in
     * the completion instead.
     */
    static Completion persist(
            CatalogPublishReceipt receipt,
            CatalogPublicationRegistry publicationRegistry,
            String apiRoot,
            Instant recordedAt) {
        String routeId = receipt.result().route().id();
        boolean responseMismatch = !receipt.mismatches().isEmpty();
        if (responseMismatch) {
            Waypointer.LOGGER.warn("The catalog published route {} but answered with a different {}",
                    routeId, String.join(", ", receipt.mismatches()));
            CatalogFailures.record("POST response", "/api/routes/" + routeId,
                    new IllegalStateException("published, but the answer differs in: "
                            + String.join(", ", receipt.mismatches())));
        }
        CatalogPublication publication = null;
        try {
            publication = publicationRegistry.recordSuccessfulPublish(receipt, apiRoot, recordedAt);
        } catch (RuntimeException failure) {
            Waypointer.LOGGER.warn("Could not record published route {}", routeId, failure);
        }
        return new Completion(receipt.result(), receipt.identity(), publication,
                publication == null, responseMismatch);
    }

    /**
     * @param publicationSaveFailed the route is live but no local record of it could be saved
     * @param responseMismatch the route is live, but the catalog's answer differs from what was
     *                         sent (see the log and the debug report for what)
     */
    public record Completion(
            CatalogPublishResult result,
            PublisherIdentity identity,
            CatalogPublication publication,
            boolean publicationSaveFailed,
            boolean responseMismatch) {

        public Completion(CatalogPublishResult result, PublisherIdentity identity,
                          CatalogPublication publication, boolean publicationSaveFailed) {
            this(result, identity, publication, publicationSaveFailed, false);
        }
    }
}
