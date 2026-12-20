package dev.aviatesounds.mixin;

import art.hatchette.hatchesynth.mc.EngineSounds;
import art.hatchette.hatchesynth.rt.RtEngine;
import com.cappe.aviate.content.AircraftEngineBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aviatesounds.CoolingPlayback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = EngineSounds.class, remap = false)
abstract class EngineSoundsMixin {
    @WrapOperation(method = "tick(Ljava/lang/Object;Ljava/lang/String;ILnet/minecraft/world/phys/Vec3;I)Z", at = @At(value = "INVOKE", target =
            "Lart/hatchette/hatchesynth/mc/EngineSounds;load(Ljava/lang/String;)Lart/hatchette/hatchesynth/rt/RtEngine;"))
    private static RtEngine aviateSounds$markLocalSynth(String name, Operation<RtEngine> original, Object key) {
        if (key instanceof AircraftEngineBlockEntity) {
            return CoolingPlayback.loadLocalSynth(() -> original.call(name));
        }
        return original.call(name);
    }
}
