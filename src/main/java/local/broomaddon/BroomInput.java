package local.broomaddon;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record BroomInput(byte flags, float yaw) implements CustomPacketPayload {
    public static final int FORWARD = 1;
    public static final int REVERSE = 2;
    public static final int ASCEND = 4;
    public static final int DESCEND = 8;
    public static final int FREE_LOOK = 16;

    public static final Type<BroomInput> TYPE = new Type<>(BroomAddon.id("flight_input"));
    private static final StreamCodec<ByteBuf, BroomInput> CODEC = StreamCodec.composite(
            ByteBufCodecs.BYTE, BroomInput::flags, ByteBufCodecs.FLOAT, BroomInput::yaw, BroomInput::new);

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("3").playToServer(TYPE, CODEC, (input, context) -> {
            if (context.player().getVehicle() instanceof BroomEntity broom
                    && broom.getFirstPassenger() == context.player() && Float.isFinite(input.yaw())) {
                broom.updateInput(input);
            }
        });
    }

    boolean pressed(int key) {
        return (flags & key) != 0;
    }

    @Override
    public Type<BroomInput> type() {
        return TYPE;
    }
}
