package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.mixin.GuiBaseAccessor;
import com.yiyihehe.quickcraft.mixin.MalilibWidgetListAccessor;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.button.IButtonActionListener;
import fi.dy.masa.malilib.gui.widgets.WidgetListBase;
import fi.dy.masa.malilib.gui.widgets.WidgetListEntryBase;

import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

public final class QuickMalilibGuiAccess {
    private QuickMalilibGuiAccess() {}

    public static List<ButtonBase> buttons(GuiBase gui) {
        return ((GuiBaseAccessor) gui).quickcraft$getButtons();
    }

    public static void removeButtonsIf(GuiBase gui, Predicate<ButtonBase> condition) {
        buttons(gui).removeIf(condition);
    }

    public static List<? extends WidgetListEntryBase<?>> visibleEntries(WidgetListBase<?, ?> list) {
        return list instanceof MalilibWidgetListAccessor accessor ? accessor.quickcraft$getVisibleEntries() : List.of();
    }

    public static IButtonActionListener action(BiConsumer<ButtonBase, Integer> action) {
        return action::accept;
    }
}
