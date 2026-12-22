---
title: Room data for the map
description: Send Room.Info whenever a player enters a room. The map needs nothing else.
weight: 20
---

```
Room.Info {
    "num": 4711,
    "name": "The Flooded Archive",
    "zone": "Old Library",
    "terrain": "water",
    "details": ["indoors"],
    "exits": { "n": 4712, "e": 4713, "d": 4720 }
}
```

| Field | Meaning |
| --- | --- |
| num | The number of the room. It must stay the same, because the map recognizes the room by it. |
| id | Use this in place of `num` if your rooms have names or paths and no numbers. |
| name | The title of the room. |
| zone | The area. Each zone gets a map of its own. `area` works as well. |
| terrain | The kind of ground. It decides the color. `environment` works as well. |
| details | `indoors` or `outdoors`. Other entries do no harm. |
| exits | Direction and number of the room behind it. |
| coord | Where the zone lies in your world. |

## How rooms find their place

Realm Runner follows the exits. A room behind the exit `n` is drawn above the current one, a room behind `d` one floor below. You do not have to send coordinates for this.

Send the numbers of the rooms behind the exits, even if the player has not been there. The map then shows them in advance. If that gives away a secret, leave the exit out until the player has found it.

The format follows what Aardwolf and the games of Iron Realms send, so servers built for them usually work unchanged. The [description of the Room package](https://mudstandards.org/gmcp/room) has the details.
