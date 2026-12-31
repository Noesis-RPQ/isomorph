package dev.isomorph.mc.mixin;

import dev.isomorph.mc.IsomorphClient;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Scoreboard.class)
public final class ScoreboardMixin {
    @Shadow @Final private Object2ObjectMap<String, PlayerTeam> teamsByPlayer;

    @Inject(method = "getPlayersTeam", at = @At("HEAD"), cancellable = true)
    private void isomorph$emptyTeamsFastPath(String name, CallbackInfoReturnable<PlayerTeam> cir) {
        if (IsomorphClient.enabled && this.teamsByPlayer.isEmpty()) {
            cir.setReturnValue(null);
        }
    }
}
