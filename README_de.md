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

| Thing     | Beschreibung                                                                    |
|-----------|---------------------------------------------------------------------------------|
| `account` | Bridge: Anmeldung an der myVAILLANT-Cloud, fragt alle Anlagen des Kontos ab     |
| `system`  | Anlage: Außentemperatur, Wasserdruck, Abwesenheit, Störungen, Energiewerte      |
| `zone`    | Heizzone: Raumtemperatur, Betriebsart, Solltemperaturen, Quick Veto             |
| `circuit` | Heizkreis: Vorlauftemperaturen, Heizkurve                                       |
| `dhw`     | Warmwasserspeicher: Temperatur, Sollwert, Betriebsart, Boost                    |

Sobald die `account`-Bridge online ist, erscheinen alle Anlagen, Zonen, Heizkreise und Warmwasserspeicher im
Posteingang (Inbox). Alternativ lassen sich alle Things per `.things`-Datei anlegen (siehe Beispiele).

## Einrichtung

### `account`

| Parameter               | Beschreibung                                                                          | Standard   |
|-------------------------|---------------------------------------------------------------------------------------|------------|
| `email`                 | E-Mail-Adresse des myVAILLANT-Kontos                                                  | (Pflicht)  |
| `password`              | Passwort des myVAILLANT-Kontos                                                        | (Pflicht)  |
| `brand`                 | `vaillant`, `sdbg` (Saunier Duval), `bulex`, `glow-worm`, `demirdokum`                | `vaillant` |
| `country`               | Land des Kontos, z. B. `germany`, `austria`                                           | `germany`  |
| `refreshInterval`       | Abfrageintervall des Anlagenzustands in Sekunden (min. 60)                            | 300        |
| `energyRefreshInterval` | Energiestatistik in Minuten; 1440 = einmal täglich um 01:30, 0 = aus                  | 1440       |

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

### `system`, `zone`, `circuit`, `dhw`

| Parameter           | Thing            | Beschreibung                                                          | Standard      |
|---------------------|------------------|-----------------------------------------------------------------------|---------------|
| `systemId`          | alle             | ID der Anlage (wird von der Discovery gesetzt)                        |               |
| `index`             | zone/circuit/dhw | Index der Zone / des Heizkreises / des Speichers                      | 0 (dhw: 255)  |
| `awayDurationDays`  | system           | Dauer der Abwesenheit beim Einschalten in Tagen                       | 365           |
| `awaySetpoint`      | system           | Raumtemperatur während der Abwesenheit (nur VRC 700)                  | 15            |
| `quickVetoDuration` | zone             | Dauer eines Quick Veto in Stunden                                     | 3             |
| `allowChanges`      | circuit          | Änderungen an Heizkurve, Mindestvorlauf und Heizgrenze erlauben       | false         |

Mit `allowChanges=false` (Standard) werden Befehle an `heatingCurve`, `minFlowTemperature` und `heatDemandLimit`
ignoriert und protokolliert. So lassen sich diese Fachhandwerker-Einstellungen nicht versehentlich über die
Oberfläche oder eine Regel verstellen.

## Kanäle

### `system`

| Kanal                          | Typ                | RW | Beschreibung                                  |
|--------------------------------|--------------------|----|-----------------------------------------------|
| `online`                       | Switch             | R  | Internetmodul mit der Cloud verbunden         |
| `outdoorTemperature`           | Number:Temperature | R  | Außentemperatur                               |
| `outdoorTemperatureAverage24h` | Number:Temperature | R  | Außentemperatur, 24-h-Mittel                  |
| `waterPressure`                | Number:Pressure    | R  | Wasserdruck der Anlage                        |
| `systemFlowTemperature`        | Number:Temperature | R  | Systemvorlauf (nicht beim VRC 700)            |
| `energyManagerState`           | String             | R  | `STANDBY`, `HEATING`, `DHW`, `COOLING`        |
| `awayMode`                     | Switch             | RW | Abwesenheit / Urlaub                          |
| `awayModeEnd`                  | DateTime           | R  | Ende der Abwesenheit                          |
| `troubleCodeActive`            | Switch             | R  | Mindestens eine Störung gemeldet              |
| `troubleCodes`                 | String             | R  | Aktive Fehlercodes                            |
| `energyConsumedHeating`        | Number:Energy      | R  | Strom Heizen heute                            |
| `energyConsumedDhw`            | Number:Energy      | R  | Strom Warmwasser heute                        |
| `energyEnvironmentHeating`     | Number:Energy      | R  | Umweltenergie Heizen heute                    |
| `energyEnvironmentDhw`         | Number:Energy      | R  | Umweltenergie Warmwasser heute                |
| `energyGeneratedHeating`       | Number:Energy      | R  | Wärme Heizen heute                            |
| `energyGeneratedDhw`           | Number:Energy      | R  | Wärme Warmwasser heute                        |
| `copToday`                     | Number             | R  | Arbeitszahl heute (Wärme / Strom)             |
| `energyConsumedYesterday`      | Number:Energy      | R  | Strom gestern (Heizen + Warmwasser)           |
| `energyEnvironmentYesterday`   | Number:Energy      | R  | Umweltenergie gestern                         |
| `energyGeneratedYesterday`     | Number:Energy      | R  | Wärme gestern                                 |
| `copYesterday`                 | Number             | R  | Arbeitszahl gestern                           |

Die Umweltenergie wird als Wärme minus Strom berechnet (das spart API-Aufrufe).

### `zone`

| Kanal                  | Typ                  | RW | Beschreibung                                                        |
|------------------------|----------------------|----|---------------------------------------------------------------------|
| `currentTemperature`   | Number:Temperature   | R  | Raumtemperatur (nur mit Raumfühler im Regler)                       |
| `currentHumidity`      | Number:Dimensionless | R  | Luftfeuchtigkeit                                                    |
| `desiredTemperature`   | Number:Temperature   | R  | Aktuelle Solltemperatur der Zone                                    |
| `heatingState`         | String               | R  | `IDLE`, `HEATING_UP`, `COOLING_DOWN`                                |
| `specialFunction`      | String               | R  | `NONE`, `QUICK_VETO`, `HOLIDAY`, `SYSTEM_OFF`, `ONE_DAY_HOLIDAY`, … |
| `heatingMode`          | String               | RW | `TIME_CONTROLLED`, `MANUAL`, `OFF` (VRC 700: `AUTO`, `DAY`, `SET_BACK`, `OFF`) |
| `manualSetpoint`       | Number:Temperature   | RW | Temperatur im manuellen Betrieb (VRC 700: Tagtemperatur)            |
| `setBackTemperature`   | Number:Temperature   | RW | Absenktemperatur                                                    |
| `quickVeto`            | Switch               | RW | Quick Veto aktiv; ON startet mit der aktuellen Solltemperatur, OFF beendet |
| `quickVetoTemperature` | Number:Temperature   | RW | Ein Wert startet oder ändert ein Quick Veto                         |
| `quickVetoEnd`         | DateTime             | R  | Ende des Quick Veto                                                 |
| `coolingMode`          | String               | RW | Betriebsart Kühlen (nur Anlagen mit Kühlung)                        |

Die auswählbaren Betriebsarten passen sich automatisch an den Regler an.

### `circuit`

| Kanal                | Typ                | RW | Beschreibung                                         |
|----------------------|--------------------|----|------------------------------------------------------|
| `circuitState`       | String             | R  | `HEATING`, `COOLING`, `STANDBY`                      |
| `flowTemperature`    | Number:Temperature | R  | Aktuelle Vorlauftemperatur                           |
| `flowSetpoint`       | Number:Temperature | R  | Vorlauf-Solltemperatur                               |
| `heatingCurve`       | Number             | RW | Heizkurve (benötigt `allowChanges`)                  |
| `minFlowTemperature` | Number:Temperature | RW | Mindestvorlauftemperatur (benötigt `allowChanges`)   |
| `maxFlowTemperature` | Number:Temperature | R  | Maximale Vorlauftemperatur                           |
| `heatDemandLimit`    | Number:Temperature | RW | Heizgrenze Außentemperatur (benötigt `allowChanges`) |
| `calculatedState`    | String             | R  | Zustand laut Energiemanager                          |
| `coolingAllowed`     | Switch             | R  | Kühlen für diesen Heizkreis erlaubt                  |

### `dhw`

| Kanal                | Typ                | RW | Beschreibung                                           |
|----------------------|--------------------|----|--------------------------------------------------------|
| `currentTemperature` | Number:Temperature | R  | Speichertemperatur                                     |
| `setpoint`           | Number:Temperature | RW | Warmwasser-Sollwert (während eines Boosts nicht möglich) |
| `operationMode`      | String             | RW | `TIME_CONTROLLED`, `MANUAL`, `OFF` (VRC 700: `AUTO`, `DAY`, `OFF`) |
| `boost`              | Switch             | RW | Einmalige Speicherladung                               |
| `specialFunction`    | String             | R  | `REGULAR`, `CYLINDER_BOOST`, …                         |

Änderungen übernimmt die Cloud mit Verzögerung; das Binding liest die Daten 10 Sekunden nach jedem Befehl neu.

## Beispieldateien

Im Ordner [doc/examples](doc/examples):

- `vaillant.things` – Konto und alle Things (Zugangsdaten und `<SYSTEM_ID>` ersetzen)
- `vaillant.items` – alle Kanäle als Items mit Gruppen und semantischen Tags
- `vaillant.map` – deutsche Texte für Zustände und Betriebsarten (nach `conf/transform` kopieren)
- `vaillant-page.yaml` – MainUI-Seite „Heizung Vaillant“ (Einstellungen → Seiten → + → Code-Ansicht einfügen)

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
