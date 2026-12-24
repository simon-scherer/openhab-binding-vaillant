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
    /** Things below a system bridge */
    public static final Set<ThingTypeUID> SYSTEM_CHILD_THING_TYPES = Set.of(THING_TYPE_ZONE, THING_TYPE_CIRCUIT,
            THING_TYPE_DHW);
    /** Everything the discovery of an account can find */
    public static final Set<ThingTypeUID> DISCOVERABLE_THING_TYPES = Set.of(THING_TYPE_SYSTEM, THING_TYPE_ZONE,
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
    public static final String CHANNEL_OUTDOOR_TEMPERATURE = "outdoor-temperature";
    public static final String CHANNEL_OUTDOOR_TEMPERATURE_AVG = "outdoor-temperature-average-24h";
    public static final String CHANNEL_WATER_PRESSURE = "water-pressure";
    public static final String CHANNEL_SYSTEM_FLOW_TEMPERATURE = "system-flow-temperature";
    public static final String CHANNEL_ENERGY_MANAGER_STATE = "energy-manager-state";
    public static final String CHANNEL_HOLIDAY = "holiday";
    public static final String CHANNEL_HOLIDAY_END = "holiday-end";
    public static final String CHANNEL_HAS_TROUBLE_CODES = "has-trouble-codes";
    public static final String CHANNEL_TROUBLE_CODES = "trouble-codes";
    public static final String CHANNEL_ENERGY_CONSUMED_HEATING = "energy-consumed-heating";
    public static final String CHANNEL_ENERGY_CONSUMED_DHW = "energy-consumed-dhw";
    public static final String CHANNEL_ENERGY_ENVIRONMENT_HEATING = "energy-environment-heating";
    public static final String CHANNEL_ENERGY_ENVIRONMENT_DHW = "energy-environment-dhw";
    public static final String CHANNEL_ENERGY_GENERATED_HEATING = "energy-generated-heating";
    public static final String CHANNEL_ENERGY_GENERATED_DHW = "energy-generated-dhw";
    public static final String CHANNEL_COP_TODAY = "cop-today";
    public static final String CHANNEL_ENERGY_CONSUMED_YESTERDAY = "energy-consumed-yesterday";
    public static final String CHANNEL_ENERGY_ENVIRONMENT_YESTERDAY = "energy-environment-yesterday";
    public static final String CHANNEL_ENERGY_GENERATED_YESTERDAY = "energy-generated-yesterday";
    public static final String CHANNEL_COP_YESTERDAY = "cop-yesterday";

    // Zone channels
    public static final String CHANNEL_CURRENT_TEMPERATURE = "current-room-temperature";
    public static final String CHANNEL_CURRENT_HUMIDITY = "current-room-humidity";
    public static final String CHANNEL_DESIRED_TEMPERATURE = "desired-room-temperature-setpoint";
    public static final String CHANNEL_HEATING_STATE = "heating-state";
    public static final String CHANNEL_SPECIAL_FUNCTION = "current-special-function";
    public static final String CHANNEL_HEATING_MODE = "operation-mode-heating";
    public static final String CHANNEL_MANUAL_SETPOINT = "manual-mode-setpoint-heating";
    public static final String CHANNEL_SET_BACK_TEMPERATURE = "set-back-temperature";
    public static final String CHANNEL_QUICK_VETO = "quick-veto";
    public static final String CHANNEL_QUICK_VETO_TEMPERATURE = "quick-veto-temperature";
    public static final String CHANNEL_QUICK_VETO_END = "quick-veto-end";
    public static final String CHANNEL_COOLING_MODE = "operation-mode-cooling";

    // Circuit channels
    public static final String CHANNEL_CIRCUIT_STATE = "circuit-state";
    public static final String CHANNEL_FLOW_TEMPERATURE = "current-flow-temperature";
    public static final String CHANNEL_FLOW_SETPOINT = "flow-temperature-setpoint";
    public static final String CHANNEL_HEATING_CURVE = "heating-curve";
    public static final String CHANNEL_MIN_FLOW_TEMPERATURE = "min-flow-temperature-setpoint";
    public static final String CHANNEL_MAX_FLOW_TEMPERATURE = "max-flow-temperature-setpoint";
    public static final String CHANNEL_HEAT_DEMAND_LIMIT = "heat-demand-limited-by-outside-temperature";
    public static final String CHANNEL_ENERGY_MANAGER_CIRCUIT_STATE = "calculated-energy-manager-state";
    public static final String CHANNEL_COOLING_ALLOWED = "cooling-allowed";

    // Hot water channels
    public static final String CHANNEL_DHW_TEMPERATURE = "current-temperature";
    public static final String CHANNEL_DHW_SETPOINT = "tapping-setpoint";
    public static final String CHANNEL_DHW_MODE = "operation-mode";
    public static final String CHANNEL_DHW_BOOST = "boost";
    public static final String CHANNEL_DHW_SPECIAL_FUNCTION = "current-special-function";

    private MyVaillantBindingConstants() {
    }
}
