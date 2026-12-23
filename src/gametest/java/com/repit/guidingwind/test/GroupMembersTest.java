package com.repit.guidingwind.test;

import com.mojang.authlib.GameProfile;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.compat.aeronautics.AeronauticsCompat;
import com.repit.guidingwind.guide.Astronomy;
import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.item.BookmarkItem;
import com.repit.guidingwind.item.CompassFeature;
import com.repit.guidingwind.item.WindLassoItem;
import com.repit.guidingwind.network.OpenCompassPayload;
import com.repit.guidingwind.registry.ModRegistry;
import com.repit.guidingwind.search.Dimensions;
import com.repit.guidingwind.search.TargetCatalog;
import com.repit.guidingwind.target.CompassTarget;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The book shows what a group holds: every group offered has members, and each can be chosen on its own. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public final class GroupMembersTest {
    /** The plan of an aircraft holds its own blocks only. */
    @GameTest(template = "empty")
    public static void aircraftPlanStaysOnTheAircraft(GameTestHelper helper) {
        var from = helper.absolutePos(new BlockPos(1, 0, 1)).above(60);
        for (int i = 0; i < 4; i++)
            helper.getLevel().setBlockAndUpdate(from.east(i), Blocks.OAK_PLANKS.defaultBlockState());
        helper.getLevel().setBlockAndUpdate(from.above(3), Blocks.STONE.defaultBlockState()); // apart
        int n = AeronauticsCompat.blocksAround(helper.getLevel(), from).size();
        helper.assertTrue(n == 4, "4 planks, not " + n);
        helper.succeed();
    }

    /** Even a group that nobody translated has a readable name. */
    @GameTest(template = "empty")
    public static void groupsHaveClearNames(GameTestHelper helper) {
        for (CompassTarget t : TargetCatalog.get(helper.getLevel()).all()) {
            if (!t.kind().isTag()) continue;
            String name = CompassTarget.clean(
                    t.id().getPath()); // without any translation: they are made on the player's side
            if (name.startsWith("#")
                    || name.startsWith("Is ")
                    || name.contains("_")
                    || name.contains("%")
                    || name.isBlank()) helper.fail(t + " is shown as " + name);
        }
        helper.assertTrue(
                CompassTarget.clean("is_cold/overworld").equals("Cold: Overworld"),
                CompassTarget.clean("is_cold/overworld"));
        helper.assertTrue(
                CompassTarget.clean("has_big_trees").equals("Big Trees"), CompassTarget.clean("has_big_trees"));
        helper.succeed();
    }

    /** Every dimension is on its page, and only says what it is once visited; its colour and its places are read from the game. */
    @GameTest(template = "empty")
    public static void dimensionsHaveTheirPage(GameTestHelper helper) {
        var player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "Reader"));
        var compass = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
        CompassFeature.add(compass, CompassFeature.NETHER); // a compass that had the old Nether bookmark
        player.setItemInHand(InteractionHand.MAIN_HAND, compass);
        var nether = Level.NETHER.location();
        helper.assertTrue(Dimensions.places(player, nether).isEmpty(), "nothing is told before the first visit");
        helper.assertTrue(Dimensions.of(player).stream().noneMatch(d -> d.id().equals(nether)), "not even its name");
        var l = player.getPersistentData().getList("guidingwind_visited", Tag.TAG_STRING);
        l.add(StringTag.valueOf("biome:minecraft:nether_wastes")); // visited with an older version
        player.getPersistentData().put("guidingwind_visited", l);
        var d = Dimensions.of(player).stream()
                .filter(x -> x.id().equals(nether))
                .findFirst()
                .orElse(null);
        helper.assertTrue(
                d != null && d.is(OpenCompassPayload.Dim.HOT) && d.structures() > 2 && d.color() != 0,
                "then it is: " + d);
        helper.assertTrue(
                Dimensions.places(player, nether).size() == d.structures() + d.biomes(), "with all its places");
        helper.succeed();
    }

    /** The Wind Lasso takes a weakened creature only, and its note gives a guide once; bosses never. */
    @GameTest(template = "empty")
    public static void captureMakesAGuide(GameTestHelper helper) {
        var player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "Hunter"));
        var pig = helper.spawn(EntityType.PIG, 1, 1, 1);
        helper.assertTrue(
                "message.guidingwind.capture.healthy".equals(WindLassoItem.why(player, pig)), "a healthy pig resists");
        pig.setHealth(pig.getMaxHealth() * 0.08f);
        helper.assertTrue(WindLassoItem.why(player, pig) == null, "a weakened one can be taken");
        helper.assertFalse(WindLassoItem.allowed(EntityType.WITHER), "never a boss");
        var lasso = new ItemStack(ModRegistry.WIND_LASSO.get(), 2);
        var note = WindLassoItem.capture(player, pig, lasso);
        helper.assertTrue(pig.isRemoved() && lasso.getCount() == 1, "the pig is gone, one lasso used");
        var c = note.get(ModRegistry.CAPTURED.get());
        helper.assertTrue(
                c != null && c.entity().equals("minecraft:pig") && !c.look().contains("Pos"),
                "the note holds the pig, not where it was: " + c);
        String key = Guides.give(player, c.entity(), c.name(), c.look());
        helper.assertTrue(
                Guides.owned(player).equals(List.of("minecraft:pig")),
                "its poster is on the board: " + Guides.owned(player));
        var story = new CompoundTag();
        story.putString("name", "Rosie");
        story.putString("lore", "Found by the river.");
        Guides.act(player, "edit", key, story);
        Guides.act(player, "pack", key, new CompoundTag());
        helper.assertTrue(Guides.owned(player).isEmpty(), "packaged: off the board");
        ItemStack box = ItemStack.EMPTY;
        for (var st : player.getInventory().items) if (st.is(ModRegistry.CAPTURED_GUIDE.get())) box = st;
        var packed = box.get(ModRegistry.CAPTURED.get());
        helper.assertTrue(
                packed != null
                        && packed.poster().getString("lore").equals("Found by the river.")
                        && packed.poster().getString("name").equals("Rosie"),
                "the package keeps its name and story: " + packed);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void groupsHaveMembers(GameTestHelper helper) {
        var level = helper.getLevel();
        for (CompassTarget t : TargetCatalog.get(level).all()) {
            var members = TargetCatalog.members(level, t);
            if (t.kind().isTag() == members.isEmpty()) helper.fail(t + " has members: " + members);
        }
        helper.succeed();
    }

    /** Fragments won before they had names are kept, and spent like the others. */
    @GameTest(template = "empty")
    public static void oldEchoFragmentsAreKept(GameTestHelper helper) {
        var compass = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
        compass.set(ModRegistry.ECHO.get(), 2); // as an older version left it
        Astronomy.give(compass, "Orion");
        helper.assertTrue(compass.get(ModRegistry.ECHO.get()) == 3, "3 fragments");
        helper.assertTrue("Orion".equals(Astronomy.take(compass, "Orion")), "the named one first, when asked");
        helper.assertTrue(
                "".equals(Astronomy.take(compass, "Orion")) && "".equals(Astronomy.take(compass, "")),
                "then the two old ones");
        helper.assertTrue(Astronomy.take(compass, "") == null, "then none");
        helper.succeed();
    }

    /** A compass from before the bookmarks keeps all it opened; a new one starts with the first chapters only. */
    @GameTest(template = "empty")
    public static void oldCompassesKeepTheirChapters(GameTestHelper helper) {
        var reg = ModRegistry.UPGRADES.get();
        var free = EnumSet.of(
                CompassFeature.GROUPS, CompassFeature.ATLAS, CompassFeature.DIVINATION, CompassFeature.AIRCRAFT);
        for (int bits = 0; bits < 16; bits++) { // every compass that could exist: the four upgrades, in any mix
            var old = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
            if (bits > 0) old.set(reg, bits);
            var saved = ItemStack.parse(
                            helper.getLevel().registryAccess(),
                            old.save(helper.getLevel().registryAccess()))
                    .orElseThrow();
            for (CompassFeature f : CompassFeature.values()) {
                boolean had = f.ordinal() < 4 ? (bits >> f.ordinal() & 1) != 0 : free.contains(f);
                helper.assertTrue(CompassFeature.has(saved, f) == had, "old compass " + bits + ": " + f);
            }
            CompassFeature.add(saved, CompassFeature.NETHER); // a bookmark added later takes nothing away
            for (CompassFeature f : free)
                helper.assertTrue(CompassFeature.has(saved, f), "lost after a bookmark: " + f);
        }
        var recipes = helper.getLevel().getRecipeManager();
        var made = recipes.byKey(GuidingWind.id("guiding_compass"))
                .orElseThrow()
                .value()
                .getResultItem(helper.getLevel().registryAccess());
        for (CompassFeature f : CompassFeature.values())
            helper.assertFalse(CompassFeature.has(made, f), "a new compass has " + f);
        helper.succeed();
    }

    /** Every bookmark that can be used here has a recipe, and the chests give them. */
    @GameTest(template = "empty")
    public static void bookmarksCanBeHad(GameTestHelper helper) {
        var level = helper.getLevel();
        for (CompassFeature f : CompassFeature.values()) {
            boolean made = level.getRecipeManager().getAllRecipesFor(RecipeType.CRAFTING).stream()
                    .anyMatch(h -> BookmarkItem.chapter(h.value().getResultItem(level.registryAccess())) == f);
            helper.assertTrue(made == f.offered(), f + ": recipe " + made + ", offered " + f.offered());
        }
        var params = new LootParams.Builder(level)
                .withParameter(LootContextParams.ORIGIN, Vec3.ZERO)
                .create(LootContextParamSets.CHEST);
        var seen = EnumSet.noneOf(CompassFeature.class);
        for (String chest : new String[] {"chests/simple_dungeon", "chests/nether_bridge", "chests/ancient_city"}) {
            var table = level.getServer()
                    .reloadableRegistries()
                    .getLootTable(
                            ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.withDefaultNamespace(chest)));
            for (int i = 0; i < 400; i++)
                for (var s : table.getRandomItems(params))
                    if (s.is(ModRegistry.BOOKMARK.get())) {
                        helper.assertTrue(BookmarkItem.chapter(s) != null, "blank bookmark in " + chest);
                        seen.add(BookmarkItem.chapter(s));
                    }
        }
        for (CompassFeature f : CompassFeature.values())
            helper.assertTrue(
                    seen.contains(f) == f.offered(),
                    f + " in chests: " + seen.contains(f) + ", offered " + f.offered());
        helper.succeed();
    }
}
