---
title: What Realm Runner understands
description: Your server needs none of this to be playable. Each protocol it speaks unlocks something in the client.
weight: 10
---

## Connection

Realm Runner connects over Telnet and over WebSocket, both also encrypted: `telnet://`, `telnets://`, `ws://` and `wss://`.

## How the client identifies itself

Asked for its terminal type, Realm Runner answers in this order:

```
Realm Runner
XTERM-TRUECOLOR
MTTS 783
```

[MTTS]({{< relref "standards/mtts" >}}) explains the number.

## Telnet options

| Option | What for |
| --- | --- |
| NAWS | Your server learns the window size, also after every change. |
| CHARSET | Client and server agree on a character set. |
| MTTS, MNES | Name and abilities of the client. |
| GMCP, MSDP | Game data beside the text. |
| MSSP | Facts about your server, such as the number of players. |
| MXP | Commands in the text that can be clicked. |

Sounds in the text (MSP) work without any negotiation.

## GMCP packages

This is what the desktop version shows:

| Package | What the player sees |
| --- | --- |
| Room.Info | The [map]({{< relref "room-data" >}}) grows with every room. |
| Char.Vitals | Bars for health and other values. |
| Char.Items | Inventory and equipment. |
| Comm.Channel | A tab for each channel. |
| Client.Media | Sounds and music. |
| IRE.Tasks | The list of quests. |
| mudstd.resources | Bars with names and colors that you define. |
| mudstd.room.entities | Who and what is in the room. |
| mudstd.tilemap | A [tile map]({{< relref "tile-maps" >}}) in a tab of its own. |

{{< screenshot src="steam-arcana" crop="18 467 344 280" alt="A list with a dog, a bowl, a bucket and a well, each with a picture and buttons such as Examine." caption="What the player sees of mudstd.room.entities." >}}
