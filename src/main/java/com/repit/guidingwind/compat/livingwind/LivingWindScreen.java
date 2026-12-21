package com.repit.guidingwind.compat.livingwind;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.screen.Leather;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Settings of the Living Wind link: which edition is there and whether it works, then how its wind guides. */
public class LivingWindScreen extends Screen {
    private static final String K = "screen.guidingwind.livingwind.";
    private final Screen parent;
    private final java.util.List<AbstractWidget> custom = new java.util.ArrayList<>();

    public LivingWindScreen(Screen parent) {
        super(Component.translatable(K + "title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        custom.clear();
        int w = Math.min(150, (width - 30) / 2), x1 = width / 2 - w - 4, x2 = width / 2 + 4, y = 76;
        toggle(x1, y, w, "enabled", ClientConfig.LW_ENABLED);
        addRenderableWidget(Button.builder(presetText(), b -> {
            var all = LivingWindProfile.Preset.values();
            ClientConfig.LW_PRESET.set(all[(ClientConfig.LW_PRESET.get().ordinal() + 1) % all.length]);
            b.setMessage(presetText());
            refresh();
        }).bounds(x2, y, w, 18).build(Leather.Strip::new));
        y += 22;
        custom.add(slider(x1, y, w, "far", ClientConfig.LW_FAR, 0, 3));
        custom.add(slider(x2, y, w, "near", ClientConfig.LW_NEAR, 0, 3));
        y += 22;
        custom.add(slider(x1, y, w, "gusts", ClientConfig.LW_GUSTS, 0, 2));
        intSlider(x2, y, w, "strongest", ClientConfig.LW_FULL_AT, 8, 512);
        y += 22;
        toggle(x1, y, w, "windy", ClientConfig.LW_WINDY_NEAR);
        slider(x2, y, w, "push", ClientConfig.LW_PUSH, 0, 1);
        y += 22;
        slider(x1, y, w, "return", ClientConfig.LW_RETURN, 1, 30);
        addRenderableWidget(Button.builder(trailsText(), b -> {
            var all = ClientConfig.Trails.values();
            ClientConfig.LW_TRAILS.set(all[(ClientConfig.LW_TRAILS.get().ordinal() + 1) % all.length]);
            b.setMessage(trailsText());
        }).bounds(x2, y, w, 18).build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose()).bounds(width / 2 - 100, height - 28, 200, 20).build(Leather.Strip::new));
        refresh();
    }

    private void refresh() {
        boolean on = ClientConfig.LW_PRESET.get() == LivingWindProfile.Preset.CUSTOM;
        for (var c : custom) c.active = on;
    }

    private Component presetText() {
        return Component.translatable(K + "preset", Component.translatable(K + "preset." + ClientConfig.LW_PRESET.get().name().toLowerCase(Locale.ROOT)));
    }

    private Component trailsText() {
        return Component.translatable(K + "trails", Component.translatable(K + "trails." + ClientConfig.LW_TRAILS.get().name().toLowerCase(Locale.ROOT)));
    }

    private void toggle(int x, int y, int w, String key, ModConfigSpec.BooleanValue v) {
        java.util.function.Supplier<Component> text = () -> Component.translatable(K + key, Component.translatable(v.get() ? "options.on" : "options.off"));
        addRenderableWidget(Button.builder(text.get(), b -> {
            v.set(!v.get());
            b.setMessage(text.get());
        }).bounds(x, y, w, 18).build(Leather.Strip::new));
    }

    private AbstractWidget slider(int x, int y, int w, String key, ModConfigSpec.DoubleValue v, double min, double max) {
        return addRenderableWidget(new Leather.Groove(x, y, w, 18, Component.empty(), Math.clamp((v.get() - min) / (max - min), 0, 1)) {
            {
                updateMessage();
            }

            @Override
            protected void updateMessage() {
                double now = min + value * (max - min);
                setMessage(Component.translatable(K + key, key.equals("push") && now < 0.005 ? Component.translatable("options.off") : Component.literal(String.format(Locale.ROOT, max > 5 ? "%.0f" : "%.2f", now))));
            }

            @Override
            protected void applyValue() {
                v.set(Math.round((min + value * (max - min)) * 100) / 100.0);
            }
        });
    }

    private void intSlider(int x, int y, int w, String key, ModConfigSpec.IntValue v, int min, int max) {
        addRenderableWidget(new Leather.Groove(x, y, w, 18, Component.empty(), Math.clamp((v.get() - min) / (double) (max - min), 0, 1)) {
            {
                updateMessage();
            }

            @Override
            protected void updateMessage() {
                setMessage(Component.translatable(K + key, (int) Math.round(min + value * (max - min))));
            }

            @Override
            protected void applyValue() {
                v.set((int) Math.round(min + value * (max - min)));
            }
        });
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 14, 0xFFFFFFFF);
        Component state = switch (LivingWindLink.edition()) {
            case NONE -> Component.translatable(K + "absent");
            case SERVER -> Component.translatable(K + "edition.server", LivingWindLink.installed());
            case CLIENT -> Component.translatable(K + "edition.client", LivingWindLink.installed());
        };
        g.drawCenteredString(font, state, width / 2, 32, 0xFFE8DCC0);
        Component status = !LivingWindLink.present() ? Component.translatable(K + "absent.hint")
                : !LivingWindLink.working() ? Component.translatable(K + "broken", LivingWindLink.TESTED)
                : Component.translatable(LivingWindLink.steering() ? K + "steering" : K + "ready", LivingWindLink.TESTED);
        g.drawCenteredString(font, status, width / 2, 46, LivingWindLink.present() && !LivingWindLink.working() ? 0xFFE07050 : 0xFFC8BCA0);
        if (net.neoforged.fml.ModList.get().isLoaded("windy")) // one pilot for Windy's wind: Living Wind when linked, else our option
            g.drawCenteredString(font, Component.translatable(K + "windy." + com.repit.guidingwind.client.WindySteer.pilot().name().toLowerCase(java.util.Locale.ROOT)), width / 2, 60, 0xFFC8BCA0);
    }

    @Override
    public void onClose() {
        ClientConfig.SPEC.save();
        minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        Leather.panel(g, 0, 0, width, height);
    }
}
