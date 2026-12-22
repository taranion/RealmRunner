---
title: Kachelkarten senden
description: Zeig dem Spieler seine Umgebung als Bild, so wie ein Roguelike.
weight: 30
---

Kachelkarten nutzen das GMCP-Paket `mudstd.tilemap`. Die Desktop-Version zeigt sie in einem Reiter namens **Tilemap**. An der Spezifikation wird noch gearbeitet, den aktuellen Stand findest du auf [mudstandards.org](https://mudstandards.org/gmcp/mudstandards_tilemap) (englisch).

{{< screenshot src="steam-arcana" crop="18 101 344 344" alt="Eine Kachelkarte mit einem Haus, einem Hof mit Brunnen und einem Feld." caption="Eine Kachelkarte aus dem MUD Steam Arcana." >}}

## 1. Auf den Client warten

Realm Runner meldet das Paket an und fragt danach die Karte ab:

```
Core.Supports.Add ["mudstd.tilemap 1"]
mudstd.tilemap.request {}
```

## 2. Die Kachelsätze nennen

Ein Kachelsatz ist ein Bild, in dem alle Kacheln gleich groß sind. Der Client lädt es von deinem Webserver.

```
mudstd.tilemap.tilesets {
    "terrain": {
        "url": "https://mud.example/terrain.png",
        "sizeX": 32,
        "sizeY": 32,
        "anim": {}
    }
}
```

## 3. Die Karte beschreiben

`mapWidth` und `mapHeight` geben den sichtbaren Ausschnitt in Kacheln an. `range` sagt, ab welcher Nummer die Kacheln eines Satzes zählen.

```
mudstd.tilemap.info {
    "tileWidth": 32,
    "tileHeight": 32,
    "mapWidth": 3,
    "mapHeight": 3,
    "range": { "1": "terrain" }
}
```

Das schickst du normalerweise einmal je Gebiet.

## 4. Die Kacheln schicken

Eine Liste je Zeile und darin eine Liste je Kachel. Nennt eine Kachel mehrere Nummern, wird die letzte zuoberst gezeichnet. Eine leere Liste bleibt leer.

```
mudstd.tilemap.update {
    "data": [
        [[119], [119], [119]],
        [[119], [10, 42], [119]],
        [[119], [10], []]
    ]
}
```

Schick ein Update, sobald sich im sichtbaren Ausschnitt etwas ändert.
