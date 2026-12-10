package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.mixin.MerchantScreenAccessor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ScrollableLayout;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;

import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public final class QuickCraftInventoryTestAccess {
    private QuickCraftInventoryTestAccess() {}

    public static Slot slot(Container container, int index, int x, int y) {
        return new Slot(container, index, x, y, Slot.Section.CONTAINER);
    }

    static void stubTradeList(MerchantScreen screen) {
        ScrollableLayout area = mock(ScrollableLayout.class);
        when(area.getHeight()).thenReturn(139);
        when(((MerchantScreenAccessor) screen).quickcraft$getTradeArea()).thenReturn(area);
    }

    public static void enableVisibilityAccess(AbstractWidget widget) {
        doCallRealMethod().when(widget).setVisible(false);
        doCallRealMethod().when(widget).setVisible(true);
        doCallRealMethod().when(widget).isVisible();
    }
}
