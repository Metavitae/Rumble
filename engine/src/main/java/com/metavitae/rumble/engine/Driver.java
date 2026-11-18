package com.metavitae.rumble.engine;

import java.util.List;

/**
 * Anything that drives a robot: the player's thumbs, the other phone's thumbs over the link,
 * a computer fighter, or a recording being played back. The fight does not care which.
 */
public interface Driver {
    /** Commands for robot `me` on this tick (add to `out`). Must only READ the fight. */
    void commands(Fight fight, int me, List<Command> out);
}
