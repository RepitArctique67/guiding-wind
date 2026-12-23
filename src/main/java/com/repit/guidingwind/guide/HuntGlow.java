package com.repit.guidingwind.guide;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mobs revealed at the end of a Bestiary hunt, for the hunter only (client side): they glow through
 * walls with a crimson outline, the colour of the footprints (see mixin/EntityGlowMixin). Plain data,
 * no client classes, so the common mixin can read it safely on any side.
 */
public final class HuntGlow {
    public static final int COLOR = 0xA3204A;
    private static final Map<Integer, Long> UNTIL = new ConcurrentHashMap<>();

    public static void add(int entityId, long millis) {
        UNTIL.put(entityId, System.currentTimeMillis() + millis);
    }

    public static boolean glows(int entityId) {
        Long t = UNTIL.get(entityId);
        if (t == null) return false;
        if (t < System.currentTimeMillis()) {
            UNTIL.remove(entityId);
            return false;
        }
        return true;
    }

    public static void clear() {
        UNTIL.clear();
    }

    private HuntGlow() {}
}
