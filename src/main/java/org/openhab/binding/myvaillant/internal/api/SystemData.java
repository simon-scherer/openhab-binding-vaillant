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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Snapshot of one myVAILLANT system after a poll: the normalized system, zones, circuits and hot water cylinders,
 * plus connection state, fault codes and energy values. The account handler creates it and passes it to the child
 * handlers.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class SystemData {

    public final String systemId;
    public final JsonObject home;
    public final ControlIdentifier controlIdentifier;
    public final JsonObject system;
    public final List<JsonObject> zones;
    public final List<JsonObject> circuits;
    public final List<JsonObject> dhw;
    public final @Nullable JsonObject currentSystem;
    public final @Nullable Boolean connected;
    public final List<String> troubleCodes;
    /** Energy values by bucket key, e.g. HEATING_CONSUMED_ELECTRICAL_ENERGY (today) or Y_... (yesterday). */
    public final Map<String, Double> energyToday;

    public SystemData(String systemId, JsonObject home, ControlIdentifier controlIdentifier, JsonObject rawSystem,
            @Nullable JsonObject currentSystem, @Nullable Boolean connected, List<String> troubleCodes,
            Map<String, Double> energyToday) {
        this.systemId = systemId;
        this.home = home;
        this.controlIdentifier = controlIdentifier;
        JsonObject normalized = rawSystem;
        if (controlIdentifier == ControlIdentifier.VRC700) {
            normalized = JsonUtil.renameDomesticHotWater(rawSystem).getAsJsonObject();
        }

        JsonObject configuration = JsonUtil.obj(normalized, "configuration");
        JsonObject state = JsonUtil.obj(normalized, "state");
        JsonObject properties = JsonUtil.obj(normalized, "properties");
        this.system = JsonUtil.mergeSystem(configuration, state, properties);
        this.circuits = JsonUtil.mergeByIndex(configuration, state, properties, "circuits");
        List<JsonObject> allZones = JsonUtil.mergeByIndex(configuration, state, properties, "zones");
        List<JsonObject> activeZones = new ArrayList<>();
        for (JsonObject zone : allZones) {
            if (!Boolean.FALSE.equals(JsonUtil.bool(zone, "isActive"))) {
                activeZones.add(zone);
            }
        }
        this.zones = activeZones;
        this.dhw = JsonUtil.mergeByIndex(configuration, state, properties, "dhw", "domesticHotWater");
        this.currentSystem = currentSystem;
        this.connected = connected;
        this.troubleCodes = Collections.unmodifiableList(troubleCodes);
        this.energyToday = Collections.unmodifiableMap(energyToday);
    }

    public @Nullable JsonObject zone(int index) {
        return byIndex(zones, index);
    }

    public @Nullable JsonObject circuit(int index) {
        return byIndex(circuits, index);
    }

    public @Nullable JsonObject dhw(int index) {
        return byIndex(dhw, index);
    }

    private static @Nullable JsonObject byIndex(List<JsonObject> list, int index) {
        for (JsonObject entry : list) {
            Integer entryIndex = JsonUtil.integer(entry, "index");
            if (entryIndex != null && entryIndex == index) {
                return entry;
            }
        }
        return null;
    }

    public String getHomeName() {
        String name = JsonUtil.str(home, "homeName");
        return name != null && !name.isBlank() ? name : systemId;
    }

    public @Nullable String getGatewayName() {
        String name = JsonUtil.str(home, "nomenclature");
        return name != null ? name : JsonUtil.str(home, "productInformation");
    }

    public @Nullable String getFirmwareVersion() {
        String version = JsonUtil.str(home, "firmwareVersion");
        if (version == null) {
            version = JsonUtil.str(JsonUtil.obj(home, "firmware"), "version");
        }
        return version;
    }

    /** All devices (objects with a "deviceUuid") of the EMF currentSystem response. */
    public List<JsonObject> getDevices() {
        List<JsonObject> devices = new ArrayList<>();
        JsonObject current = currentSystem;
        if (current == null) {
            return devices;
        }
        for (Map.Entry<String, JsonElement> entry : current.entrySet()) {
            JsonElement value = entry.getValue();
            if (value.isJsonObject() && value.getAsJsonObject().has("deviceUuid")) {
                devices.add(value.getAsJsonObject());
            } else if (value.isJsonArray()) {
                for (JsonElement element : value.getAsJsonArray()) {
                    if (element.isJsonObject() && element.getAsJsonObject().has("deviceUuid")) {
                        devices.add(element.getAsJsonObject());
                    }
                }
            }
        }
        return devices;
    }

    public @Nullable String getPrimaryHeatGeneratorName() {
        JsonObject generator = JsonUtil.obj(currentSystem, "primaryHeatGenerator");
        if (generator == null) {
            return null;
        }
        String name = JsonUtil.str(generator, "productName");
        return name != null ? name : JsonUtil.str(generator, "deviceType");
    }
}
