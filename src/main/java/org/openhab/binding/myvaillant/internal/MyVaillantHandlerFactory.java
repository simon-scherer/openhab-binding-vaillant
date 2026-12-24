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
package org.openhab.binding.myvaillant.internal;

import static org.openhab.binding.myvaillant.internal.MyVaillantBindingConstants.*;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.openhab.binding.myvaillant.internal.handler.ModeOptions;
import org.openhab.binding.myvaillant.internal.handler.MyVaillantAccountHandler;
import org.openhab.binding.myvaillant.internal.handler.MyVaillantCircuitHandler;
import org.openhab.binding.myvaillant.internal.handler.MyVaillantDhwHandler;
import org.openhab.binding.myvaillant.internal.handler.MyVaillantSystemHandler;
import org.openhab.binding.myvaillant.internal.handler.MyVaillantZoneHandler;
import org.openhab.core.i18n.TimeZoneProvider;
import org.openhab.core.thing.Bridge;
import org.openhab.core.thing.Thing;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.binding.BaseThingHandlerFactory;
import org.openhab.core.thing.binding.ThingHandler;
import org.openhab.core.thing.binding.ThingHandlerFactory;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;

/**
 * Creates the handlers for the myVAILLANT thing types.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
@Component(configurationPid = "binding.myvaillant", service = ThingHandlerFactory.class)
public class MyVaillantHandlerFactory extends BaseThingHandlerFactory {

    private final TimeZoneProvider timeZoneProvider;
    private final ModeOptions modeOptions;

    @Activate
    public MyVaillantHandlerFactory(final @Reference TimeZoneProvider timeZoneProvider,
            final @Reference MyVaillantStateDescriptionProvider stateDescriptionProvider) {
        this.timeZoneProvider = timeZoneProvider;
        this.modeOptions = new ModeOptions(stateDescriptionProvider);
    }

    @Override
    public boolean supportsThingType(ThingTypeUID thingTypeUID) {
        return SUPPORTED_THING_TYPES.contains(thingTypeUID);
    }

    @Override
    protected @Nullable ThingHandler createHandler(Thing thing) {
        ThingTypeUID thingTypeUID = thing.getThingTypeUID();
        if (THING_TYPE_ACCOUNT.equals(thingTypeUID)) {
            return new MyVaillantAccountHandler((Bridge) thing, timeZoneProvider);
        } else if (THING_TYPE_SYSTEM.equals(thingTypeUID)) {
            return new MyVaillantSystemHandler((Bridge) thing);
        } else if (THING_TYPE_ZONE.equals(thingTypeUID)) {
            return new MyVaillantZoneHandler(thing, modeOptions);
        } else if (THING_TYPE_CIRCUIT.equals(thingTypeUID)) {
            return new MyVaillantCircuitHandler(thing);
        } else if (THING_TYPE_DHW.equals(thingTypeUID)) {
            return new MyVaillantDhwHandler(thing, modeOptions);
        }
        return null;
    }
}
