package com.yiyihehe.quickcraft;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

final class QuickSlotLockPanel {
    private static final String PREFIX = "quickcraft.slot_lock.";
    private static final int MAX_WIDTH = 112;
    private static final int MAX_ROWS = 5;
    private static final int ROW = 11;
    private static final int HEADER = 14;
    private static final int BOTTOM_INSET = 4;
    private static final int CHECKBOX_SIZE = 9;
    private static final int SCROLLBAR_WIDTH = 5;
    private static final Identifier PANEL = Identifier.fromNamespaceAndPath("quickcraft", "slot_permissions/panel");
    private static final Identifier ROW_CARD = Identifier.fromNamespaceAndPath("quickcraft", "slot_permissions/row");
    private static final Identifier CHECKED = Identifier.fromNamespaceAndPath("quickcraft", "slot_permissions/checkbox_checked");
    private static final Identifier UNCHECKED = Identifier.fromNamespaceAndPath("quickcraft", "slot_permissions/checkbox_unchecked");
    private static final Identifier SCROLLER = Identifier.fromNamespaceAndPath("quickcraft", "slot_permissions/scroller");

    private final AbstractContainerScreen<?> screen;
    private final int anchorX;
    private final int anchorY;
    private final List<Entry> entries = new ArrayList<>();
    private final Runnable onChange;
    private int offset;
    private int thumbGrab = -1;

    QuickSlotLockPanel(
            AbstractContainerScreen<?> screen,
            int anchorX,
            int anchorY,
            Set<QuickSlotLockAction> allowed,
            Set<QuickSlotLockAction> contents,
            boolean shulker,
            Runnable onChange
    ) {
        this.screen = screen;
        this.anchorX = anchorX;
        this.anchorY = anchorY;
        this.onChange = onChange;
        if (shulker) {
            for (QuickSlotLockAction action : List.of(
                    QuickSlotLockAction.QUICK_TAKE, QuickSlotLockAction.QUICK_STORE,
                    QuickSlotLockAction.HAND_RESTOCK, QuickSlotLockAction.EASY_PLACE_RESTOCK,
                    QuickSlotLockAction.COPY_CONTAINER, QuickSlotLockAction.PROJECTION_FILL
            )) {
                entries.add(new Entry(contents, action, "contents."));
            }
        }
        for (QuickSlotLockAction action : QuickSlotLockAction.values()) {
            entries.add(new Entry(allowed, action, "action."));
        }
    }

    AbstractContainerScreen<?> screen() {
        return screen;
    }

    void scroll(double amount) {
        if (amount != 0) {
            int steps = (int) Math.ceil(Math.abs(amount));
            offset = Math.clamp(offset + (amount < 0 ? steps : -steps), 0, maxOffset());
        }
    }

    boolean contains(double x, double y) {
        int left = left();
        int top = top();
        return x >= left && x < left + width() && y >= top && y < top + height();
    }

    void click(double x, double y) {
        int listY = (int) y - top() - HEADER;
        if (listY < 0 || listY >= rows() * ROW) {
            return;
        }
        if (x >= scrollbarLeft() - 1) {
            int thumb = thumbHeight();
            int relative = listY - thumbTop();
            thumbGrab = relative >= 0 && relative < thumb ? relative : thumb / 2;
            dragScroll(y);
            return;
        }
        Entry entry = entries.get(offset + listY / ROW);
        if (!entry.allowed().remove(entry.action())) {
            entry.allowed().add(entry.action());
        }
        onChange.run();
    }

    boolean dragScroll(double y) {
        if (thumbGrab < 0) {
            return false;
        }
        int position = (int) y - top() - HEADER - thumbGrab;
        float progress = (float) position / (trackHeight() - thumbHeight());
        offset = Math.clamp(Math.round(progress * maxOffset()), 0, maxOffset());
        return true;
    }

    void endScrollDrag() {
        thumbGrab = -1;
    }

    private int maxOffset() {
        return entries.size() - rows();
    }

    private int trackHeight() {
        return rows() * ROW;
    }

    private int thumbHeight() {
        return Math.max(7, trackHeight() * rows() / entries.size());
    }

    private int thumbTop() {
        return (trackHeight() - thumbHeight()) * offset / maxOffset();
    }

    private int scrollbarLeft() {
        return left() + width() - SCROLLBAR_WIDTH - 4;
    }

    void render(GuiGraphicsExtractor graphics) {
        // 槽内物品在前一层，原版光标物品和提示框会各自开启后续层。
        graphics.nextStratum();
        int left = left();
        int top = top();
        int right = left + width();
        int listTop = top + HEADER;
        int rows = rows();
        int scrollLeft = scrollbarLeft();
        int cardWidth = Math.max(1, scrollLeft - left - 6);
        drawSprite(graphics, PANEL, left, top, width(), height());
        draw(graphics, Component.translatable(PREFIX + "title"), left + 6, top + 3, width() - 12);
        graphics.fill(left + 4, listTop - 1, right - 4, listTop, 0xFFA3A4A7);
        graphics.fill(left + 4, listTop, right - 4, listTop + trackHeight(), 0xFFC3C4C6);
        for (int row = 0; row < rows; row++) {
            Entry entry = entries.get(offset + row);
            int y = listTop + row * ROW;
            drawSprite(graphics, ROW_CARD, left + 4, y, cardWidth, ROW - 1);
            boolean checked = !entry.allowed().contains(entry.action());
            drawSprite(graphics, checked ? CHECKED : UNCHECKED, left + 5, y + 1, CHECKBOX_SIZE, CHECKBOX_SIZE);
            draw(graphics, Component.translatable(PREFIX + entry.prefix() + entry.action().key()),
                    left + 16, y + 1, width() - 28);
        }
        graphics.fill(scrollLeft, listTop, scrollLeft + SCROLLBAR_WIDTH, listTop + trackHeight(), 0xFFAAABAE);
        drawSprite(graphics, SCROLLER, scrollLeft, listTop + thumbTop(), SCROLLBAR_WIDTH, thumbHeight());
    }

    private static void drawSprite(GuiGraphicsExtractor graphics, Identifier sprite, int x, int y, int width, int height) {
        graphics.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, width, height);
    }

    private static void draw(GuiGraphicsExtractor graphics, Component label, int x, int y, int maxWidth) {
        var font = Minecraft.getInstance().font;
        if (font.width(label) > maxWidth) {
            int available = maxWidth - font.width("…");
            if (available <= 0) {
                return;
            }
            label = Component.literal(font.plainSubstrByWidth(label.getString(), available) + "…");
        }
        graphics.text(font, label, x, y, 0xFF262729, false);
    }

    private int width() {
        return Math.min(MAX_WIDTH, Math.max(1, screen.width - 8));
    }

    private int rows() {
        return Math.clamp((screen.height - HEADER - BOTTOM_INSET - 8) / ROW, 1, MAX_ROWS);
    }

    private int height() {
        return HEADER + rows() * ROW + BOTTOM_INSET;
    }

    private int left() {
        int rightOfSlot = anchorX + 18;
        int x = rightOfSlot + width() <= screen.width - 4 ? rightOfSlot : anchorX - width() - 2;
        return Math.clamp(x, 4, Math.max(4, screen.width - width() - 4));
    }

    private int top() {
        return Math.clamp(anchorY, 4, Math.max(4, screen.height - height() - 4));
    }

    private record Entry(Set<QuickSlotLockAction> allowed, QuickSlotLockAction action, String prefix) {
    }
}
