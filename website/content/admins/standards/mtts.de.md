---
title: MTTS
description: Über den Mud Terminal Type Standard erfährt dein Server, was der Client darstellen kann.
weight: 10
---

MTTS nutzt die Telnet-Option TERMINAL-TYPE. Dein Server fragt mehrmals hintereinander und bekommt jedes Mal eine andere Antwort.

| Frage | Antwort von Realm Runner | Bedeutung |
| --- | --- | --- |
| Erste | Realm Runner | Der Name des Clients. |
| Zweite | XTERM-TRUECOLOR | Die Art des Terminals. |
| Dritte | MTTS 783 | Die Fähigkeiten, zu einer Zahl addiert. |

## Was 783 bedeutet

| Wert | Fähigkeit |
| --- | --- |
| 1 | ANSI-Farben |
| 2 | VT100-Steuerzeichen |
| 4 | UTF-8 |
| 8 | 256 Farben |
| 256 | True Color |
| 512 | MNES, Angaben zum Client über NEW-ENVIRON |

Prüfe jede Fähigkeit einzeln (`wert & 256`) und vergleiche nicht die ganze Zahl. Sie ändert sich, wenn Realm Runner etwas Neues lernt.

Die vollständige Liste steht in der [Beschreibung von MTTS](https://mudstandards.org/mud/mtts) (englisch).
