# myVAILLANT Binding

Unofficial binding that connects Vaillant heat pumps and boilers (and the branded variants from Saunier Duval, Bulex,
Glow-worm and DemirDöküm) through the myVAILLANT cloud – the same cloud the myVAILLANT app uses.

It is a Java port of the Home Assistant integration
[mypyllant-component](https://github.com/signalkraft/mypyllant-component) and its library
[myPyllant](https://github.com/signalkraft/myPyllant) (MIT license).
It was developed and tested with a **Vaillant flexoTHERM exclusive** heat pump, a **multiMATIC VRC 700** controller
and a **sensoNET VR 921** gateway on openHAB 5.2.5.

> **Note:** The myVAILLANT API is not officially documented or supported by Vaillant. It may change at any time.
> Use at your own risk.

German documentation: [README_de.md](README_de.md).

## Requirements

- An internet gateway that works with the myVAILLANT app: sensoNET VR 921 or myVAILLANT connect VR 940f
- A system controller supported by the app: sensoCOMFORT VRC 720, sensoHOME (API flavour "TLI") or
  multiMATIC VRC 700 (API flavour "VRC700"). Systems without a supported controller (e.g. boiler only) appear as
  read-only `system` with online state, energy values and fault codes; "scf"/iQconnect systems are skipped.
- A myVAILLANT account (e-mail address and password of the app)
- openHAB 5.2

## Installation

Download `org.openhab.binding.myvaillant-<version>.jar` from the
[releases](https://github.com/simon-scherer/openhab-binding-vaillant/releases) and copy it into the `addons` folder of
openHAB.

## Versioning

The binding has its own version number (e.g. 0.1.9), independent of the openHAB version: the third digit for fixes, the
second for new features. Each release states the openHAB version it was built for. When replacing the JAR, remove
the old `org.openhab.binding.myvaillant-*.jar` from the `addons` folder first, otherwise openHAB may load both versions.

## Supported Things

| Thing type | Description                                                                      |
|------------|----------------------------------------------------------------------------------|
| `account`  | Bridge: login to the myVAILLANT cloud, polls all systems of the account          |
| `system`   | Whole system: outdoor temperature, water pressure, away mode, faults, energy     |
| `zone`     | Heating zone: room temperature, operating mode, setpoints, quick veto            |
| `circuit`  | Heating circuit: flow temperatures, heating curve                                |
| `dhw`      | Domestic hot water cylinder: temperature, setpoint, mode, boost                  |

## Discovery

After the `account` bridge is online, all systems, zones, heating circuits and hot water cylinders appear in the
inbox.

## Thing Configuration

### `account` Bridge

| Name                    | Type    | Description                                                                    | Default    |
|-------------------------|---------|--------------------------------------------------------------------------------|------------|
| `email`                 | text    | E-mail address of the myVAILLANT account                                       | (required) |
| `password`              | text    | Password of the myVAILLANT account                                             | (required) |
| `brand`                 | text    | `vaillant`, `sdbg` (Saunier Duval), `bulex`, `glow-worm`, `demirdokum`         | `vaillant` |
| `country`               | text    | Country of the account, e.g. `germany`, `austria`                              | `germany`  |
| `refreshInterval`       | integer | Polling interval of the system state in seconds (min. 60)                      | 300        |
| `energyRefreshInterval` | integer | Energy statistics in minutes; 1440 = once a day at 01:30, 0 = disabled         | 1440       |

#### API quota

Vaillant limits the number of API calls per account. The quota is shared with the myVAILLANT app and every other
integration that uses the same account (e.g. Home Assistant). When the quota is exhausted, Vaillant answers with
`Out of call volume quota. Quota will be replenished in hh:mm:ss`; the binding then pauses until that time and shows
it in the thing status.

To stay within the quota the binding

- reads the system state every `refreshInterval` seconds,
- reads homes, connection status, device information and fault codes only every 30 minutes,
- reads the energy statistics once a day at 01:30 (the energy endpoint has a particularly small quota). The
  "yesterday" channels then contain the complete previous day; the "today" channels only the first hours of the day.

After rejected credentials the binding waits 15 minutes before it tries again, to avoid locking the account.

### `system`, `zone`, `circuit`, `dhw`

| Name                | Thing            | Description                                                          | Default      |
|---------------------|------------------|----------------------------------------------------------------------|--------------|
| `systemId`          | all              | ID of the system (set by discovery)                                  |              |
| `index`             | zone/circuit/dhw | Index of the zone / circuit / cylinder                               | 0 (dhw: 255) |
| `awayDurationDays`  | system           | Duration of the away mode when switched on                           | 365          |
| `awaySetpoint`      | system           | Room temperature in away mode (VRC 700 only)                         | 15           |
| `quickVetoDuration` | zone             | Duration of a quick veto in hours                                    | 3            |
| `allowChanges`      | circuit          | Allow changing heating curve, minimum flow temperature, heat limit   | false        |

With `allowChanges=false` (default) commands to `heatingCurve`, `minFlowTemperature` and `heatDemandLimit` are
ignored and logged, so these installer settings cannot be changed by accident from a UI or a rule.

## Channels

### `system`

| Channel                        | Type               | RW | Description                                   |
|--------------------------------|--------------------|----|-----------------------------------------------|
| `online`                       | Switch             | R  | Gateway connected to the cloud                |
| `outdoorTemperature`           | Number:Temperature | R  | Outdoor temperature                           |
| `outdoorTemperatureAverage24h` | Number:Temperature | R  | Outdoor temperature, 24 h average             |
| `waterPressure`                | Number:Pressure    | R  | System water pressure                         |
| `systemFlowTemperature`        | Number:Temperature | R  | System flow temperature (not with VRC 700)    |
| `energyManagerState`           | String             | R  | `STANDBY`, `HEATING`, `DHW`, `COOLING`        |
| `awayMode`                     | Switch             | RW | Away / holiday mode                           |
| `awayModeEnd`                  | DateTime           | R  | End of the away mode                          |
| `troubleCodeActive`            | Switch             | R  | At least one fault is reported                |
| `troubleCodes`                 | String             | R  | Active fault codes                            |
| `energyConsumedHeating`        | Number:Energy      | R  | Electricity used for heating today            |
| `energyConsumedDhw`            | Number:Energy      | R  | Electricity used for hot water today          |
| `energyEnvironmentHeating`     | Number:Energy      | R  | Environmental energy for heating today        |
| `energyEnvironmentDhw`         | Number:Energy      | R  | Environmental energy for hot water today      |
| `energyGeneratedHeating`       | Number:Energy      | R  | Heat generated for heating today              |
| `energyGeneratedDhw`           | Number:Energy      | R  | Heat generated for hot water today            |
| `copToday`                     | Number             | R  | Heat generated / electricity consumed today   |
| `energyConsumedYesterday`      | Number:Energy      | R  | Electricity yesterday (heating + hot water)   |
| `energyEnvironmentYesterday`   | Number:Energy      | R  | Environmental energy yesterday                |
| `energyGeneratedYesterday`     | Number:Energy      | R  | Heat generated yesterday                      |
| `copYesterday`                 | Number             | R  | Performance factor yesterday                  |

Environmental energy is calculated as heat generated minus electricity consumed (this saves API calls).

### `zone`

| Channel                | Type                 | RW | Description                                                         |
|------------------------|----------------------|----|---------------------------------------------------------------------|
| `currentTemperature`   | Number:Temperature   | R  | Room temperature (only with a room sensor in the controller)        |
| `currentHumidity`      | Number:Dimensionless | R  | Room humidity                                                       |
| `desiredTemperature`   | Number:Temperature   | R  | Room temperature the zone currently heats to                        |
| `heatingState`         | String               | R  | `IDLE`, `HEATING_UP`, `COOLING_DOWN`                                |
| `specialFunction`      | String               | R  | `NONE`, `QUICK_VETO`, `HOLIDAY`, `SYSTEM_OFF`, `ONE_DAY_HOLIDAY`, ... |
| `heatingMode`          | String               | RW | `TIME_CONTROLLED`, `MANUAL`, `OFF` (VRC 700: `AUTO`, `DAY`, `SET_BACK`, `OFF`) |
| `manualSetpoint`       | Number:Temperature   | RW | Temperature in manual mode (VRC 700: day temperature)               |
| `setBackTemperature`   | Number:Temperature   | RW | Set back temperature                                                |
| `quickVeto`            | Switch               | RW | Quick veto active; ON starts one with the current target, OFF ends it |
| `quickVetoTemperature` | Number:Temperature   | RW | Sending a value starts or changes a quick veto                      |
| `quickVetoEnd`         | DateTime             | R  | End of the quick veto                                               |
| `coolingMode`          | String               | RW | Cooling operating mode (systems with cooling only)                  |

The selectable operating modes adapt to the controller automatically.

### `circuit`

| Channel              | Type               | RW | Description                                  |
|----------------------|--------------------|----|----------------------------------------------|
| `circuitState`       | String             | R  | `HEATING`, `COOLING`, `STANDBY`              |
| `flowTemperature`    | Number:Temperature | R  | Current flow temperature                     |
| `flowSetpoint`       | Number:Temperature | R  | Requested flow temperature                   |
| `heatingCurve`       | Number             | RW | Heating curve (needs `allowChanges`)         |
| `minFlowTemperature` | Number:Temperature | RW | Minimum flow temperature (needs `allowChanges`) |
| `maxFlowTemperature` | Number:Temperature | R  | Maximum flow temperature                     |
| `heatDemandLimit`    | Number:Temperature | RW | No heating above this outdoor temperature (needs `allowChanges`) |
| `calculatedState`    | String             | R  | State reported by the energy manager         |
| `coolingAllowed`     | Switch             | R  | Cooling allowed for this circuit             |

### `dhw`

| Channel              | Type               | RW | Description                                          |
|----------------------|--------------------|----|------------------------------------------------------|
| `currentTemperature` | Number:Temperature | R  | Cylinder temperature                                 |
| `setpoint`           | Number:Temperature | RW | Hot water setpoint (not accepted during a boost)     |
| `operationMode`      | String             | RW | `TIME_CONTROLLED`, `MANUAL`, `OFF` (VRC 700: `AUTO`, `DAY`, `OFF`) |
| `boost`              | Switch             | RW | One-time heating of the cylinder                     |
| `specialFunction`    | String             | R  | `REGULAR`, `CYLINDER_BOOST`, ...                     |

Changes are applied by the cloud with a delay; the binding refreshes the data 10 seconds after each command.

## Full Example

Complete example files (things, items, a MainUI page and a MAP transformation with German labels) are in
[doc/examples](doc/examples).

### `vaillant.things`

```java
Bridge myvaillant:account:home "myVAILLANT" [ email="me@example.com", password="secret", country="germany" ] {
    Thing system  heating "Heating System" [ systemId="<system id>" ]
    Thing zone    zone1   "Zone 1"         [ systemId="<system id>", index=0 ]
    Thing circuit hc1     "Circuit 1"      [ systemId="<system id>", index=0 ]
    Thing dhw     dhw     "Hot Water"      [ systemId="<system id>", index=255 ]
}
```

### `vaillant.items`

```java
Number:Temperature Vaillant_Outdoor     "Outdoor [%.1f °C]"         { channel="myvaillant:system:home:heating:outdoorTemperature" }
Number:Pressure    Vaillant_Pressure    "Pressure [%.1f bar]"       { channel="myvaillant:system:home:heating:waterPressure", unit="bar" }
Switch             Vaillant_Away        "Away"                      { channel="myvaillant:system:home:heating:awayMode" }
Number:Energy      Vaillant_PowerYday   "Electricity yesterday [%.2f kWh]" { channel="myvaillant:system:home:heating:energyConsumedYesterday", unit="kWh" }
Number             Vaillant_COPYday     "Performance factor yesterday [%.2f]" { channel="myvaillant:system:home:heating:copYesterday" }
String             Vaillant_Mode        "Mode"                      { channel="myvaillant:zone:home:zone1:heatingMode" }
Number:Temperature Vaillant_DhwTemp     "Hot water [%.0f °C]"       { channel="myvaillant:dhw:home:dhw:currentTemperature" }
Number:Temperature Vaillant_DhwSetpoint "Hot water target [%.0f °C]" { channel="myvaillant:dhw:home:dhw:setpoint" }
Switch             Vaillant_DhwBoost    "Hot water boost"           { channel="myvaillant:dhw:home:dhw:boost" }
```

## Troubleshooting

Enable debug logging in the console with `log:set DEBUG org.openhab.binding.myvaillant` (or in MainUI under
Settings → Add-on Settings → myVAILLANT Binding → Log level).

- "Login failed" / CONFIGURATION_ERROR: check e-mail, password, brand and country. The credentials are the same as in
  the myVAILLANT app.
- "Vaillant API quota exhausted": another app or integration probably uses the same account too often (e.g. Home
  Assistant with a short update interval). The binding resumes automatically.
- A channel stays `UNDEF`: the system does not report that value (e.g. room temperature without a room sensor in the
  controller, system flow temperature with a VRC 700).
- The "today" energy channels show small values during the day: by default the energy statistics are read only once
  a day at 01:30; use the "yesterday" channels.

## Credits

- [signalkraft/myPyllant](https://github.com/signalkraft/myPyllant) and
  [signalkraft/mypyllant-component](https://github.com/signalkraft/mypyllant-component) (MIT license) for the API
  knowledge.
