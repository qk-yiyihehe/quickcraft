package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.mixin.GuiBaseAccessor;
import com.yiyihehe.quickcraft.mixin.MalilibWidgetListAccessor;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.button.IButtonActionHandler;
import fi.dy.masa.malilib.gui.widgets.WidgetListBase;
import fi.dy.masa.malilib.gui.widgets.WidgetListEntryBase;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

public final class QuickMalilibGuiAccess {
    private QuickMalilibGuiAccess() {}

    public static List<ButtonBase> buttons(GuiBase gui) {
        return ((GuiBaseAccessor) gui).quickcraft$getWidgets().stream()
                .filter(ButtonBase.class::isInstance).map(ButtonBase.class::cast).toList();
    }

    public static void removeButtonsIf(GuiBase gui, Predicate<ButtonBase> condition) {
        ((GuiBaseAccessor) gui).quickcraft$getWidgets().removeIf(
                widget -> widget instanceof ButtonBase button && condition.test(button)
        );
    }

    public static List<? extends WidgetListEntryBase<?>> visibleEntries(WidgetListBase<?, ?> list) {
        if (!(list instanceof MalilibWidgetListAccessor accessor)) {
            return List.of();
        }

        List<WidgetListEntryBase<?>> entries = new ArrayList<>();
        for (var widget : accessor.quickcraft$getListWidgets()) {
            if (widget instanceof WidgetListEntryBase<?> entry) {
                entries.add(entry);
            }
        }
        return entries;
    }

    public static IButtonActionHandler action(BiConsumer<ButtonBase, Integer> action) {
        return (button, mouseButton) -> {
            action.accept(button, mouseButton);
            return true;
        };
    }
}
