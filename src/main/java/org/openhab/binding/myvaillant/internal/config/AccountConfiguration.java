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
 * Configuration of the {@code account} bridge.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class AccountConfiguration {

    /** E-mail address of the myVAILLANT account. */
    public String username = "";
    /** Password of the myVAILLANT account. */
    public String password = "";
    /** Brand of the app: vaillant, sdbg, bulex, glow-worm or demirdokum. */
    public String brand = "vaillant";
    /** Country of the account, decides the Keycloak realm. */
    public String country = "germany";
    /** Polling interval of the system state in seconds. */
    public int refreshInterval = 300;
    /** Interval for the energy statistics in minutes, 0 = disabled. */
    public int energyRefreshInterval = 1440;
    /** Duration of a quick veto in hours. */
    public double quickVetoDurationInHours = 3.0;
    /** Duration of the away mode in days when it is switched on. */
    public int holidayDurationInDays = 365;
    /** Room temperature during the away mode (VRC700 only). */
    public double holidaySetpoint = 15.0;
}
