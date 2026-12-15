package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ContainerInput;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 一键清空容器：
 * - 通过工具页里的单项开关切换启用状态
 * - 对着容器右键后，把容器里能拿走的物品尽可能全部整组丢到地上
 * - 完成后自动关闭界面
 */
public final class QuickClearContainer implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        QuickContainerToolSync.INSTANCE.register(QuickCraftConfigs.ContainerToolMode.QUICK_CLEAR, (screen, hit, status) -> {
            clearContainer(screen);
            return true;
        });
    }

    void clearContainer(AbstractContainerScreen<?> screen) {
        QuickContainerLock.runForAction(QuickSlotLockAction.CLEAR_CONTAINER, () -> clearContainerWithSlotPolicy(screen));
    }

    private void clearContainerWithSlotPolicy(AbstractContainerScreen<?> screen) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.gameMode == null) {
            return;
        }

        AbstractContainerMenu handler = screen.getMenu();
        if (!handler.getCarried().isEmpty()) {
            return;
        }

        for (int slotId : getContainerSlotIds(handler)) {
            Slot slot = handler.getSlot(slotId);
            if (!isVisibleSlot(slot) || isPlayerStorageSlot(slot) || QuickContainerLock.isLockedSlot(handler, slot)
                    || !slot.hasItem() || !slot.mayPickup(client.player)) {
                continue;
            }

            client.gameMode.handleContainerInput(handler.containerId, slotId, 1, ContainerInput.THROW, client.player);
        }
    }

    private List<Integer> getContainerSlotIds(AbstractContainerMenu handler) {
        List<Slot> containerSlots = new ArrayList<>();
        for (Slot slot : handler.slots) {
            if (!isVisibleSlot(slot) || isPlayerStorageSlot(slot) || QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            containerSlots.add(slot);
        }

        containerSlots.sort(
                Comparator.comparingInt((Slot slot) -> slot.y).thenComparingInt(slot -> slot.x).thenComparingInt(
                        slot -> slot.index
                )
        );

        return containerSlots.stream().map(slot -> slot.index).toList();
    }

    private boolean isPlayerStorageSlot(Slot slot) {
        // 玩家菜单里的装备、副手和合成槽也不能被当作目标容器槽。
        return slot.container instanceof Inventory;
    }

    private boolean isVisibleSlot(Slot slot) {
        return slot.isActive() && slot.x >= 0 && slot.y >= 0;
    }
}
