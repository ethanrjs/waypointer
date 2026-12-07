package com.babbur.waypointer.catalog;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static com.babbur.waypointer.catalog.TestMinecraftLinks.ACCOUNT;
import static com.babbur.waypointer.catalog.TestMinecraftLinks.NAME;
import static com.babbur.waypointer.catalog.TestMinecraftLinks.NOW;
import static com.babbur.waypointer.catalog.TestMinecraftLinks.OTHER_PROFILE;
import static com.babbur.waypointer.catalog.TestMinecraftLinks.PROFILE;
import static com.babbur.waypointer.catalog.TestMinecraftLinks.CHALLENGE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinecraftAccountLinkerTest {
    @TempDir
    Path temporaryDirectory;

    private final TestMinecraftLinks.FakeApi api = new TestMinecraftLinks.FakeApi();
    private final TestMinecraftLinks.FakeSession session = new TestMinecraftLinks.FakeSession();

    @Test
    void aFirstWriteProvesTheAccountThenSignsWithTheDeviceKey() {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH);
        MinecraftAccountLinker linker = TestMinecraftLinks.linker(api, session, null);
        List<Boolean> progress = new ArrayList<>();
        List<PublisherIdentity> signers = new ArrayList<>();

        String result = linker.write(device, progress::add, signer -> {
            signers.add(signer);
            return CompletableFuture.completedFuture("sent");
        }).join();

        assertEquals("sent", result);
        assertEquals(List.of(true, false), progress);
        MinecraftLinkProof proof = api.proofs.getFirst();
        assertEquals(CHALLENGE, proof.challenge());
        assertEquals(List.of(PROFILE), session.profileRequests, "a fresh signed profile is fetched");
        assertEquals(List.of(NAME), api.usernames);
        assertEquals(List.of(device.publisherId()), api.signers, "the link request is signed by the device");
        PublisherIdentity signer = signers.getFirst();
        assertEquals(device.publisherId(), signer.publisherId());
        assertEquals(ACCOUNT, signer.accountPublisherId());
        assertEquals(NAME, signer.expectedAuthorName());
        assertSame(signer, linker.latest(device));

        // A valid link for the same account is reused.
        linker.write(signer, progress::add, ignored -> CompletableFuture.completedFuture("again")).join();
        assertEquals(1, api.calls());
        assertEquals(2, progress.size());
    }

    @Test
    void aNewAccountARenameOrAnExpiringLinkProvesTheAccountAgain() {
        PublisherIdentity linked = TestMinecraftLinks.linkedIdentity(ACCOUNT);
        MinecraftSession.Account same = new MinecraftSession.Account(PROFILE, NAME);
        assertFalse(MinecraftAccountLinker.needsLink(linked, same, NOW));
        assertTrue(MinecraftAccountLinker.needsLink(PublisherIdentity.generate(Instant.EPOCH), same, NOW));
        assertTrue(MinecraftAccountLinker.needsLink(linked,
                new MinecraftSession.Account(OTHER_PROFILE, NAME), NOW), "another Minecraft account");
        assertTrue(MinecraftAccountLinker.needsLink(linked,
                new MinecraftSession.Account(PROFILE, "Renamed_1"), NOW), "a Minecraft rename");
        assertTrue(MinecraftAccountLinker.needsLink(linked, same, NOW.plus(Duration.ofDays(6)).plusSeconds(1)),
                "a link that runs out within a day");
        assertFalse(MinecraftAccountLinker.needsLink(linked, same, NOW.plus(Duration.ofDays(5))));
        assertFalse(MinecraftAccountLinker.needsLink(linked, null, NOW), "no session: only the expiry counts");

        session.account = new MinecraftSession.Account(PROFILE, "Renamed_1");
        MinecraftAccountLinker linker = TestMinecraftLinks.linker(api, session, null);
        PublisherIdentity relinked = linker.write(linked, null,
                CompletableFuture::completedFuture).join();
        assertEquals(List.of("Renamed_1"), api.usernames);
        assertEquals("Renamed_1", relinked.minecraftLink().minecraftName());
        assertTrue(linker.needsLink(null));
    }

    @Test
    void anExpiredOrMissingLinkAnswerRelinksAndRepeatsTheWriteOnce() {
        PublisherIdentity linked = TestMinecraftLinks.linkedIdentity(ACCOUNT);
        MinecraftAccountLinker linker = TestMinecraftLinks.linker(api, session, null);
        List<Boolean> progress = new ArrayList<>();
        AtomicInteger attempts = new AtomicInteger();

        String result = linker.write(linked, progress::add, signer -> attempts.incrementAndGet() == 1
                ? CompletableFuture.failedFuture(new CompletionException(
                        CatalogApiExceptions.withCode(401, "minecraft_link_expired", "expired")))
                : CompletableFuture.completedFuture("retried")).join();

        assertEquals("retried", result);
        assertEquals(2, attempts.get());
        assertEquals(1, api.calls());
        assertEquals(List.of(true, false), progress);

        attempts.set(0);
        CompletionException twice = assertThrows(CompletionException.class, () -> linker.write(linked, null,
                signer -> {
                    attempts.incrementAndGet();
                    return CompletableFuture.failedFuture(
                            CatalogApiExceptions.withCode(403, "minecraft_link_required", "required"));
                }).join());
        assertEquals(2, attempts.get(), "the write is repeated only once");
        assertEquals("minecraft_link_required", ((CatalogApiException) twice.getCause()).code());

        for (String code : List.of("publisher_name_required", "publisher_name_taken", "invalid_publisher_name")) {
            assertTrue(MinecraftAccountLinker.relinkRequested(new CompletionException(
                    CatalogApiExceptions.withCode(409, code, "name"))), code);
        }
        assertFalse(MinecraftAccountLinker.relinkRequested(
                CatalogApiExceptions.withCode(429, "rate_limited", "slow")));
        assertFalse(MinecraftAccountLinker.relinkRequested(new IllegalStateException("x")));
    }

    @Test
    void otherFailuresAndThrownWritesAreNotRetried() {
        PublisherIdentity linked = TestMinecraftLinks.linkedIdentity(ACCOUNT);
        MinecraftAccountLinker linker = TestMinecraftLinks.linker(api, session, null);
        AtomicInteger attempts = new AtomicInteger();
        CompletionException failure = assertThrows(CompletionException.class, () -> linker.write(linked, null,
                signer -> {
                    attempts.incrementAndGet();
                    throw new IllegalArgumentException("bad route");
                }).join());
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        assertEquals(1, attempts.get());
        assertEquals(0, api.calls());
    }

    @Test
    void noSignedInAccountStopsTheWriteBeforeAnyRequest() {
        session.account = null;
        MinecraftAccountLinker linker = TestMinecraftLinks.linker(api, session, null);
        AtomicInteger writes = new AtomicInteger();

        MinecraftLinkException failure = linkFailure(linker.write(PublisherIdentity.generate(Instant.EPOCH),
                null, signer -> {
                    writes.incrementAndGet();
                    return CompletableFuture.completedFuture(null);
                }));

        assertEquals(MinecraftLinkException.Reason.ACCOUNT_REQUIRED, failure.reason());
        assertEquals(0, writes.get());
        assertEquals(0, api.signers.size());
        assertNull(linker.currentAccount());
    }

    @Test
    void theProofIsBoundToThisDeviceAndCatalogAndVerifiesWithTheProfileKey() throws Exception {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH);
        TestMinecraftLinks.linker(api, session, null).link(device, null).join();

        MinecraftLinkProof proof = api.proofs.getFirst();
        String signed = "WAYPOINTER-MINECRAFT-LINK-V1\n" + CatalogRequestSigner.PRODUCTION_AUDIENCE + "\n"
                + device.publisherId() + "\n" + CHALLENGE + "\n";
        assertEquals(signed, new String(MinecraftLinkProof.challengePreimage(
                CatalogRequestSigner.PRODUCTION_AUDIENCE, device.publisherId(), CHALLENGE),
                java.nio.charset.StandardCharsets.US_ASCII));
        java.security.Signature verifier = java.security.Signature.getInstance("SHA256withRSA");
        verifier.initVerify(java.security.KeyFactory.getInstance("RSA").generatePublic(
                new java.security.spec.X509EncodedKeySpec(java.util.Base64.getDecoder().decode(proof.publicKey()))));
        verifier.update(signed.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        assertTrue(verifier.verify(java.util.Base64.getDecoder().decode(proof.challengeSignature())));
        assertEquals(MinecraftLink.uuidHex(PROFILE), proof.uuid());
        assertFalse(proof.uuid().contains("-"));
        assertEquals(NOW.plus(Duration.ofDays(2)).toEpochMilli(), proof.certificateExpiresAt());
        assertEquals(java.util.Base64.getEncoder().encodeToString(TestMinecraftLinks.MOJANG_KEY_SIGNATURE),
                proof.certificateSignature());
        assertEquals(TestMinecraftLinks.PROFILE_VALUE, proof.profileValue());
        assertEquals(TestMinecraftLinks.PROFILE_SIGNATURE, proof.profileSignature());
        assertFalse(new MinecraftSession.ProfileKey(TestMinecraftLinks.PROFILE_KEYS.getPublic(), 1L,
                new byte[]{1}, TestMinecraftLinks.PROFILE_KEYS.getPrivate()).toString().contains("RSA"));
    }

    @Test
    void missingKeysOrMojangBeingDownBecomeClearOutcomesWithoutAnyLinkRequest() {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH);
        session.keyFailure = new MinecraftLinkException(MinecraftLinkException.Reason.ACCOUNT_REQUIRED, "offline");
        assertEquals(MinecraftLinkException.Reason.ACCOUNT_REQUIRED, linkFailure(
                TestMinecraftLinks.linker(api, session, null).link(device, null)).reason());
        session.keyFailure = null;
        session.profileFailure = new MinecraftLinkException(MinecraftLinkException.Reason.SERVICES_UNAVAILABLE, "down");
        assertEquals(MinecraftLinkException.Reason.SERVICES_UNAVAILABLE, linkFailure(
                TestMinecraftLinks.linker(api, session, null).link(device, null)).reason());
        session.profileFailure = new IllegalStateException("unexpected");
        assertEquals(MinecraftLinkException.Reason.FAILED, linkFailure(
                TestMinecraftLinks.linker(api, session, null).link(device, null)).reason());
        assertEquals(0, api.calls(), "nothing is linked without a proof");
    }

    @Test
    void aRejectedProofIsRebuiltFromFreshDataOnceBeforeAskingToSignIn() {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH);
        api.links.add(CompletableFuture.failedFuture(
                CatalogApiExceptions.withCode(403, "minecraft_verification_failed", "stale profile")));
        PublisherIdentity linked = TestMinecraftLinks.linker(api, session, null).link(device, null).join();
        assertEquals(ACCOUNT, linked.accountPublisherId());
        assertEquals(2, api.calls());
        assertEquals(2, session.keyCalls);
        assertEquals(2, session.profileRequests.size(), "the retry fetches a new profile");

        TestMinecraftLinks.FakeApi rejecting = new TestMinecraftLinks.FakeApi();
        for (int i = 0; i < 3; i++) {
            rejecting.links.add(CompletableFuture.failedFuture(
                    CatalogApiExceptions.withCode(403, "minecraft_verification_failed", "cracked")));
        }
        assertEquals(MinecraftLinkException.Reason.ACCOUNT_REQUIRED, linkFailure(
                TestMinecraftLinks.linker(rejecting, session, null).link(device, null)).reason());
        assertEquals(2, rejecting.calls(), "only one retry");
    }

    @Test
    void aSecondLinkForTheSameDeviceAndAccountJoinsTheOneInFlight() {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH);
        CompletableFuture<String> challenge = new CompletableFuture<>();
        api.challenges.add(challenge);
        MinecraftAccountLinker linker = TestMinecraftLinks.linker(api, session, null);
        List<Boolean> firstProgress = new ArrayList<>();
        List<Boolean> secondProgress = new ArrayList<>();

        CompletableFuture<PublisherIdentity> first = linker.link(device, firstProgress::add);
        CompletableFuture<PublisherIdentity> second = linker.link(device, secondProgress::add);

        assertEquals(1, api.signers.size(), "one challenge serves both callers");
        assertFalse(second.isDone());

        challenge.complete(CHALLENGE);

        assertSame(first.join(), second.join());
        assertEquals(1, api.calls());
        assertEquals(List.of(true, false), firstProgress);
        assertEquals(List.of(true, false), secondProgress);

        linker.link(device, null).join();
        assertEquals(2, api.calls(), "a finished link is not handed out again");
    }

    @Test
    void aFailedSharedLinkReachesEveryCallerAndIsNotKept() {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH);
        CompletableFuture<String> challenge = new CompletableFuture<>();
        api.challenges.add(challenge);
        MinecraftAccountLinker linker = TestMinecraftLinks.linker(api, session, null);
        CompletableFuture<PublisherIdentity> first = linker.link(device, null);
        CompletableFuture<PublisherIdentity> second = linker.link(device, null);

        challenge.completeExceptionally(new TimeoutException());

        assertEquals(MinecraftLinkException.Reason.FAILED, linkFailure(first).reason());
        assertEquals(MinecraftLinkException.Reason.FAILED, linkFailure(second).reason());
        assertEquals(ACCOUNT, linker.link(device, null).join().accountPublisherId());
    }

    @Test
    void theGamesKeysAndProfileMapToWhatThePlayerCanDo() {
        var keys = TestMinecraftLinks.PROFILE_KEYS;
        Instant expires = NOW.plusSeconds(60);
        MinecraftSession.ProfileKey key = MinecraftClientSession.profileKey(keys.getPublic(), expires,
                new byte[]{9}, keys.getPrivate(), NOW.toEpochMilli());
        assertEquals(expires.toEpochMilli(), key.expiresAtMillis());
        for (Runnable unusable : List.<Runnable>of(
                () -> MinecraftClientSession.profileKey(keys.getPublic(), expires, new byte[]{9},
                        keys.getPrivate(), expires.toEpochMilli()),
                () -> MinecraftClientSession.profileKey(keys.getPublic(), expires, new byte[0],
                        keys.getPrivate(), NOW.toEpochMilli()),
                () -> MinecraftClientSession.profileKey(null, expires, new byte[]{9},
                        keys.getPrivate(), NOW.toEpochMilli()))) {
            MinecraftLinkException failure = assertThrows(MinecraftLinkException.class, unusable::run);
            assertEquals(MinecraftLinkException.Reason.ACCOUNT_REQUIRED, failure.reason());
        }

        MinecraftSession.SignedProfile signed = MinecraftClientSession.signedProfile(profile(
                new Property("textures", "value", "c2ln")));
        assertEquals("value", signed.value());
        assertEquals("c2ln", signed.signature());
        for (GameProfile unusable : java.util.Arrays.asList(null, profile(new Property("textures", "value")),
                profile(new Property("other", "value", "c2ln")))) {
            assertEquals(MinecraftLinkException.Reason.SERVICES_UNAVAILABLE, assertThrows(
                    MinecraftLinkException.class, () -> MinecraftClientSession.signedProfile(unusable)).reason());
        }
    }

    private static GameProfile profile(Property property) {
        return new GameProfile(PROFILE, NAME, new PropertyMap(ImmutableMultimap.of(property.name(), property)));
    }

    @Test
    void catalogLinkErrorsMapToReasons() {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH);
        record Case(int status, String code, MinecraftLinkException.Reason reason) { }
        for (Case c : List.of(
                new Case(403, "minecraft_verification_failed", MinecraftLinkException.Reason.ACCOUNT_REQUIRED),
                new Case(503, "minecraft_unavailable", MinecraftLinkException.Reason.SERVICES_UNAVAILABLE),
                new Case(503, "unknown", MinecraftLinkException.Reason.SERVICES_UNAVAILABLE),
                new Case(429, "rate_limited", MinecraftLinkException.Reason.RATE_LIMITED),
                new Case(400, "invalid_challenge", MinecraftLinkException.Reason.FAILED),
                new Case(400, "invalid_request", MinecraftLinkException.Reason.FAILED),
                new Case(500, "publisher_state_error", MinecraftLinkException.Reason.FAILED))) {
            TestMinecraftLinks.FakeApi failing = new TestMinecraftLinks.FakeApi();
            for (int attempt = 0; attempt < 2; attempt++) {
                failing.links.add(CompletableFuture.failedFuture(
                        CatalogApiExceptions.withCode(c.status(), c.code(), "no")));
            }
            MinecraftLinkException failure = linkFailure(
                    TestMinecraftLinks.linker(failing, session, null).link(device, null));
            assertEquals(c.reason(), failure.reason(), c.code());
            assertEquals(c.code(), ((CatalogApiException) failure.getCause()).code());
        }
        int keysBefore = session.keyCalls;
        TestMinecraftLinks.FakeApi noChallenge = new TestMinecraftLinks.FakeApi();
        noChallenge.challenges.add(CompletableFuture.failedFuture(new TimeoutException()));
        assertEquals(MinecraftLinkException.Reason.FAILED, linkFailure(
                TestMinecraftLinks.linker(noChallenge, session, null).link(device, null)).reason());
        assertEquals(keysBefore, session.keyCalls, "no challenge, no proof");
    }

    @Test
    void aLinkForADifferentMinecraftAccountIsRejected() {
        api.profile = OTHER_PROFILE;
        MinecraftLinkException failure = linkFailure(TestMinecraftLinks.linker(api, session, null)
                .link(PublisherIdentity.generate(Instant.EPOCH), null));
        assertEquals(MinecraftLinkException.Reason.FAILED, failure.reason());
    }

    @Test
    void aLinkIsSavedForEveryProfileAndPreLinkRecordsMoveToTheAccount() {
        Path shared = temporaryDirectory.resolve("computer/identity.json");
        PublisherIdentityStore store = PublisherIdentityStore.forProfile(
                temporaryDirectory.resolve("profile/identity.json"), shared);
        PublisherIdentity device = store.loadOrCreate();
        CatalogPublicationRegistry registry = CatalogPublicationRegistry.nextToIdentity(store);
        registry.recordSuccessfulPublish(receipt(device, device.publisherId(), "OldName"),
                "https://waypointermod.com/api/", NOW);
        MinecraftAccountLinker linker = new MinecraftAccountLinker(api, session, store::saveMinecraftLink,
                registry, Runnable::run, TestMinecraftLinks.clock());

        PublisherIdentity linked = linker.link(device, null).join();

        assertEquals(ACCOUNT, store.load().accountPublisherId());
        assertEquals(ACCOUNT, new PublisherIdentityStore(shared).load().accountPublisherId());
        assertEquals(ACCOUNT, linked.minecraftLink().deviceRoutesOwner());
        CatalogPublication moved = registry.list().getFirst();
        assertEquals(ACCOUNT, moved.publisherId());
        assertEquals(NAME, moved.publisherName());
        assertEquals(1, api.listCalls, "linking refreshes the account's routes");

        // A later link to another account keeps the device's old routes with the first one.
        api.account = TestMinecraftLinks.OTHER_ACCOUNT;
        session.account = new MinecraftSession.Account(OTHER_PROFILE, "Someone_2");
        api.profile = OTHER_PROFILE;
        api.publisherName = "Someone_2";
        PublisherIdentity switched = linker.link(store.load(), null).join();
        assertEquals(TestMinecraftLinks.OTHER_ACCOUNT, switched.accountPublisherId());
        assertEquals(ACCOUNT, switched.minecraftLink().deviceRoutesOwner());
        assertEquals(ACCOUNT, registry.list().getFirst().publisherId());
        assertEquals(NAME, registry.list().getFirst().publisherName());
        assertFalse(switched.owns(ACCOUNT));
        assertFalse(switched.owns(device.publisherId()), "the device's old routes belong to the first account");
        assertTrue(switched.owns(TestMinecraftLinks.OTHER_ACCOUNT));
        assertNull(switched.ownerIdFor(PROFILE), "the first account's records stay hidden");
        assertEquals(TestMinecraftLinks.OTHER_ACCOUNT, switched.ownerIdFor(OTHER_PROFILE));
        assertNull(switched.verifiedNameFor(PROFILE));
        assertEquals("Someone_2", switched.verifiedNameFor(OTHER_PROFILE));
    }

    @Test
    void aLinkThatCannotBeSavedIsStillUsedForThisSession() {
        PublisherIdentity device = PublisherIdentity.generate(Instant.EPOCH);
        MinecraftAccountLinker linker = new MinecraftAccountLinker(api, session, (identity, link) -> {
            throw new CatalogStorageException("disk full");
        }, null, Runnable::run, TestMinecraftLinks.clock());
        assertEquals(ACCOUNT, linker.link(device, null).join().accountPublisherId());
        assertEquals(0, linker.syncAccountRoutes(device, null).join(), "no registry, nothing to sync");
    }

    @Test
    void syncFoldsTheAccountsRoutesIntoTheRecordsAndRelinksWhenAsked() {
        PublisherIdentity linked = TestMinecraftLinks.linkedIdentity(ACCOUNT);
        CatalogPublicationRegistry registry = new CatalogPublicationRegistry(
                temporaryDirectory.resolve("sync/publications.json"));
        MinecraftAccountLinker linker = TestMinecraftLinks.linker(api, session, registry);
        api.lists.add(CompletableFuture.failedFuture(
                CatalogApiExceptions.withCode(401, "minecraft_link_expired", "expired")));
        api.lists.add(CompletableFuture.completedFuture(List.of(
                AccountRouteReconcilerTest.route("Zbcdefghijklmnopqrstuv", ACCOUNT, NAME))));
        api.lists.add(CompletableFuture.completedFuture(List.of(
                AccountRouteReconcilerTest.route("Zbcdefghijklmnopqrstuv", ACCOUNT, NAME))));

        int changed = linker.syncAccountRoutes(linked, null).join();

        assertTrue(changed >= 0);
        assertEquals(1, api.calls(), "the expired link was renewed once");
        CatalogPublication remote = registry.listForPublisher(ACCOUNT).getFirst();
        assertTrue(remote.fromAnotherDevice());
        assertEquals("Zbcdefghijklmnopqrstuv", remote.routeId());

        api.lists.add(CompletableFuture.failedFuture(new TimeoutException()));
        assertThrows(CompletionException.class, () -> linker.syncAccountRoutes(
                linker.latest(linked), null).join());
        assertEquals(1, registry.list().size(), "a failed refresh keeps the local records");
    }

    private static CatalogPublishReceipt receipt(PublisherIdentity identity, String publisherId, String name) {
        CatalogProtocol.PreparedCatalogPayload prepared = CatalogProtocol.prepareCatalogPayload(List.of(route()));
        CatalogPublishRequest request = new CatalogPublishRequest(prepared.payload(),
                "Route", "A useful route description.", CatalogPublishRequest.Visibility.UNLISTED, "hub");
        CatalogPublishResult result = new CatalogPublishResult(new CatalogRouteSummary(
                "Abcdefghijklmnopqrstuv", "Route", "A useful route description.", name, publisherId, true,
                CatalogPublishRequest.Visibility.UNLISTED, "hub", "Hub", 1, 1, 9, 1, 0, "", "", "/r/Abcdefghijklmnopqrstuv", List.of(), "", "", false));
        PublisherIdentity named = identity.withPublisherName(name);
        return CatalogProtocol.validatePublishResponse(result, request, named,
                CatalogProtocol.validatePreparedPublishRequest(request, named, prepared));
    }

    private static com.babbur.waypointer.core.WaypointGroup route() {
        var group = com.babbur.waypointer.core.WaypointGroup.create("Route", "hub");
        group.add(new com.babbur.waypointer.core.Waypoint(1, 64, 2, "Start", 0x44AA66, 0, 0.0));
        return group;
    }

    private static MinecraftLinkException linkFailure(CompletableFuture<?> future) {
        CompletionException failure = assertThrows(CompletionException.class, future::join);
        return assertInstanceOf(MinecraftLinkException.class, failure.getCause());
    }
}
