---
title: Karten lesen
description: Die Karte wächst mit jedem Raum, den du betrittst, sofern das MUD Raumdaten schickt.
weight: 30
---

## Woher die Karte kommt

Realm Runner errät die Räume nicht aus dem Text. Es nutzt die Daten, die der Server nebenher über GMCP schickt. Bleibt die Karte leer, dann schickt das MUD keine.

Räume, die du noch nicht betreten hast, erscheinen, sobald ein Ausgang dorthin führt. Realm Runner speichert die Karte, sie ist also beim nächsten Spielen noch da.

## Auf der Karte bewegen

{{< screenshot src="graph-map" crop="18 101 344 344" alt="Eine Karte aus Quadraten, die durch Linien verbunden sind. Der aktuelle Raum ist gelb umrandet, oben rechts liegen Knöpfe." caption="Der gelbe Rahmen zeigt den Raum, in dem du bist." >}}

Zieh die Karte mit der Maus, um sie zu verschieben, und zoome mit dem Mausrad. Zeigst du auf einen Raum, siehst du seinen Namen und das Gelände.

| Knopf | Was er macht |
| --- | --- |
| + und - | Vergrößert und verkleinert. |
| ⊙ | Holt die Karte zu dir zurück. |
| ▲ und ▼ | Zeigt die Etage darüber oder darunter. |
| ↻ | Ordnet die Räume dieser Etage neu an. |
| ⤢ | Öffnet die Karte in einem eigenen Fenster. |

## Wenn Räume nicht zusammenpassen

Manche MUDs haben Welten, die sich nicht auf ein Raster zeichnen lassen. Du gehst nach Norden, dann nach Süden, und landest woanders. Würde ein neuer Raum auf einem anderen liegen, rückt Realm Runner die übrigen auseinander und schafft Platz.

## Kachelkarten

Einige Server zeichnen deine Umgebung als Bild aus Kacheln. Dann erscheint neben der Karte ein zweiter Reiter namens **Tilemap**.
