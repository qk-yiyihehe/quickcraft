package com.yiyihehe.quickcraft;

import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;

/** 按原版服务端的退料、补料顺序预判锁格，两个付款栏共享同一份背包快照。 */
final class QuickTradePaymentLocks {
    // 原版交易菜单只处理 0、1 两个付款栏和 3..38 的玩家背包。
    private static final int PLAYER_START = 3;
    private static final int PLAYER_END = 39;

    private QuickTradePaymentLocks() {
    }

    static boolean needsExplicitPayments(MerchantMenu handler, MerchantOffer offer) {
        int end = Math.min(PLAYER_END, handler.slots.size());
        if (!QuickContainerLock.hasLockedSlotInRange(handler, PLAYER_START, end)) {
            return false;
        }

        ItemStack[] items = new ItemStack[end];
        for (int id = PLAYER_START; id < end; id++) {
            items[id] = handler.getSlot(id).getItem();
        }
        boolean cleared = true;
        for (int id = 0; id < 2; id++) {
            ItemStack payment = handler.getSlot(id).getItem().copy();
            if (payment.isEmpty()) {
                continue;
            }
            int before = payment.getCount();
            if (refundTouchesLock(handler, items, payment)) {
                return true;
            }
            // 原版完全退不动时立即返回，部分退回时仍会处理下一栏，但不再补料。
            if (payment.getCount() == before) {
                return false;
            }
            cleared &= payment.isEmpty();
        }
        if (!cleared) {
            return false;
        }
        var second = offer.getItemCostB();
        return autofillTouchesLock(handler, items, offer.getItemCostA())
                || (second.isPresent() && autofillTouchesLock(handler, items, second.get()));
    }

    private static boolean refundTouchesLock(MerchantMenu handler, ItemStack[] items, ItemStack payment) {
        int empty = -1;
        for (int id = items.length - 1; id >= PLAYER_START; id--) {
            ItemStack stack = items[id];
            var slot = handler.getSlot(id);
            if (stack.isEmpty()) {
                if (empty < 0 && slot.mayPlace(payment)) {
                    empty = id;
                }
                continue;
            }
            if (!payment.isStackable() || !ItemStack.isSameItemSameComponents(stack, payment)) {
                continue;
            }
            int moved = Math.min(payment.getCount(), slot.getMaxStackSize(stack) - stack.getCount());
            if (moved <= 0) {
                continue;
            }
            if (QuickContainerLock.isLockedSlot(handler, id)) {
                return true;
            }
            items[id] = stack.copyWithCount(stack.getCount() + moved);
            payment.shrink(moved);
            if (payment.isEmpty()) {
                return false;
            }
        }
        if (empty < 0) {
            return false;
        }
        if (QuickContainerLock.isLockedSlot(handler, empty)) {
            return true;
        }
        items[empty] = payment.split(handler.getSlot(empty).getMaxStackSize(payment));
        return false;
    }

    private static boolean autofillTouchesLock(MerchantMenu handler, ItemStack[] items, ItemCost cost) {
        ItemStack selected = ItemStack.EMPTY;
        int count = 0;
        for (int id = PLAYER_START; id < items.length; id++) {
            ItemStack stack = items[id];
            if (stack.isEmpty() || !cost.test(stack)
                    || (!selected.isEmpty() && !ItemStack.isSameItemSameComponents(stack, selected))) {
                continue;
            }
            if (QuickContainerLock.isLockedSlot(handler, id)) {
                return true;
            }
            selected = stack;
            int moved = Math.min(stack.getCount(), stack.getMaxStackSize() - count);
            items[id] = stack.copyWithCount(stack.getCount() - moved);
            count += moved;
            if (count >= stack.getMaxStackSize()) {
                break;
            }
        }
        return false;
    }
}
