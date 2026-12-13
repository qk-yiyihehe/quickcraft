package com.yiyihehe.quickcraft.sort;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Server Sort v1 的线协议，来源编号使用背包槽号乘以 27 加盒内槽号。 */
final class QuickCrossBoxSortServerPayloads {
    private static final int BOX_SIZE = 27;
    private static final int MAX_BOXES = 36;
    static final int MAX_CONTAINER_BOXES = 54;
    private static final int MAX_PARTS = 64;

    private QuickCrossBoxSortServerPayloads() {
    }

    record Request(QuickCrossBoxSortRequest layout) implements CustomPayload {
        static final Id<Request> ID = new Id<>(Identifier.of("serversort", "sort_v1"));
        static final PacketCodec<PacketByteBuf, Request> CODEC = CustomPayload.codecOf(Request::write, Request::read);

        private void write(PacketByteBuf buffer) {
            writeLayout(buffer, layout);
        }

        private static Request read(PacketByteBuf buffer) {
            return new Request(readLayout(buffer, MAX_BOXES));
        }

        @Override
        public Id<Request> getId() {
            return ID;
        }
    }

    record ContainerRequest(int menuId, int stateId, long slots, QuickCrossBoxSortRequest layout) implements CustomPayload {
        static final Id<ContainerRequest> ID = new Id<>(
                Identifier.of("serversort", "container_sort_v1")
        );
        static final PacketCodec<PacketByteBuf, ContainerRequest> CODEC = CustomPayload.codecOf(
                ContainerRequest::write, ContainerRequest::read
        );

        private void write(PacketByteBuf buffer) {
            buffer.writeVarInt(menuId);
            buffer.writeVarInt(stateId);
            buffer.writeLong(slots);
            writeLayout(buffer, layout);
        }

        private static ContainerRequest read(PacketByteBuf buffer) {
            return read(buffer, MAX_CONTAINER_BOXES);
        }

        private static ContainerRequest read(PacketByteBuf buffer, int maxBoxes) {
            return new ContainerRequest(
                    buffer.readVarInt(), buffer.readVarInt(), buffer.readLong(), readLayout(buffer, maxBoxes)
            );
        }

        @Override
        public Id<ContainerRequest> getId() {
            return ID;
        }
    }

    record InventoryRequest(ContainerRequest selection) implements CustomPayload {
        static final Id<InventoryRequest> ID = new Id<>(
                Identifier.of("serversort", "inventory_sort_v1")
        );
        static final PacketCodec<PacketByteBuf, InventoryRequest> CODEC = CustomPayload.codecOf(
                InventoryRequest::write, buffer -> new InventoryRequest(ContainerRequest.read(buffer, MAX_BOXES))
        );

        private void write(PacketByteBuf buffer) {
            selection.write(buffer);
        }

        @Override
        public Id<InventoryRequest> getId() {
            return ID;
        }
    }

    record ProtectedInventoryRequest(ContainerRequest selection, List<Integer> lockedCells) implements CustomPayload {
        static final Id<ProtectedInventoryRequest> ID = new Id<>(
                Identifier.of("serversort", "inventory_sort_v2")
        );
        static final PacketCodec<PacketByteBuf, ProtectedInventoryRequest> CODEC = CustomPayload.codecOf(
                ProtectedInventoryRequest::write, ProtectedInventoryRequest::read
        );

        private void write(PacketByteBuf buffer) {
            selection.write(buffer);
            lockedCells.forEach(buffer::writeVarInt);
        }

        private static ProtectedInventoryRequest read(PacketByteBuf buffer) {
            var selection = ContainerRequest.read(buffer, MAX_BOXES);
            int size = Long.bitCount(selection.slots());
            List<Integer> lockedCells = new ArrayList<>(size);
            for (int index = 0; index < size; index++) {
                lockedCells.add(buffer.readVarInt());
            }
            return new ProtectedInventoryRequest(selection, lockedCells);
        }

        @Override
        public Id<ProtectedInventoryRequest> getId() {
            return ID;
        }
    }

    static boolean canEncode(QuickCrossBoxSortRequest layout, boolean playerInventory) {
        int maxBoxes = playerInventory ? MAX_BOXES : MAX_CONTAINER_BOXES;
        return layout.targets().size() <= maxBoxes && layout.targets().stream()
                .flatMap(target -> target.slots().stream()).allMatch(cell -> cell.size() <= MAX_PARTS);
    }

    private static void writeLayout(PacketByteBuf buffer, QuickCrossBoxSortRequest layout) {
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

    private static QuickCrossBoxSortRequest readLayout(PacketByteBuf buffer, int maxBoxes) {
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

    record Result(byte status, int emptied, int remaining, int moves) implements CustomPayload {
        static final byte OK = 0;
        static final byte MISMATCH = 1;
        static final byte BUSY = 3;
        static final Id<Result> ID = new Id<>(Identifier.of("serversort", "result_v1"));
        static final PacketCodec<PacketByteBuf, Result> CODEC = CustomPayload.codecOf(Result::write, Result::read);

        private void write(PacketByteBuf buffer) {
            buffer.writeByte(status);
            buffer.writeVarInt(emptied);
            buffer.writeVarInt(remaining);
            buffer.writeVarInt(moves);
        }

        private static Result read(PacketByteBuf buffer) {
            return new Result(buffer.readByte(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt());
        }

        @Override
        public Id<Result> getId() {
            return ID;
        }
    }

    private static int readSize(PacketByteBuf buffer, int max) {
        int size = buffer.readVarInt();
        if (size < 0 || size > max) {
            throw new IllegalArgumentException("Invalid serversort v1 list length: " + size);
        }
        return size;
    }
}
