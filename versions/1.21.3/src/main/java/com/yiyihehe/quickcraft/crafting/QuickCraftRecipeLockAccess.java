package com.yiyihehe.quickcraft.crafting;

import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.c2s.play.CraftRequestC2SPacket;

import java.util.function.Predicate;

public final class QuickCraftRecipeLockAccess {
    private QuickCraftRecipeLockAccess() {}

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
