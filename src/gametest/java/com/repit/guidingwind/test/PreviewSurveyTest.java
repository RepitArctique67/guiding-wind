package com.repit.guidingwind.test;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.value.StructurePreview;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Survey, on demand (-Dguidingwind.survey=true): tries the 3D preview of every structure and logs the cause of each failure. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public final class PreviewSurveyTest {
    private static volatile boolean done;

    @GameTest(template = "empty", timeoutTicks = 20 * 60 * 40)
    public static void surveyStructurePreviews(GameTestHelper helper) {
        if (!Boolean.getBoolean("guidingwind.survey")) {
            helper.succeed();
            return;
        }
        var server = helper.getLevel().getServer();
        var reg = server.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Runnable t = () -> {
            Map<String, int[]> perMod = new TreeMap<>();
            List<String> fails = new ArrayList<>();
            for (var id : new TreeSet<>(reg.keySet())) {
                var s = reg.get(id);
                long t0 = System.nanoTime();
                var v = StructurePreview.of(server, id.toString());
                long ms = (System.nanoTime() - t0) / 1_000_000;
                int[] c = perMod.computeIfAbsent(id.getNamespace(), k -> new int[2]);
                c[0]++;
                GuidingWind.LOGGER.info("SURVEY ITEM {} {} {} ms", id, v.isEmpty() ? "NONE" : "ok", ms);
                if (v.isEmpty()) {
                    c[1]++;
                    fails.add(id + " | type " + BuiltInRegistries.STRUCTURE_TYPE.getKey(s.type()) + " | " + ms
                            + " ms | " + StructurePreview.lastWhy());
                }
            }
            perMod.forEach(
                    (ns, c) -> GuidingWind.LOGGER.info("SURVEY {}: {} structures, {} without preview", ns, c[0], c[1]));
            for (String f : fails) GuidingWind.LOGGER.info("SURVEY FAIL {}", f);
            done = true;
        };
        t.run(); // on the server thread: the test server has no watchdog, and it must not stop before the end
        helper.succeed();
    }
}
