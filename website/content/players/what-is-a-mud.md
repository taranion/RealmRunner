---
title: What is a MUD?
description: A MUD is a game world that many people enter at the same time, and where everything happens as text.
weight: 10
---

The letters stand for “Multi-User Dungeon”. The first one was written in 1978 at the University of Essex, long before the web. Many MUDs have been running for decades, most of them cost nothing, and nearly all are run by volunteers.

## What it looks like

The server describes where you are. You type what you want to do.

```
The Flooded Archive
Water stands ankle-deep between the shelves.
Exits: north, east, down

> east

You wade east. The shelves here are empty.
```

Every place is a room. Exits connect the rooms, and together they form a world. In the beginning you can keep track of it on paper. Later the [map]({{< relref "maps" >}}) does that for you.

## The most important commands

Most MUDs speak English and accept short forms. These work almost everywhere:

| Command | What happens |
| --- | --- |
| look | Describes the room again. Add a name to look at something more closely. |
| n, s, e, w, u, d | Moves you north, south, east, west, up or down. |
| get, drop | Picks something up or puts it down. |
| inventory | Shows what you carry. |
| say | Speaks to everyone in the same room. |
| help | Opens the help of the MUD. |

## Why use a client?

A plain terminal is enough to try a MUD. A MUD client keeps what you type apart from the text that scrolls by, draws the map, plays sounds and shows your health as a bar. That is what Realm Runner is for.
