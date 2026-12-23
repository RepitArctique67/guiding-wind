package com.repit.guidingwind.test;

import com.mojang.authlib.GameProfile;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.guide.GuideManager;
import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.guide.GuidingWindApi;
import com.repit.guidingwind.guide.PresenceHistory;
import com.repit.guidingwind.network.ServerRequests;
import com.repit.guidingwind.search.SearchJob;
import com.repit.guidingwind.search.SearchScheduler;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** Nothing the player paid or lent is lost: interrupted searches, posters thrown away. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public class RefundGameTest {

    private static FakePlayer player(GameTestHelper helper, String name) {
        return FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), name));
    }

    /** A search that never ends (found == null), or ends at once there. */
    private static SearchJob job(BlockPos found) {
        return new SearchJob() {
            @Override
            public boolean step() {
                if (found != null) return true;
                try {
                    Thread.sleep(2);
                } catch (InterruptedException e) {
                    return true;
                }
                return false;
            }

            @Override
            public BlockPos result() {
                return found;
            }

            @Override
            public int radius() {
                return 0;
            }
        };
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new GameTestAssertException(why);
    }

    private static void search(FakePlayer p, SearchJob job) {
        p.giveExperienceLevels(-5);
        GuidingWindApi.searchAndGuide(
                p,
                job,
                Optional.empty(),
                Component.literal("test"),
                GuidingWindApi.Source.COMMAND,
                null,
                () -> p.giveExperienceLevels(5));
    }

    /** Paid, then interrupted: given back once, whether it is stopped or replaced; kept once the place is found. */
    @GameTest(template = "empty", timeoutTicks = 200)
    public static void interruptedSearchIsRefunded(GameTestHelper helper) {
        var p = player(helper, "refund");
        p.giveExperienceLevels(20);
        search(p, job(null));
        check(p.experienceLevel == 15, "not paid: " + p.experienceLevel);
        search(p, job(null)); // another one takes its place
        check(p.experienceLevel == 15, "replaced search not refunded once: " + p.experienceLevel);
        SearchScheduler.cancel(p.getUUID()); // left the dimension or the game
        SearchScheduler.cancel(p.getUUID());
        check(p.experienceLevel == 20, "stopped search not refunded once: " + p.experienceLevel);
        search(p, job(helper.absolutePos(BlockPos.ZERO)));
        helper.runAfterDelay(40, () -> {
            check(!SearchScheduler.isSearching(p.getUUID()), "search still running");
            SearchScheduler.cancel(p.getUUID());
            check(p.experienceLevel == 15, "a successful search must stay paid: " + p.experienceLevel);
            GuideManager.forget(p.getUUID());
            helper.succeed();
        });
    }

    /** The item a guide holds comes back when its poster is thrown away or taken (survival). */
    @GameTest(template = "empty")
    public static void heldItemComesBack(GameTestHelper helper) {
        var p = player(helper, "held");
        for (boolean thrown : new boolean[] {true, false}) {
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(Items.DIAMOND));
            String key = Guides.give(p, "minecraft:fox", "", new CompoundTag());
            CompoundTag slot = new CompoundTag();
            slot.putInt("slot", 0);
            Guides.act(p, "hold", key, slot);
            check(p.getInventory().countItem(Items.DIAMOND) == 0, "the guide did not take the item");
            if (thrown) Guides.act(p, "delete", key, new CompoundTag());
            else Guides.take(p, key);
            check(!Guides.has(p, "minecraft:fox"), "poster still there");
            check(p.getInventory().countItem(Items.DIAMOND) == 1, "item lost, thrown=" + thrown);
        }
        helper.succeed();
    }

    /** Soul lantern: the passage of a creature that is gone is kept for a while, then forgotten. In its own batch: it empties the memory. */
    @GameTest(template = "empty", batch = "history", timeoutTicks = 100)
    public static void oldPassagesExpire(GameTestHelper helper) {
        var cow = helper.spawn(EntityType.COW, new BlockPos(1, 1, 1));
        cow.setCustomName(Component.literal("Ghost"));
        helper.runAfterDelay(20, () -> {
            cow.discard();
            long now = helper.getLevel().getGameTime();
            PresenceHistory.prune(now, 1200);
            check(PresenceHistory.size() > 0, "a recent passage was forgotten");
            PresenceHistory.prune(now + 1300, 1200);
            check(PresenceHistory.size() == 0, "an old passage is still there");
            helper.succeed();
        });
    }

    /** Cave exit: one request every 2 s; a world with a younger clock, or a new connection, does not wait. */
    @GameTest(template = "empty")
    public static void exitRequestsFollowTheWorld(GameTestHelper helper) {
        var id = UUID.randomUUID();
        check(ServerRequests.exitAllowed(id, 100_000), "first refused");
        check(!ServerRequests.exitAllowed(id, 100_020), "too soon, yet allowed");
        check(ServerRequests.exitAllowed(id, 100_040), "a refused request delayed the next");
        check(ServerRequests.exitAllowed(id, 50), "refused in a younger world");
        ServerRequests.forget(id);
        check(ServerRequests.exitAllowed(id, 51), "remembered after leaving");
        helper.succeed();
    }
}
