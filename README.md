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

| Thing type | Description                                                                        |
| ---------- | ---------------------------------------------------------------------------------- |
| `account`  | Bridge: login to the myVAILLANT cloud, polls all systems of the account            |
| `system`   | Bridge: one system, outdoor temperature, water pressure, away mode, faults, energy |
| `zone`     | Heating zone: room temperature, operating mode, setpoints, quick veto              |
| `circuit`  | Heating circuit: flow temperatures, heating curve                                  |
| `dhw`      | Domestic hot water cylinder: temperature, setpoint, mode, boost                    |

## Discovery

After the `account` bridge is online, its systems appear in the inbox. After a `system` bridge has been added, its
zones, heating circuits and hot water cylinders appear in the inbox.

## Naming

Thing types, channels and parameters follow the openHAB naming convention (channels in `lower-case-hyphen`,
parameters in `camelCase`) and use the same names as the official myVAILLANT binding of openHAB 5.3 wherever both
bindings provide the same value. That binding only supports sensoCOMFORT (VRC 720) controllers; this one also
supports the multiMATIC VRC 700. Both use the binding ID `myvaillant`, so only one of them can be installed.

## Thing Configuration

### `account` Bridge

| Name                       | Type    | Description                                                            | Default    |
| -------------------------- | ------- | ---------------------------------------------------------------------- | ---------- |
| `username`                 | text    | E-mail address of the myVAILLANT account                               | (required) |
| `password`                 | text    | Password of the myVAILLANT account                                     | (required) |
| `brand`                    | text    | `vaillant`, `sdbg` (Saunier Duval), `bulex`, `glow-worm`, `demirdokum` | `vaillant` |
| `country`                  | text    | Country of the account, e.g. `germany`, `austria`                      | `germany`  |
| `refreshInterval`          | integer | Polling interval of the system state in seconds (min. 60)              | 300        |
| `energyRefreshInterval`    | integer | Energy statistics in minutes; 1440 = once a day at 01:30, 0 = disabled | 1440       |
| `quickVetoDurationInHours` | decimal | Duration of a quick veto in hours                                      | 3          |
| `holidayDurationInDays`    | integer | Duration of the away mode when switched on                             | 365        |
| `holidaySetpoint`          | decimal | Room temperature in away mode (VRC 700 only)                           | 15         |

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

### `system` Bridge

| Name       | Type | Description                         |
| ---------- | ---- | ----------------------------------- |
| `systemId` | text | ID of the system (set by discovery) |

### `zone`, `circuit`, `dhw`

| Name           | Thing            | Description                                                        | Default      |
| -------------- | ---------------- | ------------------------------------------------------------------ | ------------ |
| `index`        | zone/circuit/dhw | Index of the zone / circuit / cylinder                             | 0 (dhw: 255) |
| `allowChanges` | circuit          | Allow changing heating curve, minimum flow temperature, heat limit | false        |

With `allowChanges=false` (default) commands to `heating-curve`, `min-flow-temperature-setpoint` and
`heat-demand-limited-by-outside-temperature` are ignored and logged, so these installer settings cannot be changed by
accident from a UI or a rule.

## Channels

### `system`

| Channel                           | Type               | RW  | Description                                 |
| --------------------------------- | ------------------ | --- | ------------------------------------------- |
| `online`                          | Switch             | R   | Gateway connected to the cloud              |
| `outdoor-temperature`             | Number:Temperature | R   | Outdoor temperature                         |
| `outdoor-temperature-average-24h` | Number:Temperature | R   | Outdoor temperature, 24 h average           |
| `water-pressure`                  | Number:Pressure    | R   | System water pressure                       |
| `system-flow-temperature`         | Number:Temperature | R   | System flow temperature (not with VRC 700)  |
| `energy-manager-state`            | String             | R   | `STANDBY`, `HEATING`, `DHW`, `COOLING`      |
| `holiday`                         | Switch             | RW  | Away / holiday mode                         |
| `holiday-end`                     | DateTime           | R   | End of the away mode                        |
| `has-trouble-codes`               | Switch             | R   | At least one fault is reported              |
| `trouble-codes`                   | String             | R   | Active fault codes                          |
| `energy-consumed-heating`         | Number:Energy      | R   | Electricity used for heating today          |
| `energy-consumed-dhw`             | Number:Energy      | R   | Electricity used for hot water today        |
| `energy-environment-heating`      | Number:Energy      | R   | Environmental energy for heating today      |
| `energy-environment-dhw`          | Number:Energy      | R   | Environmental energy for hot water today    |
| `energy-generated-heating`        | Number:Energy      | R   | Heat generated for heating today            |
| `energy-generated-dhw`            | Number:Energy      | R   | Heat generated for hot water today          |
| `cop-today`                       | Number             | R   | Heat generated / electricity consumed today |
| `energy-consumed-yesterday`       | Number:Energy      | R   | Electricity yesterday (heating + hot water) |
| `energy-environment-yesterday`    | Number:Energy      | R   | Environmental energy yesterday              |
| `energy-generated-yesterday`      | Number:Energy      | R   | Heat generated yesterday                    |
| `cop-yesterday`                   | Number             | R   | Performance factor yesterday                |

Environmental energy is calculated as heat generated minus electricity consumed (this saves API calls).

### `zone`

| Channel                             | Type                 | RW  | Description                                                                    |
| ----------------------------------- | -------------------- | --- | ------------------------------------------------------------------------------ |
| `current-room-temperature`          | Number:Temperature   | R   | Room temperature (only with a room sensor in the controller)                   |
| `current-room-humidity`             | Number:Dimensionless | R   | Room humidity                                                                  |
| `desired-room-temperature-setpoint` | Number:Temperature   | R   | Room temperature the zone currently heats to                                   |
| `heating-state`                     | String               | R   | `IDLE`, `HEATING_UP`, `COOLING_DOWN`                                           |
| `current-special-function`          | String               | R   | `NONE`, `QUICK_VETO`, `HOLIDAY`, `SYSTEM_OFF`, `ONE_DAY_HOLIDAY`, ...          |
| `operation-mode-heating`            | String               | RW  | `TIME_CONTROLLED`, `MANUAL`, `OFF` (VRC 700: `AUTO`, `DAY`, `SET_BACK`, `OFF`) |
| `manual-mode-setpoint-heating`      | Number:Temperature   | RW  | Temperature in manual mode (VRC 700: day temperature)                          |
| `set-back-temperature`              | Number:Temperature   | RW  | Set back temperature                                                           |
| `quick-veto`                        | Switch               | RW  | Quick veto active; ON starts one with the current target, OFF ends it          |
| `quick-veto-temperature`            | Number:Temperature   | RW  | Sending a value starts or changes a quick veto                                 |
| `quick-veto-end`                    | DateTime             | R   | End of the quick veto                                                          |
| `operation-mode-cooling`            | String               | RW  | Cooling operating mode (systems with cooling only)                             |

The selectable operating modes adapt to the controller automatically.

### `circuit`

| Channel                                      | Type               | RW  | Description                                                      |
| -------------------------------------------- | ------------------ | --- | ---------------------------------------------------------------- |
| `circuit-state`                              | String             | R   | `HEATING`, `COOLING`, `STANDBY`                                  |
| `current-flow-temperature`                   | Number:Temperature | R   | Current flow temperature                                         |
| `flow-temperature-setpoint`                  | Number:Temperature | R   | Requested flow temperature                                       |
| `heating-curve`                              | Number             | RW  | Heating curve (needs `allowChanges`)                             |
| `min-flow-temperature-setpoint`              | Number:Temperature | RW  | Minimum flow temperature (needs `allowChanges`)                  |
| `max-flow-temperature-setpoint`              | Number:Temperature | R   | Maximum flow temperature                                         |
| `heat-demand-limited-by-outside-temperature` | Number:Temperature | RW  | No heating above this outdoor temperature (needs `allowChanges`) |
| `calculated-energy-manager-state`            | String             | R   | State reported by the energy manager                             |
| `cooling-allowed`                            | Switch             | R   | Cooling allowed for this circuit                                 |

### `dhw`

| Channel                    | Type               | RW  | Description                                                        |
| -------------------------- | ------------------ | --- | ------------------------------------------------------------------ |
| `current-temperature`      | Number:Temperature | R   | Cylinder temperature                                               |
| `tapping-setpoint`         | Number:Temperature | RW  | Hot water setpoint (not accepted during a boost)                   |
| `operation-mode`           | String             | RW  | `TIME_CONTROLLED`, `MANUAL`, `OFF` (VRC 700: `AUTO`, `DAY`, `OFF`) |
| `boost`                    | Switch             | RW  | One-time heating of the cylinder                                   |
| `current-special-function` | String             | R   | `REGULAR`, `CYLINDER_BOOST`, ...                                   |

Changes are applied by the cloud with a delay; the binding refreshes the data 10 seconds after each command.

## Full Example

Complete example files (things, items, a MainUI page and a MAP transformation with German labels) are in
[doc/examples](doc/examples).

### `vaillant.things`

```java
Bridge myvaillant:account:home "myVAILLANT" [ username="me@example.com", password="secret", country="germany" ] {
    Bridge system heating "Heating System" [ systemId="<system id>" ] {
        Thing zone    zone1 "Zone 1"    [ index=0 ]
        Thing circuit hc1   "Circuit 1" [ index=0 ]
        Thing dhw     dhw   "Hot Water" [ index=255 ]
    }
}
```

### `vaillant.items`

```java
Number:Temperature Vaillant_Outdoor     "Outdoor [%.1f °C]"         { channel="myvaillant:system:home:heating:outdoor-temperature" }
Number:Pressure    Vaillant_Pressure    "Pressure [%.1f bar]"       { channel="myvaillant:system:home:heating:water-pressure", unit="bar" }
Switch             Vaillant_Away        "Away"                      { channel="myvaillant:system:home:heating:holiday" }
Number:Energy      Vaillant_PowerYday   "Electricity yesterday [%.2f kWh]" { channel="myvaillant:system:home:heating:energy-consumed-yesterday", unit="kWh" }
Number             Vaillant_COPYday     "Performance factor yesterday [%.2f]" { channel="myvaillant:system:home:heating:cop-yesterday" }
String             Vaillant_Mode        "Mode"                      { channel="myvaillant:zone:home:heating:zone1:operation-mode-heating" }
Number:Temperature Vaillant_DhwTemp     "Hot water [%.0f °C]"       { channel="myvaillant:dhw:home:heating:dhw:current-temperature" }
Number:Temperature Vaillant_DhwSetpoint "Hot water target [%.0f °C]" { channel="myvaillant:dhw:home:heating:dhw:tapping-setpoint" }
Switch             Vaillant_DhwBoost    "Hot water boost"           { channel="myvaillant:dhw:home:heating:dhw:boost" }
```

## Upgrading from 0.1.x

Version 0.2.0 renamed channels and parameters (see [Naming](#naming)) and made `system` a bridge. Replace the things
file (`email` → `username`, children inside the `system` bridge without `systemId`, quick veto and away mode settings
on the account) and the channel links of the items. The item names don't change, so persisted history is kept.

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
