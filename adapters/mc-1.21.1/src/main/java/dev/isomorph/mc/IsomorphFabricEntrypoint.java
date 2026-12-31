package dev.isomorph.mc;

import net.fabricmc.api.ClientModInitializer;

public final class IsomorphFabricEntrypoint implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        IsomorphClient.init();
    }
}
