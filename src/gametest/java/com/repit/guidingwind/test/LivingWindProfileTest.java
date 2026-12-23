package com.repit.guidingwind.test;

import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.compat.livingwind.LivingWindProfile;
import com.repit.guidingwind.compat.livingwind.LivingWindProfile.Preset;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The world's wind during a journey (Living Wind), as numbers: no Living Wind needed. */
@GameTestHolder(GuidingWind.MODID)
@PrefixGameTestTemplate(false)
public final class LivingWindProfileTest {
    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 0.01;
    }

    /** A breeze when the search begins, the strongest wind in the last 64 blocks, never less when walking away. */
    @GameTest(template = "empty")
    public static void windRisesAlongTheJourney(GameTestHelper h) {
        h.assertTrue(near(LivingWindProfile.progress(1000, 1000, 64), 0), "start: 0");
        h.assertTrue(near(LivingWindProfile.progress(1000, 532, 64), 0.5), "halfway: 0.5");
        h.assertTrue(
                near(LivingWindProfile.progress(1000, 64, 64), 1) && near(LivingWindProfile.progress(1000, 10, 64), 1),
                "last 64 blocks: 1");
        h.assertTrue(near(LivingWindProfile.progress(1000, 1500, 64), 0), "walking away: 0");
        h.assertTrue(near(LivingWindProfile.progress(40, 100, 64), 0), "started close, walked out: 0");
        for (Preset p : Preset.values()) {
            var far = LivingWindProfile.at(0, 0, p.far, p.near, p.gusts, true, 2);
            var mid = LivingWindProfile.at(0.5, 0, p.far, p.near, p.gusts, true, 2);
            var close = LivingWindProfile.at(1, 0, p.far, p.near, p.gusts, true, 2);
            h.assertTrue(
                    far.strength() < mid.strength() && mid.strength() < close.strength(),
                    p + ": stronger as one nears");
            h.assertTrue(far.gust() == 0 && close.gust() > mid.gust(), p + ": no gust far away, more close by");
            h.assertTrue(far.instability() > close.instability(), p + ": a sure heading close by");
            h.assertTrue(!far.windyPeriod() && close.windyPeriod(), p + ": windy spell only close by");
        }
        h.assertTrue(
                LivingWindProfile.at(1, 0, 0.2, 5, 0, false, 1.5).strength() <= 1.5f,
                "never above Living Wind's own maximum");
        h.succeed();
    }

    /** Living Wind's convention: the heading the wind blows to, 0 south (+Z), 90 west, 180 north, 270 east; turning takes the short way. */
    @GameTest(template = "empty")
    public static void headingFollowsLivingWind(GameTestHelper h) {
        h.assertTrue(near(LivingWindProfile.heading(0, 10), 0), "south");
        h.assertTrue(near(LivingWindProfile.heading(-10, 0), 90), "west");
        h.assertTrue(near(LivingWindProfile.heading(0, -10), 180), "north");
        h.assertTrue(near(LivingWindProfile.heading(10, 0), 270), "east");
        h.assertTrue(near(LivingWindProfile.mixDegrees(350, 10, 0.5), 0), "350 to 10 goes through 0");
        h.assertTrue(
                near(LivingWindProfile.mixDegrees(90, 270, 0), 90)
                        && near(LivingWindProfile.mixDegrees(90, 270, 1), 270),
                "ends");
        h.succeed();
    }
}
