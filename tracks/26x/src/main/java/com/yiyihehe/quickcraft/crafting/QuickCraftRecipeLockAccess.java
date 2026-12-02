package com.yiyihehe.quickcraft.crafting;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;

import java.util.function.Predicate;

public final class QuickCraftRecipeLockAccess {
    private QuickCraftRecipeLockAccess() {}

    public static Predicate<ItemStack> ingredients(Minecraft client, RecipeDisplayId id) {
        for (var collection : client.player.getRecipeBook().getCollections()) {
            for (var recipe : collection.getRecipes()) {
                if (recipe.id().equals(id) && recipe.craftingRequirements().isPresent()) {
                    var ingredients = recipe.craftingRequirements().get();
                    return stack -> ingredients.stream().anyMatch(ingredient -> ingredient.test(stack));
                }
            }
        }
        // 未同步或没有公开原料的配方只能使用手动放料。
        return stack -> true;
    }
}
