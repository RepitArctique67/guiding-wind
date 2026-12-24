package com.repit.guidingwind.client.wind;

import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.repit.guidingwind.client.RobustnessClientTests;
import com.repit.guidingwind.client.WindSteer;
import io.github.peterbax117.modtestharness.client.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.RandomSource;

/** The height a wind pack asks for. */
@ClientTestHolder
public final class HeightClientTests {
    private static WindDef read(String look) {
        JsonObject json = JsonParser.parseString("{\"style\":\"own\",\"look\":" + look + "}")
                .getAsJsonObject();
        return WindDef.parse(WindDef.neutral("own").id(), json);
    }

    /** Where this wind blows after ten seconds, from the same place with the same luck. */
    private static double after(ClientLevel level, double height, double x, double y, double z) {
        WindSteer steer = new WindSteer(level, x, y, z, 0.1, 0, 0, RandomSource.create(7)).raise(height);
        for (int age = 0; age < 200; age++) {
            steer.step(level, x, y, z, age, null);
            x += steer.xd;
            y += steer.yd;
            z += steer.zd;
        }
        return y;
    }

    @ClientTest(value = "a wind blows as high as its pack says", order = 24)
    public static void height(ClientTestContext ctx) {
        RobustnessClientTests.ground(ctx);
        ctx.onClient(() -> {
            check(read("{}").height() == 0 && read("{}").plain(), "a wind without height is not the usual one");
            check(
                    read("{\"height\":5}").height() == 5
                            && !read("{\"height\":5}").plain(),
                    "the height is not read");
            check(read("{\"height\":-3}").height() == 0, "a wind under the ground");
            check(read("{\"height\":900}").height() == WindDef.MAX_HEIGHT, "a wind out of the world");
            WindDef again = WindDef.parse(
                    WindDef.neutral("own").id(), read("{\"height\":5}").toJson());
            check(again.height() == 5, "the height is lost when the pack is saved");

            var player = ctx.mc().player;
            double x = player.getX(), y = player.getY() + 3, z = player.getZ();
            double usual = after(ctx.mc().level, 0, x, y, z), high = after(ctx.mc().level, 6, x, y, z);
            check(Math.abs(high - usual - 6) < 0.5, "6 blocks higher gave " + (high - usual));
        });
    }
}
