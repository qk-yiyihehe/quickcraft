package com.yiyihehe.quickcraft.compat.voidwarehouse;

import com.yiyihehe.quickcraft.QuickContainerCopy;
import com.yiyihehe.quickcraft.QuickCraftMinecraftTestBootstrap;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** 容器填充的仓库补料入口：开关关闭必须零影响，缺口只能取真正还缺的格子。 */
@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickContainerWarehouseSupplyTest {
    @Test
    void onlySlotsWithAnActualShortfallAreRequested() {
        var inventory = mock(Inventory.class);
        var handler = ChestMenu.threeRows(0, inventory);
        handler.getSlot(0).set(new ItemStack(Items.STONE, 3));
        handler.getSlot(1).set(new ItemStack(Items.DIRT, 1));

        List<ItemStack> deficits = QuickContainerCopy.warehouseDeficits(handler, List.of(
                new ItemStack(Items.STONE, 8),
                new ItemStack(Items.DIRT, 1),
                new ItemStack(Items.DIAMOND, 2)
        ));

        assertThat(deficits).extracting(ItemStack::getItem).containsExactly(Items.STONE, Items.DIAMOND);
        assertThat(deficits).extracting(ItemStack::getCount).containsExactly(5, 2);
    }

    @Test
    void requestsOnlyRealShortfallsForStacksTheWarehouseCanSupply() {
        ItemStack named = new ItemStack(Items.STONE, 50);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Player stock"));
        List<ItemStack> deficits = List.of(
                new ItemStack(Items.STONE, 2),
                new ItemStack(Items.STONE, 3),
                new ItemStack(Items.DIRT, 1),
                named,
                new ItemStack(Items.SHULKER_BOX)
        );

        assertThat(QuickContainerWarehouseSupply.demands(deficits, List.of(new ItemStack(Items.STONE, 5))))
                .extracting(ItemStack::getItem)
                .containsExactly(Items.DIRT);
        assertThat(QuickContainerWarehouseSupply.demands(deficits, List.of(new ItemStack(Items.STONE, 4), named)))
                .extracting(ItemStack::getItem)
                .containsExactly(Items.STONE, Items.DIRT);
    }

    @Test
    void disabledSwitchNeverTouchesTheWarehouse() {
        var config = QuickCraftConfigs.ProjectionTools.USE_VOID_WAREHOUSE_FOR_CONTAINER_FILL;
        boolean previous = config.getBooleanValue();
        config.setBooleanValue(false);
        try {
            var client = mock(Minecraft.class);
            assertThat(QuickContainerWarehouseSupply.ensure(client, null, List.of(new ItemStack(Items.STONE, 8))))
                    .isEqualTo(QuickContainerWarehouseSupply.Result.READY);
        } finally {
            config.setBooleanValue(previous);
        }
    }
}
