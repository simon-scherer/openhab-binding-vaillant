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
package org.openhab.binding.myvaillant.internal;

import java.util.Set;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.core.thing.ThingTypeUID;

/**
 * Constants shared by the whole binding: thing types, configuration keys, properties and channel IDs.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantBindingConstants {

    public static final String BINDING_ID = "myvaillant";

    // Thing types
    public static final ThingTypeUID THING_TYPE_ACCOUNT = new ThingTypeUID(BINDING_ID, "account");
    public static final ThingTypeUID THING_TYPE_SYSTEM = new ThingTypeUID(BINDING_ID, "system");
    public static final ThingTypeUID THING_TYPE_ZONE = new ThingTypeUID(BINDING_ID, "zone");
    public static final ThingTypeUID THING_TYPE_CIRCUIT = new ThingTypeUID(BINDING_ID, "circuit");
    public static final ThingTypeUID THING_TYPE_DHW = new ThingTypeUID(BINDING_ID, "dhw");
    public static final Set<ThingTypeUID> CHILD_THING_TYPES = Set.of(THING_TYPE_SYSTEM, THING_TYPE_ZONE,
            THING_TYPE_CIRCUIT, THING_TYPE_DHW);
    public static final Set<ThingTypeUID> SUPPORTED_THING_TYPES = Set.of(THING_TYPE_ACCOUNT, THING_TYPE_SYSTEM,
            THING_TYPE_ZONE, THING_TYPE_CIRCUIT, THING_TYPE_DHW);

    // Configuration and properties
    public static final String CONFIG_SYSTEM_ID = "systemId";
    public static final String CONFIG_INDEX = "index";
    public static final String PROPERTY_UNIQUE_ID = "uniqueId";
    public static final String PROPERTY_CONTROL_IDENTIFIER = "controlIdentifier";
    public static final String PROPERTY_CONTROLLER_TYPE = "controllerType";
    public static final String PROPERTY_GATEWAY = "gateway";
    public static final String PROPERTY_HEAT_GENERATOR = "heatGenerator";
    public static final String PROPERTY_SYSTEM_TYPE = "systemType";

    // System channels
    public static final String CHANNEL_ONLINE = "online";
    public static final String CHANNEL_OUTDOOR_TEMPERATURE = "outdoorTemperature";
    public static final String CHANNEL_OUTDOOR_TEMPERATURE_AVG = "outdoorTemperatureAverage24h";
    public static final String CHANNEL_WATER_PRESSURE = "waterPressure";
    public static final String CHANNEL_SYSTEM_FLOW_TEMPERATURE = "systemFlowTemperature";
    public static final String CHANNEL_ENERGY_MANAGER_STATE = "energyManagerState";
    public static final String CHANNEL_AWAY_MODE = "awayMode";
    public static final String CHANNEL_AWAY_MODE_END = "awayModeEnd";
    public static final String CHANNEL_TROUBLE_CODE_ACTIVE = "troubleCodeActive";
    public static final String CHANNEL_TROUBLE_CODES = "troubleCodes";
    public static final String CHANNEL_ENERGY_CONSUMED_HEATING = "energyConsumedHeating";
    public static final String CHANNEL_ENERGY_CONSUMED_DHW = "energyConsumedDhw";
    public static final String CHANNEL_ENERGY_ENVIRONMENT_HEATING = "energyEnvironmentHeating";
    public static final String CHANNEL_ENERGY_ENVIRONMENT_DHW = "energyEnvironmentDhw";
    public static final String CHANNEL_ENERGY_GENERATED_HEATING = "energyGeneratedHeating";
    public static final String CHANNEL_ENERGY_GENERATED_DHW = "energyGeneratedDhw";
    public static final String CHANNEL_COP_TODAY = "copToday";
    public static final String CHANNEL_ENERGY_CONSUMED_YESTERDAY = "energyConsumedYesterday";
    public static final String CHANNEL_ENERGY_ENVIRONMENT_YESTERDAY = "energyEnvironmentYesterday";
    public static final String CHANNEL_ENERGY_GENERATED_YESTERDAY = "energyGeneratedYesterday";
    public static final String CHANNEL_COP_YESTERDAY = "copYesterday";

    // Zone channels
    public static final String CHANNEL_CURRENT_TEMPERATURE = "currentTemperature";
    public static final String CHANNEL_CURRENT_HUMIDITY = "currentHumidity";
    public static final String CHANNEL_DESIRED_TEMPERATURE = "desiredTemperature";
    public static final String CHANNEL_HEATING_STATE = "heatingState";
    public static final String CHANNEL_SPECIAL_FUNCTION = "specialFunction";
    public static final String CHANNEL_HEATING_MODE = "heatingMode";
    public static final String CHANNEL_MANUAL_SETPOINT = "manualSetpoint";
    public static final String CHANNEL_SET_BACK_TEMPERATURE = "setBackTemperature";
    public static final String CHANNEL_QUICK_VETO = "quickVeto";
    public static final String CHANNEL_QUICK_VETO_TEMPERATURE = "quickVetoTemperature";
    public static final String CHANNEL_QUICK_VETO_END = "quickVetoEnd";
    public static final String CHANNEL_COOLING_MODE = "coolingMode";

    // Circuit channels
    public static final String CHANNEL_CIRCUIT_STATE = "circuitState";
    public static final String CHANNEL_FLOW_TEMPERATURE = "flowTemperature";
    public static final String CHANNEL_FLOW_SETPOINT = "flowSetpoint";
    public static final String CHANNEL_HEATING_CURVE = "heatingCurve";
    public static final String CHANNEL_MIN_FLOW_TEMPERATURE = "minFlowTemperature";
    public static final String CHANNEL_MAX_FLOW_TEMPERATURE = "maxFlowTemperature";
    public static final String CHANNEL_HEAT_DEMAND_LIMIT = "heatDemandLimit";
    public static final String CHANNEL_ENERGY_MANAGER_CIRCUIT_STATE = "calculatedState";
    public static final String CHANNEL_COOLING_ALLOWED = "coolingAllowed";

    // Hot water channels
    public static final String CHANNEL_DHW_TEMPERATURE = "currentTemperature";
    public static final String CHANNEL_DHW_SETPOINT = "setpoint";
    public static final String CHANNEL_DHW_MODE = "operationMode";
    public static final String CHANNEL_DHW_BOOST = "boost";
    public static final String CHANNEL_DHW_SPECIAL_FUNCTION = "specialFunction";


    private MyVaillantBindingConstants() {
    }
}
