package com.repit.guidingwind.client.wind;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Chooses the wind of one kind of place: every wind with its picture, those made for that place first, "automatic" at the top. */
public class PickWindScreen extends Screen {
    private static final int TOP = 30, CARD_W = 98;
    private static final List<String> WINDS = List.of("own", "own_fire", "firefly", "bubble", "dust_ball", "mist", "tumbleweed", "ally");
    private static final net.minecraft.world.item.ItemStack QUILL = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.FEATHER);
    private static boolean everywhere;
    private final Screen parent;
    private final String place;
    /** "" is automatic. */
    private final List<String> cards = new ArrayList<>();
    private static final String NEW = "+";
    private int scroll;

    PickWindScreen(Screen parent, String place) {
        super(Component.translatable("screen.guidingwind.pick_wind", MyWindsScreen.place(place)));
        this.parent = parent;
        this.place = place;
        everywhere = false;
    }

    private void fill() {
        cards.clear();
        cards.add("");
        for (String s : WINDS) if (made(s) && !WindPacks.former(s) && !WindRules.banned(WindSkin.draw(s))) cards.add(s);
        for (String s : WINDS) if (!made(s) && !WindPacks.former(s) && !WindRules.banned(WindSkin.draw(s))) cards.add(s);
        for (String s : WindPacks.customs()) if (!WindRules.banned(s)) cards.add(s);
        if (!WindRules.banned("custom")) cards.add(NEW);
    }

    /** Its pack says that it suits this place. */
    private boolean made(String style) {
        return WindPacks.packOf(style).contexts().contains(place);
    }

    private int cols() {
        return Math.max(1, Math.min(5, (width - 12) / (CARD_W + 4)));
    }

    /** All the winds fit on the page. */
    private int cardH() {
        int rows = (cards.size() + cols() - 1) / cols();
        return Math.max(48, Math.min(58, (height - TOP - 26) / rows - 4));
    }

    private int x(int i) {
        return (width - cols() * (CARD_W + 4) + 4) / 2 + i % cols() * (CARD_W + 4);
    }

    private int y(int i) {
        return TOP + i / cols() * (cardH() + 4) - scroll;
    }

    @Override
    protected void init() {
        fill();
        scroll = Math.max(0, Math.min(scroll, most()));
        int w = 150, x0 = width / 2 - w - 2;
        addRenderableWidget(Button.builder(others(), b -> {
            everywhere = !everywhere;
            b.setMessage(others());
        }).bounds(x0, height - 22, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose()).bounds(x0 + w + 4, height - 22, w, 18).build(com.repit.guidingwind.client.screen.Leather.Strip::new));
    }

    private int most() {
        return Math.max(0, (cards.size() + cols() - 1) / cols() * (cardH() + 4) - (height - TOP - 25));
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        scroll = Math.max(0, Math.min(most(), scroll - (int) (dy * 20)));
        return true;
    }

    /** The small pencil of a card, in its corner: adjust it without choosing it. */
    private boolean pencil(int i, double mx, double my) {
        return !cards.get(i).isEmpty() && !cards.get(i).equals(NEW) && mx >= x(i) + CARD_W - 16 && my < y(i) + 16;
    }

    private static Component others() {
        return Component.translatable("screen.guidingwind.pick_wind.everywhere", Component.translatable(everywhere ? "options.on" : "options.off"));
    }

    private int at(double mx, double my) {
        if (my < TOP || my > height - 25) return -1;
        for (int i = 0; i < cards.size(); i++) if (mx >= x(i) && mx < x(i) + CARD_W && my >= y(i) && my < y(i) + cardH()) return i;
        return -1;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 6, 0xFFE8DCC0);
        g.drawCenteredString(font, Component.translatable("screen.guidingwind.pick_wind.hint"), width / 2, 17, 0xFFB8AC94);
        String chosen = WindPacks.chosen(place);
        int over = at(mouseX, mouseY);
        g.enableScissor(0, TOP - 1, width, height - 25);
        for (int i = 0; i < cards.size(); i++) {
            if (y(i) > height || y(i) + cardH() < TOP) continue;
            if (cards.get(i).equals(NEW)) { // a new mix
                int x = x(i), y = y(i);
                g.fill(x, y, x + CARD_W, y + cardH(), i == over ? 0xA0FFFFFF : 0x60000000);
                g.fill(x + 1, y + 1, x + CARD_W - 1, y + cardH() - 1, 0xFF1A1410);
                int cx = x + CARD_W / 2, cy = y + cardH() / 2 - 6, c = i == over ? 0xFFFFE08A : 0xFFE8DCC0;
                g.fill(cx - 9, cy - 1, cx + 9, cy + 2, c);
                g.fill(cx - 1, cy - 9, cx + 2, cy + 10, c);
                g.drawCenteredString(font, font.plainSubstrByWidth(Component.translatable("screen.guidingwind.pick_wind.new").getString(), CARD_W - 4), cx, y + cardH() - 10, c);
                continue;
            }
            String s = cards.get(i), style = s.isEmpty() ? com.repit.guidingwind.client.WindGuide.automatic(place) : WindSkin.draw(s);
            boolean now = s.isEmpty() ? chosen == null : chosen != null && WindSkin.base(chosen).equals(s);
            int x = x(i), y = y(i);
            g.fill(x, y, x + CARD_W, y + cardH(), now ? 0xFFFFE08A : i == over ? 0xA0FFFFFF : 0x60000000);
            g.fill(x + 1, y + 1, x + CARD_W - 1, y + cardH() - 1, 0xFF1A1410);
            WindPreview3D.draw(g, x + 1, y + 1, x + CARD_W - 1, y + cardH() - 12, style, WindPacks.of(style));
            Component name = WindPacks.name(style);
            String text = (made(s) ? "\u2605 " : "") + (s.isEmpty() ? Component.translatable("screen.guidingwind.automatic_short").getString() : name.getString());
            g.drawCenteredString(font, font.plainSubstrByWidth(text, CARD_W - 4), x + CARD_W / 2, y + cardH() - 10, now ? 0xFFFFE08A : 0xFFFFFFFF);
            if (!s.isEmpty()) {
                boolean on = i == over && pencil(i, mouseX, mouseY);
                g.fill(x + CARD_W - 15, y + 2, x + CARD_W - 2, y + 15, on ? 0xFFFFE08A : 0xA0605040);
                g.renderItem(QUILL, x + CARD_W - 17, y);
            }
        }
        g.disableScissor();
        if (over >= 0) {
            String s = cards.get(over);
            g.renderTooltip(font, s.equals(NEW) ? Component.translatable("screen.guidingwind.pick_wind.new_hint") : pencil(over, mouseX, mouseY) ? Component.translatable("screen.guidingwind.pick_wind.edit")
                    : s.isEmpty() ? Component.translatable("screen.guidingwind.automatic", WindPacks.name(com.repit.guidingwind.client.WindGuide.automatic(place)))
                    : made(s) ? Component.translatable("screen.guidingwind.pick_wind.made") : WindPacks.name(WindSkin.draw(s)), mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        int i = at(mx, my);
        if (i < 0) return false;
        if (cards.get(i).equals(NEW)) { // its particles first, then its name and settings; back here, it can be chosen
            minecraft.setScreen(new ParticleBrowserScreen(new WindWorkshopScreen(this, WindPacks.newCustom())));
            return true;
        }
        if (pencil(i, mx, my)) {
            minecraft.setScreen(new WindWorkshopScreen(this, cards.get(i)));
            return true;
        }
        String s = cards.get(i).isEmpty() ? null : cards.get(i);
        for (String p : everywhere ? WindPacks.PLACES : List.of(place)) WindPacks.choose(p, s);
        WindPacks.save();
        onClose();
        return true;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        com.repit.guidingwind.client.screen.Leather.panel(g, 0, 0, width, height);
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
