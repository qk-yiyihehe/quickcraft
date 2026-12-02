package com.yiyihehe.quickcraft.litematica;

import net.minecraft.client.MinecraftClient;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;

final class QuickLitematicaEasyPlaceAccess {
    private QuickLitematicaEasyPlaceAccess() {}

    static void swingHandIfSuccess(MinecraftClient client, Hand hand, ActionResult result) {
        if (result instanceof ActionResult.Success success
                && success.swingSource() == ActionResult.SwingSource.CLIENT) {
            client.player.swingHand(hand);
        }
    }
}
