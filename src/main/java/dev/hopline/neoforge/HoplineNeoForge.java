package dev.hopline.neoforge;

import dev.hopline.Hopline;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;

@Mod(value = Hopline.MOD_ID, dist = Dist.CLIENT)
public class HoplineNeoForge {
    public HoplineNeoForge(IEventBus eventBus) {
        Hopline.init("neoforge");
    }
}
