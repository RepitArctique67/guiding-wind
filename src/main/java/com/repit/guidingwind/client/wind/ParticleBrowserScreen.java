package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.Palette;
import com.repit.guidingwind.client.screen.Leather;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Every particle of the game and of the mods, in a grid, each animated with its own images. By default only the
 * relevant ones (no block or item particles, none that need extra data, only those with images); a switch shows them
 * all. Right-click: favourite. Left-click: add to the mix; "Use" turns the mix into the custom wind (only the ids are
 * kept, never the images). Only the cells on screen are drawn, so only they animate.
 */
public class ParticleBrowserScreen extends Screen {
    private static final int CELL = 34;
    private final WindWorkshopScreen parent;
    private final List<ResourceLocation> shown = new ArrayList<>();
    private final Set<String> picked = new LinkedHashSet<>();
    private static boolean all, favouritesOnly;
    private int scroll;

    /** The particles of a mix just made: left without any, the mix is thrown away and nothing opens after. */
    private boolean fresh;

    /** For a new mix ({@link WindPacks#newCustom()}): nothing is kept unless particles are chosen. */
    public static ParticleBrowserScreen forNew(WindWorkshopScreen parent) {
        ParticleBrowserScreen s = new ParticleBrowserScreen(parent);
        s.fresh = true;
        return s;
    }

    public ParticleBrowserScreen(WindWorkshopScreen parent) {
        super(Component.translatable("screen.guidingwind.particles"));
        this.parent = parent;
        picked.addAll(WindPacks.raw(parent.style()).particles());
    }

    private void refill() {
        shown.clear();
        for (var e : BuiltInRegistries.PARTICLE_TYPE.entrySet()) {
            ResourceLocation id = e.getKey().location();
            boolean relevant = WindParticles.options(id.toString()) != null
                    && !WindPreview3D.framesOf(id).isEmpty();
            if ((all || relevant) && (!favouritesOnly || ParticleFavourites.is(id.toString()))) shown.add(id);
        }
        shown.sort(Comparator.comparing(ResourceLocation::toString));
        for (String s : picked) { // of a mod that is gone: shown first, so that it can be taken out of the mix
            ResourceLocation id = WindParticles.id(s);
            if (id != null && !BuiltInRegistries.PARTICLE_TYPE.containsKey(id) && !shown.contains(id)) shown.add(0, id);
        }
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
    }

    private int cols() {
        return Math.max(1, (width - 20) / CELL);
    }

    private int maxScroll() {
        int rows = (shown.size() + cols() - 1) / cols();
        return Math.max(0, rows * CELL - (height - 60));
    }

    @Override
    protected void init() {
        refill();
        int x = 10;
        addRenderableWidget(Button.builder(
                        Component.translatable(
                                all ? "screen.guidingwind.particles.all" : "screen.guidingwind.particles.relevant"),
                        b -> {
                            all = !all;
                            rebuildWidgets();
                        })
                .bounds(x, 24, 110, 18)
                .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(
                        Component.translatable(
                                favouritesOnly
                                        ? "screen.guidingwind.particles.favs_on"
                                        : "screen.guidingwind.particles.favs_off"),
                        b -> {
                            favouritesOnly = !favouritesOnly;
                            rebuildWidgets();
                        })
                .bounds(x + 114, 24, 100, 18)
                .build(Leather.Strip::new));
        addRenderableWidget(
                Button.builder(Component.translatable("screen.guidingwind.particles.use", picked.size()), b -> {
                            if (fresh && picked.isEmpty()) { // nothing chosen: nothing made
                                onClose();
                                return;
                            }
                            WindPacks.tweak(WindPacks.raw(parent.style()).withParticles(new ArrayList<>(picked)));
                            WindPacks.save();
                            minecraft.setScreen(parent);
                        })
                        .bounds(x + 218, 24, 110, 18)
                        .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
                .bounds(width - 70, 24, 60, 18)
                .build(Leather.Strip::new));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font, title, 10, 10, Palette.WHITE, false);
        var atlas = minecraft.getTextureManager().getTexture(TextureAtlas.LOCATION_PARTICLES) instanceof TextureAtlas a
                ? a
                : null;
        int top = 50, cols = cols();
        long frame = System.currentTimeMillis() / 100;
        ResourceLocation hover = null;
        graphics.enableScissor(0, top, width, height);
        int first = Math.max(0, scroll / CELL * cols),
                last = Math.min(shown.size(), ((scroll + height - top) / CELL + 1) * cols);
        for (int i = first; i < last; i++) { // only the visible rows: only they are drawn and animated
            int cx = 10 + (i % cols) * CELL, cy = top + (i / cols) * CELL - scroll;
            ResourceLocation id = shown.get(i);
            boolean sel = picked(id) != null,
                    over = mouseX >= cx && mouseX < cx + CELL - 2 && mouseY >= cy && mouseY < cy + CELL - 2;
            graphics.fill(
                    cx, cy, cx + CELL - 2, cy + CELL - 2, sel ? 0xA0507030 : over ? Palette.CELL_HOVER : Palette.CELL);
            var fr = WindPreview3D.framesOf(id);
            if (atlas != null && !fr.isEmpty())
                graphics.blit(cx + 1, cy + 1, 0, CELL - 4, CELL - 4, atlas.getSprite(fr.get((int)
                        ((frame + i) % fr.size()))));
            else graphics.drawCenteredString(font, "?", cx + CELL / 2 - 1, cy + CELL / 2 - 5, Palette.NO_PICTURE);
            if (ParticleFavourites.is(id.toString()))
                graphics.drawString(font, "★", cx + CELL - 10, cy + 1, 0xFFFFD040, false);
            if (over) hover = id;
        }
        graphics.disableScissor();
        if (hover != null) { // its id, and why it cannot be used if so
            var lines = new ArrayList<>(font.split(Component.literal(hover.toString()), 260));
            Component why = WindParticles.problem(hover.toString());
            if (why != null) lines.addAll(font.split(why.copy().withStyle(ChatFormatting.RED), 260));
            graphics.renderTooltip(font, lines, mouseX, mouseY);
        }
    }

    /** The entry of the mix made of this type, or null. */
    private String picked(ResourceLocation id) {
        for (String s : picked) if (id.equals(WindParticles.id(s))) return s;
        return null;
    }

    private ResourceLocation at(double mx, double my) {
        int top = 50, cols = cols();
        if (my < top || mx < 10) return null;
        int c = (int) ((mx - 10) / CELL), r = (int) ((my - top + scroll) / CELL), i = r * cols + c;
        return c < cols && i >= 0 && i < shown.size() ? shown.get(i) : null;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        ResourceLocation id = at(mx, my);
        if (id == null) return false;
        if (button == 1) ParticleFavourites.toggle(id.toString());
        else if (!picked.remove(picked(id))) picked.add(WindParticles.entry(id));
        rebuildWidgets();
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        scroll = Math.max(0, Math.min(maxScroll(), scroll - (int) (dy * CELL)));
        return true;
    }

    @Override
    public void onClose() {
        if (fresh) { // left before choosing: the new mix was never made
            WindPacks.delete(parent.style());
            WindPacks.save();
            minecraft.setScreen(parent.back());
            return;
        }
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Leather.panel(g, 0, 0, width, height);
    }
}
