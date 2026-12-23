package com.repit.guidingwind.test;

import com.mojang.authlib.GameProfile;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.block.SoulLanternBlockEntity;
import com.repit.guidingwind.compat.fieldguide.FieldGuideCompat;
import com.repit.guidingwind.config.ServerConfig;
import com.repit.guidingwind.guide.Divination;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.PresenceHistory;
import com.repit.guidingwind.item.BookmarkItem;
import com.repit.guidingwind.item.CompassData;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.mission.Missions;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.StructureSearchJob;
import com.repit.guidingwind.target.CompassTarget;
import com.repit.guidingwind.value.AutoPricing;
import com.repit.guidingwind.value.BiomePreview;
import com.repit.guidingwind.value.PriceCache;
import com.repit.guidingwind.value.RouteIndex;
import com.repit.guidingwind.value.StructurePreview;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.StructureCheckResult;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Dev check (only runs in the GameTest server): auto-pricing finishes and prices vanilla anchors sensibly. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public class PricingGameTest {

    /** Biome previews: a floating island of the biome's real ground, with its trees, water or cave. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void biomeIslandsUseTheBiome(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        String[][] cases = {
            {"plains", "grass_block"},
            {"desert", "sand"},
            {"forest", "oak_log|birch_log"},
            {"ocean", "kelp|seagrass|tall_seagrass"},
            {"warm_ocean", "sand"},
            {"river", "sand|gravel|clay|dirt"},
            {"lush_caves", ""},
            {"dripstone_caves", "dripstone_block|pointed_dripstone"},
            {"deep_dark", "sculk|sculk_vein"},
            {"crimson_forest", "crimson_nylium"},
            {"snowy_taiga", "spruce_log"}
        };
        for (String[] c : cases) {
            StructurePreview.clear();
            long t0 = System.nanoTime();
            var v = StructurePreview.of(server, "biome:minecraft:" + c[0]);
            if (v.isEmpty()) throw new GameTestAssertException("empty island for " + c[0]);
            Map<String, Integer> count = new TreeMap<>();
            long creatures = v.stream().filter(p -> p <= -BiomePreview.ENTITY).count();
            if (c[0].contains("ocean") && creatures == 0)
                throw new GameTestAssertException("no creature in the " + c[0] + " slice");
            count.put("~creatures", (int) creatures);
            for (long p : v)
                if (p >= 0)
                    count.merge(
                            BuiltInRegistries.BLOCK
                                    .getKey(Block.stateById((int) (p >>> 24)).getBlock())
                                    .getPath(),
                            1,
                            Integer::sum);
            GuidingWind.LOGGER.info("Biome island {} ({} ms): {}", c[0], (System.nanoTime() - t0) / 1_000_000, count);
            if (Boolean.getBoolean("guidingwind.dumpIslands"))
                try {
                    Files.writeString(
                            Path.of("island_" + c[0] + ".txt"),
                            v.stream().map(String::valueOf).collect(Collectors.joining("\n")));
                } catch (IOException ignored) {
                }
            if (!c[1].isEmpty() && Arrays.stream(c[1].split("\\|")).noneMatch(count::containsKey))
                throw new GameTestAssertException("island of " + c[0] + " has no " + c[1] + ": " + count.keySet());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void autoPricingComputes(GameTestHelper helper) {
        // Dev only: block the test thread until the background computation is done (max 60 s).
        for (int i = 0; i < 600 && !AutoPricing.ready(); i++) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                break;
            }
        }
        helper.succeedWhen(() -> {
            if (!AutoPricing.ready()) throw new GameTestAssertException("auto-pricing not ready yet");
            var end = AutoPricing.structure(ResourceLocation.withDefaultNamespace("end_city"));
            var wreck = AutoPricing.structure(ResourceLocation.withDefaultNamespace("shipwreck"));
            if (end == null || wreck == null || end.price() <= wreck.price())
                throw new GameTestAssertException("bad calibration");
            // Prices saved with the world: identical after an NBT round trip (the save runs a tick after "ready").
            String err = PriceCache.selfTest(helper.getLevel().getServer());
            if (err != null) throw new GameTestAssertException("price cache: " + err);
        });
    }

    /** Mission routes are deduced from game data: mob → biomes / structures, item → chests / drops. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void missionRoutesAreDeduced(GameTestHelper helper) {
        for (int i = 0; i < 600 && !RouteIndex.ready(); i++) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                break;
            }
        }
        helper.succeedWhen(() -> {
            if (!RouteIndex.ready()) throw new GameTestAssertException("route index not ready");
            var level = helper.getLevel();
            if (RouteIndex.biomesWithMob(level, EntityType.ZOMBIE).isEmpty())
                throw new GameTestAssertException("no biome for zombies");
            var nether = level.getServer().getLevel(Level.NETHER);
            if (nether != null
                    && RouteIndex.structuresWithMob(nether, EntityType.BLAZE).isEmpty())
                throw new GameTestAssertException("no structure for blazes");
            if (RouteIndex.structuresWithItem(Items.DIAMOND).isEmpty())
                throw new GameTestAssertException("no chest with diamonds");
            if (!RouteIndex.mobsDropping(Items.ROTTEN_FLESH).contains(EntityType.ZOMBIE))
                throw new GameTestAssertException("zombies do not drop rotten flesh?");
            GuidingWind.LOGGER.info(
                    "[test] mission routes: blaze -> {}, diamonds in {} structures",
                    nether == null
                            ? "no nether"
                            : RouteIndex.structuresWithMob(nether, EntityType.BLAZE)
                                            .size() + " structure(s)",
                    RouteIndex.structuresWithItem(Items.DIAMOND).size());
        });
    }

    /** Real Bountiful bounties (generated by its own command) are read as missions with routes. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void bountifulBountiesBecomeMissions(GameTestHelper helper) {
        if (!ModList.get().isLoaded("bountiful")) {
            helper.succeed();
            return;
        }
        var player = FakePlayerFactory.getMinecraft(helper.getLevel()); // not a joined player: no other mod syncs to it
        player.getInventory().clearContent();
        var server = helper.getLevel().getServer();
        for (int i = 0; i < 4; i++) {
            server.getCommands()
                    .performPrefixedCommand(
                            player.createCommandSourceStack().withPermission(4).withSuppressedOutput(),
                            "bo gen bounty 20");
        }
        helper.succeedWhen(() -> {
            var missions = Missions.entries(player);
            int bounties = 0;
            for (var s : player.getInventory().items)
                if (BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals("bountiful:bounty")) bounties++;
            if (bounties == 0) throw new GameTestAssertException("Bountiful gave no bounty");
            if (missions.isEmpty()) throw new GameTestAssertException(bounties + " bounties but no mission read");
            for (var m : missions)
                GuidingWind.LOGGER.info(
                        "[test] bounty mission: {} | routes: {}",
                        m.title().getString(),
                        m.routes().stream()
                                .map(r -> r.label().getString() + " (" + r.cost() + ")")
                                .toList());
        });
    }

    /**
     * The background structure search no longer calls vanilla's (thread-unsafe) StructureCheck: its own
     * test must give the same answer as vanilla for chunks never generated (far away from the test area).
     */
    @GameTest(template = "empty")
    public static void offThreadStructureCheckMatchesVanilla(GameTestHelper helper) {
        var level = helper.getLevel();
        var state = level.getChunkSource().getGeneratorState();
        int compared = 0, present = 0;
        for (var set : state.possibleStructureSets()) {
            if (!(set.value().placement() instanceof RandomSpreadStructurePlacement rs)) continue;
            for (int rx = 0; rx < 6; rx++)
                for (int rz = 0; rz < 6; rz++) {
                    // Regions ~20 000 blocks away: never generated in this test world.
                    var chunk = rs.getPotentialStructureChunk(
                            level.getSeed(), 1250 + rx * rs.spacing(), 1250 + rz * rs.spacing());
                    for (var entry : set.value().structures()) {
                        var s = entry.structure().value();
                        boolean ours = StructureSearchJob.presumedPresent(level, chunk, s, rs);
                        boolean vanilla = level.structureManager().checkStructurePresence(chunk, s, rs, false)
                                != StructureCheckResult.START_NOT_PRESENT;
                        if (ours != vanilla)
                            throw new GameTestAssertException("mismatch at " + chunk + " for "
                                    + entry.structure().getRegisteredName());
                        compared++;
                        if (ours) present++;
                    }
                }
        }
        GuidingWind.LOGGER.info(
                "[test] off-thread structure check: {} candidates compared, {} present, all equal to vanilla",
                compared,
                present);
        helper.succeed();
    }

    /**
     * Bestiary (Field Guide): its entries are filtered to living mobs (variants folded, plants and
     * objects dropped), and a discovered mob gets deduced routes: the nearest living one when it is
     * loaded nearby (1 level), and the biomes where it spawns.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void bestiaryMobsGetRoutes(GameTestHelper helper) {
        var mobs = FieldGuideCompat.mobs(List.of(
                "minecraft:fox#snow",
                "minecraft:fox",
                "minecraft:oak_log",
                "minecraft:armor_stand",
                "not a valid id",
                "minecraft:cow"));
        if (!mobs.equals(List.of(EntityType.COW, EntityType.FOX)))
            throw new GameTestAssertException("bad Field Guide filter: " + mobs);
        var player = FakePlayerFactory.getMinecraft(helper.getLevel());
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        if (FieldGuideCompat.loaded()) // the live read must never throw
        FieldGuideCompat.discovered(player);
        helper.spawn(EntityType.FOX, new BlockPos(2, 2, 2));
        helper.succeedWhen(() -> {
            var rows = Missions.bestiaryEntries(player, mobs);
            if (rows.size() != 2) throw new GameTestAssertException("expected 2 bestiary rows, got " + rows.size());
            var fox = rows.stream()
                    .filter(r -> r.key().equals("bestiary:minecraft:fox"))
                    .findFirst()
                    .orElseThrow(() -> new GameTestAssertException("no fox row"));
            var cow = rows.stream()
                    .filter(r -> r.key().equals("bestiary:minecraft:cow"))
                    .findFirst()
                    .orElseThrow(() -> new GameTestAssertException("no cow row"));
            // The test world is flat plains: foxes only have the living one (spawned above), cows a biome route.
            if (fox.routes().isEmpty() || fox.routes().get(0).cost() != 1)
                throw new GameTestAssertException("fox: first route should be the living one (1 level)");
            if (cow.routes().isEmpty()) throw new GameTestAssertException("cow: no spawn route deduced");
            GuidingWind.LOGGER.info(
                    "[test] bestiary routes: fox {}, cow {}",
                    fox.routes().stream()
                            .map(r -> r.label().getString() + " (" + r.cost() + ")")
                            .toList(),
                    cow.routes().stream()
                            .map(r -> r.label().getString() + " (" + r.cost() + ")")
                            .toList());
        });
    }

    /** The real Field Guide path: a mob unlocked in Field Guide must be read back as discovered. */
    @GameTest(template = "empty")
    public static void fieldGuideUnlocksAreRead(GameTestHelper helper) {
        if (!FieldGuideCompat.loaded()) {
            helper.succeed();
            return;
        }
        var player = FakePlayerFactory.getMinecraft(helper.getLevel());
        try {
            Class<?> mgrClass = Class.forName("com.evandev.fieldguide.server.progress.FieldGuideProgressManager");
            Object mgr = mgrClass.getMethod("getInstance").invoke(null);
            mgrClass.getMethod("onPlayerJoin", ServerPlayer.class).invoke(mgr, player);
            Object progress = mgrClass.getMethod("getProgress", UUID.class).invoke(mgr, player.getUUID());
            progress.getClass()
                    .getMethod("unlock", ServerPlayer.class, ResourceLocation.class, String.class, boolean.class)
                    .invoke(progress, player, ResourceLocation.withDefaultNamespace("fox"), null, false);
            Object raw = progress.getClass().getMethod("getUnlockedEntries").invoke(progress);
            var found = FieldGuideCompat.discovered(player);
            GuidingWind.LOGGER.info("[test] field guide raw={} discovered={}", raw, found);
            if (!found.contains(EntityType.FOX))
                throw new GameTestAssertException("fox unlocked in Field Guide but not discovered: raw=" + raw);
        } catch (ReflectiveOperationException e) {
            throw new GameTestAssertException("Field Guide test setup failed: " + e);
        }
        helper.succeed();
    }

    /** The compass recipe loads: 4 compasses, a wind charge in the middle, blaze rods in the corners. */
    @GameTest(template = "empty")
    public static void compassRecipeLoads(GameTestHelper helper) {
        var holder = helper.getLevel()
                .getRecipeManager()
                .byKey(GuidingWind.id("guiding_compass"))
                .orElseThrow(() -> new GameTestAssertException("guiding_compass recipe missing"));
        var ingredients = holder.value().getIngredients();
        long rods = ingredients.stream()
                .filter(i -> i.test(new ItemStack(Items.BLAZE_ROD)))
                .count();
        long compasses = ingredients.stream()
                .filter(i -> i.test(new ItemStack(Items.COMPASS)))
                .count();
        long charges = ingredients.stream()
                .filter(i -> i.test(new ItemStack(Items.WIND_CHARGE)))
                .count();
        if (rods != 4 || compasses != 4 || charges != 1)
            throw new GameTestAssertException(
                    "recipe is " + rods + " rods, " + compasses + " compasses, " + charges + " charges");
        helper.succeed();
    }

    /** Tracking price in health: half a heart for basic animals, more for richer drops, bosses at least 6 hearts. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void trackingCostScalesWithLoot(GameTestHelper helper) {
        for (int i = 0; i < 600 && !RouteIndex.ready(); i++) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                break;
            }
        }
        helper.succeedWhen(() -> {
            if (!RouteIndex.ready()) throw new GameTestAssertException("route index not ready");
            ToIntFunction<EntityType<?>> hp = RouteIndex::trackingCost;
            int sheep = hp.applyAsInt(EntityType.SHEEP), chicken = hp.applyAsInt(EntityType.CHICKEN);
            int zombie = hp.applyAsInt(EntityType.ZOMBIE), blaze = hp.applyAsInt(EntityType.BLAZE);
            int wither = hp.applyAsInt(EntityType.WITHER), dragon = hp.applyAsInt(EntityType.ENDER_DRAGON);
            GuidingWind.LOGGER.info(
                    "[test] tracking cost (health points): sheep={} chicken={} zombie={} blaze={} wither={} dragon={}",
                    sheep,
                    chicken,
                    zombie,
                    blaze,
                    wither,
                    dragon);
            if (sheep > 2 || chicken > 2)
                throw new GameTestAssertException("basic animals should cost about half a heart");
            if (wither < RouteIndex.BOSS_HP || dragon < RouteIndex.BOSS_HP)
                throw new GameTestAssertException("bosses too cheap");
            if (wither <= sheep) throw new GameTestAssertException("the wither should cost more than a sheep");
        });
    }

    /**
     * One compass, upgraded in any order: rotten flesh (Bestiary), then the anvil (Caves), then blaze rods
     * (Nether). Each upgrade keeps the others and the target; the compass then does all three.
     */
    @GameTest(template = "empty")
    public static void compassUpgradesAddUp(GameTestHelper helper) {
        var level = helper.getLevel();
        var compass = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
        var target = new CompassTarget(
                CompassTarget.Kind.STRUCTURE, ResourceLocation.withDefaultNamespace("village_plains"));
        compass.set(
                ModRegistry.COMPASS_DATA.get(),
                new CompassData(Optional.of(target), CompassData.State.FOUND, Optional.empty()));
        compass.set(ModRegistry.BOOK.get(), 1);
        var player = FakePlayerFactory.getMinecraft(level);
        for (var f : List.of(CompassFeature.CAVES, CompassFeature.NETHER)) {
            if (CompassFeature.has(compass, f)) throw new GameTestAssertException("a new compass already has " + f);
            var mark = BookmarkItem.of(f);
            if (!BookmarkItem.insert(player, mark, compass) || !mark.isEmpty())
                throw new GameTestAssertException("bookmark not added: " + f);
        }
        for (var f : List.of(CompassFeature.NETHER, CompassFeature.CAVES))
            if (!CompassFeature.has(compass, f)) throw new GameTestAssertException("upgrade lost: " + f);
        var data = compass.get(ModRegistry.COMPASS_DATA.get());
        if (data == null || !data.target().equals(Optional.of(target)))
            throw new GameTestAssertException("target lost by the upgrades");
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModRegistry.GUIDING_COMPASS.get()));
        if (CompassFeature.NETHER.allowedFor(player))
            throw new GameTestAssertException("a plain compass should not do the Nether");
        player.getAbilities().instabuild = true; // creative: the plain compass does everything
        for (var f : CompassFeature.values())
            if (!f.allowedFor(player)) throw new GameTestAssertException("creative compass lacks " + f);
        player.getAbilities().instabuild = false;
        player.setItemInHand(InteractionHand.MAIN_HAND, compass);
        if (!CompassFeature.NETHER.allowedFor(player) || !CompassFeature.CAVES.allowedFor(player))
            throw new GameTestAssertException("the upgraded compass should do everything");
        var again = BookmarkItem.of(CompassFeature.NETHER);
        if (BookmarkItem.insert(player, again, compass) || again.isEmpty())
            throw new GameTestAssertException("the same bookmark was taken twice");
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        helper.succeed();
    }

    /** Soul lantern: placed with its block entity; with the test option, a wandering pig leaves a ghost trail near it. */
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void soulLanternSeesPigs(GameTestHelper helper) {
        ServerConfig.DEBUG_PIGS_AS_PLAYERS.set(true);
        var lp = new BlockPos(1, 1, 1);
        helper.setBlock(lp, ModRegistry.SOUL_LANTERN.get());
        if (!(helper.getBlockEntity(lp) instanceof SoulLanternBlockEntity))
            throw new GameTestAssertException("soul lantern has no block entity");
        var pig = helper.spawn(EntityType.PIG, new BlockPos(2, 1, 2));
        for (int t = 10; t <= 150; t += 20)
            helper.runAtTickTime(t, () -> pig.teleportTo(pig.getX() + 1, pig.getY(), pig.getZ()));
        helper.succeedWhen(() -> {
            var passage = PresenceHistory.latestPassage(helper.getLevel(), helper.absolutePos(lp), 8);
            if (passage == null || passage.frames().size() < 2)
                throw new GameTestAssertException("no ghost trail yet: tracked=" + PresenceHistory.size() + " pig="
                        + pig.blockPosition() + " lantern=" + helper.absolutePos(lp) + " debug="
                        + ServerConfig.DEBUG_PIGS_AS_PLAYERS.get());
        });
    }

    /** Divination: a kill with the ritual knife fills the flask; the book spends it and the black wind leads near a (test) pig. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void divinationSensesAPig(GameTestHelper helper) {
        ServerConfig.DEBUG_PIGS_AS_PLAYERS.set(true);
        var level = helper.getLevel();
        var player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "diviner"));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModRegistry.RITUAL_KNIFE.get()));
        var flask = new ItemStack(ModRegistry.SOUL_FLASK.get());
        player.getInventory().add(flask);
        var victim = helper.spawn(EntityType.COW, new BlockPos(1, 1, 1));
        victim.hurt(level.damageSources().playerAttack(player), 1000);
        int soul = Divination.carried(player);
        if (soul <= 0) throw new GameTestAssertException("the knife kill gave no soul");
        var pig = helper.spawn(EntityType.PIG, new BlockPos(2, 1, 2));
        Divination.divine(player, pig.getUUID());
        var guide = GuideManager.get(player);
        if (guide == null || guide.source() != GuidingWindApi.Source.DIVINATION)
            throw new GameTestAssertException("no black wind guide");
        if (Divination.carried(player) != 0) throw new GameTestAssertException("the soul was not spent");
        if (Divination.radius(1) <= Divination.radius(400))
            throw new GameTestAssertException("more soul should mean a smaller circle");
        GuideManager.forget(player.getUUID());
        helper.succeed();
    }

    /** 3D preview: the whole structure, jigsaw (village: many pieces) or Java-built (stronghold, fortress, monument). */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void structurePreviewHasVoxels(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        StringBuilder log = new StringBuilder();
        for (String id : new String[] {
            "minecraft:village_plains",
            "minecraft:stronghold",
            "minecraft:fortress",
            "minecraft:monument",
            "minecraft:mansion",
            "minecraft:ancient_city",
            "minecraft:shipwreck_beached",
            "minecraft:buried_treasure",
            "minecraft:trail_ruins"
        }) {
            long t = System.nanoTime();
            int n = StructurePreview.of(server, id).size();
            log.append(id)
                    .append("=")
                    .append(n)
                    .append(" (")
                    .append((System.nanoTime() - t) / 1_000_000)
                    .append(" ms) ");
            if (n < 200
                    && (id.endsWith("village_plains")
                            || id.endsWith("stronghold")
                            || id.endsWith("fortress")
                            || id.endsWith("monument")))
                throw new GameTestAssertException("preview too small: " + id + " " + n);
        }
        GuidingWind.LOGGER.info("[test] structure preview: {}", log);
        helper.succeed();
    }
}
