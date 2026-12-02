package com.yiyihehe.quickcraft;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickTransferCraftingLockTest {
    @Test
    void doubleClickCanFillCursorBeforePickingFromLockedStacks() {
        SimpleInventory inventory = new SimpleInventory(2);
        Slot locked = new Slot(inventory, 0, 0, 0);
        Slot unlocked = new Slot(inventory, 1, 0, 0);
        locked.setStack(new ItemStack(Items.OAK_PLANKS, 64));
        unlocked.setStack(new ItemStack(Items.OAK_PLANKS, 32));

        assertThat(QuickSlotTransfer.wouldCollectLockedStack(List.of(locked, unlocked), 32, slot -> slot == locked))
                .isFalse();
        assertThat(QuickSlotTransfer.wouldCollectLockedStack(List.of(locked, unlocked), 33, slot -> slot == locked))
                .isTrue();
        locked.setStack(new ItemStack(Items.OAK_PLANKS, 8));
        assertThat(QuickSlotTransfer.wouldCollectLockedStack(List.of(locked, unlocked), 32, slot -> slot == locked))
                .isTrue();
    }

    @Test
    void lockedEmptySlotIsReachedOnlyAfterEarlierDestinationsFill() {
        SimpleInventory inventory = new SimpleInventory(5);
        List<Slot> slots = List.of(
                new Slot(inventory, 0, 0, 0),
                new Slot(inventory, 1, 0, 0),
                new Slot(inventory, 2, 0, 0),
                new Slot(inventory, 3, 0, 0),
                new Slot(inventory, 4, 0, 0)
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
        SimpleInventory inventory = new SimpleInventory(2);
        List<Slot> slots = List.of(new Slot(inventory, 0, 0, 0), new Slot(inventory, 1, 0, 0));
        ItemStack result = new ItemStack(Items.OAK_PLANKS, 4);
        slots.get(0).setStack(result.copyWithCount(60));

        assertThat(QuickTransfer.wouldQuickMoveUseLockedSlot(slots, result, 4, 0, 2, true, id -> id == 0))
                .isTrue();
        slots.get(1).setStack(result.copyWithCount(60));
        assertThat(QuickTransfer.wouldQuickMoveUseLockedSlot(slots, result, 4, 0, 2, true, id -> id == 0))
                .isFalse();
        assertThat(QuickTransfer.wouldQuickMoveUseLockedSlot(slots, result, 8, 0, 2, true, id -> id == 0))
                .isTrue();
    }

    @Test
    void onlyEmptySlotsAndPartialStacksOfTheOutputTypeCanReceiveCraftingResults() {
        Slot slot = new Slot(new SimpleInventory(1), 0, 0, 0);
        ItemStack result = new ItemStack(Items.OAK_PLANKS, 4);

        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isTrue();
        slot.setStack(new ItemStack(Items.STICK));
        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isFalse();
        slot.setStack(result.copyWithCount(result.getMaxCount()));
        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isFalse();
        slot.setStack(result.copyWithCount(3));
        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isTrue();
    }

    @Test
    void partialStackWithDifferentComponentsStillBlocksBatchMoving() {
        Slot slot = new Slot(new SimpleInventory(1), 0, 0, 0);
        ItemStack result = new ItemStack(Items.OAK_PLANKS, 4);
        ItemStack reserve = result.copyWithCount(1);
        reserve.set(DataComponentTypes.CUSTOM_NAME, Text.literal("Reserve"));
        slot.setStack(reserve);

        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isTrue();
    }
}
