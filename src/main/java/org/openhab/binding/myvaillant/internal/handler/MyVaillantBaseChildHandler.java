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
import org.openhab.binding.myvaillant.internal.api.SystemData;
import org.openhab.binding.myvaillant.internal.config.ChildConfiguration;
import org.openhab.core.library.types.DateTimeType;
import org.openhab.core.library.types.DecimalType;
import org.openhab.core.library.types.OnOffType;
import org.openhab.core.library.types.QuantityType;
import org.openhab.core.library.types.StringType;
import org.openhab.core.library.unit.SIUnits;
import org.openhab.core.thing.Bridge;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.binding.BaseThingHandler;
import org.openhab.core.types.Command;
import org.openhab.core.types.RefreshType;
import org.openhab.core.types.State;
import org.openhab.core.types.UnDefType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonObject;

/**
 * Base class of the system, zone, circuit and hot water handlers. They do not poll themselves: the account handler
 * pushes a new {@link SystemData} after every poll, and commands are sent through the account handler.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public abstract class MyVaillantBaseChildHandler extends BaseThingHandler {

    private final Logger logger = LoggerFactory.getLogger(MyVaillantBaseChildHandler.class);

    protected ChildConfiguration config = new ChildConfiguration();

    protected MyVaillantBaseChildHandler(Thing thing) {
        super(thing);
    }

    @Override
    public void initialize() {
        config = getConfigAs(ChildConfiguration.class);
        if (config.systemId.isBlank()) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.CONFIGURATION_ERROR,
                    "@text/offline.conf-error.system-id");
            return;
        }
        refreshFromBridge();
    }

    @Override
    public void bridgeStatusChanged(ThingStatusInfo bridgeStatusInfo) {
        if (bridgeStatusInfo.getStatus() == ThingStatus.ONLINE) {
            refreshFromBridge();
        } else {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.BRIDGE_OFFLINE);
        }
    }

    private void refreshFromBridge() {
        MyVaillantAccountHandler account = getAccount();
        Bridge bridge = getBridge();
        if (account == null || bridge == null) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.BRIDGE_UNINITIALIZED);
            return;
        }
        if (bridge.getStatus() != ThingStatus.ONLINE) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.BRIDGE_OFFLINE);
            return;
        }
        SystemData system = account.getSystem(config.systemId);
        if (system == null) {
            // no data yet: ask the account for a poll soon
            updateStatus(ThingStatus.UNKNOWN);
            account.scheduleRefresh(1);
        } else {
            updateFromSystem(system);
        }
    }

    public String getSystemId() {
        return config.systemId;
    }

    /** Called by the account handler after every poll. */
    public void updateFromSystem(@Nullable SystemData system) {
        if (system == null) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.GONE, "@text/offline.gone.system");
            return;
        }
        JsonObject object = findObject(system);
        if (object == null) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.GONE, "@text/offline.gone.object");
            return;
        }
        if (getThing().getStatus() != ThingStatus.ONLINE) {
            updateStatus(ThingStatus.ONLINE);
        }
        updateChannels(system, object);
    }

    @Override
    public void handleCommand(ChannelUID channelUID, Command command) {
        MyVaillantAccountHandler account = getAccount();
        if (account == null) {
            return;
        }
        if (command instanceof RefreshType) {
            SystemData system = account.getSystem(config.systemId);
            if (system != null) {
                updateFromSystem(system);
            }
            return;
        }
        SystemData system = account.getSystem(config.systemId);
        JsonObject object = system == null ? null : findObject(system);
        if (system == null || object == null) {
            logger.debug("Ignoring command {} for {}, no data available yet", command, channelUID);
            return;
        }
        handleWriteCommand(account, system, object, channelUID.getIdWithoutGroup(), command);
    }

    /** Returns the JSON object of this thing (system, zone, circuit or cylinder), or null if it is gone. */
    protected abstract @Nullable JsonObject findObject(SystemData system);

    protected abstract void updateChannels(SystemData system, JsonObject object);

    protected abstract void handleWriteCommand(MyVaillantAccountHandler account, SystemData system, JsonObject object,
            String channelId, Command command);

    protected @Nullable MyVaillantAccountHandler getAccount() {
        Bridge bridge = getBridge();
        if (bridge == null) {
            return null;
        }
        return bridge.getHandler() instanceof MyVaillantAccountHandler handler ? handler : null;
    }

    // State helpers: null becomes UNDEF

    protected static State temperature(@Nullable Double value) {
        return value == null ? UnDefType.UNDEF : new QuantityType<>(value, SIUnits.CELSIUS);
    }

    protected static <Q extends Quantity<Q>> State quantity(@Nullable Double value, Unit<Q> unit) {
        return value == null ? UnDefType.UNDEF : new QuantityType<>(value, unit);
    }

    protected static State decimal(@Nullable Double value) {
        return value == null ? UnDefType.UNDEF : new DecimalType(value);
    }

    protected static State string(@Nullable String value) {
        return value == null ? UnDefType.UNDEF : new StringType(value);
    }

    protected static State onOff(@Nullable Boolean value) {
        return value == null ? UnDefType.UNDEF : OnOffType.from(value);
    }

    protected static State dateTime(@Nullable Instant value) {
        return value == null ? UnDefType.UNDEF : new DateTimeType(value);
    }

    // Command helpers

    protected static @Nullable Double toCelsius(Command command) {
        if (command instanceof QuantityType<?> quantity) {
            QuantityType<?> celsius = quantity.toUnit(SIUnits.CELSIUS);
            return celsius == null ? null : celsius.doubleValue();
        }
        return command instanceof DecimalType decimal ? decimal.doubleValue() : null;
    }

    protected static @Nullable Double toNumber(Command command) {
        if (command instanceof QuantityType<?> quantity) {
            return quantity.doubleValue();
        }
        return command instanceof DecimalType decimal ? decimal.doubleValue() : null;
    }
}
