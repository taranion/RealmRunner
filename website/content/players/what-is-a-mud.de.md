---
title: Was ist ein MUD?
description: Ein MUD ist eine Spielwelt, die viele Leute gleichzeitig betreten und in der alles als Text passiert.
weight: 10
---

Die Abkürzung steht für „Multi-User Dungeon“. Das erste entstand 1978 an der Universität von Essex, lange vor dem Web. Viele MUDs laufen seit Jahrzehnten, die meisten kosten nichts, und fast alle werden von Freiwilligen betrieben.

## So sieht das aus

Der Server beschreibt, wo du bist. Du tippst, was du tun willst.

```
The Flooded Archive
Water stands ankle-deep between the shelves.
Exits: north, east, down

> east

You wade east. The shelves here are empty.
```

Jeder Ort ist ein Raum. Räume sind durch Ausgänge verbunden, und zusammen ergeben sie eine Welt. Am Anfang kannst du sie noch auf Papier mitzeichnen. Später übernimmt das die [Karte]({{< relref "maps" >}}).

## Die wichtigsten Befehle

Die meisten MUDs sprechen Englisch und verstehen Abkürzungen. Diese hier funktionieren fast überall:

| Befehl | Was passiert |
| --- | --- |
| look | Beschreibt den Raum noch einmal. Mit einem Namen dahinter siehst du genauer hin. |
| n, s, e, w, u, d | Bewegt dich nach Norden, Süden, Osten, Westen, oben oder unten. |
| get, drop | Hebt etwas auf oder legt es ab. |
| inventory | Zeigt, was du bei dir hast. |
| say | Spricht zu allen im selben Raum. |
| help | Öffnet die Hilfe des MUDs. |

In deutschsprachigen MUDs heißen die Befehle anders, dort hilft meist `hilfe` weiter.

## Wozu ein eigener Client?

Zum Ausprobieren reicht ein einfaches Terminal. Ein MUD-Client trennt aber deine Eingabe vom laufenden Text, zeichnet die Karte mit, spielt Geräusche ab und zeigt Lebenspunkte als Balken. Dafür ist Realm Runner da.
