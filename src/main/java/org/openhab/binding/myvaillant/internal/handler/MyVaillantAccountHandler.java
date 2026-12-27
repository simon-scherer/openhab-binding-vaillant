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
package org.openhab.binding.myvaillant.internal.handler;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.myvaillant.internal.api.ControlIdentifier;
import org.openhab.binding.myvaillant.internal.api.JsonUtil;
import org.openhab.binding.myvaillant.internal.api.MyVaillantApi;
import org.openhab.binding.myvaillant.internal.api.MyVaillantApiException;
import org.openhab.binding.myvaillant.internal.api.MyVaillantAuthenticationException;
import org.openhab.binding.myvaillant.internal.api.MyVaillantLoginException;
import org.openhab.binding.myvaillant.internal.api.SystemData;
import org.openhab.binding.myvaillant.internal.config.AccountConfiguration;
import org.openhab.binding.myvaillant.internal.discovery.MyVaillantDiscoveryService;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.thing.Bridge;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.binding.BaseBridgeHandler;
import org.openhab.core.thing.binding.ThingHandlerService;
import org.openhab.core.types.Command;
import org.openhab.core.types.RefreshType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Handler of the {@code account} bridge. It logs in, polls all systems of the account and passes the results to the
 * child things.
 * <p>
 * Vaillant limits the number of API calls per account (shared with the app and other integrations such as Home
 * Assistant). The handler therefore:
 * <ul>
 * <li>reads the system state every {@code refreshInterval} seconds (at least 60),</li>
 * <li>reads homes, connection status, device information and fault codes only every 30 minutes,</li>
 * <li>reads the energy statistics once a day after 01:30 (or every {@code energyRefreshInterval} minutes if set below
 * one day), because the energy endpoint has a very small quota,</li>
 * <li>pauses polling until the quota is replenished when Vaillant reports it as exhausted.</li>
 * </ul>
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantAccountHandler extends BaseBridgeHandler {

    private static final Duration HOMES_REFRESH = Duration.ofMinutes(30);
    private static final Duration SLOW_REFRESH = Duration.ofMinutes(30);
    /** Wait after rejected credentials, so the account is not locked by repeated attempts. */
    private static final Duration AUTH_BACKOFF = Duration.ofMinutes(15);
    private static final Duration LOGIN_BACKOFF = Duration.ofMinutes(5);
    private static final Duration QUOTA_MAX_WAIT = Duration.ofHours(6);
    private static final Duration RATE_LIMIT_BACKOFF = Duration.ofMinutes(10);
    private static final int REFRESH_AFTER_COMMAND_SECONDS = 10;
    private static final Set<String> ENERGY_OPERATION_MODES = Set.of("HEATING", "DOMESTIC_HOT_WATER");
    /** Environmental yield is calculated as heat generated minus electricity consumed, saving API calls. */
    private static final Set<String> ENERGY_TYPES = Set.of("CONSUMED_ELECTRICAL_ENERGY", "HEAT_GENERATED");
    private static final LocalTime DAILY_ENERGY_FETCH = LocalTime.of(1, 30);

    private final Logger logger = LoggerFactory.getLogger(MyVaillantAccountHandler.class);
    private final TimeZoneProvider timeZoneProvider;
    private final Object pollLock = new Object();
    /** Systems with an unsupported controller, logged only once. */
    private final Set<String> skippedSystems = ConcurrentHashMap.newKeySet();
    private final Map<String, SystemData> systems = new ConcurrentHashMap<>();
    private final Map<String, JsonObject> currentSystems = new ConcurrentHashMap<>();
    private final Map<String, List<String>> troubleCodes = new ConcurrentHashMap<>();
    private final Map<String, Boolean> connectionStatuses = new ConcurrentHashMap<>();
    private final Map<String, Map<String, Double>> energy = new ConcurrentHashMap<>();

    private AccountConfiguration config = new AccountConfiguration();
    private final Object jobLock = new Object();
    /** Client of the current session: replaced by initialize(), null after dispose(). */
    private volatile @Nullable MyVaillantApi api;
    private @Nullable ScheduledFuture<?> pollJob;
    private @Nullable ScheduledFuture<?> refreshJob;
    private volatile @Nullable MyVaillantDiscoveryService discoveryService;
    /** Client the polling state below belongs to; the state is only used while holding pollLock. */
    private @Nullable MyVaillantApi stateOwner;
    private List<JsonObject> homes = new ArrayList<>();
    private Instant homesFetched = Instant.EPOCH;
    private Instant slowFetched = Instant.EPOCH;
    private Instant nextEnergyFetch = Instant.EPOCH;
    private Instant pausedUntil = Instant.EPOCH;
    private Instant energyPausedUntil = Instant.EPOCH;

    public MyVaillantAccountHandler(Bridge bridge, TimeZoneProvider timeZoneProvider) {
        super(bridge);
        this.timeZoneProvider = timeZoneProvider;
    }

    @Override
    public void initialize() {
        config = getConfigAs(AccountConfiguration.class);
        if (config.username.isBlank() || config.password.isBlank()) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR,
                    "@text/offline.conf-error.credentials");
            return;
        }
        updateStatus(ThingStatus.UNKNOWN);
        int interval = Math.max(60, config.refreshInterval);
        synchronized (jobLock) {
            api = createApi(config);
            pollJob = scheduler.scheduleWithFixedDelay(this::poll, 0, interval, TimeUnit.SECONDS);
        }
    }

    /** Creates the API client, replaced in tests. */
    MyVaillantApi createApi(AccountConfiguration config) {
        String brand = config.brand.isBlank() ? "vaillant" : config.brand.trim().toLowerCase(Locale.ROOT);
        return new MyVaillantApi(config.username.trim(), config.password, brand,
                config.country.trim().toLowerCase(Locale.ROOT));
    }

    /** False when the thing was disposed or initialized again since the work with this client started. */
    private boolean isCurrent(MyVaillantApi localApi) {
        return localApi.equals(api);
    }

    @Override
    public void dispose() {
        MyVaillantApi localApi;
        synchronized (jobLock) {
            // work that is still running recognizes by this that its results are obsolete
            localApi = api;
            api = null;
            ScheduledFuture<?> job = pollJob;
            if (job != null) {
                job.cancel(true);
            }
            pollJob = null;
            job = refreshJob;
            if (job != null) {
                job.cancel(true);
            }
            refreshJob = null;
        }
        if (localApi != null) {
            localApi.close();
        }
        systems.clear();
        super.dispose();
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        if (command instanceof RefreshType) {
            scheduleRefresh(0);
        }
    }

    @Override
    public Collection<Class<? extends ThingHandlerService>> getServices() {
        return Set.of(MyVaillantDiscoveryService.class);
    }

    public void setDiscoveryService(@Nullable MyVaillantDiscoveryService discoveryService) {
        this.discoveryService = discoveryService;
    }

    public AccountConfiguration getAccountConfiguration() {
        return config;
    }

    public Collection<SystemData> getSystems() {
        return systems.values();
    }

    public @Nullable SystemData getSystem(String systemId) {
        return systems.get(systemId);
    }

    /**
     * Runs an API call (a command of a child thing) in the background and refreshes the data shortly afterwards.
     *
     * @param description text for the log
     */
    public void execute(String description, ApiCall call) {
        MyVaillantApi localApi = api;
        if (localApi == null) {
            return;
        }
        scheduler.execute(() -> {
            if (!isCurrent(localApi)) {
                return;
            }
            try {
                call.run(localApi);
                logger.debug("myVAILLANT command executed: {}", description);
            } catch (MyVaillantApiException e) {
                if (e.getStatusCode() >= 400 && !e.isRateLimited() && isCurrent(localApi)) {
                    // Vaillant rejected the command itself, the user has to know that it had no effect
                    logger.warn("myVAILLANT command '{}' failed: {}", description, e.getMessage());
                } else {
                    logger.debug("myVAILLANT command '{}' failed: {}", description, e.getMessage());
                }
            }
            if (isCurrent(localApi)) {
                scheduleRefresh(REFRESH_AFTER_COMMAND_SECONDS);
            }
        });
    }

    /** Schedules an extra poll; a pending one is replaced. */
    public void scheduleRefresh(int delaySeconds) {
        synchronized (jobLock) {
            if (api == null) {
                return;
            }
            ScheduledFuture<?> job = refreshJob;
            if (job != null) {
                job.cancel(false);
            }
            refreshJob = scheduler.schedule(this::poll, delaySeconds, TimeUnit.SECONDS);
        }
    }

    /** Forgets everything read with an earlier configuration. Called while holding pollLock. */
    private void resetState(MyVaillantApi localApi) {
        stateOwner = localApi;
        homes = new ArrayList<>();
        homesFetched = Instant.EPOCH;
        slowFetched = Instant.EPOCH;
        nextEnergyFetch = Instant.EPOCH;
        pausedUntil = Instant.EPOCH;
        energyPausedUntil = Instant.EPOCH;
        skippedSystems.clear();
        retainSystems(Set.of());
    }

    /** Drops the data of all other systems, e.g. of those removed from the account. */
    private void retainSystems(Set<String> systemIds) {
        systems.keySet().retainAll(systemIds);
        currentSystems.keySet().retainAll(systemIds);
        troubleCodes.keySet().retainAll(systemIds);
        connectionStatuses.keySet().retainAll(systemIds);
        energy.keySet().retainAll(systemIds);
    }

    void poll() {
        synchronized (pollLock) {
            MyVaillantApi localApi = api;
            if (localApi == null) {
                return;
            }
            if (!localApi.equals(stateOwner)) {
                resetState(localApi);
            }
            if (Instant.now().isBefore(pausedUntil)) {
                logger.debug("Polling paused until {}", pausedUntil);
                return;
            }
            try {
                pollSystems(localApi);
                if (!isCurrent(localApi)) {
                    return;
                }
                if (Instant.now().isBefore(energyPausedUntil)) {
                    updateStatus(ThingStatus.ONLINE, ThingStatusDetail.NONE, "Energy statistics paused until "
                            + formatLocal(energyPausedUntil) + " (Vaillant API quota exhausted)");
                } else {
                    updateStatus(ThingStatus.ONLINE);
                }
                distribute();
            } catch (MyVaillantApiException e) {
                if (isCurrent(localApi)) {
                    handlePollError(e);
                } else {
                    logger.debug("Ignoring the result of an obsolete poll: {}", e.getMessage());
                }
            } catch (RuntimeException e) {
                if (!isCurrent(localApi)) {
                    logger.debug("Ignoring the error of an obsolete poll", e);
                    return;
                }
                logger.warn("Unexpected error while polling myVAILLANT", e);
                updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR, e.getMessage());
            }
        }
    }

    /** Shows the error as thing status and pauses polling where another attempt would not help yet. */
    private void handlePollError(MyVaillantApiException e) {
        logger.debug("Polling myVAILLANT failed: {}", e.getMessage());
        if (e instanceof MyVaillantAuthenticationException) {
            pausedUntil = Instant.now().plus(AUTH_BACKOFF);
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR, e.getMessage());
            return;
        }
        String message = e.getMessage();
        if (e instanceof MyVaillantLoginException) {
            pausedUntil = Instant.now().plus(LOGIN_BACKOFF);
        } else if (e.isQuotaExceeded()) {
            Duration wait = e.getQuotaReplenishedIn();
            if (wait == null || wait.compareTo(QUOTA_MAX_WAIT) > 0) {
                wait = QUOTA_MAX_WAIT;
            }
            pausedUntil = Instant.now().plus(wait).plusSeconds(60);
            message = "Vaillant API quota exhausted, next request " + formatLocal(pausedUntil)
                    + ". Other apps using the same account (e.g. Home Assistant) share the quota.";
        } else if (e.isRateLimited()) {
            pausedUntil = Instant.now().plus(RATE_LIMIT_BACKOFF);
        }
        updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.COMMUNICATION_ERROR, message);
    }

    private void pollSystems(MyVaillantApi api) throws MyVaillantApiException {
        Instant now = Instant.now();
        if (homes.isEmpty() || now.isAfter(homesFetched.plus(HOMES_REFRESH))) {
            homes = parseHomes(api.getHomes());
            homesFetched = now;
            logger.debug("Found {} myVAILLANT system(s)", homes.size());
        }

        boolean slowDue = now.isAfter(slowFetched.plus(SLOW_REFRESH));
        boolean energyDue = config.energyRefreshInterval > 0 && now.isAfter(energyPausedUntil)
                && !now.isBefore(nextEnergyFetch);

        Set<String> systemIds = new HashSet<>();
        for (JsonObject home : homes) {
            String systemId = JsonUtil.str(home, "systemId");
            if (systemId == null) {
                continue;
            }
            systemIds.add(systemId);
            ControlIdentifier controlIdentifier = api.getControlIdentifier(systemId);
            if (controlIdentifier == ControlIdentifier.SCF) {
                // like myPyllant 0.9.19: scf/iQconnect systems have no aggregate system endpoint
                if (skippedSystems.add(systemId)) {
                    logger.info("myVAILLANT system {} uses a controller that is not supported ({}), skipping",
                            systemId, controlIdentifier.name().toLowerCase(Locale.ROOT));
                }
                continue;
            }
            boolean readOnly = controlIdentifier == ControlIdentifier.UNSUPPORTED;

            JsonElement system;
            if (readOnly) {
                // like myPyllant 0.9.21: systems without a supported controller (e.g. boiler only) still provide
                // device and energy data from the controller-independent EMF endpoint
                if (!hasReadOnlyDevices(api, systemId)) {
                    continue;
                }
                system = new JsonObject();
            } else {
                system = api.getSystem(systemId, controlIdentifier);
                if (!system.isJsonObject()) {
                    throw new MyVaillantApiException("Unexpected system response for " + systemId);
                }
            }

            Boolean connectionStatus = connectionStatuses.get(systemId);
            if (slowDue || !connectionStatuses.containsKey(systemId)) {
                try {
                    connectionStatus = api.getConnectionStatus(systemId);
                    if (connectionStatus != null) {
                        connectionStatuses.put(systemId, connectionStatus);
                    }
                } catch (MyVaillantApiException e) {
                    rethrowIfQuota(e);
                    logger.debug("Could not get connection status: {}", e.getMessage());
                }
            }

            // The connection-status endpoint sometimes reports false while the app shows the gateway online, so
            // the onlineState of the homes list counts as well.
            String onlineState = JsonUtil.str(home, "onlineState");
            Boolean online = connectionStatus;
            if (onlineState != null) {
                boolean stateOnline = "ONLINE".equalsIgnoreCase(onlineState);
                online = stateOnline || Boolean.TRUE.equals(connectionStatus);
            }
            logger.debug("Online status of {}: connection-status={}, onlineState={} -> {}", systemId,
                    connectionStatus, onlineState, online);

            if (slowDue || !currentSystems.containsKey(systemId)) {
                try {
                    JsonElement currentSystem = api.getCurrentSystem(systemId);
                    if (currentSystem.isJsonObject()) {
                        currentSystems.put(systemId, currentSystem.getAsJsonObject());
                    }
                } catch (MyVaillantApiException e) {
                    rethrowIfQuota(e);
                    logger.debug("Could not get device information: {}", e.getMessage());
                }
                try {
                    troubleCodes.put(systemId, parseTroubleCodes(api.getDiagnosticTroubleCodes(systemId)));
                } catch (MyVaillantApiException e) {
                    rethrowIfQuota(e);
                    logger.debug("Could not get trouble codes: {}", e.getMessage());
                }
            }

            JsonObject currentSystem = currentSystems.get(systemId);
            if (energyDue && currentSystem == null) {
                logger.debug("No device information for {}, energy values not available", systemId);
            }
            if (energyDue && currentSystem != null) {
                try {
                    energy.put(systemId, fetchEnergy(api, systemId, currentSystem));
                    nextEnergyFetch = nextEnergyFetch(now);
                } catch (MyVaillantApiException e) {
                    if (e.isQuotaExceeded()) {
                        // only the energy statistics pause, the rest keeps working
                        Duration wait = e.getQuotaReplenishedIn();
                        energyPausedUntil = now.plus(wait != null ? wait : QUOTA_MAX_WAIT).plusSeconds(60);
                        logger.debug("Energy statistics paused until {}: {}", formatLocal(energyPausedUntil),
                                e.getMessage());
                    } else {
                        logger.debug("Could not get energy data: {}", e.getMessage());
                        if (e.isRateLimited()) {
                            throw e;
                        }
                    }
                }
            }

            systems.put(systemId,
                    new SystemData(systemId, home, controlIdentifier, system.getAsJsonObject(), currentSystem, online,
                            troubleCodes.getOrDefault(systemId, List.of()), energy.getOrDefault(systemId, Map.of())));
        }

        retainSystems(systemIds);
        if (slowDue) {
            slowFetched = now;
        }
        if (energyDue && !nextEnergyFetch.isAfter(now)) {
            nextEnergyFetch = nextEnergyFetch(now);
        }
    }

    /**
     * Checks whether a system without a supported controller has devices. The device information is fetched (and
     * cached) here, the result is logged only once per system.
     */
    private boolean hasReadOnlyDevices(MyVaillantApi api, String systemId) throws MyVaillantApiException {
        JsonObject currentSystem = currentSystems.get(systemId);
        if (currentSystem == null) {
            try {
                JsonElement response = api.getCurrentSystem(systemId);
                if (response.isJsonObject()) {
                    currentSystem = response.getAsJsonObject();
                    currentSystems.put(systemId, currentSystem);
                }
            } catch (MyVaillantApiException e) {
                rethrowIfQuota(e);
                int status = e.getStatusCode();
                if (status != 400 && status != 403 && status != 404) {
                    throw e;
                }
                logger.debug("No device data for system {} without controller: {}", systemId, e.getMessage());
            }
        }
        boolean hasDevices = currentSystem != null && !new SystemData(systemId, new JsonObject(),
                ControlIdentifier.UNSUPPORTED, new JsonObject(), currentSystem, null, List.of(), Map.of()).getDevices()
                .isEmpty();
        if (skippedSystems.add(systemId)) {
            if (hasDevices) {
                logger.info("myVAILLANT system {} has no supported controller, only device and energy data is "
                        + "available", systemId);
            } else {
                logger.info("myVAILLANT system {} has no supported controller and no device data, skipping", systemId);
            }
        }
        return hasDevices;
    }

    /** Next energy fetch: daily at 01:30 local time, or after the configured interval (at least 60 minutes). */
    private Instant nextEnergyFetch(Instant now) {
        if (config.energyRefreshInterval < 1440) {
            return now.plus(Duration.ofMinutes(Math.max(60, config.energyRefreshInterval)));
        }
        ZoneId zone = timeZoneProvider.getTimeZone();
        ZonedDateTime next = LocalDate.now(zone).atTime(DAILY_ENERGY_FETCH).atZone(zone);
        if (!next.toInstant().isAfter(now)) {
            next = next.plusDays(1);
        }
        return next.toInstant();
    }

    private static void rethrowIfQuota(MyVaillantApiException e) throws MyVaillantApiException {
        if (e.isRateLimited()) {
            throw e;
        }
    }

    private String formatLocal(Instant instant) {
        return DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").format(instant.atZone(timeZoneProvider.getTimeZone()));
    }

    private static List<JsonObject> parseHomes(JsonElement response) throws MyVaillantApiException {
        if (!response.isJsonArray()) {
            throw new MyVaillantApiException("Unexpected response for the list of systems");
        }
        List<JsonObject> result = new ArrayList<>();
        for (JsonElement element : response.getAsJsonArray()) {
            if (element.isJsonObject()) {
                String systemId = JsonUtil.str(element.getAsJsonObject(), "systemId");
                if (systemId != null && !systemId.isBlank()) {
                    result.add(element.getAsJsonObject());
                }
            }
        }
        return result;
    }

    /** Formats the active fault codes as "code: description". */
    private static List<String> parseTroubleCodes(JsonElement response) {
        List<String> result = new ArrayList<>();
        if (!response.isJsonArray()) {
            return result;
        }
        for (JsonElement device : response.getAsJsonArray()) {
            if (!device.isJsonObject()) {
                continue;
            }
            JsonElement codes = device.getAsJsonObject().get("codes");
            if (codes == null || !codes.isJsonArray()) {
                continue;
            }
            for (JsonElement entry : codes.getAsJsonArray()) {
                if (entry.isJsonObject()) {
                    JsonObject codeObject = entry.getAsJsonObject();
                    String code = JsonUtil.str(codeObject, "code");
                    String description = JsonUtil.str(codeObject, "description");
                    if (code == null && description == null) {
                        result.add(codeObject.toString());
                    } else {
                        result.add((code != null ? code : "") + (code != null && description != null ? ": " : "")
                                + (description != null ? description : ""));
                    }
                } else if (entry.isJsonPrimitive()) {
                    result.add(entry.getAsString());
                }
            }
        }
        return result;
    }

    /**
     * Reads yesterday's and today's energy values of all devices with one request per device, operation mode and
     * energy type (daily buckets from yesterday 00:00 to tomorrow 00:00).
     *
     * @return values in Wh; keys like HEATING_CONSUMED_ELECTRICAL_ENERGY for today, with prefix Y_ for yesterday
     */
    private Map<String, Double> fetchEnergy(MyVaillantApi api, String systemId, JsonObject currentSystem)
            throws MyVaillantApiException {
        ZoneId zone = timeZoneProvider.getTimeZone();
        ZonedDateTime today = LocalDate.now(zone).atStartOfDay(zone);
        ZonedDateTime yesterday = LocalDate.now(zone).minusDays(1).atStartOfDay(zone);
        ZonedDateTime tomorrow = LocalDate.now(zone).plusDays(1).atStartOfDay(zone);
        Map<String, Double> result = new HashMap<>();
        SystemData devicesOnly = new SystemData(systemId, new JsonObject(), ControlIdentifier.TLI, new JsonObject(),
                currentSystem, null, List.of(), Map.of());
        List<JsonObject> devices = devicesOnly.getDevices();
        int ok = 0;
        int failed = 0;
        MyVaillantApiException lastError = null;

        for (JsonObject device : devices) {
            String deviceUuid = JsonUtil.str(device, "deviceUuid");
            if (deviceUuid == null) {
                continue;
            }
            String deviceName = JsonUtil.str(device, "productName");
            if (deviceName == null) {
                deviceName = JsonUtil.str(device, "deviceType");
            }
            for (JsonObject data : JsonUtil.objList(device, "data")) {
                String operationMode = JsonUtil.str(data, "operationMode");
                String valueType = JsonUtil.str(data, "valueType");
                if (operationMode == null || valueType == null || !ENERGY_OPERATION_MODES.contains(operationMode)
                        || !ENERGY_TYPES.contains(valueType)) {
                    continue;
                }
                String key = operationMode + "_" + valueType;
                try {
                    JsonElement buckets = api.getEnergyBuckets(systemId, deviceUuid, operationMode, valueType,
                            yesterday, tomorrow, "DAY");
                    @Nullable
                    Double[] values = splitBuckets(buckets, today.toInstant());
                    logger.debug("Energy {} / {}: yesterday {} Wh, today {} Wh (data until {})", deviceName, key,
                            values[0], values[1], JsonUtil.str(data, "to"));
                    addValue(result, "Y_" + key, values[0]);
                    addValue(result, key, values[1]);
                    ok++;
                } catch (MyVaillantApiException e) {
                    if (e.isRateLimited()) {
                        throw e;
                    }
                    logger.debug("Energy {} / {} failed: {}", deviceName, key, e.getMessage());
                    failed++;
                    lastError = e;
                }
            }
        }

        // environmental yield = heat generated - electricity consumed
        for (String prefix : new String[] { "", "Y_" }) {
            for (String mode : ENERGY_OPERATION_MODES) {
                Double generated = result.get(prefix + mode + "_HEAT_GENERATED");
                Double consumed = result.get(prefix + mode + "_CONSUMED_ELECTRICAL_ENERGY");
                if (generated != null && consumed != null) {
                    result.put(prefix + mode + "_EARNED_ENVIRONMENT_ENERGY", Math.max(0.0, generated - consumed));
                }
            }
        }

        logger.debug("Energy for {}: {} devices, {} series ok, {} failed: {}", systemId, devices.size(), ok, failed,
                result);
        if (ok == 0 && lastError != null) {
            throw lastError;
        }
        return result;
    }

    private static void addValue(Map<String, Double> values, String key, @Nullable Double value) {
        if (value != null) {
            values.merge(key, value, Double::sum);
        }
    }

    /**
     * Sums the daily buckets into yesterday [0] and today [1], null if there is no value for that day. A tolerance of
     * one hour covers buckets whose start is reported in a different offset around daylight saving changes.
     */
    static @Nullable Double[] splitBuckets(JsonElement response, Instant startOfToday) {
        @Nullable
        Double[] result = new @Nullable Double[2];
        if (!response.isJsonObject()) {
            return result;
        }
        for (JsonObject bucket : JsonUtil.objList(response.getAsJsonObject(), "data")) {
            Double value = JsonUtil.num(bucket, "value");
            Instant start = JsonUtil.instant(bucket, "startDate");
            if (value != null && start != null) {
                int day = start.isBefore(startOfToday.minusSeconds(3600)) ? 0 : 1;
                Double sum = result[day];
                result[day] = sum == null ? value : sum + value;
            }
        }
        return result;
    }

    /** Passes the new data to the system bridges (which pass it on to their things) and the discovery service. */
    private void distribute() {
        for (Thing thing : getThing().getThings()) {
            if (thing.getHandler() instanceof MyVaillantSystemHandler handler) {
                handler.updateFromSystem(systems.get(handler.getSystemId()));
            }
        }
        MyVaillantDiscoveryService discovery = discoveryService;
        if (discovery != null) {
            discovery.publish(systems.values());
        }
    }

    /** An API call that may throw. */
    @FunctionalInterface
    public interface ApiCall {
        void run(MyVaillantApi api) throws MyVaillantApiException;
    }
}
