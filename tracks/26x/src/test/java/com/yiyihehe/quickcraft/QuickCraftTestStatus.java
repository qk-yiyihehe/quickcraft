package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.render.QuickCrossBoxSortStatus;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import static org.assertj.core.api.Assertions.assertThat;

public final class QuickCraftTestStatus {
    private QuickCraftTestStatus() {}

    public static void assertShownOn(Screen screen, Component message) throws ReflectiveOperationException {
        try {
            var owner = QuickCrossBoxSortStatus.class.getDeclaredField("owner");
            var current = QuickCrossBoxSortStatus.class.getDeclaredField("current");
            owner.setAccessible(true);
            current.setAccessible(true);
            assertThat(((java.lang.ref.WeakReference<?>) owner.get(null)).get()).isSameAs(screen);
            assertThat(current.get(null)).isEqualTo(message);
        } finally {
            var clear = QuickCrossBoxSortStatus.class.getDeclaredMethod("clear");
            clear.setAccessible(true);
            clear.invoke(null);
        }
    }
}
