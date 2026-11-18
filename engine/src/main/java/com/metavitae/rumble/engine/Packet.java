package com.metavitae.rumble.engine;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * What the host phone would send about 15 times a second (paper design from Task A, built here only
 * so its real size can be measured; no networking in this step). Version in every packet.
 *
 * Layout: tag(4) version(1) tick(4) phase(1) | per robot 12: health, energy, state, flags, pose x8 | events: n(1) + 6 each.
 */
public final class Packet {
    private Packet() {}
    public static final int TAG = 0x524D424C; // "RMBL"
    public static final int SEND_EVERY = 4;   // 60 ticks / 4 = 15 packets a second

    public static byte[] encode(Fight fight, List<Fight.Event> sinceLast) {
        int n = Math.min(255, sinceLast.size());
        ByteBuffer b = ByteBuffer.allocate(10 + 2 * 12 + 1 + 6 * n);
        b.putInt(TAG).put((byte) Rules.VERSION).putInt(fight.tick).put((byte) fight.phase.ordinal());
        for (Fighter x : fight.f) {
            b.put((byte) (x.health / 10)).put((byte) (x.energy / 10)).put((byte) x.state.ordinal());
            int flags = x.hand | (x.head ? 2 : 0) | (x.heavy ? 4 : 0) | (x.slipping() ? 8 : 0) | (x.slipDir < 0 ? 16 : 0);
            b.put((byte) flags);
            for (byte p : pose(fight, x)) b.put(p);
        }
        b.put((byte) n);
        for (int i = sinceLast.size() - n; i < sinceLast.size(); i++) {
            Fight.Event e = sinceLast.get(i);
            b.put((byte) e.type.ordinal()).put((byte) ((e.by & 3) | ((e.to & 3) << 2) | (e.hand << 4) | (e.head ? 32 : 0) | (e.heavy ? 64 : 0)));
            b.putShort((short) e.damage).putShort((short) (e.tick & 0xFFFF));
        }
        return b.array();
    }

    /**
     * The simple pose: 8 numbers, one byte each (-127..127):
     * body lean across, body lean forward, head snap across, head snap back,
     * left arm reach, left arm height, right arm reach, right arm height.
     */
    public static byte[] pose(Fight fight, Fighter x) {
        int leanX = x.slipping() ? x.slipDir * 120 * x.slipTicks / Rules.SLIP_TICKS : 0;
        int leanF = x.state == Fighter.State.WINDUP ? -40 : x.state == Fighter.State.DOWN ? 127 : 0;
        int since = fight.tick - x.lastHitTaken;
        int snap = since < 12 ? (12 - since) * 10 : 0;
        int[] reach = new int[2], height = new int[2];
        for (int h = 0; h < 2; h++) {
            boolean active = (x.state == Fighter.State.WINDUP || x.state == Fighter.State.RECOVER) && x.hand == h;
            if (x.state == Fighter.State.GUARD) { reach[h] = 20; height[h] = 110; }
            else if (active && x.state == Fighter.State.WINDUP) { reach[h] = -60; height[h] = x.head ? 90 : 40; }
            else if (active) { reach[h] = 127 * Math.max(0, x.recoverFor - x.timer) / Math.max(1, x.recoverFor); height[h] = x.head ? 100 : 50; }
            else { reach[h] = 10; height[h] = 70; }
        }
        return new byte[] { (byte) leanX, (byte) leanF, (byte) snap, (byte) (snap / 2), (byte) reach[0], (byte) height[0], (byte) reach[1], (byte) height[1] };
    }
}
