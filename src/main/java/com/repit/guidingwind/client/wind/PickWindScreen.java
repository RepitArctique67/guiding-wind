package com.repit.guidingwind.client.wind;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.GuideScreen;
import com.repit.guidingwind.client.Palette;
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
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 6, Palette.TEXT);
        graphics.drawCenteredString(
                font, Component.translatable("screen.guidingwind.pick_wind.hint"), width / 2, 17, Palette.HINT);
        String chosen = creature().isEmpty() ? WindPacks.chosen(place) : "-"; // a creature: no wind is lit
        int over = at(mouseX, mouseY);
        graphics.enableScissor(0, TOP - 1, width, height - 25);
        int left = x(0), right = x(0) + cols() * (CARD_W + 4) - 4;
        graphics.drawString(
                font,
                Component.translatable("screen.guidingwind.pick_wind.winds"),
                left,
                TOP + 2 - scroll,
                Palette.TEXT,
                false);
        Component beastsName = Component.translatable("screen.guidingwind.pick_wind.creatures");
        graphics.drawString(font, beastsName, left, line() + 2, Palette.TEXT, false);
        // the line between winds and creatures
        graphics.fill(left + font.width(beastsName) + 6, line() + 6, right, line() + 7, 0x80E8DCC0);
        for (int i = 0; i < cards.size(); i++) {
            if (y(i) > height || y(i) + cardH() < TOP) continue;
            if (cards.get(i).equals(NEW)) { // a new mix
                int x = x(i), y = y(i);
                graphics.fill(x, y, x + CARD_W, y + cardH(), i == over ? Palette.CARD_EDGE_HOVER : Palette.CARD_EDGE);
                graphics.fill(x + 1, y + 1, x + CARD_W - 1, y + cardH() - 1, Palette.SCENE);
                int cx = x + CARD_W / 2, cy = y + cardH() / 2 - 6, color = i == over ? Palette.CHOSEN : Palette.TEXT;
                graphics.fill(cx - 9, cy - 1, cx + 9, cy + 2, color);
                graphics.fill(cx - 1, cy - 9, cx + 2, cy + 10, color);
                graphics.drawCenteredString(
                        font,
                        font.plainSubstrByWidth(
                                Component.translatable("screen.guidingwind.pick_wind.new")
                                        .getString(),
                                CARD_W - 4),
                        cx,
                        y + cardH() - 10,
                        color);
                continue;
            }
            String choice = cards.get(i), style = choice.isEmpty() ? WindGuide.automatic(place) : WindSkin.draw(choice);
            boolean now = choice.isEmpty()
                    ? chosen == null
                    : chosen != null
                            && !chosen.equals("-")
                            && WindSkin.base(chosen).equals(choice);
            int x = x(i), y = y(i);
            graphics.fill(
                    x,
                    y,
                    x + CARD_W,
                    y + cardH(),
                    now ? Palette.CHOSEN : i == over ? Palette.CARD_EDGE_HOVER : Palette.CARD_EDGE);
            graphics.fill(x + 1, y + 1, x + CARD_W - 1, y + cardH() - 1, Palette.SCENE);
            WindPreview3D.draw(graphics, x + 1, y + 1, x + CARD_W - 1, y + cardH() - 12, style, WindPacks.of(style));
            Component name = WindPacks.name(style);
            String text = (made(choice) ? "\u2605 " : "")
                    + (choice.isEmpty()
                            ? Component.translatable("screen.guidingwind.automatic_short")
                                    .getString()
                            : name.getString());
            graphics.drawCenteredString(
                    font,
                    font.plainSubstrByWidth(text, CARD_W - 4),
                    x + CARD_W / 2,
                    y + cardH() - 10,
                    now ? Palette.CHOSEN : Palette.WHITE);
            if (!choice.isEmpty()) {
                boolean on = i == over && pencil(i, mouseX, mouseY);
                graphics.fill(x + CARD_W - 15, y + 2, x + CARD_W - 2, y + 15, on ? Palette.CHOSEN : 0xA0605040);
                graphics.renderItem(QUILL, x + CARD_W - 17, y);
            }
        }
        int beastOver = beastAt(mouseX, mouseY);
        for (int i = 0; i < beasts.size(); i++) {
            int x = bx(i), y = by(i);
            if (y > height || y + cardH() < TOP) continue;
            String subject = beasts.get(i);
            boolean now = subject.equals(creature()), on = i == beastOver;
            graphics.fill(
                    x,
                    y,
                    x + CARD_W,
                    y + cardH(),
                    now ? Palette.CHOSEN : on ? Palette.CARD_EDGE_HOVER : Palette.CARD_EDGE);
            graphics.fill(x + 1, y + 1, x + CARD_W - 1, y + cardH() - 1, Palette.SCENE);
            if (subject.equals(NEW)) {
                int cx = x + CARD_W / 2, cy = y + cardH() / 2 - 6, ink = on ? Palette.CHOSEN : Palette.TEXT;
                graphics.fill(cx - 9, cy - 1, cx + 9, cy + 2, ink);
                graphics.fill(cx - 1, cy - 9, cx + 2, cy + 10, ink);
                graphics.drawCenteredString(
                        font,
                        font.plainSubstrByWidth(
                                Component.translatable("screen.guidingwind.pick_wind.other_creature")
                                        .getString(),
                                CARD_W - 4),
                        cx,
                        y + cardH() - 10,
                        ink);
                continue;
            }
            int top = Math.max(TOP - 1, y + 1), bottom = Math.min(height - 25, y + cardH() - 12);
            if (bottom > top) {
                graphics.enableScissor(x + 1, top, x + CARD_W - 1, bottom); // nothing out of its card
                drawBeast(graphics, subject, x + CARD_W / 2, y + cardH() - 14, cardH() - 16);
                graphics.disableScissor(); // back to the list's own clip
            }
            graphics.drawCenteredString(
                    font,
                    font.plainSubstrByWidth(GuideDef.name(subject).getString(), CARD_W - 4),
                    x + CARD_W / 2,
                    y + cardH() - 10,
                    now ? Palette.CHOSEN : Palette.WHITE);
            boolean pen = on && mouseX >= x + CARD_W - 16 && mouseY < y + 16;
            graphics.fill(x + CARD_W - 15, y + 2, x + CARD_W - 2, y + 15, pen ? Palette.CHOSEN : 0xA0605040);
            graphics.renderItem(QUILL, x + CARD_W - 17, y);
        }
        graphics.disableScissor();
        if (beastOver >= 0) {
            String beast = beasts.get(beastOver);
            boolean pen = !beast.equals(NEW) && mouseX >= bx(beastOver) + CARD_W - 16 && mouseY < by(beastOver) + 16;
            graphics.renderTooltip(
                    font,
                    beast.equals(NEW)
                            ? Component.translatable("screen.guidingwind.pick_wind.other_creature_hint")
                            : pen
                                    ? Component.translatable("screen.guidingwind.pick_wind.edit_creature")
                                    : GuideDef.name(beast),
                    mouseX,
                    mouseY);
        }
        if (over >= 0) {
            String hovered = cards.get(over);
            graphics.renderTooltip(
                    font,
                    hovered.equals(NEW)
                            ? Component.translatable("screen.guidingwind.pick_wind.new_hint")
                            : pencil(over, mouseX, mouseY)
                                    ? Component.translatable("screen.guidingwind.pick_wind.edit")
                                    : hovered.isEmpty()
                                            ? Component.translatable(
                                                    "screen.guidingwind.automatic",
                                                    WindPacks.name(WindGuide.automatic(place)))
                                            : made(hovered)
                                                    ? Component.translatable("screen.guidingwind.pick_wind.made")
                                                    : WindPacks.name(WindSkin.draw(hovered)),
                    mouseX,
                    mouseY);
        }
    }

    private final Map<String, LivingEntity> models = new HashMap<>();

    /** The creature standing, its feet at (cx, base); its egg when it has no model to draw here. */
    private void drawBeast(GuiGraphics graphics, String id, int cx, int base, int room) {
        var entity = models.computeIfAbsent(id, k -> {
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
                // a creature that another mod cannot create here: no picture
                return null;
            }
        });
        if (entity == null) {
            graphics.pose().pushPose();
            graphics.pose().translate(cx - 16, base - room / 2f - 16, 0);
            graphics.pose().scale(2, 2, 1);
            graphics.renderItem(Leading.icon(id), 0, 0);
            graphics.pose().popPose();
            return;
        }
        float scale = Math.min(
                room * 0.75f / Math.max(0.4f, entity.getBbHeight()),
                (CARD_W - 24) / Math.max(0.4f, entity.getBbWidth() * 2.2f));
        var rot = new Quaternionf().rotateZ((float) Math.PI).rotateX(-0.2f).rotateY(2.5f);
        InventoryScreen.renderEntityInInventory(graphics, cx, base, scale, new Vector3f(), rot, null, entity);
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
        int beast = beastAt(mx, my);
        if (beast >= 0) {
            String subject = beasts.get(beast);
            if (subject.equals(NEW))
                minecraft.setScreen(IdPickerScreen.guides(this, id -> choose(id, WindPacks.chosen(place))));
            else if (mx >= bx(beast) + CARD_W - 16 && my < by(beast) + 16) {
                if (!subject.equals(creature())) choose(subject, null);
                minecraft.setScreen(new GuideScreen(this, place));
            } else {
                choose(subject, null);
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
