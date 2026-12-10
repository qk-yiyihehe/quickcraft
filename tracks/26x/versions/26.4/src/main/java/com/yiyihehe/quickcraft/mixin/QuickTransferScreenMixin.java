package com.yiyihehe.quickcraft.mixin;

import com.yiyihehe.quickcraft.QuickCrossBoxSort;
import com.yiyihehe.quickcraft.QuickTransfer;
import com.yiyihehe.quickcraft.portablestorage.QuickPortableStoragePanel;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(AbstractContainerScreen.class)
public abstract class QuickTransferScreenMixin extends Screen {
    protected QuickTransferScreenMixin(Component title) {
        super(title);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        AbstractContainerScreen<?> screen = (AbstractContainerScreen<?>) (Object) this;
        return QuickCrossBoxSort.blocksInventoryInput(screen)
                || QuickPortableStoragePanel.scroll(screen, mouseX, mouseY, verticalAmount)
                || QuickTransfer.handleScrollTransfer(screen, mouseX, mouseY, verticalAmount)
                || super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }
}
