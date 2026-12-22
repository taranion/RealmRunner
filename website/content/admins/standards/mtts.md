---
title: MTTS
description: The Mud Terminal Type Standard tells your server what the client can display.
weight: 10
---

MTTS uses the telnet option TERMINAL-TYPE. Your server asks several times in a row and gets a different answer each time.

| Question | Answer of Realm Runner | Meaning |
| --- | --- | --- |
| First | Realm Runner | The name of the client. |
| Second | XTERM-TRUECOLOR | The kind of terminal. |
| Third | MTTS 783 | The abilities, added up as a number. |

## What 783 means

| Value | Ability |
| --- | --- |
| 1 | ANSI colors |
| 2 | VT100 control codes |
| 4 | UTF-8 |
| 8 | 256 colors |
| 256 | True color |
| 512 | MNES, client data over NEW-ENVIRON |

Test each ability on its own (`value & 256`) and do not compare the whole number. It changes when Realm Runner learns something new.

The full list is in the [description of MTTS](https://mudstandards.org/mud/mtts).
