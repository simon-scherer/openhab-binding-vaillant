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

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.eclipse.jdt.annotation.NonNullByDefault;
import org.eclipse.jdt.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.openhab.binding.myvaillant.internal.api.ControlIdentifier;
import org.openhab.binding.myvaillant.internal.api.MyVaillantApi;
import org.openhab.binding.myvaillant.internal.api.MyVaillantApiException;
import org.openhab.binding.myvaillant.internal.api.MyVaillantAuthenticationException;
import org.openhab.binding.myvaillant.internal.config.AccountConfiguration;
import org.openhab.core.config.core.Configuration;
import org.openhab.core.library.types.DecimalType;
import org.openhab.core.thing.Bridge;
import org.openhab.core.thing.ThingStatus;
import org.openhab.core.thing.ThingStatusDetail;
import org.openhab.core.thing.ThingStatusInfo;
import org.openhab.core.thing.ThingTypeUID;
import org.openhab.core.thing.binding.ThingHandlerCallback;
import org.openhab.core.thing.binding.builder.BridgeBuilder;
import org.openhab.core.types.UnDefType;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Tests the life cycle and the polling of {@link MyVaillantAccountHandler} with an API client without network.
 *
 * @author Simon Scherer - Initial contribution
 */
@NonNullByDefault
public class MyVaillantAccountHandlerTest {

    private static final int TIMEOUT_SECONDS = 20;

    private final List<ThingStatusInfo> statuses = new CopyOnWriteArrayList<>();

    @Test
    public void goesOnlineAfterTheFirstPoll() throws Exception {
        FakeApi api = new FakeApi("[{\"systemId\":\"s1\"}]");
        TestHandler handler = createHandler(api);

        handler.initialize();

        waitForStatus(ThingStatus.ONLINE);
        assertNotNull(handler.getSystem("s1"));
        handler.dispose();
        assertTrue(api.closed);
        assertNull(handler.getSystem("s1"));
    }

    @Test
    public void reportsRejectedCredentials() throws Exception {
        FakeApi api = new FakeApi("[]");
        api.error = new MyVaillantAuthenticationException("rejected");
        TestHandler handler = createHandler(api);

        handler.initialize();

        waitForStatus(ThingStatus.OFFLINE);
        assertEquals(ThingStatusDetail.CONFIGURATION_ERROR, last().getStatusDetail());
        handler.dispose();
    }

    @Test
    public void recoversAfterCommunicationError() throws Exception {
        FakeApi api = new FakeApi("[]");
        api.error = new MyVaillantApiException("no connection");
        TestHandler handler = createHandler(api);
        handler.initialize();
        waitForStatus(ThingStatus.OFFLINE);
        assertEquals(ThingStatusDetail.COMMUNICATION_ERROR, last().getStatusDetail());

        api.error = null;
        handler.poll();

        assertEquals(ThingStatus.ONLINE, last().getStatus());
        handler.dispose();
    }

    @Test
    public void pollRunningDuringDisposeHasNoEffect() throws Exception {
        FakeApi api = new FakeApi("[{\"systemId\":\"s1\"}]");
        api.block();
        TestHandler handler = createHandler(api);
        handler.initialize();
        assertTrue(api.entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));

        handler.dispose();
        int before = statuses.size();
        api.release.countDown();
        handler.poll(); // waits for the running poll

        assertEquals(before, statuses.size());
    }

    @Test
    public void failureOfTheOldLoginDoesNotAffectTheNewConfiguration() throws Exception {
        FakeApi oldApi = new FakeApi("[]");
        oldApi.error = new MyVaillantAuthenticationException("old password");
        oldApi.block();
        FakeApi newApi = new FakeApi("[]");
        TestHandler handler = createHandler(oldApi, newApi);
        handler.initialize();
        assertTrue(oldApi.entered.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));

        handler.dispose();
        handler.initialize();
        oldApi.release.countDown();

        waitForStatus(ThingStatus.ONLINE);
        assertTrue(statuses.stream().noneMatch(s -> s.getStatus() == ThingStatus.OFFLINE));
        handler.dispose();
    }

    @Test
    public void forgetsSystemsRemovedFromTheAccount() throws Exception {
        FakeApi api = new FakeApi("[{\"systemId\":\"s1\"}]");
        TestHandler handler = createHandler(api, new FakeApi("[{\"systemId\":\"s2\"}]"));
        handler.initialize();
        waitForStatus(ThingStatus.ONLINE);
        handler.dispose();
        statuses.clear();

        handler.initialize();

        waitForStatus(ThingStatus.ONLINE);
        assertNull(handler.getSystem("s1"));
        assertNotNull(handler.getSystem("s2"));
        handler.dispose();
    }

    @Test
    public void splitsEnergyBucketsAndKeepsMissingValues() {
        Instant today = Instant.parse("2026-01-15T23:00:00Z");

        assertEquals(Arrays.asList(null, null), split("{\"data\":[]}", today));
        assertEquals(Arrays.asList(1500.0, null),
                split("{\"data\":[{\"startDate\":\"2026-01-14T23:00:00Z\",\"value\":1500}]}", today));
        assertEquals(Arrays.asList(0.0, 200.0), split("{\"data\":[{\"startDate\":\"2026-01-14T23:00:00Z\",\"value\":0},"
                + "{\"startDate\":\"2026-01-15T23:00:00Z\",\"value\":200}]}", today));
    }

    @Test
    public void calculatesCopOnlyFromCompleteValues() {
        assertEquals(new DecimalType(4.0), MyVaillantSystemHandler
                .cop(Map.of("Y_HEATING_HEAT_GENERATED", 4000.0, "Y_HEATING_CONSUMED_ELECTRICAL_ENERGY", 1000.0), "Y_"));
        assertEquals(UnDefType.UNDEF,
                MyVaillantSystemHandler.cop(Map.of("HEATING_HEAT_GENERATED", 4000.0,
                        "HEATING_CONSUMED_ELECTRICAL_ENERGY", 1000.0,
                        "DOMESTIC_HOT_WATER_CONSUMED_ELECTRICAL_ENERGY", 500.0), ""));
        assertEquals(UnDefType.UNDEF, MyVaillantSystemHandler.cop(Map.of(), ""));
    }

    private static List<@Nullable Double> split(String json, Instant today) {
        return Arrays.asList(MyVaillantAccountHandler.splitBuckets(JsonParser.parseString(json), today));
    }

    private ThingStatusInfo last() {
        return statuses.get(statuses.size() - 1);
    }

    private void waitForStatus(ThingStatus status) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (statuses.isEmpty() || last().getStatus() != status) {
            assertTrue(System.nanoTime() < end, "Status " + status + " not reached: " + statuses);
            TimeUnit.MILLISECONDS.sleep(10);
        }
    }

    private TestHandler createHandler(FakeApi... apis) {
        Bridge bridge = BridgeBuilder.create(new ThingTypeUID("myvaillant", "account"), "test")
                .withConfiguration(new Configuration(Map.of("username", "user@example.org", "password", "secret")))
                .build();
        TestHandler handler = new TestHandler(bridge, apis);
        handler.setCallback((ThingHandlerCallback) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { ThingHandlerCallback.class }, (proxy, method, args) -> {
                    if ("statusUpdated".equals(method.getName()) && args != null
                            && args[1] instanceof ThingStatusInfo info) {
                        statuses.add(info);
                    }
                    return method.getReturnType() == boolean.class ? false : null;
                }));
        return handler;
    }

    private static class TestHandler extends MyVaillantAccountHandler {
        private final FakeApi[] apis;
        private int next = 0;

        TestHandler(Bridge bridge, FakeApi... apis) {
            super(bridge, () -> ZoneId.of("Europe/Berlin"));
            this.apis = apis;
        }

        @Override
        MyVaillantApi createApi(AccountConfiguration config) {
            return apis[next++];
        }
    }

    private static class FakeApi extends MyVaillantApi {
        final CountDownLatch entered = new CountDownLatch(1);
        volatile CountDownLatch release = new CountDownLatch(0);
        volatile @Nullable MyVaillantApiException error;
        volatile boolean closed;
        private final String homes;

        FakeApi(String homes) {
            super("user@example.org", "secret", "vaillant", "germany");
            this.homes = homes;
        }

        void block() {
            release = new CountDownLatch(1);
        }

        @Override
        public void close() {
            closed = true;
            super.close();
        }

        @Override
        public JsonElement getHomes() throws MyVaillantApiException {
            entered.countDown();
            boolean released = false;
            while (!released) {
                try {
                    released = release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    // keep running like a request that has just been answered
                }
            }
            MyVaillantApiException localError = error;
            if (localError != null) {
                throw localError;
            }
            return JsonParser.parseString(homes);
        }

        @Override
        public ControlIdentifier getControlIdentifier(String systemId) {
            return ControlIdentifier.VRC700;
        }

        @Override
        public JsonElement getSystem(String systemId, ControlIdentifier controlIdentifier) {
            return new JsonObject();
        }

        @Override
        public JsonElement getCurrentSystem(String systemId) {
            return new JsonObject();
        }

        @Override
        public @Nullable Boolean getConnectionStatus(String systemId) {
            return true;
        }

        @Override
        public JsonElement getDiagnosticTroubleCodes(String systemId) {
            return new JsonArray();
        }
    }
}
