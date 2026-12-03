package com.yiyihehe.quickcraft.crafting;

import com.yiyihehe.quickcraft.QuickContainerLock;

import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.ContainerInput;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 盒喷的产物装盒策略。目标盒选择不受格子锁影响。
 */
final class QuickCraftWorkbenchShulkerOutput {
    private QuickCraftWorkbenchShulkerOutput() {}

    static int takeBox(Minecraft client, AbstractContainerMenu handler, ItemStack output) {
        if (client.player == null || client.gameMode == null || !handler.getCarried().isEmpty() || output.isEmpty()
                || isShulkerBox(output)) {
            return -1;
        }

        Slot target = findBox(handler, output);
        if (target == null) {
            target = splitEmptyBox(client, handler);
        }
        if (target == null) {
            return -1;
        }

        client.gameMode.handleContainerInput(
                handler.containerId,
                target.index,
                0,
                ContainerInput.PICKUP,
                client.player
        );
        if (isSingleShulker(handler.getCarried()) && getCapacity(handler.getCarried(), output) >= output.getCount()) {
            return target.index;
        }
        if (!handler.getCarried().isEmpty() && !target.hasItem()) {
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    target.index,
                    0,
                    ContainerInput.PICKUP,
                    client.player
            );
        }
        return -1;
    }

    static boolean storeOnce(Minecraft client, AbstractContainerMenu handler, int outputSlotId, ItemStack output) {
        if (client.player == null
                || client.gameMode == null
                || !handler.getSlot(outputSlotId).hasItem()
                || !ItemStack.isSameItemSameComponents(handler.getSlot(outputSlotId).getItem(), output)
                || getCapacity(handler.getCarried(), output) < output.getCount()) {
            return false;
        }

        int capacityBefore = getCapacity(handler.getCarried(), output);
        client.gameMode.handleContainerInput(handler.containerId, outputSlotId, 1, ContainerInput.PICKUP, client.player);
        return getCapacity(handler.getCarried(), output) < capacityBefore;
    }

    static boolean returnBox(Minecraft client, AbstractContainerMenu handler, int sourceSlotId) {
        if (handler.getCarried().isEmpty()) {
            return true;
        }
        if (client.player == null || client.gameMode == null || sourceSlotId < 0 || sourceSlotId >= handler.slots.size()
                || handler.getSlot(sourceSlotId).hasItem()) {
            return false;
        }
        client.gameMode.handleContainerInput(
                handler.containerId,
                sourceSlotId,
                0,
                ContainerInput.PICKUP,
                client.player
        );
        return handler.getCarried().isEmpty();
    }

    static boolean isShulkerBox(ItemStack stack) {
        return stack.getItem() instanceof BlockItem blockItem && blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    static int getCapacity(ItemStack shulker, ItemStack output) {
        if (!isSingleShulker(shulker) || output.isEmpty() || isShulkerBox(output)) {
            return 0;
        }

        return QuickCraftWorkbenchShulkerContents.get(shulker).capacity(output);
    }

    static int calculateCapacity(int maxStackSize, int usedSlots, int matchingStackCapacity) {
        return Math.max(0, matchingStackCapacity) + Math.max(0, 27 - usedSlots) * Math.max(0, maxStackSize);
    }

    private static Slot findBox(AbstractContainerMenu handler, ItemStack output) {
        Slot emptyCandidate = null;
        for (Slot slot : getPlayerStorageSlots(handler)) {
            if (!slot.hasItem() || slot.getItem().getCount() != 1 || !isShulkerBox(slot.getItem())) {
                continue;
            }
            QuickCraftWorkbenchShulkerContents.Contents contents = QuickCraftWorkbenchShulkerContents.get(
                    slot.getContainerSlot(),
                    slot.getItem()
            );
            boolean outputOnly = contents.containsOnly(output);
            int priority = outputBoxContentPriority(
                    contents.count() == 0,
                    outputOnly,
                    outputOnly && contents.capacity(output) >= output.getCount()
            );
            if (priority == 0) {
                return slot;
            }
            if (priority == 1 && emptyCandidate == null) {
                emptyCandidate = slot;
            }
        }
        return emptyCandidate;
    }

    private static Slot splitEmptyBox(Minecraft client, AbstractContainerMenu handler) {
        List<Slot> slots = getPlayerStorageSlots(handler);
        Slot source = null;
        for (Slot slot : slots) {
            if (slot.getItem().getCount() > 1 && isShulkerBox(slot.getItem()) && slot.mayPickup(client.player)
                    && QuickCraftWorkbenchShulkerContents.get(slot.getContainerSlot(), slot.getItem()).count() == 0) {
                source = slot;
                break;
            }
        }
        if (source == null) {
            return null;
        }

        ItemStack original = source.getItem().copy();
        for (Slot target : slots) {
            if (target.hasItem() || !target.mayPlace(original)) {
                continue;
            }
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    source.index,
                    0,
                    ContainerInput.PICKUP,
                    client.player
            );
            if (source.hasItem() || handler.getCarried().getCount() != original.getCount() || !ItemStack
                    .isSameItemSameComponents(handler.getCarried(), original)) {
                return null;
            }
            // 普通右键会被 QuickShulker 当作拆包；右键拖拽只在空格放一个空盒。
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    -999,
                    AbstractContainerMenu.getQuickcraftMask(0, 1),
                    ContainerInput.QUICK_CRAFT,
                    client.player
            );
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    target.index,
                    AbstractContainerMenu.getQuickcraftMask(1, 1),
                    ContainerInput.QUICK_CRAFT,
                    client.player
            );
            client.gameMode.handleContainerInput(
                    handler.containerId,
                    -999,
                    AbstractContainerMenu.getQuickcraftMask(2, 1),
                    ContainerInput.QUICK_CRAFT,
                    client.player
            );
            if (!source.hasItem() && ItemStack.isSameItemSameComponents(handler.getCarried(), original)) {
                client.gameMode.handleContainerInput(
                        handler.containerId,
                        source.index,
                        0,
                        ContainerInput.PICKUP,
                        client.player
                );
            }
            if (handler.getCarried().isEmpty()
                    && source.getItem().getCount() == original.getCount() - 1
                    && ItemStack.isSameItemSameComponents(source.getItem(), original)
                    && isSingleShulker(target.getItem())
                    && ItemStack.isSameItemSameComponents(target.getItem(), original)) {
                return target;
            }
            return null;
        }
        return null;
    }

    static int outputBoxContentPriority(boolean empty, boolean outputOnly, boolean enoughCapacity) {
        if (!outputOnly || !enoughCapacity) {
            return -1;
        }
        return empty ? 1 : 0;
    }

    private static boolean isSingleShulker(ItemStack stack) {
        return stack.getCount() == 1 && isShulkerBox(stack);
    }

    private static List<Slot> getPlayerStorageSlots(AbstractContainerMenu handler) {
        List<Slot> slots = new ArrayList<>();
        for (Slot slot : handler.slots) {
            if (slot.container instanceof Inventory && slot.getContainerSlot() >= 0 && slot
                    .getContainerSlot() < Inventory.INVENTORY_SIZE && slot.isActive() && !QuickContainerLock.hasCustomizedLock(handler, slot)) {
                slots.add(slot);
            }
        }
        // 工作台界面中主背包（9..35）位于快捷栏上方，优先从那里取产物盒，避免占用常用快捷栏。
        slots.sort(
                Comparator.comparingInt((Slot slot) -> outputBoxScanPriority(slot.getContainerSlot())).thenComparingInt(
                        Slot::getContainerSlot
                ).thenComparingInt(slot -> slot.index)
        );
        return slots;
    }

    static int outputBoxScanPriority(int inventoryIndex) {
        if (inventoryIndex >= 9 && inventoryIndex < Inventory.INVENTORY_SIZE) {
            return 0;
        }
        if (inventoryIndex >= 0 && inventoryIndex < 9) {
            return 1;
        }
        return 2;
    }
}
