package com.yiyihehe.quickcraft;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickTransferCraftingLockTest {
    @Test
    void onlyEmptySlotsAndPartialStacksOfTheOutputTypeCanReceiveCraftingResults() {
        Slot slot = new Slot(new SimpleContainer(1), 0, 0, 0);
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
        Slot slot = new Slot(new SimpleContainer(1), 0, 0, 0);
        ItemStack result = new ItemStack(Items.OAK_PLANKS, 4);
        ItemStack reserve = result.copyWithCount(1);
        reserve.set(DataComponents.CUSTOM_NAME, Component.literal("Reserve"));
        slot.set(reserve);

        assertThat(QuickTransfer.couldCraftingResultUseSlot(slot, result)).isTrue();
    }
}
