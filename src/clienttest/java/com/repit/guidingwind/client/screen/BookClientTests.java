package com.repit.guidingwind.client.screen;

import static io.github.peterbax117.modtestharness.client.ClientTestContext.check;

import com.repit.guidingwind.client.*;
import com.repit.guidingwind.guide.Guides;
import com.repit.guidingwind.registry.ModRegistry;
import io.github.peterbax117.modtestharness.client.*;
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** The inside of the book. */
@ClientTestHolder
public final class BookClientTests {
    @ClientTest(value = "a place without a name can be shown", order = 19)
    public static void unnamed(ClientTestContext ctx) {
        var r = new ListPage.Row(
                ListPage.Kind.ACTION, null, 0, Component.literal(""), "", ItemStack.EMPTY, "", null, "", "x", -1);
        check(!ctx.onClient(() -> ctx.mc().font.split(r.title(), 100)).isEmpty(), "nothing to draw");
    }

    private static Object get(Object o, String n) {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass())
            try {
                Field f = c.getDeclaredField(n);
                f.setAccessible(true);
                return f.get(o);
            } catch (NoSuchFieldException up) {
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        throw new AssertionError("no field " + n);
    }

    private static void call(Object o, String n, Object... args) {
        for (Method m : o.getClass().getDeclaredMethods())
            if (m.getName().equals(n) && m.getParameterCount() == args.length)
                try {
                    m.setAccessible(true);
                    m.invoke(o, args);
                    return;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
        throw new AssertionError("no method " + n);
    }

    private static CompassScreen book(ClientTestContext ctx) {
        ctx.giveMainHand(() -> {
            ItemStack s = new ItemStack(ModRegistry.GUIDING_COMPASS.get());
            s.set(ModRegistry.BOOK.get(), 1);
            return s;
        });
        ctx.waitTicks(5);
        ctx.look(0, -60);
        ctx.clickUse();
        return ctx.awaitScreen(CompassScreen.class);
    }

    @ClientTest(value = "what is written on a poster is kept when another is opened", order = 25)
    public static void poster(ClientTestContext ctx) {
        String[] keys = ctx.onServer(p -> new String[] {
            Guides.give(p, "minecraft:fox", "One", new CompoundTag()),
            Guides.give(p, "minecraft:cat", "Two", new CompoundTag())
        });
        CompassScreen s = book(ctx);
        List<?> tabs = (List<?>) get(s, "tabs");
        int at = -1;
        for (int i = 0; i < tabs.size(); i++)
            if (((CompassScreen.Category) tabs.get(i)).key().equals("guides")) at = i;
        int guides = at;
        check(guides >= 0, "no Guides chapter");
        ctx.onClient(() -> call(s, "openChapter", guides));
        BookPage page = s.page();
        ctx.onClient(() -> {
            if (!(boolean) get(page, "creatures")) call(page, "board", true);
        });
        Object[] cards = ctx.onClient(() -> {
            Object[] out = new Object[2];
            for (Object c : (List<?>) get(page, "cards"))
                for (int i = 0; i < 2; i++) if (get(c, "id").equals(keys[i])) out[i] = c;
            return out;
        });
        check(cards[0] != null && cards[1] != null, "the posters are not on the board");
        ctx.onClient(() -> {
            call(page, "show", cards[0]);
            call(page, "write", "name", "One");
            for (char c : "bis".toCharArray()) page.typed(c);
            call(page, "show", cards[1]);
        });
        ctx.waitTicks(20);
        ctx.screenshot("poster");
        check(
                ctx.onClient(() ->
                                GuideAccess.poster(GuideAccess.POSTER + keys[0]).name())
                        .equals("Onebis"),
                "the text written is lost");
        ctx.onClient(() -> ctx.mc().setScreen(null));
    }

    @ClientTest(value = "bookmarks and posters go back to their usual order", order = 26)
    public static void tidy(ClientTestContext ctx) {
        ctx.onClient(() -> {
            ClientConfig.BOOK_TABS.set("guides,biomes,structures");
            ClientConfig.GUIDE_ORDER.set("x");
            ClientConfig.SPEC.save();
        });
        CompassScreen s = book(ctx);
        ctx.onClient(() -> call(s, "tidy"));
        ctx.await("the book opens again", 10, () -> ctx.mc().screen instanceof CompassScreen n && n != s);
        check(
                ClientConfig.BOOK_TABS.get().isEmpty()
                        && ClientConfig.GUIDE_ORDER.get().isEmpty(),
                "the order is kept");
        ctx.onClient(() -> ctx.mc().setScreen(null));
    }
}
