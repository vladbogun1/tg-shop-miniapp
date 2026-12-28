package com.maxsolch.shop.payment.app;

import com.maxsolch.shop.payment.domain.MonobankGateway;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** X-Sign of a monobank webhook: ECDSA P-256 / SHA-256 over the raw body, key = base64 of a PEM. */
class MonobankSignatureVerifierTest {

    private static final byte[] BODY =
            "{\"invoiceId\":\"p2_9ZgpZVsl3\",\"status\":\"success\",\"amount\":4200}".getBytes(StandardCharsets.UTF_8);

    private static KeyPair keyPair() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"));
        return gen.generateKeyPair();
    }

    /** What {@code GET /api/merchant/pubkey} returns in {@code key}: base64 of a PEM "PUBLIC KEY". */
    private static String apiKey(KeyPair kp) {
        String pem = "-----BEGIN PUBLIC KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(kp.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n";
        return Base64.getEncoder().encodeToString(pem.getBytes(StandardCharsets.US_ASCII));
    }

    private static String sign(PrivateKey key, byte[] body) throws Exception {
        Signature sig = Signature.getInstance("SHA256withECDSA");
        sig.initSign(key);
        sig.update(body);
        return Base64.getEncoder().encodeToString(sig.sign());
    }

    /** Hands out the given keys one per fetch (the last one repeats), counting the fetches. */
    private static final class Keys implements Function<String, String> {
        final Deque<String> queue = new ArrayDeque<>();
        final AtomicInteger fetches = new AtomicInteger();
        String last;

        Keys(String... keys) {
            for (String k : keys) {
                queue.add(k);
            }
        }

        @Override
        public String apply(String cashierId) {
            fetches.incrementAndGet();
            if (!queue.isEmpty()) {
                last = queue.poll();
            }
            return last;
        }
    }

    @Test
    void validSignature_verifies() throws Exception {
        KeyPair kp = keyPair();
        MonobankSignatureVerifier verifier = new MonobankSignatureVerifier(new Keys(apiKey(kp)), clock, new org.springframework.cache.concurrent.ConcurrentMapCache("k"));

        assertThat(verifier.verify("shop", BODY, sign(kp.getPrivate(), BODY))).isTrue();
    }

    @Test
    void tamperedBody_fails() throws Exception {
        KeyPair kp = keyPair();
        MonobankSignatureVerifier verifier = new MonobankSignatureVerifier(new Keys(apiKey(kp)), clock, new org.springframework.cache.concurrent.ConcurrentMapCache("k"));
        String xSign = sign(kp.getPrivate(), BODY);

        byte[] tampered = new String(BODY, StandardCharsets.UTF_8).replace("4200", "1")
                .getBytes(StandardCharsets.UTF_8);

        assertThat(verifier.verify("shop", tampered, xSign)).isFalse();
    }

    @Test
    void missingOrGarbageHeader_fails() throws Exception {
        KeyPair kp = keyPair();
        MonobankSignatureVerifier verifier = new MonobankSignatureVerifier(new Keys(apiKey(kp)), clock, new org.springframework.cache.concurrent.ConcurrentMapCache("k"));

        assertThat(verifier.verify("shop", BODY, null)).isFalse();
        assertThat(verifier.verify("shop", BODY, " ")).isFalse();
        assertThat(verifier.verify("shop", BODY, "not base64 !!")).isFalse();
        assertThat(verifier.verify("shop", null, sign(kp.getPrivate(), BODY))).isFalse();
    }

    @Test
    void signatureByAnotherKey_fails() throws Exception {
        KeyPair ours = keyPair();
        KeyPair attacker = keyPair();
        MonobankSignatureVerifier verifier = new MonobankSignatureVerifier(new Keys(apiKey(ours)), clock, new org.springframework.cache.concurrent.ConcurrentMapCache("k"));

        assertThat(verifier.verify("shop", BODY, sign(attacker.getPrivate(), BODY))).isFalse();
    }

    @Test
    void keyRotation_refetchesTheKeyOnceAndVerifies() throws Exception {
        KeyPair oldKey = keyPair();
        KeyPair newKey = keyPair();
        Keys keys = new Keys(apiKey(oldKey), apiKey(newKey));
        MonobankSignatureVerifier verifier = new MonobankSignatureVerifier(keys, clock, new org.springframework.cache.concurrent.ConcurrentMapCache("k"));
        // the old key is cached by a first webhook...
        assertThat(verifier.verify("shop", BODY, sign(oldKey.getPrivate(), BODY))).isTrue();
        assertThat(keys.fetches).hasValue(1);
        // ...a while ago (the re-fetch is rate-limited to once a minute)
        clock.advance(120);

        // monobank rotated its key: the cached one fails, the fresh one verifies
        assertThat(verifier.verify("shop", BODY, sign(newKey.getPrivate(), BODY))).isTrue();
        assertThat(keys.fetches).hasValue(2);
        // and stays cached
        assertThat(verifier.verify("shop", BODY, sign(newKey.getPrivate(), BODY))).isTrue();
        assertThat(keys.fetches).hasValue(2);
    }

    @Test
    void forgedRequests_doNotHammerThePubkeyApi() throws Exception {
        KeyPair ours = keyPair();
        KeyPair attacker = keyPair();
        Keys keys = new Keys(apiKey(ours));
        MonobankSignatureVerifier verifier = new MonobankSignatureVerifier(keys, clock, new org.springframework.cache.concurrent.ConcurrentMapCache("k"));

        for (int i = 0; i < 5; i++) {
            assertThat(verifier.verify("shop", BODY, sign(attacker.getPrivate(), BODY))).isFalse();
        }

        assertThat(keys.fetches).hasValue(1);
    }

    @Test
    void unreachableKeyApi_failsClosed() throws Exception {
        KeyPair kp = keyPair();
        MonobankSignatureVerifier verifier = new MonobankSignatureVerifier(id -> {
            throw new MonobankGateway.MonobankException(0, null, "down");
        }, clock, new org.springframework.cache.concurrent.ConcurrentMapCache("k"));

        assertThat(verifier.verify("shop", BODY, sign(kp.getPrivate(), BODY))).isFalse();
    }

    /** A clock the test moves by hand, so the once-a-minute limit needs no reflection or sleeping. */
    private static final class MovableClock extends java.time.Clock {
        private Instant now = Instant.parse("2026-10-07T12:00:00Z");

        void advance(long seconds) {
            now = now.plusSeconds(seconds);
        }

        @Override
        public java.time.ZoneId getZone() {
            return java.time.ZoneOffset.UTC;
        }

        @Override
        public java.time.Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final MovableClock clock = new MovableClock();
}
