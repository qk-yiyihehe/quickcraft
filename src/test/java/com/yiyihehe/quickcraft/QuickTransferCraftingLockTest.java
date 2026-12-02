package com.yiyihehe.quickcraft;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.inventory.SimpleInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickTransferCraftingLockTest {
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
