package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.wind.TestSettings.*;
import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.RobustnessClientTests;
import com.repit.guidingwind.client.wind.PickWindScreen;
import com.repit.guidingwind.client.wind.TestSettings;
import com.repit.guidingwind.network.OpenCompassPayload;
import com.repit.guidingwind.target.CompassTarget;
import io.github.peterbax117.modtestharness.client.*;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Abilities;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * The pages of the book and the choice of a wind, in many situations: what they draw, what changes under the mouse, what
 * each click does. All of it is written to build/clienttest/drawings.txt: compare the file before and after a change that
 * should change nothing.
 */
@ClientTestHolder
public final class DrawingClientTests {
    /** The mouse goes over the page in steps of this many pixels. */
    private static final int STEP = 14;

    private static final int FAR = -1000;

    /** A situation: {@code before} prepares the settings, {@code then} the page once open. */
    private record Case(String name, String chapter, boolean clicks, Runnable before, Consumer<CompassScreen> then) {}

    private static List<Case> cases() {
        List<Case> out = new ArrayList<>();
        for (var c : CompassScreen.CATEGORIES)
            if (!c.key().equals(CompassScreen.GUIDES) && !c.key().equals(CompassScreen.BESTIARY))
                out.add(page(c.key(), c.key(), b -> {}));
        out.add(page("a structure", "structures", b -> choose(b, "igloo")));
        out.add(page("a structure too expensive", "structures", b -> choose(b, "mansion")));
        out.add(page("a structure not in the book yet", "structures", b -> choose(b, "ancient_city")));
        out.add(page("a free biome", "biomes", b -> choose(b, "plains")));
        out.add(page("nothing found", "structures", b -> b.search.setValue("zzzz")));
        out.add(page("every section closed", "structures", b -> {
            CompassScreen.FOLDED_MODS.add("minecraft");
            b.refresh();
        }));

        out.add(winds("winds", () -> {}, b -> {}));
        out.add(winds("winds, sorted, a favourite", () -> ClientConfig.GUIDE_FAVOURITES.set("wind:mist"), b -> {
            GuidesPage.sorted = true;
            b.refresh();
        }));
        out.add(winds("automatic", () -> {}, b -> show(b, "")));
        out.add(winds("a wind", () -> {}, b -> show(b, "firefly")));
        out.add(winds("a wind, its places", () -> {}, b -> places(b, "own")));
        out.add(winds("a mix, asked to delete", () -> mix("minecraft:flame"), b -> {
            show(b, MIX);
            call(sheet(b), "delete");
        }));
        out.add(winds("scrolled", () -> {}, b -> b.page().scrolled(b.bx, b.by, -3)));

        out.add(creatures("creatures", () -> {}, b -> {}));
        out.add(creatures("a poster", () -> {}, b -> show(b, POSTER)));
        out.add(creatures("a poster, its places", () -> GuideDef.chooseFor("cave", GuideAccess.POSTER + POSTER), b -> {
            places(b, POSTER);
        }));
        for (String field : List.of("name", "price", "lore"))
            out.add(creatures("a poster, writing its " + field, () -> {}, b -> {
                show(b, POSTER);
                guides(b).write(field, "12");
            }));
        out.add(creatures(
                "another creature, everywhere",
                () -> {
                    GuideAccess.set(List.of(), List.of("minecraft:fox"), List.of(), true); // no poster of it
                    ClientConfig.GUIDE.set("minecraft:fox");
                },
                b -> show(b, "minecraft:fox")));
        out.add(creatures("a poster in hand", () -> {}, b -> {
            guides(b).pressed = guides(b).cards.getFirst();
            guides(b).dragging = true;
        }));

        for (var side : Bookmark.Edge.values())
            out.add(new Case("menu, from the ribbon, " + side, "structures", true, () -> {}, b -> {
                b.menu.menuShown = true;
                b.menu.menuFrom = new int[] {b.bx + 100, b.by + 80, b.bx + 120, b.by + 100};
                b.menu.menuSide = side;
            }));
        out.add(new Case(
                "menu, something moved",
                "structures",
                true,
                () -> ClientConfig.GUIDE_ORDER.set("x"),
                b -> b.menu.menuShown = true));
        return out;
    }

    private static Case page(String name, String chapter, Consumer<CompassScreen> then) {
        return new Case(name, chapter, false, () -> {}, then);
    }

    private static Case winds(String name, Runnable before, Consumer<CompassScreen> then) {
        return board(name, false, before, then);
    }

    private static Case creatures(String name, Runnable before, Consumer<CompassScreen> then) {
        return board(name, true, before, then);
    }

    private static Case board(String name, boolean creatures, Runnable before, Consumer<CompassScreen> then) {
        return new Case(
                "guides, " + name,
                CompassScreen.GUIDES,
                true,
                () -> {
                    before.run();
                    GuidesPage.creatures = creatures;
                    GuidesPage.sorted = false;
                    GuidesPage.SHOWN.clear();
                },
                then);
    }

    private static GuidesPage guides(CompassScreen book) {
        return (GuidesPage) book.page();
    }

    private static PosterSheet sheet(CompassScreen book) {
        return guides(book).sheet;
    }

    private static void show(CompassScreen book, String id) {
        for (var card : guides(book).cards)
            if (card.id().equals(id) && card.kind() != GuidesPage.Kind.NEW) {
                call(guides(book), "show", card);
                return;
            }
        throw new AssertionError("not on the board: " + id);
    }

    private static void places(CompassScreen book, String id) {
        show(book, id);
        sheet(book).placesOpen = true;
    }

    private static void choose(CompassScreen book, String id) {
        SplitPage page = (SplitPage) book.page();
        for (var row : page.shown)
            if (row.target() != null && row.target().id().getPath().equals(id)) {
                page.choose(row, false);
                return;
            }
        throw new AssertionError("not in the list: " + id);
    }

    private static void call(Object on, String name, Object... args) {
        for (Method m : on.getClass().getDeclaredMethods())
            if (m.getName().equals(name) && m.getParameterCount() == args.length)
                try {
                    m.setAccessible(true);
                    m.invoke(on, args);
                    return;
                } catch (IllegalAccessException | InvocationTargetException e) {
                    throw new AssertionError(e);
                }
        throw new AssertionError("no method " + name);
    }

    // ---- the book

    private static OpenCompassPayload.Entry entry(CompassTarget.Kind kind, String id, int cost, int tier) {
        return new OpenCompassPayload.Entry(
                new CompassTarget(kind, ResourceLocation.withDefaultNamespace(id)), cost, tier);
    }

    private static CompassScreen open(Case c, TestSettings settings) {
        settings.known();
        CompassScreen.FOLDED_MODS.clear();
        ClientConfig.BOOK_MOTION.set(false); // nothing moves by itself
        c.before.run();
        var structure = CompassTarget.Kind.STRUCTURE;
        CompassScreen.openNext = c.chapter;
        CompassScreen book = new CompassScreen(
                List.of(
                        entry(structure, "igloo", 3, 1),
                        entry(structure, "mansion", 5000, 1),
                        entry(structure, "ancient_city", 30, 3),
                        entry(structure, "trial_chambers", -4, 1),
                        entry(CompassTarget.Kind.BIOME, "plains", 0, 1),
                        entry(CompassTarget.Kind.BIOME, "deep_dark", 12, 2),
                        entry(CompassTarget.Kind.STRUCTURE_TAG, "village", 4, 1)),
                List.of(),
                new OpenCompassPayload.Progress(-1, List.of(1, 1, 1, 1), -1, 10, 20, 0),
                new OpenCompassPayload.DivinationInfo(0, 0, List.of()),
                List.of(new OpenCompassPayload.AtlasMark("home", "Home", BlockPos.ZERO)),
                new OpenCompassPayload.Extra(List.of(), List.of(), 0));
        Minecraft.getInstance().setScreen(book);
        check(book.tabs.get(CompassScreen.lastCategory).key().equals(c.chapter), "no chapter " + c.chapter);
        book.page().opened();
        book.refresh();
        c.then.accept(book);
        return book;
    }

    /** The page and the menu, without the cover: it turns and follows the mouse. */
    private static List<String> drawn(CompassScreen book, int mouseX, int mouseY) {
        DrawingLog log = new DrawingLog();
        book.hits.clear();
        book.tip = null;
        book.page().draw(log, mouseX, mouseY);
        if (book.menu.menuShown) book.menu.drawMenu(log, mouseX, mouseY);
        for (var h : book.hits)
            log.lines.add("click %d,%d %d,%d %s%s"
                    .formatted(h.x0(), h.y0(), h.x1(), h.y1(), h.label(), h.action() == null ? " (off)" : ""));
        if (book.tip != null)
            log.lines.add("tip "
                    + String.join(
                            " / ", book.tip.stream().map(Component::getString).toList()));
        return log.lines;
    }

    /** The lines that were not there before, and a number that changes with anything else (order, something gone). */
    private static String difference(List<String> before, List<String> now) {
        if (now.equals(before)) return "";
        Set<String> was = new HashSet<>(before);
        StringBuilder out = new StringBuilder("  #" + Integer.toHexString(now.hashCode()) + "\n");
        for (String line : now)
            if (!was.contains(line)) out.append("  ").append(line).append('\n');
        return out.toString();
    }

    private static void write(Case c, TestSettings settings, StringBuilder out) {
        CompassScreen book = open(c, settings);
        List<String> still = drawn(book, FAR, FAR);
        out.append(String.join("\n", still)).append('\n');
        for (int y = book.by; y < book.by + CompassScreen.BH; y += STEP)
            for (int x = book.bx; x < book.bx + CompassScreen.BW; x += STEP) {
                String change = difference(still, drawn(book, x, y));
                if (!change.isEmpty())
                    out.append("-- mouse %d,%d%n".formatted(x, y)).append(change);
            }
        if (!c.clicks) return;
        drawn(book, FAR, FAR);
        int count = book.hits.size();
        for (int i = 0; i < count; i++) click(open(c, settings), still, i, out);
    }

    private static void click(CompassScreen book, List<String> still, int index, StringBuilder out) {
        drawn(book, FAR, FAR);
        var hit = book.hits.get(index);
        if (hit.action() == null) return;
        out.append("-- click ").append(hit.label()).append('\n');
        var before = state();
        hit.action().run();
        out.append(changes(before));
        Screen now = Minecraft.getInstance().screen;
        if (now == book) out.append(difference(still, drawn(book, FAR, FAR)));
        else
            out.append("  opens ")
                    .append(now == null ? "nothing" : now.getClass().getSimpleName())
                    .append('\n');
    }

    // ---- the choice of a wind

    private static void picker(String name, String place, double scroll, StringBuilder out) {
        out.append("== pick a wind, ").append(name).append('\n');
        Screen screen = new PickWindScreen(null, place);
        Minecraft.getInstance().setScreen(screen);
        screen.mouseScrolled(0, 0, 0, scroll);
        List<String> still = drawn(screen, FAR, FAR);
        out.append(String.join("\n", still)).append('\n');
        for (int y = 0; y < screen.height; y += STEP)
            for (int x = 0; x < screen.width; x += STEP) {
                String change = difference(still, drawn(screen, x, y));
                if (!change.isEmpty())
                    out.append("-- mouse %d,%d%n".formatted(x, y)).append(change);
            }
    }

    private static List<String> drawn(Screen screen, int mouseX, int mouseY) {
        DrawingLog log = new DrawingLog();
        screen.render(log, mouseX, mouseY, 0);
        return log.lines;
    }

    // ---- the cut of the cave

    /** Rock and deep rock with a tunnel, a pool of water, one of lava, and a hollow that nobody reached. */
    private static void cave(ClientTestContext ctx) {
        ctx.onServerDo(p -> {
            var level = p.serverLevel();
            // all the rock first: lava beside water left by another test would turn to obsidian
            fill(level, Blocks.STONE, -32, -8, -1, 32, 46, 1);
            fill(level, Blocks.AIR, -19, 9, 0, 19, 11, 0);
            fill(level, Blocks.WATER, 5, 7, 0, 9, 8, 0);
            fill(level, Blocks.LAVA, -11, 7, 0, -7, 8, 0);
            fill(level, Blocks.AIR, -4, 20, 0, 4, 24, 0);
            p.teleportTo(level, 0.5, 9, 0.5, -90, 0);
        });
        ctx.await(
                "in the cave",
                20,
                () -> ctx.mc().player.getY() < 10 && ctx.mc().player.onGround());
        // a busy server sends the blocks long after the player
        ctx.await(
                "the cave is there",
                30,
                () -> filled(ctx, Blocks.STONE, -32, 12, 0, 32, 19, 0)
                        && filled(ctx, Blocks.STONE, -32, -8, 0, 32, 6, 0)
                        && filled(ctx, Blocks.AIR, -19, 9, 0, 19, 11, 0)
                        && filled(ctx, Blocks.WATER, 5, 7, 0, 9, 8, 0)
                        && filled(ctx, Blocks.LAVA, -11, 7, 0, -7, 8, 0)
                        && filled(ctx, Blocks.AIR, -4, 20, 0, 4, 24, 0));
        ctx.waitTicks(20);
    }

    /** What the game shows, not what the server knows. */
    private static boolean filled(ClientTestContext ctx, Block block, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (BlockPos pos : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1))
            if (!ctx.mc().level.getBlockState(pos).is(block)) return false;
        return true;
    }

    private static void fill(ServerLevel level, Block block, int x0, int y0, int z0, int x1, int y1, int z1) {
        for (BlockPos pos : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1))
            level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    /** The picture painted by the page, one letter per kind of ink. */
    private static String cut(TestSettings settings) {
        CompassScreen book = open(page("cut", "cave_map", b -> {}), settings);
        drawn(book, FAR, FAR);
        var texture = (DynamicTexture) Minecraft.getInstance()
                .getTextureManager()
                .getTexture(ResourceLocation.fromNamespaceAndPath("guidingwind", "cave_cut"));
        var img = texture.getPixels();
        Minecraft.getInstance().setScreen(null); // an open screen may stop the game
        Map<Integer, Character> inks = new LinkedHashMap<>();
        StringBuilder out = new StringBuilder();
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++)
                out.append(inks.computeIfAbsent(img.getPixelRGBA(x, y), k -> (char) ('a' + inks.size())));
            out.append('\n');
        }
        inks.forEach((color, letter) -> out.append(letter)
                .append(' ')
                .append(Integer.toHexString(color))
                .append('\n'));
        return out.toString();
    }

    @ClientTest(value = "the book draws every page, and every button of its guides works", order = 27)
    public static void drawings(ClientTestContext ctx) throws IOException {
        StringBuilder out = new StringBuilder();
        RobustnessClientTests.ground(ctx);
        ctx.waitTicks(20);
        TestSettings settings = ctx.onClient(TestSettings::new);
        try {
            // before the clicks: the server may answer them later by opening the book, and an open book stops the game
            out.append("== cut, on the ground\n").append(ctx.onClient(() -> cut(settings)));
            cave(ctx);
            String cave = ctx.onClient(() -> cut(settings));
            out.append("== cut, in a cave\n").append(cave);
            check(cave.lines().skip(102).count() > 8, "the cut does not show every kind of ground");
            RobustnessClientTests.ground(ctx);
            for (boolean rich : new boolean[] {true, false}) {
                // one call for each: a slow computer has little time for a single one
                for (Case c : cases())
                    ctx.onClient(() -> {
                        abilities().instabuild = rich;
                        out.append("== ").append(c.name).append(rich ? ", creative\n" : ", survival\n");
                        write(c, settings, out);
                    });
                ctx.onClient(() -> {
                    settings.known();
                    mix("minecraft:flame");
                    picker("outdoor", "outdoor", 0, out);
                    picker("cave, scrolled", "cave", -3, out);
                    GuideDef.chooseFor("nether", "minecraft:fox");
                    picker("nether, a creature leads", "nether", 0, out);
                });
            }
        } finally {
            Path file = Path.of(System.getProperty("modtestharness.clienttest.report"))
                    .resolveSibling("drawings.txt");
            Files.createDirectories(file.getParent());
            Files.writeString(file, out);
            ctx.onClient(() -> {
                abilities().instabuild = true;
                settings.close();
            });
            RobustnessClientTests.ground(ctx);
        }
    }

    private static Abilities abilities() {
        return Minecraft.getInstance().player.getAbilities();
    }

    private DrawingClientTests() {}
}
