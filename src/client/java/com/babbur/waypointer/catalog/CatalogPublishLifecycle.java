package com.babbur.waypointer.catalog;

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
            throw new IllegalArgumentException("Publish lifecycle dependencies are required");
        }
        return linker.write(identity, progress,
                        signer -> client.publishPreparedRoute(request, signer, prepared, bodySent))
                .thenApply(receipt -> persist(
                        receipt, publicationRegistry, client.apiRoot(), Instant.now()));
    }

    static Completion persist(
            CatalogPublishReceipt receipt,
            CatalogPublicationRegistry publicationRegistry,
            String apiRoot,
            Instant recordedAt) {
        boolean publicationSaveFailed = false;
        CatalogPublication publication = null;
        try {
            publication = publicationRegistry.recordSuccessfulPublish(
                    receipt, apiRoot, recordedAt);
        } catch (CatalogStorageException failure) {
            publicationSaveFailed = true;
        }
        return new Completion(
                receipt.result(), receipt.identity(), publication, publicationSaveFailed);
    }

    public record Completion(
            CatalogPublishResult result,
            PublisherIdentity identity,
            CatalogPublication publication,
            boolean publicationSaveFailed) {
    }
}
