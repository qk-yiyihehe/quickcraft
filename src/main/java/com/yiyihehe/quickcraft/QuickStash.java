package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.ShulkerBoxScreenHandler;
import net.minecraft.screen.slot.Slot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 一键回存：
 * - 通过工具页里的单项开关切换启用状态
 * - 对着箱子 / 末影箱 / 潜影盒右键后，把玩家背包内“容器已有种类”的同类物品尽可能放回去
 * - 完成后自动关闭界面
 */
public final class QuickStash implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ClientTickEvents.START_CLIENT_TICK.register(QuickTweakerooHoldUse.INSTANCE::tick);
        ClientTickEvents.START_CLIENT_TICK.register(QuickContainerToolSync.INSTANCE::tick);
        ClientTickEvents.END_CLIENT_TICK.register(client -> QuickContainerLock.runForAction(QuickSlotLockAction.STASH, () -> {
            QuickInventoryShulkerTools.onClientTick(client);
            QuickStashShulkerTransfer.onClientTick(client);
        }));
        QuickContainerToolSync.INSTANCE.register(QuickCraftConfigs.ContainerToolMode.QUICK_STASH, (screen, hit, status) -> {
            if (!isSupportedHandler(screen.getScreenHandler()) || QuickStashShulkerTransfer.start(screen, -1, true, hit)) {
                return false;
            }
            stashMatchingPlayerItems(screen);
            return true;
        });
    }

    private boolean isSupportedHandler(ScreenHandler handler) {
        return handler instanceof GenericContainerScreenHandler || handler instanceof ShulkerBoxScreenHandler;
    }

    /** 保持当前容器界面打开，将物品存入容器。 */
    public static void stashFromButton(HandledScreen<?> screen) {
        if (!QuickStashShulkerTransfer.start(screen, -1, false)) {
            new QuickStash().stashMatchingPlayerItems(screen);
        }
    }

    /** 保持当前容器界面打开，将物品反向转回玩家物品栏。 */
    public static void retrieveFromButton(HandledScreen<?> screen) {
        new QuickStash().retrieveContainerItems(screen);
    }

    void stashMatchingPlayerItems(HandledScreen<?> screen) {
        QuickContainerLock.runForAction(QuickSlotLockAction.STASH, () -> stashMatchingPlayerItemsWithSlotPolicy(screen));
    }

    private void stashMatchingPlayerItemsWithSlotPolicy(HandledScreen<?> screen) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.interactionManager == null) {
            return;
        }

        ScreenHandler handler = screen.getScreenHandler();
        if (!handler.getCursorStack().isEmpty()) {
            return;
        }

        List<ItemStack> containerTemplates = snapshotContainerTemplates(handler);
        if (containerTemplates.isEmpty()) {
            return;
        }

        for (int playerSlotId : getPlayerStorageSlotIds(handler)) {
            Slot slot = handler.getSlot(playerSlotId);
            if (!isPlayerStorageSlot(slot) || QuickContainerLock.isLockedSlot(handler, slot) || !slot.hasStack()
                    || !slot.canTakeItems(client.player)) {
                continue;
            }
            if (!matchesAnyTemplate(slot.getStack(), containerTemplates)) {
                continue;
            }

            QuickSlotTransfer.quickMove(
                    client,
                    handler,
                    playerSlotId,
                    target -> !isPlayerStorageSlot(target) && isVisibleSlot(target),
                    false
            );
        }
    }

    private void retrieveContainerItems(HandledScreen<?> screen) {
        QuickContainerLock.runForAction(QuickSlotLockAction.RETRIEVE, () -> retrieveContainerItemsWithSlotPolicy(screen));
    }

    private void retrieveContainerItemsWithSlotPolicy(HandledScreen<?> screen) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.interactionManager == null) {
            return;
        }

        ScreenHandler handler = screen.getScreenHandler();
        if (!handler.getCursorStack().isEmpty()) {
            return;
        }

        List<ItemStack> playerTemplates = snapshotPlayerTemplates(handler);
        if (playerTemplates.isEmpty()) {
            return;
        }

        for (Slot slot : handler.slots) {
            if (!isVisibleSlot(slot)
                    || isPlayerStorageSlot(slot)
                    || QuickContainerLock.isLockedSlot(handler, slot)
                    || !slot.hasStack()
                    || !slot.canTakeItems(client.player)
                    || !matchesAnyTemplate(slot.getStack(), playerTemplates)) {
                continue;
            }

            QuickSlotTransfer.quickMove(client, handler, slot.id, QuickSlotTransfer::isPlayerStorageSlot, true);
        }
    }

    private List<ItemStack> snapshotPlayerTemplates(ScreenHandler handler) {
        List<ItemStack> templates = new ArrayList<>();
        for (int playerSlotId : getPlayerStorageSlotIds(handler)) {
            Slot slot = handler.getSlot(playerSlotId);
            if (slot.hasStack()) {
                templates.add(slot.getStack().copyWithCount(1));
            }
        }
        return templates;
    }

    private List<ItemStack> snapshotContainerTemplates(ScreenHandler handler) {
        List<ItemStack> templates = new ArrayList<>();
        for (Slot slot : handler.slots) {
            if (!isVisibleSlot(slot) || isPlayerStorageSlot(slot) || QuickContainerLock.isLockedSlot(handler, slot)
                    || !slot.hasStack()) {
                continue;
            }
            // 锁住的容器格不参与“已有种类”判定，避免它间接决定回存结果。
            templates.add(slot.getStack().copyWithCount(1));
        }
        return templates;
    }

    private List<Integer> getPlayerStorageSlotIds(ScreenHandler handler) {
        List<Slot> playerSlots = new ArrayList<>();
        for (Slot slot : handler.slots) {
            if (!isVisibleSlot(slot) || !isPlayerStorageSlot(slot) || QuickContainerLock.isLockedSlot(handler, slot)) {
                continue;
            }
            playerSlots.add(slot);
        }

        playerSlots.sort(
                Comparator.comparingInt((Slot slot) -> slot.getIndex() >= 9 ? 0 : 1).thenComparingInt(Slot::getIndex)
                        .thenComparingInt(slot -> slot.id)
        );

        return playerSlots.stream().map(slot -> slot.id).toList();
    }

    private boolean matchesAnyTemplate(ItemStack stack, List<ItemStack> templates) {
        for (ItemStack template : templates) {
            if (ItemStack.areItemsAndComponentsEqual(stack, template)) {
                return true;
            }
        }
        return false;
    }

    private boolean isPlayerStorageSlot(Slot slot) {
        return slot.inventory instanceof net.minecraft.entity.player.PlayerInventory && slot.getIndex() >= 0 && slot
                .getIndex() < 36;
    }

    private boolean isVisibleSlot(Slot slot) {
        return slot.isEnabled() && slot.x >= 0 && slot.y >= 0;
    }
}
