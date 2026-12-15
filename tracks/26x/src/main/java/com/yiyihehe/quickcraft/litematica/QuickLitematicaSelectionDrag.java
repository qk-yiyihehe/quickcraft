package com.yiyihehe.quickcraft.litematica;

import com.yiyihehe.quickcraft.QuickSlidePath;
import net.minecraft.client.gui.screens.Screen;

public final class QuickLitematicaSelectionDrag {
    private static QuickLitematicaSelectionDrag active;

    private final Screen screen;
    private final boolean selected;
    private final SelectionTarget target;
    private final Runnable refresh;
    private final QuickSlidePath path;
    private boolean changed;

    private QuickLitematicaSelectionDrag(
            Screen screen,
            int mouseX,
            int mouseY,
            boolean selected,
            SelectionTarget target,
            Runnable refresh
    ) {
        this.screen = screen;
        this.path = new QuickSlidePath(mouseX, mouseY);
        this.selected = selected;
        this.target = target;
        this.refresh = refresh;
    }

    static void start(
            Screen screen,
            int mouseX,
            int mouseY,
            boolean selected,
            SelectionTarget target,
            Runnable refresh
    ) {
        active = new QuickLitematicaSelectionDrag(screen, mouseX, mouseY, selected, target, refresh);
    }

    public static void stop() {
        active = null;
    }

    public static void move(Screen screen, double mouseX, double mouseY) {
        var drag = active;
        if (drag == null) {
            return;
        }
        if (drag.screen != screen || !QuickLitematicaMaterialGui.controlDown() || !QuickLitematicaContainerReplacements
                .enabled()) {
            stop();
            return;
        }

        drag.changed = false;
        drag.path.move(mouseX, mouseY, (x, y) -> drag.changed |= drag.target.setSelected(x, y, drag.selected));
        if (drag.changed) {
            drag.refresh.run();
        }
    }

    @FunctionalInterface
    interface SelectionTarget {
        boolean setSelected(int mouseX, int mouseY, boolean selected);
    }
}
