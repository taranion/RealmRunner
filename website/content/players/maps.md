---
title: Reading the map
description: The map grows with every room you enter, if the MUD sends room data.
weight: 30
---

## Where the map comes from

Realm Runner does not guess rooms from the text. It uses the data that the server sends beside it over GMCP. If the map stays empty, the MUD does not send any.

Rooms you have not entered yet appear as soon as an exit leads there. Realm Runner stores the map, so it is still there the next time you play.

## Moving around

{{< screenshot src="graph-map" crop="18 101 344 344" alt="A map made of squares joined by lines. The current room has a yellow frame, and buttons lie in the upper right corner." caption="The yellow frame marks the room you are in." >}}

Drag the map to move it, and turn the mouse wheel to zoom. Point at a room to see its name and terrain.

| Button | What it does |
| --- | --- |
| + and - | Zooms in and out. |
| ⊙ | Brings the map back to you. |
| ▲ and ▼ | Shows the floor above or below. |
| ↻ | Arranges the rooms of this floor again. |
| ⤢ | Opens the map in a window of its own. |

## When rooms do not fit

Some MUDs have worlds that cannot be drawn on a grid. You go north, then south, and end up somewhere else. If a new room would land on top of another, Realm Runner moves the others apart to make space.

## Tile maps

Some servers draw your surroundings as a picture made of tiles. In that case a second tab named **Tilemap** appears beside the map.
