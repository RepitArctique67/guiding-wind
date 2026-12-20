package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import com.repit.guidingwind.target.CompassTarget;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.PacketDistributor;

/** Every creature the player scanned (Field Guide), by kind; a click opens its profile, with its routes. */
final class BestiaryPage extends ListPage {
    static final int PROFILE_H = 104;

    BestiaryPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String q, List<String> modTokens) {
        unlockRow(3);

        if (profileKey != null) { // M2: one mob's profile (3D model, wax seal), then its routes
            for (var b : book.beasts) {
                if (!b.key().equals(profileKey)) continue;
                shown.add(new Row(Kind.PROFILE, null, 0, b.title(), "", b.icon(), "", null, "", b.key(), 0));
                for (int i = 0; i < b.routes().size(); i++) {
                    var r = b.routes().get(i);
                    shown.add(new Row(Kind.ROUTE, null, MissionsPage.rowCost(r), r.label(), "", ItemStack.EMPTY, "", null, "", b.key(), i));
                }
                return;
            }
            profileKey = null; // the mob is gone from the list
        }
        Map<BeastGroup, List<OpenCompassPayload.MissionEntry>> sections = new EnumMap<>(BeastGroup.class);
        for (var b : book.beasts) {
            String ns = CompassScreen.beastNs(b);
            Mod mod = book.mods.get(ns);
            if (!q.isEmpty() && !(b.title().getString() + " " + b.key() + " " + (mod == null ? "" : mod.name())).toLowerCase(Locale.ROOT).contains(q)) continue;
            if (!modTokens.isEmpty() && (mod == null || modTokens.stream().noneMatch(mod::matches))) continue;
            sections.computeIfAbsent(group(b), k -> new ArrayList<>()).add(b);
        }
        boolean searching = !q.isEmpty() || !modTokens.isEmpty();
        sections.forEach((grp, list) -> {
            list.sort(Comparator.comparing(b -> b.title().getString()));
            String head = CompassScreen.BESTIARY + "/group/" + grp.name();
            boolean foldedGroup = !searching && CompassScreen.FOLDED_MODS.contains(head);
            shown.add(new Row(Kind.HEADER, null, 0, Component.translatable("screen.guidingwind.bestiary.group." + grp.name().toLowerCase(Locale.ROOT)),
                    String.valueOf(list.size()), ItemStack.EMPTY, "", null, head, null, foldedGroup ? 1 : 0));
            if (foldedGroup) return;
            for (var b : list) {
                boolean folded = !CompassScreen.OPEN_BEASTS.contains(b.key()) || (progress.tiersEnabled() && book.beastTier.getOrDefault(b.key(), 0) > progress.tier(3));
                Mod mod = book.mods.get(CompassScreen.beastNs(b));
                String sub = (mod == null ? CompassScreen.beastNs(b) : mod.name()) + " · " + (b.routes().stream().filter(OpenCompassPayload.RouteEntry::hearts).findFirst()
                        .map(r -> Component.translatable("screen.guidingwind.hearts", com.repit.guidingwind.mission.Missions.hearts(r.cost())).getString())
                        .orElse(b.routes().isEmpty() ? Component.translatable("screen.guidingwind.missions.noroute").getString() : ""));
                shown.add(new Row(Kind.MISSION, null, 0, b.title(), sub, b.icon(), "", null, "", b.key(), folded ? 1 : 0));
                if (folded) continue;
                for (int i = 0; i < b.routes().size(); i++) {
                    var r = b.routes().get(i);
                    shown.add(new Row(Kind.ROUTE, null, MissionsPage.rowCost(r), r.label(), "", ItemStack.EMPTY, "", null, "", b.key(), i));
                }
            }
        });
    }

    /** Bestiary mob whose profile is open (null = the list). */
    static String profileKey;

    final Map<String, net.minecraft.world.entity.LivingEntity> models = new HashMap<>();

    /** Bestiary chapters, in this order. Bosses come from the common c:bosses tag (any mod's). */
    enum BeastGroup { ANIMALS, AQUATIC, AMBIENT, MONSTERS, BOSSES, OTHERS }

    static BeastGroup group(OpenCompassPayload.MissionEntry m) {
        var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE
                .getOptional(ResourceLocation.tryParse(m.key().substring(CompassScreen.BEAST_KEY.length()))).orElse(null);
        if (type == null) return BeastGroup.OTHERS;
        if (type.is(net.neoforged.neoforge.common.Tags.EntityTypes.BOSSES)) return BeastGroup.BOSSES;
        return switch (type.getCategory()) {
            case CREATURE -> BeastGroup.ANIMALS;
            case WATER_CREATURE, WATER_AMBIENT, UNDERGROUND_WATER_CREATURE, AXOLOTLS -> BeastGroup.AQUATIC;
            case AMBIENT -> BeastGroup.AMBIENT;
            case MONSTER -> BeastGroup.MONSTERS;
            default -> BeastGroup.OTHERS;
        };
    }

    /** The tracked mob turning slowly on a paper plinth, its name, mod and price, and the red wax seal that starts the hunt. */
    void drawProfile(GuiGraphics g, Row r, int ry, int mouseX, int mouseY) {
        button(g, listX, ry + 1, Component.translatable("screen.guidingwind.profile.back").getString(), Style.LINK, mouseX, mouseY,
                ry + 1 >= listY ? () -> { profileKey = null; scroll = 0; refresh(); } : null); // clickable only while visible
        var b = book.beasts.stream().filter(x -> x.key().equals(r.missionKey())).findFirst().orElse(null);
        g.drawString(font, fit(r.title(), listW), listX, ry + 13, INK, false);
        if (b != null) {
            Mod mod = book.mods.get(CompassScreen.beastNs(b));
            String sub = (mod == null ? CompassScreen.beastNs(b) : mod.name()) + " · " + Component.translatable("screen.guidingwind.bestiary.group." + group(b).name().toLowerCase(Locale.ROOT)).getString();
            g.drawString(font, fit(sub, listW), listX, ry + 23, INK_SOFT, false);
        }
        rule(g, listX, ry + 33, listW);
        int cx = listX + listW / 2, base = ry + 80;
        g.fill(cx - 26, base, cx + 26, base + 3, 0x66603C1E); // plinth shadow
        g.fill(cx - 22, base - 1, cx + 22, base, 0xAA603C1E);
        var e = model(r.missionKey());
        if (e != null) {
            float size = Math.max(e.getBbHeight(), e.getBbWidth());
            float scale = Math.min(30, 40 / Math.max(0.4f, size));
            float angle = (float) ((System.currentTimeMillis() % 12000L) / 12000.0 * Math.PI * 2);
            var rot = new org.joml.Quaternionf().rotateZ((float) Math.PI).rotateX(-0.25f).rotateY(angle);
            g.enableScissor(listX, Math.max(listY, ry + 35), listX + listW, base + 2);
            net.minecraft.client.gui.screens.inventory.InventoryScreen.renderEntityInInventory(g, cx, base, scale,
                    new org.joml.Vector3f(0, 0, 0), rot, null, e);
            g.disableScissor(); // pops back to the list's clip (scissors stack)
        } else {
            g.renderItem(r.icon(), cx - 8, base - 24);
        }
        int locked = progress.tiersEnabled() && book.beastTier.getOrDefault(r.missionKey(), 0) > progress.tier(3) ? book.beastTier.get(r.missionKey()) : 0;
        var first = b == null || b.routes().isEmpty() ? null : b.routes().get(0);
        boolean can = locked == 0 && first != null && canPay(MissionsPage.rowCost(first));
        int btnY = ry + PROFILE_H - 20;
        Runnable hunt = can && btnY >= listY && btnY + BTN_H <= listY + listH ? () -> {
            PacketDistributor.sendToServer(new SelectMissionRoutePayload(r.missionKey(), 0));
            book.onClose();
        } : null;
        String label = locked > 0 ? Component.translatable("screen.guidingwind.tier.short", locked).getString()
                : Component.translatable("screen.guidingwind.profile.hunt").getString() + (first == null ? "" : " " + price(MissionsPage.rowCost(first)).text());
        label = fit(label, listW - 2 * BTN_PAD);
        Style st = can ? Style.WAX : Style.LOCKED;
        button(g, listX + (listW - buttonW(label, st)) / 2, btnY, label, st, mouseX, mouseY, hunt);
        rule(g, listX + 4, ry + PROFILE_H - 1, listW - 8);
    }

    /** A client-side copy of the mob for the 3D view (cached; none if it cannot be built or is not alive). */
    net.minecraft.world.entity.LivingEntity model(String key) {
        if (models.containsKey(key)) return models.get(key);
        net.minecraft.world.entity.LivingEntity e = null;
        try {
            var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.tryParse(key.substring(CompassScreen.BEAST_KEY.length()))).orElse(null);
            if (type != null && minecraft.level != null && type.create(minecraft.level) instanceof net.minecraft.world.entity.LivingEntity le) e = le;
        } catch (RuntimeException ignored) {
        }
        models.put(key, e);
        return e;
    }

    @Override
    boolean searchable() {
        return profileKey == null;
    }

    @Override
    String emptyKey() {
        return book.beasts.isEmpty() ? "screen.guidingwind.bestiary.empty" : "screen.guidingwind.empty";
    }

    @Override
    void choose(Row r) {
        if (r.kind() != Kind.MISSION) { super.choose(r); return; }
        if (lockedTier(r) > 0) return; // a mob of a tier not yet opened
        profileKey = r.missionKey(); // open its profile
        cursor = -1;
        scroll = 0;
        refresh();
    }
}
