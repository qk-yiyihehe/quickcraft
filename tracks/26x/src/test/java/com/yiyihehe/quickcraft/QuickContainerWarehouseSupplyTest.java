package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.compat.voidwarehouse.QuickContainerWarehouseSupply;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import net.minecraft.client.Minecraft;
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

        assertThat(deficits).extracting(stack -> stack.getItem()).containsExactly(Items.STONE, Items.DIAMOND);
    }

    @Test
    void uninitialisedCooldownNeverBlocksTheFirstRequest() {
        // 旧写法 now - Long.MIN_VALUE 溢出为负数 ⇒ 永远返回 true ⇒ 一次货都不取。
        assertThat(QuickContainerWarehouseSupply.isCoolingDown(1000L, Long.MIN_VALUE)).isFalse();
        assertThat(QuickContainerWarehouseSupply.isCoolingDown(1039L, 1000L)).isTrue();
        assertThat(QuickContainerWarehouseSupply.isCoolingDown(1040L, 1000L)).isFalse();
    }

    @Test
    void successfulDeliveryDoesNotThrottleTheNextContainer() {
        // 旧写法无论成败都记 now ⇒ 下一只同类容器落在 40 tick 冷却里，用上轮余料硬填成 23 个。
        long afterSuccess = QuickContainerWarehouseSupply.finishTick(true, 1000L);
        long afterFailure = QuickContainerWarehouseSupply.finishTick(false, 1000L);
        assertThat(afterSuccess).isEqualTo(Long.MIN_VALUE);
        assertThat(afterFailure).isEqualTo(1000L);
        assertThat(QuickContainerWarehouseSupply.isCoolingDown(1001L, afterSuccess)).isFalse();
        assertThat(QuickContainerWarehouseSupply.isCoolingDown(1001L, afterFailure)).isTrue();
    }

    @Test
    void disabledSwitchNeverTouchesTheWarehouse() {
        var config = QuickCraftConfigs.ProjectionTools.USE_VOID_WAREHOUSE_FOR_CONTAINER_FILL;
        boolean previous = config.getBooleanValue();
        config.setBooleanValue(false);
        try {
            var client = mock(Minecraft.class);
            assertThat(QuickContainerWarehouseSupply.ensure(client, List.of(new ItemStack(Items.STONE, 8))))
                    .isEqualTo(QuickContainerWarehouseSupply.Result.READY);
        } finally {
            config.setBooleanValue(previous);
        }
    }
}
