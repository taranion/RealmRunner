# RealmRunner_JFX – Longterm Roadmap & ToDo

Dieses Dokument sammelt geplante Features, architektonische Verbesserungen und Ideen für den JavaFX-Client (`RealmRunner_JFX`), gegliedert nach Funktionsbereichen.

---

## 1. JavaFX 27, Theming & Styling Evolution
- [ ] **OS Color Scheme Default:**
  - Standard-Farbschema beim Anwendungsstart via `Platform.getPreferences().getColorScheme()` an das Betriebssystem koppeln (Default für `darkMode`).
  - Optionale Einstellung *"Follow OS Theme"* (automatische Umschaltung, falls kein festes Theme erzwungen wird).
- [ ] **JavaFX 27 Media Queries & Conditional Stylesheets:**
  - Einsatz von `@media (-fx-platform: macos | windows | linux)` in `realmrunner.css` für native Systemschriften (SF Pro, Segoe UI, Roboto) und OS-spezifische Abstände/Scrollbars.
  - Einsatz von `@media (prefers-color-scheme: dark)` für automatisches Styling von Custom-Cards, Canvas-Borders und Statusbars.
  - Test von `@import` mit Conditional Rules zur modularen CSS-Strukturierung.
- [ ] **Erweiterte AtlantaFX Theme-Optionen:**
  - Bereitstellung weiterer AtlantaFX-Themes (z. B. `NordDark`/`NordLight`, `CupertinoDark`/`CupertinoLight`, `Dracula`) zusätzlich zu `Primer`, `Glass` und `Neumorphism` (z. B. im Einstellungsdialog).
  - Anpassbare Akzentfarben (Primary, Success, Danger, Warning).

---

## 2. Rechte Spalte: Tabs & Komponenten
- [ ] **Active Effects View (`ActiveEffectsView`):**
  - Anbindung an GMCP (`mudstd.effects`, `char.status`, `char.afflictions`).
  - Visuelle Darstellung aktiver Buffs/Debuffs mit Icon, Tooltip (Beschreibung), verbleibender Dauer (Timer / Progress-Ring) und Stapelanzahl (Stacks).
- [ ] **Ausrüstung / Equipment – Paperdoll-Ansicht:**
  - Erweiterung des bestehenden `Equipment`-Tabs um eine slot-basierte Paperdoll-Ansicht (Kopf, Brust, Hände, Beine, Haupt-/Nebenhand, Schmuck).
  - Dediziertes Kontextmenü für Slot-Aktionen (über die serverseitigen Aktions-Buttons hinaus).
- [ ] **Charakterstatus & Attribute (`Stats`) – Ergänzungen:**
  - Spezielle Darstellung von Resistenzen, Stufe und detailliertem Erfahrungsbalken (XP to Level) zusätzlich zum bestehenden `Stats`-Tab (`CharTraitsView`).
- [ ] **Quests & Logbuch (`Quests`) – Ergänzungen:**
  - Unterstützung für `mudstd.quest` / `quest.info`.
  - Anzeige von Quest-Geber, Hinweiskette (Clue Chain) und Belohnungsvorschau.
- [ ] **Fähigkeiten / Zauberbuch (`Skills`) – Ergänzungen:**
  - Anbindung an `mudstd.shortcuts` als Schnellzugriffsliste.
  - Cooldown-Timer und Klick-zum-Wirken.

---

## 3. Linke Spalte & Karten-Interaktion
- [ ] **Serverseitige Tilemap-Unterstützung (GraphicMUD):**
  - Implementierung von `mudstd.tilemap` auf dem Server (`TilemapPackage`, `GMCP.java`, Auswertung von `Core.Supports.Add` und `mudstd.tilemap.request`).
  - Bereitstellung von Tilesets (`mudstd.tilemap.tilesets`) und Kartendaten (`mudstd.tilemap.info` / `update`) analog zum BeipMU-Protokoll.
- [ ] **Interaktive Tilemap- und Raumkarten-Steuerung:**
  - **Click-to-Move:** Klick auf einen angrenzenden Raum/Tile sendet die entsprechende Bewegungsrichtung (z. B. `north`, `east`) oder nutzt lokales Pfadfinden.
  - **Zoom & Pan (`TileMapView`):** Mausrad-Zoom und Drag-to-Pan für große Zonen-Tilemaps mit zentrierbarem Spieler-Follow-Modus (in `MapView` bereits vorhanden).
  - **Layer-Umschaltung:** Ein-/Ausblenden von Gitternetz, Raumnamen, Kollisionslayern und Fog-of-War / Erkundungsstatus.
- [ ] **Room Entities (`RoomEntitiesView` / `EntitiesView`):**
  - Filter-Buttons (z. B. "Alle", "Gegner", "NPCs", "Gegenstände", "Spieler").
  - Kontextmenü per Rechtsklick / Long-Press für schnelle Interaktionen (`Take`, `Drop`, `Examine`, `Attack`, `Talk`).
  - Drag & Drop: Gegenstand aus dem Raum direkt ins Inventar ziehen (sendet `get <item>`) und umgekehrt (`drop <item>`).
- [ ] **Szenenansicht aus Raumdaten (ASCII, später optional Grafik):**
  - Idee nach dem Vorbild des MudForge-Clients ("RPG mapper"), aber mit eigener Gestaltung: Jeder Raum des Kartengraphen wird zu einem Block aus mehreren Zellen (z. B. 3×3 bis 5×5), gefüllt mit Gelände-Glyphen passend zu `terrain` aus `Room.Info` (z. B. `~` Wasser, `^` Berge, `"`/`;` Wiese, `&`/`%` Wald, `#` Mauern). Glyphen und Farbtöne pro Zelle deterministisch variieren (Zufallsstartwert = Raum-ID), damit es nicht nach Tabelle aussieht. Der Spieler ist `@`.
  - Figuren aus `MudForge.Map.View/Update` (bereits als `RoomOccupant` an den Räumen) als Buchstaben aus ihrem `icon` darstellen (`wolf` → `w`, `crab` → `c`); Großbuchstaben für Bosse, Farbe nach Art (feindlich, Händler, Spieler, Gruppe).
  - Wetter und Tageszeit aus `MudForge.Map.Env` als Overlay (Regen als schräge Striche, Abdunkeln bei Nacht).
  - Funktioniert auch ohne MudForge-Protokoll bei jedem MUD, das `terrain` sendet (dann ohne Figuren). Zuordnung eigener Geländenamen über `MudForge.Map.Terrains` (wird bereits dekodiert) oder Stichwortsuche.
  - Farben aus dem aktiven AtlantaFX-Theme ableiten, kein fester dunkler Hintergrund. Baustein: vorhandene `TileMapView`.
  - **Ausbaustufe Grafik:** Sprite-Pakete (Gelände-Kacheln, Figuren) statt Glyphen. Benötigt eigene oder frei lizenzierte Pixel-Art; die Grafiken von MudForge dürfen nicht verwendet werden.
  - Beispiel:
    ```
    MudForge.Map.Env {"hour":8,"sun":3,"sky":2,"wind":5}
    MudForge.Map.View {"range":[12,12],"ents":[[646073743430,3715,1,1,"a hunting hound","wolf","dog"],[646077384860,3716,1,1,"the failed knight","humanoid"]],"doors":[]}
    room.info {"num": 3713, "name": "An Untidy Bedroom", "zone": "Castle of Malachai", "terrain": "inside", "exits": { "e": 3711}}
    ```
- [ ] **Server-Wegweiser auf der Karte (`Char.Helper.Route`, Rogue MUD):**
  - Der Server schickt eine Route zum nächsten Ziel (z. B. Tutorial- oder Quest-Ziel) als Liste von Raumpfaden. Diese Räume und Ausgänge auf der Karte hervorheben (`RoomNode.route` / `ExitLink.route` existieren bereits) und Ziel (`label`) sowie Grund (`why`) anzeigen.
  - Die Raumpfade entsprechen der `id` aus `Room.Info`; die Karte kennt sie dank Alias-Auflösung (`MapGraph.getRoom()` findet Räume über Pfad und `num`).
  - Bei `"arrived":1` bzw. `"steps":0` Hervorhebung entfernen. Optional: `first_step` als Klick-zum-Gehen anbieten.
  - Beispiel unterwegs:
    ```
    Char.Helper.Route {"route":["/realms/loralei/aurin/rooms/room60","/realms/loralei/aurin/rooms/room59"],"kind":"arrival","steps":1,"path":"/realms/loralei/aurin/rooms/room59","first_step":"south","why":"Arrival in Aurin","label":"Explorer's Guild Armory"}
    ```
  - Beispiel am Ziel:
    ```
    Char.Helper.Route {"arrived":1,"kind":"guide","steps":0,"path":"/realms/loralei/aurin/rooms/room115","why":"Levels to take","label":"Master Toren"}
    ```

---

## 4. Layout, Docking & UI-Flexibilität
- [ ] **Einklappbare & Skalierbare Spalten:**
  - `SplitPane`-Unterstützung oder Collapse-Buttons für linke und rechte Spalte, um bei kleineren Monitoren oder im Vollbildmodus die Terminalbreite zu maximieren.
  - Speichern und Wiederherstellen der Spaltenbreiten pro Server-Profil.
- [ ] **Docking-System für UI-Panels (`MUDDockPane` / `MUDFrame`):**
  - Freies Verschieben, Abdocken (Floating Windows) oder Tab-Gruppieren von Map, Entities, Effects und Terminal (derzeit nur für serverseitige Frames/Webviews).
- [ ] **Zen-Modus / Vollbild-Terminal:**
  - Hotkey (z. B. `F11`), um alle Seitenleisten auszublenden und ein immersives Vollbild-Terminal zu bieten.

---

## 5. Terminal & Textdarstellung
- [ ] **Schrift- & Layout-Einstellungen:**
  - Einstellungsoptionen für Monospace-Schriftart, Schriftgröße, Zeilenabstand und Cursor-Blinken.
  - Unterstützung für moderne Programmier-Fonts mit Ligaturen (z. B. JetBrains Mono, Fira Code).
- [ ] **Scrollback & Suche:**
  - Schnelle Textsuche im Terminal-Verlauf (`Ctrl+F`) mit Hervorhebung der Treffer.
  - Split-Screen-Historie: Lesen älterer Zeilen, während der Live-Output unten weiterläuft.
- [ ] **Inline-Grafiken & Sixel / Media-Protokolle:**
  - Unterstützung für Server-Inline-Bilder (Sixel / iTerm2 Graphic Protocol) direkt im Terminal-Stream.
- [ ] **Farboptionen für Kanäle & Inline-Farbcodes:**
  - Einstellung (pro Server-Profil), um die Übersetzung MUD-eigener Farbcodes abzuschalten (`InlineColorCodes` in MUDClient-Base; z. B. `$x196`, `$c`, `$R`, `$w` bei Dark Wizardry). Nützlich, falls ein MUD `$` anders verwendet und Text verfälscht würde.
  - Die vorhandene Option zum Entfernen von ANSI-Farben in Kanälen (`channelsStripANSIProperty()` in `MUDSessionUserInterfaceJFX`) im Einstellungsdialog anbieten. Derzeit hat sie keine Bedienoberfläche und steht fest auf `false` (Farben werden angezeigt).
  - Beispiel:
    ```
    comm.channel { "chan": "gossip", "msg": "$x238[$x196D$x202I$x208SC$x214O$x220R$x228D$x238] $x238[$x135G$x171OS$x135SI$x099P$x238] $cDemon: Welcome valares$w  ", "player": "Valares" }
    ```
- [ ] **Automatische URL-Erkennung im Klartext:**
  - Automatische Erkennung und Verlinkung von URLs im normalen Terminal-Text ohne MXP-/OSC-8-Markup (MXP- und OSC-8-Hyperlinks inkl. Hover-Card und Kontextmenü sind über `MUDLinkController` bereits umgesetzt).

---

## 6. Audio, Musik & Soundeffekte
- [ ] **Audio-Mixer im Einstellungsdialog:**
  - Getrennte Lautstärkeregler für Hintergrundmusik (`BGM`), Soundeffekte (`SFX`), Umgebungsgeräusche (`Ambience`) und Sprachausgabe (`TTS`).
- [ ] **Sanftes Audio-Fading:**
  - Cross-Fade beim Zonenwechsel oder Musikwechsel zur Vermeidung harter Übergänge.
- [ ] **Client Media Cache Management:**
  - Speicherplatzverwaltung für heruntergeladene Soundeffekte und Musikstücke (`MSP` / `ClientMedia`).

---

## 7. Profile, Makros & Eingabehilfen
- [ ] **Makro-, Alias- & Trigger-Manager:**
  - Grafischer Editor für Text-Aliase (z. B. `k` -> `kill rat`), Trigger mit Aktionen/Soundeffekten und Numpad-Bewegungsbelegung.
- [ ] **Server-Profil-Manager:**
  - Detaillierte Profileinstellungen für GMCP-Paketauswahl, Zeichensatzkodierung (UTF-8 / ISO-8859-1), Auto-Login und Übersetzungseinstellungen.
- [ ] **Barrierefreiheit & TTS-Feintuning:**
  - Stimmenauswahl (Voice ID, Sprechgeschwindigkeit, Tonhöhe) im Einstellungsmenü für `AutoTTS`.
  - Filteroptionen für TTS (z. B. nur Chat-Kanäle vorlesen, Kampf-Spam überspringen).
