package com.yiyihehe.quickcraft.sort;

import java.util.HashMap;
import java.util.Map;

public final class QuickCrossBoxSortSync {
    private static final Object LOCK = new Object();
    private static long revision;
    private static final Map<Integer, Update> updates = new HashMap<>();
    private static final Map<Integer, Long> contentRevisions = new HashMap<>();

    private QuickCrossBoxSortSync() {}

    public static void recordSlot(int containerId, int stateId) {
        synchronized (LOCK) {
            ++revision;
            updates.put(containerId, new Update(revision, stateId));
        }
    }

    public static void recordContent(int containerId, int stateId) {
        synchronized (LOCK) {
            ++revision;
            updates.put(containerId, new Update(revision, stateId));
            contentRevisions.put(containerId, revision);
        }
    }

    public static void clear() {
        synchronized (LOCK) {
            updates.clear();
            contentRevisions.clear();
            revision = 0;
        }
    }

    public static long revision() {
        synchronized (LOCK) {
            return revision;
        }
    }

    public static boolean contentAdvancedFor(long previousRevision, int containerId) {
        synchronized (LOCK) {
            return contentRevisions.getOrDefault(containerId, Long.MIN_VALUE) > previousRevision;
        }
    }

    public static boolean confirmedAfter(
            long previousRevision,
            int containerId,
            int previousStateId,
            int currentStateId
    ) {
        synchronized (LOCK) {
            Update update = updates.get(containerId);
            return update != null && update.revision() > previousRevision && update.stateId() != previousStateId && update
                    .stateId() == currentStateId;
        }
    }

    private record Update(long revision, int stateId) {
    }
}
