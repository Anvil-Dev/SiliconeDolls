package dev.anvilcraft.rg.sd.entity;

import com.mojang.authlib.GameProfile;
import dev.anvilcraft.rg.sd.SiliconeDollsServerRules;
import dev.anvilcraft.rg.sd.util.IServerPlayerInjector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.RemoteChatSession;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ClientDebugInfo;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.jetbrains.annotations.NotNull;

import java.util.Set;
import java.util.function.Consumer;

public class FakePlayer extends ServerPlayer {
    public Runnable fixStartingPosition = () -> {
    };
    private final boolean shadow;

    private FakePlayer(
        MinecraftServer server,
        ServerLevel level,
        GameProfile gameProfile,
        ClientInformation clientInformation,
        boolean shadow
    ) {
        super(server, level, gameProfile, clientInformation);
        this.shadow = shadow;
    }

    public static boolean createFake(
        @NotNull MinecraftServer server,
        @NotNull String username,
        @NotNull Vec3 pos,
        @NotNull Vec2 facing,
        @NotNull ServerLevel level,
        @NotNull GameType gameMode,
        boolean flying
    ) {
        return FakePlayer.createFake(
            server, username, pos, facing, level, gameMode, flying, (player) -> {
            }
        );
    }

    public static boolean createFake(
        @NotNull MinecraftServer server,
        @NotNull String username,
        @NotNull Vec3 pos,
        @NotNull Vec2 facing,
        @NotNull ServerLevel level,
        @NotNull GameType gamemode,
        boolean flying,
        @NotNull Consumer<FakePlayer> callback
    ) {
        GameProfile gameprofile = SiliconeDollsServerRules.fakePlayerUseOfflinePlayerUUID
            ? new GameProfile(UUIDUtil.createOfflinePlayerUUID(username), username)
            : server.services().profileResolver().fetchByName(username).orElse(null);
        if (gameprofile == null) {
            if (!SiliconeDollsServerRules.allowSpawningOfflinePlayers) {
                return false;
            } else {
                gameprofile = new GameProfile(UUIDUtil.createOfflinePlayerUUID(username), username);
            }
        }
        GameProfile finalGP = gameprofile;
        float yaw = facing.y, pitch = facing.x;
        server.execute(() -> {
            GameProfile current = finalGP;
            FakePlayer instance = new FakePlayer(server, level, current, ClientInformation.createDefault(), false);
            instance.fixStartingPosition = () -> instance.snapTo(pos.x, pos.y, pos.z, yaw, pitch);
            server.getPlayerList().placeNewPlayer(
                new FakeClientConnection(PacketFlow.SERVERBOUND),
                instance,
                new CommonListenerCookie(current, 0, instance.clientInformation(), false, new ClientDebugInfo(), ConnectionType.OTHER)
            );
            instance.teleportTo(level, pos.x, pos.y, pos.z, Set.of(), yaw, pitch, true);
            instance.setHealth(20.0F);
            instance.unsetRemoved();
            AttributeInstance attribute = instance.getAttribute(Attributes.STEP_HEIGHT);
            if (attribute != null) attribute.setBaseValue(0.6F);
            instance.gameMode.changeGameModeForPlayer(gamemode);
            server.getPlayerList()
                .broadcastAll(new ClientboundRotateHeadPacket(instance, (byte) (instance.yHeadRot * 256 / 360)), level.dimension());
            server.getPlayerList().broadcastAll(new ClientboundRotateHeadPacket(instance, (byte)((int)(instance.yHeadRot * 256.0F / 360.0F))), level.dimension());
            server.getPlayerList().broadcastAll(ClientboundEntityPositionSyncPacket.of(instance),  level.dimension());
            instance.entityData.set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7f);
            callback.accept(instance);
            //noinspection deprecation
            instance.getAbilities().flying = flying && instance.getAbilities().mayfly;
        });
        return true;
    }

    @SuppressWarnings("UnusedReturnValue")
    public static @NotNull FakePlayer createShadow(@NotNull ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) throw new IllegalStateException("Server is null");
        server.getPlayerList().remove(player);
        player.connection.disconnect(Component.translatable("multiplayer.disconnect.duplicate_login"));
        ServerLevel worldIn = player.level();//.getWorld(player.dimension);
        GameProfile gameprofile = player.getGameProfile();
        FakePlayer playerShadow = FakePlayer.create(server, worldIn, gameprofile, player.clientInformation(), true);
        RemoteChatSession session = player.getChatSession();
        if (session != null) playerShadow.setChatSession(session);
        server.getPlayerList().placeNewPlayer(
            new FakeClientConnection(PacketFlow.SERVERBOUND),
            playerShadow,
            new CommonListenerCookie(gameprofile, 0, player.clientInformation(), true, new ClientDebugInfo(), ConnectionType.OTHER)
        );
        playerShadow.setHealth(player.getHealth());
        playerShadow.connection.teleport(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
        playerShadow.gameMode.changeGameModeForPlayer(player.gameMode.getGameModeForPlayer());
        ((IServerPlayerInjector) playerShadow).getActionPack().copyFrom(((IServerPlayerInjector) player).getActionPack());
        AttributeInstance attribute = playerShadow.getAttribute(Attributes.STEP_HEIGHT);
        if (attribute != null) attribute.setBaseValue(0.6F);
        //noinspection resource
        server.getPlayerList()
            .broadcastAll(
                new ClientboundRotateHeadPacket(playerShadow, (byte) (player.yHeadRot * 256 / 360)),
                playerShadow.level().dimension()
            );
        server.getPlayerList()
            .broadcastAll(new ClientboundPlayerInfoUpdatePacket(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER, playerShadow));
        playerShadow.getAbilities().flying = player.getAbilities().flying;
        return playerShadow;
    }

    public static @NotNull FakePlayer create(
        MinecraftServer server,
        ServerLevel level,
        GameProfile gameProfile,
        ClientInformation clientInformation,
        boolean shadow
    ) {
        return new FakePlayer(server, level, gameProfile, clientInformation, shadow);
    }

    @SuppressWarnings("unused")
    public boolean isShadow() {
        return this.shadow;
    }

    @Override
    public void onEquipItem(@NotNull EquipmentSlot slot, @NotNull ItemStack oldItem, @NotNull ItemStack newItem) {
        if (!this.isUsingItem()) super.onEquipItem(slot, oldItem, newItem);
    }

    public void kill() {
        this.kill(Component.literal("Killed"));
    }

    public void kill(@NotNull Component reason) {
        this.shakeOff();
        if (reason.getContents() instanceof TranslatableContents text && text.getKey().equals("multiplayer.disconnect.duplicate_login")) {
            this.connection.onDisconnect(new DisconnectionDetails(reason));
        } else {
            if (this.level().getServer() == null) return;
            this.level().getServer()
                .schedule(new TickTask(
                    this.level().getServer().getTickCount(),
                    () -> this.connection.onDisconnect(new DisconnectionDetails(reason))
                ));
        }
    }

    @Override
    public void tick() {
        MinecraftServer server1 = this.level().getServer();
        if (server1 == null) return;
        if (SiliconeDollsServerRules.fakePlayerTicksLikeRealPlayer || server1.getTickCount() % 10 == 0) {
            this.connection.resetPosition();
            //noinspection resource
            this.level().getChunkSource().move(this);
        }
        try {
            super.tick();
            this.doTick();
        } catch (NullPointerException ignored) {
        }
    }

    @Override
    public void awardStat(@NotNull net.minecraft.stats.Stat<?> stat, int increment) {
        if (SiliconeDollsServerRules.fakePlayerNoScoreboardCounter) {
            return;
        }
        super.awardStat(stat, increment);
    }

    @Override
    public Component getTabListDisplayName() {
        Component styled = formatFancyName(this.getGameProfile().name());
        return styled != null ? styled : super.getTabListDisplayName();
    }

    public static Component formatFancyName(@NotNull String name) {
        String mode = SiliconeDollsServerRules.fancyFakePlayerName;
        if (mode == null || mode.equals("none")) {
            return null;
        }
        net.minecraft.ChatFormatting color = switch (mode) {
            case "aqua" -> net.minecraft.ChatFormatting.AQUA;
            case "gold" -> net.minecraft.ChatFormatting.GOLD;
            case "green" -> net.minecraft.ChatFormatting.GREEN;
            case "gray" -> net.minecraft.ChatFormatting.GRAY;
            case "light_purple" -> net.minecraft.ChatFormatting.LIGHT_PURPLE;
            default -> net.minecraft.ChatFormatting.AQUA;
        };
        return Component.literal("[Bot] ").withStyle(color).append(Component.literal(name).withStyle(net.minecraft.ChatFormatting.WHITE));
    }

    private void shakeOff() {
        if (getVehicle() instanceof Player) stopRiding();
        for (Entity passenger : getIndirectPassengers()) {
            if (passenger instanceof Player) passenger.stopRiding();
        }
    }

    @Override
    public void die(@NotNull DamageSource cause) {
        shakeOff();
        // 清除经验值
        this.setExperiencePoints(0);
        this.setExperienceLevels(0);
        // 清除速度
        this.setDeltaMovement(Vec3.ZERO);
        // 清除着火时间
        this.setRemainingFireTicks(0);
        // 清除摔落高度
        this.fallDistance = 0;
        // 清除药水效果
        this.removeAllEffects();
        super.die(cause);
        setHealth(20);
        this.foodData = new FoodData();
        kill(this.getCombatTracker().getDeathMessage());
    }

    @Override
    public @NotNull String getIpAddress() {
        return "127.0.0.1";
    }

    @Override
    public boolean allowsListing() {
        return SiliconeDollsServerRules.allowListingFakePlayers;
    }

    @Override
    public boolean isClientAuthoritative() {
        return false;
    }

    @Override
    public ServerPlayer teleport(@NotNull TeleportTransition serverLevel) {
        super.teleport(serverLevel);
        if (wonGame) {
            ServerboundClientCommandPacket p = new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN);
            connection.handleClientCommand(p);
        }

        // If above branch was taken, *this* has been removed and replaced, the new instance has been set
        // on 'our' connection (which is now theirs, but we still have a ref).
        if (connection.player.isChangingDimension()) {
            connection.player.hasChangedDimension();
        }
        return connection.player;
    }

    @Override
    public void hasChangedDimension() {
        super.hasChangedDimension();
    }
}
