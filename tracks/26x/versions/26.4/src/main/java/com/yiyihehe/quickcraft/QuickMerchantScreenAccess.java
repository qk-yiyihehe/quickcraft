package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.mixin.MerchantScreenAccessor;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;

final class QuickMerchantScreenAccess {
    private QuickMerchantScreenAccess() {}

    static void setSelectedIndex(MerchantScreen screen, int index) {
        var accessor = (MerchantScreenAccessor) screen;
        accessor.quickcraft$setSelectedOfferIndex(index);
        accessor.quickcraft$setHasSelectedTrade(index >= 0);
    }

    static int scrollPixels(MerchantScreen screen, int rowHeight) {
        var area = ((MerchantScreenAccessor) screen).quickcraft$getTradeArea();
        return area == null ? 0 : (int) area.getScrollAmount();
    }

    static int listHeight(MerchantScreen screen, int rowHeightTotal) {
        var area = ((MerchantScreenAccessor) screen).quickcraft$getTradeArea();
        return area == null ? 0 : area.getHeight();
    }

    static void resetScroll(MerchantScreen screen) {
        var area = ((MerchantScreenAccessor) screen).quickcraft$getTradeArea();
        if (area != null) {
            area.setScrollAmount(0);
        }
    }

    static void refreshTradeRows(MerchantScreen screen) {
        ((MerchantScreenAccessor) screen).quickcraft$rebuildTrades();
    }
}
