package com.repit.guidingwind.quest;

import com.repit.guidingwind.target.CompassTarget;
import java.util.Optional;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import org.jetbrains.annotations.Nullable;

/** Posted on the NeoForge event bus, server side, for other mods and scripts. */
public abstract class JourneyEvent extends Event {
    private final ServerPlayer player;

    protected JourneyEvent(ServerPlayer player) {
        this.player = player;
    }

    public ServerPlayer getPlayer() {
        return player;
    }

    /** The player reached the place they were led to. */
    public static class Arrived extends JourneyEvent {
        private final GlobalPos pos;
        private final Optional<CompassTarget> target;
        private final @Nullable ResourceLocation quest;
        private final String step;

        public Arrived(
                ServerPlayer player,
                GlobalPos pos,
                Optional<CompassTarget> target,
                @Nullable ResourceLocation quest,
                String step) {
            super(player);
            this.pos = pos;
            this.target = target;
            this.quest = quest;
            this.step = step;
        }

        public GlobalPos getPos() {
            return pos;
        }
        /** What was searched, if it was a structure or a biome. */
        public Optional<CompassTarget> getTarget() {
            return target;
        }
        /** The quest the journey belonged to, or null. */
        public @Nullable ResourceLocation getQuest() {
            return quest;
        }

        public String getStep() {
            return step;
        }

        /** This journey was for that objective: its own journey, or one the player chose toward the same place. */
        public boolean fulfils(ResourceLocation quest, String step, @Nullable QuestTarget wanted) {
            return quest.equals(this.quest) && (step.equals(this.step) || this.step.isEmpty())
                    || wanted instanceof QuestTarget.Place p
                            && target.isPresent()
                            && target.get().equals(p.target());
        }
    }

    /** The player captured a creature with the Wind Lasso. */
    public static class Captured extends JourneyEvent {
        private final String creature;

        public Captured(ServerPlayer player, String creature) {
            super(player);
            this.creature = creature;
        }

        /** The creature's id. */
        public String getCreature() {
            return creature;
        }
    }
}
