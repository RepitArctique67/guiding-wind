package com.repit.guidingwind.client;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.config.ServerConfig;
import io.github.peterbax117.modtestharness.client.*;
import java.util.*;
import net.minecraft.locale.Language;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Every setting explains itself: a name and an explanation of its own. */
@ClientTestHolder
public final class SettingsClientTests {
    private static final String P = "guidingwind.configuration.";

    @ClientTest(value = "every setting has its own name and explanation", order = 22)
    public static void explained(ClientTestContext ctx) {
        List<String> wrong = new ArrayList<>();
        Map<String, String> names = new HashMap<>(), keys = new HashMap<>();
        for (var e : Map.of("client", ClientConfig.SPEC, "common", CommonConfig.SPEC, "server", ServerConfig.SPEC)
                .entrySet())
            walk(e.getKey(), e.getValue(), e.getValue().getSpec(), new ArrayList<>(), wrong, names, keys);
        if (keys.size() < 80) wrong.add("only " + keys.size() + " settings seen");
        if (!wrong.isEmpty()) throw new AssertionError(String.join("; ", wrong));
    }

    private static void walk(
            String file,
            ModConfigSpec spec,
            UnmodifiableConfig level,
            List<String> path,
            List<String> wrong,
            Map<String, String> names,
            Map<String, String> keys) {
        for (var e : level.entrySet()) {
            List<String> here = new ArrayList<>(path);
            here.add(e.getKey());
            Object v = e.getRawValue();
            String
                    key =
                            v instanceof ModConfigSpec.ValueSpec s
                                    ? s.getTranslationKey()
                                    : spec.getLevelTranslationKey(here),
                    where = file + ":" + String.join(".", here);
            if (key == null) key = P + e.getKey();
            var words = Language.getInstance();
            if (!words.has(key) || !words.has(key + ".tooltip")) wrong.add(where + " has no name or no explanation");
            String same = keys.put(key, where);
            if (same != null) wrong.add(where + " shares its words with " + same);
            if (v instanceof ModConfigSpec.ValueSpec) {
                same = names.put(words.getOrDefault(key), where);
                if (same != null) wrong.add(where + " has the same name as " + same);
            } else if (v instanceof UnmodifiableConfig below) walk(file, spec, below, here, wrong, names, keys);
        }
    }

    private SettingsClientTests() {}
}
