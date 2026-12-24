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
import org.openhab.core.thing.Thing;
import org.openhab.core.types.Command;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonObject;

/**
 * Handler of the {@code circuit} thing: flow temperatures and heating curve. Heating curve, minimum flow temperature
 * and heating limit can only be changed when the thing parameter {@code allowChanges} is set.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantCircuitHandler extends MyVaillantBaseChildHandler {

    private final Logger logger = LoggerFactory.getLogger(MyVaillantCircuitHandler.class);

    public MyVaillantCircuitHandler(Thing thing) {
        super(thing);
    }

    @Override
    protected @Nullable JsonObject findObject(SystemData system) {
        return system.circuit(config.index);
    }

    @Override
    protected void updateChannels(SystemData system, JsonObject circuit) {
        updateState(CHANNEL_CIRCUIT_STATE, string(JsonUtil.str(circuit, "circuitState")));
        updateState(CHANNEL_FLOW_TEMPERATURE, temperature(JsonUtil.num(circuit, "currentCircuitFlowTemperature")));
        updateState(CHANNEL_FLOW_SETPOINT, temperature(JsonUtil.num(circuit, "heatingCircuitFlowSetpoint")));
        updateState(CHANNEL_HEATING_CURVE, decimal(JsonUtil.num(circuit, "heatingCurve")));
        Double minFlow = JsonUtil.num(circuit, "heatingFlowTemperatureMinimumSetpoint");
        if (minFlow == null) {
            minFlow = JsonUtil.num(circuit, "minFlowTemperatureSetpoint"); // VRC700
        }
        updateState(CHANNEL_MIN_FLOW_TEMPERATURE, temperature(minFlow));
        updateState(CHANNEL_MAX_FLOW_TEMPERATURE,
                temperature(JsonUtil.num(circuit, "heatingFlowTemperatureMaximumSetpoint")));
        updateState(CHANNEL_HEAT_DEMAND_LIMIT,
                temperature(JsonUtil.num(circuit, "heatDemandLimitedByOutsideTemperature")));
        updateState(CHANNEL_ENERGY_MANAGER_CIRCUIT_STATE,
                string(JsonUtil.str(circuit, "calculatedEnergyManagerState")));
        updateState(CHANNEL_COOLING_ALLOWED, onOff(JsonUtil.bool(circuit, "isCoolingAllowed")));
    }

    @Override
    protected void handleWriteCommand(MyVaillantAccountHandler account, SystemData system, JsonObject circuit,
            String channelId, Command command) {
        String systemId = system.systemId;
        int index = config.index;
        if (!config.allowChanges) {
            logger.info(
                    "Ignoring command {} for channel '{}' of {}: changes are disabled (thing parameter 'allowChanges')",
                    command, channelId, getThing().getUID());
            // reset the item to the real value
            updateChannels(system, circuit);
            return;
        }
        switch (channelId) {
            case CHANNEL_HEATING_CURVE:
                Double curve = toNumber(command);
                if (curve != null && curve > 0 && curve <= 4) {
                    double rounded = Math.round(curve * 100.0) / 100.0;
                    account.execute("heating curve " + rounded, api -> api.setHeatingCurve(systemId, index, rounded));
                }
                break;
            case CHANNEL_MIN_FLOW_TEMPERATURE:
                Double minFlow = toCelsius(command);
                if (minFlow != null) {
                    account.execute("min flow temperature " + minFlow,
                            api -> api.setMinFlowTemperature(systemId, index, minFlow));
                }
                break;
            case CHANNEL_HEAT_DEMAND_LIMIT:
                Double limit = toCelsius(command);
                if (limit != null) {
                    account.execute("heat demand limit " + limit,
                            api -> api.setHeatDemandLimit(systemId, index, limit));
                }
                break;
            default:
                break;
        }
    }
}
