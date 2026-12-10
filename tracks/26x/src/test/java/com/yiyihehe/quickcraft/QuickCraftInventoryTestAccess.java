package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.mixin.MerchantScreenAccessor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;

import static org.mockito.Mockito.when;

public final class QuickCraftInventoryTestAccess {
    private QuickCraftInventoryTestAccess() {}

    public static Slot slot(Container container, int index, int x, int y) {
        return new Slot(container, index, x, y);
    }

    static void stubTradeList(MerchantScreen screen) {
        when(((MerchantScreenAccessor) screen).quickcraft$getIndexStartOffset()).thenReturn(0);
    }

    public static void enableVisibilityAccess(AbstractWidget widget) {
    }
}
