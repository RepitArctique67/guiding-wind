package com.repit.guidingwind.compat.surveyor;

import com.google.common.collect.Table;
import com.repit.guidingwind.GuidingWind;
import com.repit.guidingwind.config.CommonConfig;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;

/**
 * Bridge with Surveyor, the map framework behind Antique Atlas 4 (also Hoofprint, Dead Reckoning).
 * No compile dependency (Surveyor is a Fabric mod, run on NeoForge through Connector): reflection on
 * folk.sisby.surveyor.*, methods looked up by name and arity, silent fallback if anything changed.
 * <ul>
 *   <li>places found by the wind are written on the player's map as landmarks (guidingwind:found/...);</li>
 *   <li>the player's landmarks (own, group, global) are listed in the book's Atlas page, as known places.</li>
 * </ul>
 */
public final class SurveyorCompat {
    public record Mark(String id, String name, BlockPos pos) {}

    private static final int WIND_COLOR = 0x5FD3E6;
    private static boolean broken;

    public static boolean available() {
        return !broken && CommonConfig.ATLAS.get() && ModList.get().isLoaded("surveyor");
    }

    /** The wind found a place: put a landmark on the player's map. */
    public static void markFound(ServerLevel level, ServerPlayer player, BlockPos pos, Component name) {
        if (!available()) return;
        try {
            Object landmarks = worldLandmarks(level);
            Class<?> landmarkClass = Class.forName("folk.sisby.surveyor.landmark.Landmark");
            Class<?> types = Class.forName("folk.sisby.surveyor.landmark.component.LandmarkComponentTypes");
            Object posType = types.getField("POS").get(null),
                    nameType = types.getField("NAME").get(null),
                    colorType = types.getField("COLOR").get(null);
            Method add = method(
                    Class.forName("folk.sisby.surveyor.landmark.component.LandmarkComponentMap$Builder"), "add", 2);
            UnaryOperator<Object> components = map -> {
                try {
                    add.invoke(map, posType, pos);
                    add.invoke(map, nameType, name);
                    add.invoke(map, colorType, WIND_COLOR);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                return map;
            };
            String path = "found/" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ();
            Object landmark =
                    method(landmarkClass, "create", 3).invoke(null, player.getUUID(), GuidingWind.id(path), components);
            for (Method m : landmarks.getClass().getMethods()) {
                if (m.getName().equals("put") && m.getParameterCount() == 1) {
                    m.invoke(landmarks, landmark);
                    return;
                }
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** The player's landmarks in this world that have a position (own, shared group, global). */
    public static List<Mark> marks(ServerPlayer player) {
        List<Mark> out = new ArrayList<>();
        if (!available()) return out;
        try {
            Object landmarks = worldLandmarks(player.serverLevel());
            Class<?> exploration = Class.forName("folk.sisby.surveyor.SurveyorExploration");
            Object exp = null;
            for (Method m : exploration.getMethods()) {
                if (m.getName().equals("ofShared") && m.getParameterCount() == 1) {
                    exp = m.invoke(null, player);
                    break;
                }
            }
            if (exp == null) return out;
            Object table = null;
            for (Method m : landmarks.getClass().getMethods()) {
                if (m.getName().equals("asMap") && m.getParameterCount() == 1) {
                    table = m.invoke(landmarks, exp);
                    break;
                }
            }
            if (!(table instanceof Table<?, ?, ?> t)) return out;
            Class<?> types = Class.forName("folk.sisby.surveyor.landmark.component.LandmarkComponentTypes");
            Object posType = types.getField("POS").get(null),
                    nameType = types.getField("NAME").get(null);
            for (var cell : t.cellSet()) {
                Object lm = cell.getValue();
                Method get = method(lm.getClass(), "get", 1);
                if (!(get.invoke(lm, posType) instanceof BlockPos pos)) continue;
                Object n = get.invoke(lm, nameType);
                String name = n instanceof Component c ? c.getString() : String.valueOf(cell.getColumnKey());
                out.add(new Mark(cell.getRowKey() + "|" + cell.getColumnKey(), name, pos));
                if (out.size() >= 200) break;
            }
        } catch (Throwable e) {
            fail(e);
        }
        return out;
    }

    private static Object worldLandmarks(ServerLevel level) throws ReflectiveOperationException {
        Class<?> wl = Class.forName("folk.sisby.surveyor.landmark.WorldLandmarks");
        return method(wl, "of", 1).invoke(null, level);
    }

    private static Method method(Class<?> c, String name, int arity) throws NoSuchMethodException {
        for (Method m : c.getMethods()) if (m.getName().equals(name) && m.getParameterCount() == arity) return m;
        throw new NoSuchMethodException(c.getName() + "." + name);
    }

    private static void fail(Throwable t) {
        if (!broken) GuidingWind.LOGGER.warn("Surveyor / Antique Atlas bridge disabled (API changed?)", t);
        broken = true;
    }

    private SurveyorCompat() {}
}
