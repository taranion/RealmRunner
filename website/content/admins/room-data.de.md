---
title: Raumdaten für die Karte
description: Schick Room.Info, sobald ein Spieler einen Raum betritt. Mehr braucht die Karte nicht.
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

| Feld | Bedeutung |
| --- | --- |
| num | Die Nummer des Raums. Sie muss gleich bleiben, denn daran erkennt die Karte den Raum wieder. |
| id | Nimm dies anstelle von `num`, wenn deine Räume Namen oder Pfade statt Nummern haben. |
| name | Der Titel des Raums. |
| zone | Das Gebiet. Jede Zone bekommt eine eigene Karte. `area` geht auch. |
| terrain | Die Art des Geländes. Sie bestimmt die Farbe. `environment` geht auch. |
| details | `indoors` oder `outdoors`. Andere Einträge schaden nicht. |
| exits | Richtung und Nummer des Raums dahinter. |
| coord | Wo die Zone in deiner Welt liegt. |

## Wie Räume ihren Platz finden

Realm Runner folgt den Ausgängen. Ein Raum hinter dem Ausgang `n` wird über dem aktuellen gezeichnet, ein Raum hinter `d` eine Etage tiefer. Koordinaten musst du dafür nicht schicken.

Schick die Nummern der Räume hinter den Ausgängen auch dann, wenn der Spieler noch nicht dort war. Die Karte zeigt sie dann schon vorab. Verrät das ein Geheimnis, lass den Ausgang weg, bis der Spieler ihn gefunden hat.

Das Format folgt dem, was Aardwolf und die Spiele von Iron Realms senden. Server, die dafür gebaut sind, funktionieren deshalb meist ohne Änderung. Einzelheiten stehen in der [Beschreibung des Pakets Room](https://mudstandards.org/gmcp/room) (englisch).
