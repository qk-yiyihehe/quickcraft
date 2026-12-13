package com.yiyihehe.quickcraft;

import net.minecraft.item.ItemStack;
import net.minecraft.screen.MerchantScreenHandler;
import net.minecraft.village.TradeOffer;
import net.minecraft.village.TradedItem;

/** 按原版服务端的退料、补料顺序预判锁格，两个付款栏共享同一份背包快照。 */
final class QuickTradePaymentLocks {
    // 原版交易菜单只处理 0、1 两个付款栏和 3..38 的玩家背包。
    private static final int PLAYER_START = 3;
    private static final int PLAYER_END = 39;

    private QuickTradePaymentLocks() {
    }

    static boolean needsExplicitPayments(MerchantScreenHandler handler, TradeOffer offer) {
        int end = Math.min(PLAYER_END, handler.slots.size());
        if (!QuickContainerLock.hasLockedSlotInRange(handler, PLAYER_START, end)) {
            return false;
        }

        ItemStack[] items = new ItemStack[end];
        for (int id = PLAYER_START; id < end; id++) {
            items[id] = handler.getSlot(id).getStack();
        }
        boolean cleared = true;
        for (int id = 0; id < 2; id++) {
            ItemStack payment = handler.getSlot(id).getStack().copy();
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
        var second = offer.getSecondBuyItem();
        return autofillTouchesLock(handler, items, offer.getFirstBuyItem())
                || (second.isPresent() && autofillTouchesLock(handler, items, second.get()));
    }

    private static boolean refundTouchesLock(MerchantScreenHandler handler, ItemStack[] items, ItemStack payment) {
        int empty = -1;
        for (int id = items.length - 1; id >= PLAYER_START; id--) {
            ItemStack stack = items[id];
            var slot = handler.getSlot(id);
            if (stack.isEmpty()) {
                if (empty < 0 && slot.canInsert(payment)) {
                    empty = id;
                }
                continue;
            }
            if (!payment.isStackable() || !ItemStack.areItemsAndComponentsEqual(stack, payment)) {
                continue;
            }
            int moved = Math.min(payment.getCount(), slot.getMaxItemCount(stack) - stack.getCount());
            if (moved <= 0) {
                continue;
            }
            if (QuickContainerLock.isLockedSlot(handler, id)) {
                return true;
            }
            items[id] = stack.copyWithCount(stack.getCount() + moved);
            payment.decrement(moved);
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
        items[empty] = payment.split(handler.getSlot(empty).getMaxItemCount(payment));
        return false;
    }

    private static boolean autofillTouchesLock(MerchantScreenHandler handler, ItemStack[] items, TradedItem cost) {
        ItemStack selected = ItemStack.EMPTY;
        int count = 0;
        for (int id = PLAYER_START; id < items.length; id++) {
            ItemStack stack = items[id];
            if (stack.isEmpty() || !cost.matches(stack)
                    || (!selected.isEmpty() && !ItemStack.areItemsAndComponentsEqual(stack, selected))) {
                continue;
            }
            if (QuickContainerLock.isLockedSlot(handler, id)) {
                return true;
            }
            selected = stack;
            int moved = Math.min(stack.getCount(), stack.getMaxCount() - count);
            items[id] = stack.copyWithCount(stack.getCount() - moved);
            count += moved;
            if (count >= stack.getMaxCount()) {
                break;
            }
        }
        return false;
    }
}
