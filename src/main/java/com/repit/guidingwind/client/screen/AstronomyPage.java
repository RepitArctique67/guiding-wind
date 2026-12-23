package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.Sky;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.guide.Astronomy;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/** Astronomy: the echo fragments, each with the constellation that gave it; on the right the night sky, flat, to be explored. */
final class AstronomyPage extends SplitPage {
    private static final String RUNE = Astronomy.RUNE;
    /** The middle of the view on the map of the sky (turns around the axis, then along it), and pixels per radian. */
    private static double skyX = 0.6, skyY, skyZoom = 80;

    private List<Sky.Star> stars;
    private List<Sky.Figure> figures = List.of();
    /** The constellation clicked in the sky, and the name being written for it (null: none). */
    private Sky.Figure picked, near;

    private String draft;
    private static final String[] PEN = {".....##", "....###", "...###.", "..###..", ".###...", "##.....", "#......"},
            SHARE = {"...#...", "..###..", ".#.#.#.", "...#...", "#..#..#", "#.....#", "#######"};

    AstronomyPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    private static Component named(String name) {
        return name.isEmpty()
                ? Component.translatable("screen.guidingwind.astronomy.old")
                : name.equals(RUNE)
                        ? Component.translatable("screen.guidingwind.astronomy.rune")
                        : Component.literal(name);
    }

    @Override
    void build(String q, List<String> modTokens) {
        Map<String, Integer> count = new LinkedHashMap<>();
        for (String n : book.extra.echoNames()) count.merge(n, 1, Integer::sum);
        int old = progress.echoes() - book.extra.echoNames().size(); // won before the names were kept
        if (old > 0) count.put("", old);
        count.forEach((name, stars) -> {
            if (named(name).getString().toLowerCase(Locale.ROOT).contains(q))
                shown.add(new Row(
                        Kind.ACTION,
                        null,
                        0,
                        named(name),
                        stars > 1 ? "\u00D7" + stars : "",
                        new ItemStack(Items.ECHO_SHARD),
                        "",
                        null,
                        "",
                        name,
                        -1));
        });
    }

    @Override
    void opened() {
        super.opened();
        stars = null; // drawn since, maybe
        picked = null;
        draft = null;
    }

    private void read() {
        if (stars != null) return;
        stars = Sky.stars();
        figures = Sky.figures();
        if (picked != null || draft != null) return;
        for (var f : figures) if (f.name().isEmpty()) picked = f; // just drawn: here it can be named
        if (picked != null) look(picked);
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
        for (var figure : figures)
            if (figure.name().equals(chosen.missionKey()) && !figure.name().isEmpty()) {
                look(figure);
                picked = null;
            }
    }

    private void look(Sky.Figure figure) {
        float x = 0, y = 0, z = 0;
        for (float[] l : figure.lines()) {
            x += l[0] + l[3];
            y += l[1] + l[4];
            z += l[2] + l[5];
        }
        skyX = across(y, z);
        skyY = along(x, y, z);
    }

    @Override
    void draw(GuiGraphics graphics, int mouseX, int mouseY) {
        super.draw(graphics, mouseX, mouseY);
        if (chosen == null) { // it can be explored without any fragment
            drawView(graphics, mouseX, mouseY);
            frame(graphics, rx, top);
            if (shown.isEmpty())
                text(graphics, Component.translatable("screen.guidingwind.astronomy.sky"), rx, ry + 1, RW, 2, INK);
        }
    }

    @Override
    void drawView(GuiGraphics graphics, int mouseX, int mouseY) {
        read();
        graphics.enableScissor(rx + 1, top + 1, rx + RW - 1, bottom - 1);
        graphics.fillGradient(rx, top, rx + RW, bottom, 0xFF141A30, 0xFF221C34);
        int cx = rx + RW / 2, cy = (top + bottom) / 2;
        skyY = Mth.clamp(skyY, -1.35, 1.35);
        for (var s : stars) {
            int x = px(across(s.y(), s.z()), cx),
                    y = cy - (int) Math.round((along(s.x(), s.y(), s.z()) - skyY) * skyZoom);
            if (x < rx || x > rx + RW || y < top || y > bottom) continue;
            int a = (int) (70 + 185 * Mth.clamp(s.light(), 0, 1)), big = s.light() > 0.8f && skyZoom > 110 ? 1 : 0;
            graphics.fill(x, y, x + 1 + big, y + 1 + big, a << 24 | s.color());
        }
        Sky.Figure over = null;
        for (var figure : figures) {
            boolean
                    on =
                            figure == picked
                                    || picked == null
                                            && chosen != null
                                            && !figure.name().isEmpty()
                                            && figure.name().equals(chosen.missionKey()),
                    touched = false;
            int sx = 0, sy = 0;
            for (float[] line : figure.lines()) {
                int x0 = px(across(line[1], line[2]), cx),
                        y0 = cy - (int) Math.round((along(line[0], line[1], line[2]) - skyY) * skyZoom);
                double turn = across(line[4], line[5]) - across(line[1], line[2]);
                turn -= Math.round(turn / (Math.PI * 2)) * Math.PI * 2; // the short way round
                int x1 = x0 + (int) Math.round(turn * skyZoom),
                        y1 = cy - (int) Math.round((along(line[3], line[4], line[5]) - skyY) * skyZoom);
                int n = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
                for (int i = 0; i <= n; i++) {
                    int x = x0 + (x1 - x0) * i / n, y = y0 + (y1 - y0) * i / n;
                    if (x < rx || x > rx + RW || y < top || y > bottom) continue;
                    graphics.fill(x, y, x + 1, y + 1, on ? 0xFFFFE9A8 : 0xB0C9BFA4);
                    if (Math.abs(x - mouseX) < 4 && Math.abs(y - mouseY) < 4) touched = true;
                }
                for (int[] e : new int[][] {{x0, y0}, {x1, y1}})
                    graphics.fill(e[0] - 1, e[1] - 1, e[0] + 2, e[1] + 2, on ? 0xFFFFF6D8 : 0xFFDCD2B4);
                sx += x0 + x1;
                sy = Math.max(sy, Math.max(y0, y1));
            }
            if (touched && inView(mouseX, mouseY)) over = figure;
            if (on && figure != picked) { // its name under it
                Component name = named(figure.name());
                graphics.drawString(
                        font, name, sx / (2 * figure.lines().size()) - font.width(name) / 2, sy + 5, 0xFFFFE9A8, false);
            }
        }
        graphics.disableScissor();
        near = over;
        if (picked != null) drawPicked(graphics, mouseX, mouseY);
        if (over != null && over != picked)
            book.tooltip(List.of(
                    over.name().isEmpty()
                            ? Component.translatable("screen.guidingwind.astronomy.unnamed")
                            : Component.literal(over.name())));
    }

    /** Its name, or the one being written, and two small buttons. */
    private void drawPicked(GuiGraphics graphics, int mouseX, int mouseY) {
        int y = bottom - 20, x = rx + 4;
        band(graphics, x, y, rx + RW - 4, y + 16);
        boolean blink = System.currentTimeMillis() / 400 % 2 == 0;
        String text = draft != null
                ? draft
                : picked.name().isEmpty()
                        ? Component.translatable("screen.guidingwind.astronomy.unnamed")
                                .getString()
                        : picked.name() + ", "
                                + Component.translatable("screen.guidingwind.astronomy.stars", picked.stars())
                                        .getString();
        if (draft != null)
            graphics.drawString(
                    font, font.plainSubstrByWidth(text, 84, true) + (blink ? "_" : ""), x + 4, y + 4, GOLD, false);
        else slide(graphics, text, x + 4, y + 4, 80, CREAM, true);
        Leading.small(
                this,
                graphics,
                x + 89,
                y + 1,
                PEN,
                draft == null ? "screen.guidingwind.astronomy.name" : "screen.guidingwind.astronomy.name.keep",
                mouseX,
                mouseY,
                this::write);
        Leading.small(
                this,
                graphics,
                x + 105,
                y + 1,
                SHARE,
                "screen.guidingwind.astronomy.share",
                mouseX,
                mouseY,
                () -> Sky.share(picked));
    }

    /** Begins to write its name, or keeps the one written. */
    private void write() {
        if (draft == null) {
            draft = picked.name();
            return;
        }
        String name = draft.trim();
        draft = null;
        if (name.isEmpty() || !Sky.name(picked, name)) return;
        Object own = picked.own();
        stars = null;
        read();
        for (var f : figures) if (f.own() == own) picked = f;
    }

    @Override
    boolean writing() {
        return draft != null;
    }

    @Override
    void typed(char c) {
        if (StringUtil.isAllowedChatCharacter(c) && draft.length() < 32) draft += c;
    }

    @Override
    boolean key(int key) {
        if (draft == null) return super.key(key);
        switch (key) {
            case GLFW.GLFW_KEY_BACKSPACE -> {
                if (!draft.isEmpty()) draft = draft.substring(0, draft.length() - 1);
            }
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> write();
            case GLFW.GLFW_KEY_ESCAPE -> draft = null;
            default -> {}
        }
        return true;
    }

    /** A constellation is clicked in the sky; a click beside lets it go. */
    @Override
    boolean clicked(double mx, double my, int button) {
        if (button != 0 || !inView(mx, my)) return super.clicked(mx, my, button);
        if (near != picked) draft = null;
        picked = near;
        return true;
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
        PacketDistributor.sendToServer(new UseEchoPayload(chosen.missionKey()));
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
