import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Map;

/**
 * "GUIDING WIND" in pixel letters, in the icon's style: ink outline, cyan body, white top edge, soft shadow.
 * Usage: java tools/TitleOverlay.java <out-overlay.png> <width> <height> [background.jpg <out-preview.png>]
 * The overlay is transparent (for a video editor); with a background, a preview with the title on it is written too.
 */
public class TitleOverlay {
    static final Map<Character, String[]> FONT = Map.of(
            'G', new String[]{".###.", "#...#", "#....", "#.###", "#...#", "#...#", ".###."},
            'U', new String[]{"#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."},
            'I', new String[]{"###", ".#.", ".#.", ".#.", ".#.", ".#.", "###"},
            'D', new String[]{"####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####."},
            'N', new String[]{"#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#", "#...#"},
            'W', new String[]{"#...#", "#...#", "#...#", "#.#.#", "#.#.#", "##.##", "#...#"});

    public static void main(String[] a) throws Exception {
        int W = Integer.parseInt(a[1]), H = Integer.parseInt(a[2]);
        String text = "GUIDING WIND";
        // Lay the letters on a cell grid (1 cell = 1 font pixel), with a margin for outline and shadow.
        int cols = 2, rows = 7 + 4;
        for (char ch : text.toCharArray()) cols += ch == ' ' ? 4 : FONT.get(ch)[0].length() + 3;
        cols += 2;
        boolean[][] on = new boolean[rows][cols];
        int x0 = 2;
        for (char ch : text.toCharArray()) {
            if (ch == ' ') { x0 += 4; continue; }
            String[] g = FONT.get(ch);
            for (int r = 0; r < 7; r++) for (int c = 0; c < g[r].length(); c++) if (g[r].charAt(c) == '#') on[r + 2][x0 + c] = true;
            x0 += g[0].length() + 3;
        }
        int[][] cell = new int[rows][cols]; // ARGB per cell
        for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) {
            if (on[r][c]) {
                boolean top = r == 0 || !on[r - 1][c];
                boolean bottom = r == rows - 1 || !on[r + 1][c];
                cell[r][c] = 0xFF000000 | (top ? 0xEFFCFF : bottom ? 0x3FB3C8 : 0x5CCFE0); // white top edge, deeper bottom
            } else if (near(on, r, c, 0, 0)) {
                cell[r][c] = 0xFF2A1A0E; // ink outline
            } else if (near(on, r - 1, c - 1, 0, 0)) {
                cell[r][c] = 0x88000000; // soft shadow, down-right
            }
        }
        int s = Math.max(2, (int) (W * 0.55 / cols)); // the title takes about half the width
        int ox = (W - cols * s) / 2, oy = (int) (H * 0.09);
        BufferedImage overlay = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
        for (int r = 0; r < rows; r++) for (int c = 0; c < cols; c++) {
            if (cell[r][c] == 0) continue;
            for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) overlay.setRGB(ox + c * s + x, oy + r * s + y, cell[r][c]);
        }
        ImageIO.write(overlay, "png", new File(a[0]));
        if (a.length > 4) {
            BufferedImage bg = ImageIO.read(new File(a[3]));
            BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
            var g = out.createGraphics();
            g.drawImage(bg, 0, 0, W, H, null);
            g.drawImage(overlay, 0, 0, null);
            g.dispose();
            ImageIO.write(out, "png", new File(a[4]));
        }
    }

    /** A cell next to a letter pixel (8 neighbours): it gets the outline. */
    static boolean near(boolean[][] on, int r, int c, int dr, int dc) {
        for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) {
            int rr = r + y + dr, cc = c + x + dc;
            if (rr >= 0 && cc >= 0 && rr < on.length && cc < on[0].length && on[rr][cc]) return true;
        }
        return false;
    }
}
