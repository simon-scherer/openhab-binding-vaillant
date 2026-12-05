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

import java.time.Duration;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;

/**
 * Error while talking to the myVAILLANT cloud. Carries the HTTP status code and, for the Vaillant API quota
 * ("Out of call volume quota"), the time until the quota is replenished.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantApiException extends Exception {

    private static final long serialVersionUID = 1L;

    private final int statusCode;
    private final boolean quotaExceeded;
    private final @Nullable Duration quotaReplenishedIn;

    public MyVaillantApiException(String message) {
        this(message, 0, (Throwable) null);
    }

    public MyVaillantApiException(String message, @Nullable Throwable cause) {
        this(message, 0, cause);
    }

    public MyVaillantApiException(String message, int statusCode, @Nullable Throwable cause) {
        super(message, cause);
        this.statusCode = statusCode;
        this.quotaExceeded = false;
        this.quotaReplenishedIn = null;
    }

    /**
     * Creates an exception for an exhausted API quota.
     *
     * @param replenishedIn time until Vaillant resets the quota, if the response told it
     */
    public MyVaillantApiException(String message, int statusCode, @Nullable Duration replenishedIn) {
        super(message);
        this.statusCode = statusCode;
        this.quotaExceeded = true;
        this.quotaReplenishedIn = replenishedIn;
    }

    public boolean isQuotaExceeded() {
        return quotaExceeded;
    }

    public @Nullable Duration getQuotaReplenishedIn() {
        return quotaReplenishedIn;
    }

    public int getStatusCode() {
        return statusCode;
    }

    /** HTTP 429 or an exhausted quota: the caller should back off. */
    public boolean isRateLimited() {
        return statusCode == 429 || quotaExceeded;
    }
}
