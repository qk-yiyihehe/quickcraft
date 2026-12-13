package com.yiyihehe.quickcraft.sort;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server Sort v1 的线协议，来源编号使用背包槽号乘以 27 加盒内槽号。 */
final class QuickCrossBoxSortServerPayloads {
    private static final int BOX_SIZE = 27;
    private static final int MAX_BOXES = 36;
    static final int MAX_CONTAINER_BOXES = 54;
    private static final int MAX_PARTS = 64;

    private QuickCrossBoxSortServerPayloads() {
    }

    record Request(QuickCrossBoxSortRequest layout) implements CustomPacketPayload {
        static final Type<Request> ID = new Type<>(Identifier.fromNamespaceAndPath("serversort", "sort_v1"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = CustomPacketPayload.codec(Request::write, Request::read);

        private void write(FriendlyByteBuf buffer) {
            writeLayout(buffer, layout);
        }

        private static Request read(FriendlyByteBuf buffer) {
            return new Request(readLayout(buffer, MAX_BOXES));
        }

        @Override
        public Type<Request> type() {
            return ID;
        }
    }

    record ContainerRequest(int menuId, int stateId, long slots, QuickCrossBoxSortRequest layout) implements CustomPacketPayload {
        static final Type<ContainerRequest> ID = new Type<>(
                Identifier.fromNamespaceAndPath("serversort", "container_sort_v1")
        );
        static final StreamCodec<FriendlyByteBuf, ContainerRequest> CODEC = CustomPacketPayload.codec(
                ContainerRequest::write, ContainerRequest::read
        );

        private void write(FriendlyByteBuf buffer) {
            buffer.writeVarInt(menuId);
            buffer.writeVarInt(stateId);
            buffer.writeLong(slots);
            writeLayout(buffer, layout);
        }

        private static ContainerRequest read(FriendlyByteBuf buffer) {
            return read(buffer, MAX_CONTAINER_BOXES);
        }

        private static ContainerRequest read(FriendlyByteBuf buffer, int maxBoxes) {
            return new ContainerRequest(
                    buffer.readVarInt(), buffer.readVarInt(), buffer.readLong(), readLayout(buffer, maxBoxes)
            );
        }

        @Override
        public Type<ContainerRequest> type() {
            return ID;
        }
    }

    record InventoryRequest(ContainerRequest selection) implements CustomPacketPayload {
        static final Type<InventoryRequest> ID = new Type<>(
                Identifier.fromNamespaceAndPath("serversort", "inventory_sort_v1")
        );
        static final StreamCodec<FriendlyByteBuf, InventoryRequest> CODEC = CustomPacketPayload.codec(
                InventoryRequest::write, buffer -> new InventoryRequest(ContainerRequest.read(buffer, MAX_BOXES))
        );

        private void write(FriendlyByteBuf buffer) {
            selection.write(buffer);
        }

        @Override
        public Type<InventoryRequest> type() {
            return ID;
        }
    }

    record ProtectedInventoryRequest(ContainerRequest selection, List<Integer> lockedCells) implements CustomPacketPayload {
        static final Type<ProtectedInventoryRequest> ID = new Type<>(
                Identifier.fromNamespaceAndPath("serversort", "inventory_sort_v2")
        );
        static final StreamCodec<FriendlyByteBuf, ProtectedInventoryRequest> CODEC = CustomPacketPayload.codec(
                ProtectedInventoryRequest::write, ProtectedInventoryRequest::read
        );

        private void write(FriendlyByteBuf buffer) {
            selection.write(buffer);
            lockedCells.forEach(buffer::writeVarInt);
        }

        private static ProtectedInventoryRequest read(FriendlyByteBuf buffer) {
            var selection = ContainerRequest.read(buffer, MAX_BOXES);
            int size = Long.bitCount(selection.slots());
            List<Integer> lockedCells = new ArrayList<>(size);
            for (int index = 0; index < size; index++) {
                lockedCells.add(buffer.readVarInt());
            }
            return new ProtectedInventoryRequest(selection, lockedCells);
        }

        @Override
        public Type<ProtectedInventoryRequest> type() {
            return ID;
        }
    }

    static boolean canEncode(QuickCrossBoxSortRequest layout, boolean playerInventory) {
        int maxBoxes = playerInventory ? MAX_BOXES : MAX_CONTAINER_BOXES;
        return layout.targets().size() <= maxBoxes && layout.targets().stream()
                .flatMap(target -> target.slots().stream()).allMatch(cell -> cell.size() <= MAX_PARTS);
    }

    private static void writeLayout(FriendlyByteBuf buffer, QuickCrossBoxSortRequest layout) {
        Map<Integer, Integer> splits = new HashMap<>();
        for (var split : layout.splits()) {
            splits.put(split.targetSlot(), split.sourceSlot());
        }
        buffer.writeVarInt(layout.targets().size());
        for (var target : layout.targets()) {
            buffer.writeVarInt(target.inventorySlot());
            buffer.writeVarInt(splits.getOrDefault(target.inventorySlot(), -1) + 1);
            for (var cell : target.slots()) {
                buffer.writeVarInt(cell.size());
                for (var source : cell) {
                    buffer.writeVarInt(source.index());
                    buffer.writeVarInt(source.amount());
                }
            }
        }
    }

    private static QuickCrossBoxSortRequest readLayout(FriendlyByteBuf buffer, int maxBoxes) {
        int size = readSize(buffer, maxBoxes);
        List<QuickCrossBoxSortRequest.Target> targets = new ArrayList<>(size);
        List<QuickCrossBoxSortSpares.Spare> splits = new ArrayList<>();
        for (int box = 0; box < size; box++) {
            int target = buffer.readVarInt();
            int source = buffer.readVarInt() - 1;
            if (source >= 0) {
                splits.add(new QuickCrossBoxSortSpares.Spare(source, target));
            }
            List<List<QuickCrossBoxSortRequest.Source>> cells = new ArrayList<>(BOX_SIZE);
            for (int cell = 0; cell < BOX_SIZE; cell++) {
                int parts = readSize(buffer, MAX_PARTS);
                List<QuickCrossBoxSortRequest.Source> contributions = new ArrayList<>(parts);
                for (int part = 0; part < parts; part++) {
                    contributions.add(new QuickCrossBoxSortRequest.Source(buffer.readVarInt(), buffer.readVarInt()));
                }
                cells.add(contributions);
            }
            targets.add(new QuickCrossBoxSortRequest.Target(target, cells));
        }
        return new QuickCrossBoxSortRequest(0, List.of(), targets, splits);
    }

    record Result(byte status, int emptied, int remaining, int moves) implements CustomPacketPayload {
        static final byte OK = 0;
        static final byte MISMATCH = 1;
        static final byte BUSY = 3;
        static final Type<Result> ID = new Type<>(Identifier.fromNamespaceAndPath("serversort", "result_v1"));
        static final StreamCodec<FriendlyByteBuf, Result> CODEC = CustomPacketPayload.codec(Result::write, Result::read);

        private void write(FriendlyByteBuf buffer) {
            buffer.writeByte(status);
            buffer.writeVarInt(emptied);
            buffer.writeVarInt(remaining);
            buffer.writeVarInt(moves);
        }

        private static Result read(FriendlyByteBuf buffer) {
            return new Result(buffer.readByte(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
        }

        @Override
        public Type<Result> type() {
            return ID;
        }
    }

    private static int readSize(FriendlyByteBuf buffer, int max) {
        int size = buffer.readVarInt();
        if (size < 0 || size > max) {
            throw new IllegalArgumentException("Invalid serversort v1 list length: " + size);
        }
        return size;
    }
}
