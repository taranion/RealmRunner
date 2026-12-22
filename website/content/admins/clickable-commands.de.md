---
title: Anklickbare Befehle
description: Mach Ausgänge, Gegenstände und Antworten in deinem Text zu Links.
weight: 40
---

Realm Runner kennt zwei Wege: MXP und die Hyperlinks nach dem Standard OSC 8. Für neuen Code empfehlen wir OSC 8, denn Terminals, die es nicht kennen, zeigen einfach den Text.

## Der Link

Ein Link beginnt mit der Escape-Sequenz und dem Ziel, dann folgt der sichtbare Text, dann das Ende. `ESC` ist das Zeichen 27.

```
ESC]8;;send:look%20archivist ESC\ archivist ESC]8;; ESC\
```

Die Leerzeichen um `ESC` dienen nur der Lesbarkeit. Schick sie nicht mit. Sonderzeichen im Ziel kodierst du wie in einer Webadresse, ein Leerzeichen wird also zu `%20`.

| Ziel | Was ein Klick macht |
| --- | --- |
| send: | Schickt den Befehl an deinen Server. |
| prompt: | Schreibt den Text in die Eingabezeile, damit der Spieler ihn ergänzen kann. |
| local: | Macht von sich aus nichts. Gedacht für Links, die nur ein Menü öffnen. |
| https:, mailto: | Öffnet den Browser oder das Mailprogramm. |

Links mit anderen Zielen zeigt Realm Runner als normalen Text.

## Tooltip und Menü

Beides kommt hinter dem Befehl in `config`, als JSON und kodiert wie in einer Webadresse. Vor dem Kodieren sieht das so aus:

```
send:look archivist?config={
    "tooltip": "Look at the archivist",
    "menu": [
        { "Look": "send:look archivist" },
        { "Ask about the ledger": "send:ask archivist about ledger" }
    ]
}
```

Hat ein Link ein Menü, führt ein Klick den ersten Eintrag aus, und ein Rechtsklick öffnet das Menü. Stell den wichtigsten Befehl also nach vorn. Mit `local:` als Ziel öffnet auch der einfache Klick das Menü.

Das Format ist dasselbe, das [Mudlet beschreibt](https://wiki.mudlet.org/w/Standards:OSC_8_Hyperlinks) (englisch).

## Erst fragen, dann senden

Über NEW-ENVIRON sagt dir der Client, was er unterstützt. Der Wert `1` heißt ja.

| Variable | Bedeutung |
| --- | --- |
| OSC_HYPERLINKS | Links überhaupt. |
| OSC_HYPERLINKS_SEND | Links mit `send:`. |
| OSC_HYPERLINKS_PROMPT | Links mit `prompt:`. |
| OSC_HYPERLINKS_LOCAL | Links mit `local:`. |
| OSC_HYPERLINKS_TOOLTIP | Tooltips. |
| OSC_HYPERLINKS_MENU | Menüs. |

Die Terminal-Version meldet für alle `0`.
