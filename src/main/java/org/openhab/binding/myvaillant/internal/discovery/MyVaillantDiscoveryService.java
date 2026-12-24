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
import java.util.HashMap;
import java.util.Map;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.openhab.binding.myvaillant.internal.api.JsonUtil;
import org.openhab.binding.myvaillant.internal.api.SystemData;
import org.openhab.binding.myvaillant.internal.handler.MyVaillantAccountHandler;
import org.openhab.binding.myvaillant.internal.handler.MyVaillantSystemHandler;
import org.openhab.core.config.discovery.AbstractThingHandlerDiscoveryService;
import org.openhab.core.config.discovery.DiscoveryResultBuilder;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.ThingUID;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.ServiceScope;

import com.google.gson.JsonObject;

/**
 * Adds the systems of the account to the inbox, and the zones, heating circuits and hot water cylinders of the
 * systems already added. The account handler calls {@link #publish(Collection)} after every poll.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
@Component(scope = ServiceScope.PROTOTYPE, service = MyVaillantDiscoveryService.class)
public class MyVaillantDiscoveryService extends AbstractThingHandlerDiscoveryService<MyVaillantAccountHandler> {

    private static final int TIMEOUT_SECONDS = 15;

    public MyVaillantDiscoveryService() {
        super(MyVaillantAccountHandler.class, DISCOVERABLE_THING_TYPES, TIMEOUT_SECONDS, true);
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

    /**
     * Adds the systems of the account to the inbox, and the zones, circuits and hot water cylinders of every system
     * that has already been added as a {@code system} bridge (they need it as their bridge).
     */
    public void publish(Collection<SystemData> systems) {
        ThingUID accountUID = thingHandler.getThing().getUID();
        Map<String, ThingUID> systemBridges = new HashMap<>();
        for (Thing thing : thingHandler.getThing().getThings()) {
            if (thing.getHandler() instanceof MyVaillantSystemHandler handler) {
                systemBridges.put(handler.getSystemId(), thing.getUID());
            }
        }

        for (SystemData system : systems) {
            ThingUID systemUID = new ThingUID(THING_TYPE_SYSTEM, accountUID, sanitize(system.systemId));
            thingDiscovered(DiscoveryResultBuilder.create(systemUID).withBridge(accountUID)
                    .withLabel("myVAILLANT " + system.getHomeName()).withProperty(CONFIG_SYSTEM_ID, system.systemId)
                    .withProperty(PROPERTY_UNIQUE_ID, system.systemId).withRepresentationProperty(PROPERTY_UNIQUE_ID)
                    .build());

            ThingUID bridgeUID = systemBridges.get(system.systemId);
            if (bridgeUID == null) {
                continue;
            }
            for (JsonObject zone : system.zones) {
                Integer index = JsonUtil.integer(zone, "index");
                if (index != null) {
                    String name = JsonUtil.str(JsonUtil.obj(zone, "general"), "name");
                    addChild(THING_TYPE_ZONE, bridgeUID, system.systemId, "zone" + index, index,
                            "Vaillant Zone " + (name != null && !name.isBlank() ? name : String.valueOf(index + 1)));
                }
            }
            for (JsonObject circuit : system.circuits) {
                Integer index = JsonUtil.integer(circuit, "index");
                if (index != null) {
                    addChild(THING_TYPE_CIRCUIT, bridgeUID, system.systemId, "circuit" + index, index,
                            "Vaillant Heating Circuit " + (index + 1));
                }
            }
            for (JsonObject dhw : system.dhw) {
                Integer index = JsonUtil.integer(dhw, "index");
                if (index != null) {
                    addChild(THING_TYPE_DHW, bridgeUID, system.systemId, "dhw" + index, index, "Vaillant Hot Water");
                }
            }
        }
    }

    private void addChild(ThingTypeUID thingTypeUID, ThingUID bridgeUID, String systemId, String id, int index,
            String label) {
        String uniqueId = systemId + "-" + id;
        thingDiscovered(DiscoveryResultBuilder.create(new ThingUID(thingTypeUID, bridgeUID, id)).withBridge(bridgeUID)
                .withLabel(label).withProperty(CONFIG_INDEX, index).withProperty(PROPERTY_UNIQUE_ID, uniqueId)
                .withRepresentationProperty(PROPERTY_UNIQUE_ID).build());
    }

    private static String sanitize(String id) {
        return id.replaceAll("[^A-Za-z0-9_-]", "_");
    }
}
