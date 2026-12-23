package com.repit.guidingwind.compat.livingwind;

import com.repit.guidingwind.GuidingWind;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Method;
import java.util.stream.Collectors;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;

/** Living Wind's own reading of shader files, where it makes the foliage follow its wind. Found by name, never shipped. */
public final class LivingWindFoliage {
    private static final Method WRAP = find();

    private static Method find() {
        try {
            return Class.forName("com.macatmovie.livingwind.client.compat.InteractiveFoliageWindCompat")
                    .getMethod("wrapLegacyProvider", ResourceProvider.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            GuidingWind.LOGGER.warn(
                    "Living Wind reads the foliage shader differently: plants may not bend when Veil is installed ({})",
                    e.toString());
            return null;
        }
    }

    /** A shader file as Living Wind wants it read; the plain file if it changes nothing there or cannot say. */
    public static BufferedReader open(ResourceProvider files, ResourceLocation path) throws IOException {
        String plain;
        try (var in = files.openAsReader(path)) {
            plain = in.lines().collect(Collectors.joining("\n", "", "\n"));
        }
        String out = plain;
        try {
            if (WRAP != null && WRAP.invoke(null, files) instanceof ResourceProvider p)
                try (var in = p.openAsReader(path)) {
                    out = in.lines().collect(Collectors.joining("\n", "", "\n"));
                }
        } catch (ReflectiveOperationException | IOException | RuntimeException e) {
            // Veil has changed: the file as the game reads it
            out = plain;
        }
        return new BufferedReader(new StringReader(out.equals(plain) ? plain : keepChoices(out)));
    }

    /**
     * Veil drops the brackets around a choice inside a sum or a product: {@code a * (b ? c : d)} becomes
     * {@code a * b ? c : d}. Written {@code a * float(b ? c : d)}, it means the same and survives.
     */
    static String keepChoices(String glsl) {
        var out = new StringBuilder(glsl);
        for (int at = out.length() - 3; at >= 0; at--) {
            if ("*-+/".indexOf(out.charAt(at)) < 0 || out.charAt(at + 1) != ' ' || out.charAt(at + 2) != '(') continue;
            int depth = 0;
            for (int i = at + 2; i < out.length() && out.charAt(i) != ';'; i++) {
                char c = out.charAt(i);
                if (c == '(') depth++;
                else if (c == ')' && --depth == 0) break;
                else if (c == '?' && depth == 1) {
                    out.insert(at + 2, "float");
                    break;
                }
            }
        }
        return out.toString();
    }

    private LivingWindFoliage() {}
}
