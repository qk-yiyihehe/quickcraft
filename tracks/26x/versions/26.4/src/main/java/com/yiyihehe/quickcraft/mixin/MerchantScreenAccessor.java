package com.yiyihehe.quickcraft.mixin;

import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MerchantScreen.class)
public interface MerchantScreenAccessor {
    @Accessor("selectedOfferIndex")
    int quickcraft$getSelectedIndex();

    @Accessor("selectedOfferIndex")
    void quickcraft$setSelectedOfferIndex(int index);

    @Accessor("hasSelectedTrade")
    void quickcraft$setHasSelectedTrade(boolean selected);

    @Accessor("tradeArea")
    ScrollableLayout quickcraft$getTradeArea();

    @Invoker("tradesChanged")
    void quickcraft$rebuildTrades();
}
