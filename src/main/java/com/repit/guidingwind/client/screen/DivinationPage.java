package com.repit.guidingwind.client.screen;

import static com.repit.guidingwind.client.screen.Ink.*;

import com.repit.guidingwind.client.screen.CompassScreen.*;
import com.repit.guidingwind.network.*;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.*;
import net.minecraft.world.item.*;
import net.neoforged.neoforge.network.PacketDistributor;

/** Divination: who the souls carried can sense. Their place stays unknown until one leaves. */
final class DivinationPage extends SplitPage {
    DivinationPage(CompassScreen book, Category chapter) {
        super(book, chapter);
    }

    @Override
    void build(String query, List<String> modTokens) {
        if (book.divination.soul() <= 0) return;
        for (var target : book.divination.targets()) {
            if (!query.isEmpty() && !target.name().toLowerCase(Locale.ROOT).contains(query)) continue;
            shown.add(new Row(
                    Kind.ACTION,
                    null,
                    0,
                    Component.literal(target.name()),
                    Component.translatable("screen.guidingwind.divination.soul", book.divination.soul())
                            .getString(),
                    new ItemStack(Items.SOUL_LANTERN),
                    "",
                    null,
                    "",
                    target.uuid().toString(),
                    -1));
        }
    }

    /** Their face inside the circle that the offering buys. */
    @Override
    void drawView(GuiGraphics graphics, int mouseX, int mouseY) {
        int cx = rx + RW / 2, cy = top + 59;
        var info = minecraft.getConnection() == null
                ? null
                : minecraft.getConnection().getPlayerInfo(UUID.fromString(chosen.missionKey()));
        if (info == null) drawIcon(graphics, chosen.icon(), cx, cy);
        else {
            graphics.fill(cx - 17, cy - 17, cx + 17, cy + 17, INK);
            PlayerFaceRenderer.draw(graphics, info.getSkin(), cx - 16, cy - 16, 32);
        }
        Component circle = Component.translatable("screen.guidingwind.divination.circle", book.divination.radius());
        graphics.drawString(
                font, fit(circle, RW - 10), cx - Math.min(RW - 10, font.width(circle)) / 2, bottom - 13, INK, false);
    }

    @Override
    void leave() {
        PacketDistributor.sendToServer(new DivinePayload(UUID.fromString(chosen.missionKey())));
    }

    @Override
    String emptyKey() {
        return book.divination.soul() <= 0
                ? "screen.guidingwind.divination.nosoul"
                : book.divination.targets().isEmpty()
                        ? "screen.guidingwind.divination.nobody"
                        : "screen.guidingwind.empty";
    }
}
