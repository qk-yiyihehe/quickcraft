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
    private static final int MAX_PARTS = 64;

    private QuickCrossBoxSortServerPayloads() {
    }

    record Request(QuickCrossBoxSortRequest layout) implements CustomPacketPayload {
        static final Type<Request> ID = new Type<>(Identifier.fromNamespaceAndPath("serversort", "sort_v1"));
        static final StreamCodec<FriendlyByteBuf, Request> CODEC = CustomPacketPayload.codec(Request::write, Request::read);

        static boolean canEncode(QuickCrossBoxSortRequest layout) {
            return layout.targets().size() <= MAX_BOXES && layout.targets().stream()
                    .flatMap(target -> target.slots().stream()).allMatch(cell -> cell.size() <= MAX_PARTS);
        }

        private void write(FriendlyByteBuf buffer) {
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

        private static Request read(FriendlyByteBuf buffer) {
            int size = readSize(buffer, MAX_BOXES);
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
            return new Request(new QuickCrossBoxSortRequest(0, List.of(), targets, splits));
        }

        @Override
        public Type<Request> type() {
            return ID;
        }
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
