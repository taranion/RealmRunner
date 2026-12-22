---
title: Realm Runner
lead: "A client for MUDs: online role-playing games made entirely of text."
features:
  title: One room, four helpers
  text: This is what a MUD sends, and this is what Realm Runner does with it.
  items:
    - title: The map draws itself
      text: Every room you enter lands on the map. The server only has to send its room data over GMCP.
      map:
        label: Part of a map with four rooms. You are in the lower left one.
        drawing: |-
          [ ]─[ ]
           │
          [@]─[ ]
      output: |
        The Flooded Archive
        Water stands ankle-deep between the shelves. Someone has moved the lower books up, one row at a time.

        Exits: north, east, down
    - title: You hear where you are
      text: Realm Runner plays sounds and music as soon as the server sends them, over MSP or GMCP.
      output: |
        Somewhere below you, water drips.
        Then it stops dripping.

        <small>» cellar_drip.ogg</small>
    - title: Click instead of typing
      text: Commands that the server sends as links can be clicked. This works with MXP and with the hyperlinks that Mudlet understands.
      output: |
        An old archivist looks up from a ledger.

        <u>look archivist</u>   <u>ask about ledger</u>
    - title: Triggers answer for you
      text: Enter a text pattern and a command. When the text shows up, Realm Runner sends the command.
      output: |
        The water reaches your knees.
        <kbd>&gt; north</kbd>

        You wade north.
---
