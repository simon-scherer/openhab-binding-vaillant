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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.eclipse.jdt.annotation.NonNullByDefault;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

/**
 * Cryptographic helpers for the Keycloak login: PKCE (S256) and the ALTCHA proof-of-work that the Vaillant login page
 * requires since 2025 (PBKDF2 based, see https://altcha.org).
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public final class AuthCrypto {

    private static final String VERIFIER_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int MAX_ALTCHA_ITERATIONS = 10_000_000;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private AuthCrypto() {
    }

    /**
     * Creates a PKCE code verifier and its S256 challenge.
     *
     * @return { codeVerifier, codeChallenge }
     */
    public static String[] generatePkce() {
        StringBuilder verifier = new StringBuilder(128);
        for (int i = 0; i < 128; i++) {
            verifier.append(VERIFIER_CHARS.charAt(RANDOM.nextInt(VERIFIER_CHARS.length())));
        }
        String codeVerifier = verifier.toString();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            String codeChallenge = Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
            return new String[] { codeVerifier, codeChallenge };
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    /**
     * Solves an ALTCHA challenge: finds the counter whose PBKDF2 key starts with the given key prefix.
     *
     * @param challenge the challenge JSON from the login page
     * @return the Base64 encoded payload for the hidden "altcha" form field
     */
    public static String solveAltcha(JsonObject challenge) throws MyVaillantApiException {
        JsonObject parameters = challenge.getAsJsonObject("parameters");
        if (parameters == null) {
            throw new MyVaillantApiException("ALTCHA challenge without parameters");
        }
        HexFormat hex = HexFormat.of();
        byte[] nonce = hex.parseHex(parameters.get("nonce").getAsString());
        byte[] salt = hex.parseHex(parameters.get("salt").getAsString());
        byte[] keyPrefix = hex.parseHex(parameters.get("keyPrefix").getAsString());
        int cost = parameters.get("cost").getAsInt();
        int keyLength = parameters.has("keyLength") ? parameters.get("keyLength").getAsInt() : 32;
        String algorithm = parameters.has("algorithm") ? parameters.get("algorithm").getAsString() : "";
        String macAlgorithm = switch (algorithm) {
            case "PBKDF2/SHA-512" -> "HmacSHA512";
            case "PBKDF2/SHA-384" -> "HmacSHA384";
            default -> "HmacSHA256";
        };

        try {
            Mac mac = Mac.getInstance(macAlgorithm);
            for (int counter = 0; counter < MAX_ALTCHA_ITERATIONS; counter++) {
                byte[] password = ByteBuffer.allocate(nonce.length + 4).put(nonce).putInt(counter).array();
                byte[] derivedKey = pbkdf2(mac, password, salt, cost, keyLength);
                if (startsWith(derivedKey, keyPrefix)) {
                    JsonObject solution = new JsonObject();
                    solution.addProperty("counter", counter);
                    solution.addProperty("derivedKey", hex.formatHex(derivedKey));
                    solution.addProperty("time", 0);
                    JsonObject challengeCopy = new JsonObject();
                    challengeCopy.add("parameters", parameters);
                    challengeCopy.add("signature", challenge.get("signature"));
                    JsonObject payload = new JsonObject();
                    payload.add("challenge", challengeCopy);
                    payload.add("solution", solution);
                    return Base64.getEncoder().encodeToString(GSON.toJson(payload).getBytes(StandardCharsets.UTF_8));
                }
            }
        } catch (GeneralSecurityException e) {
            throw new MyVaillantApiException("Could not solve ALTCHA challenge", e);
        }
        throw new MyVaillantApiException("ALTCHA challenge could not be solved");
    }

    /**
     * PBKDF2 (RFC 8018) with a prepared HMAC instance. Implemented by hand because the JDK only offers
     * PBKDF2 with char[] passwords, while ALTCHA uses binary passwords.
     */
    static byte[] pbkdf2(Mac mac, byte[] password, byte[] salt, int iterations, int keyLength)
            throws GeneralSecurityException {
        mac.init(new SecretKeySpec(password, mac.getAlgorithm()));
        int macLength = mac.getMacLength();
        int blocks = (keyLength + macLength - 1) / macLength;
        byte[] result = new byte[blocks * macLength];
        for (int block = 1; block <= blocks; block++) {
            mac.update(salt);
            mac.update(ByteBuffer.allocate(4).putInt(block).array());
            byte[] u = mac.doFinal();
            byte[] t = u.clone();
            for (int i = 1; i < iterations; i++) {
                u = mac.doFinal(u);
                for (int j = 0; j < t.length; j++) {
                    t[j] ^= u[j];
                }
            }
            System.arraycopy(t, 0, result, (block - 1) * macLength, macLength);
        }
        return Arrays.copyOf(result, keyLength);
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (prefix.length > data.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}
