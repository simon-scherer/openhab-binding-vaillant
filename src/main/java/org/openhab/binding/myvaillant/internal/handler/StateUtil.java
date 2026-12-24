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

import java.time.Instant;

import javax.measure.Quantity;
import javax.measure.Unit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.core.library.types.DateTimeType;
import org.openhab.core.library.types.DecimalType;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.QuantityType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.library.unit.SIUnits;
import org.openhab.core.types.Command;
import org.openhab.core.types.State;
import org.openhab.core.types.UnDefType;

/**
 * Conversions between API values and openHAB states and commands, shared by the handlers.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
final class StateUtil {

    private StateUtil() {
    }

    // State helpers: null becomes UNDEF

    static State temperature(@Nullable Double value) {
        return value == null ? UnDefType.UNDEF : new QuantityType<>(value, SIUnits.CELSIUS);
    }

    static <Q extends Quantity<Q>> State quantity(@Nullable Double value, Unit<Q> unit) {
        return value == null ? UnDefType.UNDEF : new QuantityType<>(value, unit);
    }

    static State decimal(@Nullable Double value) {
        return value == null ? UnDefType.UNDEF : new DecimalType(value);
    }

    static State string(@Nullable String value) {
        return value == null ? UnDefType.UNDEF : new StringType(value);
    }

    static State onOff(@Nullable Boolean value) {
        return value == null ? UnDefType.UNDEF : OnOffType.from(value);
    }

    static State dateTime(@Nullable Instant value) {
        return value == null ? UnDefType.UNDEF : new DateTimeType(value);
    }

    // Command helpers

    static @Nullable Double toCelsius(Command command) {
        if (command instanceof QuantityType<?> quantity) {
            QuantityType<?> celsius = quantity.toUnit(SIUnits.CELSIUS);
            return celsius == null ? null : celsius.doubleValue();
        }
        return command instanceof DecimalType decimal ? decimal.doubleValue() : null;
    }

    static @Nullable Double toNumber(Command command) {
        if (command instanceof QuantityType<?> quantity) {
            return quantity.doubleValue();
        }
        return command instanceof DecimalType decimal ? decimal.doubleValue() : null;
    }
}
