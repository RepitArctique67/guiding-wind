package com.repit.guidingwind.client.wind;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;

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
        com.repit.guidingwind.client.screen.Leather.autoTips(children()); // an explanation on every setting
    }

    private void build() {
        int cx = width / 2;
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.windpacks.workshop"), b -> minecraft.setScreen(new MyWindsScreen(this)))
                .bounds(cx - 120, 40, 118, 24).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.guide.title"), b -> minecraft.setScreen(new com.repit.guidingwind.client.GuideScreen(this)))
                .bounds(cx + 2, 40, 118, 24).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        if (com.repit.guidingwind.compat.livingwind.LivingWindLink.present()) // its own settings, only when it is installed
            addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.livingwind.title"), b -> minecraft.setScreen(new com.repit.guidingwind.compat.livingwind.LivingWindScreen(this)))
                    .bounds(cx - 100, height - 76, 200, 20).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("screen.guidingwind.windpacks.other"), b -> minecraft.setScreen(new net.neoforged.neoforge.client.gui.ConfigurationScreen(container, this)))
                .bounds(cx - 100, height - 52, 200, 20).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(cx - 100, height - 28, 200, 20).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 16, 0xFFFFFFFF);
        g.drawString(font, Component.translatable("screen.guidingwind.windpacks.loaded"), width / 2 - 120, 76, 0xFFE8DCC0, false);
        int y = 90;
        for (WindDef d : WindPacks.all().values().stream().sorted(java.util.Comparator.comparing(w -> w.id().toString())).toList()) {
            if (y > height - 88) break;
            g.drawString(font, "• " + d.name() + "  (" + d.id() + ")", width / 2 - 114, y, 0xFFC8BCA0, false);
            y += 11;
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(net.minecraft.client.gui.GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        com.repit.guidingwind.client.screen.Leather.panel(g, 0, 0, width, height);
    }
}
