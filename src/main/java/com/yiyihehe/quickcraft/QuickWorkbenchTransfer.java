package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.crafting.QuickCraftMouseCraftLayout;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.CraftingScreenHandler;
import net.minecraft.screen.slot.Slot;

import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;

/** 工作台新增材料格会触发结果同步，连续使用旧版本号点击会让服务端逐次回发中间库存。 */
public final class QuickWorkbenchTransfer {
    private static final long SYNC_TIMEOUT = TimeUnit.SECONDS.toNanos(2);
    private static QuickWorkbenchTransfer pending;

    private final HandledScreen<?> screen;
    private final CraftingScreenHandler menu;
    private final LinkedHashMap<Slot, ItemStack> sources = new LinkedHashMap<>();
    private int revision;
    private long deadline;

    private QuickWorkbenchTransfer(HandledScreen<?> screen, CraftingScreenHandler menu) {
        this.screen = screen;
        this.menu = menu;
    }

    static boolean move(MinecraftClient client, HandledScreen<?> screen, Slot source) {
        if (!(screen.getScreenHandler() instanceof CraftingScreenHandler menu) || client.getServer() != null) {
            return QuickTransfer.quickMoveHoveredSlot(screen, source, true);
        }

        QuickWorkbenchTransfer task = pending;
        if (task == null || task.screen != screen || task.menu != menu || task.expired()) {
            task = new QuickWorkbenchTransfer(screen, menu);
            pending = null;
        }
        task.sources.putIfAbsent(source, source.getStack().copy());
        if (pending == null || task.revision != menu.getRevision()) {
            task.drain();
        }
        return true;
    }

    static void tick(MinecraftClient client) {
        QuickWorkbenchTransfer task = pending;
        if (task == null) {
            return;
        }
        if (client.player == null || client.currentScreen != task.screen
                || client.player.currentScreenHandler != task.menu || !client.isWindowFocused()
                || QuickContainerLock.hasSlotLockPanel(task.screen)
                || !QuickTransfer.canUseQuickTransfer(client, task.screen) || task.expired()) {
            cancel();
        } else if (task.revision != task.menu.getRevision()) {
            task.drain();
        }
    }

    public static void cancel() {
        pending = null;
    }

    private boolean expired() {
        return System.nanoTime() - deadline >= 0;
    }

    private void drain() {
        // 原版点击入口会取消待办。发送期间先摘下会话，只有确实需要等待回包时才恢复。
        pending = null;
        while (!sources.isEmpty()) {
            var entry = sources.pollFirstEntry();
            Slot slot = entry.getKey();
            if (!ItemStack.areEqual(slot.getStack(), entry.getValue())) {
                continue;
            }

            int before = occupiedSlots();
            revision = menu.getRevision();
            QuickTransfer.quickMoveHoveredSlot(screen, slot, true);
            if (!menu.getCursorStack().isEmpty()) {
                return;
            }
            // 原版只合并已有堆叠时可能没有结果包，不能在这种情况下等版本号。
            if (occupiedSlots() > before) {
                deadline = System.nanoTime() + SYNC_TIMEOUT;
                pending = this;
                return;
            }
        }
    }

    private int occupiedSlots() {
        var layout = QuickCraftMouseCraftLayout.WORKBENCH;
        int count = 0;
        for (int i = 0; i < layout.gridSize(); i++) {
            if (menu.getSlot(layout.gridSlotId(i)).hasStack()) {
                count++;
            }
        }
        return count;
    }
}
