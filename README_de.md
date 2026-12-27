# myVAILLANT Binding (inoffiziell)

Inoffizielles openHAB-Binding für Vaillant-Wärmepumpen und -Heizgeräte (sowie die Schwestermarken Saunier Duval,
Bulex, Glow-worm und DemirDöküm) über die myVAILLANT-Cloud – dieselbe Cloud, die auch die myVAILLANT-App nutzt.

Das Binding ist eine Java-Portierung der Home-Assistant-Integration
[mypyllant-component](https://github.com/signalkraft/mypyllant-component) und ihrer Bibliothek
[myPyllant](https://github.com/signalkraft/myPyllant) (MIT-Lizenz).
Entwickelt und getestet mit einer **Vaillant flexoTHERM exclusive**, einem **multiMATIC VRC 700** und einem
**sensoNET VR 921** unter openHAB 5.2.5.

> **Hinweis:** Die myVAILLANT-API ist von Vaillant weder dokumentiert noch offiziell freigegeben und kann sich
> jederzeit ändern. Nutzung auf eigenes Risiko.

English documentation: [README.md](README.md).

## Voraussetzungen

- Internetmodul, das mit der myVAILLANT-App funktioniert: sensoNET VR 921 oder myVAILLANT connect VR 940f
- Regler, der von der App unterstützt wird: sensoCOMFORT VRC 720, sensoHOME (API-Variante „TLI“) oder
  multiMATIC VRC 700 (API-Variante „VRC700“). Anlagen ohne unterstützten Regler (z. B. nur Heizgerät) erscheinen
  als reines Lese-`system` mit Online-Status, Energiewerten und Fehlercodes; „scf“/iQconnect-Anlagen werden
  übersprungen.
- myVAILLANT-Konto (E-Mail-Adresse und Passwort der App)
- openHAB 5.2

## Installation

`org.openhab.binding.myvaillant-<version>.jar` unter
[Releases](https://github.com/simon-scherer/openhab-binding-vaillant/releases) herunterladen und in den Ordner
`addons` von openHAB kopieren.

## Versionierung

Das Binding hat eine eigene Versionsnummer (z. B. 0.1.9), unabhängig von der openHAB-Version: die dritte Stelle für
Fehlerbehebungen, die zweite für neue Funktionen. Bei jedem Release steht dabei, für welche openHAB-Version es
gebaut wurde. Beim Aktualisieren zuerst die alte `org.openhab.binding.myvaillant-*.jar` aus dem Ordner `addons` löschen, sonst lädt openHAB
unter Umständen beide Versionen.

## Things

| Thing     | Beschreibung                                                                                |
| --------- | ------------------------------------------------------------------------------------------- |
| `account` | Bridge: Anmeldung an der myVAILLANT-Cloud, fragt alle Anlagen des Kontos ab                 |
| `system`  | Bridge: eine Anlage mit Außentemperatur, Wasserdruck, Abwesenheit, Störungen, Energiewerten |
| `zone`    | Heizzone: Raumtemperatur, Betriebsart, Solltemperaturen, Quick Veto                         |
| `circuit` | Heizkreis: Vorlauftemperaturen, Heizkurve                                                   |
| `dhw`     | Warmwasserspeicher: Temperatur, Sollwert, Betriebsart, Boost                                |

Sobald die `account`-Bridge online ist, erscheinen ihre Anlagen im Posteingang (Inbox). Ist eine `system`-Bridge
angelegt, erscheinen deren Zonen, Heizkreise und Warmwasserspeicher. Alternativ lassen sich alle Things per
`.things`-Datei anlegen (siehe Beispiele).

## Namen

Thing-Typen, Kanäle und Parameter folgen der Namenskonvention von openHAB (Kanäle in `klein-mit-bindestrich`,
Parameter in `camelCase`) und heißen wie im offiziellen myVAILLANT-Binding von openHAB 5.3, wo beide Bindings
denselben Wert liefern. Das offizielle Binding unterstützt nur sensoCOMFORT-Regler (VRC 720), dieses auch den
multiMATIC VRC 700. Beide nutzen die Binding-ID `myvaillant`, deshalb darf nur eines von beiden installiert sein.

## Einrichtung

### `account`

| Parameter                  | Beschreibung                                                           | Standard   |
| -------------------------- | ---------------------------------------------------------------------- | ---------- |
| `username`                 | E-Mail-Adresse des myVAILLANT-Kontos                                   | (Pflicht)  |
| `password`                 | Passwort des myVAILLANT-Kontos                                         | (Pflicht)  |
| `brand`                    | `vaillant`, `sdbg` (Saunier Duval), `bulex`, `glow-worm`, `demirdokum` | `vaillant` |
| `country`                  | Land des Kontos, z. B. `germany`, `austria`                            | `germany`  |
| `refreshInterval`          | Abfrageintervall des Anlagenzustands in Sekunden (min. 60)             | 300        |
| `energyRefreshInterval`    | Energiestatistik in Minuten; 1440 = einmal täglich um 01:30, 0 = aus   | 1440       |
| `quickVetoDurationInHours` | Dauer eines Quick Veto in Stunden                                      | 3          |
| `holidayDurationInDays`    | Dauer der Abwesenheit beim Einschalten in Tagen                        | 365        |
| `holidaySetpoint`          | Raumtemperatur während der Abwesenheit (nur VRC 700)                   | 15         |

#### API-Kontingent

Vaillant begrenzt die Zahl der API-Aufrufe pro Konto. Das Kontingent teilen sich die myVAILLANT-App und alle anderen
Anbindungen mit demselben Konto (z. B. Home Assistant). Ist es aufgebraucht, antwortet Vaillant mit
`Out of call volume quota. Quota will be replenished in hh:mm:ss`; das Binding pausiert dann bis zu diesem Zeitpunkt
und zeigt ihn im Thing-Status an.

Um im Kontingent zu bleiben,

- liest das Binding den Anlagenzustand alle `refreshInterval` Sekunden,
- Anlagenliste, Verbindungsstatus, Geräteinformationen und Fehlercodes nur alle 30 Minuten,
- die Energiestatistik einmal täglich um 01:30 (dieser Endpunkt hat ein besonders kleines Kontingent). Die
  „gestern“-Kanäle enthalten dann den vollständigen Vortag, die „heute“-Kanäle nur die ersten Stunden des Tages.

Nach abgelehnten Zugangsdaten wartet das Binding 15 Minuten, bevor es es erneut versucht, damit das Konto nicht
gesperrt wird.

### `system`

| Parameter  | Beschreibung                                   |
| ---------- | ---------------------------------------------- |
| `systemId` | ID der Anlage (wird von der Discovery gesetzt) |

### `zone`, `circuit`, `dhw`

| Parameter      | Thing            | Beschreibung                                                    | Standard     |
| -------------- | ---------------- | --------------------------------------------------------------- | ------------ |
| `index`        | zone/circuit/dhw | Index der Zone / des Heizkreises / des Speichers                | 0 (dhw: 255) |
| `allowChanges` | circuit          | Änderungen an Heizkurve, Mindestvorlauf und Heizgrenze erlauben | false        |

Mit `allowChanges=false` (Standard) werden Befehle an `heating-curve`, `min-flow-temperature-setpoint` und
`heat-demand-limited-by-outside-temperature` ignoriert und protokolliert. So lassen sich diese
Fachhandwerker-Einstellungen nicht versehentlich über die Oberfläche oder eine Regel verstellen.

## Kanäle

### `system`

| Kanal                             | Typ                | RW  | Beschreibung                           |
| --------------------------------- | ------------------ | --- | -------------------------------------- |
| `online`                          | Switch             | R   | Internetmodul mit der Cloud verbunden  |
| `outdoor-temperature`             | Number:Temperature | R   | Außentemperatur                        |
| `outdoor-temperature-average-24h` | Number:Temperature | R   | Außentemperatur, 24-h-Mittel           |
| `water-pressure`                  | Number:Pressure    | R   | Wasserdruck der Anlage                 |
| `system-flow-temperature`         | Number:Temperature | R   | Systemvorlauf (nicht beim VRC 700)     |
| `energy-manager-state`            | String             | R   | `STANDBY`, `HEATING`, `DHW`, `COOLING` |
| `holiday`                         | Switch             | RW  | Abwesenheit / Urlaub                   |
| `holiday-end`                     | DateTime           | R   | Ende der Abwesenheit                   |
| `has-trouble-codes`               | Switch             | R   | Mindestens eine Störung gemeldet       |
| `trouble-codes`                   | String             | R   | Aktive Fehlercodes                     |
| `energy-consumed-heating`         | Number:Energy      | R   | Strom Heizen heute                     |
| `energy-consumed-dhw`             | Number:Energy      | R   | Strom Warmwasser heute                 |
| `energy-environment-heating`      | Number:Energy      | R   | Umweltenergie Heizen heute             |
| `energy-environment-dhw`          | Number:Energy      | R   | Umweltenergie Warmwasser heute         |
| `energy-generated-heating`        | Number:Energy      | R   | Wärme Heizen heute                     |
| `energy-generated-dhw`            | Number:Energy      | R   | Wärme Warmwasser heute                 |
| `cop-today`                       | Number             | R   | Arbeitszahl heute (Wärme / Strom)      |
| `energy-consumed-yesterday`       | Number:Energy      | R   | Strom gestern (Heizen + Warmwasser)    |
| `energy-environment-yesterday`    | Number:Energy      | R   | Umweltenergie gestern                  |
| `energy-generated-yesterday`      | Number:Energy      | R   | Wärme gestern                          |
| `cop-yesterday`                   | Number             | R   | Arbeitszahl gestern                    |

Die Umweltenergie wird als Wärme minus Strom berechnet (das spart API-Aufrufe).

### `zone`

| Kanal                               | Typ                  | RW  | Beschreibung                                                                   |
| ----------------------------------- | -------------------- | --- | ------------------------------------------------------------------------------ |
| `current-room-temperature`          | Number:Temperature   | R   | Raumtemperatur (nur mit Raumfühler im Regler)                                  |
| `current-room-humidity`             | Number:Dimensionless | R   | Luftfeuchtigkeit                                                               |
| `desired-room-temperature-setpoint` | Number:Temperature   | R   | Aktuelle Solltemperatur der Zone                                               |
| `heating-state`                     | String               | R   | `IDLE`, `HEATING_UP`, `COOLING_DOWN`                                           |
| `current-special-function`          | String               | R   | `NONE`, `QUICK_VETO`, `HOLIDAY`, `SYSTEM_OFF`, `ONE_DAY_HOLIDAY`, …            |
| `operation-mode-heating`            | String               | RW  | `TIME_CONTROLLED`, `MANUAL`, `OFF` (VRC 700: `AUTO`, `DAY`, `SET_BACK`, `OFF`) |
| `manual-mode-setpoint-heating`      | Number:Temperature   | RW  | Temperatur im manuellen Betrieb (VRC 700: Tagtemperatur)                       |
| `set-back-temperature`              | Number:Temperature   | RW  | Absenktemperatur                                                               |
| `quick-veto`                        | Switch               | RW  | Quick Veto aktiv; ON startet mit der aktuellen Solltemperatur, OFF beendet     |
| `quick-veto-temperature`            | Number:Temperature   | RW  | Ein Wert startet oder ändert ein Quick Veto                                    |
| `quick-veto-end`                    | DateTime             | R   | Ende des Quick Veto                                                            |
| `operation-mode-cooling`            | String               | RW  | Betriebsart Kühlen (nur Anlagen mit Kühlung)                                   |

Die auswählbaren Betriebsarten passen sich automatisch an den Regler an.

### `circuit`

| Kanal                                        | Typ                | RW  | Beschreibung                                         |
| -------------------------------------------- | ------------------ | --- | ---------------------------------------------------- |
| `circuit-state`                              | String             | R   | `HEATING`, `COOLING`, `STANDBY`                      |
| `current-flow-temperature`                   | Number:Temperature | R   | Aktuelle Vorlauftemperatur                           |
| `flow-temperature-setpoint`                  | Number:Temperature | R   | Vorlauf-Solltemperatur                               |
| `heating-curve`                              | Number             | RW  | Heizkurve (benötigt `allowChanges`)                  |
| `min-flow-temperature-setpoint`              | Number:Temperature | RW  | Mindestvorlauftemperatur (benötigt `allowChanges`)   |
| `max-flow-temperature-setpoint`              | Number:Temperature | R   | Maximale Vorlauftemperatur                           |
| `heat-demand-limited-by-outside-temperature` | Number:Temperature | RW  | Heizgrenze Außentemperatur (benötigt `allowChanges`) |
| `calculated-energy-manager-state`            | String             | R   | Zustand laut Energiemanager                          |
| `cooling-allowed`                            | Switch             | R   | Kühlen für diesen Heizkreis erlaubt                  |

### `dhw`

| Kanal                      | Typ                | RW  | Beschreibung                                                       |
| -------------------------- | ------------------ | --- | ------------------------------------------------------------------ |
| `current-temperature`      | Number:Temperature | R   | Speichertemperatur                                                 |
| `tapping-setpoint`         | Number:Temperature | RW  | Warmwasser-Sollwert (während eines Boosts nicht möglich)           |
| `operation-mode`           | String             | RW  | `TIME_CONTROLLED`, `MANUAL`, `OFF` (VRC 700: `AUTO`, `DAY`, `OFF`) |
| `boost`                    | Switch             | RW  | Einmalige Speicherladung                                           |
| `current-special-function` | String             | R   | `REGULAR`, `CYLINDER_BOOST`, …                                     |

Änderungen übernimmt die Cloud mit Verzögerung; das Binding liest die Daten 10 Sekunden nach jedem Befehl neu.

## Beispieldateien

Im Ordner [doc/examples](doc/examples):

- `vaillant.things` – Konto und alle Things (Zugangsdaten und `<SYSTEM_ID>` ersetzen)
- `vaillant.items` – alle Kanäle als Items mit Gruppen und semantischen Tags
- `vaillant.map` – deutsche Texte für Zustände und Betriebsarten (nach `conf/transform` kopieren)
- `vaillant-page.yaml` – MainUI-Seite „Heizung Vaillant“ (Einstellungen → Seiten → + → Code-Ansicht einfügen)

## Umstieg von 0.1.x

Mit 0.2.0 wurden Kanäle und Parameter umbenannt (siehe [Namen](#namen)), und `system` ist jetzt eine Bridge.
Things-Datei ersetzen (`email` → `username`, Zone/Heizkreis/Warmwasser innerhalb der `system`-Bridge ohne
`systemId`, Quick-Veto- und Abwesenheits-Einstellungen am Konto) und in den Items die Kanal-Verknüpfungen
anpassen. Die Item-Namen ändern sich nicht, die Historie bleibt also erhalten.

## Fehlersuche

Debug-Protokoll in der Konsole mit `log:set DEBUG org.openhab.binding.myvaillant` einschalten (oder in MainUI unter
Einstellungen → Add-on-Einstellungen → myVAILLANT Binding → Log-Level).

- „Login failed“ / CONFIGURATION_ERROR: E-Mail, Passwort, Marke und Land prüfen – es sind dieselben Zugangsdaten
  wie in der myVAILLANT-App.
- „Vaillant API quota exhausted“: Eine andere App oder Anbindung fragt mit demselben Konto zu oft ab (z. B. Home
  Assistant mit kurzem Intervall). Das Binding macht danach automatisch weiter.
- Ein Kanal bleibt `UNDEF`: Die Anlage liefert diesen Wert nicht (z. B. Raumtemperatur ohne Raumfühler im Regler,
  Systemvorlauf beim VRC 700).
- Die „heute“-Energiewerte sind tagsüber klein: Standardmäßig wird die Energiestatistik nur einmal täglich um 01:30
  gelesen – dafür gibt es die „gestern“-Kanäle.

## Danksagung

- [signalkraft/myPyllant](https://github.com/signalkraft/myPyllant) und
  [signalkraft/mypyllant-component](https://github.com/signalkraft/mypyllant-component) (MIT-Lizenz) für das Wissen
  über die API.
