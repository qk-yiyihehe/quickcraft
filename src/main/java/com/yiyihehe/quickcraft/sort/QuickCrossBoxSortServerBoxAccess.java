package com.yiyihehe.quickcraft.sort;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.item.ItemStack;
import net.minecraft.component.type.ContainerComponent;

/** v1 只表示 27 格，跳过带额外内容或方块实体数据的潜影盒。 */
final class QuickCrossBoxSortServerBoxAccess {
    private QuickCrossBoxSortServerBoxAccess() {
    }

    static boolean isUnsupported(ItemStack stack) {
        return QuickCrossBoxSortInventory.isVanillaShulkerBox(stack)
                && (stack.contains(DataComponentTypes.BLOCK_ENTITY_DATA)
                    || stack.getOrDefault(DataComponentTypes.CONTAINER, ContainerComponent.DEFAULT)
                        .stream().skip(27).anyMatch(item -> !item.isEmpty()));
    }
}
