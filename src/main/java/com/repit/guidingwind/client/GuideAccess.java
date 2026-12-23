package com.repit.guidingwind.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.repit.guidingwind.client.wind.WindFolder;
import com.repit.guidingwind.client.wind.WindPacks;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * The player's posters (guides) and which guides they may choose, as the server says ({@code guide.Guides}). A poster is
 * chosen as {@code guidingwind:poster/<key>}. In creative every guide may be chosen; in survival the posters, the
 * creatures free for all and the packs' guides the server does not lock.
 */
public final class GuideAccess {
    public static final String POSTER = "guidingwind:poster/";

    /** A poster: its creature, its name, story and price, what it looked like, what it holds, its settings (may be empty). */
    public record Poster(
            String key,
            String subject,
            String name,
            String lore,
            int price,
            CompoundTag look,
            ItemStack held,
            JsonObject settings,
            List<String> places) {
        public String choice() {
            return POSTER + key;
        }
    }

    private static List<Poster> posters = List.of();
    private static Set<String> subjects = Set.of(), free = Set.of("minecraft:fox"), locked = Set.of();

    private static boolean tweaks = true;

    /** The server lets survival players open "Who shows the way". */
    public static boolean tweaks() {
        return tweaks;
    }

    public static void set(List<CompoundTag> tags, List<String> free, List<String> locked, boolean tweaks) {
        GuideAccess.tweaks = tweaks;
        var level = Minecraft.getInstance().level;
        List<Poster> out = new ArrayList<>();
        for (CompoundTag tag : tags) {
            JsonObject settings = new JsonObject();
            try {
                if (!tag.getString("guide").isEmpty())
                    settings = JsonParser.parseString(tag.getString("guide")).getAsJsonObject();
            } catch (RuntimeException ignored) {
                // settings written by hand and broken: the guide keeps its usual ones
            }
            ItemStack held = level != null && tag.contains("held")
                    ? ItemStack.parseOptional(level.registryAccess(), tag.getCompound("held"))
                    : ItemStack.EMPTY;
            out.add(new Poster(
                    tag.getString("key"),
                    tag.getString("id"),
                    tag.getString("name"),
                    tag.getString("lore"),
                    tag.getInt("price"),
                    tag.getCompound("look"),
                    held,
                    settings,
                    tag.getString("places").isEmpty()
                            ? List.of()
                            : List.of(tag.getString("places").split(","))));
        }
        posters = List.copyOf(out);
        subjects = Set.copyOf(out.stream().map(Poster::subject).toList());
        GuideAccess.free = Set.copyOf(free);
        GuideAccess.locked = Set.copyOf(locked);
    }

    public static List<Poster> posters() {
        return posters;
    }

    public static @Nullable Poster poster(String choice) {
        if (!choice.startsWith(POSTER)) return null;
        String key = choice.substring(POSTER.length());
        for (Poster p : posters) if (p.key().equals(key)) return p;
        return null;
    }

    public static Set<String> owned() {
        return subjects;
    }

    public static Set<String> free() {
        return free;
    }

    public static boolean creative() {
        var p = Minecraft.getInstance().player;
        return p == null || p.getAbilities().instabuild;
    }

    /** The places this guide may lead in (a poster's, or a pack guide's "places"); empty: all of them. */
    public static List<String> places(String choice) {
        Poster p = poster(choice);
        if (p != null) return p.places();
        ResourceLocation id = choice.isEmpty() ? null : ResourceLocation.tryParse(choice);
        var pack = id == null ? null : WindPacks.all().get(id);
        if (pack != null && pack.guide() != null && pack.guide().has("places")) {
            return GuideDef.strings(pack.guide().get("places"));
        }
        return List.of();
    }

    /** This guide may lead in this kind of place. */
    public static boolean fits(String choice, String place) {
        List<String> p = places(choice);
        return p.isEmpty() || p.contains(place);
    }

    /** It may lead this player now. */
    public static boolean allowed(String choice) {
        if (choice.isEmpty()) return true;
        if (choice.startsWith(POSTER)) return poster(choice) != null;
        if (creative() || subjects.contains(choice)) return true;
        ResourceLocation id = ResourceLocation.tryParse(choice);
        var pack = id == null ? null : WindPacks.all().get(id);
        if (pack != null && pack.guide() != null) {
            if (WindFolder.ownGuide(choice)) return allowed(pack.subject()); // made in creative: as its creature
            return !locked.contains(choice);
        }
        return free.contains(choice);
    }

    private GuideAccess() {}
}
