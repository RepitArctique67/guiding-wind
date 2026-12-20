package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import com.repit.guidingwind.target.CompassTarget;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/** Astronomy: the echo fragments, each with the constellation that gave it; on the right the night sky, flat, to be explored. */
final class AstronomyPage extends SplitPage {
    private static final String RUNE = com.repit.guidingwind.guide.Astronomy.RUNE;
    /** The middle of the view on the map of the sky (turns around the axis, then along it), and pixels per radian. */
    private static double skyX = 0.6, skyY, skyZoom = 80;
    private List<com.repit.guidingwind.client.Sky.Star> stars;
    private List<com.repit.guidingwind.client.Sky.Figure> figures;

    AstronomyPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    private static Component named(String name) {
        return name.isEmpty() ? Component.translatable("screen.guidingwind.astronomy.old") : name.equals(RUNE) ? Component.translatable("screen.guidingwind.astronomy.rune") : Component.literal(name);
    }

    @Override
    void build(String q, List<String> modTokens) {
        Map<String, Integer> count = new LinkedHashMap<>();
        for (String n : book.extra.echoNames()) count.merge(n, 1, Integer::sum);
        int old = progress.echoes() - book.extra.echoNames().size(); // won before the names were kept
        if (old > 0) count.put("", old);
        count.forEach((n, c) -> {
            if (named(n).getString().toLowerCase(Locale.ROOT).contains(q)) shown.add(new Row(Kind.ACTION, null, 0, named(n), c > 1 ? "\u00D7" + c : "", new ItemStack(Items.ECHO_SHARD), "", null, "", n, -1));
        });
    }

    @Override
    void opened() {
        super.opened();
        stars = null; // drawn since, maybe
    }

    private void read() {
        if (stars != null) return;
        stars = com.repit.guidingwind.client.Sky.stars();
        figures = com.repit.guidingwind.client.Sky.figures();
    }

    private static double across(float y, float z) {
        return Math.atan2(z, y);
    }

    private static double along(float x, float y, float z) {
        return Math.asin(Mth.clamp(x / Math.sqrt(x * x + y * y + z * z), -1, 1));
    }

    /** The sky goes to the constellation chosen. */
    @Override
    void changed() {
        if (chosen == null) return;
        read();
        for (var f : figures) if (f.name().equals(chosen.missionKey()) && !f.name().isEmpty()) {
            float x = 0, y = 0, z = 0;
            for (float[] l : f.lines()) { x += l[0] + l[3]; y += l[1] + l[4]; z += l[2] + l[5]; }
            skyX = across(y, z);
            skyY = along(x, y, z);
        }
    }

    @Override
    void draw(GuiGraphics g, int mouseX, int mouseY) {
        super.draw(g, mouseX, mouseY);
        if (chosen == null) { // it can be explored without any fragment
            drawView(g, mouseX, mouseY);
            frame(g, rx, top);
            if (shown.isEmpty()) text(g, Component.translatable("screen.guidingwind.astronomy.sky"), rx, ry + 1, RW, 2, INK);
        }
    }

    @Override
    void drawView(GuiGraphics g, int mouseX, int mouseY) {
        read();
        g.enableScissor(rx + 1, top + 1, rx + RW - 1, bottom - 1);
        g.fillGradient(rx, top, rx + RW, bottom, 0xFF141A30, 0xFF221C34);
        int cx = rx + RW / 2, cy = (top + bottom) / 2;
        skyY = Mth.clamp(skyY, -1.35, 1.35);
        for (var s : stars) {
            int x = px(across(s.y(), s.z()), cx), y = cy - (int) Math.round((along(s.x(), s.y(), s.z()) - skyY) * skyZoom);
            if (x < rx || x > rx + RW || y < top || y > bottom) continue;
            int a = (int) (70 + 185 * Mth.clamp(s.light(), 0, 1)), big = s.light() > 0.8f && skyZoom > 110 ? 1 : 0;
            g.fill(x, y, x + 1 + big, y + 1 + big, a << 24 | s.color());
        }
        com.repit.guidingwind.client.Sky.Figure over = null;
        for (var f : figures) {
            boolean on = chosen != null && !f.name().isEmpty() && f.name().equals(chosen.missionKey()), near = false;
            int sx = 0, sy = 0;
            for (float[] l : f.lines()) {
                int x0 = px(across(l[1], l[2]), cx), y0 = cy - (int) Math.round((along(l[0], l[1], l[2]) - skyY) * skyZoom);
                double turn = across(l[4], l[5]) - across(l[1], l[2]);
                turn -= Math.round(turn / (Math.PI * 2)) * Math.PI * 2; // the short way round
                int x1 = x0 + (int) Math.round(turn * skyZoom), y1 = cy - (int) Math.round((along(l[3], l[4], l[5]) - skyY) * skyZoom);
                int n = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
                for (int i = 0; i <= n; i++) {
                    int x = x0 + (x1 - x0) * i / n, y = y0 + (y1 - y0) * i / n;
                    if (x < rx || x > rx + RW || y < top || y > bottom) continue;
                    g.fill(x, y, x + 1, y + 1, on ? 0xFFFFE9A8 : 0xB0C9BFA4);
                    if (Math.abs(x - mouseX) < 4 && Math.abs(y - mouseY) < 4) near = true;
                }
                for (int[] e : new int[][]{{x0, y0}, {x1, y1}}) g.fill(e[0] - 1, e[1] - 1, e[0] + 2, e[1] + 2, on ? 0xFFFFF6D8 : 0xFFDCD2B4);
                sx += x0 + x1;
                sy = Math.max(sy, Math.max(y0, y1));
            }
            if (near && inView(mouseX, mouseY)) over = f;
            if (on) { // its name under it
                Component name = named(f.name());
                g.drawString(font, name, sx / (2 * f.lines().size()) - font.width(name) / 2, sy + 5, 0xFFFFE9A8, false);
            }
        }
        g.disableScissor();
        if (over != null) book.tooltip(List.of(over.name().isEmpty() ? Component.translatable("screen.guidingwind.astronomy.unnamed") : Component.literal(over.name())));
    }

    /** Where a turn of the sky falls on the page: the map goes all the way round. */
    private int px(double turn, int cx) {
        double d = turn - skyX;
        return cx + (int) Math.round((d - Math.round(d / (Math.PI * 2)) * Math.PI * 2) * skyZoom);
    }

    @Override
    String under() {
        return Component.translatable("screen.guidingwind.astronomy.gives").getString();
    }

    @Override
    String note(Row r) {
        return r.subtitle();
    }

    @Override
    void leave() {
        PacketDistributor.sendToServer(new com.repit.guidingwind.network.UseEchoPayload(chosen.missionKey()));
    }

    @Override
    void dragView(double dx, double dy) {
        skyX -= dx / skyZoom;
        skyY += dy / skyZoom;
    }

    @Override
    void zoomView(double sy) {
        skyZoom = Mth.clamp(skyZoom * (sy > 0 ? 1.2 : 1 / 1.2), 42, 320);
    }

    @Override
    String emptyKey() {
        return progress.echoes() > 0 ? "screen.guidingwind.empty" : "screen.guidingwind.astronomy.empty";
    }
}
