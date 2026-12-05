/*
 * Copyright (c) 2010-2026 Contributors to the openHAB project
 *
 * See the NOTICE file(s) distributed with this work for additional
 * information.
 *
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.openhab.binding.myvaillant.internal.api;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Tests for {@link AuthCrypto}.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class AuthCryptoTest {

    @Test
    public void pkceChallengeIsS256OfVerifier() throws Exception {
        String[] pkce = AuthCrypto.generatePkce();
        assertEquals(128, pkce[0].length());
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(pkce[0].getBytes(StandardCharsets.US_ASCII));
        assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(digest), pkce[1]);
    }

    @Test
    public void pbkdf2MatchesKnownVectorAndJdk() throws Exception {
        byte[] key = AuthCrypto.pbkdf2(Mac.getInstance("HmacSHA256"), "password".getBytes(StandardCharsets.UTF_8),
                "salt".getBytes(StandardCharsets.UTF_8), 1, 32);
        assertEquals("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b",
                HexFormat.of().formatHex(key));

        byte[] ours = AuthCrypto.pbkdf2(Mac.getInstance("HmacSHA512"), "pass".getBytes(StandardCharsets.UTF_8),
                "NaCl-salt".getBytes(StandardCharsets.UTF_8), 50, 80);
        byte[] jdk = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512")
                .generateSecret(new PBEKeySpec("pass".toCharArray(), "NaCl-salt".getBytes(StandardCharsets.UTF_8),
                        50, 80 * 8))
                .getEncoded();
        assertArrayEquals(jdk, ours);
    }

    @Test
    public void solvesAltchaChallenge() throws Exception {
        // build a challenge whose solution is counter 3
        HexFormat hex = HexFormat.of();
        byte[] nonce = hex.parseHex("0011223344556677");
        byte[] salt = hex.parseHex("8899aabbccddeeff");
        byte[] password = java.nio.ByteBuffer.allocate(nonce.length + 4).put(nonce).putInt(3).array();
        byte[] expected = AuthCrypto.pbkdf2(Mac.getInstance("HmacSHA256"), password, salt, 10, 32);
        String prefix = hex.formatHex(expected).substring(0, 6);

        JsonObject challenge = JsonParser.parseString("{\"parameters\":{\"nonce\":\"0011223344556677\","
                + "\"salt\":\"8899aabbccddeeff\",\"keyPrefix\":\"" + prefix + "\",\"cost\":10,"
                + "\"algorithm\":\"PBKDF2/SHA-256\"},\"signature\":\"sig\"}").getAsJsonObject();
        String payload = new String(Base64.getDecoder().decode(AuthCrypto.solveAltcha(challenge)),
                StandardCharsets.UTF_8);
        JsonObject solution = JsonParser.parseString(payload).getAsJsonObject().getAsJsonObject("solution");
        assertTrue(solution.get("counter").getAsInt() <= 3);
        assertTrue(solution.get("derivedKey").getAsString().startsWith(prefix));
    }

    @Test
    public void rejectsChallengeWithoutParameters() {
        assertThrows(MyVaillantApiException.class, () -> AuthCrypto.solveAltcha(new JsonObject()));
    }
}
