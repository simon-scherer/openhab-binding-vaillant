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

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.myvaillant.internal.api.ControlIdentifier;
import org.openhab.binding.myvaillant.internal.api.JsonUtil;
import org.openhab.binding.myvaillant.internal.api.SystemData;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.library.unit.Units;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.types.Command;
import org.openhab.core.types.UnDefType;

import com.google.gson.JsonObject;

/**
 * Handler of the {@code zone} thing: room temperature, operating mode, setpoints and quick veto.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantZoneHandler extends MyVaillantBaseChildHandler {

    private static final double DEFAULT_QUICK_VETO_HOURS = 3.0;

    private final ModeOptions modeOptions;
    private boolean optionsSet = false;

    public MyVaillantZoneHandler(Thing thing, ModeOptions modeOptions) {
        super(thing);
        this.modeOptions = modeOptions;
    }

    @Override
    protected @Nullable JsonObject findObject(SystemData system) {
        return system.zone(config.index);
    }

    @Override
    protected void updateChannels(SystemData system, JsonObject zone) {
        if (!optionsSet) {
            modeOptions.apply(new ChannelUID(getThing().getUID(), CHANNEL_HEATING_MODE), system.controlIdentifier,
                    ModeOptions.Kind.ZONE_HEATING);
            modeOptions.apply(new ChannelUID(getThing().getUID(), CHANNEL_COOLING_MODE), system.controlIdentifier,
                    ModeOptions.Kind.ZONE_COOLING);
            optionsSet = true;
        }

        JsonObject heating = JsonUtil.obj(zone, "heating");
        JsonObject cooling = JsonUtil.obj(zone, "cooling");
        String specialFunction = JsonUtil.str(zone, "currentSpecialFunction");
        boolean quickVeto = "QUICK_VETO".equals(specialFunction);

        updateState(CHANNEL_CURRENT_TEMPERATURE, temperature(JsonUtil.num(zone, "currentRoomTemperature")));
        updateState(CHANNEL_CURRENT_HUMIDITY, quantity(JsonUtil.num(zone, "currentRoomHumidity"), Units.PERCENT));
        Double desired = JsonUtil.num(zone, "desiredRoomTemperatureSetpointHeating");
        if (desired == null) {
            desired = JsonUtil.num(zone, "desiredRoomTemperatureSetpoint");
        }
        updateState(CHANNEL_DESIRED_TEMPERATURE, temperature(desired));
        updateState(CHANNEL_HEATING_STATE, string(JsonUtil.str(zone, "heatingState")));
        updateState(CHANNEL_SPECIAL_FUNCTION, string(specialFunction));
        updateState(CHANNEL_HEATING_MODE, string(JsonUtil.str(heating, "operationModeHeating")));
        updateState(CHANNEL_MANUAL_SETPOINT, temperature(manualSetpoint(system, heating)));
        updateState(CHANNEL_SET_BACK_TEMPERATURE, temperature(JsonUtil.num(heating, "setBackTemperature")));
        updateState(CHANNEL_QUICK_VETO, OnOffType.from(quickVeto));
        updateState(CHANNEL_QUICK_VETO_TEMPERATURE,
                quickVeto ? temperature(JsonUtil.num(zone, "desiredRoomTemperatureSetpoint")) : temperature(desired));
        updateState(CHANNEL_QUICK_VETO_END,
                quickVeto ? dateTime(JsonUtil.instant(zone, "quickVetoEndDateTime")) : UnDefType.UNDEF);
        updateState(CHANNEL_COOLING_MODE,
                cooling == null ? UnDefType.UNDEF : string(JsonUtil.str(cooling, "operationModeCooling")));
    }

    /** Setpoint of the manual mode, the VRC700 calls it "day temperature". */
    private static @Nullable Double manualSetpoint(SystemData system, @Nullable JsonObject heating) {
        return JsonUtil.num(heating, system.controlIdentifier == ControlIdentifier.VRC700 ? "dayTemperatureHeating"
                : "manualModeSetpointHeating");
    }

    @Override
    protected void handleWriteCommand(MyVaillantAccountHandler account, SystemData system, JsonObject zone,
            String channelId, Command command) {
        String systemId = system.systemId;
        int index = config.index;
        double configured = account.getAccountConfiguration().quickVetoDurationInHours;
        double duration = configured > 0 ? configured : DEFAULT_QUICK_VETO_HOURS;
        boolean quickVetoActive = "QUICK_VETO".equals(JsonUtil.str(zone, "currentSpecialFunction"));

        switch (channelId) {
            case CHANNEL_HEATING_MODE:
                if (command instanceof StringType mode) {
                    account.execute("heating mode " + mode,
                            api -> api.setZoneHeatingMode(systemId, index, mode.toString()));
                }
                break;
            case CHANNEL_COOLING_MODE:
                if (command instanceof StringType mode) {
                    account.execute("cooling mode " + mode,
                            api -> api.setZoneCoolingMode(systemId, index, mode.toString()));
                }
                break;
            case CHANNEL_MANUAL_SETPOINT:
                Double manual = toCelsius(command);
                if (manual != null) {
                    account.execute("manual setpoint " + manual,
                            api -> api.setManualModeSetpoint(systemId, index, manual));
                }
                break;
            case CHANNEL_SET_BACK_TEMPERATURE:
                Double setBack = toCelsius(command);
                if (setBack != null) {
                    account.execute("set back temperature " + setBack,
                            api -> api.setSetBackTemperature(systemId, index, setBack));
                }
                break;
            case CHANNEL_QUICK_VETO_TEMPERATURE:
                // starts a quick veto, or changes the temperature of the running one
                Double vetoTemperature = toCelsius(command);
                if (vetoTemperature != null) {
                    account.execute("quick veto " + vetoTemperature,
                            api -> api.setQuickVeto(systemId, index, vetoTemperature, duration, quickVetoActive));
                }
                break;
            case CHANNEL_QUICK_VETO:
                if (command == OnOffType.OFF) {
                    account.execute("cancel quick veto", api -> api.cancelQuickVeto(systemId, index));
                } else if (command == OnOffType.ON && !quickVetoActive) {
                    // start a quick veto with the current target temperature
                    Double target = JsonUtil.num(zone, "desiredRoomTemperatureSetpointHeating");
                    if (target == null || target <= 0) {
                        target = manualSetpoint(system, JsonUtil.obj(zone, "heating"));
                    }
                    if (target != null && target > 0) {
                        double temperature = target;
                        account.execute("quick veto " + temperature,
                                api -> api.setQuickVeto(systemId, index, temperature, duration, false));
                    }
                }
                break;
            default:
                break;
        }
    }
}
