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

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Tests for {@link JsonUtil} and the normalization in {@link SystemData}.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class JsonUtilTest {

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    public void convertsSnakeCaseToCamelCase() {
        assertEquals("outdoorTemperatureAverage24h", JsonUtil.camel("outdoor_temperature_average24h"));
        assertEquals("alreadyCamel", JsonUtil.camel("alreadyCamel"));
        assertEquals("leading", JsonUtil.camel("_leading"));
        JsonObject converted = JsonUtil.toCamelCase(json("{\"a_b\":{\"c_d\":[{\"e_f\":1}]}}")).getAsJsonObject();
        assertEquals("{\"aB\":{\"cD\":[{\"eF\":1}]}}", converted.toString());
    }

    @Test
    public void renamesDomesticHotWater() {
        JsonObject renamed = JsonUtil
                .renameDomesticHotWater(json("{\"domesticHotWater\":[{\"currentDomesticHotWaterTemperature\":48}]}"))
                .getAsJsonObject();
        assertEquals("{\"dhw\":[{\"currentDhwTemperature\":48}]}", renamed.toString());
    }

    @Test
    public void readsValuesNullSafe() {
        JsonObject o = json("{\"n\":1.5,\"s\":\"2.5\",\"b\":\"ON\",\"f\":false,\"x\":null,"
                + "\"old\":\"1970-01-01T00:00:00Z\",\"t\":\"2026-12-05T10:00:00+01:00\"}");
        assertEquals(1.5, JsonUtil.num(o, "n"));
        assertEquals(2.5, JsonUtil.num(o, "s"));
        assertEquals(2, JsonUtil.integer(o, "n"));
        assertEquals(Boolean.TRUE, JsonUtil.bool(o, "b"));
        assertEquals(Boolean.FALSE, JsonUtil.bool(o, "f"));
        assertNull(JsonUtil.str(o, "x"));
        assertNull(JsonUtil.num(null, "n"));
        assertNull(JsonUtil.instant(o, "old"), "Vaillant's 'not set' dates are ignored");
        assertEquals("2026-12-05T09:00:00Z", String.valueOf(JsonUtil.instant(o, "t")));
    }

    @Test
    public void mergesListsByIndex() {
        JsonObject configuration = json("{\"zones\":[{\"index\":0,\"name\":\"EG\"},{\"index\":1,\"name\":\"OG\"}]}");
        JsonObject state = json("{\"zones\":[{\"index\":1,\"temp\":21},{\"index\":0,\"temp\":20}]}");
        JsonObject properties = json("{\"zones\":[{\"index\":0,\"name\":\"Erdgeschoss\"}]}");
        List<JsonObject> merged = JsonUtil.mergeByIndex(configuration, state, properties, "zones");
        assertEquals(2, merged.size());
        assertEquals("Erdgeschoss", JsonUtil.str(merged.get(0), "name"));
        assertEquals(20.0, JsonUtil.num(merged.get(0), "temp"));
        assertEquals("OG", JsonUtil.str(merged.get(1), "name"));
        assertEquals(21.0, JsonUtil.num(merged.get(1), "temp"));
    }

    @Test
    public void systemDataNormalizesVrc700() {
        JsonObject raw = json("{\"configuration\":{\"system\":{\"a\":1},\"zones\":[{\"index\":0},{\"index\":1,"
                + "\"isActive\":false}],\"domesticHotWater\":[{\"index\":255,\"tappingSetpoint\":50}]},"
                + "\"state\":{\"system\":{\"outdoorTemperature\":3.5},\"zones\":[{\"index\":0}],"
                + "\"domesticHotWater\":[{\"index\":255,\"currentDomesticHotWaterTemperature\":47}]},"
                + "\"properties\":{\"system\":{\"controllerType\":\"VRC700\"}}}");
        SystemData data = new SystemData("sys", json("{\"homeName\":\"\"}"), ControlIdentifier.VRC700, raw, null,
                true, List.of(), java.util.Map.of());
        assertEquals(3.5, JsonUtil.num(data.system, "outdoorTemperature"));
        assertEquals("VRC700", JsonUtil.str(data.system, "controllerType"));
        assertEquals(1, data.zones.size(), "inactive zones are skipped");
        JsonObject dhw = data.dhw(255);
        assertNotNull(dhw);
        assertEquals(47.0, JsonUtil.num(dhw, "currentDhwTemperature"));
        assertEquals(50.0, JsonUtil.num(dhw, "tappingSetpoint"));
        assertEquals("sys", data.getHomeName(), "blank home name falls back to the system ID");
    }

    @Test
    public void controlIdentifierFromString() {
        assertEquals(ControlIdentifier.VRC700, ControlIdentifier.fromString("vrc700"));
        assertEquals(ControlIdentifier.SCF, ControlIdentifier.fromString("SCF"));
        assertEquals(ControlIdentifier.TLI, ControlIdentifier.fromString("tli"));
        assertEquals(ControlIdentifier.TLI, ControlIdentifier.fromString(null));
        assertEquals(ControlIdentifier.UNSUPPORTED, ControlIdentifier.fromString("none"),
                "unknown identifiers are unsupported");
    }
}
