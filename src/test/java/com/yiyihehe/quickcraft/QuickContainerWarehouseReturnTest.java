package com.yiyihehe.quickcraft;

import com.yiyihehe.quickcraft.compat.voidwarehouse.QuickContainerWarehouseReturn;
import com.yiyihehe.quickcraft.compat.voidwarehouse.QuickContainerWarehouseReturn.Slot;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 余料返还的两道夹子：既不能多退玩家存货，也不能把没到手的货退掉。 */
@ExtendWith(QuickCraftMinecraftTestBootstrap.class)
class QuickContainerWarehouseReturnTest {
    @Test
    void returnableIsClampedByBothLedgerAndHeldGain() {
        assertThat(QuickContainerWarehouseReturn.returnable(64, 30, 30)).isZero();
        assertThat(QuickContainerWarehouseReturn.returnable(64, 20, 30)).isZero();
        assertThat(QuickContainerWarehouseReturn.returnable(64, 50, 30)).isEqualTo(20);
        assertThat(QuickContainerWarehouseReturn.returnable(64, 90, 30)).isEqualTo(60);
    }

    @Test
    void uninitialisedActivityNeverBlocksTheFirstReturn() {
        // 旧写法 now - Long.MIN_VALUE 溢出为负数 ⇒ 永远不认为已静置 ⇒ 一件都不退。
        assertThat(QuickContainerWarehouseReturn.idleReached(1000L, Long.MIN_VALUE)).isTrue();
        assertThat(QuickContainerWarehouseReturn.idleReached(1059L, 1000L)).isFalse();
        assertThat(QuickContainerWarehouseReturn.idleReached(1060L, 1000L)).isTrue();
    }

    @Test
    void onlyWholeStacksCoveredByTheLedgerArePicked() {
        Map<String, Integer> budget = Map.of("minecraft:stone", 40);
        List<Slot> mixed = List.of(
                new Slot(0, "minecraft:stone", 64),
                new Slot(1, "minecraft:stone", 40)
        );
        assertThat(QuickContainerWarehouseReturn.plan(budget, mixed))
                .extracting(Slot::index)
                .containsExactly(1);
        assertThat(QuickContainerWarehouseReturn.plan(budget, List.of(mixed.getFirst()))).isEmpty();
    }

    @Test
    void returnListCountsDownRemainingAndCapsAtFourKinds() {
        Map<String, Integer> settled = new LinkedHashMap<>();
        settled.put("quickcraft:a", 64);
        settled.put("quickcraft:b", 64);
        settled.put("quickcraft:c", 64);
        settled.put("quickcraft:d", 64);
        settled.put("quickcraft:e", 64);

        // 实收只有 70 件：按批次数到 70 就停，不能把整格 64×5 都念出来。
        assertThat(QuickContainerWarehouseReturn.returnList(settled, 70).getString())
                .isEqualTo("quickcraft:a ×64、quickcraft:b ×6");
        // 超过 4 种就和 neko-client 一样省略，动作栏塞不下。
        assertThat(QuickContainerWarehouseReturn.returnList(settled, 500).getString())
                .isEqualTo("quickcraft:a ×64、quickcraft:b ×64、quickcraft:c ×64、quickcraft:d ×64…");
    }

    @Test
    void ledgerIsSharedAcrossDifferentItemKinds() {
        Map<String, Integer> budget = Map.of("minecraft:stone", 64, "minecraft:dirt", 32);
        List<Slot> slots = List.of(
                new Slot(3, "minecraft:dirt", 32),
                new Slot(7, "minecraft:stone", 64)
        );
        assertThat(QuickContainerWarehouseReturn.plan(budget, slots))
                .extracting(Slot::index)
                .containsExactly(3, 7);
    }
}
