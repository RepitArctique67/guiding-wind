package com.repit.guidingwind.quest;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * What the next journey of a player carries with it, from the moment it is asked to its end.
 *
 * @param quest the quest it belongs to, or null; {@code step}: which of its objectives
 * @param aside the journey going on is kept, and comes back when this one ends
 */
public record JourneyRequest(
        JourneyLook look,
        String trail,
        int arrival,
        String message,
        String arrived,
        @Nullable ResourceLocation quest,
        String step,
        boolean aside) {
    public static final JourneyRequest PLAIN = new JourneyRequest(JourneyLook.NONE, "", 0, "", "", null, "", false);

    public static JourneyRequest who(String who) {
        return new JourneyRequest(new JourneyLook(who, "", false), "", 0, "", "", null, "", false);
    }

    public static JourneyRequest of(Journey j, @Nullable ResourceLocation quest, String step, boolean aside) {
        return new JourneyRequest(j.look(), j.trail(), j.arrival(), j.message(), j.arrived(), quest, step, aside);
    }
}
