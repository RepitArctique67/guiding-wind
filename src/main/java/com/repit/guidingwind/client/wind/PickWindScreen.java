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

    public PickWindScreen(Screen parent, String place) {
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

    private boolean beastPencil(int i, double mx, double my) {
        return !beasts.get(i).equals(NEW) && mx >= bx(i) + CARD_W - 16 && my < by(i) + 16;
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
        int wind = at(mouseX, mouseY), beast = beastAt(mouseX, mouseY);
        graphics.enableScissor(0, TOP - 1, width, height - 25);
        drawHeadings(graphics);
        for (int i = 0; i < cards.size(); i++)
            if (y(i) <= height && y(i) + cardH() >= TOP) drawWindCard(graphics, i, i == wind, mouseX, mouseY);
        for (int i = 0; i < beasts.size(); i++)
            if (by(i) <= height && by(i) + cardH() >= TOP) drawBeastCard(graphics, i, i == beast, mouseX, mouseY);
        graphics.disableScissor();
        if (beast >= 0) graphics.renderTooltip(font, beastHint(beast, mouseX, mouseY), mouseX, mouseY);
        if (wind >= 0) graphics.renderTooltip(font, windHint(wind, mouseX, mouseY), mouseX, mouseY);
    }

    private void drawHeadings(GuiGraphics graphics) {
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
    }

    private void drawWindCard(GuiGraphics graphics, int i, boolean hover, int mouseX, int mouseY) {
        int x = x(i), y = y(i);
        String choice = cards.get(i);
        if (choice.equals(NEW)) {
            drawNewCard(graphics, x, y, hover, "screen.guidingwind.pick_wind.new");
            return;
        }
        String style = choice.isEmpty() ? WindGuide.automatic(place) : WindSkin.draw(choice);
        boolean now = leads(choice);
        drawFrame(graphics, x, y, now, hover);
        WindPreview3D.draw(graphics, x + 1, y + 1, x + CARD_W - 1, y + cardH() - 12, style, WindPacks.of(style));
        Component name =
                choice.isEmpty() ? Component.translatable("screen.guidingwind.automatic_short") : WindPacks.name(style);
        drawName(
                graphics,
                x,
                y,
                (made(choice) ? "\u2605 " : "") + name.getString(),
                now ? Palette.CHOSEN : Palette.WHITE);
        if (!choice.isEmpty()) drawPencil(graphics, x, y, hover && pencil(i, mouseX, mouseY));
    }

    /** This wind is the one that shows the way here ("": automatic); none is when a creature does. */
    private boolean leads(String choice) {
        if (!creature().isEmpty()) return false;
        String chosen = WindPacks.chosen(place);
        return choice.isEmpty()
                ? chosen == null
                : chosen != null && WindSkin.base(chosen).equals(choice);
    }

    private void drawBeastCard(GuiGraphics graphics, int i, boolean hover, int mouseX, int mouseY) {
        int x = bx(i), y = by(i);
        String subject = beasts.get(i);
        if (subject.equals(NEW)) {
            drawNewCard(graphics, x, y, hover, "screen.guidingwind.pick_wind.other_creature");
            return;
        }
        boolean now = subject.equals(creature());
        drawFrame(graphics, x, y, now, hover);
        int top = Math.max(TOP - 1, y + 1), bottom = Math.min(height - 25, y + cardH() - 12);
        if (bottom > top) {
            graphics.enableScissor(x + 1, top, x + CARD_W - 1, bottom); // nothing out of its card
            drawBeast(graphics, subject, x + CARD_W / 2, y + cardH() - 14, cardH() - 16);
            graphics.disableScissor(); // back to the list's own clip
        }
        drawName(graphics, x, y, GuideDef.name(subject).getString(), now ? Palette.CHOSEN : Palette.WHITE);
        drawPencil(graphics, x, y, hover && beastPencil(i, mouseX, mouseY));
    }

    /** The last card of the winds and of the creatures: a big "+". */
    private void drawNewCard(GuiGraphics graphics, int x, int y, boolean hover, String name) {
        drawFrame(graphics, x, y, false, hover);
        int cx = x + CARD_W / 2, cy = y + cardH() / 2 - 6, color = hover ? Palette.CHOSEN : Palette.TEXT;
        graphics.fill(cx - 9, cy - 1, cx + 9, cy + 2, color);
        graphics.fill(cx - 1, cy - 9, cx + 2, cy + 10, color);
        drawName(graphics, x, y, Component.translatable(name).getString(), color);
    }

    private void drawFrame(GuiGraphics graphics, int x, int y, boolean now, boolean hover) {
        int edge = now ? Palette.CHOSEN : hover ? Palette.CARD_EDGE_HOVER : Palette.CARD_EDGE;
        graphics.fill(x, y, x + CARD_W, y + cardH(), edge);
        graphics.fill(x + 1, y + 1, x + CARD_W - 1, y + cardH() - 1, Palette.SCENE);
    }

    /** At the bottom of a card, cut to its width. */
    private void drawName(GuiGraphics graphics, int x, int y, String name, int color) {
        String cut = font.plainSubstrByWidth(name, CARD_W - 4);
        graphics.drawCenteredString(font, cut, x + CARD_W / 2, y + cardH() - 10, color);
    }

    private void drawPencil(GuiGraphics graphics, int x, int y, boolean hover) {
        graphics.fill(x + CARD_W - 15, y + 2, x + CARD_W - 2, y + 15, hover ? Palette.CHOSEN : 0xA0605040);
        graphics.renderItem(QUILL, x + CARD_W - 17, y);
    }

    private Component windHint(int i, int mouseX, int mouseY) {
        String wind = cards.get(i);
        if (wind.equals(NEW)) return Component.translatable("screen.guidingwind.pick_wind.new_hint");
        if (pencil(i, mouseX, mouseY)) return Component.translatable("screen.guidingwind.pick_wind.edit");
        if (wind.isEmpty())
            return Component.translatable("screen.guidingwind.automatic", WindPacks.name(WindGuide.automatic(place)));
        return made(wind)
                ? Component.translatable("screen.guidingwind.pick_wind.made")
                : WindPacks.name(WindSkin.draw(wind));
    }

    private Component beastHint(int i, int mouseX, int mouseY) {
        String beast = beasts.get(i);
        if (beast.equals(NEW)) return Component.translatable("screen.guidingwind.pick_wind.other_creature_hint");
        return beastPencil(i, mouseX, mouseY)
                ? Component.translatable("screen.guidingwind.pick_wind.edit_creature")
                : GuideDef.name(beast);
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
            else if (beastPencil(beast, mx, my)) {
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
