package com.yiyihehe.quickcraft;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickTransferCraftingLockTest {
    @Test
    void doubleClickCanFillCursorBeforePickingFromLockedStacks() {
        SimpleContainer inventory = new SimpleContainer(2);
        Slot locked = QuickCraftInventoryTestAccess.slot(inventory, 0, 0, 0);
        Slot unlocked = QuickCraftInventoryTestAccess.slot(inventory, 1, 0, 0);
        locked.set(new ItemStack(Items.OAK_PLANKS, 64));
        unlocked.set(new ItemStack(Items.OAK_PLANKS, 32));

        assertThat(QuickSlotTransfer.wouldCollectLockedStack(List.of(locked, unlocked), 32, slot -> slot == locked))
                .isFalse();
        assertThat(QuickSlotTransfer.wouldCollectLockedStack(List.of(locked, unlocked), 33, slot -> slot == locked))
                .isTrue();
        locked.set(new ItemStack(Items.OAK_PLANKS, 8));
        assertThat(QuickSlotTransfer.wouldCollectLockedStack(List.of(locked, unlocked), 32, slot -> slot == locked))
                .isTrue();
    }

    @Test
    void lockedEmptySlotIsReachedOnlyAfterEarlierDestinationsFill() {
        SimpleContainer inventory = new SimpleContainer(5);
        List<Slot> slots = List.of(
                QuickCraftInventoryTestAccess.slot(inventory, 0, 0, 0),
                QuickCraftInventoryTestAccess.slot(inventory, 1, 0, 0),
                QuickCraftInventoryTestAccess.slot(inventory, 2, 0, 0),
                QuickCraftInventoryTestAccess.slot(inventory, 3, 0, 0),
                QuickCraftInventoryTestAccess.slot(inventory, 4, 0, 0)
        );
        ItemStack result = new ItemStack(Items.OAK_PLANKS, 4);

        assertThat(QuickTransfer.wouldQuickMoveUseLockedSlot(slots, result, 256, 0, 5, true, id -> id == 0))
                .isFalse();
        assertThat(QuickTransfer.wouldQuickMoveUseLockedSlot(slots, result, 257, 0, 5, true, id -> id == 0))
                .isTrue();
        assertThat(QuickTransfer.wouldQuickMoveUseLockedSlot(slots, result, 1, 0, 5, false, id -> id == 0))
                .isTrue();
    }

    @Test
    void matchingLockedStackIsConsideredBeforeAnEarlierEmptySlot() {
        SimpleContainer inventory = new SimpleContainer(2);
        List<Slot> slots = List.of(QuickCraftInventoryTestAccess.slot(inventory, 0, 0, 0), QuickCraftInventoryTestAccess.slot(inventory, 1, 0, 0));
        ItemStack result = new ItemStack(Items.OAK_PLANKS, 4);
        slots.get(0).set(result.copyWithCount(60));

        assertThat(QuickTransfer.wouldQuickMoveUseLockedSlot(slots, result, 4, 0, 2, true, id -> id == 0))
                .isTrue();
        slots.get(1).set(result.copyWithCount(60));
        assertThat(QuickTransfer.wouldQuickMoveUseLockedSlot(slots, result, 4, 0, 2, true, id -> id == 0))
                .isFalse();
        assertThat(QuickTransfer.wouldQuickMoveUseLockedSlot(slots, result, 8, 0, 2, true, id -> id == 0))
                .isTrue();
    }

    @Test
    void onlyEmptySlotsAndPartialStacksOfTheOutputTypeCanReceiveCraftingResults() {
        Slot slot = QuickCraftInventoryTestAccess.slot(new SimpleContainer(1), 0, 0, 0);
        ItemStack result = new ItemStack(Items.OAK_PLANKS, 4);

        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isTrue();
        slot.set(new ItemStack(Items.STICK));
        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isFalse();
        slot.set(result.copyWithCount(result.getMaxStackSize()));
        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isFalse();
        slot.set(result.copyWithCount(3));
        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isTrue();
    }

    @Test
    void partialStackWithDifferentComponentsStillBlocksBatchMoving() {
        Slot slot = QuickCraftInventoryTestAccess.slot(new SimpleContainer(1), 0, 0, 0);
        ItemStack result = new ItemStack(Items.OAK_PLANKS, 4);
        ItemStack reserve = result.copyWithCount(1);
        reserve.set(DataComponents.CUSTOM_NAME, Component.literal("Reserve"));
        slot.set(reserve);

        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isTrue();
    }
}
