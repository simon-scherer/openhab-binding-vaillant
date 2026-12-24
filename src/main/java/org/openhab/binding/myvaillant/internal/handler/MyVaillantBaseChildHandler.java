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

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.myvaillant.internal.api.SystemData;
import org.openhab.binding.myvaillant.internal.config.ChildConfiguration;
import org.openhab.core.thing.Bridge;
import org.openhab.core.thing.ChannelUID;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.binding.BaseThingHandler;
import org.openhab.core.types.Command;
import org.openhab.core.types.RefreshType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonObject;

/**
 * Base class of the zone, circuit and hot water handlers. They do not poll themselves: after every poll the account
 * handler passes a new {@link SystemData} to the system bridge, which passes it on to its things. Commands are sent
 * through the account handler.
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
        MyVaillantSystemHandler systemHandler = getSystemHandler();
        Bridge bridge = getBridge();
        if (systemHandler == null || bridge == null) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.BRIDGE_UNINITIALIZED);
            return;
        }
        if (bridge.getStatus() != ThingStatus.ONLINE) {
            updateStatus(ThingStatus.OFFLINE, ThingStatusDetail.BRIDGE_OFFLINE);
            return;
        }
        SystemData system = systemHandler.getSystemData();
        if (system != null) {
            updateFromSystem(system);
        }
    }

    /** Called by the system bridge after every poll. */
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
        MyVaillantSystemHandler systemHandler = getSystemHandler();
        MyVaillantAccountHandler account = systemHandler == null ? null : systemHandler.getAccount();
        if (systemHandler == null || account == null) {
            return;
        }
        SystemData system = systemHandler.getSystemData();
        if (command instanceof RefreshType) {
            if (system != null) {
                updateFromSystem(system);
            }
            return;
        }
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

    protected @Nullable MyVaillantSystemHandler getSystemHandler() {
        Bridge bridge = getBridge();
        if (bridge == null) {
            return null;
        }
        return bridge.getHandler() instanceof MyVaillantSystemHandler handler ? handler : null;
    }

    protected @Nullable MyVaillantAccountHandler getAccount() {
        MyVaillantSystemHandler systemHandler = getSystemHandler();
        return systemHandler == null ? null : systemHandler.getAccount();
    }
}
