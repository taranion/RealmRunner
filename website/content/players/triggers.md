---
title: Writing triggers
description: A trigger waits for a text and then sends a command for you.
weight: 40
---

Read the rules of your MUD first. Some do not allow triggers, or only while you sit at the keyboard.

## A first trigger

Open the **Triggers** tab and choose **+ New**. A trigger needs a pattern and a command.

```
Regex     ^(?<who>\w+) tells you 'hello'$
Command   tell ${who} Hi!
```

When Mira tells you “hello”, Realm Runner sends `tell Mira Hi!`.

The pattern is a regular expression, as used in Java. The parts in parentheses are groups, and the command can use what they caught:

| In the command | Becomes |
| --- | --- |
| $0 | The whole text that matched. |
| $1, $2, … | The first group, the second group and so on. |
| ${name} | The group with this name. |
| $$ | A plain dollar sign. |

## Test it before you use it

Paste a piece of game output into **Test with sample game output**. The editor shows at once whether the pattern matches, what each group caught and which command would be sent.

{{< screenshot src="trigger-editor" alt="The trigger editor with fields for name, pattern and command. Below them a sample text and the note that the pattern matches." caption="A pattern can also be plain text. This one attacks every mouse that comes in." >}}

## For one character or for all

Triggers belong either to the **World** or to one **Account**. World triggers apply to every character you play there. Account triggers run first.

Within a list, the order counts from top to bottom. **Stop further triggers on match** ends the search at this trigger.

## More than one line

A pattern normally sees one line. Turn on **Multi-line** if the text spans several, and set how many lines the pattern may look at, from 2 to 20.
