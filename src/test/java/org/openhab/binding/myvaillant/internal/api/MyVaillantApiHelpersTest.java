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

import java.time.Duration;
import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

/**
 * Tests for the static helpers and the cookie jar of {@link MyVaillantApi}.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantApiHelpersTest {

    @Test
    public void parsesQuotaReplenishTime() {
        assertEquals(Duration.ofMinutes(33).plusSeconds(33), MyVaillantApi.parseQuotaReplenish(
                "{\"statusCode\":403,\"message\":\"Out of call volume quota. Quota will be replenished in 00:33:33.\"}"));
        assertEquals(Duration.ofDays(2).plusHours(5).plusMinutes(4).plusSeconds(3),
                MyVaillantApi.parseQuotaReplenish("Quota will be replenished in 2.05:04:03."));
        assertNull(MyVaillantApi.parseQuotaReplenish("Out of call volume quota."));
    }

    @Test
    public void formatsDuration() {
        assertEquals("0 h 33 min", MyVaillantApi.formatDuration(Duration.ofMinutes(33).plusSeconds(33)));
        assertEquals("2 d 5 h 4 min", MyVaillantApi.formatDuration(Duration.parse("P2DT5H4M3S")));
    }

    @Test
    public void unescapesHtml() {
        assertEquals("a&b=\"c\" <d> 'e' é",
                MyVaillantApi.htmlUnescape("a&amp;b=&quot;c&quot; &lt;d&gt; &apos;e&#39; &#xe9;"));
    }

    @Test
    public void extractsKeycloakLoginError() {
        String html = "<html><head><title>Sign in</title></head><body>"
                + "<span id=\"input-error\" class=\"x\">\n  Invalid username or password.  </span></body></html>";
        assertEquals("Invalid username or password.", MyVaillantApi.extractLoginError(html));
        assertEquals("Sign in", MyVaillantApi.extractLoginError("<title> Sign in </title>"));
        assertNull(MyVaillantApi.extractLoginError(""));
        assertNull(MyVaillantApi.extractLoginError(null));
    }

    @Test
    public void classifiesLoginErrors() {
        String form = "<form id=\"kc-form-login\" action=\"x\">";
        assertEquals(MyVaillantApi.LoginErrorReason.INVALID_CREDENTIALS, MyVaillantApi.classifyLoginError(form
                + "<span id=\"input-error\" class=\"pf\" aria-live=\"polite\">\n Ungültiger Benutzername oder Passwort.</span>")
                .reason());
        MyVaillantApi.LoginError altcha = MyVaillantApi.classifyLoginError(form
                + "<div class=\"alert-error pf-m-danger\"><span class=\"icon\"></span><span class=\"kc-feedback-text\">"
                + "ALTCHA verification failed</span></div>");
        assertEquals(MyVaillantApi.LoginErrorReason.ALTCHA_FAILED, altcha.reason());
        assertEquals("ALTCHA verification failed", altcha.detail());
        assertEquals(MyVaillantApi.LoginErrorReason.REJECTED, MyVaillantApi.classifyLoginError(form
                + "<div class=\"alert-warning\"><span class=\"kc-feedback-text\">Account is disabled</span></div>")
                .reason());
        MyVaillantApi.LoginError terms = MyVaillantApi
                .classifyLoginError("<h1 id=\"kc-page-title\">\n  Terms and Conditions\n</h1><form id=\"kc-terms\">");
        assertEquals(MyVaillantApi.LoginErrorReason.ACTION_REQUIRED, terms.reason());
        assertEquals("Terms and Conditions", terms.detail());
        assertEquals(MyVaillantApi.LoginErrorReason.UNKNOWN, MyVaillantApi.classifyLoginError(form).reason());
        assertEquals(MyVaillantApi.LoginErrorReason.UNKNOWN, MyVaillantApi.classifyLoginError(null).reason());
    }

    @Test
    public void cookieJarHandlesVersion1CookiesAndExpiry() {
        MyVaillantApi api = new MyVaillantApi("user", "secret", "vaillant", "germany");
        api.storeCookies(List.of("AUTH_SESSION_ID=\"abc.def\"; Version=1; Path=/auth/realms/x; Secure; HttpOnly",
                "KC_RESTART=xyz; Path=/", "OTHER=1"));
        assertEquals("AUTH_SESSION_ID=abc.def; KC_RESTART=xyz; OTHER=1", api.cookieHeader());

        api.storeCookies(List.of("KC_RESTART=; Max-Age=0; Path=/",
                "OTHER=1; Expires=Thu, 01-Jan-1970 00:00:10 GMT; Path=/"));
        assertEquals("AUTH_SESSION_ID=abc.def", api.cookieHeader());
    }
}
