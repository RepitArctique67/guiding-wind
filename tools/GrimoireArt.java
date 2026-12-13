import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;

/**
 * Placeholder pixel art for Guiding Wind (our own, MIT), until real art comes:
 *  - item/guiding_compass_00..31.png : brass disc, glowing Raidō rune (ᚱ), needle (00 = down, 16 = up, clockwise)
 *  - gui/grimoire.png                : old grimoire, worn leather, aged parchment pages, Raidō watermark
 * Run: java tools/GrimoireArt.java <assets/guidingwind/textures>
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
        for (int k = 0; k < 32; k++) ImageIO.write(compass(k), "png", new File(root, "item/guiding_compass_" + String.format("%02d", k) + ".png"));
        ImageIO.write(grimoire(), "png", new File(root, "gui/grimoire.png"));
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

    static BufferedImage grimoire() {
        BufferedImage img = new BufferedImage(512, 256, BufferedImage.TYPE_INT_ARGB);
        Random r = new Random(7);
        // Leather cover with grain and darker edges.
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int edge = Math.min(Math.min(x, W - 1 - x), Math.min(y, H - 1 - y));
            double shade = 1.0 - Math.max(0, 6 - edge) * 0.05 + (r.nextDouble() - 0.5) * 0.12;
            img.setRGB(x, y, rgb(0x4A * shade, 0x24 * shade, 0x18 * shade));
        }
        // Outline and gilded trim.
        rect(img, 0, 0, W, H, 0xFF1C0C06);
        rect(img, 3, 3, W - 6, H - 6, 0xFF8A6A2C);
        rect(img, 4, 4, W - 8, H - 8, 0xFFB8893A);
        // Brass corner plates.
        for (int[] cxy : new int[][]{{0, 0}, {W - 14, 0}, {0, H - 14}, {W - 14, H - 14}}) {
            for (int y = 0; y < 14; y++) for (int x = 0; x < 14; x++) {
                boolean tl = cxy[0] == 0, top = cxy[1] == 0;
                int lx = tl ? x : 13 - x, ly = top ? y : 13 - y;
                if (lx + ly > 14) continue;
                int col = (lx + ly > 12) ? 0xFF5A3C12 : ((lx + ly) % 6 == 0 ? 0xFFE0B860 : 0xFFB08236);
                img.setRGB(cxy[0] + x, cxy[1] + y, col);
            }
        }
        // Page stacks under the pages.
        for (int i = 0; i < 3; i++) {
            fill(img, 12 + i, 14 + i, 148, 178, 0xFFB9A57E);
            fill(img, 160 - i, 14 + i, 148, 178, 0xFFB9A57E);
        }
        page(img, r, 14, 12, 144, 176, true);
        page(img, 162, 12, 144, 176, r, false);
        // Spine gutter.
        for (int y = 10; y < H - 10; y++) for (int x = 156; x < 164; x++) {
            int d = Math.abs(x - 159);
            img.setRGB(x, y, rgb(0x3A - d * 4, 0x22 - d * 2, 0x14));
        }
        return img;
    }

    static void page(BufferedImage img, Random r, int px, int py, int pw, int ph, boolean rune) {
        page(img, px, py, pw, ph, r, rune);
    }

    static void page(BufferedImage img, int px, int py, int pw, int ph, Random r, boolean rune) {
        // Low-frequency stains.
        double[][] stain = new double[ph][pw];
        for (int s = 0; s < 7; s++) {
            int sx = r.nextInt(pw), sy = r.nextInt(ph), rad = 8 + r.nextInt(22);
            for (int y = 0; y < ph; y++) for (int x = 0; x < pw; x++) {
                double d = Math.hypot(x - sx, y - sy) / rad;
                if (d < 1) stain[y][x] += (1 - d) * 0.10;
            }
        }
        for (int y = 0; y < ph; y++) for (int x = 0; x < pw; x++) {
            int edge = Math.min(Math.min(x, pw - 1 - x), Math.min(y, ph - 1 - y));
            double age = Math.max(0, 5 - edge) * 0.045;          // yellowed, darker edges
            double gutter = rune ? Math.max(0, x - (pw - 12)) * 0.02 : Math.max(0, 12 - x) * 0.02;
            double n = (r.nextDouble() - 0.5) * 0.06;
            double k = 1.0 - age - gutter - stain[y][x] + n;
            img.setRGB(px + x, py + y, rgb(0xD9 * k, 0xC4 * k, 0x9A * k * (1 - age * 0.6)));
        }
        rect(img, px, py, pw, ph, 0xFF8C7450);
        if (rune) { // big faded Raidō watermark on the left page
            int s = 6, ox = px + pw / 2 - 15, oy = py + ph / 2 - 21 + 10;
            for (int ry = 0; ry < 7; ry++) for (int rx = 0; rx < 5; rx++) {
                if (RUNE[ry].charAt(rx) != 'X') continue;
                for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) darken(img, ox + rx * s + x, oy + ry * s + y, 0.88);
            }
        }
        // Ink corner flourishes.
        int ink = 0xFF6E4E2E;
        for (int i = 0; i < 9; i++) {
            img.setRGB(px + 4 + i, py + 4, ink); img.setRGB(px + 4, py + 4 + i, ink);
            img.setRGB(px + pw - 5 - i, py + ph - 5, ink); img.setRGB(px + pw - 5, py + ph - 5 - i, ink);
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
