package dev.aviatesounds;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;

@Mod(value = EngineSoundsAddon.ID, dist = Dist.CLIENT)
public final class EngineSoundsAddon {
    public static final String ID = "aviate_better_engine_sounds";

    public EngineSoundsAddon(IEventBus modBus) {
        modBus.addListener(this::registerSounds);
    }

    private void registerSounds(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener(new EngineRecordings());
    }
}
