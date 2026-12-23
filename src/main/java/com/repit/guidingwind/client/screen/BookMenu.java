package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.ClientConfig;
import com.repit.guidingwind.client.GuideAccess;
import com.repit.guidingwind.client.GuideDef;
import com.repit.guidingwind.client.GuideScreen;
import com.repit.guidingwind.client.wind.MyWindsScreen;
import com.repit.guidingwind.compat.livingwind.LivingWindLink;
import com.repit.guidingwind.compat.livingwind.LivingWindScreen;
import java.util.*;
import java.util.stream.IntStream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** The little menu of the gear: the winds, who shows the way, the book's own choices. */
final class BookMenu {
    private final CompassScreen book;
    private final Minecraft minecraft = Minecraft.getInstance();
    private final Font font = minecraft.font;

    BookMenu(CompassScreen book) {
        this.book = book;
    }

    /** The little menu of the gear: the winds, or who shows the way. */
    boolean menuShown;

    /** The settings ribbon the menu opened from, and its edge; null: the menu opened from a page. */
    int[] menuFrom;

    Bookmark.Edge menuSide = Bookmark.Edge.LEFT;

    private int menuX, menuY;

    void drawMenu(GuiGraphics graphics, int mouseX, int mouseY) {
        String guide = GuideDef.name(ClientConfig.GUIDE.get().trim()).getString();
        boolean tweaks = GuideAccess.creative() || GuideAccess.tweaks();
        boolean lw = LivingWindLink.present();
        String[] all = {
            Component.translatable("screen.guidingwind.gear.winds").getString(),
            Component.translatable("screen.guidingwind.guide", guide).getString(),
            Component.translatable("screen.guidingwind.livingwind.title").getString(),
            Component.translatable("screen.guidingwind.gear.tidy").getString()
        };
        Runnable[] allOpens = {
            () -> minecraft.setScreen(new MyWindsScreen(book)),
            () -> minecraft.setScreen(new GuideScreen(book)),
            () -> minecraft.setScreen(new LivingWindScreen(book)),
            book::tidy
        };
        boolean moved = !ClientConfig.BOOK_TABS.get().isBlank()
                || !ClientConfig.GUIDE_ORDER.get().isBlank();
        // Living Wind's settings only when it is installed; what puts things back only when something was moved.
        int[] shown = IntStream.range(0, 4)
                .filter(i -> i == 0 || i == 1 && tweaks || i == 2 && lw || i == 3 && moved)
                .toArray();
        int count = shown.length, mh = count * 16 + 4;
        String[] lines = new String[count];
        Runnable[] opens = new Runnable[count];
        for (int i = 0; i < count; i++) {
            lines[i] = all[shown[i]];
            opens[i] = allOpens[shown[i]];
        }
        int w = 60;
        for (int i = 0; i < count; i++) {
            lines[i] = book.fit(lines[i], 120);
            w = Math.max(w, font.width(lines[i]) + 12);
        }
        int x, y;
        if (menuFrom != null) { // beside the settings ribbon, on the book's side of it
            int[] from = menuFrom;
            switch (menuSide) {
                case LEFT -> {
                    x = from[2] + 2;
                    y = from[1];
                }
                case RIGHT -> {
                    x = from[0] - w - 2;
                    y = from[1];
                }
                case TOP -> {
                    x = from[0];
                    y = from[3] + 2;
                }
                default -> {
                    x = from[0];
                    y = from[1] - mh - 2;
                }
            }
        } else {
            x = menuX - w;
            y = menuY - 36;
        }
        x = Mth.clamp(x, 2, book.width - w - 2);
        y = Mth.clamp(y, 2, book.height - mh - 2);
        book.hits.clear(); // only the menu can be clicked while it is open
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 500); // above a 3D preview
        graphics.fill(x + 2, y + 2, x + w + 2, y + mh + 2, SHADOW);
        graphics.fill(x, y, x + w, y + mh, INK);
        graphics.fill(x + 1, y + 1, x + w - 1, y + mh - 1, MENU);
        for (int i = 0; i < count; i++) {
            int ly = y + 2 + i * 16;
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= ly && mouseY < ly + 16;
            if (hover) graphics.fill(x + 1, ly, x + w - 1, ly + 16, MENU_HOVER);
            graphics.drawString(font, lines[i], x + 6, ly + 4, hover ? INK_RED : INK, false);
            Runnable open = opens[i];
            book.hits.add(new CompassScreen.Hit(
                    x,
                    ly,
                    x + w,
                    ly + 16,
                    () -> {
                        menuShown = false;
                        open.run();
                    },
                    lines[i]));
        }
        graphics.pose().popPose();
    }
}
