package com.yiyihehe.quickcraft.compat.voidwarehouse;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Consumer;

/** 沿用 Carpet Neko Addition 注册的编解码器，避免同一通道出现两种包类型。 */
record VoidWarehouseTransfer(Identifier channel, Constructor<? extends CustomPacketPayload> request) {
    static final int OK = 0;

    private static final Logger LOGGER = LoggerFactory.getLogger(VoidWarehouseTransfer.class);
    private static final String PAYLOAD_PACKAGE = "neko.voidwarehouse.restock.";

    static VoidWarehouseTransfer load(String channel, String payloadName) {
        try {
            var type = Class.forName(PAYLOAD_PACKAGE + payloadName + "Payload").asSubclass(CustomPacketPayload.class);
            return new VoidWarehouseTransfer(
                    Identifier.fromNamespaceAndPath("carpet_neko_addition", channel),
                    type.getConstructor(int.class, List.class)
            );
        } catch (ReflectiveOperationException | ClassCastException | LinkageError exception) {
            LOGGER.warn("无法接入虚空仓库通道 {}", channel, exception);
            return null;
        }
    }

    boolean canSend() {
        return ClientPlayNetworking.canSend(channel);
    }

    boolean send(int nonce, List<?> arguments) {
        try {
            ClientPlayNetworking.send(request.newInstance(nonce, arguments));
            return true;
        } catch (ReflectiveOperationException | IllegalArgumentException | IllegalStateException exception) {
            LOGGER.warn("发送虚空仓库请求失败 {}", channel, exception);
            return false;
        }
    }

    boolean registerResult(String payloadName, boolean hasCount, Consumer<Result> receiver) {
        var id = new CustomPacketPayload.Type<CustomPacketPayload>(Identifier.fromNamespaceAndPath(
                channel.getNamespace(),
                channel.getPath() + "_result"
        ));
        // printer 等客户端可能先注册同一接收器。Fabric 每条通道只允许一个接收器。
        if (ClientPlayNetworking.getGlobalReceivers().contains(id.id())) {
            return false;
        }
        try {
            Class<?> type = Class.forName(PAYLOAD_PACKAGE + payloadName + "ResultPayload");
            Method nonce = type.getMethod("nonce");
            Method status = type.getMethod("status");
            Method count = hasCount ? type.getMethod("returned") : null;
            return ClientPlayNetworking.registerGlobalReceiver(id, (payload, context) -> {
                try {
                    type.cast(payload);
                    receiver.accept(new Result(
                            (int) nonce.invoke(payload),
                            (int) status.invoke(payload),
                            count == null ? 0 : (int) count.invoke(payload)
                    ));
                } catch (ReflectiveOperationException | ClassCastException exception) {
                    LOGGER.warn("读取虚空仓库回执失败 {}", channel, exception);
                }
            });
        } catch (ReflectiveOperationException | IllegalArgumentException | LinkageError exception) {
            LOGGER.warn("无法接入虚空仓库回执 {}", channel, exception);
            return false;
        }
    }

    record Result(int nonce, int status, int count) {
    }
}
