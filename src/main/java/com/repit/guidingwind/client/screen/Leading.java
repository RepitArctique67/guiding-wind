package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.MobGuide;
import com.repit.guidingwind.client.WindGuide;
import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.item.*;

/** While one is being guided: who leads, where to and how far, at the foot of the left page, with two small buttons. */
public final class Leading {
    private static final String[] STOP = {"#.....#", ".#...#.", "..#.#..", "...#...", "..#.#..", ".#...#.", "#.....#"},
            AWAY = {"...#...", "...#...", "#..#..#", ".#.#.#.", "..###..", "...#...", "#######"},
            BACK = {"...#...", "..###..", ".#.#.#.", "#..#..#", "...#...", ".......", "#######"};

    static boolean on() {
        return WindGuide.active();
    }

    static void draw(SplitPage page, GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        var target = WindGuide.target();
        boolean creature = MobGuide.leads(), away = MobGuide.away();
        band(graphics, x, y, x + 135, y + 22);
        graphics.renderItem(creature ? icon(GuideDef.chosen()) : new ItemStack(Items.FEATHER), x + 2, y + 2);
        Component who = Component.translatable(
                creature && away ? "screen.guidingwind.leading.rests" : "screen.guidingwind.leading",
                creature
                        ? GuideDef.name(GuideDef.chosen())
                        : Component.translatable("screen.guidingwind.leading.wind"));
        String name = WindGuide.leadingTo(),
                to =
                        target == null
                                ? Component.translatable("screen.guidingwind.leading.out")
                                        .getString()
                                : page.wayTo(target.pos());
        int room = creature ? 82 : 98;
        page.slide(graphics, who.getString(), x + 21, y + 2, room, CREAM, true);
        page.slide(graphics, name.isEmpty() ? to : name + ", " + to, x + 21, y + 12, room, BAND_SOFT, true);
        if (creature)
            small(
                    page,
                    graphics,
                    x + 103,
                    y + 4,
                    away ? BACK : AWAY,
                    away ? "screen.guidingwind.leading.call" : "screen.guidingwind.leading.away",
                    mouseX,
                    mouseY,
                    () -> MobGuide.call(page.minecraft.player));
        small(page, graphics, x + 119, y + 4, STOP, "screen.guidingwind.leading.stop", mouseX, mouseY, WindGuide::end);
    }

    /** The creature's egg, or a lead for a model. */
    public static ItemStack icon(String guide) {
        if (guide.startsWith("{")) guide = GuideDef.subject(guide);
        var id = ResourceLocation.tryParse(guide);
        var type = id == null
                ? null
                : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
        var egg = type == null ? null : SpawnEggItem.byId(type);
        return new ItemStack(egg == null ? Items.LEAD : egg);
    }

    /** A small button with a sign on it; its name beside the mouse. */
    static void small(
            SplitPage page,
            GuiGraphics graphics,
            int x,
            int y,
            String[] sign,
            String key,
            int mouseX,
            int mouseY,
            Runnable action) {
        boolean hover = page.over(mouseX, mouseY, x, y, 14, 14);
        raised(graphics, x, y, x + 13, y + 13, STRIP, hover);
        pixels(graphics, sign, x + 3, y + 3, hover ? INK_RED : INK);
        Component name = Component.translatable(key);
        if (hover) page.book.tooltip(List.of(name));
        page.book.hits.add(new Hit(x, y, x + 14, y + 14, action, name.getString()));
    }

    private Leading() {}
}
