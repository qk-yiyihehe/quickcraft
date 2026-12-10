package com.yiyihehe.quickcraft.crafting;

import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.mixin.RecipeBookScreenAccessor;
import net.minecraft.client.Minecraft;
import com.yiyihehe.quickcraft.QuickGuiAccess;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.world.inventory.Slot;

public final class QuickCraftWorkbenchAccess {
    private QuickCraftWorkbenchAccess() {}

    static void clearRecipeGhostSlots() {
        if (!(QuickClientScreenAccess.currentScreen(Minecraft.getInstance()) instanceof CraftingScreen screen)) {
            return;
        }

        clearRecipeGhostSlots(screen);
    }

    public static void clearRecipeGhostSlots(CraftingScreen screen) {
        Slot output = screen.getMenu().getSlot(QuickCraftMouseCraftLayout.OUTPUT_SLOT);
        var widget = QuickGuiAccess.findSlotWidget(screen, output);
        if (widget != null) {
            ((RecipeBookScreenAccessor) (Object) screen).quickcraft$getRecipeBook().slotClicked(widget);
        }
    }
}
