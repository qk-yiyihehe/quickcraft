package com.yiyihehe.quickcraft.crafting;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;

import java.util.function.Predicate;

public final class QuickCraftRecipeLockAccess {
    private QuickCraftRecipeLockAccess() {}

    public static long fixedBatchOutput(
            MinecraftClient client,
            ScreenHandler handler,
            QuickCraftMouseCraftLayout.Layout layout,
            ItemStack result
    ) {
        int crafts = 0;
        for (int i = 0; i < layout.gridSize(); i++) {
            ItemStack input = handler.getSlot(layout.gridSlotId(i)).getStack();
            if (input.isEmpty()) {
                continue;
            }
            // 原版会重算每次合成。只推算无返还物、所有原料会在同一轮用完的固定产物配方。
            if (!input.getItem().getRecipeRemainder().isEmpty()
                    || (crafts != 0 && crafts != input.getCount())) {
                return 0;
            }
            crafts = input.getCount();
        }
        return crafts > 0 && QuickCraftClientRecipeMatcher.hasFixedResult(client, handler, result, layout)
                ? (long) crafts * result.getCount() : 0;
    }

    public static int containerId(CraftRequestC2SPacket packet) {
        return packet.syncId();
    }

    public static Predicate<ItemStack> ingredients(MinecraftClient client, CraftRequestC2SPacket packet) {
        for (var collection : client.player.getRecipeBook().getOrderedResults()) {
            for (var recipe : collection.getAllRecipes()) {
                if (recipe.id().equals(packet.recipeId()) && recipe.craftingRequirements().isPresent()) {
                    var ingredients = recipe.craftingRequirements().get();
                    return stack -> ingredients.stream().anyMatch(ingredient -> ingredient.test(stack));
                }
            }
        }
        // 未同步或没有公开原料的配方只能使用手动放料。
        return stack -> true;
    }
}
