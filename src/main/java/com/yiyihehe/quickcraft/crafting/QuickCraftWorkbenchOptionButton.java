package com.yiyihehe.quickcraft.crafting;

import com.yiyihehe.quickcraft.render.QuickButtonAccess;
import com.yiyihehe.quickcraft.render.QuickCompactIconButton;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

import java.util.function.BooleanSupplier;

/** 工作台和切石机共用的盒喷模式与产物去向按钮。 */
public final class QuickCraftWorkbenchOptionButton extends QuickCompactIconButton {
    private final Identifier offIcon;
    private final Identifier onIcon;
    private final BooleanSupplier iconState;
    private final BooleanSupplier selectedState;

    public static QuickCraftWorkbenchOptionButton mode(
            int x,
            int y,
            PressAction onPress,
            PositionKey positionKey,
            BooleanSupplier shulkerMode
    ) {
        return new QuickCraftWorkbenchOptionButton(
                x,
                y,
                net.minecraft.text.Text.translatable("quickcraft.button.workbench_mode.normal.tooltip"),
                onPress,
                positionKey,
                Identifier.of("quickcraft", "textures/gui/workbench_normal_mode.png"),
                Identifier.of("quickcraft", "textures/gui/workbench_shulker_mode.png"),
                shulkerMode,
                shulkerMode
        );
    }

    public static QuickCraftWorkbenchOptionButton output(
            int x,
            int y,
            PressAction onPress,
            PositionKey positionKey,
            BooleanSupplier shulkerMode,
            BooleanSupplier packOutput
    ) {
        return new QuickCraftWorkbenchOptionButton(
                x,
                y,
                net.minecraft.text.Text.translatable("quickcraft.button.workbench_output.disabled.tooltip"),
                onPress,
                positionKey,
                Identifier.of("quickcraft", "textures/gui/workbench_output_drop.png"),
                Identifier.of("quickcraft", "textures/gui/workbench_output_shulker.png"),
                packOutput,
                () -> shulkerMode.getAsBoolean() && packOutput.getAsBoolean()
        );
    }

    private QuickCraftWorkbenchOptionButton(
            int x,
            int y,
            net.minecraft.text.Text label,
            PressAction onPress,
            PositionKey positionKey,
            Identifier offIcon,
            Identifier onIcon,
            BooleanSupplier iconState,
            BooleanSupplier selectedState
    ) {
        super(x, y, label, onPress, positionKey);
        this.offIcon = offIcon;
        this.onIcon = onIcon;
        this.iconState = iconState;
        this.selectedState = selectedState;
    }

    @Override
    protected boolean isToggleSelected() {
        return this.selectedState.getAsBoolean();
    }

    @Override
    protected void drawIcon(DrawContext context, int x, int y, boolean hovered) {
        Identifier icon = this.iconState.getAsBoolean() ? this.onIcon : this.offIcon;
        QuickButtonAccess.drawButtonIcon(context, icon, x, y, 10, 10);
    }
}
