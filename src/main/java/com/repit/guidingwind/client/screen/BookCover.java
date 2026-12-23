package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.mojang.blaze3d.systems.RenderSystem;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.client.ClientConfig;
import java.awt.Color;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** The book as an object: its volume, its cover and paper, the page that turns, the quill for a cursor. */
final class BookCover {
    private final CompassScreen book;
    private final Minecraft minecraft = Minecraft.getInstance();

    BookCover(CompassScreen book) {
        this.book = book;
    }

    /** Book offset following the mouse (a few pixels: the book feels held, not pinned). */
    double tiltX, tiltY;

    int baseX, baseY;

    private static final ResourceLocation BOOK = GuidingWind.id("textures/gui/grimoire.png");

    /** The book in another dimension: dark cover and singed paper, then the sparks in its edges, in grey, to be tinted. */
    private static final ResourceLocation AWAY = GuidingWind.id("textures/gui/grimoire_away.png"),
            SPARKS = GuidingWind.id("textures/gui/grimoire_sparks.png");

    /** Books drawn for one dimension, textures/gui/dimension/<namespace>/<path>.png: ours for the Nether, or any pack's. */
    private final Map<ResourceLocation, Optional<ResourceLocation>> own = new HashMap<>();

    /** The colour of a dimension as light: its hue, a little stronger, at full brightness. */
    private static float[] tint(int rgb) {
        float[] hsb = Color.RGBtoHSB(rgb >> 16 & 255, rgb >> 8 & 255, rgb & 255, null);
        int c = Mth.hsvToRgb(hsb[0], Math.min(0.85f, hsb[1] * 1.5f), 1f);
        return new float[] {(c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f};
    }

    /** The cover, then the paper, in the tones of the dimension shown. */
    void drawCover(GuiGraphics graphics) {
        // The cover comes over the ribbons: they are slipped into the book. Then the paper, in its own tone.
        graphics.flush();
        var mood = book.page().mood();
        ResourceLocation drawn = mood == null
                ? BOOK
                : own.computeIfAbsent(mood.id(), d -> Optional.of(GuidingWind.id(
                                        "textures/gui/dimension/" + d.getNamespace() + "/" + d.getPath() + ".png"))
                                .filter(t -> minecraft
                                        .getResourceManager()
                                        .getResource(t)
                                        .isPresent()))
                        .orElse(null);
        ResourceLocation paper = drawn == null ? AWAY : drawn;
        float[] tint = drawn == null ? tint(mood.color()) : null;
        RenderSystem.setShaderColor(
                COVER[0] * (tint == null ? 1 : 0.55f + 0.6f * tint[0]),
                COVER[1] * (tint == null ? 1 : 0.55f + 0.6f * tint[1]),
                COVER[2] * (tint == null ? 1 : 0.55f + 0.6f * tint[2]),
                1f);
        graphics.blit(paper, book.bx, book.by, 0, 0, CompassScreen.BW, CompassScreen.BH, 512, 256);
        RenderSystem.setShaderColor(PAPER[0], PAPER[1], PAPER[2], 1f);
        graphics.blit(paper, book.bx + 12, book.by + 11, 12, 11, 296, 183, 512, 256);
        if (tint != null) {
            RenderSystem.enableBlend();
            RenderSystem.setShaderColor(tint[0], tint[1], tint[2], 1f);
            graphics.blit(SPARKS, book.bx, book.by, 0, 0, CompassScreen.BW, CompassScreen.BH, 512, 256);
        }
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
    }

    /**
     * The book's cursor: a quill (the game's feather, warmed to the paper's ink tones, with an ink nib). Its nib sits
     * exactly on the mouse, read in fractional GUI pixels so it never drifts by a pixel; the system cursor is hidden
     * while the book is open.
     */
    void drawQuill(GuiGraphics graphics) {
        var window = minecraft.getWindow();
        double mx = minecraft.mouseHandler.xpos() * book.width / window.getScreenWidth(),
                my = minecraft.mouseHandler.ypos() * book.height / window.getScreenHeight();
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(mx - 1, my - 15, 900); // the nib pixel (1, 14) of the 16 x 16 feather lands on the mouse
        RenderSystem.setShaderColor(0.86f, 0.76f, 0.62f, 1f);
        graphics.blit(ResourceLocation.withDefaultNamespace("textures/item/feather.png"), 0, 0, 0, 0, 16, 16, 16, 16);
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f);
        graphics.fill(1, 14, 2, 15, 0xFF24160C); // ink on the nib
        graphics.fill(2, 13, 3, 14, 0xFF4A3220);
        pose.popPose();
    }

    /** When a bookmark is clicked, the right page turns: a parchment leaf sweeps from the edge to the spine. */
    static long flipStart;

    private static final float FLIP_MS = 260;

    void drawFlip(GuiGraphics graphics) {
        if (!ClientConfig.BOOK_MOTION.get()) return;
        float progress = (System.currentTimeMillis() - flipStart) / FLIP_MS;
        if (progress >= 1 || progress < 0) return;
        int x0 = book.bx + CompassScreen.BW / 2 + 2,
                x1 = book.bx + CompassScreen.BW - 12,
                top = book.by + 12,
                bottom = book.by + CompassScreen.BH - 12;
        float ease = 1 - (1 - progress) * (1 - progress);
        int edge = (int) (x1 - (x1 - x0) * ease);
        int a = (int) (230 * (1 - progress * 0.6f));
        graphics.fill(edge, top, x1, bottom, (a << 24) | tone(0xE6D5AE, PAPER)); // the leaf
        graphics.fill(edge - 2, top, edge, bottom, (Math.min(255, a) << 24) | 0x7A5A3A); // its edge
        graphics.fill(edge - 6, top, edge - 2, bottom, ((a / 3) << 24)); // its shadow on the next page
    }

    /** The book drifts a few pixels toward the mouse, smoothly: it feels held in the hands. Everything (drawing and clicks) follows. */
    void followMouse(int mouseX, int mouseY) {
        double txp = Mth.clamp((mouseX - book.width / 2.0) * 0.012, -4, 4),
                typ = Mth.clamp((mouseY - book.height / 2.0) * 0.012, -3, 3);
        if (!ClientConfig.BOOK_MOTION.get()) txp = typ = 0;
        if (book.width < CompassScreen.BW + 14) txp = 0; // a small window: the book has no room to move
        if (book.height < CompassScreen.BH + 50) typ = 0;
        tiltX += (txp - tiltX) * 0.12;
        tiltY += (typ - tiltY) * 0.12;
        int nx = baseX + (int) Math.round(tiltX), ny = baseY + (int) Math.round(tiltY);
        if (nx == book.bx && ny == book.by) return;
        book.bx = nx;
        book.by = ny;
        book.pages.values().forEach(p -> p.place(book.bx, book.by));
        if (book.search != null) book.search.setPosition(book.bx + 32, book.by + CompassScreen.SEARCH_Y + 1);
    }

    /** Thickness of the book: a soft shadow on the table, the leather back, and the stacked page edges. */
    void drawVolume(GuiGraphics graphics) {
        int sx = (int) Math.round(-tiltX * 1.5), sy = (int) Math.round(-tiltY * 1.5) + 6; // shadow away from the light
        graphics.fill(
                book.bx + 6 + sx,
                book.by + 8 + sy,
                book.bx + CompassScreen.BW - 2 + sx,
                book.by + CompassScreen.BH + 4 + sy,
                SHADOW);
        graphics.fill(
                book.bx - 3,
                book.by + 4,
                book.bx + CompassScreen.BW + 3,
                book.by + CompassScreen.BH + 6,
                tone(0xFF3A2010, COVER)); // leather back cover
        graphics.fill(
                book.bx - 3,
                book.by + CompassScreen.BH + 5,
                book.bx + CompassScreen.BW + 3,
                book.by + CompassScreen.BH + 6,
                tone(0xFF24130A, COVER));
        for (int i = 0; i < 4; i++) { // page edges: thin alternating lines under the open pages
            int color = tone((i & 1) == 0 ? 0xFFE6D5AE : 0xFFC8B285, PAPER);
            graphics.fill(
                    book.bx + 4,
                    book.by + CompassScreen.BH - 1 + i,
                    book.bx + CompassScreen.BW / 2 - 2,
                    book.by + CompassScreen.BH + i,
                    color);
            graphics.fill(
                    book.bx + CompassScreen.BW / 2 + 2,
                    book.by + CompassScreen.BH - 1 + i,
                    book.bx + CompassScreen.BW - 4,
                    book.by + CompassScreen.BH + i,
                    color);
        }
        graphics.fill(
                book.bx + CompassScreen.BW / 2 - 2,
                book.by + CompassScreen.BH - 1,
                book.bx + CompassScreen.BW / 2 + 2,
                book.by + CompassScreen.BH + 4,
                tone(0xFF2A170C, COVER)); // spine
    }
}
