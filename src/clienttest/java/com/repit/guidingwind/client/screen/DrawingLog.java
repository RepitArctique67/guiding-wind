package com.repit.guidingwind.client.screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/** Draws nothing, and writes down each rectangle, text, picture and item with its place on the screen. */
final class DrawingLog extends GuiGraphics {
    final List<String> lines = new ArrayList<>();

    DrawingLog() {
        super(Minecraft.getInstance(), Minecraft.getInstance().renderBuffers().bufferSource());
    }

    private String at(float x, float y) {
        Vector3f p = pose().last().pose().transformPosition(new Vector3f(x, y, 0));
        return String.format(Locale.ROOT, "%.1f,%.1f,%.0f", p.x, p.y, p.z);
    }

    private void log(String what, float x0, float y0, float x1, float y1, Object more) {
        lines.add(what + " " + at(x0, y0) + " " + at(x1, y1) + " " + more);
    }

    @Override
    public void fill(RenderType type, int x0, int y0, int x1, int y1, int z, int color) {
        log("fill", x0, y0, x1, y1, Integer.toHexString(color));
    }

    @Override
    public void fillGradient(RenderType type, int x0, int y0, int x1, int y1, int from, int to, int z) {
        log("gradient", x0, y0, x1, y1, Integer.toHexString(from) + " " + Integer.toHexString(to));
    }

    private void text(String text, float x, float y, int color, boolean shadow) {
        // the line that blinks while one writes
        if (text.endsWith("_")) text = text.substring(0, text.length() - 1);
        if (text.isEmpty()) return;
        lines.add("text " + at(x, y) + " " + Integer.toHexString(color) + (shadow ? " shadow " : " ") + text);
    }

    @Override
    public int drawString(Font font, @Nullable String text, float x, float y, int color, boolean shadow) {
        text(String.valueOf(text), x, y, color, shadow);
        return (int) x + (text == null ? 0 : font.width(text));
    }

    @Override
    public int drawString(Font font, FormattedCharSequence text, float x, float y, int color, boolean shadow) {
        StringBuilder all = new StringBuilder();
        text.accept((i, style, point) -> {
            all.appendCodePoint(point);
            return true;
        });
        text(all.toString(), x, y, color, shadow);
        return (int) x + font.width(text);
    }

    @Override
    public void blit(
            ResourceLocation id,
            int x,
            int y,
            int w,
            int h,
            float u,
            float v,
            int uWidth,
            int vHeight,
            int textureW,
            int textureH) {
        log("picture", x, y, x + w, y + h, id + " " + u + "," + v + " " + uWidth + "x" + vHeight);
    }

    @Override
    public void renderItem(ItemStack stack, int x, int y) {
        log("item", x, y, x + 16, y + 16, stack);
    }

    @Override
    public void setColor(float r, float g, float b, float a) {
        lines.add("ink " + r + " " + g + " " + b + " " + a);
    }

    @Override
    public void enableScissor(int x0, int y0, int x1, int y1) {
        lines.add("inside %d,%d %d,%d".formatted(x0, y0, x1, y1));
        super.enableScissor(x0, y0, x1, y1);
    }

    @Override
    public void disableScissor() {
        lines.add("inside no more");
        super.disableScissor();
    }

    @Override
    public void renderTooltip(Font font, Component text, int x, int y) {
        lines.add("tooltip " + text.getString());
    }

    @Override
    public void renderComponentTooltip(Font font, List<Component> text, int x, int y) {
        lines.add("tooltip " + text.stream().map(Component::getString).collect(Collectors.joining(" / ")));
    }
}
