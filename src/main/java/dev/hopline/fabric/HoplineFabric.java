package dev.hopline.fabric;

import dev.hopline.Hopline;
import net.fabricmc.api.ClientModInitializer;

public class HoplineFabric implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        Hopline.init("fabric");
    }
}
