---
title: Trigger schreiben
description: Ein Trigger wartet auf einen Text und schickt dann für dich einen Befehl.
weight: 40
---

Lies zuerst die Regeln deines MUDs. Manche erlauben keine Trigger, oder nur, solange du selbst an der Tastatur sitzt.

## Ein erster Trigger

Öffne den Reiter **Triggers** und wähle **+ New**. Ein Trigger braucht ein Muster und einen Befehl.

```
Regex     ^(?<who>\w+) tells you 'hello'$
Command   tell ${who} Hi!
```

Wenn Mira dir „hello“ sagt, schickt Realm Runner `tell Mira Hi!`.

Das Muster ist ein regulärer Ausdruck, wie ihn Java verwendet. Die Teile in Klammern sind Gruppen, und was sie gefunden haben, kannst du im Befehl benutzen:

| Im Befehl | Wird zu |
| --- | --- |
| $0 | Der ganze Text, auf den das Muster passt. |
| $1, $2, … | Die erste Gruppe, die zweite Gruppe und so weiter. |
| ${name} | Die Gruppe mit diesem Namen. |
| $$ | Ein einfaches Dollarzeichen. |

## Vorher ausprobieren

Füge ein Stück Spieltext unter **Test with sample game output** ein. Der Editor zeigt sofort, ob das Muster passt, was jede Gruppe gefunden hat und welcher Befehl abgeschickt würde.

{{< screenshot src="trigger-editor" alt="Der Trigger-Editor mit Feldern für Name, Muster und Befehl. Darunter ein Beispieltext und der Hinweis, dass das Muster passt." caption="Ein Muster kann auch einfacher Text sein. Dieses greift jede Maus an, die hereinkommt." >}}

## Für eine Figur oder für alle

Ein Trigger gehört entweder zur Welt (**World**) oder zu einem Zugang (**Account**). Trigger der Welt gelten für jede Figur, die du dort spielst. Trigger des Zugangs kommen zuerst dran.

Innerhalb einer Liste zählt die Reihenfolge von oben nach unten. **Stop further triggers on match** beendet die Suche bei diesem Trigger.

## Mehr als eine Zeile

Ein Muster sieht normalerweise eine Zeile. Schalte **Multi-line** ein, wenn der Text über mehrere geht, und lege fest, wie viele Zeilen das Muster betrachten darf, von 2 bis 20.
