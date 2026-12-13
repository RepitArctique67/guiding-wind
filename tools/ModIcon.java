import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * The mod's icon: the Raido rune glowing on a parchment tile (Antique Atlas), ink wind streaks curling around it (Windy). Drawn on a 32 x 32
 * pixel grid, then scaled without smoothing (pixel art). Usage: java tools/ModIcon.java <output.png> <size>
 */
public class ModIcon {
    static final int N = 32;
    static final int[] px = new int[N * N];

    public static void main(String[] a) throws Exception {
        // Parchment tile (like the Antique Atlas pages): warm paper with fibres, darker burnt edges, an ink rim.
        java.util.Random rnd = new java.util.Random(7);
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
            if (!inTile(x, y, 0)) continue;
            int c = (rnd.nextInt(5) == 0) ? 0xDDC79C : 0xEADBB6; // paper fibres
            double edge = Math.min(Math.min(x, y), Math.min(N - 1 - x, N - 1 - y));
            if (edge < 4) c = lerp(c, 0xC4A574, (4 - edge) / 4 * 0.75); // burnt, darker edges
            if (!inTile(x, y, 1)) c = 0x5A3A1E; // ink rim
            px[y * N + x] = 0xFF000000 | c;
        }
        // A pale cyan glow on the paper behind the rune.
        for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
            if (!inTile(x, y, 2)) continue;
            double d = Math.hypot(x - 16.2, y - 15.5);
            if (d < 8.5) blend(x, y, 0xC9EDEC, d < 5.5 ? 0.55 : d < 7.2 ? 0.35 : 0.15);
        }
        // Wind in the Windy style, drawn in ink: two long gusts orbiting the rune, each ending in a curl, thick and dark
        // at the head, thinning into dots at the tail; a few short streaks and particles.
        streak(new double[][]{{4.5, 17}, {5.5, 22.5}, {9.5, 26.3}, {15.5, 27.6}, {21.5, 26.2}, {24.5, 23.5}}, true);
        streak(new double[][]{{27.5, 15}, {26.5, 9}, {22.5, 4.8}, {16, 3.7}, {10, 5}, {7.5, 7.5}}, true);
        streak(new double[][]{{24.5, 14}, {25, 17}, {24.2, 19.5}}, false);
        streak(new double[][]{{7.5, 17.5}, {7, 14.5}, {7.8, 12}}, false);
        dot(28, 22, 0x2E6F86); dot(4, 11, 0x2E6F86); dot(19, 29.3, 0x4F8EA3); dot(12, 2.6, 0x4F8EA3); dot(28.5, 26, 0x4F8EA3);
        // The Raido rune (same strokes as the sky rune), outline first, then a cyan body and a white core.
        double[][] p = {{0, 6}, {0, 3}, {0, 0}, {0, -3}, {0, -6}, {1.5, 4.5}, {3, 3}, {1.5, 1.6}, {1.3, -1.4}, {2.4, -3.7}, {3.5, -6}};
        int[][] lines = {{0, 1}, {1, 2}, {2, 3}, {3, 4}, {0, 5}, {5, 6}, {6, 7}, {7, 2}, {2, 8}, {8, 9}, {9, 10}};
        for (int pass = 0; pass < 3; pass++) {
            double r = pass == 0 ? 2.1 : pass == 1 ? 1.2 : 0.5;
            int col = pass == 0 ? 0x2A1A0E : pass == 1 ? 0x5CCFE0 : 0xEFFCFF;
            for (int[] l : lines) {
                double x0 = rx(p[l[0]][0]), y0 = ry(p[l[0]][1]), x1 = rx(p[l[1]][0]), y1 = ry(p[l[1]][1]);
                for (double s = 0; s <= 1; s += 0.02) disc(x0 + (x1 - x0) * s, y0 + (y1 - y0) * s, r, col);
            }
        }
        // Scale up without smoothing.
        int size = a.length > 1 ? Integer.parseInt(a[1]) : 512, k = size / N;
        BufferedImage img = new BufferedImage(N * k, N * k, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < N * k; y++) for (int x = 0; x < N * k; x++) img.setRGB(x, y, px[(y / k) * N + x / k]);
        ImageIO.write(img, "png", new File(a[0]));
    }

    static double rx(double r) { return 13.4 + r * 1.95; }

    static double ry(double u) { return 15.7 - u * 1.45; }

    /** Inside the rounded tile, shrunk by {@code inset} pixels. */
    static boolean inTile(int x, int y, int inset) {
        int lo = inset, hi = N - 1 - inset, rad = 5 - inset;
        if (x < lo || y < lo || x > hi || y > hi) return false;
        int cx = Math.max(lo + rad, Math.min(hi - rad, x)), cy = Math.max(lo + rad, Math.min(hi - rad, y));
        return (x - cx) * (x - cx) + (y - cy) * (y - cy) <= rad * rad + rad;
    }

    /** A streak through the control points (Catmull-Rom), the head brightest; with a curl, a small loop at the head. */
    static void streak(double[][] c, boolean curl) {
        java.util.List<double[]> pts = new java.util.ArrayList<>();
        for (int i = 0; i < c.length - 1; i++) {
            double[] p0 = c[Math.max(0, i - 1)], p1 = c[i], p2 = c[i + 1], p3 = c[Math.min(c.length - 1, i + 2)];
            for (double t = 0; t < 1; t += 0.05) {
                double t2 = t * t, t3 = t2 * t;
                pts.add(new double[]{
                        0.5 * (2 * p1[0] + (-p0[0] + p2[0]) * t + (2 * p0[0] - 5 * p1[0] + 4 * p2[0] - p3[0]) * t2 + (-p0[0] + 3 * p1[0] - 3 * p2[0] + p3[0]) * t3),
                        0.5 * (2 * p1[1] + (-p0[1] + p2[1]) * t + (2 * p0[1] - 5 * p1[1] + 4 * p2[1] - p3[1]) * t2 + (-p0[1] + 3 * p1[1] - 3 * p2[1] + p3[1]) * t3)});
            }
        }
        if (curl) { // a little loop, like the mod's wind spirals
            double[] h = c[c.length - 1], b = c[c.length - 2];
            double ang = Math.atan2(h[1] - b[1], h[0] - b[0]), side = ang + Math.PI / 2;
            double R = 2.7, ccx = h[0] + Math.cos(side) * R, ccy = h[1] + Math.sin(side) * R;
            for (double t = 0; t < 1.75 * Math.PI; t += 0.1)
                pts.add(new double[]{ccx + Math.cos(side + Math.PI + t) * R * (1 - t / 9), ccy + Math.sin(side + Math.PI + t) * R * (1 - t / 9)});
        }
        for (int i = 0; i < pts.size(); i++) {
            double f = i / (double) (pts.size() - 1);
            int x = (int) Math.round(pts.get(i)[0]), y = (int) Math.round(pts.get(i)[1]);
            if (f < 0.3 && ((x + y) & 1) == 1) continue; // the tail breaks into dots
            int ink = f > 0.7 ? 0x1E4E63 : 0x2E6F86; // dark teal ink, darkest at the head
            blend(x, y, ink, 0.5 + 0.5 * f);
        }
    }

    static void dot(double x, double y, int c) { blend((int) x, (int) y, c, 0.9); }

    static void disc(double x, double y, double r, int c) {
        for (int j = (int) (y - r - 1); j <= y + r + 1; j++) for (int i = (int) (x - r - 1); i <= x + r + 1; i++)
            if ((i - x) * (i - x) + (j - y) * (j - y) <= r * r) blend(i, j, c, 1);
    }

    static void blend(int x, int y, int c, double a) {
        if (x < 0 || y < 0 || x >= N || y >= N || (px[y * N + x] >>> 24) == 0) return;
        px[y * N + x] = 0xFF000000 | lerp(px[y * N + x] & 0xFFFFFF, c, a);
    }

    static int lerp(int a, int b, double t) {
        int r = (int) ((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t), g = (int) ((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t), bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | bl;
    }
}
