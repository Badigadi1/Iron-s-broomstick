package local.broomaddon.mixin;

import local.broomaddon.BroomLights;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.BlockLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockLightEngine.class)
abstract class BlockLightEngineMixin {
    @Inject(method = "getEmission", at = @At("RETURN"), cancellable = true)
    private void broomAddon$emission(long pos, BlockState state, CallbackInfoReturnable<Integer> result) {
        int light = BroomLights.emission(this, pos);
        if (light > result.getReturnValueI()) result.setReturnValue(light);
    }
}
