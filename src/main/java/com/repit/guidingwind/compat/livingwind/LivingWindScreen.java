package com.repit.guidingwind.compat.livingwind;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.Palette;
import com.repit.guidingwind.client.WindySteer;
import com.repit.guidingwind.client.screen.Leather;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Settings of the Living Wind link: which edition is there and whether it works, then how its wind guides. */
public class LivingWindScreen extends Screen {
    private static final String K = "screen.guidingwind.livingwind.";
    private final Screen parent;
    private final List<AbstractWidget> custom = new ArrayList<>();

    public LivingWindScreen(Screen parent) {
        super(Component.translatable(K + "title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        build();
        Leather.autoTips(children()); // an explanation on every setting
    }

    private void build() {
        custom.clear();
        int w = Math.min(150, (width - 30) / 2), x1 = width / 2 - w - 4, x2 = width / 2 + 4, y = 76;
        tip(toggle(x1, y, w, "enabled", ClientConfig.LW_ENABLED), "enabled");
        tip(
                addRenderableWidget(Button.builder(presetText(), b -> {
                            var all = LivingWindProfile.Preset.values();
                            ClientConfig.LW_PRESET.set(
                                    all[(ClientConfig.LW_PRESET.get().ordinal() + 1) % all.length]);
                            rebuildWidgets(); // the strengths below show the chosen preset's own values at once
                        })
                        .bounds(x2, y, w, 18)
                        .build(Leather.Strip::new)),
                "preset");
        y += 22;
        var preset = ClientConfig.LW_PRESET.get();
        boolean own = preset == LivingWindProfile.Preset.CUSTOM;
        double floor = preset == LivingWindProfile.Preset.NORMAL || preset == LivingWindProfile.Preset.STORM
                ? LivingWindLink.streakFloor()
                : 0;
        // what the preset really uses (see LivingWindLink.tick), under Living Wind's ceiling
        double far = Math.min(Math.max(preset.far, floor), LivingWindLink.cap());
        // A preset shows its values (greyed); Custom shows the player's own, kept apart and never overwritten by a
        // preset.
        custom.add(tip(slider(x1, y, w, "far", ClientConfig.LW_FAR, 0, 3, own ? null : far), "far"));
        custom.add(tip(
                slider(
                        x2,
                        y,
                        w,
                        "near",
                        ClientConfig.LW_NEAR,
                        0,
                        3,
                        own ? null : Math.min(Math.max(preset.near, far), LivingWindLink.cap())),
                "near"));
        y += 22;
        custom.add(tip(slider(x1, y, w, "gusts", ClientConfig.LW_GUSTS, 0, 2, own ? null : preset.gusts), "gusts"));
        tip(intSlider(x2, y, w, "strongest", ClientConfig.LW_FULL_AT, 8, 512), "strongest");
        y += 22;
        tip(toggle(x1, y, w, "windy", ClientConfig.LW_WINDY_NEAR), "windy");
        tip(slider(x2, y, w, "push", ClientConfig.LW_PUSH, 0, 1, null), "push");
        y += 22;
        tip(slider(x1, y, w, "return", ClientConfig.LW_RETURN, 1, 30, null), "return");
        tip(
                addRenderableWidget(Button.builder(trailsText(), b -> {
                            var all = ClientConfig.Trails.values();
                            ClientConfig.LW_TRAILS.set(
                                    all[(ClientConfig.LW_TRAILS.get().ordinal() + 1) % all.length]);
                            b.setMessage(trailsText());
                        })
                        .bounds(x2, y, w, 18)
                        .build(Leather.Strip::new)),
                "trails");
        tip(
                addRenderableWidget(Button.builder(Component.translatable(K + "reset"), b -> {
                            for (var v : List.of(ClientConfig.LW_ENABLED, ClientConfig.LW_WINDY_NEAR))
                                v.set(v.getDefault());
                            for (var v : List.of(
                                    ClientConfig.LW_FAR,
                                    ClientConfig.LW_NEAR,
                                    ClientConfig.LW_GUSTS,
                                    ClientConfig.LW_PUSH,
                                    ClientConfig.LW_RETURN)) v.set(v.getDefault());
                            ClientConfig.LW_FULL_AT.set(ClientConfig.LW_FULL_AT.getDefault());
                            ClientConfig.LW_PRESET.set(ClientConfig.LW_PRESET.getDefault());
                            ClientConfig.LW_TRAILS.set(ClientConfig.LW_TRAILS.getDefault());
                            rebuildWidgets();
                        })
                        .bounds(width / 2 - 102, height - 28, 100, 20)
                        .build(Leather.Strip::new)),
                "reset");
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 + 2, height - 28, 100, 20)
                .build(Leather.Strip::new));
        for (var c : custom) c.active = own;
    }

    private static <T extends AbstractWidget> T tip(T widget, String key) {
        widget.setTooltip(Tooltip.create(Component.translatable(K + key + ".tip")));
        return widget;
    }

    private Component presetText() {
        return Component.translatable(
                K + "preset",
                Component.translatable(
                        K + "preset." + ClientConfig.LW_PRESET.get().name().toLowerCase(Locale.ROOT)));
    }

    private Component trailsText() {
        return Component.translatable(
                K + "trails",
                Component.translatable(
                        K + "trails." + ClientConfig.LW_TRAILS.get().name().toLowerCase(Locale.ROOT)));
    }

    private Button toggle(int x, int y, int w, String key, ModConfigSpec.BooleanValue setting) {
        Supplier<Component> text = () ->
                Component.translatable(K + key, Component.translatable(setting.get() ? "options.on" : "options.off"));
        return addRenderableWidget(Button.builder(text.get(), b -> {
                    setting.set(!setting.get());
                    b.setMessage(text.get());
                })
                .bounds(x, y, w, 18)
                .build(Leather.Strip::new));
    }

    /** {@code shown}: a preset's value to show instead of the setting (the slider is then greyed), or null. */
    private AbstractWidget slider(
            int x, int y, int w, String key, ModConfigSpec.DoubleValue setting, double min, double max, Double shown) {
        return addRenderableWidget(
                new Leather.Groove(
                        x,
                        y,
                        w,
                        18,
                        Component.empty(),
                        Math.clamp(((shown != null ? shown : setting.get()) - min) / (max - min), 0, 1)) {
                    {
                        updateMessage();
                    }

                    @Override
                    protected void updateMessage() {
                        double now = min + value * (max - min);
                        setMessage(Component.translatable(
                                K + key,
                                key.equals("push") && now < 0.005
                                        ? Component.translatable("options.off")
                                        : Component.literal(
                                                String.format(Locale.ROOT, max > 5 ? "%.0f" : "%.2f", now))));
                    }

                    @Override
                    protected void applyValue() {
                        setting.set(Math.round((min + value * (max - min)) * 100) / 100.0);
                    }
                });
    }

    private AbstractWidget intSlider(
            int x, int y, int w, String key, ModConfigSpec.IntValue setting, int min, int max) {
        return addRenderableWidget(
                new Leather.Groove(
                        x,
                        y,
                        w,
                        18,
                        Component.empty(),
                        Math.clamp((setting.get() - min) / (double) (max - min), 0, 1)) {
                    {
                        updateMessage();
                    }

                    @Override
                    protected void updateMessage() {
                        setMessage(Component.translatable(K + key, (int) Math.round(min + value * (max - min))));
                    }

                    @Override
                    protected void applyValue() {
                        setting.set((int) Math.round(min + value * (max - min)));
                    }
                });
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 14, Palette.WHITE);
        Component state =
                switch (LivingWindLink.edition()) {
                    case NONE -> Component.translatable(K + "absent");
                    case SERVER -> Component.translatable(K + "edition.server", LivingWindLink.installed());
                    case CLIENT -> Component.translatable(K + "edition.client", LivingWindLink.installed());
                };
        graphics.drawCenteredString(font, state, width / 2, 32, Palette.TEXT);
        Component status = !LivingWindLink.present()
                ? Component.translatable(K + "absent.hint")
                : !LivingWindLink.working()
                        ? Component.translatable(K + "broken", LivingWindLink.TESTED)
                        : Component.translatable(
                                LivingWindLink.steering() ? K + "steering" : K + "ready", LivingWindLink.TESTED);
        graphics.drawCenteredString(
                font,
                status,
                width / 2,
                46,
                LivingWindLink.present() && !LivingWindLink.working() ? 0xFFE07050 : Palette.NOTE);
        if (ModList.get().isLoaded("windy")) // one pilot for Windy's wind: Living Wind when linked, else our option
        graphics.drawCenteredString(
                    font,
                    Component.translatable(
                            K + "windy." + WindySteer.pilot().name().toLowerCase(Locale.ROOT)),
                    width / 2,
                    60,
                    Palette.NOTE);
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
