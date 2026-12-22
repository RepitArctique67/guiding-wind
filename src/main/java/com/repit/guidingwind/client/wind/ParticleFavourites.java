package com.repit.guidingwind.client.wind;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

/** The player's favourite particles in the browser, kept in config/guidingwind-particles.json. */
final class ParticleFavourites {
    private static Set<String> favs;

    private static Path file() {
        return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("guidingwind-particles.json");
    }

    private static Set<String> load() {
        if (favs == null) {
            favs = new LinkedHashSet<>();
            try {
                if (Files.isRegularFile(file()))
                    for (var e : com.google.gson.JsonParser.parseString(Files.readString(file())).getAsJsonObject().getAsJsonArray("favourites")) favs.add(e.getAsString());
            } catch (Exception e) {
                com.repit.guidingwind.client.SafeFile.keep(file(), e);
            }
        }
        return favs;
    }

    static boolean is(String id) {
        return load().contains(id);
    }

    static void toggle(String id) {
        if (!load().remove(id)) favs.add(id);
        var j = new com.google.gson.JsonObject();
        var a = new com.google.gson.JsonArray();
        favs.forEach(a::add);
        j.add("favourites", a);
        com.repit.guidingwind.client.SafeFile.write(file(), j.toString());
    }

    private ParticleFavourites() {}
}
