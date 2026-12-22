---
title: Sending tile maps
description: Show the surroundings of the player as a picture, the way a roguelike does.
weight: 30
---

Tile maps use the GMCP package `mudstd.tilemap`. The desktop version shows them in a tab named **Tilemap**. The specification is still being worked on, and [mudstandards.org](https://mudstandards.org/gmcp/mudstandards_tilemap) has the current state.

{{< screenshot src="steam-arcana" crop="18 101 344 344" alt="A tile map with a cottage, a yard with a well and a field." caption="A tile map from the MUD Steam Arcana." >}}

## 1. Wait for the client

Realm Runner announces the package and then asks for the map:

```
Core.Supports.Add ["mudstd.tilemap 1"]
mudstd.tilemap.request {}
```

## 2. Name the tile sets

A tile set is one image with all tiles of the same size. The client loads it from your web server.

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

## 3. Describe the map

`mapWidth` and `mapHeight` give the visible part in tiles. `range` says from which number on the tiles of a set count.

```
mudstd.tilemap.info {
    "tileWidth": 32,
    "tileHeight": 32,
    "mapWidth": 3,
    "mapHeight": 3,
    "range": { "1": "terrain" }
}
```

You usually send this once for each area.

## 4. Send the tiles

One list for each row, and in it one list for each tile. If a tile lists several numbers, the last one is drawn on top. An empty list stays blank.

```
mudstd.tilemap.update {
    "data": [
        [[119], [119], [119]],
        [[119], [10, 42], [119]],
        [[119], [10], []]
    ]
}
```

Send an update whenever something in the visible part changes.
