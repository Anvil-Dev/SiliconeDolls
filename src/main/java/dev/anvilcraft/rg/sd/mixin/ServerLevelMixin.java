package dev.anvilcraft.rg.sd.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.anvilcraft.rg.sd.SiliconeDollsServerRules;
import dev.anvilcraft.rg.sd.entity.FakePlayer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.SleepStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    @Unique
    private static List<ServerPlayer> sd$withoutFakePlayers(List<ServerPlayer> players) {
        if (!SiliconeDollsServerRules.fakePlayerExcludeSleepCount) return players;
        boolean hasFakePlayer = false;
        for (ServerPlayer player : players) {
            if (player instanceof FakePlayer) {
                hasFakePlayer = true;
                break;
            }
        }
        if (!hasFakePlayer) return players;
        List<ServerPlayer> result = new ArrayList<>(players.size());
        for (ServerPlayer player : players) {
            if (!(player instanceof FakePlayer)) result.add(player);
        }
        return result;
    }

    @WrapOperation(
        method = "updateSleepingPlayerList",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/players/SleepStatus;update(Ljava/util/List;)Z"
        )
    )
    private boolean sd$excludeFakePlayersFromUpdate(SleepStatus instance, List<ServerPlayer> players, Operation<Boolean> original) {
        return original.call(instance, sd$withoutFakePlayers(players));
    }

    @WrapOperation(
        method = "tick(Ljava/util/function/BooleanSupplier;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/players/SleepStatus;areEnoughDeepSleeping(ILjava/util/List;)Z"
        )
    )
    private boolean sd$excludeFakePlayersFromDeepSleeping(SleepStatus instance, int requiredSleepPercentage, List<ServerPlayer> players, Operation<Boolean> original) {
        return original.call(instance, requiredSleepPercentage, sd$withoutFakePlayers(players));
    }
}
