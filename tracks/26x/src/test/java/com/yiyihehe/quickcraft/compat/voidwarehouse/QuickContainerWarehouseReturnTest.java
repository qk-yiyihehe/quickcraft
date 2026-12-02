package com.yiyihehe.quickcraft.compat.voidwarehouse;

import com.yiyihehe.quickcraft.QuickCraftMinecraftTestBootstrap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickContainerWarehouseReturnTest {
    @Test
    void onlyTracksUnchangedOrReducedStacksInTheOriginalSlot() {
        ItemStack received = new ItemStack(Items.STONE, 20);
        assertThat(QuickContainerWarehouseReturn.isSameLeftover(received, received.copy())).isTrue();
        assertThat(QuickContainerWarehouseReturn.isSameLeftover(received, received.copyWithCount(12))).isTrue();
        assertThat(QuickContainerWarehouseReturn.isSameLeftover(received, received.copyWithCount(25))).isFalse();
        assertThat(QuickContainerWarehouseReturn.isSameLeftover(received, new ItemStack(Items.DIRT))).isFalse();
        assertThat(QuickContainerWarehouseReturn.isSameLeftover(received, ItemStack.EMPTY)).isFalse();
    }

    @Test
    void discardsSameItemWithDifferentComponents() {
        ItemStack received = new ItemStack(Items.STONE, 20);
        ItemStack named = received.copy();
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Player's stone"));
        assertThat(QuickContainerWarehouseReturn.isSameLeftover(received, named)).isFalse();
    }
}
