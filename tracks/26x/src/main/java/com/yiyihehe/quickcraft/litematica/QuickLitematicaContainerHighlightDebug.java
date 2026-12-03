package com.yiyihehe.quickcraft.litematica;

import net.minecraft.client.multiplayer.ClientLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 仅在客户端线程采样，每个窗口写一次日志，避免逐帧日志影响卡顿测量。 */
final class QuickLitematicaContainerHighlightDebug {
    private static final Logger LOGGER = LoggerFactory.getLogger("QuickCraft/ProjectionContainerHighlight");
    private static final long WINDOW_NANOS = 1_000_000_000L;

    private ClientLevel world;
    private boolean active;
    private long windowStart;
    private long lastFrame;
    private boolean scannedSinceFrame;
    private Sample sample = new Sample();

    void onTick(ClientLevel level, boolean highlighting, int candidates) {
        long now = System.nanoTime();
        if (world != level || active != highlighting) {
            // 切换世界或高亮状态时，帧间隔和计数从新的对照组开始。
            world = level;
            active = highlighting;
            windowStart = now;
            lastFrame = 0L;
            scannedSinceFrame = false;
            sample = new Sample();
        } else if (level != null && now - windowStart >= WINDOW_NANOS) {
            LOGGER.info(
                    "[投影容器高亮] active={} candidates={} windowMs={} scans={} scanSlices={} scanMaxUs={} fillTickMaxUs={} "
                            + "frames={} frameGapMaxUs={} gapAfterScanMaxUs={} renderCalls={} renderAvgUs={} renderMaxUs={}",
                    active,
                    candidates,
                    (now - windowStart) / 1_000_000L,
                    sample.scans,
                    sample.scanSlices,
                    sample.scanMax / 1_000L,
                    sample.fillTickMax / 1_000L,
                    sample.frames,
                    sample.frameGapMax / 1_000L,
                    sample.gapAfterScanMax / 1_000L,
                    sample.renderCalls,
                    sample.renderCalls > 0 ? sample.renderTotal / sample.renderCalls / 1_000L : 0L,
                    sample.renderMax / 1_000L
            );
            windowStart = now;
            sample = new Sample();
        }
    }

    void recordScanSlice(long elapsed, boolean published) {
        if (published) {
            sample.scans++;
        }
        sample.scanSlices++;
        sample.scanMax = Math.max(sample.scanMax, elapsed);
        scannedSinceFrame = true;
    }

    void recordFillTick(long elapsed) {
        sample.fillTickMax = Math.max(sample.fillTickMax, elapsed);
    }

    void recordFrame(ClientLevel level, long now) {
        if (world != level) {
            return;
        }
        sample.frames++;
        if (lastFrame != 0L) {
            long gap = now - lastFrame;
            sample.frameGapMax = Math.max(sample.frameGapMax, gap);
            if (scannedSinceFrame) {
                sample.gapAfterScanMax = Math.max(sample.gapAfterScanMax, gap);
            }
        }
        lastFrame = now;
        scannedSinceFrame = false;
    }

    void recordRender(long elapsed) {
        sample.renderCalls++;
        sample.renderTotal += elapsed;
        sample.renderMax = Math.max(sample.renderMax, elapsed);
    }

    private static final class Sample {
        private int scans;
        private int scanSlices;
        private long scanMax;
        private long fillTickMax;
        private int frames;
        private long frameGapMax;
        private long gapAfterScanMax;
        private int renderCalls;
        private long renderTotal;
        private long renderMax;
    }
}
