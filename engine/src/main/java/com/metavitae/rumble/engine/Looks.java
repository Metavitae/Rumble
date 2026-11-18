package com.metavitae.rumble.engine;

/**
 * How a robot LOOKS: name, colour, country. The fight rules never read this.
 * (Founder: flags are cosmetic; a country must never change any stat. A check proves it.)
 */
public final class Looks {
    public enum Country { MX, CA, US }

    public final String name;
    public final int colour;       // 0xRRGGBB
    public final Country country;

    public Looks(String name, int colour, Country country) {
        this.name = name;
        this.colour = colour;
        this.country = country;
    }

    String toLine() { return name.replace('|', '/') + "|" + Integer.toHexString(colour) + "|" + country; }

    static Looks fromLine(String s) {
        String[] p = s.split("\\|");
        return new Looks(p[0], (int) Long.parseLong(p[1], 16), Country.valueOf(p[2]));
    }
}
