import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;

/**
 * Placeholder pixel art for Guiding Wind (our own, MIT), until real art comes:
 *  - item/guiding_compass_00..31.png : brass disc, glowing Raidō rune (ᚱ), needle (00 = down, 16 = up, clockwise)
 *  - gui/grimoire.png                : old grimoire, worn leather, stained and torn pages, ruled margins
 *  - gui/grimoire_figures.png        : one pale ink drawing per chapter, and the frame of the view
 * Run: java tools/GrimoireArt.java <assets/guidingwind/textures> [compass] ("compass" also draws the old compass again; the one in use was retouched since)
 */
public class GrimoireArt {
    /** Raidō, 5 x 7. */
    static final String[] RUNE = {
            "XXX..",
            "X..X.",
            "X..X.",
            "XXX..",
            "X.X..",
            "X..X.",
            "X...X"};

    public static void main(String[] a) throws Exception {
        File root = new File(a[0]);
        new File(root, "item").mkdirs();
        new File(root, "gui").mkdirs();
        if (a.length > 1 && a[1].equals("compass")) for (int k = 0; k < 32; k++) ImageIO.write(compass(k), "png", new File(root, "item/guiding_compass_" + String.format("%02d", k) + ".png"));
        ImageIO.write(grimoire(), "png", new File(root, "gui/grimoire.png"));
        ImageIO.write(leather(), "png", new File(root, "gui/leather.png"));
        NETHER = true;
        new File(root, "gui/dimension/minecraft").mkdirs();
        ImageIO.write(grimoire(), "png", new File(root, "gui/dimension/minecraft/the_nether.png"));
        SPARKS = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        ImageIO.write(grimoire(), "png", new File(root, "gui/grimoire_away.png"));
        ImageIO.write(SPARKS, "png", new File(root, "gui/grimoire_sparks.png"));
        SPARKS = null;
        NETHER = false;
        ImageIO.write(bookmark(false), "png", new File(root, "item/bookmark.png"));
        ImageIO.write(bookmark(true), "png", new File(root, "item/bookmark_seam.png"));
        ImageIO.write(figures(), "png", new File(root, "gui/grimoire_figures.png"));
    }

    // ------------------------------------------------------------------ compass

    static BufferedImage compass(int k) {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        double c = 7.5;
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            double d = Math.hypot(x - c, y - c);
            if (d > 7.6) continue;
            int col;
            if (d > 6.4) col = (x + y < 13) ? 0xFFC9A24A : 0xFF6B4A1E;          // brass rim, lit top-left
            else if (d > 5.6) col = 0xFF3A2A14;                                  // inner rim shadow
            else col = ((x * 7 + y * 13) % 5 == 0) ? 0xFF323846 : 0xFF2B2F3A;   // dark slate face
            img.setRGB(x, y, col);
        }
        img.setRGB(1, 7, 0); img.setRGB(14, 8, 0); // keep the round silhouette crisp
        // Raidō rune, glowing cyan, centred.
        for (int ry = 0; ry < 7; ry++) for (int rx = 0; rx < 5; rx++) {
            if (RUNE[ry].charAt(rx) == 'X') img.setRGB(6 + rx, 4 + ry, 0xFF5FD3E6);
        }
        // Needle: red toward the target, pale tail.
        double th = Math.toRadians((k - 16) * 11.25);
        double dx = Math.sin(th), dy = -Math.cos(th);
        for (double t = 0.5; t <= 5.0; t += 0.25) plot(img, c + dx * t, c + dy * t, 0xFFE02828);
        for (double t = 0.5; t <= 2.0; t += 0.25) plot(img, c - dx * t, c - dy * t, 0xFFE8E0D0);
        img.setRGB(7, 7, 0xFF1A1A1A); img.setRGB(8, 8, 0xFF1A1A1A);
        return img;
    }

    static void plot(BufferedImage img, double x, double y, int col) {
        int ix = (int) Math.round(x), iy = (int) Math.round(y);
        if (ix >= 0 && iy >= 0 && ix < img.getWidth() && iy < img.getHeight()) img.setRGB(ix, iy, col);
    }

    // ------------------------------------------------------------------ grimoire

    static final int W = 320, H = 200;

    /** The cover's leather, dark and even enough to be written on; it repeats without a seam (mirrored). */
    static BufferedImage leather() {
        BufferedImage img = new BufferedImage(128, 128, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 128; y++) for (int x = 0; x < 128; x++) {
            int u = Math.min(x, 127 - x), v = Math.min(y, 127 - y);
            double w = step(0.86 + (cloud(u, v, 26, 1) - 0.5) * 0.28 + (cloud(u, v, 6, 2) - 0.5) * 0.18 + (dot(x, y, 3) - 0.5) * 0.08, 0.06);
            img.setRGB(x, y, rgb(0x38 * w, 0x20 * w, 0x18 * w));
        }
        return img;
    }

    /** The pages of the Nether: blackstone and gold outside, singed paper with embers at its edges. */
    static boolean NETHER;
    /** The book of any other dimension: ordinary paper, and its embers apart, in grey, for the game to tint. */
    static BufferedImage SPARKS;

    /** The item: a ribbon of grey leather (dyed in game), and its seam and cord. */
    static BufferedImage bookmark(boolean seam) {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int y = 3; y < 15; y++) for (int x = 5; x < 11; x++) {
            if (y == 14 && (x == 7 || x == 8) || y == 13 && false) continue; // the cut tail
            boolean side = x == 5 || x == 10 || y == 3 || y == 14 || y == 13 && (x == 7 || x == 8);
            if (!seam) img.setRGB(x, y, side ? 0xFF4A4A4A : x == 6 ? 0xFFE8E8E8 : x == 9 ? 0xFF9A9A9A : dot(x, y, 5) > 0.7 ? 0xFFB0B0B0 : 0xFFC8C8C8);
            else if (!side && (y == 5 || y == 11) && x % 2 == 0) img.setRGB(x, y, 0xFFE8D6A8);
        }
        if (seam) for (int[] c : new int[][]{{7, 2}, {8, 2}, {9, 1}, {10, 1}, {11, 2}, {12, 3}}) img.setRGB(c[0], c[1], 0xFFC9A24A);
        return img;
    }

    static BufferedImage grimoire() {
        BufferedImage img = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        // Worn leather: broad light and dark patches, a fine grain, rubbed edges, scratches and cracks, in flat shades.
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int edge = Math.min(Math.min(x, W - 1 - x), Math.min(y, H - 1 - y));
            double worn = cloud(x, y, 22, 1) * 0.5 + cloud(x, y, 7, 2) * 0.3 + cloud(x, y, 2, 3) * 0.2;
            double shade = step(0.72 + worn * 0.6 - Math.max(0, 3 - edge) * 0.12, 0.09);
            boolean rubbed = worn > 0.64;
            img.setRGB(x, y, NETHER ? rgb((rubbed ? 0x4C : 0x32) * shade, (rubbed ? 0x40 : 0x28) * shade, (rubbed ? 0x48 : 0x30) * shade)
                    : rgb((rubbed ? 0x62 : 0x4A) * shade, (rubbed ? 0x3C : 0x26) * shade, (rubbed ? 0x28 : 0x1A) * shade));
        }
        Random r = new Random(7);
        for (int i = 0; i < 26; i++) { // scratches, light beside dark
            int x = r.nextInt(W - 12), y = r.nextInt(2) == 0 ? 5 + r.nextInt(6) : H - 11 + r.nextInt(6), l = 3 + r.nextInt(8);
            for (int k = 0; k < l; k++) { mul(img, x + k, y + k / 4, 1.35); mul(img, x + k, y + k / 4 + 1, 0.7); }
        }
        rect(img, 0, 0, W, H, 0xFF1C0C06);
        // Gilded trim, rubbed away in places.
        for (int k = 3; k <= 4; k++) for (int t = 0; t < 2 * (W + H); t++) {
            int x = t < W ? t : t < 2 * W ? t - W : t < 2 * W + H ? k : W - 1 - k, y = t < W ? k : t < 2 * W ? H - 1 - k : t < 2 * W + H ? t - 2 * W : t - 2 * W - H;
            if (x < k || y < k || x > W - 1 - k || y > H - 1 - k) continue;
            double w = cloud(x, y, 9, 11) * 0.6 + cloud(x, y, 2, 12) * 0.4;
            if (w < 0.58) img.setRGB(x, y, k == 3 ? 0xFF7C6030 : w < 0.4 ? 0xFFB08A44 : 0xFF957238);
        }
        // Brass corner plates, tarnished.
        for (int[] cxy : new int[][]{{0, 0}, {W - 14, 0}, {0, H - 14}, {W - 14, H - 14}}) {
            for (int y = 0; y < 14; y++) for (int x = 0; x < 14; x++) {
                boolean tl = cxy[0] == 0, top = cxy[1] == 0;
                int lx = tl ? x : 13 - x, ly = top ? y : 13 - y;
                if (lx + ly > 14) continue;
                double w = cloud(cxy[0] + x, cxy[1] + y, 4, 21);
                int col = lx == 0 || ly == 0 || lx + ly > 12 ? 0xFF4E3614 : lx == 4 && ly == 4 ? 0xFF3A2810 : lx == 3 && ly == 3 ? 0xFFD8B466 : w > 0.62 ? 0xFF6E5A34 : w > 0.4 ? 0xFF94703A : 0xFFB08A48;
                img.setRGB(cxy[0] + x, cxy[1] + y, col);
            }
        }
        // The thick block of old pages, seen past the torn edges of the open ones.
        for (int side = 0; side < 2; side++) for (int y = 11; y < 193; y++) for (int x = 0; x < 151; x++) {
            int px = side == 0 ? 11 + x : W - 12 - x, depth = Math.min(x, Math.min(y - 11, 192 - y));
            if (depth < (cloud(px, y, 3, 31) > 0.6 ? 1 : 0)) continue;
            double k = 0.62 + (depth % 2) * 0.12 + cloud(px, y, 5, 32) * 0.16;
            if (NETHER) k *= 0.45;
            img.setRGB(px, y, rgb(0xC9 * k, 0xB0 * k, 0x82 * k));
        }
        page(img, 14, 12, 144, 177, false);
        page(img, 162, 12, 144, 177, true);
        for (int y = 10; y < H - 10; y++) for (int x = 156; x < 164; x++) { // spine gutter
            int d = Math.abs(x - 159);
            img.setRGB(x, y, rgb(0x3A - d * 4, 0x22 - d * 2, 0x14));
        }
        for (int y = 24; y < H - 20; y += 22) for (int k = 0; k < 5; k++) { img.setRGB(159, y + k, 0xFF8C7A56); img.setRGB(160, y + k, 0xFF5E5038); } // the binding's thread
        return img;
    }

    /** A leaf: tea stains with dark rims, browned and torn edges, fine ruled margins. */
    static void page(BufferedImage img, int px, int py, int pw, int ph, boolean right) {
        int seed = right ? 70 : 50;
        Random r = new Random(seed);
        int[][] rings = new int[5][];
        for (int i = 0; i < rings.length; i++) { // most stains sit near the edges, away from the writing
            boolean side = i % 2 == 0;
            rings[i] = new int[]{side ? (r.nextBoolean() ? r.nextInt(20) : pw - r.nextInt(20)) : r.nextInt(pw), side ? r.nextInt(ph) : (r.nextBoolean() ? r.nextInt(18) : ph - r.nextInt(18)), 14 + r.nextInt(20)};
        }
        for (int y = 0; y < ph; y++) for (int x = 0; x < pw; x++) {
            int out = right ? pw - 1 - x : x, in = right ? x : pw - 1 - x;
            double jag = 2.4 * cloud(px + out * 0, y, 6, seed + 1) + 1.6 * cloud(0, y, 2, seed + 2) - 1.2, jagT = 2.2 * cloud(x, 5, 6, seed + 3) + 1.4 * cloud(x, 9, 2, seed + 4) - 1.2, jagB = 2.4 * cloud(x, 50, 5, seed + 5) + 1.4 * cloud(x, 59, 2, seed + 6) - 1.2;
            int edge = (int) Math.min(out - jag, Math.min(y - jagT, ph - 1 - y - jagB));
            if (out + y < 5 || out + ph - 1 - y < 6) edge = -1; // worn corners
            if (edge < 0) { if (edge == -1 && out < 8) mul(img, px + x, py + y, 0.72); continue; } // the shadow of the leaf on the pages under it
            double k = 1.0 - (cloud(px + x, y, 34, seed + 7) - 0.5) * 0.16 - (cloud(px + x, y, 9, seed + 8) - 0.5) * 0.10 - (cloud(px + x, y, 2, seed + 9) - 0.5) * 0.05;
            k -= edge == 0 ? 0.42 : edge < 3 ? 0.20 : edge < 7 ? 0.10 : edge < 12 ? 0.04 : 0;
            k -= Math.max(0, 14 - in) * 0.016;
            double red = 0;
            for (int[] s : rings) {
                double d = Math.hypot(x - s[0], y - s[1]) + (cloud(x, y, 6, seed + 10) - 0.5) * 12;
                if (d < s[2]) { k -= 0.045; red += 0.02; }
                if (Math.abs(d - s[2]) < 1) k -= 0.09; // the rim where the tea dried
            }
            if (dot(x, y, seed + 12) < 0.003) k -= 0.2; // foxing
            k = step(k, 0.035);
            if (NETHER) { // singed: the edges are charred, with embers still alive in them
                double burn = edge + (cloud(x, y, 4, seed + 13) - 0.5) * 4;
                if (SPARKS != null) {
                    double spark = dot(x, y, seed + 14);
                    if (burn < 2.6) SPARKS.setRGB(px + x, py + y, burn >= 1.6 ? 0x38909090 : spark > 0.9 ? 0xFFFFFFFF : spark > 0.78 ? 0xFF909090 : 0xFF2C2C2C);
                    k -= burn < 2.6 ? 0.3 : burn < 5 ? 0.12 : 0;
                    img.setRGB(px + x, py + y, burn < 1.6 ? 0xFF1C1618 : rgb(0xD6 * (k + red * 0.5), 0xC2 * k, 0x9E * k * (0.9 + 0.1 * k)));
                    continue;
                }
                if (burn < 1.6) { img.setRGB(px + x, py + y, dot(x, y, seed + 14) > 0.9 ? 0xFFFF8A2E : dot(x, y, seed + 14) > 0.78 ? 0xFFB8401C : 0xFF2A1512); continue; }
                k -= burn < 2.6 ? 0.3 : burn < 5 ? 0.12 : 0;
                img.setRGB(px + x, py + y, rgb(0xD4 * (k + red), 0xB0 * k, 0x90 * k * (0.9 + 0.1 * k)));
                continue;
            }
            img.setRGB(px + x, py + y, rgb(0xD9 * (k + red), 0xC4 * k, 0x9A * k * (0.9 + 0.1 * k)));
        }
        // Ruled margins, crossing past each other as a scribe draws them: brown, and one red.
        int x0 = right ? 4 : 2, x1 = right ? pw - 6 : pw - 5, y0 = right ? 4 : 5, y1 = ph - 6;
        for (int x = 3; x < pw - 3; x++) { rule(img, px + x, py + y0, false, seed); if (!right) rule(img, px + x, py + y0 + 2, true, seed); rule(img, px + x, py + y1, false, seed); }
        for (int y = 3; y < ph - 3; y++) { rule(img, px + (right ? x1 : x0), py + y, false, seed); if (right) rule(img, px + x1 + 2, py + y, true, seed); }
    }

    /** One pixel of a fine pale line; the nib runs dry here and there. */
    static void rule(BufferedImage img, int x, int y, boolean red, int seed) {
        if (cloud(x, y, 4, seed + 20) > 0.72) return;
        int c = img.getRGB(x, y);
        double a = 0.34;
        int ir = red ? 0x9A : 0x5A, ig = red ? 0x2A : 0x3A, ib = red ? 0x20 : 0x20;
        img.setRGB(x, y, rgb((c >> 16 & 255) * (1 - a) + ir * a, (c >> 8 & 255) * (1 - a) + ig * a, (c & 255) * (1 - a) + ib * a));
    }

    static double step(double v, double by) {
        return Math.round(v / by) * by;
    }

    /** Smooth noise, 0 to 1. */
    static double cloud(double x, double y, double size, int seed) {
        double u = x / size, v = y / size;
        int i = (int) Math.floor(u), j = (int) Math.floor(v);
        u -= i; v -= j; u = u * u * (3 - 2 * u); v = v * v * (3 - 2 * v);
        return (dot(i, j, seed) * (1 - u) + dot(i + 1, j, seed) * u) * (1 - v) + (dot(i, j + 1, seed) * (1 - u) + dot(i + 1, j + 1, seed) * u) * v;
    }

    static double dot(int i, int j, int seed) {
        long h = i * 374761393L + j * 668265263L + seed * 2147483647L * 31;
        h = (h ^ h >>> 13) * 1274126177L;
        return ((h ^ h >>> 16) & 0xFFFF) / 65535.0;
    }

    static void mul(BufferedImage img, int x, int y, double f) {
        if (x >= 0 && y >= 0 && x < W && y < H) darken(img, x, y, f);
    }

    // ------------------------------------------------------------------ figures: one pale drawing per chapter

    /** 4 x 4 cells of 128: the figures in the order of the chapters, then the wind's whorl, then the frame of the view. */
    static BufferedImage figures() {
        BufferedImage img = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < 13; i++) new Pen(img, i % 4 * 128, i / 4 * 128, i).draw();
        return img;
    }

    /** Draws in one cell with a nib: brown black or red, three strengths, a few dry gaps. */
    static final class Pen {
        static final int B = 0x3A2212, R = 0x8E2018;
        final BufferedImage img; final int ox, oy, what;
        int ink = B, a = 150;
        Pen(BufferedImage img, int ox, int oy, int what) { this.img = img; this.ox = ox; this.oy = oy; this.what = what; }
        Pen with(int ink, int a) { this.ink = ink; this.a = a; return this; }

        void dot(double x, double y) {
            int ix = (int) Math.round(x), iy = (int) Math.round(y);
            if (ix < 0 || iy < 0 || ix > 127 || iy > 127 || cloud(ix, iy, 3, 90 + what) > 0.86) return;
            img.setRGB(ox + ix, oy + iy, a << 24 | ink);
        }
        void line(double x0, double y0, double x1, double y1) {
            int n = (int) Math.ceil(Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
            for (int i = 0; i <= n; i++) dot(x0 + (x1 - x0) * i / Math.max(1, n), y0 + (y1 - y0) * i / Math.max(1, n));
        }
        void arc(double cx, double cy, double r, double from, double to) { for (double t = from; t <= to; t += 0.5 / r) dot(cx + Math.cos(t) * r, cy + Math.sin(t) * r); }
        void circle(double cx, double cy, double r) { arc(cx, cy, r, 0, Math.PI * 2); }
        void poly(double... p) { for (int i = 0; i + 3 < p.length; i += 2) line(p[i], p[i + 1], p[i + 2], p[i + 3]); }
        void disc(double cx, double cy, double r) { for (int y = (int) -r; y <= r; y++) for (int x = (int) -r; x <= r; x++) if (x * x + y * y <= r * r + 0.5) dot(cx + x, cy + y); }
        double px(double cx, double r, double t) { return cx + Math.sin(t) * r; }
        double py(double cy, double r, double t) { return cy - Math.cos(t) * r; }

        /** Invented signs, all from the same few strokes: gusts, forks, hooks and points. */
        void sign(double cx, double cy, int k) {
            int x = (int) Math.round(cx), y = (int) Math.round(cy);
            switch (Math.floorMod(k, 8)) {
                case 0 -> { line(x, y - 2, x, y + 2); dot(x + 1, y - 2); dot(x + 2, y - 1); }
                case 1 -> { line(x - 2, y, x + 2, y); dot(x, y - 2); dot(x, y + 2); }
                case 2 -> { line(x - 2, y + 2, x, y - 2); line(x, y - 2, x + 2, y + 2); dot(x, y + 1); }
                case 3 -> { line(x - 2, y - 1, x + 1, y - 1); dot(x + 2, y); line(x - 2, y + 2, x + 1, y + 2); }
                case 4 -> { line(x, y - 2, x, y + 2); line(x - 2, y - 2, x, y); line(x + 2, y - 2, x, y); }
                case 5 -> { dot(x - 1, y - 1); dot(x + 1, y - 1); dot(x, y + 1); }
                case 6 -> { line(x - 1, y - 2, x - 1, y + 2); line(x + 1, y - 2, x + 1, y); }
                default -> { line(x - 2, y, x, y - 2); line(x, y - 2, x + 2, y); line(x, y, x, y + 2); }
            }
        }
        void ring(double r0, double r1, int signs, int from) {
            circle(64, 64, r0); circle(64, 64, r1);
            for (int i = 0; i < signs; i++) sign(px(64, (r0 + r1) / 2, i * Math.PI * 2 / signs), py(64, (r0 + r1) / 2, i * Math.PI * 2 / signs), i * 5 + from);
        }
        void star(double r, int n, int skip) { for (int i = 0; i < n; i++) line(px(64, r, i * Math.PI * 2 / n), py(64, r, i * Math.PI * 2 / n), px(64, r, (i + skip) * Math.PI * 2 / n), py(64, r, (i + skip) * Math.PI * 2 / n)); }
        void paw(double x, double y, double s, double t) {
            double[][] toes = {{-1.5, -0.6}, {-0.55, -1.6}, {0.55, -1.6}, {1.5, -0.6}};
            for (double[] o : toes) disc(x + (o[0] * Math.cos(t) - o[1] * Math.sin(t)) * s, y + (o[0] * Math.sin(t) + o[1] * Math.cos(t)) * s, s * 0.42);
            disc(x - Math.sin(t) * s * -0.0, y + 0.3 * s * Math.cos(t), s * 0.85);
        }
        void branch(double x, double y, double t, double l, int n, boolean root) {
            double ex = x + Math.sin(t) * l, ey = y - Math.cos(t) * l;
            line(x, y, ex, ey);
            if (n == 0) { if (!root) leaf(ex, ey, t); return; }
            branch(ex, ey, t - 0.42 - 0.06 * n, l * 0.74, n - 1, root);
            branch(ex, ey, t + 0.36 + 0.05 * n, l * 0.78, n - 1, root);
            if (!root && n < 4) leaf(x + Math.sin(t) * l * 0.5, y - Math.cos(t) * l * 0.5, t + (n % 2 == 0 ? 1.1 : -1.1));
        }
        void leaf(double x, double y, double t) {
            for (int s = -1; s <= 1; s += 2) for (double u = 0; u <= 1; u += 0.12) { double w = Math.sin(u * Math.PI) * 2.2 * s; dot(x + Math.sin(t) * u * 7 + Math.cos(t) * w, y - Math.cos(t) * u * 7 + Math.sin(t) * w); }
        }

        void draw() {
            double q = Math.PI / 4;
            switch (what) {
                case 0 -> { // structures: the builder's wheel, a tower at its heart
                    with(R, 120).star(39, 12, 5);
                    with(B, 130).circle(64, 64, 40); circle(64, 64, 43);
                    for (int i = 0; i < 12; i++) { double t = i * Math.PI / 6, x = px(64, 50, t), y = py(64, 50, t); with(B, 120).circle(x, y, 6.5); with(i % 3 == 0 ? R : B, 150).sign(x, y, i * 3); }
                    with(B, 170).poly(57, 76, 57, 56, 54, 56, 54, 50, 57, 50, 57, 53, 60, 53, 60, 50, 63, 50, 63, 53, 66, 53, 66, 50, 69, 50, 69, 53, 71, 53, 71, 50, 74, 50, 74, 56, 71, 56, 71, 76, 57, 76); arc(64, 72, 3, Math.PI, Math.PI * 2); line(61, 72, 61, 76); line(67, 72, 67, 76);
                }
                case 1 -> { // biomes: a plant with its roots, as a herbalist draws it
                    with(B, 150); for (int k = 0; k < 2; k++) branch(64 + k, 80, 0.04, 17, 4, false);
                    with(B, 130); branch(64, 80, Math.PI - 0.5, 8, 3, true); branch(65, 80, Math.PI + 0.45, 9, 3, true);
                    with(B, 100).line(26, 82, 56, 81); line(73, 81, 102, 82); for (int i = 0; i < 9; i++) { line(28 + i * 3, 83, 26 + i * 3, 85); line(76 + i * 3, 83, 74 + i * 3, 85); }
                    with(R, 130).sign(30, 30, 4); sign(98, 34, 7); line(92, 44, 80, 50); line(36, 42, 46, 52);
                }
                case 2 -> { // groups: circles that share one another
                    for (int i = 0; i < 6; i++) with(i % 2 == 0 ? B : R, 125).circle(px(64, 20, i * Math.PI / 3), py(64, 20, i * Math.PI / 3), 20);
                    with(B, 140).circle(64, 64, 20); with(B, 130).ring(44, 53, 18, 2);
                }
                case 3 -> { // missions: the seal of a task, and the way to its cross
                    with(B, 130).ring(44, 53, 16, 0); for (int i = 0; i < 8; i++) { double t = i * q; line(px(64, 53, t), py(64, 53, t), px(64, 58, t), py(64, 58, t)); }
                    with(B, 160); for (double u = 0; u < 1; u += 0.045) { double x = 34 + u * 52, y = 88 - u * 44 + Math.sin(u * 9) * 9; dot(x, y); dot(x + 1, y); }
                    with(B, 150).circle(34, 88, 3); with(R, 190); for (int k = 0; k < 2; k++) { line(83 + k, 38, 91 + k, 46); line(91 + k, 38, 83 + k, 46); }
                    with(B, 110).poly(40, 60, 46, 50, 52, 60); poly(48, 60, 54, 53, 60, 60); arc(76, 78, 5, Math.PI, Math.PI * 2); arc(86, 78, 5, Math.PI, Math.PI * 2);
                }
                case 4 -> { // bestiary: tracks going round a large print
                    with(B, 120).circle(64, 64, 30); circle(64, 64, 54);
                    for (int i = 0; i < 9; i++) { double t = i * Math.PI * 2 / 9, rr = 42 + (i % 2 == 0 ? 4 : -4); with(i == 2 ? R : B, 130).paw(px(64, rr, t), py(64, rr, t), 3, t + Math.PI / 2); }
                    with(B, 150).paw(64, 67, 11, 0);
                }
                case 5 -> { // atlas: the rose of the winds
                    with(B, 120).ring(45, 54, 16, 1); circle(64, 64, 24);
                    for (int i = 0; i < 16; i++) { double t = i * Math.PI / 8, r = i % 4 == 0 ? 43 : i % 2 == 0 ? 32 : 24, w = i % 4 == 0 ? 0.36 : 0.3, b = i % 2 == 0 ? 11 : 24; if (i % 2 == 1) { with(B, 90).line(px(64, 24, t), py(64, 24, t), px(64, 43, t), py(64, 43, t)); continue; }
                        with(i == 0 ? R : B, 160); line(px(64, r, t), py(64, r, t), px(64, b, t - w), py(64, b, t - w)); line(px(64, r, t), py(64, r, t), px(64, b, t + w), py(64, b, t + w)); line(64, 64, px(64, r, t), py(64, r, t));
                        with(i == 0 ? R : B, 90); for (double u = 0.05; u < 1; u += 0.05) line(px(64, r * u, t), py(64, r * u, t), px(64, r * u, t) + (px(64, b, t + w) - 64) * (1 - u) * 0.9, py(64, r * u, t) + (py(64, b, t + w) - 64) * (1 - u) * 0.9); }
                }
                case 6 -> { // divination: the eye that sees souls
                    with(B, 120).ring(46, 54, 14, 3); with(R, 120); for (int i = 0; i < 24; i++) { double t = (i + 0.5) * Math.PI / 12; if (Math.abs(Math.sin(t)) > 0.8) continue; line(px(64, i % 2 == 0 ? 26 : 31, t), py(64, i % 2 == 0 ? 26 : 31, t), px(64, 41, t), py(64, 41, t)); }
                    with(B, 170); arc(64, 92, 40, -Math.PI * 0.75, -Math.PI * 0.25); arc(64, 36, 40, Math.PI * 0.25, Math.PI * 0.75); circle(64, 64, 10); circle(64, 64, 11); with(R, 190).disc(64, 64, 4);
                    with(B, 130); for (int i = -3; i <= 3; i++) line(64 + i * 8, 49 + Math.abs(i) * 1.6, 64 + i * 10, 43 + Math.abs(i) * 2);
                }
                case 7 -> { // caves: layers of rock round a hollow
                    for (int k = 0; k < 5; k++) { with(k == 4 ? R : B, 150 - k * 16); double r = 18 + k * 9; for (double t = 0; t < Math.PI * 2; t += 0.4 / r) { double w = r + 3.2 * Math.sin(t * 5 + k) + 2 * Math.sin(t * 9 - k * 2); dot(64 + Math.cos(t) * w, 64 + Math.sin(t) * w * 0.86); } }
                    with(B, 160); for (int i = -2; i <= 2; i++) { poly(62 + i * 7, 49 + Math.abs(i) * 2, 64 + i * 7, 60 - Math.abs(i) * 2, 66 + i * 7, 49 + Math.abs(i) * 2); }
                    with(B, 130); poly(56, 78, 58, 70, 60, 78); poly(67, 79, 70, 68, 73, 78);
                }
                case 8 -> { // astronomy: the paths of the sky, and one constellation
                    with(B, 110).circle(64, 64, 54); circle(64, 64, 40); circle(64, 64, 26); with(B, 90).line(8, 64, 120, 64); line(64, 8, 64, 120);
                    with(B, 130); for (int i = 0; i < 36; i++) { double t = i * Math.PI / 18; line(px(64, 54, t), py(64, 54, t), px(64, i % 3 == 0 ? 50 : 52, t), py(64, i % 3 == 0 ? 50 : 52, t)); }
                    double[] c = {34, 78, 46, 62, 60, 68, 70, 48, 88, 44, 84, 66, 70, 48}; with(R, 130).poly(c);
                    with(B, 190); for (int i = 0; i < 12; i += 2) { disc(c[i], c[i + 1], 1.2); line(c[i] - 3, c[i + 1], c[i] + 3, c[i + 1]); line(c[i], c[i + 1] - 3, c[i], c[i + 1] + 3); }
                    with(B, 130).circle(98, 86, 5); arc(95, 86, 5, -1.2, 1.2);
                }
                case 9 -> { // aircraft: the maker's plan, with its measures
                    with(B, 160); for (double t = 0; t < Math.PI * 2; t += 0.01) dot(62 + Math.cos(t) * 44, 50 + Math.sin(t) * 17);
                    with(B, 110); for (int i = -3; i <= 3; i++) { double w = 17 * Math.sqrt(1 - Math.pow(i * 11 / 44.0, 2)); for (double u = -1; u <= 1; u += 0.04) dot(62 + i * 11 + (1 - u * u) * i, 50 + u * w); }
                    with(B, 160).poly(100, 42, 114, 34, 114, 66, 100, 58); line(102, 50, 114, 50); poly(44, 78, 48, 86, 78, 86, 82, 78, 44, 78); line(46, 66, 46, 78); line(80, 66, 80, 78); line(58, 67, 58, 78); line(68, 67, 68, 78); line(82, 82, 88, 82); line(88, 76, 88, 88);
                    with(R, 150).line(18, 100, 106, 100); line(18, 97, 18, 103); line(106, 97, 106, 103); sign(62, 106, 6); line(10, 33, 10, 67); line(7, 33, 13, 33); line(7, 67, 13, 67); sign(62, 22, 3);
                }
                case 10 -> { // any other chapter: the wind itself
                    with(B, 120).ring(46, 54, 16, 4); with(B, 160);
                    for (int k = 0; k < 4; k++) { if (k == 3) with(R, 170); for (double u = 0; u < 1; u += 0.004) { double t = k * Math.PI / 2 + u * 4.2, r = 6 + u * 36; dot(64 + Math.cos(t) * r, 64 + Math.sin(t) * r); } }
                }
                case 12 -> { // the Nether: a portal, and the fire round it
                    with(B, 120).ring(46, 54, 16, 6); with(B, 180);
                    for (int k = 0; k < 2; k++) { int o = k * 5; poly(46 + o, 34 + o, 82 - o, 34 + o, 82 - o, 94 - o, 46 + o, 94 - o, 46 + o, 34 + o); }
                    for (int i = 0; i < 4; i++) { line(46, 46 + i * 12, 51, 46 + i * 12); line(77, 46 + i * 12, 82, 46 + i * 12); }
                    line(58, 34, 58, 39); line(70, 34, 70, 39); line(58, 89, 58, 94); line(70, 89, 70, 94);
                    with(R, 150); for (int k = 0; k < 2; k++) for (double u = 0; u < 1; u += 0.006) { double t = k * Math.PI + u * 7, r = 2 + u * 15; dot(64 + Math.cos(t) * r * 0.8, 64 + Math.sin(t) * r * 1.3); }
                    for (int i = 0; i < 8; i++) { double x = 32 + i * 9; if (x > 42 && x < 86) continue; line(x, 96, x + 2, 84); line(x + 2, 84, x + 4, 90); line(x + 4, 90, x + 6, 80); line(x + 6, 80, x + 8, 96); }
                }
                default -> { // the frame of the view, 128 x 117: two lines drawn by hand, knots at the corners
                    with(B, 190); int w = 127, h = 116;
                    for (int[] e : new int[][]{{0, 0, w, 0}, {0, h, w, h}, {0, 0, 0, h}, {w, 0, w, h}}) line(e[0], e[1], e[2], e[3]);
                    with(B, 110); line(6, 3, w - 6, 3); line(6, h - 3, w - 6, h - 3); line(3, 6, 3, h - 6); line(w - 3, 6, w - 3, h - 6);
                    for (int c = 0; c < 4; c++) { int cx = c % 2 == 0 ? 3 : w - 3, cy = c < 2 ? 3 : h - 3, sx = c % 2 == 0 ? 1 : -1, sy = c < 2 ? 1 : -1;
                        with(R, 190).poly(cx, cy - 2, cx + 2, cy, cx, cy + 2, cx - 2, cy, cx, cy - 2); with(B, 130); line(cx + 3 * sx, cy + 3 * sy, cx + 6 * sx, cy + 3 * sy); line(cx + 3 * sx, cy + 3 * sy, cx + 3 * sx, cy + 6 * sy); }
                }
            }
        }
    }

    static void darken(BufferedImage img, int x, int y, double f) {
        int c = img.getRGB(x, y);
        img.setRGB(x, y, rgb(((c >> 16) & 255) * f, ((c >> 8) & 255) * f, (c & 255) * f));
    }

    static void fill(BufferedImage img, int x, int y, int w, int h, int col) {
        for (int j = y; j < y + h; j++) for (int i = x; i < x + w; i++) img.setRGB(i, j, col);
    }

    static void rect(BufferedImage img, int x, int y, int w, int h, int col) {
        for (int i = x; i < x + w; i++) { img.setRGB(i, y, col); img.setRGB(i, y + h - 1, col); }
        for (int j = y; j < y + h; j++) { img.setRGB(x, j, col); img.setRGB(x + w - 1, j, col); }
    }

    static int rgb(double r, double g, double b) {
        return 0xFF000000 | (clamp(r) << 16) | (clamp(g) << 8) | clamp(b);
    }

    static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }
}
