package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.network.PacketDistributor;

/** Every creature the player scanned (Field Guide), by kind; a click opens its profile, with its routes. */
final class BestiaryPage extends SplitPage {
    BestiaryPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String q, List<String> modTokens) {
        unlockRow(3);
        Map<BeastGroup, List<OpenCompassPayload.MissionEntry>> sections = new EnumMap<>(BeastGroup.class);
        for (var b : book.beasts) {
            String ns = CompassScreen.beastNs(b);
            Mod mod = book.mods.get(ns);
            if (!q.isEmpty()
                    && !(b.title().getString() + " " + b.key() + " " + (mod == null ? "" : mod.name()))
                            .toLowerCase(Locale.ROOT)
                            .contains(q)) continue;
            if (!modTokens.isEmpty() && (mod == null || modTokens.stream().noneMatch(mod::matches))) continue;
            sections.computeIfAbsent(group(b), k -> new ArrayList<>()).add(b);
        }
        boolean searching = !q.isEmpty() || !modTokens.isEmpty();
        sections.forEach((grp, list) -> {
            list.sort(Comparator.comparing(b -> b.title().getString()));
            String head = CompassScreen.BESTIARY + "/group/" + grp.name();
            boolean foldedGroup = !searching && CompassScreen.FOLDED_MODS.contains(head);
            shown.add(new Row(
                    Kind.HEADER,
                    null,
                    0,
                    Component.translatable(
                            "screen.guidingwind.bestiary.group." + grp.name().toLowerCase(Locale.ROOT)),
                    String.valueOf(list.size()),
                    ItemStack.EMPTY,
                    "",
                    null,
                    head,
                    null,
                    foldedGroup ? 1 : 0));
            if (foldedGroup) return;
            for (var b : list) {
                Mod mod = book.mods.get(CompassScreen.beastNs(b));
                int cost = b.routes().stream()
                        .filter(OpenCompassPayload.RouteEntry::hearts)
                        .findFirst()
                        .map(MissionsPage::rowCost)
                        .orElse(0);
                shown.add(new Row(
                        Kind.MISSION,
                        null,
                        cost,
                        b.title(),
                        mod == null ? CompassScreen.beastNs(b) : mod.name(),
                        b.icon(),
                        "",
                        null,
                        "",
                        b.key(),
                        0));
            }
        });
    }

    /** Bestiary chapters, in this order. Bosses come from the common c:bosses tag (any mod's). */
    enum BeastGroup {
        ANIMALS,
        AQUATIC,
        AMBIENT,
        MONSTERS,
        BOSSES,
        OTHERS
    }

    static BeastGroup group(OpenCompassPayload.MissionEntry m) {
        var type = BuiltInRegistries.ENTITY_TYPE
                .getOptional(ResourceLocation.tryParse(m.key().substring(CompassScreen.BEAST_KEY.length())))
                .orElse(null);
        if (type == null) return BeastGroup.OTHERS;
        if (type.is(Tags.EntityTypes.BOSSES)) return BeastGroup.BOSSES;
        return switch (type.getCategory()) {
            case CREATURE -> BeastGroup.ANIMALS;
            case WATER_CREATURE, WATER_AMBIENT, UNDERGROUND_WATER_CREATURE, AXOLOTLS -> BeastGroup.AQUATIC;
            case AMBIENT -> BeastGroup.AMBIENT;
            case MONSTER -> BeastGroup.MONSTERS;
            default -> BeastGroup.OTHERS;
        };
    }

    @Override
    String emptyKey() {
        return book.beasts.isEmpty() ? "screen.guidingwind.bestiary.empty" : "screen.guidingwind.empty";
    }

    private OpenCompassPayload.MissionEntry beast() {
        for (var b : book.beasts) if (b.key().equals(chosen.missionKey())) return b;
        return null;
    }

    private OpenCompassPayload.RouteEntry route() {
        var b = beast();
        return b == null || b.routes().isEmpty()
                ? null
                : b.routes().get(Math.min(way, b.routes().size() - 1));
    }

    @Override
    boolean compact(Row r) {
        return r.kind() == Kind.MISSION;
    }

    @Override
    String goKey() {
        return "screen.guidingwind.profile.hunt";
    }

    @Override
    int price() {
        var r = route();
        return r == null ? 0 : MissionsPage.rowCost(r);
    }

    @Override
    String under() {
        var b = beast();
        return chosen.subtitle()
                + (b == null
                        ? ""
                        : ", "
                                + Component.translatable("screen.guidingwind.bestiary.group."
                                                + group(b).name().toLowerCase(Locale.ROOT))
                                        .getString());
    }

    @Override
    Component hindrance() {
        return lockedTier(chosen) == 0 && route() == null
                ? Component.translatable("screen.guidingwind.missions.noroute")
                : super.hindrance();
    }

    @Override
    void drawView(GuiGraphics g, int mouseX, int mouseY) {
        var b = beast();
        if (b == null) return;
        drawMob(
                g,
                b.key().substring(CompassScreen.BEAST_KEY.length()),
                b.icon(),
                waysTop(b.routes().size()) - 7);
        if (!b.routes().isEmpty()) drawWays(g, b.routes(), mouseX, mouseY);
    }

    @Override
    void leave() {
        PacketDistributor.sendToServer(new SelectMissionRoutePayload(
                chosen.missionKey(), Math.min(way, Math.max(0, beast().routes().size() - 1))));
    }
}
