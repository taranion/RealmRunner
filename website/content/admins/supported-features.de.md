---
title: Was Realm Runner versteht
description: Dein Server muss nichts davon können, um spielbar zu sein. Jedes Protokoll, das er spricht, schaltet im Client etwas frei.
weight: 10
---

## Verbindung

Realm Runner verbindet sich über Telnet und über WebSocket, jeweils auch verschlüsselt: `telnet://`, `telnets://`, `ws://` und `wss://`.

## So meldet sich der Client

Fragt der Server nach dem Terminaltyp, antwortet Realm Runner der Reihe nach mit:

```
Realm Runner
XTERM-TRUECOLOR
MTTS 783
```

Was die Zahl bedeutet, steht unter [MTTS]({{< relref "standards/mtts" >}}).

## Telnet-Optionen

| Option | Wofür |
| --- | --- |
| NAWS | Dein Server erfährt die Fenstergröße, auch nach jeder Änderung. |
| CHARSET | Client und Server einigen sich auf einen Zeichensatz. |
| MTTS, MNES | Name und Fähigkeiten des Clients. |
| GMCP, MSDP | Spieldaten neben dem Text. |
| MSSP | Angaben zu deinem Server, etwa die Zahl der Spieler. |
| MXP | Anklickbare Befehle im Text. |

Geräusche im Text (MSP) funktionieren ohne vorherige Aushandlung.

## GMCP-Pakete

Das zeigt die Desktop-Version an:

| Paket | Was der Spieler sieht |
| --- | --- |
| Room.Info | Die [Karte]({{< relref "room-data" >}}) wächst mit jedem Raum. |
| Char.Vitals | Balken für Lebenspunkte und andere Werte. |
| Char.Items | Inventar und Ausrüstung. |
| Comm.Channel | Ein eigener Reiter je Kanal. |
| Client.Media | Geräusche und Musik. |
| IRE.Tasks | Die Liste der Quests. |
| mudstd.resources | Balken, deren Namen und Farben du bestimmst. |
| mudstd.room.entities | Wer und was im Raum ist. |
| mudstd.tilemap | Eine [Kachelkarte]({{< relref "tile-maps" >}}) in eigenem Reiter. |

{{< screenshot src="steam-arcana" crop="18 467 344 280" alt="Eine Liste mit Hund, Napf, Eimer und Brunnen, jeweils mit Bild und Knöpfen wie Examine." caption="Das sieht der Spieler von mudstd.room.entities." >}}
