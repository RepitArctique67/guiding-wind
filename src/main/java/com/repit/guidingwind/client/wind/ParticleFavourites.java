package com.repit.guidingwind.client.wind;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.repit.guidingwind.client.SafeFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import net.neoforged.fml.loading.FMLPaths;

/** The player's favourite particles in the browser, kept in config/guidingwind-particles.json. */
final class ParticleFavourites {
    private static Set<String> favs;

    private static Path file() {
        return FMLPaths.CONFIGDIR.get().resolve("guidingwind-particles.json");
    }

    private static Set<String> load() {
        if (favs == null) {
            favs = new LinkedHashSet<>();
            try {
                if (Files.isRegularFile(file()))
                    for (var e : JsonParser.parseString(Files.readString(file()))
                            .getAsJsonObject()
                            .getAsJsonArray("favourites")) favs.add(e.getAsString());
            } catch (Exception e) {
                SafeFile.keep(file(), e);
            }
        }
        return favs;
    }

    static boolean is(String id) {
        return load().contains(id);
    }

    static void toggle(String id) {
        if (!load().remove(id)) favs.add(id);
        var json = new JsonObject();
        var array = new JsonArray();
        favs.forEach(array::add);
        json.add("favourites", array);
        SafeFile.write(file(), json.toString());
    }

    private ParticleFavourites() {}
}
