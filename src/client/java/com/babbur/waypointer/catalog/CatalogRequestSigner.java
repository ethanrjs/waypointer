package com.babbur.waypointer.catalog;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

public final class CatalogRequestSigner {
    static final String SCHEME = "WAYPOINTER-CATALOG-V2";
    public static final String PRODUCTION_AUDIENCE = "waypointer-catalog:production";
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern UPPERCASE_METHOD = Pattern.compile("[A-Z]+");
    private static final Pattern SIGNED_PATH = Pattern.compile("/[A-Za-z0-9_./-]+");
    private static final Pattern NONCE = Pattern.compile("[A-Za-z0-9_-]{22}");

    private CatalogRequestSigner() {
    }

    public static Map<String, String> sign(
            PublisherIdentity identity, String audience,
            String method, String path, byte[] body) {
        byte[] nonce = new byte[16];
        RANDOM.nextBytes(nonce);
        return sign(identity, audience, method, path, body,
                Instant.now().getEpochSecond(), nonce);
    }

    static Map<String, String> sign(
            PublisherIdentity identity, String audience,
            String method, String path, byte[] body,
            long timestamp, byte[] nonce) {
        String nonceText = PublisherIdentity.base64Url(nonce);
        byte[] preimage = preimage(
                audience, method, path, identity.publisherId(), timestamp, nonceText, body);
        String signature = PublisherIdentity.base64Url(identity.sign(preimage));

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("X-Waypointer-Publisher", identity.publisherId());
        headers.put("X-Waypointer-Public-Key", identity.publicKeyBase64());
        headers.put("X-Waypointer-Timestamp", Long.toString(timestamp));
        headers.put("X-Waypointer-Nonce", nonceText);
        headers.put("X-Waypointer-Signature", signature);
        // In a fixed order, so every request carries its headers the same way.
        return Collections.unmodifiableMap(headers);
    }

    static byte[] preimage(
            String audience, String method, String path,
            String publisherId, long timestamp,
            String nonce, byte[] body) {
        if (audience == null || !CatalogIds.SIGNATURE_AUDIENCE.matcher(audience).matches()) {
            throw new IllegalArgumentException("audience has an invalid format");
        }
        if (method == null || !UPPERCASE_METHOD.matcher(method).matches()) {
            throw new IllegalArgumentException("method must contain uppercase ASCII letters");
        }
        if (path == null || !SIGNED_PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("path has an invalid format");
        }
        if (publisherId == null || !CatalogIds.publisherId(publisherId)) {
            throw new IllegalArgumentException("publisher ID has an invalid format");
        }
        if (nonce == null || !NONCE.matcher(nonce).matches()) {
            throw new IllegalArgumentException("nonce has an invalid format");
        }
        String bodyHash = PublisherIdentity.base64Url(sha256(body));
        String canonical = SCHEME + '\n'
                + audience + '\n'
                + method + '\n'
                + path + '\n'
                + publisherId + '\n'
                + timestamp + '\n'
                + nonce + '\n'
                + bodyHash + '\n';
        return canonical.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] sha256(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (Exception failure) {
            throw new IllegalStateException("Could not hash the catalog request", failure);
        }
    }
}
