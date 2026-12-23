package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.GuideScreen;
import com.repit.guidingwind.client.Palette;
import com.repit.guidingwind.client.screen.Leather;
import com.repit.guidingwind.compat.livingwind.LivingWindLink;
import com.repit.guidingwind.compat.livingwind.LivingWindScreen;
import java.util.Comparator;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;

/**
 * The mod's config screen: the wind packs first (the loaded packs and a big button to the workshop), then a button to
 * every other setting (NeoForge's own config screen).
 */
public class WindPacksConfigScreen extends Screen {
    private final ModContainer container;
    private final Screen parent;

    public WindPacksConfigScreen(ModContainer container, Screen parent) {
        super(Component.translatable("screen.guidingwind.windpacks"));
        this.container = container;
        this.parent = parent;
    }

    @Override
    protected void init() {
        build();
        Leather.autoTips(children()); // an explanation on every setting
    }

    private void build() {
        int cx = width / 2;
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.guidingwind.windpacks.workshop"),
                        b -> minecraft.setScreen(new MyWindsScreen(this)))
                .bounds(cx - 120, 40, 118, 24)
                .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.guidingwind.guide.title"),
                        b -> minecraft.setScreen(new GuideScreen(this)))
                .bounds(cx + 2, 40, 118, 24)
                .build(Leather.Strip::new));
        if (LivingWindLink.present()) // its own settings, only when it is installed
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.guidingwind.livingwind.title"),
                        b -> minecraft.setScreen(new LivingWindScreen(this)))
                .bounds(cx - 100, height - 76, 200, 20)
                .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(
                        Component.translatable("screen.guidingwind.windpacks.other"),
                        b -> minecraft.setScreen(new ConfigurationScreen(container, this)))
                .bounds(cx - 100, height - 52, 200, 20)
                .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(cx - 100, height - 28, 200, 20)
                .build(Leather.Strip::new));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 16, Palette.WHITE);
        graphics.drawString(
                font,
                Component.translatable("screen.guidingwind.windpacks.loaded"),
                width / 2 - 120,
                76,
                Palette.TEXT,
                false);
        int y = 90;
        for (WindDef wind : WindPacks.all().values().stream()
                .sorted(Comparator.comparing(w -> w.id().toString()))
                .toList()) {
            if (y > height - 88) break;
            graphics.drawString(
                    font, "• " + wind.name() + "  (" + wind.id() + ")", width / 2 - 114, y, Palette.NOTE, false);
            y += 11;
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Leather.panel(g, 0, 0, width, height);
    }
}
