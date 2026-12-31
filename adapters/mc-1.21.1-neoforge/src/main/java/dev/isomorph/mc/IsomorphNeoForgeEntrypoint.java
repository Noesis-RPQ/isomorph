package dev.isomorph.mc;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;

@Mod(value = "isomorph", dist = Dist.CLIENT)
public final class IsomorphNeoForgeEntrypoint {
    public IsomorphNeoForgeEntrypoint() {
        IsomorphClient.init();
    }
}
