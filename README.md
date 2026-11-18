# Rumble (working name)

AR toy-robot boxing game for Android, a Kithe product. Private. Step 1 only: the fight's rules as plain Java
in `engine/`, with automated checks. No graphics, no AR, no networking yet.

- Fight in ring units and ticks (60/s); the ring's real size never reaches the rules.
- `Fight` = two robots + two `Driver`s (thumbs, other phone, computer fighter, or a `Record` played back).
- `Record` = seed + every command; replays the same fight and the same last hit (for the knockout film).
- `Looks` (name, colour, country MX/CA/US) is never read by the rules.
- `Packet` = the host's 15-a-second picture packet, built only to measure its size.

Run the checks:

    mkdir -p engine/build/main engine/build/test
    javac -d engine/build/main $(find engine/src/main -name "*.java")
    javac -cp engine/build/main -d engine/build/test engine/src/test/java/com/metavitae/rumble/engine/Tests.java
    java -cp engine/build/main:engine/build/test com.metavitae.rumble.engine.Tests
