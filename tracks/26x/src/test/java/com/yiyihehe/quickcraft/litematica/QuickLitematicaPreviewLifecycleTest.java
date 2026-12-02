package com.yiyihehe.quickcraft.litematica;

import com.yiyihehe.quickcraft.QuickClientScreenAccess;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs;
import fi.dy.masa.litematica.gui.GuiSchematicBrowserBase;
import fi.dy.masa.malilib.gui.GuiBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.Screen;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Mockito.when;

class QuickLitematicaPreviewLifecycleTest {
    @BeforeAll
    static void initializeMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void hiddenBrowserViewportStopsMouseInputAndKeepsPreviewTask() throws Exception {
        var gui = mock(GuiSchematicBrowserBase.class);
        var manager = QuickLitematicaPreview3D.init(gui);
        var preview = mock(QuickLitematicaPreview3D.Preview.class);
        try (var configs = mockStatic(QuickCraftConfigs.class)) {
            configs.when(QuickCraftConfigs::isLitematica3DPreviewEnabled).thenReturn(true);
            setField(manager, "current", preview);
            setField(manager, "viewSize", 80);
            var drag = getField(manager, "drag");
            var setViewport = drag.getClass().getDeclaredMethod("setViewport", int.class, int.class, int.class);
            setViewport.setAccessible(true);
            setViewport.invoke(drag, 10, 10, 80);
            assertThat(manager.mouseClicked(30, 30, 0)).isTrue();
            assertThat(manager.mouseScrolled(30, 30, 0, 1)).isTrue();

            QuickLitematicaPreview3D.render(gui, null, false, null, 10, 10, 0);

            assertThat(manager.mouseDragged(30, 30, 0, 1, 1)).isFalse();
            assertThat(manager.mouseReleased(30, 30, 0)).isFalse();
            assertThat(manager.mouseClicked(30, 30, 0)).isFalse();
            assertThat(manager.mouseScrolled(30, 30, 0, 1)).isFalse();
            assertThat(getField(manager, "current")).isSameAs(preview);
            verify(preview, never()).close();
        } finally {
            QuickLitematicaPreview3D.close(gui);
        }
    }

    @Test
    void browserMetadataRefreshUsesTheWeakOwnerImmediately() throws Exception {
        var owner = mock(Screen.class, withSettings().extraInterfaces(QuickLitematicaPreviewMetadataRefresh.class));
        var refresh = (QuickLitematicaPreviewMetadataRefresh) owner;
        var preview = mock(QuickLitematicaPreview3D.Preview.class);
        var manager = new QuickLitematicaPreview3D.Manager(owner);
        setField(manager, "current", preview);
        long generation = manager.beginPreviewImageWrite();

        var client = mock(Minecraft.class);
        try (var minecraft = mockStatic(Minecraft.class)) {
            when(Minecraft.getInstance()).thenReturn(client);
            doAnswer(invocation -> {
                ((Runnable) invocation.getArgument(0)).run();
                return null;
            }).when(client).execute(any(Runnable.class));

            manager.finishPreviewWrite(
                    preview,
                    false,
                    false,
                    generation,
                    message -> {},
                    net.minecraft.network.chat.Component.empty()
            );
        }

        verify(refresh, times(1)).quickcraft$clearPreviewMetadataCache();
        manager.close();
    }

    @Test
    void abandonedBrowserIsClosedByTheTickReaperOnce() throws Exception {
        var gui = mock(GuiSchematicBrowserBase.class);
        var manager = QuickLitematicaPreview3D.init(gui);
        var preview = mock(QuickLitematicaPreview3D.Preview.class);
        setField(manager, "current", preview);

        QuickLitematicaPreview3D.reapAbandonedManagers(mock(Screen.class));
        QuickLitematicaPreview3D.reapAbandonedManagers(mock(Screen.class));

        verify(preview, times(1)).close();
        assertThat(QuickLitematicaPreview3D.init(gui)).isNotSameAs(manager);
        QuickLitematicaPreview3D.close(gui);
    }

    @Test
    void temporaryBrowserChildAndFullscreenKeepTheManager() throws Exception {
        var gui = mock(GuiSchematicBrowserBase.class);
        var manager = QuickLitematicaPreview3D.init(gui);
        var preview = mock(QuickLitematicaPreview3D.Preview.class);
        setField(manager, "current", preview);
        var child = mock(GuiBase.class);
        when(child.getParent()).thenReturn(gui);

        QuickLitematicaPreview3D.reapAbandonedManagers(child);
        var screen = newScreen(manager, false);
        QuickLitematicaPreview3D.reapAbandonedManagers(screen);

        verify(preview, never()).close();
        QuickLitematicaPreview3D.close(gui);
        verify(preview, times(1)).close();
    }

    @Test
    void temporaryChildScreenKeepsTaskButFinalRemovalAndRepeatedCloseReleaseOnce() throws Exception {
        var preview = mock(QuickLitematicaPreview3D.Preview.class);
        var manager = new QuickLitematicaPreview3D.Manager(null);
        setField(manager, "current", preview);
        var screen = newScreen(manager, true);

        setField(screen, "temporaryChildScreen", true);
        screen.removed();
        verify(preview, never()).close();

        setField(screen, "temporaryChildScreen", false);
        screen.removed();
        screen.removed();

        verify(preview, times(1)).close();
        assertThat(getField(manager, "current")).isNull();
    }

    @Test
    void colorPickerTerminalReplacementReleasesOwnedManager() throws Exception {
        var preview = mock(QuickLitematicaPreview3D.Preview.class);
        var manager = new QuickLitematicaPreview3D.Manager(null);
        setField(manager, "current", preview);
        var screen = newScreen(manager, true);
        setField(screen, "temporaryChildScreen", true);
        Class<?> pickerClass = Class.forName(QuickLitematicaPreview3DScreen.class.getName() + "$ColorPickerScreen");
        var constructor = pickerClass.getDeclaredConstructor(QuickLitematicaPreview3DScreen.class);
        constructor.setAccessible(true);

        var client = mock(Minecraft.class);
        setField(client, "font", mock(Font.class));
        Screen picker;
        try (var minecraft = mockStatic(Minecraft.class)) {
            when(Minecraft.getInstance()).thenReturn(client);
            picker = (Screen) constructor.newInstance(screen);
        }

        picker.removed();

        verify(preview, times(1)).close();
    }

    @Test
    void colorPickerIsRetainedByReaperUntilNormalReturnThenClosesOnFinalReplacement() throws Exception {
        var gui = mock(GuiSchematicBrowserBase.class);
        var manager = QuickLitematicaPreview3D.init(gui);
        var preview = mock(QuickLitematicaPreview3D.Preview.class);
        setField(manager, "current", preview);
        var screen = newScreen(manager, false);
        var picker = newColorPicker(screen);

        QuickLitematicaPreview3D.reapAbandonedManagers(picker);
        verify(preview, never()).close();
        assertThat(getField(manager, "current")).isSameAs(preview);

        try (var screens = mockStatic(QuickClientScreenAccess.class)) {
            picker.onClose();
        }
        QuickLitematicaPreview3D.reapAbandonedManagers(screen);
        verify(preview, never()).close();
        assertThat(getField(manager, "current")).isSameAs(preview);

        QuickLitematicaPreview3D.reapAbandonedManagers(mock(Screen.class));
        verify(preview, times(1)).close();
        assertThat(getField(manager, "current")).isNull();
    }

    @Test
    void browserFullscreenRemovalDoesNotCloseTheReusedBrowserManager() throws Exception {
        var preview = mock(QuickLitematicaPreview3D.Preview.class);
        var manager = new QuickLitematicaPreview3D.Manager(null);
        setField(manager, "current", preview);
        var screen = newScreen(manager, false);

        screen.removed();

        verify(preview, never()).close();
        manager.close();
        verify(preview, times(1)).close();
    }

    @Test
    void sameBrowserGuiReusesManagerAndTheMapHoldsOnlyWeakValues() throws Exception {
        var gui = mock(GuiSchematicBrowserBase.class);
        var first = QuickLitematicaPreview3D.init(gui);

        assertThat(QuickLitematicaPreview3D.init(gui)).isSameAs(first);

        Field managersField = QuickLitematicaPreview3D.class.getDeclaredField("MANAGERS");
        managersField.setAccessible(true);
        Map<?, ?> managers = (Map<?, ?>) managersField.get(null);
        assertThat(managers.get(gui)).isInstanceOf(java.lang.ref.WeakReference.class);

        QuickLitematicaPreview3D.close(gui);
        var replacement = QuickLitematicaPreview3D.init(gui);
        assertThat(replacement).isNotSameAs(first);
        QuickLitematicaPreview3D.close(gui);
    }

    private static Screen newColorPicker(QuickLitematicaPreview3DScreen parent) throws Exception {
        Class<?> pickerClass = Class.forName(QuickLitematicaPreview3DScreen.class.getName() + "$ColorPickerScreen");
        var constructor = pickerClass.getDeclaredConstructor(QuickLitematicaPreview3DScreen.class);
        constructor.setAccessible(true);
        var client = mock(Minecraft.class);
        setField(client, "font", mock(Font.class));
        try (var minecraft = mockStatic(Minecraft.class)) {
            when(Minecraft.getInstance()).thenReturn(client);
            Screen picker = (Screen) constructor.newInstance(parent);
            setField(picker, "minecraft", client);
            return picker;
        }
    }

    private static QuickLitematicaPreview3DScreen newScreen(
            QuickLitematicaPreview3D.Manager manager,
            boolean closeManagerOnExit
    ) {
        var client = mock(Minecraft.class);
        try {
            setField(client, "font", mock(Font.class));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
        try (var minecraft = mockStatic(Minecraft.class)) {
            when(Minecraft.getInstance()).thenReturn(client);
            return new QuickLitematicaPreview3DScreen(null, "test", manager, closeManagerOnExit);
        }
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                field.set(target, value);
                return;
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object getField(Object target, String name) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }
}
