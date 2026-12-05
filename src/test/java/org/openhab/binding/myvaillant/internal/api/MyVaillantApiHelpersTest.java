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
