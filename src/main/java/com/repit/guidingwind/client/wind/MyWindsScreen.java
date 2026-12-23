package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.GuideScreen;
import com.repit.guidingwind.client.MobGuide;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.screen.Leading;
import com.repit.guidingwind.client.screen.Leather;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The workshop's first page: every kind of place, what it means, and the wind that blows there. From here the player
 * changes the wind of a place ({@link PickWindScreen}) or adjusts that wind ({@link WindWorkshopScreen}).
 */
public class MyWindsScreen extends Screen {
    private static final int ROW = 45, TOP = 30;
    private final Screen parent;
    private Component message;

    public MyWindsScreen(Screen parent) {
        super(Component.translatable("screen.guidingwind.winds"));
        this.parent = parent;
    }

    public static Component place(String place) {
        return Component.translatable("screen.guidingwind.place." + place);
    }

    /** The wind of a place by name; "Automatic (...)" when the mod picks it. */
    static Component wind(String place) {
        String creature = GuideDef.chosenFor(place);
        if (!creature.isEmpty()) return GuideDef.name(creature);
        Component name = WindPacks.name(WindPacks.used(place));
        return WindPacks.chosen(place) != null ? name : Component.translatable("screen.guidingwind.automatic", name);
    }

    private int left() {
        return Math.max(8, (width - 420) / 2);
    }

    private int right() {
        return Math.min(width - 8, left() + 420);
    }

    @Override
    protected void init() {
        int y = TOP;
        for (String p : WindPacks.PLACES) {
            addRenderableWidget(Button.builder(
                            Component.translatable("screen.guidingwind.winds.change"),
                            b -> minecraft.setScreen(new PickWindScreen(this, p)))
                    .bounds(right() - 68, y + 2, 66, 18)
                    .build(Leather.Strip::new));
            addRenderableWidget(Button.builder(
                            Component.translatable("screen.guidingwind.winds.adjust"),
                            b -> minecraft.setScreen(
                                    GuideDef.chosenFor(p).isEmpty()
                                            ? new WindWorkshopScreen(this, WindPacks.used(p))
                                            : new GuideScreen(this, p)))
                    .bounds(right() - 68, y + 22, 66, 18)
                    .build(Leather.Strip::new));
            y += ROW;
        }
        int w = (right() - left() - 8) / 3;
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.guidingwind.guide.title"),
                        b -> minecraft.setScreen(new GuideScreen(this)))
                .bounds(left(), height - 22, w, 18)
                .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.winds.reset"), b -> {
                    for (String p : WindPacks.PLACES) GuideDef.chooseFor(p, "");
                    WindPacks.resetAll();
                    WindPacks.save();
                    message = Component.translatable("screen.guidingwind.workshop.reset_all_done");
                })
                .bounds(left() + w + 4, height - 22, w, 18)
                .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(right() - w, height - 22, w, 18)
                .build(Leather.Strip::new));
        Leather.autoTips(children()); // an explanation on every setting
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawString(font, title, left(), 6, 0xFFE8DCC0, false);
        Component note = message != null
                ? message
                : !ClientConfig.GUIDE.get().isBlank()
                        ? Component.translatable(
                                "screen.guidingwind.winds.guided",
                                GuideDef.name(ClientConfig.GUIDE.get().trim()))
                        : Component.translatable("screen.guidingwind.winds.intro");
        g.drawString(
                font,
                font.plainSubstrByWidth(note.getString(), right() - left()),
                left(),
                17,
                MobGuide.on() && message == null ? 0xFFFFB080 : 0xFFB8AC94,
                false);
        String here = minecraft.level != null && minecraft.player != null
                ? WindGuide.placeNow(minecraft.level, minecraft.player)
                : "";
        int y = TOP;
        for (String p : WindPacks.PLACES) {
            boolean now = p.equals(here);
            g.fill(left(), y, right() - 72, y + ROW - 3, now ? 0x70604828 : 0x50000000);
            String style = WindPacks.used(p);
            String creature = GuideDef.chosenFor(p);
            if (creature.isEmpty())
                WindPreview3D.draw(g, left() + 2, y + 2, left() + 64, y + ROW - 5, style, WindPacks.of(style));
            else { // its egg, twice its size
                g.fill(left() + 2, y + 2, left() + 64, y + ROW - 5, 0xFF18120E);
                g.pose().pushPose();
                g.pose().translate(left() + 17, y + (ROW - 3) / 2f - 16, 0);
                g.pose().scale(2, 2, 1);
                g.renderItem(Leading.icon(creature), 0, 0);
                g.pose().popPose();
            }
            int tx = left() + 70, tw = right() - 74 - tx;
            g.drawString(font, font.plainSubstrByWidth(place(p).getString(), tw), tx, y + 4, 0xFFFFFFFF, false);
            g.drawString(
                    font,
                    font.plainSubstrByWidth(
                            Component.translatable("screen.guidingwind.place." + p + ".means")
                                    .getString(),
                            tw),
                    tx,
                    y + 15,
                    0xFFB8AC94,
                    false);
            g.drawString(font, font.plainSubstrByWidth(wind(p).getString(), tw), tx, y + 28, 0xFFFFE08A, false);
            if (now) {
                String at =
                        Component.translatable("screen.guidingwind.winds.here").getString();
                g.drawString(font, at, right() - 76 - font.width(at), y + 4, 0xFF9CE07C, false);
            }
            y += ROW;
        }
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Leather.panel(g, 0, 0, width, height);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void removed() {
        PreviewParticles.clear();
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }
}
