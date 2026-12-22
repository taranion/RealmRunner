---
title: Realm Runner
lead: "Ein Client für MUDs: Online-Rollenspiele, die ganz aus Text bestehen."
screenshot:
  src: steam-arcana
  small: 18 101 344 646
  alt: Das Fenster von Realm Runner. Links eine Kachelkarte mit Haus und Hof, darunter die Dinge in der Nähe mit Knöpfen zum Ansehen. In der Mitte der Text des Spiels, rechts eine Liste mit Quests.
  caption: Realm Runner im MUD Steam Arcana.
features:
  title: Ein Raum, vier Handgriffe
  text: Das schickt ein MUD, und das macht Realm Runner daraus.
  items:
    - title: Die Karte zeichnet sich selbst
      text: Jeder Raum, den du betrittst, landet auf der Karte. Dafür muss der Server nur seine Raumdaten per GMCP mitschicken.
      map:
        label: Ausschnitt einer Karte mit vier Räumen. Du bist im Raum unten links.
        drawing: |-
          [ ]─[ ]
           │
          [@]─[ ]
      output: |
        The Flooded Archive
        Water stands ankle-deep between the shelves. Someone has moved the lower books up, one row at a time.

        Exits: north, east, down
    - title: Du hörst, wo du bist
      text: Geräusche und Musik spielt Realm Runner ab, sobald der Server sie schickt, über MSP oder über GMCP.
      output: |
        Somewhere below you, water drips.
        Then it stops dripping.

        <small>» cellar_drip.ogg</small>
    - title: Klicken statt tippen
      text: Befehle, die der Server als Link sendet, kannst du anklicken. Das funktioniert mit MXP und mit den Hyperlinks, die auch Mudlet versteht.
      output: |
        An old archivist looks up from a ledger.

        <u>look archivist</u>   <u>ask about ledger</u>
    - title: Trigger reagieren für dich
      text: Gib ein Textmuster und einen Befehl an. Taucht der Text auf, schickt Realm Runner den Befehl ab.
      output: |
        The water reaches your knees.
        <kbd>&gt; north</kbd>

        You wade north.
---
