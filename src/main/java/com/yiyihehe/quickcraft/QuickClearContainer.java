package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;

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

    void clearContainer(HandledScreen<?> screen) {
        QuickContainerLock.runForAction(QuickSlotLockAction.CLEAR_CONTAINER, () -> clearContainerWithSlotPolicy(screen));
    }

    private void clearContainerWithSlotPolicy(HandledScreen<?> screen) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.interactionManager == null) {
            return;
        }

        ScreenHandler handler = screen.getScreenHandler();
        if (!handler.getCursorStack().isEmpty()) {
            return;
        }

        for (int slotId : getContainerSlotIds(handler)) {
            Slot slot = handler.getSlot(slotId);
            if (!isVisibleSlot(slot) || isPlayerStorageSlot(slot) || QuickContainerLock.isLockedSlot(handler, slot)
                    || !slot.hasStack() || !slot.canTakeItems(client.player)) {
                continue;
            }

            client.interactionManager.clickSlot(handler.syncId, slotId, 1, SlotActionType.THROW, client.player);
        }
    }

    private List<Integer> getContainerSlotIds(ScreenHandler handler) {
        List<Slot> containerSlots = new ArrayList<>();
        for (Slot slot : handler.slots) {
            if (!isVisibleSlot(slot) || isPlayerStorageSlot(slot) || QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            containerSlots.add(slot);
        }

        containerSlots.sort(
                Comparator.comparingInt((Slot slot) -> slot.y).thenComparingInt(slot -> slot.x).thenComparingInt(
                        slot -> slot.id
                )
        );

        return containerSlots.stream().map(slot -> slot.id).toList();
    }

    private boolean isPlayerStorageSlot(Slot slot) {
        // 玩家菜单里的装备、副手和合成槽也不能被当作目标容器槽。
        return slot.inventory instanceof PlayerInventory;
    }

    private boolean isVisibleSlot(Slot slot) {
        return slot.isEnabled() && slot.x >= 0 && slot.y >= 0;
    }
}
