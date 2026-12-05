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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.binding.myvaillant.internal.MyVaillantStateDescriptionProvider;
import org.openhab.binding.myvaillant.internal.api.ControlIdentifier;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.types.StateOption;

/**
 * Sets the operating mode options of a channel depending on the controller. sensoCOMFORT (TLI) knows
 * TIME_CONTROLLED/MANUAL/OFF, multiMATIC VRC700 knows AUTO/DAY/SET_BACK/OFF for heating zones and AUTO/DAY/OFF for
 * cooling and hot water.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class ModeOptions {

    /** Kind of channel the options are for. */
    public enum Kind {
        ZONE_HEATING,
        ZONE_COOLING,
        DHW
    }

    private static final Map<String, String[]> LABELS = Map.of( //
            "TIME_CONTROLLED", new String[] { "Time Controlled" }, //
            "MANUAL", new String[] { "Manual" }, //
            "AUTO", new String[] { "Auto (Time Program)" }, //
            "DAY", new String[] { "Day" }, //
            "SET_BACK", new String[] { "Set Back" }, //
            "OFF", new String[] { "Off" });

    private final MyVaillantStateDescriptionProvider provider;

    public ModeOptions(MyVaillantStateDescriptionProvider provider) {
        this.provider = provider;
    }

    public void apply(ChannelUID channelUID, ControlIdentifier controlIdentifier, Kind kind) {
        List<String> modes;
        if (controlIdentifier == ControlIdentifier.VRC700) {
            modes = switch (kind) {
                case ZONE_HEATING -> List.of("AUTO", "DAY", "SET_BACK", "OFF");
                default -> List.of("AUTO", "DAY", "OFF");
            };
        } else {
            modes = List.of("TIME_CONTROLLED", "MANUAL", "OFF");
        }

        List<StateOption> options = new ArrayList<>();
        for (String mode : modes) {
            String[] label = LABELS.get(mode);
            options.add(new StateOption(mode, label != null ? label[0] : mode));
        }
        provider.setStateOptions(channelUID, options);
    }
}
