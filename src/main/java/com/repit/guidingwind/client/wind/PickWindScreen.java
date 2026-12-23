package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.GuideScreen;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.screen.Leading;
import com.repit.guidingwind.client.screen.Leather;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Chooses what shows the way in one kind of place: above, every wind with its picture (those made for that place first, "automatic" first); below a line, the creatures. */
public class PickWindScreen extends Screen {
    private static final int TOP = 30, HEAD = 13, CARD_W = 98;
    /** The winds of the mod, in the order they are offered. */
    public static final List<String> WINDS =
            List.of("own", "own_fire", "firefly", "bubble", "dust_ball", "mist", "tumbleweed", "ally");

    private static final ItemStack QUILL = new ItemStack(Items.FEATHER);
    private static boolean everywhere;
    private final Screen parent;
    private final String place;
    /** "" is automatic. */
    private final List<String> cards = new ArrayList<>();

    private static final String NEW = "+";
    /** The creatures: those already chosen somewhere and the guides of packs, then "another one". */
    private final List<String> beasts = new ArrayList<>();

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
        for (String s : WINDS)
            if (!made(s) && !WindPacks.former(s) && !WindRules.banned(WindSkin.draw(s))) cards.add(s);
        for (String s : WindPacks.customs()) if (!WindRules.banned(s)) cards.add(s);
        if (!WindRules.banned("custom")) cards.add(NEW);
        beasts.clear();
        Set<String> seen = new LinkedHashSet<>();
        for (String p : WindPacks.PLACES) seen.add(GuideDef.chosenFor(p));
        seen.add(ClientConfig.GUIDE.get().trim());
        WindPacks.all().values().stream().filter(d -> d.guide() != null).forEach(d -> seen.add(d.id().toString()));
        seen.remove("");
        for (var p : GuideAccess.posters()) seen.add(p.choice());
        for (String s : seen) if (GuideDef.of(s) != null && GuideAccess.fits(s, place)) beasts.add(s);
        if (GuideAccess.creative()
                || beasts.size()
                        < GuideAccess.owned().size() + GuideAccess.free().size()) beasts.add(NEW);
    }

    private String creature() {
        return GuideDef.chosenFor(place);
    }

    private int rows(int n) {
        return (n + cols() - 1) / cols();
    }

    /** Where the creatures' heading is, under the winds. */
    private int line() {
        return TOP + HEAD + rows(cards.size()) * (cardH() + 4) + 4 - scroll;
    }

    private int bx(int i) {
        return x(i);
    }

    private int by(int i) {
        return line() + HEAD + i / cols() * (cardH() + 4);
    }

    private int beastAt(double mx, double my) {
        if (my < TOP || my > height - 25) return -1;
        for (int i = 0; i < beasts.size(); i++)
            if (mx >= bx(i) && mx < bx(i) + CARD_W && my >= by(i) && my < by(i) + cardH()) return i;
        return -1;
    }

    /** Its pack says that it suits this place. */
    private boolean made(String style) {
        return WindPacks.packOf(style).contexts().contains(place);
    }

    private int cols() {
        return Math.max(1, Math.min(6, (width - 12) / (CARD_W + 4)));
    }

    /** All the winds fit on the page. */
    private int cardH() {
        return Math.max(
                48,
                Math.min(
                        58,
                        (height - TOP - 2 * HEAD - 30) / Math.max(1, rows(cards.size()) + rows(beasts.size())) - 4));
    }

    private int x(int i) {
        return (width - cols() * (CARD_W + 4) + 4) / 2 + i % cols() * (CARD_W + 4);
    }

    private int y(int i) {
        return TOP + HEAD + i / cols() * (cardH() + 4) - scroll;
    }

    @Override
    protected void init() {
        fill();
        scroll = Math.max(0, Math.min(scroll, most()));
        int w = Math.min(150, (width - 24) / 2), x0 = width / 2 - w - 2;
        addRenderableWidget(Button.builder(others(), b -> {
                    everywhere = !everywhere;
                    b.setMessage(others());
                })
                .bounds(x0, height - 22, w, 18)
                .build(Leather.Strip::new));
        addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
                .bounds(x0 + w + 4, height - 22, w, 18)
                .build(Leather.Strip::new));
    }

    private int most() {
        return Math.max(
                0, 2 * HEAD + 4 + (rows(cards.size()) + rows(beasts.size())) * (cardH() + 4) - (height - TOP - 25));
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
        return Component.translatable(
                "screen.guidingwind.pick_wind.everywhere",
                Component.translatable(everywhere ? "options.on" : "options.off"));
    }

    private int at(double mx, double my) {
        if (my < TOP || my > height - 25) return -1;
        for (int i = 0; i < cards.size(); i++)
            if (mx >= x(i) && mx < x(i) + CARD_W && my >= y(i) && my < y(i) + cardH()) return i;
        return -1;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        g.drawCenteredString(font, title, width / 2, 6, 0xFFE8DCC0);
        g.drawCenteredString(
                font, Component.translatable("screen.guidingwind.pick_wind.hint"), width / 2, 17, 0xFFB8AC94);
        String chosen = creature().isEmpty() ? WindPacks.chosen(place) : "-"; // a creature: no wind is lit
        int over = at(mouseX, mouseY);
        g.enableScissor(0, TOP - 1, width, height - 25);
        int left = x(0), right = x(0) + cols() * (CARD_W + 4) - 4;
        g.drawString(
                font,
                Component.translatable("screen.guidingwind.pick_wind.winds"),
                left,
                TOP + 2 - scroll,
                0xFFE8DCC0,
                false);
        Component beastsName = Component.translatable("screen.guidingwind.pick_wind.creatures");
        g.drawString(font, beastsName, left, line() + 2, 0xFFE8DCC0, false);
        g.fill(
                left + font.width(beastsName) + 6,
                line() + 6,
                right,
                line() + 7,
                0x80E8DCC0); // the line between winds and creatures
        for (int i = 0; i < cards.size(); i++) {
            if (y(i) > height || y(i) + cardH() < TOP) continue;
            if (cards.get(i).equals(NEW)) { // a new mix
                int x = x(i), y = y(i);
                g.fill(x, y, x + CARD_W, y + cardH(), i == over ? 0xA0FFFFFF : 0x60000000);
                g.fill(x + 1, y + 1, x + CARD_W - 1, y + cardH() - 1, 0xFF1A1410);
                int cx = x + CARD_W / 2, cy = y + cardH() / 2 - 6, c = i == over ? 0xFFFFE08A : 0xFFE8DCC0;
                g.fill(cx - 9, cy - 1, cx + 9, cy + 2, c);
                g.fill(cx - 1, cy - 9, cx + 2, cy + 10, c);
                g.drawCenteredString(
                        font,
                        font.plainSubstrByWidth(
                                Component.translatable("screen.guidingwind.pick_wind.new")
                                        .getString(),
                                CARD_W - 4),
                        cx,
                        y + cardH() - 10,
                        c);
                continue;
            }
            String s = cards.get(i), style = s.isEmpty() ? WindGuide.automatic(place) : WindSkin.draw(s);
            boolean now = s.isEmpty()
                    ? chosen == null
                    : chosen != null
                            && !chosen.equals("-")
                            && WindSkin.base(chosen).equals(s);
            int x = x(i), y = y(i);
            g.fill(x, y, x + CARD_W, y + cardH(), now ? 0xFFFFE08A : i == over ? 0xA0FFFFFF : 0x60000000);
            g.fill(x + 1, y + 1, x + CARD_W - 1, y + cardH() - 1, 0xFF1A1410);
            WindPreview3D.draw(g, x + 1, y + 1, x + CARD_W - 1, y + cardH() - 12, style, WindPacks.of(style));
            Component name = WindPacks.name(style);
            String text = (made(s) ? "\u2605 " : "")
                    + (s.isEmpty()
                            ? Component.translatable("screen.guidingwind.automatic_short")
                                    .getString()
                            : name.getString());
            g.drawCenteredString(
                    font,
                    font.plainSubstrByWidth(text, CARD_W - 4),
                    x + CARD_W / 2,
                    y + cardH() - 10,
                    now ? 0xFFFFE08A : 0xFFFFFFFF);
            if (!s.isEmpty()) {
                boolean on = i == over && pencil(i, mouseX, mouseY);
                g.fill(x + CARD_W - 15, y + 2, x + CARD_W - 2, y + 15, on ? 0xFFFFE08A : 0xA0605040);
                g.renderItem(QUILL, x + CARD_W - 17, y);
            }
        }
        int beastOver = beastAt(mouseX, mouseY);
        for (int i = 0; i < beasts.size(); i++) {
            int x = bx(i), y = by(i);
            if (y > height || y + cardH() < TOP) continue;
            String s = beasts.get(i);
            boolean now = s.equals(creature()), on = i == beastOver;
            g.fill(x, y, x + CARD_W, y + cardH(), now ? 0xFFFFE08A : on ? 0xA0FFFFFF : 0x60000000);
            g.fill(x + 1, y + 1, x + CARD_W - 1, y + cardH() - 1, 0xFF1A1410);
            if (s.equals(NEW)) {
                int cx = x + CARD_W / 2, cy = y + cardH() / 2 - 6, c = on ? 0xFFFFE08A : 0xFFE8DCC0;
                g.fill(cx - 9, cy - 1, cx + 9, cy + 2, c);
                g.fill(cx - 1, cy - 9, cx + 2, cy + 10, c);
                g.drawCenteredString(
                        font,
                        font.plainSubstrByWidth(
                                Component.translatable("screen.guidingwind.pick_wind.other_creature")
                                        .getString(),
                                CARD_W - 4),
                        cx,
                        y + cardH() - 10,
                        c);
                continue;
            }
            int top = Math.max(TOP - 1, y + 1), bottom = Math.min(height - 25, y + cardH() - 12);
            if (bottom > top) {
                g.enableScissor(x + 1, top, x + CARD_W - 1, bottom); // nothing out of its card
                drawBeast(g, s, x + CARD_W / 2, y + cardH() - 14, cardH() - 16);
                g.disableScissor(); // back to the list's own clip
            }
            g.drawCenteredString(
                    font,
                    font.plainSubstrByWidth(GuideDef.name(s).getString(), CARD_W - 4),
                    x + CARD_W / 2,
                    y + cardH() - 10,
                    now ? 0xFFFFE08A : 0xFFFFFFFF);
            boolean pen = on && mouseX >= x + CARD_W - 16 && mouseY < y + 16;
            g.fill(x + CARD_W - 15, y + 2, x + CARD_W - 2, y + 15, pen ? 0xFFFFE08A : 0xA0605040);
            g.renderItem(QUILL, x + CARD_W - 17, y);
        }
        g.disableScissor();
        if (beastOver >= 0) {
            String s = beasts.get(beastOver);
            boolean pen = !s.equals(NEW) && mouseX >= bx(beastOver) + CARD_W - 16 && mouseY < by(beastOver) + 16;
            g.renderTooltip(
                    font,
                    s.equals(NEW)
                            ? Component.translatable("screen.guidingwind.pick_wind.other_creature_hint")
                            : pen
                                    ? Component.translatable("screen.guidingwind.pick_wind.edit_creature")
                                    : GuideDef.name(s),
                    mouseX,
                    mouseY);
        }
        if (over >= 0) {
            String s = cards.get(over);
            g.renderTooltip(
                    font,
                    s.equals(NEW)
                            ? Component.translatable("screen.guidingwind.pick_wind.new_hint")
                            : pencil(over, mouseX, mouseY)
                                    ? Component.translatable("screen.guidingwind.pick_wind.edit")
                                    : s.isEmpty()
                                            ? Component.translatable(
                                                    "screen.guidingwind.automatic",
                                                    WindPacks.name(WindGuide.automatic(place)))
                                            : made(s)
                                                    ? Component.translatable("screen.guidingwind.pick_wind.made")
                                                    : WindPacks.name(WindSkin.draw(s)),
                    mouseX,
                    mouseY);
        }
    }

    private final Map<String, LivingEntity> models = new HashMap<>();

    /** The creature standing, its feet at (cx, base); its egg when it has no model to draw here. */
    private void drawBeast(GuiGraphics g, String id, int cx, int base, int room) {
        var e = models.computeIfAbsent(id, k -> {
            try {
                var type = BuiltInRegistries.ENTITY_TYPE
                        .getOptional(ResourceLocation.tryParse(GuideDef.of(k).subject()))
                        .orElse(null);
                return type != null
                                && minecraft.level != null
                                && type.create(minecraft.level) instanceof LivingEntity le
                        ? le
                        : null;
            } catch (RuntimeException ex) {
                return null;
            }
        });
        if (e == null) {
            g.pose().pushPose();
            g.pose().translate(cx - 16, base - room / 2f - 16, 0);
            g.pose().scale(2, 2, 1);
            g.renderItem(Leading.icon(id), 0, 0);
            g.pose().popPose();
            return;
        }
        float scale = Math.min(
                room * 0.75f / Math.max(0.4f, e.getBbHeight()), (CARD_W - 24) / Math.max(0.4f, e.getBbWidth() * 2.2f));
        var rot = new Quaternionf().rotateZ((float) Math.PI).rotateX(-0.2f).rotateY(2.5f);
        InventoryScreen.renderEntityInInventory(g, cx, base, scale, new Vector3f(), rot, null, e);
    }

    /** What shows the way in the places chosen: a creature, or a wind ({@code ""} for the creature, null for automatic). */
    private void choose(String creature, String wind) {
        for (String p : everywhere ? WindPacks.PLACES : List.of(place)) {
            GuideDef.chooseFor(p, creature);
            if (creature.isEmpty()) WindPacks.choose(p, wind);
        }
        WindPacks.save();
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        int b = beastAt(mx, my);
        if (b >= 0) {
            String s = beasts.get(b);
            if (s.equals(NEW))
                minecraft.setScreen(IdPickerScreen.guides(this, id -> choose(id, WindPacks.chosen(place))));
            else if (mx >= bx(b) + CARD_W - 16 && my < by(b) + 16) {
                if (!s.equals(creature())) choose(s, null);
                minecraft.setScreen(new GuideScreen(this, place));
            } else {
                choose(s, null);
                onClose();
            }
            return true;
        }
        int i = at(mx, my);
        if (i < 0) return false;
        if (cards.get(i).equals(NEW)) { // its particles first, then its name and settings; back here, it can be chosen
            minecraft.setScreen(ParticleBrowserScreen.forNew(new WindWorkshopScreen(this, WindPacks.newCustom())));
            return true;
        }
        if (pencil(i, mx, my)) {
            minecraft.setScreen(new WindWorkshopScreen(this, cards.get(i)));
            return true;
        }
        choose("", cards.get(i).isEmpty() ? null : cards.get(i)); // a wind again
        onClose();
        return true;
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
