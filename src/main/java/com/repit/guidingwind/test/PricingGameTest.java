package com.repit.guidingwind.test;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.value.AutoPricing;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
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
        String[][] cases = {{"plains", "grass_block"}, {"desert", "sand"}, {"forest", "oak_log|birch_log"}, {"ocean", "kelp|seagrass|tall_seagrass"}, {"warm_ocean", "sand"}, {"river", "sand|gravel|clay|dirt"},
                {"lush_caves", ""}, {"dripstone_caves", "dripstone_block|pointed_dripstone"}, {"deep_dark", "sculk|sculk_vein"}, {"crimson_forest", "crimson_nylium"}, {"snowy_taiga", "spruce_log"}};
        for (String[] c : cases) {
            com.repit.guidingwind.value.StructurePreview.clear();
            long t0 = System.nanoTime();
            var v = com.repit.guidingwind.value.StructurePreview.of(server, "biome:minecraft:" + c[0]);
            if (v.isEmpty()) throw new GameTestAssertException("empty island for " + c[0]);
            java.util.Map<String, Integer> count = new java.util.TreeMap<>();
            long creatures = v.stream().filter(p -> p <= -com.repit.guidingwind.value.BiomePreview.ENTITY).count();
            if (c[0].contains("ocean") && creatures == 0) throw new GameTestAssertException("no creature in the " + c[0] + " slice");
            count.put("~creatures", (int) creatures);
            for (long p : v) if (p >= 0) count.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(net.minecraft.world.level.block.Block.stateById((int) (p >>> 24)).getBlock()).getPath(), 1, Integer::sum);
            GuidingWind.LOGGER.info("Biome island {} ({} ms): {}", c[0], (System.nanoTime() - t0) / 1_000_000, count);
            if (Boolean.getBoolean("guidingwind.dumpIslands")) try { java.nio.file.Files.writeString(java.nio.file.Path.of("island_" + c[0] + ".txt"), v.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining("\n"))); } catch (java.io.IOException ignored) { }
            if (!c[1].isEmpty() && java.util.Arrays.stream(c[1].split("\\|")).noneMatch(count::containsKey))
                throw new GameTestAssertException("island of " + c[0] + " has no " + c[1] + ": " + count.keySet());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void autoPricingComputes(GameTestHelper helper) {
        // Dev only: block the test thread until the background computation is done (max 60 s).
        for (int i = 0; i < 600 && !AutoPricing.ready(); i++) {
            try { Thread.sleep(100); } catch (InterruptedException e) { break; }
        }
        helper.succeedWhen(() -> {
            if (!AutoPricing.ready()) throw new GameTestAssertException("auto-pricing not ready yet");
            var end = AutoPricing.structure(net.minecraft.resources.ResourceLocation.withDefaultNamespace("end_city"));
            var wreck = AutoPricing.structure(net.minecraft.resources.ResourceLocation.withDefaultNamespace("shipwreck"));
            if (end == null || wreck == null || end.price() <= wreck.price()) throw new GameTestAssertException("bad calibration");
            // Prices saved with the world: identical after an NBT round trip (the save runs a tick after "ready").
            String err = com.repit.guidingwind.value.PriceCache.selfTest(helper.getLevel().getServer());
            if (err != null) throw new GameTestAssertException("price cache: " + err);
        });
    }

    /** Mission routes are deduced from game data: mob → biomes / structures, item → chests / drops. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void missionRoutesAreDeduced(GameTestHelper helper) {
        for (int i = 0; i < 600 && !com.repit.guidingwind.value.RouteIndex.ready(); i++) {
            try { Thread.sleep(100); } catch (InterruptedException e) { break; }
        }
        helper.succeedWhen(() -> {
            if (!com.repit.guidingwind.value.RouteIndex.ready()) throw new GameTestAssertException("route index not ready");
            var level = helper.getLevel();
            if (com.repit.guidingwind.value.RouteIndex.biomesWithMob(level, net.minecraft.world.entity.EntityType.ZOMBIE).isEmpty())
                throw new GameTestAssertException("no biome for zombies");
            var nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            if (nether != null && com.repit.guidingwind.value.RouteIndex.structuresWithMob(nether, net.minecraft.world.entity.EntityType.BLAZE).isEmpty())
                throw new GameTestAssertException("no structure for blazes");
            if (com.repit.guidingwind.value.RouteIndex.structuresWithItem(net.minecraft.world.item.Items.DIAMOND).isEmpty())
                throw new GameTestAssertException("no chest with diamonds");
            if (!com.repit.guidingwind.value.RouteIndex.mobsDropping(net.minecraft.world.item.Items.ROTTEN_FLESH).contains(net.minecraft.world.entity.EntityType.ZOMBIE))
                throw new GameTestAssertException("zombies do not drop rotten flesh?");
            GuidingWind.LOGGER.info("[test] mission routes: blaze -> {}, diamonds in {} structures",
                    nether == null ? "no nether" : com.repit.guidingwind.value.RouteIndex.structuresWithMob(nether, net.minecraft.world.entity.EntityType.BLAZE).size() + " structure(s)",
                    com.repit.guidingwind.value.RouteIndex.structuresWithItem(net.minecraft.world.item.Items.DIAMOND).size());
        });
    }

    /** Real Bountiful bounties (generated by its own command) are read as missions with routes. */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void bountifulBountiesBecomeMissions(GameTestHelper helper) {
        if (!net.neoforged.fml.ModList.get().isLoaded("bountiful")) { helper.succeed(); return; }
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(helper.getLevel()); // not a joined player: no other mod syncs to it
        player.getInventory().clearContent();
        var server = helper.getLevel().getServer();
        for (int i = 0; i < 4; i++) {
            server.getCommands().performPrefixedCommand(player.createCommandSourceStack().withPermission(4).withSuppressedOutput(), "bo gen bounty 20");
        }
        helper.succeedWhen(() -> {
            var missions = com.repit.guidingwind.mission.Missions.entries(player);
            int bounties = 0;
            for (var s : player.getInventory().items) if (net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).toString().equals("bountiful:bounty")) bounties++;
            if (bounties == 0) throw new GameTestAssertException("Bountiful gave no bounty");
            if (missions.isEmpty()) throw new GameTestAssertException(bounties + " bounties but no mission read");
            for (var m : missions) GuidingWind.LOGGER.info("[test] bounty mission: {} | routes: {}", m.title().getString(),
                    m.routes().stream().map(r -> r.label().getString() + " (" + r.cost() + ")").toList());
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
            if (!(set.value().placement() instanceof net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement rs)) continue;
            for (int rx = 0; rx < 6; rx++) for (int rz = 0; rz < 6; rz++) {
                // Regions ~20 000 blocks away: never generated in this test world.
                var chunk = rs.getPotentialStructureChunk(level.getSeed(), 1250 + rx * rs.spacing(), 1250 + rz * rs.spacing());
                for (var entry : set.value().structures()) {
                    var s = entry.structure().value();
                    boolean ours = com.repit.guidingwind.search.StructureSearchJob.presumedPresent(level, chunk, s, rs);
                    boolean vanilla = level.structureManager().checkStructurePresence(chunk, s, rs, false)
                            != net.minecraft.world.level.levelgen.structure.StructureCheckResult.START_NOT_PRESENT;
                    if (ours != vanilla) throw new GameTestAssertException("mismatch at " + chunk + " for " + entry.structure().getRegisteredName());
                    compared++;
                    if (ours) present++;
                }
            }
        }
        GuidingWind.LOGGER.info("[test] off-thread structure check: {} candidates compared, {} present, all equal to vanilla", compared, present);
        helper.succeed();
    }

    /**
     * Bestiary (Field Guide): its entries are filtered to living mobs (variants folded, plants and
     * objects dropped), and a discovered mob gets deduced routes: the nearest living one when it is
     * loaded nearby (1 level), and the biomes where it spawns.
     */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void bestiaryMobsGetRoutes(GameTestHelper helper) {
        var mobs = com.repit.guidingwind.compat.fieldguide.FieldGuideCompat.mobs(java.util.List.of(
                "minecraft:fox#snow", "minecraft:fox", "minecraft:oak_log", "minecraft:armor_stand", "not a valid id", "minecraft:cow"));
        if (!mobs.equals(java.util.List.of(net.minecraft.world.entity.EntityType.COW, net.minecraft.world.entity.EntityType.FOX)))
            throw new GameTestAssertException("bad Field Guide filter: " + mobs);
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(helper.getLevel());
        net.minecraft.core.BlockPos at = helper.absolutePos(new net.minecraft.core.BlockPos(1, 2, 1));
        player.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        if (com.repit.guidingwind.compat.fieldguide.FieldGuideCompat.loaded()) // the live read must never throw
            com.repit.guidingwind.compat.fieldguide.FieldGuideCompat.discovered(player);
        helper.spawn(net.minecraft.world.entity.EntityType.FOX, new net.minecraft.core.BlockPos(2, 2, 2));
        helper.succeedWhen(() -> {
            var rows = com.repit.guidingwind.mission.Missions.bestiaryEntries(player, mobs);
            if (rows.size() != 2) throw new GameTestAssertException("expected 2 bestiary rows, got " + rows.size());
            var fox = rows.stream().filter(r -> r.key().equals("bestiary:minecraft:fox")).findFirst()
                    .orElseThrow(() -> new GameTestAssertException("no fox row"));
            var cow = rows.stream().filter(r -> r.key().equals("bestiary:minecraft:cow")).findFirst()
                    .orElseThrow(() -> new GameTestAssertException("no cow row"));
            // The test world is flat plains: foxes only have the living one (spawned above), cows a biome route.
            if (fox.routes().isEmpty() || fox.routes().get(0).cost() != 1) throw new GameTestAssertException("fox: first route should be the living one (1 level)");
            if (cow.routes().isEmpty()) throw new GameTestAssertException("cow: no spawn route deduced");
            GuidingWind.LOGGER.info("[test] bestiary routes: fox {}, cow {}",
                    fox.routes().stream().map(r -> r.label().getString() + " (" + r.cost() + ")").toList(),
                    cow.routes().stream().map(r -> r.label().getString() + " (" + r.cost() + ")").toList());
        });
    }

    /** The real Field Guide path: a mob unlocked in Field Guide must be read back as discovered. */
    @GameTest(template = "empty")
    public static void fieldGuideUnlocksAreRead(GameTestHelper helper) {
        if (!com.repit.guidingwind.compat.fieldguide.FieldGuideCompat.loaded()) { helper.succeed(); return; }
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(helper.getLevel());
        try {
            Class<?> mgrClass = Class.forName("com.evandev.fieldguide.server.progress.FieldGuideProgressManager");
            Object mgr = mgrClass.getMethod("getInstance").invoke(null);
            mgrClass.getMethod("onPlayerJoin", net.minecraft.server.level.ServerPlayer.class).invoke(mgr, player);
            Object progress = mgrClass.getMethod("getProgress", java.util.UUID.class).invoke(mgr, player.getUUID());
            progress.getClass().getMethod("unlock", net.minecraft.server.level.ServerPlayer.class, net.minecraft.resources.ResourceLocation.class, String.class, boolean.class)
                    .invoke(progress, player, net.minecraft.resources.ResourceLocation.withDefaultNamespace("fox"), null, false);
            Object raw = progress.getClass().getMethod("getUnlockedEntries").invoke(progress);
            var found = com.repit.guidingwind.compat.fieldguide.FieldGuideCompat.discovered(player);
            GuidingWind.LOGGER.info("[test] field guide raw={} discovered={}", raw, found);
            if (!found.contains(net.minecraft.world.entity.EntityType.FOX)) throw new GameTestAssertException("fox unlocked in Field Guide but not discovered: raw=" + raw);
        } catch (ReflectiveOperationException e) {
            throw new GameTestAssertException("Field Guide test setup failed: " + e);
        }
        helper.succeed();
    }

    /** The compass recipe loads: 4 compasses, a wind charge in the middle, blaze rods in the corners. */
    @GameTest(template = "empty")
    public static void compassRecipeLoads(GameTestHelper helper) {
        var holder = helper.getLevel().getRecipeManager().byKey(GuidingWind.id("guiding_compass"))
                .orElseThrow(() -> new GameTestAssertException("guiding_compass recipe missing"));
        var ingredients = holder.value().getIngredients();
        long rods = ingredients.stream().filter(i -> i.test(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BLAZE_ROD))).count();
        long compasses = ingredients.stream().filter(i -> i.test(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COMPASS))).count();
        long charges = ingredients.stream().filter(i -> i.test(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WIND_CHARGE))).count();
        if (rods != 4 || compasses != 4 || charges != 1) throw new GameTestAssertException("recipe is " + rods + " rods, " + compasses + " compasses, " + charges + " charges");
        helper.succeed();
    }

    /** Tracking price in health: half a heart for basic animals, more for richer drops, bosses at least 6 hearts. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void trackingCostScalesWithLoot(GameTestHelper helper) {
        for (int i = 0; i < 600 && !com.repit.guidingwind.value.RouteIndex.ready(); i++) {
            try { Thread.sleep(100); } catch (InterruptedException e) { break; }
        }
        helper.succeedWhen(() -> {
            if (!com.repit.guidingwind.value.RouteIndex.ready()) throw new GameTestAssertException("route index not ready");
            java.util.function.ToIntFunction<net.minecraft.world.entity.EntityType<?>> hp = com.repit.guidingwind.value.RouteIndex::trackingCost;
            int sheep = hp.applyAsInt(net.minecraft.world.entity.EntityType.SHEEP), chicken = hp.applyAsInt(net.minecraft.world.entity.EntityType.CHICKEN);
            int zombie = hp.applyAsInt(net.minecraft.world.entity.EntityType.ZOMBIE), blaze = hp.applyAsInt(net.minecraft.world.entity.EntityType.BLAZE);
            int wither = hp.applyAsInt(net.minecraft.world.entity.EntityType.WITHER), dragon = hp.applyAsInt(net.minecraft.world.entity.EntityType.ENDER_DRAGON);
            GuidingWind.LOGGER.info("[test] tracking cost (health points): sheep={} chicken={} zombie={} blaze={} wither={} dragon={}", sheep, chicken, zombie, blaze, wither, dragon);
            if (sheep > 2 || chicken > 2) throw new GameTestAssertException("basic animals should cost about half a heart");
            if (wither < com.repit.guidingwind.value.RouteIndex.BOSS_HP || dragon < com.repit.guidingwind.value.RouteIndex.BOSS_HP) throw new GameTestAssertException("bosses too cheap");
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
        var compass = new net.minecraft.world.item.ItemStack(com.repit.guidingwind.registry.ModRegistry.GUIDING_COMPASS.get());
        var target = new com.repit.guidingwind.target.CompassTarget(com.repit.guidingwind.target.CompassTarget.Kind.STRUCTURE, net.minecraft.resources.ResourceLocation.withDefaultNamespace("village_plains"));
        compass.set(com.repit.guidingwind.registry.ModRegistry.COMPASS_DATA.get(), new com.repit.guidingwind.item.CompassData(java.util.Optional.of(target),
                com.repit.guidingwind.item.CompassData.State.FOUND, java.util.Optional.empty()));
        compass = craftRing(helper, compass, net.minecraft.world.item.Items.ROTTEN_FLESH);
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
        var anvil = new net.neoforged.neoforge.event.AnvilUpdateEvent(compass, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LANTERN), "", 0, player);
        com.repit.guidingwind.item.CompassCrafting.onAnvil(anvil);
        compass = anvil.getOutput();
        if (compass.isEmpty()) throw new GameTestAssertException("anvil did not add the cave upgrade");
        compass = craftRing(helper, compass, net.minecraft.world.item.Items.BLAZE_ROD);
        for (var f : java.util.List.of(com.repit.guidingwind.item.CompassFeature.NETHER, com.repit.guidingwind.item.CompassFeature.BESTIARY, com.repit.guidingwind.item.CompassFeature.CAVES))
            if (!com.repit.guidingwind.item.CompassFeature.has(compass, f)) throw new GameTestAssertException("upgrade lost: " + f);
        var data = compass.get(com.repit.guidingwind.registry.ModRegistry.COMPASS_DATA.get());
        if (data == null || !data.target().equals(java.util.Optional.of(target))) throw new GameTestAssertException("target lost by the upgrades");
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(com.repit.guidingwind.registry.ModRegistry.GUIDING_COMPASS.get()));
        if (com.repit.guidingwind.item.CompassFeature.NETHER.allowedFor(player)) throw new GameTestAssertException("a plain compass should not do the Nether");
        player.getAbilities().instabuild = true; // creative: the plain compass does everything
        for (var f : com.repit.guidingwind.item.CompassFeature.values())
            if (!f.allowedFor(player)) throw new GameTestAssertException("creative compass lacks " + f);
        player.getAbilities().instabuild = false;
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, compass);
        if (!com.repit.guidingwind.item.CompassFeature.NETHER.allowedFor(player) || !com.repit.guidingwind.item.CompassFeature.BESTIARY.allowedFor(player)
                || !com.repit.guidingwind.item.CompassFeature.CAVES.allowedFor(player)) throw new GameTestAssertException("the upgraded compass should do everything");
        // The same upgrade twice does nothing (the recipe no longer matches).
        try {
            craftRing(helper, compass, net.minecraft.world.item.Items.BLAZE_ROD);
            throw new GameTestAssertException("the Nether upgrade was accepted twice");
        } catch (IllegalStateException expected) {
        }
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
        helper.succeed();
    }

    /** Compass in the centre, 8 of {@code ring} around it, through the real recipe manager. */
    private static net.minecraft.world.item.ItemStack craftRing(GameTestHelper helper, net.minecraft.world.item.ItemStack compass, net.minecraft.world.item.Item ring) {
        var items = new java.util.ArrayList<net.minecraft.world.item.ItemStack>();
        for (int i = 0; i < 9; i++) items.add(i == 4 ? compass.copy() : new net.minecraft.world.item.ItemStack(ring));
        var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, items);
        var level = helper.getLevel();
        var recipe = level.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, level)
                .orElseThrow(() -> new IllegalStateException("no upgrade recipe for " + ring));
        return recipe.value().assemble(input, level.registryAccess());
    }

    /** Tiers: every chapter is cut in 3 by price, tier 1 is open, tier 2 is bought with 16 emeralds. */
    @GameTest(template = "empty", timeoutTicks = 6000)
    public static void tiersSplitAndUnlock(GameTestHelper helper) {
        for (int i = 0; i < 600 && !AutoPricing.ready(); i++) {
            try { Thread.sleep(100); } catch (InterruptedException e) { break; }
        }
        helper.succeedWhen(() -> {
            var level = helper.getLevel();
            var tiers = com.repit.guidingwind.guide.Tiers.targetTiers(level, com.repit.guidingwind.search.TargetCatalog.get(level).all());
            var counts = new int[4];
            tiers.forEach((t, tier) -> { if (t.kind() == com.repit.guidingwind.target.CompassTarget.Kind.STRUCTURE) counts[tier]++; });
            if (counts[1] == 0) throw new GameTestAssertException("no structure in tier 1: " + java.util.Arrays.toString(counts));
            // The flat test world has only a couple of structures: the 3-way split is checked on the mobs (every mob of the game).
            if (com.repit.guidingwind.guide.Tiers.mobTier(net.minecraft.world.entity.EntityType.SHEEP) != 1 || com.repit.guidingwind.guide.Tiers.mobTier(net.minecraft.world.entity.EntityType.WITHER) != 3)
                throw new GameTestAssertException("mobs not split in tiers: sheep " + com.repit.guidingwind.guide.Tiers.mobTier(net.minecraft.world.entity.EntityType.SHEEP) + ", wither " + com.repit.guidingwind.guide.Tiers.mobTier(net.minecraft.world.entity.EntityType.WITHER));
            var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "tier_tester"));
            var ch = com.repit.guidingwind.guide.Tiers.Chapter.STRUCTURES;
            if (com.repit.guidingwind.guide.Tiers.unlocked(player, ch) != 1) throw new GameTestAssertException("tier 1 should be open at start");
            player.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.EMERALD, 20));
            if (!com.repit.guidingwind.guide.Tiers.buyNext(player, ch)) throw new GameTestAssertException("could not buy tier 2");
            if (com.repit.guidingwind.guide.Tiers.unlocked(player, ch) != 2 || player.getInventory().countItem(net.minecraft.world.item.Items.EMERALD) != 4)
                throw new GameTestAssertException("tier 2 purchase wrong: tier " + com.repit.guidingwind.guide.Tiers.unlocked(player, ch));
            if (com.repit.guidingwind.guide.Tiers.buyNext(player, ch)) throw new GameTestAssertException("tier 3 bought without 48 emeralds");
            // Structure previews: locked until visited, or revealed for 10 emeralds (the 4 left are not enough).
            var sv = com.repit.guidingwind.guide.StructureVisits.class;
            if (com.repit.guidingwind.guide.StructureVisits.visited(player, "minecraft:village_plains")) throw new GameTestAssertException("preview open before any visit");
            if (com.repit.guidingwind.guide.StructureVisits.buyReveal(player, "minecraft:village_plains")) throw new GameTestAssertException("revealed with 4 emeralds");
            player.getInventory().add(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.EMERALD, 6));
            if (!com.repit.guidingwind.guide.StructureVisits.buyReveal(player, "minecraft:village_plains") || !com.repit.guidingwind.guide.StructureVisits.visited(player, "minecraft:village_plains")
                    || player.getInventory().countItem(net.minecraft.world.item.Items.EMERALD) != 0) throw new GameTestAssertException("reveal purchase wrong");
            // Death: tiers and visited structures are copied to the new player.
            var reborn = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "reborn_tester"));
            reborn.getPersistentData().getAllKeys().clear();
            com.repit.guidingwind.guide.StructureVisits.onClone(new net.neoforged.neoforge.event.entity.player.PlayerEvent.Clone(reborn, player, true));
            if (com.repit.guidingwind.guide.Tiers.unlocked(reborn, ch) != 2 || !com.repit.guidingwind.guide.StructureVisits.visited(reborn, "minecraft:village_plains"))
                throw new GameTestAssertException("player data lost on death");
            GuidingWind.LOGGER.info("[test] tiers: structures per tier {}, {}, {}; mob tiers sheep={} blaze={} wither={}", counts[1], counts[2], counts[3],
                    com.repit.guidingwind.guide.Tiers.mobTier(net.minecraft.world.entity.EntityType.SHEEP),
                    com.repit.guidingwind.guide.Tiers.mobTier(net.minecraft.world.entity.EntityType.BLAZE),
                    com.repit.guidingwind.guide.Tiers.mobTier(net.minecraft.world.entity.EntityType.WITHER));
        });
    }

    /** Soul lantern: placed with its block entity; with the test option, a wandering pig leaves a ghost trail near it. */
    @GameTest(template = "empty", timeoutTicks = 1200)
    public static void soulLanternSeesPigs(GameTestHelper helper) {
        com.repit.guidingwind.config.ServerConfig.DEBUG_PIGS_AS_PLAYERS.set(true);
        var lp = new net.minecraft.core.BlockPos(1, 1, 1);
        helper.setBlock(lp, com.repit.guidingwind.registry.ModRegistry.SOUL_LANTERN.get());
        if (!(helper.getBlockEntity(lp) instanceof com.repit.guidingwind.block.SoulLanternBlockEntity))
            throw new GameTestAssertException("soul lantern has no block entity");
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new net.minecraft.core.BlockPos(2, 1, 2));
        for (int t = 10; t <= 150; t += 20) helper.runAtTickTime(t, () -> pig.teleportTo(pig.getX() + 1, pig.getY(), pig.getZ()));
        helper.succeedWhen(() -> {
            var passage = com.repit.guidingwind.guide.PresenceHistory.latestPassage(helper.getLevel(), helper.absolutePos(lp), 8);
            if (passage == null || passage.frames().size() < 2) throw new GameTestAssertException("no ghost trail yet: tracked=" + com.repit.guidingwind.guide.PresenceHistory.size() + " pig=" + pig.blockPosition() + " lantern=" + helper.absolutePos(lp) + " debug=" + com.repit.guidingwind.config.ServerConfig.DEBUG_PIGS_AS_PLAYERS.get());
        });
    }

    /** Divination: a kill with the ritual knife fills the flask; the book spends it and the black wind leads near a (test) pig. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void divinationSensesAPig(GameTestHelper helper) {
        com.repit.guidingwind.config.ServerConfig.DEBUG_PIGS_AS_PLAYERS.set(true);
        var level = helper.getLevel();
        var player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "diviner"));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(com.repit.guidingwind.registry.ModRegistry.RITUAL_KNIFE.get()));
        var flask = new net.minecraft.world.item.ItemStack(com.repit.guidingwind.registry.ModRegistry.SOUL_FLASK.get());
        player.getInventory().add(flask);
        var victim = helper.spawn(net.minecraft.world.entity.EntityType.COW, new net.minecraft.core.BlockPos(1, 1, 1));
        victim.hurt(level.damageSources().playerAttack(player), 1000);
        int soul = com.repit.guidingwind.guide.Divination.carried(player);
        if (soul <= 0) throw new GameTestAssertException("the knife kill gave no soul");
        var pig = helper.spawn(net.minecraft.world.entity.EntityType.PIG, new net.minecraft.core.BlockPos(2, 1, 2));
        com.repit.guidingwind.guide.Divination.divine(player, pig.getUUID());
        var guide = com.repit.guidingwind.guide.GuideManager.get(player);
        if (guide == null || guide.source() != com.repit.guidingwind.guide.GuidingWindApi.Source.DIVINATION) throw new GameTestAssertException("no black wind guide");
        if (com.repit.guidingwind.guide.Divination.carried(player) != 0) throw new GameTestAssertException("the soul was not spent");
        if (com.repit.guidingwind.guide.Divination.radius(1) <= com.repit.guidingwind.guide.Divination.radius(400)) throw new GameTestAssertException("more soul should mean a smaller circle");
        com.repit.guidingwind.guide.GuideManager.forget(player.getUUID());
        helper.succeed();
    }

    /** 3D preview: the whole structure, jigsaw (village: many pieces) or Java-built (stronghold, fortress, monument). */
    @GameTest(template = "empty", timeoutTicks = 400)
    public static void structurePreviewHasVoxels(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        StringBuilder log = new StringBuilder();
        for (String id : new String[]{"minecraft:village_plains", "minecraft:stronghold", "minecraft:fortress", "minecraft:monument", "minecraft:mansion", "minecraft:ancient_city", "minecraft:shipwreck_beached", "minecraft:buried_treasure", "minecraft:trail_ruins"}) {
            long t = System.nanoTime();
            int n = com.repit.guidingwind.value.StructurePreview.of(server, id).size();
            log.append(id).append("=").append(n).append(" (").append((System.nanoTime() - t) / 1_000_000).append(" ms) ");
            if (n < 200 && (id.endsWith("village_plains") || id.endsWith("stronghold") || id.endsWith("fortress") || id.endsWith("monument"))) throw new GameTestAssertException("preview too small: " + id + " " + n);
        }
        GuidingWind.LOGGER.info("[test] structure preview: {}", log);
        helper.succeed();
    }
}
