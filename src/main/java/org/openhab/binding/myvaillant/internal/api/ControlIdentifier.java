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

import java.util.Locale;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * The control identifier decides which API flavour a system uses: "tli" (sensoCOMFORT/sensoHOME, VRC720 etc.),
 * "vrc700" (multiMATIC) or "scf". SCF systems are skipped. Unknown identifiers (e.g. "none" for boiler-only systems
 * without a Vaillant controller) are unsupported; such systems only provide device and energy data (read-only).
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public enum ControlIdentifier {
    TLI,
    VRC700,
    SCF,
    UNSUPPORTED;

    public static ControlIdentifier fromString(@Nullable String value) {
        if (value == null) {
            return TLI;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "tli" -> TLI;
            case "vrc700" -> VRC700;
            case "scf" -> SCF;
            default -> UNSUPPORTED; // like myPyllant 0.9.21
        };
    }
}
