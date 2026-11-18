---
title: "Two-player fight sims must let both players decide from the same moment, or one side wins more"
author: Metavitae
date: 2026-11-18
branch: main
cost: { minutes: 29, tokens: 164900 }
id: l-f881e09a
scope: repo
status: active
src: agent
touches:
  - engine/src/main/java/com/metavitae/rumble/engine/Rules.java
  - engine/src/main/java/com/metavitae/rumble/engine/Looks.java
  - engine/src/main/java/com/metavitae/rumble/engine/Command.java
  - engine/src/main/java/com/metavitae/rumble/engine/Driver.java
  - engine/src/main/java/com/metavitae/rumble/engine/Fighter.java
  - engine/src/main/java/com/metavitae/rumble/engine/Fight.java
  - engine/src/main/java/com/metavitae/rumble/engine/Record.java
  - engine/src/main/java/com/metavitae/rumble/engine/ComputerFighter.java
  - engine/src/main/java/com/metavitae/rumble/engine/Packet.java
  - engine/src/test/java/com/metavitae/rumble/engine/Tests.java
---

## Decided
In Rumble's fight engine both robots' drivers are asked for their commands first, from the same state, and only then are the commands applied. Punches landing on the same tick are judged against the state from before either lands.

## Tried and ruled out
Asking driver A, applying A's commands, then asking driver B: B could see A's new wind-up in the same tick. Together with neighbouring java.util.Random seeds (1, 2, 3...), which start out alike, two equal computer fighters split 56.6% / 43.4% over 4000 fights. After the fix and seed mixing: 49.5% / 50.5%.

## Watch out
Keep a "two equal computer players win about half each" check in every roster game. It catches hidden first-mover bias that no single-rule check shows.

In the code: ~/Rumble engine Fight.step() step 1, ComputerFighter.mix(seed); check "two equal computer fighters win about half each (4000 fights)" in engine Tests.java.
