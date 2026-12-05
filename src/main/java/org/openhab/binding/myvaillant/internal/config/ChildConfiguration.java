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
package org.openhab.binding.myvaillant.internal.config;

import org.eclipse.jdt.annotation.NonNullByDefault;

/**
 * Configuration shared by the {@code system}, {@code zone}, {@code circuit} and {@code dhw} things. Not every thing
 * type uses every parameter.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class ChildConfiguration {

    /** ID of the system the thing belongs to. */
    public String systemId = "";
    /** Index of the zone, heating circuit or hot water cylinder. */
    public int index = 0;
    /** Zone: duration of a quick veto in hours. */
    public double quickVetoDuration = 3.0;
    /** System: duration of the away mode in days when it is switched on. */
    public int awayDurationDays = 365;
    /** System: room temperature during the away mode (VRC700 only). */
    public double awaySetpoint = 15.0;
    /** Circuit: allow changing heating curve, minimum flow temperature and heating limit. */
    public boolean allowChanges = false;
}
