package dev.aviatesounds.mixin;

import com.cappe.aviate.client.AircraftEngineSound;
import com.cappe.aviate.content.AircraftEngineBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.aviatesounds.CoolingPlayback;
import dev.aviatesounds.EnginePlayback;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = AircraftEngineSound.class, remap = false)
abstract class AircraftEngineSoundMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target =
            "Lcom/cappe/aviate/client/HatchesynthEngines;tick(Lcom/cappe/aviate/content/AircraftEngineBlockEntity;)Z"))
    private static boolean aviateSounds$playRecording(AircraftEngineBlockEntity engine, Operation<Boolean> original) {
        CoolingPlayback.tick(engine);
        return EnginePlayback.tick(engine) || original.call(engine);
    }
}
