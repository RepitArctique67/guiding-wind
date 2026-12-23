package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.compat.aeronautics.AeronauticsCompat;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** The remembered aircraft (Create Aeronautics), nearest first: its plan when it is near enough, the way to it otherwise. */
final class AircraftPage extends SplitPage {
    private final PreviewView view = new PreviewView(this);

    AircraftPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String q, List<String> modTokens) {
        if (CompassScreen.SOON.contains(chapter.key())) return; // the mod is not here
        String prefix = AeronauticsCompat.AIRCRAFT_MARK + "/";
        book.atlas.stream()
                .filter(m -> m.id().startsWith(prefix)
                        && m.name().toLowerCase(Locale.ROOT).contains(q))
                .sorted(Comparator.comparingInt(m -> blocksTo(m.pos())))
                .forEach(mark -> shown.add(new Row(
                        Kind.ACTION,
                        null,
                        0,
                        Component.literal(mark.name()),
                        wayTo(mark.pos()),
                        new ItemStack(Items.ELYTRA),
                        "",
                        null,
                        "",
                        mark.id(),
                        -1)));
    }

    private OpenCompassPayload.AtlasMark mark(Row r) {
        for (var m : book.atlas) if (m.id().equals(r.missionKey())) return m;
        return null;
    }

    @Override
    void changed() {
        view.show(chosen == null ? (String) null : chosen.missionKey());
    }

    @Override
    void drawView(GuiGraphics graphics, int mouseX, int mouseY) {
        var mark = mark(chosen);
        if (!PreviewView.nothing() || mark == null) {
            view.draw(graphics, top, bottom, mouseX, mouseY);
            return;
        }
        drawBearing(graphics, mark.pos());
        Component far = Component.translatable("screen.guidingwind.aircraft.far");
        int half = Math.min(RW - 10, font.width(far)) / 2 + 2;
        // over the needle of the south
        graphics.fill(rx + RW / 2 - half, bottom - 15, rx + RW / 2 + half, bottom - 4, tone(0xFFD9C49A, PAPER));
        graphics.drawString(
                font,
                fit(far, RW - 10),
                rx + (RW - Math.min(RW - 10, font.width(far))) / 2,
                bottom - 13,
                INK_SOFT,
                false);
    }

    /** Too far to be drawn: the rose of the winds, under the needle. */
    @Override
    String figureOf() {
        return chosen != null && PreviewView.nothing() ? "atlas" : super.figureOf();
    }

    @Override
    String note(Row r) {
        var m = mark(r);
        return m == null ? "" : String.valueOf(blocksTo(m.pos()));
    }

    @Override
    String emptyKey() {
        return CompassScreen.SOON.contains(chapter.key())
                ? "screen.guidingwind.soon.aircraft"
                : "screen.guidingwind.aircraft.empty";
    }

    @Override
    void leave() {
        PacketDistributor.sendToServer(new AtlasRoutePayload(chosen.missionKey()));
    }

    @Override
    void dragView(double dx, double dy) {
        view.turn(dx, dy);
    }

    @Override
    void zoomView(double sy) {
        view.zoom(sy);
    }
}
