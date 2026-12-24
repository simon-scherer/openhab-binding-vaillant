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

import static org.openhab.binding.myvaillant.internal.MyVaillantBindingConstants.*;
import static org.openhab.binding.myvaillant.internal.handler.StateUtil.*;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.myvaillant.internal.api.ControlIdentifier;
import org.openhab.binding.myvaillant.internal.api.JsonUtil;
import org.openhab.binding.myvaillant.internal.api.SystemData;
import org.openhab.binding.myvaillant.internal.config.SystemConfiguration;
import org.openhab.core.library.types.DecimalType;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.library.unit.Units;
import org.openhab.core.thing.Bridge;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.binding.BaseBridgeHandler;
import org.openhab.core.types.Command;
import org.openhab.core.types.RefreshType;
import org.openhab.core.types.State;
import org.openhab.core.types.UnDefType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonObject;

/**
 * Handler of the {@code system} bridge: outdoor temperature, water pressure, away mode, fault codes and energy
 * statistics (today and yesterday). It receives the data of its system from the account after every poll and passes
 * it on to its zones, circuits and hot water cylinders.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantSystemHandler extends BaseBridgeHandler {

    private final Logger logger = LoggerFactory.getLogger(MyVaillantSystemHandler.class);
    private SystemConfiguration config = new SystemConfiguration();
    private @Nullable SystemData systemData;
    private boolean propertiesSet = false;

    public MyVaillantSystemHandler(Bridge bridge) {
        super(bridge);
    }

    @Override
    public void initialize() {
        config = getConfigAs(SystemConfiguration.class);
        propertiesSet = false;
        systemData = null;
        if (config.systemId.isBlank()) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR,
                    "@text/offline.conf-error.system-id");
            return;
        }
        refreshFromAccount();
    }

    @Override
    public void bridgeStatusChanged(ThingStatusInfo bridgeStatusInfo) {
        if (bridgeStatusInfo.getStatus() == ThingStatus.ONLINE) {
            refreshFromAccount();
        } else {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.BRIDGE_OFFLINE);
        }
    }

    private void refreshFromAccount() {
        MyVaillantAccountHandler account = getAccount();
        Bridge bridge = getBridge();
        if (account == null || bridge == null) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.BRIDGE_UNINITIALIZED);
            return;
        }
        if (bridge.getStatus() != ThingStatus.ONLINE) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.BRIDGE_OFFLINE);
            return;
        }
        SystemData system = account.getSystem(config.systemId);
        if (system == null) {
            // no data yet: ask the account for a poll soon
            updateStatus(ThingStatus.UNKNOWN);
            account.scheduleRefresh(1);
        } else {
            updateFromSystem(system);
        }
    }

    public String getSystemId() {
        return config.systemId;
    }

    /** Data of the last poll, null before the first one. */
    public @Nullable SystemData getSystemData() {
        return systemData;
    }

    public @Nullable MyVaillantAccountHandler getAccount() {
        Bridge bridge = getBridge();
        if (bridge == null) {
            return null;
        }
        return bridge.getHandler() instanceof MyVaillantAccountHandler handler ? handler : null;
    }

    /** Called by the account handler after every poll. */
    public void updateFromSystem(@Nullable SystemData system) {
        systemData = system;
        if (system == null) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.GONE, "@text/offline.gone.system");
        } else {
            if (getThing().getStatus() != ThingStatus.ONLINE) {
                updateStatus(ThingStatus.ONLINE);
            }
            updateChannels(system, system.system);
        }
        for (Thing thing : getThing().getThings()) {
            if (thing.getHandler() instanceof MyVaillantBaseChildHandler handler) {
                handler.updateFromSystem(system);
            }
        }
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        SystemData system = systemData;
        if (command instanceof RefreshType) {
            if (system != null) {
                updateChannels(system, system.system);
            }
            return;
        }
        MyVaillantAccountHandler account = getAccount();
        if (system == null || account == null) {
            logger.debug("Ignoring command {} for {}, no data available yet", command, channelUID);
            return;
        }
        handleWriteCommand(account, system, system.system, channelUID.getIdWithoutGroup(), command);
    }

    private void updateChannels(SystemData system, JsonObject json) {
        if (!propertiesSet) {
            updateSystemProperties(system, json);
        }

        updateState(CHANNEL_ONLINE, onOff(system.connected));
        updateState(CHANNEL_OUTDOOR_TEMPERATURE, temperature(JsonUtil.num(json, "outdoorTemperature")));
        updateState(CHANNEL_OUTDOOR_TEMPERATURE_AVG, temperature(JsonUtil.num(json, "outdoorTemperatureAverage24h")));
        updateState(CHANNEL_WATER_PRESSURE, quantity(JsonUtil.num(json, "systemWaterPressure"), Units.BAR));
        updateState(CHANNEL_SYSTEM_FLOW_TEMPERATURE, temperature(JsonUtil.num(json, "systemFlowTemperature")));
        updateState(CHANNEL_ENERGY_MANAGER_STATE, string(JsonUtil.str(json, "energyManagerState")));

        // The away mode is reported per zone as special function HOLIDAY
        boolean away = false;
        Instant awayEnd = null;
        for (JsonObject zone : system.zones) {
            if ("HOLIDAY".equals(JsonUtil.str(zone, "currentSpecialFunction"))) {
                away = true;
                awayEnd = JsonUtil.instant(JsonUtil.obj(zone, "general"), "holidayEndDateTime");
                break;
            }
        }
        updateState(CHANNEL_HOLIDAY, OnOffType.from(away));
        updateState(CHANNEL_HOLIDAY_END, away ? dateTime(awayEnd) : UnDefType.UNDEF);

        updateState(CHANNEL_HAS_TROUBLE_CODES, OnOffType.from(!system.troubleCodes.isEmpty()));
        updateState(CHANNEL_TROUBLE_CODES, new StringType(String.join("; ", system.troubleCodes)));

        // Energy today (values from the API are in Wh)
        Map<String, Double> energy = system.energyToday;
        updateState(CHANNEL_ENERGY_CONSUMED_HEATING, energy(energy, "HEATING_CONSUMED_ELECTRICAL_ENERGY"));
        updateState(CHANNEL_ENERGY_CONSUMED_DHW, energy(energy, "DOMESTIC_HOT_WATER_CONSUMED_ELECTRICAL_ENERGY"));
        updateState(CHANNEL_ENERGY_ENVIRONMENT_HEATING, energy(energy, "HEATING_EARNED_ENVIRONMENT_ENERGY"));
        updateState(CHANNEL_ENERGY_ENVIRONMENT_DHW, energy(energy, "DOMESTIC_HOT_WATER_EARNED_ENVIRONMENT_ENERGY"));
        updateState(CHANNEL_ENERGY_GENERATED_HEATING, energy(energy, "HEATING_HEAT_GENERATED"));
        updateState(CHANNEL_ENERGY_GENERATED_DHW, energy(energy, "DOMESTIC_HOT_WATER_HEAT_GENERATED"));
        double consumedToday = energy.getOrDefault("HEATING_CONSUMED_ELECTRICAL_ENERGY", 0.0)
                + energy.getOrDefault("DOMESTIC_HOT_WATER_CONSUMED_ELECTRICAL_ENERGY", 0.0);
        double generatedToday = energy.getOrDefault("HEATING_HEAT_GENERATED", 0.0)
                + energy.getOrDefault("DOMESTIC_HOT_WATER_HEAT_GENERATED", 0.0);
        updateState(CHANNEL_COP_TODAY, cop(generatedToday, consumedToday));

        // Energy yesterday (complete day, keys with prefix Y_)
        updateState(CHANNEL_ENERGY_CONSUMED_YESTERDAY, energySum(energy, "Y_HEATING_CONSUMED_ELECTRICAL_ENERGY",
                "Y_DOMESTIC_HOT_WATER_CONSUMED_ELECTRICAL_ENERGY"));
        updateState(CHANNEL_ENERGY_GENERATED_YESTERDAY,
                energySum(energy, "Y_HEATING_HEAT_GENERATED", "Y_DOMESTIC_HOT_WATER_HEAT_GENERATED"));
        updateState(CHANNEL_ENERGY_ENVIRONMENT_YESTERDAY, energySum(energy, "Y_HEATING_EARNED_ENVIRONMENT_ENERGY",
                "Y_DOMESTIC_HOT_WATER_EARNED_ENVIRONMENT_ENERGY"));
        double consumedYesterday = energy.getOrDefault("Y_HEATING_CONSUMED_ELECTRICAL_ENERGY", 0.0)
                + energy.getOrDefault("Y_DOMESTIC_HOT_WATER_CONSUMED_ELECTRICAL_ENERGY", 0.0);
        double generatedYesterday = energy.getOrDefault("Y_HEATING_HEAT_GENERATED", 0.0)
                + energy.getOrDefault("Y_DOMESTIC_HOT_WATER_HEAT_GENERATED", 0.0);
        updateState(CHANNEL_COP_YESTERDAY, cop(generatedYesterday, consumedYesterday));
    }

    /** Coefficient of performance (heat generated / electricity consumed), rounded to two decimals. */
    private static State cop(double generated, double consumed) {
        return consumed > 0 && generated > 0 ? new DecimalType(Math.round(generated / consumed * 100.0) / 100.0)
                : UnDefType.UNDEF;
    }

    private static State energySum(Map<String, Double> energy, String... keys) {
        Double sum = null;
        for (String key : keys) {
            Double value = energy.get(key);
            if (value != null) {
                sum = (sum == null ? 0.0 : sum) + value;
            }
        }
        return sum == null ? UnDefType.UNDEF : quantity(sum / 1000.0, Units.KILOWATT_HOUR);
    }

    private static State energy(Map<String, Double> energy, String key) {
        Double value = energy.get(key);
        return value == null ? UnDefType.UNDEF : quantity(value / 1000.0, Units.KILOWATT_HOUR);
    }

    private void updateSystemProperties(SystemData system, JsonObject json) {
        Map<String, String> properties = new HashMap<>(editProperties());
        putIfNotNull(properties, PROPERTY_CONTROL_IDENTIFIER, system.controlIdentifier.name().toLowerCase());
        putIfNotNull(properties, PROPERTY_CONTROLLER_TYPE, JsonUtil.str(json, "controllerType"));
        putIfNotNull(properties, PROPERTY_GATEWAY, system.getGatewayName());
        putIfNotNull(properties, Thing.PROPERTY_FIRMWARE_VERSION, system.getFirmwareVersion());
        putIfNotNull(properties, PROPERTY_HEAT_GENERATOR, system.getPrimaryHeatGeneratorName());
        putIfNotNull(properties, PROPERTY_SYSTEM_TYPE, JsonUtil.str(system.currentSystem, "systemType"));
        updateProperties(properties);
        // the device details come with the EMF data; try again until they are there
        propertiesSet = system.currentSystem != null;
    }

    private static void putIfNotNull(Map<String, String> map, String key, @Nullable String value) {
        if (value != null) {
            map.put(key, value);
        }
    }

    private void handleWriteCommand(MyVaillantAccountHandler account, SystemData system, JsonObject json,
            String channelId, Command command) {
        if (CHANNEL_HOLIDAY.equals(channelId) && command instanceof OnOffType onOff) {
            if (system.controlIdentifier == ControlIdentifier.UNSUPPORTED) {
                logger.info("Away mode is not available for system {} without a supported controller",
                        system.systemId);
                updateChannels(system, json);
                return;
            }
            String systemId = system.systemId;
            if (onOff == OnOffType.ON) {
                Instant start = Instant.now();
                Instant end = start
                        .plus(Duration.ofDays(Math.max(1, account.getAccountConfiguration().holidayDurationInDays)));
                double setpoint = account.getAccountConfiguration().holidaySetpoint;
                account.execute("away mode on", api -> api.setAwayMode(systemId, start, end, setpoint));
            } else {
                account.execute("away mode off", api -> api.cancelAwayMode(systemId));
            }
        }
    }
}
