---
title: Clickable commands
description: Turn exits, objects and answers in your text into links.
weight: 40
---

Realm Runner knows two ways: MXP and the hyperlinks of the OSC 8 standard. For new code we suggest OSC 8, because terminals without support simply show the text.

## The link

A link starts with the escape sequence and its target, then comes the visible text, then the end. `ESC` is character 27.

```
ESC]8;;send:look%20archivist ESC\ archivist ESC]8;; ESC\
```

The spaces around `ESC` are here to make it readable. Do not send them. Encode special characters in the target the way you do in a web address, so a space becomes `%20`.

| Target | What a click does |
| --- | --- |
| send: | Sends the command to your server. |
| prompt: | Puts the text into the input line, so that the player can finish it. |
| local: | Does nothing by itself. Use it for links that only open a menu. |
| https:, mailto: | Opens the browser or the mail program. |

Realm Runner shows links with other targets as plain text.

## Tooltip and menu

Both go into `config` behind the command, as JSON in the encoding of a web address. Before encoding it looks like this:

```
send:look archivist?config={
    "tooltip": "Look at the archivist",
    "menu": [
        { "Look": "send:look archivist" },
        { "Ask about the ledger": "send:ask archivist about ledger" }
    ]
}
```

A click on a link with a menu runs the first entry, and a right click opens the menu. So put the main command first. With `local:` as the target, a click opens the menu as well.

The format is the one that [Mudlet describes](https://wiki.mudlet.org/w/Standards:OSC_8_Hyperlinks).

## Ask before you send

The client tells you over NEW-ENVIRON what it supports. The value is `1` for yes.

| Variable | Means |
| --- | --- |
| OSC_HYPERLINKS | Links at all. |
| OSC_HYPERLINKS_SEND | Links with `send:`. |
| OSC_HYPERLINKS_PROMPT | Links with `prompt:`. |
| OSC_HYPERLINKS_LOCAL | Links with `local:`. |
| OSC_HYPERLINKS_TOOLTIP | Tooltips. |
| OSC_HYPERLINKS_MENU | Menus. |

The terminal version reports `0` for all of them.
