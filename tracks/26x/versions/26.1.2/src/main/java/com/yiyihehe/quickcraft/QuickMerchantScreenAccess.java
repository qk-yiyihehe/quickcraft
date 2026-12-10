package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.mixin.MerchantScreenAccessor;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;

final class QuickMerchantScreenAccess {
    private QuickMerchantScreenAccess() {}

    static void setSelectedIndex(MerchantScreen screen, int index) {
        ((MerchantScreenAccessor) screen).quickcraft$setSelectedIndex(index);
    }

    static int scrollPixels(MerchantScreen screen, int rowHeight) {
        return ((MerchantScreenAccessor) screen).quickcraft$getIndexStartOffset() * rowHeight;
    }

    static int listHeight(MerchantScreen screen, int rowHeightTotal) {
        return rowHeightTotal;
    }

    static void resetScroll(MerchantScreen screen) {
        ((MerchantScreenAccessor) screen).quickcraft$setIndexStartOffset(0);
    }

    static void refreshTradeRows(MerchantScreen screen) {
    }
}
