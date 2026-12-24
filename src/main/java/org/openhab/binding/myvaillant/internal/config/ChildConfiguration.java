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
 * Configuration of the {@code zone}, {@code circuit} and {@code dhw} things.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class ChildConfiguration {

    /** Index of the zone, heating circuit or hot water cylinder. */
    public int index = 0;
    /** Circuit: allow changing heating curve, minimum flow temperature and heating limit. */
    public boolean allowChanges = false;
}
