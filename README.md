# Rumble (working name)

Toy-robot boxing game for Android, a Kithe product. Private. Test builds only (test-only signing key).

- `engine/`: the fight's rules as plain Java, with 22 automated checks (run on every build). Fight in ring units
  and ticks (60/s); the ring's real size never reaches the rules. Looks (paint, country, robot design) are never read by the rules.
- `app/`: the Android app (0.1, founder Nov 18: you vs the computer, ring on the screen, no camera yet).
  The rules run in Java (`FightRunner`, 60 ticks/s); the 3D page `assets/web/game.html` (three.js r160) draws them
  and reads the thumbs. Kithe opening in `assets/intro/`. Sounds: real CC0 recordings (`assets/LICENSES.md`).
- `look/robot-look.html`: the founder-approved look page (two original 70s-style robots, Round and Square).

Diary on the phone: `Android/data/com.metavitae.rumble/files/rumble.txt` (fights, Lab results, quality changes).
adb test doors: `am start -n com.metavitae.rumble/.GameActivity --ez nointro true [--es go lab|demo]`.
Laptop check of the page without a phone: serve `app/src/main/assets/web/` and open `game.html?mock=1`.

Run the engine checks:

    mkdir -p engine/build/main engine/build/test
    javac -d engine/build/main $(find engine/src/main -name "*.java")
    javac -cp engine/build/main -d engine/build/test engine/src/test/java/com/metavitae/rumble/engine/Tests.java
    java -cp engine/build/main:engine/build/test com.metavitae.rumble.engine.Tests
