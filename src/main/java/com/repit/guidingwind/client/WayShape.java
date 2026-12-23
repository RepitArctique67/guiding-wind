package com.repit.guidingwind.client;

import com.repit.guidingwind.guide.GuidePath;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;

/** The line a guide walks: its corners rounded, without ever cutting through a wall. Pure geometry, no state. */
final class WayShape {
    /** From block to block to the curve that a creature would follow: straight where there is room, wide bends elsewhere. */
    static List<Vec3> smooth(List<GuidePath.Step> steps, GuidePath path) {
        if (steps.isEmpty()) return List.of();
        List<Vec3> pts = new ArrayList<>();
        int i = 0;
        pts.add(point(steps.getFirst()));
        while (i < steps.size() - 1) { // as far as it can go straight over even ground
            int j = i + 1;
            while (j + 1 < steps.size() && j - i < 24 && straight(point(steps.get(i)), point(steps.get(j + 1)), path))
                j++;
            pts.add(point(steps.get(j)));
            i = j;
        }
        List<Vec3> out = new ArrayList<>(); // a point every half block
        out.add(pts.getFirst());
        for (int k = 1; k < pts.size(); k++) {
            Vec3 a = pts.get(k - 1), b = pts.get(k);
            int n = (int) Math.max(1, Math.round(a.distanceTo(b) * 2));
            for (int q = 1; q <= n; q++) out.add(a.lerp(b, q / (double) n));
        }
        bend(out, 0, path);
        return out;
    }

    /** Opens the corners after this point: each place moves toward the middle of those around it, as long as there is room. */
    static void bend(List<Vec3> points, int from, GuidePath path) {
        int n = points.size();
        for (int pass = 0; pass < 24; pass++) {
            for (int i = Math.max(1, from + 1); i < n - 1; i++) {
                int k = Math.min(5 - pass / 6, Math.min(i - from, n - 1 - i)); // wide first, then finer
                Vec3 a = points.get(i - k), b = points.get(i + k), c = points.get(i);
                double x = c.x + ((a.x + b.x) / 2 - c.x) * 0.5, z = c.z + ((a.z + b.z) / 2 - c.z) * 0.5;
                if (Math.abs(x - c.x) + Math.abs(z - c.z) > 0.002 && path.open(x, c.y, z))
                    points.set(i, new Vec3(x, c.y, z));
            }
        }
    }

    static Vec3 point(GuidePath.Step s) {
        return new Vec3(s.pos().getX() + 0.5, s.floor(), s.pos().getZ() + 0.5);
    }

    /** Even, open ground all along the line between these two places. */
    private static boolean straight(Vec3 a, Vec3 b, GuidePath path) {
        if (Math.abs(a.y - b.y) > 0.01) return false;
        int n = (int) Math.ceil(flat(a, b) * 3);
        for (int i = 1; i < n; i++) {
            Vec3 p = a.lerp(b, i / (double) n);
            if (!path.open(p.x, p.y, p.z)) return false;
        }
        return true;
    }

    static double flat(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return Math.sqrt(dx * dx + dz * dz);
    }

    static float yawTo(Vec3 from, Vec3 to) {
        return (float) Math.toDegrees(Math.atan2(-(to.x - from.x), to.z - from.z));
    }

    private WayShape() {}
}
