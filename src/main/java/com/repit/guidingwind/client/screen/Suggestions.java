package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/** The mods proposed under the search line once a # is typed. */
final class Suggestions {
    private final CompassScreen book;
    private final Minecraft minecraft = Minecraft.getInstance();
    private final Font font = minecraft.font;

    Suggestions(CompassScreen book) {
        this.book = book;
    }

    static final int SUGGEST_H = 11;

    private static final int MAX_SUGGEST = 6;

    final List<CompassScreen.Mod> suggestions = new ArrayList<>();

    /** Suggestions while the word being typed starts with '#'. */
    void updateSuggestions(String raw) {
        suggestions.clear();
        if (book.tabs.get(CompassScreen.lastCategory).key().equals(CompassScreen.MISSIONS)) return;
        int sp = raw.lastIndexOf(' ');
        String last = raw.substring(sp + 1);
        if (!last.startsWith("#")) return;
        String tok = last.substring(1);
        book.mods.values().stream()
                .filter(m -> tok.isEmpty() || m.matches(tok))
                .sorted(Comparator.comparing((CompassScreen.Mod m) -> !m.ns().equals("minecraft"))
                        .thenComparing(m -> m.name().toLowerCase(Locale.ROOT)))
                .limit(MAX_SUGGEST)
                .forEach(suggestions::add);
        if (suggestions.size() == 1 && suggestions.get(0).ns().equals(tok)) suggestions.clear(); // already complete
    }

    void pickSuggestion(CompassScreen.Mod mod) {
        String v = book.search.getValue();
        int sp = v.lastIndexOf(' ');
        book.search.setValue(v.substring(0, sp + 1) + "#" + mod.ns() + " ");
        book.search.moveCursorToEnd(false);
    }

    void drawSuggestions(GuiGraphics graphics, int mouseX, int mouseY) {
        if (suggestions.isEmpty()) return;
        int x = book.bx + 30,
                y = book.by + CompassScreen.SEARCH_Y + 12,
                w = 116,
                h = suggestions.size() * SUGGEST_H + 4;
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 300); // above the item icons of the table of contents
        graphics.fill(x - 1, y - 1, x + w + 1, y + h + 1, INK_SOFT);
        graphics.fill(x, y, x + w, y + h, MENU);
        for (int i = 0; i < suggestions.size(); i++) {
            CompassScreen.Mod m = suggestions.get(i);
            int sy = y + 2 + i * SUGGEST_H;
            boolean hover = mouseX >= x && mouseX < x + w && mouseY >= sy && mouseY < sy + SUGGEST_H;
            if (hover) graphics.fill(x, sy, x + w, sy + SUGGEST_H, MENU_HOVER);
            String line = "#" + m.ns() + (m.name().equalsIgnoreCase(m.ns()) ? "" : "  " + m.name());
            graphics.drawString(font, book.fit(line, w - 4), x + 2, sy + 1, i == 0 ? INK : INK_SOFT, false);
        }
        graphics.pose().popPose();
    }
}
