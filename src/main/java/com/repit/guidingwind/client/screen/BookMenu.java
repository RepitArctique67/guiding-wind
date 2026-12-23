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
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** The little menu of the gear: the winds, who shows the way, the book's own choices. */
final class BookMenu {
    private static final int LINE_H = 16;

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

    private record Line(String text, Runnable open) {}

    void drawMenu(GuiGraphics graphics, int mouseX, int mouseY) {
        List<Line> lines = lines();
        int w = 60, h = lines.size() * LINE_H + 4;
        for (Line line : lines) w = Math.max(w, font.width(line.text) + 12);
        int[] corner = corner(w, h);
        int x = corner[0], y = corner[1];
        book.hits.clear(); // only the menu can be clicked while it is open
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 500); // above a 3D preview
        graphics.fill(x + 2, y + 2, x + w + 2, y + h + 2, SHADOW);
        graphics.fill(x, y, x + w, y + h, INK);
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, MENU);
        for (int i = 0; i < lines.size(); i++)
            drawLine(graphics, lines.get(i), x, y + 2 + i * LINE_H, w, mouseX, mouseY);
        graphics.pose().popPose();
    }

    /** Living Wind's settings only when it is installed; what puts things back only when something was moved. */
    private List<Line> lines() {
        List<Line> lines = new ArrayList<>();
        lines.add(line(
                Component.translatable("screen.guidingwind.gear.winds"),
                () -> minecraft.setScreen(new MyWindsScreen(book))));
        if (GuideAccess.creative() || GuideAccess.tweaks())
            lines.add(line(
                    Component.translatable(
                            "screen.guidingwind.guide",
                            GuideDef.name(ClientConfig.GUIDE.get().trim()).getString()),
                    () -> minecraft.setScreen(new GuideScreen(book))));
        if (LivingWindLink.present())
            lines.add(line(
                    Component.translatable("screen.guidingwind.livingwind.title"),
                    () -> minecraft.setScreen(new LivingWindScreen(book))));
        if (!ClientConfig.BOOK_TABS.get().isBlank()
                || !ClientConfig.GUIDE_ORDER.get().isBlank())
            lines.add(line(Component.translatable("screen.guidingwind.gear.tidy"), book::tidy));
        return lines;
    }

    private Line line(Component text, Runnable open) {
        return new Line(book.fit(text, 120), open);
    }

    /** The top left of the menu: beside the settings ribbon, on the book's side of it, and inside the window. */
    private int[] corner(int w, int h) {
        int x = menuX - w, y = menuY - 36;
        if (menuFrom != null) {
            x = switch (menuSide) {
                case LEFT -> menuFrom[2] + 2;
                case RIGHT -> menuFrom[0] - w - 2;
                default -> menuFrom[0];
            };
            y = switch (menuSide) {
                case LEFT, RIGHT -> menuFrom[1];
                case TOP -> menuFrom[3] + 2;
                default -> menuFrom[1] - h - 2;
            };
        }
        return new int[] {Mth.clamp(x, 2, book.width - w - 2), Mth.clamp(y, 2, book.height - h - 2)};
    }

    private void drawLine(GuiGraphics graphics, Line line, int x, int y, int w, int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + LINE_H;
        if (hover) graphics.fill(x + 1, y, x + w - 1, y + LINE_H, MENU_HOVER);
        graphics.drawString(font, line.text, x + 6, y + 4, hover ? INK_RED : INK, false);
        Runnable act = () -> {
            menuShown = false;
            line.open.run();
        };
        book.hits.add(new CompassScreen.Hit(x, y, x + w, y + LINE_H, act, line.text));
    }
}
