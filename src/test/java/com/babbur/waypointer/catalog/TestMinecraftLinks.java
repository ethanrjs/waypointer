package com.babbur.waypointer.catalog;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Fakes for the Minecraft account link: a session, the catalog's link endpoints, and links. */
final class TestMinecraftLinks {
    static final UUID PROFILE = UUID.fromString("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0");
    static final UUID OTHER_PROFILE = UUID.fromString("11111111-2222-3333-4444-555555555555");
    static final String NAME = "Tester_1";
    static final String ACCOUNT = "wp_" + "A".repeat(43);
    static final String OTHER_ACCOUNT = "wp_" + "B".repeat(43);
    static final String CHALLENGE = "0123456789abcdef0123456789abcdef01234567";
    static final Instant NOW = Instant.parse("2026-12-01T12:00:00Z");

    private TestMinecraftLinks() {
    }

    static MinecraftLink link(String accountId, UUID profile, String name, Instant expires) {
        return new MinecraftLink(accountId, MinecraftLink.uuidHex(profile), name, name, true,
                expires.getEpochSecond(), NOW.minusSeconds(60), null);
    }

    static MinecraftLink link(String accountId) {
        return link(accountId, PROFILE, NAME, NOW.plus(Duration.ofDays(7)));
    }

    static PublisherIdentity linkedIdentity(String accountId) {
        return PublisherIdentity.generate(Instant.EPOCH).withMinecraftLink(link(accountId));
    }

    static Clock clock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }

    /** A linker that already trusts {@code PROFILE}/{@code NAME}; links answer with {@code ACCOUNT}. */
    static MinecraftAccountLinker linker() {
        return linker(new FakeApi(), new FakeSession(), null);
    }

    static MinecraftAccountLinker linker(FakeApi api, FakeSession session, CatalogPublicationRegistry registry) {
        return new MinecraftAccountLinker(api, session, PublisherIdentity::withMinecraftLink,
                registry, Runnable::run, clock());
    }

    static final java.security.KeyPair PROFILE_KEYS = rsaKeys();
    static final byte[] MOJANG_KEY_SIGNATURE = {1, 2, 3, 4, 5};
    static final String PROFILE_VALUE = "eyJ0aW1lc3RhbXAiOjE3OTk5OTk5OTk5OTl9";
    static final String PROFILE_SIGNATURE = "c2lnbmVkLWJ5LW1vamFuZw==";

    private static java.security.KeyPair rsaKeys() {
        try {
            java.security.KeyPairGenerator generator = java.security.KeyPairGenerator.getInstance("RSA");
            generator.initialize(1024);
            return generator.generateKeyPair();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    static final class FakeSession implements MinecraftSession {
        Account account = new Account(PROFILE, NAME);
        RuntimeException keyFailure;
        RuntimeException profileFailure;
        int keyCalls;
        final List<UUID> profileRequests = new ArrayList<>();

        @Override
        public Account current() {
            return account;
        }

        @Override
        public ProfileKey profileKey() {
            keyCalls++;
            if (keyFailure != null) throw keyFailure;
            return new ProfileKey(PROFILE_KEYS.getPublic(), NOW.plus(Duration.ofDays(2)).toEpochMilli(),
                    MOJANG_KEY_SIGNATURE, PROFILE_KEYS.getPrivate());
        }

        @Override
        public SignedProfile signedProfile(UUID profileId) {
            profileRequests.add(profileId);
            if (profileFailure != null) throw profileFailure;
            return new SignedProfile(PROFILE_VALUE, PROFILE_SIGNATURE);
        }
    }

    static final class FakeApi implements MinecraftAccountLinker.Api {
        final Deque<CompletableFuture<String>> challenges = new ArrayDeque<>();
        final Deque<CompletableFuture<MinecraftLink>> links = new ArrayDeque<>();
        final List<String> usernames = new ArrayList<>();
        final List<MinecraftLinkProof> proofs = new ArrayList<>();
        final List<String> signers = new ArrayList<>();
        String account = ACCOUNT;
        UUID profile = PROFILE;
        Instant expires = NOW.plus(Duration.ofDays(7));
        String publisherName = NAME;

        @Override
        public CompletableFuture<String> requestMinecraftChallenge(PublisherIdentity identity) {
            signers.add(identity.publisherId());
            CompletableFuture<String> next = challenges.poll();
            return next != null ? next : CompletableFuture.completedFuture(CHALLENGE);
        }

        @Override
        public CompletableFuture<MinecraftLink> linkMinecraftAccount(
                PublisherIdentity identity, MinecraftLinkProof proof, String username) {
            usernames.add(username);
            proofs.add(proof);
            CompletableFuture<MinecraftLink> next = links.poll();
            if (next != null) return next;
            return CompletableFuture.completedFuture(new MinecraftLink(account, MinecraftLink.uuidHex(profile),
                    username, publisherName, true, expires.getEpochSecond(), NOW, null));
        }

        final Deque<CompletableFuture<List<CatalogRouteSummary>>> lists = new ArrayDeque<>();
        int listCalls;

        @Override
        public CompletableFuture<List<CatalogRouteSummary>> listPublisherRoutes(PublisherIdentity identity) {
            listCalls++;
            CompletableFuture<List<CatalogRouteSummary>> next = lists.poll();
            return next != null ? next : CompletableFuture.completedFuture(List.of());
        }

        @Override
        public String signatureAudience() {
            return CatalogRequestSigner.PRODUCTION_AUDIENCE;
        }

        @Override
        public String apiRoot() {
            return "https://waypointermod.com/api/";
        }

        int calls() {
            return usernames.size();
        }
    }
}
