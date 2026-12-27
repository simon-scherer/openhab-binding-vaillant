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

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

/**
 * Client for the (unofficial) myVAILLANT cloud API, ported from
 * <a href="https://github.com/signalkraft/myPyllant">myPyllant</a>.
 * <p>
 * Login: Keycloak authorization code flow with PKCE and an ALTCHA proof-of-work, like the myVAILLANT app.
 * The identity server sets Version=1 cookies, which {@link java.net.CookieManager} sends back in a format Keycloak
 * rejects, so this class keeps its own simple cookie jar for the identity host.
 * <p>
 * Requests: the JSON responses are converted to camelCase. HTTP 401 triggers one new login, HTTP 403/429 with
 * "quota" in the body becomes a {@link MyVaillantApiException} with {@link MyVaillantApiException#isQuotaExceeded()}.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantApi {

    private static final String AUTH_BASE_URL = "https://identity.vaillant-group.com/auth/realms";
    private static final String ALTCHA_CHALLENGE_URL = "https://identity.vaillant-group.com/api/altcha/challenge";
    private static final String API_HOST = "https://api.vaillant-group.com/service-connected-control";
    private static final String API_BASE_TLI = API_HOST + "/end-user-app-api/v1";
    private static final String API_BASE_VRC700 = API_HOST + "/vrc700/v1";
    private static final String API_BASE_SCF = API_HOST + "/scf/v1";
    private static final String SYSTEM_CONTROL_BASE = API_HOST + "/system-control/v1";
    private static final String CLIENT_ID = "myvaillant";
    private static final String REDIRECT_URI = "enduservaillant.page.link://login";
    /** Public subscription key of the myVAILLANT app, required by the API gateway. */
    private static final String SUBSCRIPTION_KEY = "1e0a2f3511fb4c5bbb1c7f9fedd20b1c";
    private static final String LOGIN_USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36";
    private static final Duration TIMEOUT = Duration.ofSeconds(30);
    private static final DateTimeFormatter BUCKET_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");
    private static final DateTimeFormatter API_DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
            .withZone(ZoneOffset.UTC);

    private final Logger logger = LoggerFactory.getLogger(MyVaillantApi.class);

    private final String username;
    private final String password;
    private final String realm;
    private final Map<String, ControlIdentifier> controlIdentifiers = new ConcurrentHashMap<>();
    /** Cookie jar for the identity host, see class comment. */
    private final Map<String, String> cookies = new LinkedHashMap<>();

    private volatile HttpClient httpClient;
    private volatile boolean closed = false;
    private @Nullable String accessToken;
    private @Nullable String refreshToken;
    private Instant accessTokenExpires = Instant.EPOCH;

    public MyVaillantApi(String username, String password, String brand, String country) {
        this.username = username;
        this.password = password;
        // Bulex, Glow-worm and DemirDöküm use one realm for all countries
        if (country.isBlank() || "bulex".equals(brand) || "glow-worm".equals(brand) || "demirdokum".equals(brand)) {
            this.realm = brand + "-b2c";
        } else {
            this.realm = brand + "-" + country + "-b2c";
        }
        this.httpClient = newHttpClient();
    }

    private static HttpClient newHttpClient() {
        return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(TIMEOUT).build();
    }

    /** Aborts running requests and releases the HTTP client. The instance cannot be used afterwards. */
    public void close() {
        closed = true;
        httpClient.shutdownNow();
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Authentication
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * Logs in with e-mail and password: opens the Keycloak login page, solves the ALTCHA challenge, posts the
     * credentials and exchanges the returned authorization code for tokens.
     */
    public synchronized void login() throws MyVaillantApiException {
        if (closed) {
            throw new MyVaillantApiException("Client is closed");
        }
        HttpClient oldClient = httpClient;
        httpClient = newHttpClient();
        oldClient.shutdown(); // requests still running on it are completed
        synchronized (cookies) {
            cookies.clear();
        }

        String[] pkce = AuthCrypto.generatePkce();
        String codeVerifier = pkce[0];
        Map<String, String> authParams = new LinkedHashMap<>();
        authParams.put("response_type", "code");
        authParams.put("client_id", CLIENT_ID);
        authParams.put("code", "code_challenge"); // sent by the app as well
        authParams.put("redirect_uri", REDIRECT_URI);
        authParams.put("code_challenge_method", "S256");
        authParams.put("code_challenge", pkce[1]);
        String authUrl = AUTH_BASE_URL + "/" + realm + "/protocol/openid-connect/auth?" + formEncode(authParams);

        HttpResponse<String> loginPage = send(HttpRequest.newBuilder(URI.create(authUrl)).GET());
        if (loginPage.statusCode() == 404) {
            throw new MyVaillantAuthenticationException(
                    "Login realm '" + realm + "' not found, please check brand and country");
        }

        // An existing session redirects directly with a code
        String code = extractCode(loginPage);
        if (code == null) {
            String html = loginPage.body();
            String formAction = AUTH_BASE_URL + "/" + realm + "/login-actions/authenticate";
            Matcher matcher = Pattern.compile(Pattern.quote(formAction) + "\\?([^\"]*)").matcher(html);
            if (!matcher.find()) {
                logger.debug("Login page did not contain a login form (HTTP {})", loginPage.statusCode());
                throw new MyVaillantApiException("Could not find the login form on the Vaillant login page");
            }
            String loginUrl = htmlUnescape(matcher.group());
            logger.debug("Login page loaded (HTTP {}), cookies: {}", loginPage.statusCode(), cookieNames());

            Map<String, String> form = new LinkedHashMap<>();
            form.put("username", username);
            form.put("password", password);
            form.put("credentialId", "");

            try {
                HttpResponse<String> challengeResponse = send(
                        HttpRequest.newBuilder(URI.create(ALTCHA_CHALLENGE_URL)).GET());
                if (challengeResponse.statusCode() == 200) {
                    JsonObject challenge = JsonParser.parseString(challengeResponse.body()).getAsJsonObject();
                    long start = System.currentTimeMillis();
                    form.put("altcha", AuthCrypto.solveAltcha(challenge));
                    logger.debug("Solved ALTCHA challenge in {} ms", System.currentTimeMillis() - start);
                }
            } catch (JsonParseException | IllegalStateException | MyVaillantApiException e) {
                logger.debug("Could not solve ALTCHA challenge, trying login without it: {}", e.getMessage());
            }

            HttpResponse<String> loginResponse = send(HttpRequest.newBuilder(URI.create(loginUrl))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(formEncode(form))));
            code = extractCode(loginResponse);
            if (code == null) {
                String location = loginResponse.headers().firstValue("Location").orElse(null);
                LoginError error = classifyLoginError(loginResponse.body());
                logger.debug("Login failed: HTTP {}, location {}, ALTCHA sent: {}, cookies: {}, reason: {}, message: {}",
                        loginResponse.statusCode(),
                        location != null ? location.replaceAll("code=[^&]*", "code=***") : "-",
                        form.containsKey("altcha"), cookieNames(), error.reason(), error.detail());
                String detail = error.detail();
                int status = loginResponse.statusCode();
                if (status >= 500 || (status >= 400 && error.reason() != LoginErrorReason.ERROR_PAGE)) {
                    // not an answer to the submitted credentials, e.g. a gateway error or rate limit
                    throw new MyVaillantApiException("Vaillant login failed with HTTP " + status, status,
                            (Throwable) null);
                }
                switch (error.reason()) {
                    case INVALID_CREDENTIALS:
                    case REJECTED:
                        // wrong credentials or e.g. a disabled account: retrying won't help
                        throw new MyVaillantAuthenticationException(
                                "Login rejected by Vaillant" + (detail != null ? ": " + detail : ""));
                    case ACTION_REQUIRED:
                        throw new MyVaillantAuthenticationException(
                                "Vaillant requires an action before the next login (e.g. new terms of use or a "
                                        + "password change)" + (detail != null ? ": " + detail : "")
                                        + ". Please log in once in the myVAILLANT app.");
                    case ERROR_PAGE:
                        // the message may blame the password although it is correct, so another attempt makes sense
                        throw new MyVaillantLoginException("The Vaillant login shows an error page"
                                + (detail != null ? ": " + detail : "")
                                + ". This also happens with valid credentials during outages; trying again later.");
                    case ALTCHA_FAILED:
                        throw new MyVaillantLoginException(
                                "Vaillant rejected the ALTCHA check" + (detail != null ? ": " + detail : ""));
                    default:
                        throw new MyVaillantLoginException("Login failed (HTTP " + loginResponse.statusCode() + ")"
                                + (detail != null ? ": " + detail : ", no error message from Vaillant"));
                }
            }
        }

        Map<String, String> tokenParams = new LinkedHashMap<>();
        tokenParams.put("grant_type", "authorization_code");
        tokenParams.put("client_id", CLIENT_ID);
        tokenParams.put("code", code);
        tokenParams.put("code_verifier", codeVerifier);
        tokenParams.put("redirect_uri", REDIRECT_URI);
        requestToken(tokenParams);
        logger.debug("Logged in to myVAILLANT, token valid until {}", accessTokenExpires);
    }

    private synchronized void refreshAccessToken() throws MyVaillantApiException {
        String token = refreshToken;
        if (token == null) {
            login();
            return;
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("refresh_token", token);
        params.put("client_id", CLIENT_ID);
        params.put("grant_type", "refresh_token");
        try {
            requestToken(params);
            logger.debug("Refreshed myVAILLANT access token, valid until {}", accessTokenExpires);
        } catch (MyVaillantApiException e) {
            logger.debug("Token refresh failed ({}), logging in again", e.getMessage());
            login();
        }
    }

    private void requestToken(Map<String, String> params) throws MyVaillantApiException {
        HttpResponse<String> response = send(
                HttpRequest.newBuilder(URI.create(AUTH_BASE_URL + "/" + realm + "/protocol/openid-connect/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(formEncode(params))));
        if (response.statusCode() >= 400) {
            if (response.statusCode() == 400 || response.statusCode() == 401) {
                throw new MyVaillantAuthenticationException("Token request rejected: " + abbreviate(response.body()));
            }
            throw new MyVaillantApiException("Token request failed with HTTP " + response.statusCode(),
                    response.statusCode(), (Throwable) null);
        }
        try {
            JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
            accessToken = json.get("access_token").getAsString();
            JsonElement refresh = json.get("refresh_token");
            if (refresh != null && !refresh.isJsonNull()) {
                refreshToken = refresh.getAsString();
            }
            long expiresIn = json.has("expires_in") ? json.get("expires_in").getAsLong() : 300;
            accessTokenExpires = Instant.now().plusSeconds(expiresIn);
        } catch (RuntimeException e) {
            throw new MyVaillantApiException("Unexpected token response", e);
        }
    }

    /** Returns a valid access token, refreshing it one minute before it expires. */
    private synchronized String getValidAccessToken() throws MyVaillantApiException {
        if (accessToken == null) {
            login();
        } else if (Instant.now().plusSeconds(60).isAfter(accessTokenExpires)) {
            refreshAccessToken();
        }
        String token = accessToken;
        if (token == null) {
            throw new MyVaillantAuthenticationException("No access token available");
        }
        return token;
    }

    private synchronized void invalidateToken() {
        accessToken = null;
    }

    /** Reads the authorization code from the redirect location, if there is one. */
    private static @Nullable String extractCode(HttpResponse<String> response) {
        Optional<String> location = response.headers().firstValue("Location");
        if (location.isEmpty()) {
            return null;
        }
        String url = location.get();
        int queryStart = url.indexOf('?');
        if (queryStart < 0) {
            return null;
        }
        for (String param : url.substring(queryStart + 1).split("&")) {
            int eq = param.indexOf('=');
            if (eq > 0 && "code".equals(param.substring(0, eq))) {
                return URLDecoder.decode(param.substring(eq + 1), StandardCharsets.UTF_8);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Reading
    // ---------------------------------------------------------------------------------------------------------------

    public JsonElement getHomes() throws MyVaillantApiException {
        return apiRequest("GET", API_BASE_TLI + "/homes", null);
    }

    /** Returns the control identifier of a system; it is cached because it never changes. */
    public ControlIdentifier getControlIdentifier(String systemId) throws MyVaillantApiException {
        ControlIdentifier cached = controlIdentifiers.get(systemId);
        if (cached != null) {
            return cached;
        }
        JsonElement response = apiRequest("GET",
                API_BASE_TLI + "/systems/" + systemId + "/meta-info/control-identifier", null);
        String value = response.isJsonObject() ? JsonUtil.str(response.getAsJsonObject(), "controlIdentifier") : null;
        ControlIdentifier controlIdentifier = ControlIdentifier.fromString(value);
        if (controlIdentifier == ControlIdentifier.UNSUPPORTED) {
            logger.debug("Unknown control identifier '{}' of system {}, treating it as unsupported", value, systemId);
        }
        controlIdentifiers.put(systemId, controlIdentifier);
        return controlIdentifier;
    }

    public JsonElement getSystem(String systemId, ControlIdentifier controlIdentifier) throws MyVaillantApiException {
        return apiRequest("GET", systemBase(systemId, controlIdentifier), null);
    }

    public JsonElement getCurrentSystem(String systemId) throws MyVaillantApiException {
        return apiRequest("GET", API_BASE_TLI + "/emf/v2/" + systemId + "/currentSystem", null);
    }

    public @Nullable Boolean getConnectionStatus(String systemId) throws MyVaillantApiException {
        JsonElement response = apiRequest("GET",
                API_BASE_TLI + "/systems/" + systemId + "/meta-info/connection-status", null);
        return response.isJsonObject() ? JsonUtil.bool(response.getAsJsonObject(), "connected") : null;
    }

    public JsonElement getDiagnosticTroubleCodes(String systemId) throws MyVaillantApiException {
        return apiRequest("GET", API_BASE_TLI + "/systems/" + systemId + "/diagnostic-trouble-codes", null);
    }

    /**
     * Reads energy statistics of one device. Note: Vaillant grants only a very small quota for this endpoint.
     *
     * @param operationMode e.g. HEATING or DOMESTIC_HOT_WATER
     * @param energyType e.g. CONSUMED_ELECTRICAL_ENERGY, ENVIRONMENTAL_YIELD, HEAT_GENERATED
     * @param resolution e.g. DAY or HOUR
     */
    public JsonElement getEnergyBuckets(String systemId, String deviceUuid, String operationMode, String energyType,
            ZonedDateTime start, ZonedDateTime end, String resolution) throws MyVaillantApiException {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("resolution", resolution);
        params.put("operationMode", operationMode);
        params.put("energyType", energyType);
        params.put("startDate", BUCKET_DATE.format(start));
        params.put("endDate", BUCKET_DATE.format(end));
        return apiRequest("GET",
                API_BASE_TLI + "/emf/v2/" + systemId + "/devices/" + deviceUuid + "/buckets?" + formEncode(params),
                null);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Writing: zones
    // ---------------------------------------------------------------------------------------------------------------

    public void setZoneHeatingMode(String systemId, int zone, String mode) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        String url = ci == ControlIdentifier.VRC700
                ? SYSTEM_CONTROL_BASE + "/systems/" + systemId + "/zones/" + zone + "/heating-operation-mode"
                : systemBase(systemId, ci) + "/zones/" + zone + "/heating-operation-mode";
        apiRequest("PATCH", url, body("operationMode", mode));
    }

    public void setZoneCoolingMode(String systemId, int zone, String mode) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        if (ci == ControlIdentifier.VRC700) {
            apiRequest("PATCH",
                    SYSTEM_CONTROL_BASE + "/systems/" + systemId + "/zones/" + zone + "/cooling-operation-mode",
                    body("operationMode", mode));
        } else {
            JsonObject json = new JsonObject();
            json.addProperty("type", "COOLING");
            json.addProperty("operationMode", mode);
            apiRequest("PATCH", systemBase(systemId, ci) + "/zones/" + zone + "/operation-mode", json);
        }
    }

    /**
     * Starts or changes a quick veto.
     *
     * @param durationHours duration in hours
     * @param update true to change a running quick veto (PATCH), false to start a new one (POST)
     */
    public void setQuickVeto(String systemId, int zone, double temperature, double durationHours, boolean update)
            throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        String url = ci == ControlIdentifier.VRC700 ? systemBase(systemId, ci) + "/zone/" + zone + "/heating/quick-veto"
                : systemBase(systemId, ci) + "/zones/" + zone + "/quick-veto";
        JsonObject json = new JsonObject();
        json.addProperty("desiredRoomTemperatureSetpoint", temperature);
        json.addProperty("duration", durationHours);
        apiRequest(update ? "PATCH" : "POST", url, json);
    }

    public void cancelQuickVeto(String systemId, int zone) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        String url = ci == ControlIdentifier.VRC700 ? systemBase(systemId, ci) + "/zone/" + zone + "/heating/quick-veto"
                : systemBase(systemId, ci) + "/zones/" + zone + "/quick-veto";
        apiRequest("DELETE", url, null);
    }

    public void setManualModeSetpoint(String systemId, int zone, double temperature) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        if (ci == ControlIdentifier.VRC700) {
            apiRequest("PATCH", systemBase(systemId, ci) + "/zone/" + zone + "/heating/comfort-room-temperature",
                    body("comfortRoomTemperature", temperature));
        } else {
            JsonObject json = new JsonObject();
            json.addProperty("setpoint", temperature);
            json.addProperty("type", "HEATING");
            apiRequest("PATCH", systemBase(systemId, ci) + "/zones/" + zone + "/manual-mode-setpoint", json);
        }
    }

    public void setSetBackTemperature(String systemId, int zone, double temperature) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        String url = ci == ControlIdentifier.VRC700
                ? systemBase(systemId, ci) + "/zone/" + zone + "/heating/set-back-temperature"
                : systemBase(systemId, ci) + "/zones/" + zone + "/set-back-temperature";
        apiRequest("PATCH", url, body("setBackTemperature", temperature));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Writing: system
    // ---------------------------------------------------------------------------------------------------------------

    /**
     * Starts the away (holiday) mode.
     *
     * @param setpoint room temperature during the away mode (only used by VRC700)
     */
    public void setAwayMode(String systemId, Instant start, Instant end, double setpoint)
            throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        JsonObject json = new JsonObject();
        json.addProperty("startDateTime", API_DATE.format(start));
        json.addProperty("endDateTime", API_DATE.format(end));
        if (ci == ControlIdentifier.VRC700) {
            json.addProperty("setpoint", setpoint);
            apiRequest("POST", systemBase(systemId, ci) + "/holiday", json);
        } else {
            apiRequest("POST", systemBase(systemId, ci) + "/away-mode", json);
        }
    }

    public void cancelAwayMode(String systemId) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        apiRequest("DELETE", systemBase(systemId, ci) + (ci == ControlIdentifier.VRC700 ? "/holiday" : "/away-mode"),
                null);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Writing: hot water
    // ---------------------------------------------------------------------------------------------------------------

    public void setDhwSetpoint(String systemId, int dhw, double temperature) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        if (ci == ControlIdentifier.VRC700) {
            apiRequest("PATCH",
                    SYSTEM_CONTROL_BASE + "/systems/" + systemId + "/domestic-hot-water/" + dhw + "/tapping-setpoint",
                    body("setpoint", temperature));
        } else {
            // the TLI API only accepts whole degrees
            apiRequest("PATCH", systemBase(systemId, ci) + "/domestic-hot-water/" + dhw + "/temperature",
                    body("setpoint", Math.round(temperature)));
        }
    }

    public void setDhwOperationMode(String systemId, int dhw, String mode) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        apiRequest("PATCH", systemBase(systemId, ci) + "/domestic-hot-water/" + dhw + "/operation-mode",
                body("operationMode", mode));
    }

    public void setDhwBoost(String systemId, int dhw, boolean on) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        String url = systemBase(systemId, ci) + "/domestic-hot-water/" + dhw + "/boost";
        apiRequest(on ? "POST" : "DELETE", url, on ? new JsonObject() : null);
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Writing: heating circuits
    // ---------------------------------------------------------------------------------------------------------------

    public void setHeatingCurve(String systemId, int circuit, double curve) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        apiRequest("PATCH", systemBase(systemId, ci) + "/circuit/" + circuit + "/heating-curve",
                body(ci == ControlIdentifier.VRC700 ? "setPoint" : "heatingCurve", curve));
    }

    public void setMinFlowTemperature(String systemId, int circuit, double temperature)
            throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        apiRequest("PATCH", systemBase(systemId, ci) + "/circuit/" + circuit + "/min-flow-temperature-setpoint",
                body("minFlowTemperatureSetpoint", temperature));
    }

    public void setHeatDemandLimit(String systemId, int circuit, double temperature) throws MyVaillantApiException {
        ControlIdentifier ci = getControlIdentifier(systemId);
        if (ci == ControlIdentifier.VRC700) {
            apiRequest("POST", SYSTEM_CONTROL_BASE + "/systems/" + systemId + "/circuits/" + circuit
                    + "/heat-demand-limited-by-outside-temperature", body("setpoint", temperature));
        } else {
            apiRequest("POST",
                    systemBase(systemId, ci) + "/circuit/" + circuit + "/heat-demand-limited-by-outside-temperature",
                    body("heatDemandLimitedByOutsideTemperature", temperature));
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // HTTP
    // ---------------------------------------------------------------------------------------------------------------

    private static String systemBase(String systemId, ControlIdentifier controlIdentifier) {
        return switch (controlIdentifier) {
            case VRC700 -> API_BASE_VRC700 + "/systems/" + systemId;
            case SCF -> API_BASE_SCF + "/systems/" + systemId;
            default -> API_BASE_TLI + "/systems/" + systemId + "/tli";
        };
    }

    private static JsonObject body(String key, Number value) {
        JsonObject json = new JsonObject();
        json.addProperty(key, value);
        return json;
    }

    private static JsonObject body(String key, String value) {
        JsonObject json = new JsonObject();
        json.addProperty(key, value);
        return json;
    }

    private JsonElement apiRequest(String method, String url, @Nullable JsonObject body)
            throws MyVaillantApiException {
        HttpResponse<String> response = sendAuthorized(method, url, body);
        if (response.statusCode() == 401) {
            logger.debug("Got 401 from myVAILLANT, logging in again");
            invalidateToken();
            response = sendAuthorized(method, url, body);
        }

        int status = response.statusCode();
        String responseBody = response.body();
        if ((status == 403 || status == 429) && responseBody.toLowerCase(Locale.ROOT).contains("quota")) {
            // {"statusCode":403,"message":"Out of call volume quota. Quota will be replenished in 00:33:33."}
            Duration replenishedIn = parseQuotaReplenish(responseBody);
            logger.debug("{} {}: quota exhausted (HTTP {}): {}", method, url, status, abbreviate(responseBody));
            throw new MyVaillantApiException("Vaillant API quota exhausted for " + shortUrl(url)
                    + (replenishedIn != null ? ", replenished in " + formatDuration(replenishedIn) : ""), status,
                    replenishedIn);
        } else if (status == 429) {
            throw new MyVaillantApiException("Rate limit of the myVAILLANT API reached", 429, (Throwable) null);
        } else if (status >= 400) {
            logger.debug("{} {} failed with HTTP {}: {}", method, url, status, abbreviate(response.body()));
            throw new MyVaillantApiException(method + " " + shortUrl(url) + " failed with HTTP " + status, status,
                    (Throwable) null);
        }

        String content = response.body();
        if (content.isBlank()) {
            return new JsonObject();
        }
        try {
            return JsonUtil.toCamelCase(JsonParser.parseString(content));
        } catch (JsonParseException e) {
            throw new MyVaillantApiException("Invalid JSON from " + shortUrl(url), e);
        }
    }

    private HttpResponse<String> sendAuthorized(String method, String url, @Nullable JsonObject body)
            throws MyVaillantApiException {
        String token = getValidAccessToken();
        HttpRequest.BodyPublisher publisher = body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body.toString());
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).method(method, publisher)
                .header("Authorization", "Bearer " + token) //
                .header("x-app-identifier", "VAILLANT") //
                .header("Accept-Language", "en-GB") //
                .header("Accept", "application/json, text/plain, */*") //
                .header("x-client-locale", "en-GB") //
                .header("x-idm-identifier", "KEYCLOAK") //
                .header("ocp-apim-subscription-key", SUBSCRIPTION_KEY) //
                .header("User-Agent", "okhttp/4.9.2");
        if (body != null) {
            builder.header("Content-Type", "application/json");
        }
        logger.trace("{} {} {}", method, url, body);
        return send(builder);
    }

    /** Sends a request; requests to the identity host get browser headers and the cookie jar. */
    private HttpResponse<String> send(HttpRequest.Builder builder) throws MyVaillantApiException {
        HttpRequest probe = builder.copy().build();
        boolean identityHost = isIdentityHost(probe.uri());
        if (identityHost) {
            builder.setHeader("User-Agent", LOGIN_USER_AGENT).setHeader("Accept", "*/*")
                    .setHeader("Accept-Language", "en-GB,en;q=0.9");
            String cookie = cookieHeader();
            if (!cookie.isEmpty()) {
                builder.setHeader("Cookie", cookie);
            }
        }
        HttpRequest request = builder.timeout(TIMEOUT).build();
        try {
            HttpResponse<String> response = transmit(request);
            if (identityHost) {
                storeCookies(response.headers().allValues("Set-Cookie"));
            }
            return response;
        } catch (IOException e) {
            throw new MyVaillantApiException("Communication with myVAILLANT failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MyVaillantApiException("Interrupted", e);
        }
    }

    /** Sends the request, replaced in tests. */
    HttpResponse<String> transmit(HttpRequest request) throws IOException, InterruptedException {
        if (closed) {
            throw new IOException("Client is closed");
        }
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static boolean isIdentityHost(URI uri) {
        String host = uri.getHost();
        return host != null
                && AUTH_BASE_URL.contains("//" + host + (uri.getPort() > 0 ? ":" + uri.getPort() : ""));
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Cookie jar
    // ---------------------------------------------------------------------------------------------------------------

    /** Stores Set-Cookie headers; expired or empty cookies are removed. */
    void storeCookies(List<String> setCookieHeaders) {
        synchronized (cookies) {
            for (String header : setCookieHeaders) {
                String[] parts = header.split(";");
                int eq = parts[0].indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String name = parts[0].substring(0, eq).trim();
                String value = parts[0].substring(eq + 1).trim();
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                boolean expired = value.isEmpty();
                for (int i = 1; i < parts.length; i++) {
                    String attribute = parts[i].trim().toLowerCase(Locale.ROOT);
                    if (attribute.startsWith("max-age=")) {
                        try {
                            expired |= Long.parseLong(attribute.substring(8).trim()) <= 0;
                        } catch (NumberFormatException e) {
                            // ignore malformed attribute
                        }
                    } else if (attribute.startsWith("expires=")) {
                        try {
                            expired |= ZonedDateTime
                                    .parse(parts[i].trim().substring(8).trim().replace('-', ' '),
                                            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US))
                                    .toInstant().isBefore(Instant.now());
                        } catch (RuntimeException e) {
                            // ignore malformed attribute
                        }
                    }
                }
                if (expired) {
                    cookies.remove(name);
                } else {
                    cookies.put(name, value);
                }
            }
        }
    }

    String cookieHeader() {
        synchronized (cookies) {
            return cookies.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
                    .collect(Collectors.joining("; "));
        }
    }

    private String cookieNames() {
        synchronized (cookies) {
            return cookies.keySet().toString();
        }
    }

    // ---------------------------------------------------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------------------------------------------------

    /** Why Keycloak showed a page instead of redirecting after the login form (like myPyllant 0.9.24). */
    enum LoginErrorReason {
        /** Wrong e-mail address or password */
        INVALID_CREDENTIALS,
        /** The ALTCHA proof-of-work was rejected */
        ALTCHA_FAILED,
        /** Another page than the login form, e.g. new terms of use or a required password update */
        ACTION_REQUIRED,
        /** The login form with another error, e.g. a disabled account */
        REJECTED,
        /** An error page (HTTP 400) instead of the login form, shown for valid credentials as well during outages */
        ERROR_PAGE,
        UNKNOWN
    }

    record LoginError(LoginErrorReason reason, @Nullable String detail) {
    }

    private static final Pattern LOGIN_INPUT_ERROR = Pattern
            .compile("<span[^>]*\\bid=\"input-error\"[^>]*>(.*?)</span>", Pattern.DOTALL);
    private static final Pattern LOGIN_ALERT = Pattern.compile(
            "class=\"alert-(?:error|warning)\\b[^\"]*\".*?<span[^>]*>\\s*([^<\\s][^<]*?)\\s*</span>", Pattern.DOTALL);
    private static final Pattern LOGIN_ERROR_PAGE = Pattern
            .compile("<div[^>]*\\bid=\"kc-error-message\"[^>]*>.*?<p[^>]*>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern LOGIN_PAGE_TITLE = Pattern.compile("<h1[^>]*\\bid=\"kc-page-title\"[^>]*>(.*?)</h1>",
            Pattern.DOTALL);

    /** Finds out why the login was rejected, see {@link LoginErrorReason}. */
    static LoginError classifyLoginError(@Nullable String html) {
        if (html == null || html.isBlank()) {
            return new LoginError(LoginErrorReason.UNKNOWN, null);
        }
        if (LOGIN_ERROR_PAGE.matcher(html).find()) {
            return new LoginError(LoginErrorReason.ERROR_PAGE, htmlText(LOGIN_ERROR_PAGE, html));
        }
        String alert = htmlText(LOGIN_ALERT, html);
        String inputError = htmlText(LOGIN_INPUT_ERROR, html);
        if (alert != null && alert.toLowerCase(Locale.ROOT).contains("altcha")) {
            return new LoginError(LoginErrorReason.ALTCHA_FAILED, alert);
        }
        if (inputError != null) {
            return new LoginError(LoginErrorReason.INVALID_CREDENTIALS, inputError);
        }
        if (alert != null) {
            return new LoginError(LoginErrorReason.REJECTED, alert);
        }
        if (!html.contains("id=\"kc-form-login\"")) {
            return new LoginError(LoginErrorReason.ACTION_REQUIRED, htmlText(LOGIN_PAGE_TITLE, html));
        }
        // fallback: older page layouts
        String message = extractLoginError(html);
        if (message != null && isInvalidCredentials(message)) {
            return new LoginError(LoginErrorReason.INVALID_CREDENTIALS, message);
        }
        return new LoginError(LoginErrorReason.UNKNOWN, message);
    }

    private static @Nullable String htmlText(Pattern pattern, String html) {
        Matcher matcher = pattern.matcher(html);
        if (!matcher.find()) {
            return null;
        }
        String text = htmlUnescape(matcher.group(1).replaceAll("<[^>]+>", " ")).replaceAll("\\s+", " ").trim();
        return text.isEmpty() ? null : abbreviate(text);
    }

    /** Extracts the error message from the Keycloak login page, if any. */
    static @Nullable String extractLoginError(@Nullable String html) {
        if (html == null || html.isBlank()) {
            return null;
        }
        Pattern[] patterns = new Pattern[] {
                Pattern.compile("id=\"input-error[^\"]*\"[^>]*>\\s*([^<]+?)\\s*<", Pattern.CASE_INSENSITIVE),
                Pattern.compile("class=\"[^\"]*kc-feedback-text[^\"]*\"[^>]*>\\s*([^<]+?)\\s*<",
                        Pattern.CASE_INSENSITIVE),
                Pattern.compile(
                        "class=\"[^\"]*(?:alert-error|pf-c-alert__title|alert-warning)[^\"]*\"[^>]*>\\s*([^<]+?)\\s*<",
                        Pattern.CASE_INSENSITIVE),
                Pattern.compile("<title>\\s*([^<]+?)\\s*</title>", Pattern.CASE_INSENSITIVE) };
        for (Pattern pattern : patterns) {
            Matcher matcher = pattern.matcher(html);
            if (matcher.find()) {
                String message = htmlUnescape(matcher.group(1)).replaceAll("\\s+", " ").trim();
                if (!message.isEmpty()) {
                    return abbreviate(message);
                }
            }
        }
        return null;
    }

    private static boolean isInvalidCredentials(String message) {
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("invalid username") || lower.contains("invalid email") || lower.contains("password")
                || lower.contains("passwort") || lower.contains("benutzername") || lower.contains("account is disabled")
                || lower.contains("temporarily disabled");
    }

    private static String formEncode(Map<String, String> params) {
        return params.entrySet().stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    static String htmlUnescape(String text) {
        Matcher matcher = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|amp|quot|apos|lt|gt);").matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String entity = matcher.group(1);
            String replacement = switch (entity) {
                case "amp" -> "&";
                case "quot" -> "\"";
                case "apos" -> "'";
                case "lt" -> "<";
                case "gt" -> ">";
                default -> entity.startsWith("#x") ? String.valueOf((char) Integer.parseInt(entity.substring(2), 16))
                        : String.valueOf((char) Integer.parseInt(entity.substring(1)));
            };
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String abbreviate(@Nullable String text) {
        if (text == null) {
            return "";
        }
        return text.length() > 300 ? text.substring(0, 300) + "..." : text;
    }

    /** Parses "Quota will be replenished in d.hh:mm:ss" (days optional). */
    static @Nullable Duration parseQuotaReplenish(String message) {
        Matcher matcher = Pattern.compile("replenished in (?:(\\d+)\\.)?(\\d{1,2}):(\\d{2}):(\\d{2})").matcher(message);
        if (!matcher.find()) {
            return null;
        }
        long days = matcher.group(1) != null ? Long.parseLong(matcher.group(1)) : 0;
        return Duration.ofDays(days).plusHours(Long.parseLong(matcher.group(2)))
                .plusMinutes(Long.parseLong(matcher.group(3))).plusSeconds(Long.parseLong(matcher.group(4)));
    }

    public static String formatDuration(Duration duration) {
        long days = duration.toDays();
        long hours = duration.toHoursPart();
        long minutes = duration.toMinutesPart();
        return (days > 0 ? days + " d " : "") + hours + " h " + minutes + " min";
    }

    private static String shortUrl(String url) {
        int queryStart = url.indexOf('?');
        String path = queryStart >= 0 ? url.substring(0, queryStart) : url;
        return path.replace(API_HOST, "");
    }
}
