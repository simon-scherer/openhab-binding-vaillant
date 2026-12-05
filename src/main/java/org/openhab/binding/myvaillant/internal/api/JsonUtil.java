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

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * Null-safe helpers for reading the myVAILLANT JSON, and for normalizing it the same way myPyllant does
 * (snake_case to camelCase, "domesticHotWater" to "dhw", merging status/configuration/properties by index).
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public final class JsonUtil {

    /** Vaillant uses dates around 1970/1980 for "not set". */
    private static final Instant NOT_SET_BEFORE = Instant.parse("1980-01-01T00:00:00Z");

    private JsonUtil() {
    }

    /** Converts all object keys recursively from snake_case to camelCase. */
    public static JsonElement toCamelCase(JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject result = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                result.add(camel(entry.getKey()), toCamelCase(entry.getValue()));
            }
            return result;
        } else if (element.isJsonArray()) {
            JsonArray result = new JsonArray();
            for (JsonElement child : element.getAsJsonArray()) {
                result.add(toCamelCase(child));
            }
            return result;
        }
        return element;
    }

    /** The VRC700 API uses "domesticHotWater" where the TLI API uses "dhw"; this unifies the keys. */
    public static JsonElement renameDomesticHotWater(JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject result = new JsonObject();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                String key = entry.getKey().replace("domesticHotWater", "dhw").replace("DomesticHotWater", "Dhw");
                result.add(key, renameDomesticHotWater(entry.getValue()));
            }
            return result;
        } else if (element.isJsonArray()) {
            JsonArray result = new JsonArray();
            for (JsonElement child : element.getAsJsonArray()) {
                result.add(renameDomesticHotWater(child));
            }
            return result;
        }
        return element;
    }

    static String camel(String key) {
        if (key.indexOf('_') < 0) {
            return key;
        }
        StringBuilder result = new StringBuilder(key.length());
        boolean upperNext = false;
        for (char c : key.toCharArray()) {
            if (c == '_') {
                upperNext = result.length() > 0;
            } else if (upperNext) {
                result.append(Character.toUpperCase(c));
                upperNext = false;
            } else {
                result.append(c);
            }
        }
        return result.toString();
    }

    public static @Nullable JsonObject obj(@Nullable JsonObject parent, String key) {
        if (parent == null) {
            return null;
        }
        JsonElement element = parent.get(key);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    public static List<JsonObject> objList(@Nullable JsonObject parent, String key) {
        List<JsonObject> result = new ArrayList<>();
        if (parent == null) {
            return result;
        }
        JsonElement element = parent.get(key);
        if (element != null && element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                if (child.isJsonObject()) {
                    result.add(child.getAsJsonObject());
                }
            }
        }
        return result;
    }

    public static @Nullable String str(@Nullable JsonObject parent, String key) {
        if (parent == null) {
            return null;
        }
        JsonElement element = parent.get(key);
        return element != null && !element.isJsonNull() && element.isJsonPrimitive() ? element.getAsString() : null;
    }

    public static @Nullable Double num(@Nullable JsonObject parent, String key) {
        if (parent == null) {
            return null;
        }
        JsonElement element = parent.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isNumber()) {
            return primitive.getAsDouble();
        }
        try {
            return Double.parseDouble(primitive.getAsString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static @Nullable Integer integer(@Nullable JsonObject parent, String key) {
        Double value = num(parent, key);
        return value == null ? null : (int) Math.round(value);
    }

    /** Reads a boolean that may also be sent as "ON"/"OFF" or "true"/"false". */
    public static @Nullable Boolean bool(@Nullable JsonObject parent, String key) {
        if (parent == null) {
            return null;
        }
        JsonElement element = parent.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return primitive.getAsBoolean();
        }
        String value = primitive.getAsString();
        if ("ON".equalsIgnoreCase(value) || "true".equalsIgnoreCase(value)) {
            return true;
        }
        return "OFF".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value) ? false : null;
    }

    /** Reads a timestamp; returns null for missing values and for Vaillant's "not set" dates. */
    public static @Nullable Instant instant(@Nullable JsonObject parent, String key) {
        String value = str(parent, key);
        if (value == null || value.isBlank()) {
            return null;
        }
        Instant instant;
        try {
            instant = Instant.parse(value);
        } catch (DateTimeParseException e) {
            try {
                instant = OffsetDateTime.parse(value).toInstant();
            } catch (DateTimeParseException e2) {
                return null;
            }
        }
        return instant.isBefore(NOT_SET_BEFORE) ? null : instant;
    }

    /**
     * Merges the entries of a list (zones, circuits, ...) from configuration, state and properties into one object
     * per index. The entries of the first object define which indexes exist; values of later objects overwrite
     * earlier ones. The first key that yields a non-empty list is used, so the caller can pass alternative names.
     */
    public static List<JsonObject> mergeByIndex(@Nullable JsonObject first, @Nullable JsonObject second,
            @Nullable JsonObject third, String... keys) {
        List<JsonObject> result = new ArrayList<>();
        List<JsonObject> firstList = firstList(first, keys);
        List<JsonObject> secondList = firstList(second, keys);
        List<JsonObject> thirdList = firstList(third, keys);
        for (JsonObject entry : firstList) {
            Integer index = integer(entry, "index");
            JsonObject merged = entry.deepCopy();
            copyInto(merged, findByIndex(secondList, index));
            copyInto(merged, findByIndex(thirdList, index));
            result.add(merged);
        }
        return result;
    }

    /** Merges the "system" objects of configuration, state and properties; later values overwrite earlier ones. */
    public static JsonObject mergeSystem(@Nullable JsonObject first, @Nullable JsonObject second,
            @Nullable JsonObject third) {
        JsonObject result = new JsonObject();
        copyInto(result, obj(first, "system"));
        copyInto(result, obj(second, "system"));
        copyInto(result, obj(third, "system"));
        return result;
    }

    private static List<JsonObject> firstList(@Nullable JsonObject parent, String... keys) {
        for (String key : keys) {
            List<JsonObject> list = objList(parent, key);
            if (!list.isEmpty()) {
                return list;
            }
        }
        return new ArrayList<>();
    }

    private static @Nullable JsonObject findByIndex(List<JsonObject> list, @Nullable Integer index) {
        if (index == null) {
            return null;
        }
        for (JsonObject entry : list) {
            if (index.equals(integer(entry, "index"))) {
                return entry;
            }
        }
        return null;
    }

    private static void copyInto(JsonObject target, @Nullable JsonObject source) {
        if (source != null) {
            for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
                target.add(entry.getKey(), entry.getValue().deepCopy());
            }
        }
    }
}
