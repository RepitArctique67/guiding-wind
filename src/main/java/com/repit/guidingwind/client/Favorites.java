package com.repit.guidingwind.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.repit.guidingwind.target.CompassTarget;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Favourite targets of the grimoire (biomes, structures, groups), kept on this computer in
 * {@code config/guidingwind-favorites.json} as "kind|namespace:path". A display preference: the same
 * favourites follow the player in every world and on every server. Right-click a row to toggle.
 */
public final class Favorites {
    private static final Path FILE = FMLPaths.CONFIGDIR.get().resolve("guidingwind-favorites.json");
    private static Set<String> set;

    private static String key(CompassTarget t) {
        return t.kind().getSerializedName() + "|" + t.id();
    }

    public static boolean has(CompassTarget t) {
        return load().contains(key(t));
    }

    public static void toggle(CompassTarget target) {
        Set<String> s = load();
        if (!s.remove(key(target))) s.add(key(target));
        save();
    }

    private static Set<String> load() {
        if (set != null) return set;
        set = new LinkedHashSet<>();
        try {
            if (Files.isRegularFile(FILE)) {
                JsonElement json = JsonParser.parseString(Files.readString(FILE));
                if (json.isJsonArray())
                    for (JsonElement e : json.getAsJsonArray()) if (e.isJsonPrimitive()) set.add(e.getAsString());
            }
        } catch (Exception e) {
            SafeFile.keep(FILE, e);
        }
        return set;
    }

    private static void save() {
        JsonArray a = new JsonArray();
        for (String s : set) a.add(s);
        SafeFile.write(FILE, a.toString());
    }

    private Favorites() {}
}
