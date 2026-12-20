package dev.aviatesounds.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.aviatesounds.CoolingPlayback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "art.hatchette.hatchesynth.rt.Radiator", remap = false)
abstract class SynthCoolingMixin {
    @Unique
    private boolean aviateSounds$localAircraft;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void aviateSounds$rememberSynthOwner(CallbackInfo ci) {
        aviateSounds$localAircraft = CoolingPlayback.isLoadingLocalSynth();
    }

    @ModifyReturnValue(method = "ticksStep", at = @At("RETURN"))
    private double aviateSounds$replaceCoolingTicks(double ticks) {
        // just mute the metal ticking layer and leave the rest of the synth alone
        return aviateSounds$localAircraft && CoolingPlayback.hasRecording() ? 0 : ticks;
    }
}
