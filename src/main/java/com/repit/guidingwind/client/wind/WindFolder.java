package com.repit.guidingwind.client.wind;

import com.google.gson.GsonBuilder;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.GuideDef;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardWatchEventKinds;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.AddPackFindersEvent;

/**
 * The player's wind folder, {@code guidingwind/winds} in the game folder: a resource pack that is always on, on top of
 * the others. Files dropped on the workshop land in it; the folder is watched, and any change reloads the resources by
 * itself (no F3+T). "Export" writes the player's tweaks into it as pack files, then zips the whole folder into a
 * shareable resource pack ({@code guidingwind/exports}).
 */
public final class WindFolder {
    private static boolean watching;

    public static Path root() {
        return FMLPaths.GAMEDIR.get().resolve("guidingwind").resolve("winds");
    }

    /** Makes the folder a valid resource pack (pack.mcmeta, assets) if it is not one yet. */
    public static Path ensure() {
        Path root = root();
        try {
            Files.createDirectories(root.resolve("assets/guidingwind/guidingwind/winds"));
            Path meta = root.resolve("pack.mcmeta");
            if (!Files.exists(meta))
                Files.writeString(meta, "{\"pack\":{\"pack_format\":34,\"description\":\"Guiding Wind: my winds\"}}");
        } catch (IOException e) {
            GuidingWind.LOGGER.warn("Wind folder not created", e);
        }
        return root;
    }

    private static Path guideFile(String id) {
        var rl = ResourceLocation.tryParse(id);
        return rl == null || !rl.getNamespace().equals("guidingwind")
                ? null
                : root().resolve("assets/guidingwind/guidingwind/winds").resolve(rl.getPath() + ".json");
    }

    /** A guide kept in the player's own folder: it can be changed and deleted from the game. */
    public static boolean ownGuide(String id) {
        Path f = guideFile(id);
        return f != null && Files.isRegularFile(f);
    }

    public static void deleteGuide(String id) {
        try {
            Files.deleteIfExists(guideFile(id));
            WindPacks.refresh();
        } catch (IOException e) {
            GuidingWind.LOGGER.warn("Guide not deleted", e);
        }
    }

    /** Writes a guide as a wind of the folder ({@code name.json}): it can be chosen, changed by hand and shared. */
    public static boolean saveGuide(String file, String name, GuideDef guide) {
        try {
            var settings = guide.toJson();
            var old = WindPacks.all().get(WindDef.id(file));
            if (old != null && old.guide() != null)
                for (String k : List.of("places", "lore"))
                    if (old.guide().has(k)) settings.add(k, old.guide().get(k)); // written by hand, not on the page
            WindDef wind = WindDef.neutral("ally").withGuide(name, guide.subject(), settings);
            Files.writeString(
                    ensure().resolve("assets/guidingwind/guidingwind/winds/" + file + ".json"),
                    new GsonBuilder().setPrettyPrinting().create().toJson(wind.toJson()));
            WindPacks.refresh(); // ready to be chosen at once
            return true;
        } catch (IOException e) {
            GuidingWind.LOGGER.warn("Guide not saved", e);
            return false;
        }
    }

    /** Registered with the client resources: always on, above the other packs. */
    public static void addPack(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        Path root = ensure();
        event.addRepositorySource(consumer -> {
            var pack = Pack.readMetaAndCreate(
                    new PackLocationInfo(
                            "guidingwind_winds",
                            Component.literal("Guiding Wind: my winds"),
                            PackSource.BUILT_IN,
                            Optional.empty()),
                    new PathPackResources.PathResourcesSupplier(root),
                    PackType.CLIENT_RESOURCES,
                    new PackSelectionConfig(true, Pack.Position.TOP, false));
            if (pack != null) consumer.accept(pack);
        });
        watch(root);
    }

    /** Watches the folder (and its sub-folders): a change reloads the resources after a short pause. */
    private static void watch(Path root) {
        if (watching) return;
        watching = true;
        Thread thread = new Thread(
                () -> {
                    try (var ws = FileSystems.getDefault().newWatchService()) {
                        try (var dirs = Files.walk(root)) {
                            for (Path d : dirs.filter(Files::isDirectory).toList())
                                d.register(
                                        ws,
                                        StandardWatchEventKinds.ENTRY_CREATE,
                                        StandardWatchEventKinds.ENTRY_MODIFY,
                                        StandardWatchEventKinds.ENTRY_DELETE);
                        }
                        while (true) {
                            var key = ws.take();
                            Thread.sleep(1500); // let a copy finish; one reload for a burst of changes
                            // 1: only winds and guides; 2: images or models, that need the game to load its resources
                            // again
                            int what = 0;
                            while (key != null) {
                                for (var ev : key.pollEvents()) {
                                    String name = String.valueOf(ev.context());
                                    if (name.startsWith(".")) continue; // the system's own files
                                    boolean wind = name.endsWith(".json")
                                            && key.watchable() instanceof Path dir
                                            && dir.endsWith("winds");
                                    Path there = key.watchable() instanceof Path dir ? dir.resolve(name) : root;
                                    what = Math.max(what, wind ? 1 : Files.isDirectory(there) && empty(there) ? 0 : 2);
                                }
                                key.reset();
                                key = ws.poll();
                            }
                            try (var dirs = Files.walk(root)) { // new sub-folders are watched too
                                for (Path d : dirs.filter(Files::isDirectory).toList())
                                    d.register(
                                            ws,
                                            StandardWatchEventKinds.ENTRY_CREATE,
                                            StandardWatchEventKinds.ENTRY_MODIFY,
                                            StandardWatchEventKinds.ENTRY_DELETE);
                            }
                            if (what == 1) Minecraft.getInstance().execute(WindPacks::refresh);
                            else if (what == 2)
                                Minecraft.getInstance()
                                        .execute(() -> Minecraft.getInstance().reloadResourcePacks());
                        }
                    } catch (Exception e) {
                        GuidingWind.LOGGER.warn(
                                "The winds folder is no longer watched, changes need F3 + T: {}", e.toString());
                        watching = false;
                    }
                },
                "GuidingWind-wind-folder");
        thread.setDaemon(true);
        thread.start();
    }

    /** No file in it: a new folder that has some was not watched when they came. */
    private static boolean empty(Path dir) {
        try (var all = Files.walk(dir)) {
            return all.noneMatch(Files::isRegularFile);
        } catch (IOException | UncheckedIOException e) {
            return true;
        }
    }

    /** A name the game accepts for a resource: {@code Blue wind (1).json} gives {@code blue_wind_1.json}. */
    static String clean(String name) {
        int dot = name.indexOf('.');
        String stem = (dot < 0 ? name : name.substring(0, dot)).toLowerCase(Locale.ROOT),
                end =
                        dot < 0
                                ? ""
                                : name.substring(dot).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "");
        String c = stem.replaceAll("[^a-z0-9_-]+", "_").replaceAll("^_+|_+$", "");
        return (c.isEmpty() ? "file_" + Integer.toHexString(stem.hashCode()) : c) + end;
    }

    /**
     * Files dropped on the workshop: a wind (.json with a style), a Blockbench model (.json with elements), an image or
     * animation strip (.png, .png.mcmeta), or a whole pack (.zip, unpacked as is).
     */
    public static int importFiles(List<Path> files) {
        Path root = ensure();
        int n = 0;
        for (Path file : files) {
            String name = clean(file.getFileName().toString());
            try {
                if (name.endsWith(".zip")) {
                    unzip(file, root);
                    n++;
                    continue;
                }
                Path to;
                if (name.endsWith(".png") || name.endsWith(".mcmeta"))
                    to = root.resolve("assets/guidingwind/textures/guidingwind").resolve(name);
                else if (name.endsWith(".json")) {
                    String text = Files.readString(file);
                    // GeckoLib's shape and animation files, a Blockbench block model, or a wind.
                    to = text.contains("\"minecraft:geometry\"")
                            ? root.resolve("assets/guidingwind/geo/guidingwind").resolve(suffixed(name, ".geo.json"))
                            : text.contains("\"animations\"")
                                    ? root.resolve("assets/guidingwind/animations/guidingwind")
                                            .resolve(suffixed(name, ".animation.json"))
                                    : text.contains("\"elements\"")
                                            ? root.resolve("assets/guidingwind/models/guidingwind")
                                                    .resolve(name)
                                            : root.resolve("assets/guidingwind/guidingwind/winds")
                                                    .resolve(name);
                } else continue;
                Files.createDirectories(to.getParent());
                Files.copy(file, to, StandardCopyOption.REPLACE_EXISTING);
                n++;
            } catch (IOException e) {
                GuidingWind.LOGGER.warn("Wind import of {} failed", file, e);
            }
        }
        return n;
    }

    /** {@code robot.json} or {@code robot.geo.json}: both give {@code robot.geo.json}. */
    private static String suffixed(String name, String end) {
        return name.endsWith(end) ? name : name.substring(0, name.length() - ".json".length()) + end;
    }

    private static void unzip(Path zip, Path into) throws IOException {
        try (var in = new ZipInputStream(Files.newInputStream(zip))) {
            for (ZipEntry e; (e = in.getNextEntry()) != null; ) {
                Path to = into.resolve(e.getName()).normalize();
                if (!to.startsWith(into)) continue; // never outside the folder
                if (e.isDirectory()) Files.createDirectories(to);
                else {
                    Files.createDirectories(to.getParent());
                    Files.copy(in, to, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /**
     * Zips the folder with the player's tweaks as pack files. Returns the zip, or null. The folder itself is not touched:
     * "Reset" still goes back to the winds as they came, and a deleted mix does not come back.
     */
    public static Path export() {
        Path root = ensure();
        try {
            var gson = new GsonBuilder().setPrettyPrinting().create();
            String dir = "assets/guidingwind/guidingwind/winds/";
            var tweaked = new TreeMap<String, String>();
            for (String style : List.of(
                    "own", "own_fire", "firefly", "bubble", "dust_ball", "mist", "tumbleweed", "ally", "footprint")) {
                WindDef d = WindPacks.raw(style);
                if (d.equals(WindPacks.packOf(style))) continue; // not tweaked
                tweaked.put(dir + style + ".json", gson.toJson(d.toJson()));
            }
            for (String style : WindPacks.customs()) { // a mix goes out under its name, so that it meets no other one
                if (!WindPacks.mine(style) || WindPacks.raw(style).particles().isEmpty()) continue;
                String name = WindPacks.name(style).getString(),
                        base = "custom_" + clean(name.replace('.', ' ')),
                        file = base;
                // two mixes of the same name
                for (int n = 2; tweaked.containsKey(dir + file + ".json"); n++) file = base + "_" + n;
                tweaked.put(
                        dir + file + ".json",
                        gson.toJson(WindPacks.raw(style).withName(name).as(file).toJson()));
            }
            Path out = root.getParent().resolve("exports").resolve("guidingwind-winds-" + LocalDate.now() + ".zip");
            Files.createDirectories(out.getParent());
            try (var zip = new ZipOutputStream(Files.newOutputStream(out));
                    var all = Files.walk(root)) {
                for (var e : tweaked.entrySet()) {
                    zip.putNextEntry(new ZipEntry(e.getKey()));
                    zip.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                    zip.closeEntry();
                }
                for (Path path : all.filter(Files::isRegularFile).toList()) {
                    String name = root.relativize(path).toString().replace('\\', '/');
                    if (tweaked.containsKey(name)) continue;
                    zip.putNextEntry(new ZipEntry(name));
                    Files.copy(path, zip);
                    zip.closeEntry();
                }
            }
            return out;
        } catch (IOException e) {
            GuidingWind.LOGGER.warn("Wind export failed", e);
            return null;
        }
    }

    private WindFolder() {}
}
