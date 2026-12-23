package com.repit.guidingwind.compat.aeronautics;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.CommonConfig;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.item.CompassData;
import com.repit.guidingwind.item.GuidingCompassItem;
import com.repit.guidingwind.network.OpenCompassPayload;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.TargetCatalog;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.ModifyDefaultComponentsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Bridge with Create: Aeronautics (its Simulated core: the Navigation Table). No compile dependency: reflection,
 * and the table's NavigationTarget interface implemented with a Proxy.
 * <ul>
 *   <li>The Guiding Compass is a navigation target: put in a Navigation Table, the table's redstone points to the place the
 *   compass found (any structure, biome, mission...). Putting it in opens the book, so a destination can be chosen there.</li>
 *   <li>Sneak + use the compass on a Navigation Table: that aircraft is remembered (8 at most). The book's Aircraft page lists
 *   them; choosing one guides the wind there and points the compasses there, a compass in a table included, following it
 *   live while it flies (its table's position in the world).</li>
 * </ul>
 */
public final class AeronauticsCompat {
    public static final String AIRCRAFT_MARK = "guidingwind:aircraft";
    private static final String TAG = GuidingWind.MODID + ":aircraft";
    private static boolean on;
    private static Method projectedSelfPos;
    /** The compass a player put in a table, so the book opened from there sets its destination. */
    private static final Map<UUID, WeakReference<ItemStack>> TABLE_STACK = new HashMap<>();
    /** Players guided to their aircraft: the last world position sent, to follow it. */
    private static final Map<UUID, BlockPos> FOLLOWING = new HashMap<>();

    public static boolean available() {
        return on;
    }

    /** Installed and switched on in the common config (features.aeronautics). */
    private static boolean enabled() {
        return on && CommonConfig.AERONAUTICS.get();
    }

    /** Called from the mod constructor: registers the compass as a navigation target when Simulated is there. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void init(IEventBus modBus) {
        if (!ModList.get().isLoaded("simulated")) return;
        try {
            Class<?> targetClass = Class.forName(
                    "dev.simulated_team.simulated.content.blocks.nav_table.navigation_target.NavigationTarget");
            ResourceKey key = (ResourceKey) Class.forName("dev.simulated_team.simulated.index.SimRegistries$Keys")
                    .getField("NAVIGATION_TARGET")
                    .get(null);
            Object target =
                    Proxy.newProxyInstance(targetClass.getClassLoader(), new Class<?>[] {targetClass}, handler());
            DeferredRegister register =
                    DeferredRegister.create((ResourceKey<? extends Registry<Object>>) key, GuidingWind.MODID);
            Supplier<Object> entry = register.register("guiding_compass", () -> target);
            register.register(modBus);
            modBus.addListener((ModifyDefaultComponentsEvent e) -> {
                try {
                    DataComponentType type =
                            (DataComponentType) Class.forName("dev.simulated_team.simulated.index.SimDataComponents")
                                    .getField("TARGET")
                                    .get(null);
                    e.modify(ModRegistry.GUIDING_COMPASS.get(), b -> b.set(type, entry.get()));
                } catch (ReflectiveOperationException | RuntimeException ex) {
                    GuidingWind.LOGGER.warn(
                            "Guiding Wind: compass not usable in the Navigation Table ({})", ex.toString());
                }
            });
            NeoForge.EVENT_BUS.addListener(AeronauticsCompat::onUseBlock);
            NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> follow(e));
            on = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            GuidingWind.LOGGER.warn("Guiding Wind: Create Aeronautics bridge disabled ({})", e.toString());
        }
    }

    /** The table's view of the compass: where to point, and what to do when it is put in. */
    private static InvocationHandler handler() {
        return (proxy, method, args) -> switch (method.getName()) {
            case "getTarget" -> target((BlockEntity) args[0], (ItemStack) args[1]);
            case "onInsert" -> {
                onInsert((ItemStack) args[0], args[2]);
                yield null;
            }
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == args[0];
            case "toString" -> "GuidingWindNavigationTarget";
            default -> method.isDefault() ? InvocationHandler.invokeDefault(proxy, method, args) : null;
        };
    }

    /** The place the compass found, at the table's own height (the table steers horizontally); none in another dimension. */
    private static Vec3 target(BlockEntity table, ItemStack stack) {
        if (!enabled()) return null;
        CompoundTag link = link(stack); // another aircraft: followed live, wherever it flies
        if (link != null && table.getLevel() != null && table.getLevel().getServer() != null) {
            GlobalPos now = locate(table.getLevel().getServer(), link);
            if (now != null && now.dimension().equals(table.getLevel().dimension())) {
                Vec3 self = worldPos(table);
                return new Vec3(
                        now.pos().getX() + 0.5,
                        self == null ? now.pos().getY() : self.y,
                        now.pos().getZ() + 0.5);
            }
        }
        CompassData d = stack.getOrDefault(ModRegistry.COMPASS_DATA.get(), CompassData.EMPTY);
        if (d.found().isEmpty()
                || table.getLevel() == null
                || !d.found().get().dimension().equals(table.getLevel().dimension())) return null;
        BlockPos p = d.found().get().pos();
        Vec3 self = worldPos(table);
        return new Vec3(p.getX() + 0.5, self == null ? p.getY() : self.y, p.getZ() + 0.5);
    }

    /** Putting the compass in the table opens the book: the destination chosen there is written on this compass. */
    private static void onInsert(ItemStack stack, Object player) {
        if (!enabled()) return;
        if (!(player instanceof ServerPlayer sp)) return;
        TABLE_STACK.put(sp.getUUID(), new WeakReference<>(stack));
        ServerLevel level = sp.serverLevel();
        PacketDistributor.sendToPlayer(sp, OpenCompassPayload.create(sp, level, TargetCatalog.get(level)));
    }

    /** The compass a player last put in a Navigation Table, if it is still there (for GuidingWindApi to update it). */
    public static ItemStack tableCompass(ServerPlayer player) {
        var ref = TABLE_STACK.get(player.getUUID());
        ItemStack s = ref == null ? null : ref.get();
        return s != null && !s.isEmpty() && s.getItem() instanceof GuidingCompassItem ? s : null;
    }

    /** The table's position in the world (on a flying aircraft its blocks live elsewhere; the table projects itself). */
    private static Vec3 worldPos(BlockEntity table) {
        try {
            if (projectedSelfPos == null) projectedSelfPos = table.getClass().getMethod("getProjectedSelfPos");
            return (Vec3) projectedSelfPos.invoke(table);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // another version of the mod: the place of the block itself
            return Vec3.atCenterOf(table.getBlockPos());
        }
    }

    private static boolean isTable(BlockEntity be) {
        return be != null && be.getClass().getName().endsWith("NavTableBlockEntity");
    }

    /** Remembered aircraft (several), oldest first: {dim, table, last}. An older single entry is read as a list of one. */
    private static ListTag aircraft(ServerPlayer player) {
        var data = player.getPersistentData();
        if (data.get(TAG) instanceof CompoundTag one) {
            var l = new ListTag();
            l.add(one);
            data.put(TAG, l);
        }
        return data.getList(TAG, Tag.TAG_COMPOUND);
    }

    /** Sneak + use the compass on a Navigation Table: this aircraft joins the remembered ones (8 at most). */
    private static void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!enabled()) return;
        if (!event.getEntity().isShiftKeyDown() || !(event.getItemStack().getItem() instanceof GuidingCompassItem))
            return;
        BlockEntity be = event.getLevel().getBlockEntity(event.getPos());
        if (!isTable(be)) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var list = aircraft(player);
        String dim = event.getLevel().dimension().location().toString();
        for (int i = list.size() - 1; i >= 0; i--) { // the same table again: moved to the end, not doubled
            CompoundTag old = list.getCompound(i);
            if (old.getString("dim").equals(dim)
                    && NbtUtils.readBlockPos(old, "table")
                            .map(event.getPos()::equals)
                            .orElse(false)) list.remove(i);
        }
        CompoundTag tag = new CompoundTag();
        tag.putString("dim", dim);
        tag.put("table", NbtUtils.writeBlockPos(event.getPos()));
        Vec3 w = worldPos(be);
        if (w != null) tag.put("last", NbtUtils.writeBlockPos(BlockPos.containing(w)));
        list.add(tag);
        while (list.size() > 8) list.remove(0);
        player.getPersistentData().put(TAG, list);
        player.displayClientMessage(Component.translatable("message.guidingwind.aircraft_linked", list.size()), true);
    }

    /** Where an aircraft is now: its table if loaded, else where it was last seen (the entry is updated). */
    private static GlobalPos locate(MinecraftServer server, CompoundTag tag) {
        ResourceLocation dim = ResourceLocation.tryParse(tag.getString("dim"));
        if (dim == null) return null;
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, dim);
        ServerLevel level = server.getLevel(key);
        BlockPos table = NbtUtils.readBlockPos(tag, "table").orElse(null);
        if (level != null && table != null && level.isLoaded(table)) {
            BlockEntity be = level.getBlockEntity(table);
            Vec3 w = isTable(be) ? worldPos(be) : null;
            if (w != null) {
                BlockPos now = BlockPos.containing(w);
                tag.put("last", NbtUtils.writeBlockPos(now));
                return GlobalPos.of(key, now);
            }
        }
        return NbtUtils.readBlockPos(tag, "last").map(p -> GlobalPos.of(key, p)).orElse(null);
    }

    /** The remembered aircraft as book marks ("guidingwind:aircraft/<n>"): listed on the Aircraft page and drawn on the Atlas map. */
    public static List<OpenCompassPayload.AtlasMark> marks(ServerPlayer player) {
        List<OpenCompassPayload.AtlasMark> out = new ArrayList<>();
        if (!enabled()) return out;
        var list = aircraft(player);
        for (int i = 0; i < list.size(); i++) {
            GlobalPos p = locate(player.server, list.getCompound(i));
            if (p == null || !p.dimension().equals(player.level().dimension())) continue;
            out.add(new OpenCompassPayload.AtlasMark(
                    AIRCRAFT_MARK + "/" + i,
                    Component.translatable("screen.guidingwind.aircraft.name", i + 1)
                            .getString(),
                    p.pos()));
        }
        return out;
    }

    private static final Map<UUID, Long> PLANNED = new HashMap<>();

    /** The blocks of a remembered aircraft, for the book; empty if it is not loaded (or asked again at once). */
    public static List<Long> plan(ServerPlayer player, String mark) {
        if (!enabled()) return List.of();
        Long last = PLANNED.put(player.getUUID(), player.serverLevel().getGameTime());
        if (last != null && last == player.serverLevel().getGameTime()) return List.of();
        try {
            CompoundTag tag =
                    aircraft(player).getCompound(Integer.parseInt(mark.substring(AIRCRAFT_MARK.length() + 1)));
            ResourceLocation dim = ResourceLocation.tryParse(tag.getString("dim"));
            ServerLevel level =
                    dim == null ? null : player.server.getLevel(ResourceKey.create(Registries.DIMENSION, dim));
            BlockPos table = NbtUtils.readBlockPos(tag, "table").orElse(null);
            return level == null || table == null || !level.isLoaded(table) || !isTable(level.getBlockEntity(table))
                    ? List.of()
                    : blocksAround(level, table);
        } catch (RuntimeException e) {
            // a damaged or old tag: no aircraft to offer
            return List.of();
        }
    }

    private static final int PLAN_BLOCKS = 6000, PLAN_REACH = 60;

    /** Every block that holds to this one, packed as the previews are (an aircraft flies alone: nothing else touches it). */
    public static List<Long> blocksAround(Level level, BlockPos from) {
        ArrayDeque<BlockPos> next = new ArrayDeque<>(List.of(from));
        Set<BlockPos> seen = new HashSet<>(next);
        List<Long> out = new ArrayList<>();
        while (!next.isEmpty() && out.size() < PLAN_BLOCKS) {
            BlockPos pos = next.poll();
            var state = level.getBlockState(pos);
            if (state.isAir()) continue;
            BlockPos offset = pos.subtract(from).offset(PLAN_REACH, PLAN_REACH, PLAN_REACH);
            out.add(offset.getX()
                    | (long) offset.getY() << 8
                    | (long) offset.getZ() << 16
                    | (long) Block.getId(state) << 24);
            for (BlockPos n : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1)))
                if (Math.max(
                                        Math.abs(n.getX() - from.getX()),
                                        Math.max(Math.abs(n.getY() - from.getY()), Math.abs(n.getZ() - from.getZ())))
                                < PLAN_REACH
                        && level.isLoaded(n)
                        && seen.add(n.immutable())) next.add(n.immutable());
        }
        return out;
    }

    /**
     * The book's Aircraft page: the wind takes the player to that aircraft and follows it; the compasses (in the
     * inventory and in a Navigation Table) point to it too, live, so a table steers toward another aircraft in flight.
     */
    public static void guideToAircraft(ServerPlayer player, String mark) {
        int i;
        try {
            i = Integer.parseInt(mark.substring(AIRCRAFT_MARK.length() + 1));
        } catch (RuntimeException e) {
            // not a number: the request does not come from the book
            return;
        }
        var list = aircraft(player);
        CompoundTag tag = i >= 0 && i < list.size() ? list.getCompound(i) : null;
        GlobalPos pos = tag == null ? null : locate(player.server, tag);
        if (pos == null) {
            player.displayClientMessage(Component.translatable("message.guidingwind.aircraft_none"), true);
            return;
        }
        player.displayClientMessage(Component.translatable("message.guidingwind.aircraft_route", i + 1), true);
        CompoundTag link = tag.copy();
        GuidingWindApi.updateCompasses(
                player, d -> new CompassData(Optional.empty(), CompassData.State.FOUND, Optional.of(pos)));
        forCompasses(player, s -> CustomData.update(DataComponents.CUSTOM_DATA, s, c -> c.put(TAG, link)));
        GuidingWindApi.guideTo(player, pos, GuidingWindApi.Source.COMPASS, null);
        FOLLOWING.put(player.getUUID(), pos.pos());
        FOLLOWED.put(player.getUUID(), link);
    }

    private static void forCompasses(ServerPlayer player, Consumer<ItemStack> fn) {
        var inv = player.getInventory();
        for (int k = 0; k < inv.getContainerSize(); k++)
            if (inv.getItem(k).getItem() instanceof GuidingCompassItem) fn.accept(inv.getItem(k));
        ItemStack table = tableCompass(player);
        if (table != null) fn.accept(table);
    }

    /** The aircraft a compass was pointed at from the Aircraft page (only while it has no other target). */
    private static CompoundTag link(ItemStack stack) {
        CompassData d = stack.getOrDefault(ModRegistry.COMPASS_DATA.get(), CompassData.EMPTY);
        if (d.target().isPresent()) return null; // a structure, biome... was chosen since
        var custom = stack.get(DataComponents.CUSTOM_DATA);
        return custom == null || !custom.contains(TAG) ? null : custom.copyTag().getCompound(TAG);
    }

    private static final Map<UUID, CompoundTag> FOLLOWED = new HashMap<>();

    /** Every 2 s: a flying aircraft moved more than 6 blocks, the wind's target moves with it (until another guide replaces it). */
    private static void follow(ServerTickEvent.Post event) {
        if (FOLLOWING.isEmpty() || event.getServer().getTickCount() % 40 != 0) return;
        FOLLOWING.entrySet().removeIf(entry -> {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(entry.getKey());
            CompoundTag tag = FOLLOWED.get(entry.getKey());
            if (player == null || tag == null) return true;
            var guide = GuideManager.get(player);
            // the player chose something else
            if (guide == null || !guide.pos().pos().equals(entry.getValue())) return true;
            GlobalPos now = locate(event.getServer(), tag);
            if (now == null || now.pos().distSqr(entry.getValue()) < 36) return false;
            // the same journey: a search asked meanwhile goes on
            GuideManager.start(player, now, GuidingWindApi.Source.COMPASS, null);
            entry.setValue(now.pos());
            return false;
        });
    }

    private AeronauticsCompat() {}
}
