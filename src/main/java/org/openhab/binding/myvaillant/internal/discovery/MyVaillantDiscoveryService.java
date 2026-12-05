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
package org.openhab.binding.myvaillant.internal.discovery;

import static org.openhab.binding.myvaillant.internal.MyVaillantBindingConstants.*;

import java.util.Collection;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.binding.myvaillant.internal.api.JsonUtil;
import org.openhab.binding.myvaillant.internal.api.SystemData;
import org.openhab.binding.myvaillant.internal.handler.MyVaillantAccountHandler;
import org.openhab.core.config.discovery.AbstractThingHandlerDiscoveryService;
import org.openhab.core.config.discovery.DiscoveryResultBuilder;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.ThingUID;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ServiceScope;

import com.google.gson.JsonObject;

/**
 * Adds the systems, zones, heating circuits and hot water cylinders of the account to the inbox. The account
 * handler calls {@link #publish(Collection)} after every poll.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
@Component(scope = ServiceScope.PROTOTYPE, service = MyVaillantDiscoveryService.class)
public class MyVaillantDiscoveryService extends AbstractThingHandlerDiscoveryService<MyVaillantAccountHandler> {

    private static final int TIMEOUT_SECONDS = 15;

    public MyVaillantDiscoveryService() {
        super(MyVaillantAccountHandler.class, CHILD_THING_TYPES, TIMEOUT_SECONDS, true);
    }

    @Override
    public void initialize() {
        thingHandler.setDiscoveryService(this);
        super.initialize();
    }

    @Override
    public void dispose() {
        super.dispose();
        thingHandler.setDiscoveryService(null);
    }

    @Override
    protected void startScan() {
        publish(thingHandler.getSystems());
        thingHandler.scheduleRefresh(0);
    }

    public void publish(Collection<SystemData> systems) {
        for (SystemData system : systems) {
            String homeName = system.getHomeName();
            add(THING_TYPE_SYSTEM, system.systemId, system.systemId, 0, "myVAILLANT " + homeName);

            for (JsonObject zone : system.zones) {
                Integer index = JsonUtil.integer(zone, "index");
                if (index != null) {
                    String name = JsonUtil.str(JsonUtil.obj(zone, "general"), "name");
                    add(THING_TYPE_ZONE, system.systemId, system.systemId + "-zone" + index, index,
                            "Vaillant Zone " + (name != null && !name.isBlank() ? name : String.valueOf(index + 1)));
                }
            }
            for (JsonObject circuit : system.circuits) {
                Integer index = JsonUtil.integer(circuit, "index");
                if (index != null) {
                    add(THING_TYPE_CIRCUIT, system.systemId, system.systemId + "-circuit" + index, index,
                            "Vaillant Heating Circuit " + (index + 1));
                }
            }
            for (JsonObject dhw : system.dhw) {
                Integer index = JsonUtil.integer(dhw, "index");
                if (index != null) {
                    add(THING_TYPE_DHW, system.systemId, system.systemId + "-dhw" + index, index,
                            "Vaillant Hot Water");
                }
            }
        }
    }

    private void add(ThingTypeUID thingTypeUID, String systemId, String uniqueId, int index, String label) {
        ThingUID bridgeUID = thingHandler.getThing().getUID();
        ThingUID thingUID = new ThingUID(thingTypeUID, bridgeUID, uniqueId.replaceAll("[^A-Za-z0-9_-]", "_"));
        DiscoveryResultBuilder builder = DiscoveryResultBuilder.create(thingUID).withBridge(bridgeUID)
                .withLabel(label).withProperty(CONFIG_SYSTEM_ID, systemId).withProperty(PROPERTY_UNIQUE_ID, uniqueId)
                .withRepresentationProperty(PROPERTY_UNIQUE_ID);
        if (!THING_TYPE_SYSTEM.equals(thingTypeUID)) {
            builder.withProperty(CONFIG_INDEX, index);
        }
        thingDiscovered(builder.build());
    }
}
