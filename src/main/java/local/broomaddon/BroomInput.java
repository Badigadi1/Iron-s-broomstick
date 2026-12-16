package local.broomaddon;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public record BroomInput(byte flags) implements CustomPacketPayload {
    public static final int FORWARD = 1;
    public static final int REVERSE = 2;
    public static final int ASCEND = 4;
    public static final int DESCEND = 8;
    public static final int TURN_LEFT = 16;
    public static final int TURN_RIGHT = 32;

    public static final Type<BroomInput> TYPE = new Type<>(BroomAddon.id("flight_input"));
    private static final StreamCodec<ByteBuf, BroomInput> CODEC = StreamCodec.composite(
            ByteBufCodecs.BYTE, BroomInput::flags, BroomInput::new);

    static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("5").playToServer(TYPE, CODEC, (input, context) -> {
            if (context.player().getVehicle() instanceof BroomEntity broom
                    && broom.getFirstPassenger() == context.player()) {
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
