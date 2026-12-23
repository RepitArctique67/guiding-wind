package com.repit.guidingwind.value;

import java.util.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;

/** Times the previews without their cache, for the benchmark. */
public final class PreviewBench {
    public static Map<String, List<Long>> times(MinecraftServer server) {
        Map<String, List<Long>> out = new LinkedHashMap<>();
        for (String id : List.of("minecraft:forest", "minecraft:lush_caves"))
            out.put("preview, " + id.substring(10), time(() -> BiomePreview.build(server, id)));
        var structures = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        for (String id : List.of("minecraft:village_plains", "minecraft:trial_chambers"))
            out.put(
                    "preview, " + id.substring(10),
                    time(() -> StructurePreview.generateFull(server, structures.get(ResourceLocation.parse(id)))));
        return out;
    }

    private static List<Long> time(Runnable r) {
        List<Long> ns = new ArrayList<>();
        for (int k = 0; k < 8; k++) {
            long t = System.nanoTime();
            r.run();
            if (k >= 3) ns.add(System.nanoTime() - t);
        }
        return ns;
    }

    private PreviewBench() {}
}
