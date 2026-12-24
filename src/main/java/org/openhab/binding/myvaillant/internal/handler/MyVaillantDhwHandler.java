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
import org.openhab.binding.myvaillant.internal.api.JsonUtil;
import org.openhab.binding.myvaillant.internal.api.SystemData;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.types.Command;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonObject;

/**
 * Handler of the {@code dhw} thing (domestic hot water cylinder): temperature, setpoint, operating mode and boost.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantDhwHandler extends MyVaillantBaseChildHandler {

    private final Logger logger = LoggerFactory.getLogger(MyVaillantDhwHandler.class);
    private final ModeOptions modeOptions;
    private boolean optionsSet = false;

    public MyVaillantDhwHandler(Thing thing, ModeOptions modeOptions) {
        super(thing);
        this.modeOptions = modeOptions;
    }

    @Override
    protected @Nullable JsonObject findObject(SystemData system) {
        return system.dhw(config.index);
    }

    @Override
    protected void updateChannels(SystemData system, JsonObject dhw) {
        if (!optionsSet) {
            modeOptions.apply(new ChannelUID(getThing().getUID(), CHANNEL_DHW_MODE), system.controlIdentifier,
                    ModeOptions.Kind.DHW);
            optionsSet = true;
        }

        String specialFunction = JsonUtil.str(dhw, "currentSpecialFunction");
        updateState(CHANNEL_DHW_TEMPERATURE, temperature(JsonUtil.num(dhw, "currentDhwTemperature")));
        updateState(CHANNEL_DHW_SETPOINT, temperature(JsonUtil.num(dhw, "tappingSetpoint")));
        updateState(CHANNEL_DHW_MODE, string(JsonUtil.str(dhw, "operationModeDhw")));
        updateState(CHANNEL_DHW_BOOST, OnOffType.from("CYLINDER_BOOST".equals(specialFunction)));
        updateState(CHANNEL_DHW_SPECIAL_FUNCTION, string(specialFunction));
    }

    @Override
    protected void handleWriteCommand(MyVaillantAccountHandler account, SystemData system, JsonObject dhw,
            String channelId, Command command) {
        String systemId = system.systemId;
        int index = config.index;
        switch (channelId) {
            case CHANNEL_DHW_SETPOINT:
                Double setpoint = toCelsius(command);
                if (setpoint == null) {
                    break;
                }
                if ("CYLINDER_BOOST".equals(JsonUtil.str(dhw, "currentSpecialFunction"))) {
                    // Vaillant rejects a new setpoint while the cylinder boost runs (as in mypyllant-component 0.9.21)
                    logger.warn(
                            "Hot water setpoint {} °C not sent: Vaillant does not accept setpoint changes during a cylinder boost. Stop the boost first.",
                            setpoint);
                    updateChannels(system, dhw);
                    break;
                }
                // keep the setpoint within the limits reported by the cylinder
                Double min = JsonUtil.num(dhw, "minSetpoint");
                Double max = JsonUtil.num(dhw, "maxSetpoint");
                double value = setpoint;
                if (min != null && value < min) {
                    value = min;
                }
                if (max != null && value > max) {
                    value = max;
                }
                double limited = value;
                account.execute("hot water setpoint " + limited, api -> api.setDhwSetpoint(systemId, index, limited));
                break;
            case CHANNEL_DHW_MODE:
                if (command instanceof StringType mode) {
                    account.execute("hot water mode " + mode,
                            api -> api.setDhwOperationMode(systemId, index, mode.toString()));
                }
                break;
            case CHANNEL_DHW_BOOST:
                if (command instanceof OnOffType onOff) {
                    boolean on = onOff == OnOffType.ON;
                    account.execute("hot water boost " + onOff, api -> api.setDhwBoost(systemId, index, on));
                }
                break;
            default:
                break;
        }
    }
}
