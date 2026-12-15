package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.crafting.QuickCraftMouseCraftLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;

/** 工作台新增材料格会触发结果同步，连续使用旧版本号点击会让服务端逐次回发中间库存。 */
public final class QuickWorkbenchTransfer {
    private static final long SYNC_TIMEOUT = TimeUnit.SECONDS.toNanos(2);
    private static QuickWorkbenchTransfer pending;

    private final AbstractContainerScreen<?> screen;
    private final CraftingMenu menu;
    private final LinkedHashMap<Slot, ItemStack> sources = new LinkedHashMap<>();
    private int revision;
    private long deadline;

    private QuickWorkbenchTransfer(AbstractContainerScreen<?> screen, CraftingMenu menu) {
        this.screen = screen;
        this.menu = menu;
    }

    static boolean move(Minecraft client, AbstractContainerScreen<?> screen, Slot source) {
        if (!(screen.getMenu() instanceof CraftingMenu menu) || client.hasSingleplayerServer()) {
            return QuickTransfer.quickMoveHoveredSlot(screen, source, true);
        }

        QuickWorkbenchTransfer task = pending;
        if (task == null || task.screen != screen || task.menu != menu || task.expired()) {
            task = new QuickWorkbenchTransfer(screen, menu);
            pending = null;
        }
        task.sources.putIfAbsent(source, source.getItem().copy());
        if (pending == null || task.revision != menu.getStateId()) {
            task.drain();
        }
        return true;
    }

    static void tick(Minecraft client) {
        QuickWorkbenchTransfer task = pending;
        if (task == null) {
            return;
        }
        if (client.player == null || QuickClientScreenAccess.currentScreen(client) != task.screen
                || client.player.containerMenu != task.menu || !client.getWindow().isFocused()
                || QuickContainerLock.hasSlotLockPanel(task.screen)
                || !QuickTransfer.canUseQuickTransfer(client, task.screen) || task.expired()) {
            cancel();
        } else if (task.revision != task.menu.getStateId()) {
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
            if (!ItemStack.matches(slot.getItem(), entry.getValue())) {
                continue;
            }

            int before = occupiedSlots();
            revision = menu.getStateId();
            QuickTransfer.quickMoveHoveredSlot(screen, slot, true);
            if (!menu.getCarried().isEmpty()) {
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
            if (menu.getSlot(layout.gridSlotId(i)).hasItem()) {
                count++;
            }
        }
        return count;
    }
}
