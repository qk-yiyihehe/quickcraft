package com.yiyihehe.quickcraft.sort;

import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

/** v1 只表示 27 格，跳过带额外内容或方块实体数据的潜影盒。 */
final class QuickCrossBoxSortServerBoxAccess {
    private QuickCrossBoxSortServerBoxAccess() {
    }

    static boolean isUnsupported(ItemStack stack) {
        return QuickCrossBoxSortInventory.isVanillaShulkerBox(stack)
                && (stack.has(DataComponents.BLOCK_ENTITY_DATA)
                    || stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY)
                        .allItemsCopyStream().skip(27).anyMatch(item -> !item.isEmpty()));
    }
}
