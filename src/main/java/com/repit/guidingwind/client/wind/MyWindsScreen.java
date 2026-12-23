package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.GuideScreen;
import com.repit.guidingwind.client.MobGuide;
import com.repit.guidingwind.client.Palette;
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
        for (String place : WindPacks.PLACES) {
            addRenderableWidget(Button.builder(
                            Component.translatable("screen.guidingwind.winds.change"),
                            b -> minecraft.setScreen(new PickWindScreen(this, place)))
                    .bounds(right() - 68, y + 2, 66, 18)
                    .build(Leather.Strip::new));
            addRenderableWidget(Button.builder(
                            Component.translatable("screen.guidingwind.winds.adjust"),
                            b -> minecraft.setScreen(
                                    GuideDef.chosenFor(place).isEmpty()
                                            ? new WindWorkshopScreen(this, WindPacks.used(place))
                                            : new GuideScreen(this, place)))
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
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawString(font, title, left(), 6, Palette.TEXT, false);
        Component note = message != null
                ? message
                : !ClientConfig.GUIDE.get().isBlank()
                        ? Component.translatable(
                                "screen.guidingwind.winds.guided",
                                GuideDef.name(ClientConfig.GUIDE.get().trim()))
                        : Component.translatable("screen.guidingwind.winds.intro");
        graphics.drawString(
                font,
                font.plainSubstrByWidth(note.getString(), right() - left()),
                left(),
                17,
                MobGuide.on() && message == null ? Palette.WARNING : Palette.HINT,
                false);
        String here = minecraft.level != null && minecraft.player != null
                ? WindGuide.placeNow(minecraft.level, minecraft.player)
                : "";
        int y = TOP;
        for (String place : WindPacks.PLACES) {
            boolean now = place.equals(here);
            graphics.fill(left(), y, right() - 72, y + ROW - 3, now ? 0x70604828 : 0x50000000);
            String style = WindPacks.used(place);
            String creature = GuideDef.chosenFor(place);
            if (creature.isEmpty())
                WindPreview3D.draw(graphics, left() + 2, y + 2, left() + 64, y + ROW - 5, style, WindPacks.of(style));
            else { // its egg, twice its size
                graphics.fill(left() + 2, y + 2, left() + 64, y + ROW - 5, 0xFF18120E);
                graphics.pose().pushPose();
                graphics.pose().translate(left() + 17, y + (ROW - 3) / 2f - 16, 0);
                graphics.pose().scale(2, 2, 1);
                graphics.renderItem(Leading.icon(creature), 0, 0);
                graphics.pose().popPose();
            }
            int tx = left() + 70, tw = right() - 74 - tx;
            graphics.drawString(
                    font, font.plainSubstrByWidth(place(place).getString(), tw), tx, y + 4, Palette.WHITE, false);
            graphics.drawString(
                    font,
                    font.plainSubstrByWidth(
                            Component.translatable("screen.guidingwind.place." + place + ".means")
                                    .getString(),
                            tw),
                    tx,
                    y + 15,
                    Palette.HINT,
                    false);
            graphics.drawString(
                    font, font.plainSubstrByWidth(wind(place).getString(), tw), tx, y + 28, Palette.CHOSEN, false);
            if (now) {
                String at =
                        Component.translatable("screen.guidingwind.winds.here").getString();
                graphics.drawString(font, at, right() - 76 - font.width(at), y + 4, 0xFF9CE07C, false);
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
