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

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.net.ssl.SSLSession;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Tests the requests of {@link MyVaillantApi} with prepared answers instead of the Vaillant cloud.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantApiRequestTest {

    private static final String TOKEN = "{\"access_token\":\"t\",\"refresh_token\":\"r\",\"expires_in\":300}";

    @Test
    public void logsInAndReadsHomes() throws Exception {
        FakeCloud api = new FakeCloud();
        api.answer(200, "[{\"systemId\":\"s1\",\"home_name\":\"Home\"}]");

        assertEquals("Home",
                JsonUtil.str(api.getHomes().getAsJsonArray().get(0).getAsJsonObject(), "homeName"));
        assertEquals(1, api.logins);
    }

    @Test
    public void logsInAgainOnceAfterUnauthorized() throws Exception {
        FakeCloud api = new FakeCloud();
        api.answer(401, "");
        api.answer(200, "[]");

        assertTrue(api.getHomes().isJsonArray());
        assertEquals(2, api.logins);

        api.answer(401, "");
        api.answer(401, "");
        assertEquals(401, assertThrows(MyVaillantApiException.class, api::getHomes).getStatusCode());
        assertEquals(3, api.logins);
    }

    @Test
    public void recognizesExhaustedQuota() {
        FakeCloud api = new FakeCloud();
        api.answer(403, "{\"message\":\"Out of call volume quota. Quota will be replenished in 00:10:00.\"}");

        MyVaillantApiException e = assertThrows(MyVaillantApiException.class, api::getHomes);
        assertTrue(e.isQuotaExceeded());
        assertEquals(Duration.ofMinutes(10), e.getQuotaReplenishedIn());
    }

    @Test
    public void reportsServerErrorsInvalidJsonAndConnectionProblems() {
        FakeCloud api = new FakeCloud();
        api.answer(500, "error");
        assertEquals(500, assertThrows(MyVaillantApiException.class, api::getHomes).getStatusCode());

        api.answer(200, "{not json");
        assertThrows(MyVaillantApiException.class, api::getHomes);

        MyVaillantApiException e = assertThrows(MyVaillantApiException.class, api::getHomes);
        assertTrue(e.getCause() instanceof IOException);
    }

    @Test
    public void usesTheVrc700Endpoints() throws Exception {
        FakeCloud api = new FakeCloud();
        api.answer(200, "{\"controlIdentifier\":\"vrc700\"}");
        api.answer(200, "");
        api.answer(200, "");

        api.setZoneHeatingMode("s1", 0, "DAY");
        api.setManualModeSetpoint("s1", 0, 21.5);

        assertTrue(api.requests.get(1).endsWith("/system-control/v1/systems/s1/zones/0/heating-operation-mode"));
        assertTrue(api.requests.get(2).endsWith("/vrc700/v1/systems/s1/zone/0/heating/comfort-room-temperature"));
    }

    @Test
    public void distinguishesRejectedCredentialsFromOutagesOfTheLogin() {
        FakeCloud api = new FakeCloud();
        api.loginResponse = new Response(200, "<form id=\"kc-form-login\"><span id=\"input-error\">"
                + "Invalid username or password.</span>", Map.of());
        assertThrows(MyVaillantAuthenticationException.class, api::getHomes);

        String errorPage = "<h1 id=\"kc-page-title\">We are sorry...</h1><div id=\"kc-error-message\">"
                + "<p class=\"instruction\">Invalid username or password.</p></div>";
        api.loginResponse = new Response(400, errorPage, Map.of());
        String message = assertThrows(MyVaillantLoginException.class, api::getHomes).getMessage();
        assertTrue(message != null && message.contains("Invalid username or password."));

        for (int status : new int[] { 400, 429, 503 }) {
            api.loginResponse = new Response(status, status == 503 ? errorPage : "Error", Map.of());
            MyVaillantApiException e = assertThrows(MyVaillantApiException.class, api::getHomes);
            assertEquals(status, e.getStatusCode());
            assertEquals(status == 429, e.isRateLimited());
            assertFalse(e instanceof MyVaillantAuthenticationException);
        }
    }

    @Test
    public void sendsNothingAfterClose() {
        FakeCloud api = new FakeCloud();
        api.close();

        assertThrows(MyVaillantApiException.class, api::getHomes);
        assertEquals(0, api.logins);
    }

    /** Answers the login itself and the API requests with the prepared answers; without one the connection fails. */
    private static class FakeCloud extends MyVaillantApi {
        final List<String> requests = new ArrayList<>();
        int logins = 0;
        /** Answer to the submitted login form; without one the login succeeds without showing the form. */
        @Nullable
        Response loginResponse;
        private final List<Response> answers = new ArrayList<>();

        FakeCloud() {
            super("user@example.org", "secret", "vaillant", "germany");
        }

        void answer(int status, String body) {
            answers.add(new Response(status, body, Map.of()));
        }

        @Override
        HttpResponse<String> transmit(HttpRequest request) throws IOException {
            String url = request.uri().toString();
            if (url.contains("/openid-connect/auth?")) {
                logins++;
                if (loginResponse != null) {
                    return new Response(200,
                            "<form action=\"" + url.replaceAll("/protocol/.*", "/login-actions/authenticate?x=1\">"),
                            Map.of());
                }
                return new Response(302, "", Map.of("Location", List.of("app://login?code=c")));
            }
            if (url.endsWith("/openid-connect/token")) {
                return new Response(200, TOKEN, Map.of());
            }
            Response localLoginResponse = loginResponse;
            if (localLoginResponse != null) {
                return url.contains("/login-actions/authenticate?") ? localLoginResponse
                        : new Response(500, "", Map.of()); // no ALTCHA challenge
            }
            requests.add(url);
            if (answers.isEmpty()) {
                throw new IOException("no connection");
            }
            return answers.remove(0);
        }
    }

    // the inherited signatures of the JDK have no null annotations
    @NonNullByDefault({})
    private record Response(int statusCode, String body,
            Map<String, List<String>> headerMap) implements HttpResponse<String> {

        @Override
        public HttpHeaders headers() {
            return HttpHeaders.of(headerMap, (name, value) -> true);
        }

        @Override
        public HttpRequest request() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<HttpResponse<String>> previousResponse() {
            return Optional.empty();
        }

        @Override
        public Optional<SSLSession> sslSession() {
            return Optional.empty();
        }

        @Override
        public URI uri() {
            return null;
        }

        @Override
        public HttpClient.Version version() {
            return HttpClient.Version.HTTP_1_1;
        }
    }
}
