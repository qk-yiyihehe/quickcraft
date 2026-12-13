package com.yiyihehe.quickcraft.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.yiyihehe.quickcraft.config.QuickCraftConfigs.ButtonOffset;

import java.util.Map;

final class QuickButtonPositions {
    private QuickButtonPositions() {
    }

    static void read(JsonObject positions, Map<String, ButtonOffset> offsets) {
        for (Map.Entry<String, JsonElement> entry : positions.entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject offset = entry.getValue().getAsJsonObject();
            JsonElement x = offset.get("x");
            JsonElement y = offset.get("y");
            if (isNumber(x) && isNumber(y)) {
                JsonElement gap = offset.get("rowGap");
                int rowGap = isNumber(gap) ? Math.max(0, gap.getAsInt()) : 0;
                offsets.put(entry.getKey(), new ButtonOffset(x.getAsInt(), y.getAsInt(), rowGap));
            }
        }
    }

    private static boolean isNumber(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber();
    }

    static JsonObject write(Map<String, ButtonOffset> offsets) {
        JsonObject positions = new JsonObject();
        offsets.forEach((key, offset) -> {
            JsonObject value = new JsonObject();
            value.addProperty("x", offset.x());
            value.addProperty("y", offset.y());
            if (offset.rowGap() > 0) {
                value.addProperty("rowGap", offset.rowGap());
            }
            positions.add(key, value);
        });
        return positions;
    }
}
