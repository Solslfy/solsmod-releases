package dev.stone.solsmod.sub;

import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.PacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundChangeGameModePacket;
import net.minecraft.network.protocol.game.ServerboundContainerButtonClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerSlotStateChangedPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundMoveVehiclePacket;
import net.minecraft.network.protocol.game.ServerboundPaddleBoatPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemFromBlockPacket;
import net.minecraft.network.protocol.game.ServerboundPickItemFromEntityPacket;
import net.minecraft.network.protocol.game.ServerboundPlaceRecipePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundRenameItemPacket;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.network.protocol.game.ServerboundSetBeaconPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundSpectatorActionPacket;
import net.minecraft.network.protocol.game.ServerboundTeleportToEntityPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

/**
 * A frozen player can only look around, fall down and talk: what their game sends about anything else is thrown away
 * before it does something, so a changed game can't get out of it. Staff can still teleport them; pearls can't.
 */
public final class Freeze {
    private static final Identifier ID = Identifier.fromNamespaceAndPath("solsmod", "frozen");
    private static final double NEAR = 0.05;

    public static boolean is(ServerPlayer p) {
        ModRecords.Person r = ModRecords.get(p.getUUID());
        return r != null && r.frozen;
    }

    static void start(ServerPlayer p) {
        p.closeContainer();
        p.stopRiding();
        p.stopFallFlying();
        p.stopUsingItem();
        if (p.isSleeping()) {
            p.stopSleepInBed(true, true);
        }
        keep(p);
    }

    static void stop(ServerPlayer p) {
        for (Holder<Attribute> a : Set.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH)) {
            var on = p.getAttribute(a);
            if (on != null) {
                on.removeModifier(ID);
            }
        }
    }

    /** So their own game doesn't try to walk either. Never saved with the player; a respawn or another sub server takes it away. */
    static void keep(ServerPlayer p) {
        for (Holder<Attribute> a : Set.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH)) {
            var on = p.getAttribute(a);
            if (on != null && !on.hasModifier(ID)) {
                on.addTransientModifier(new AttributeModifier(ID, -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
        }
        if (p.isPassenger()) {
            p.stopRiding();
        }
        if (p.level().getServer().getTickCount() % 40 == 0) {
            p.sendOverlayMessage(Component.literal("You're frozen. Stay here, staff want to talk to you.").withStyle(ChatFormatting.AQUA));
        }
    }

    /** True when this shouldn't be done because whoever sent it is frozen. On the server's thread, for every packet. */
    public static boolean stops(PacketListener listener, Packet<?> packet) {
        if (!(listener instanceof ServerGamePacketListenerImpl game) || !is(game.player)) {
            return false;
        }
        switch (packet) {
            case ServerboundMovePlayerPacket m -> move(game, m);
            // the game already showed it: it takes that back when it hears the server is done with it
            case ServerboundPlayerActionPacket a -> undo(game, a.getSequence());
            case ServerboundUseItemOnPacket u -> undo(game, u.getSequence());
            case ServerboundUseItemPacket u -> undo(game, u.getSequence());
            case ServerboundContainerClickPacket c -> game.player.containerMenu.sendAllDataToRemote();
            case ServerboundSetCreativeModeSlotPacket c -> game.player.inventoryMenu.sendAllDataToRemote();
            case ServerboundMoveVehiclePacket x -> { }
            case ServerboundPaddleBoatPacket x -> { }
            case ServerboundPlayerCommandPacket x -> { }
            case ServerboundInteractPacket x -> { }
            case ServerboundAttackPacket x -> { }
            case ServerboundContainerButtonClickPacket x -> { }
            case ServerboundContainerSlotStateChangedPacket x -> { }
            case ServerboundPlaceRecipePacket x -> { }
            case ServerboundRenameItemPacket x -> { }
            case ServerboundSelectTradePacket x -> { }
            case ServerboundSetBeaconPacket x -> { }
            case ServerboundPickItemFromBlockPacket x -> { }
            case ServerboundPickItemFromEntityPacket x -> { }
            case ServerboundTeleportToEntityPacket x -> { }
            case ServerboundSpectatorActionPacket x -> { }
            case ServerboundChangeGameModePacket x -> { }
            default -> {
                return false;
            }
        }
        return true;
    }

    private static void undo(ServerGamePacketListenerImpl game, int sequence) {
        game.ackBlockChangesUpTo(sequence);
        game.player.inventoryMenu.sendAllDataToRemote();
    }

    /** They look where they want and fall, but stay on their spot. A game that thinks it's somewhere else is put back. */
    private static void move(ServerGamePacketListenerImpl game, ServerboundMovePlayerPacket m) {
        ServerPlayer p = game.player;
        double x = p.getX();
        double y = p.getY();
        double z = p.getZ();
        double wantsY = m.getY(y);
        boolean away = !(Math.abs(m.getX(x) - x) < NEAR && Math.abs(m.getZ(z) - z) < NEAR && wantsY - y < NEAR);
        double to = wantsY < y ? wantsY : y;
        game.handleMovePlayer(new ServerboundMovePlayerPacket.PosRot(x, to, z, m.getYRot(p.getYRot()), m.getXRot(p.getXRot()), m.isOnGround(), m.horizontalCollision()));
        game.resetFlyingTicks();
        if (away && !p.isDeadOrDying() && p.level().getServer().getTickCount() % 4 == 0) {
            game.teleport(new PositionMoveRotation(p.position(), Vec3.ZERO, 0.0F, 0.0F), Relative.ROTATION);
        }
    }

    private Freeze() {
    }
}
