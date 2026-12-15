package dev.stone.solsmod.sub;

import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;

/** The Kill Stick (ops only): one hit kills, through armor, totems and resistance. */
public final class KillStick {
    public static void register(Item stick) {
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() || !player.getMainHandItem().is(stick) || !(entity instanceof LivingEntity target) || !target.isAlive()) {
                return InteractionResult.PASS;
            }
            if (entity.entityTags().contains(SubServers.NPC_TAG)) {
                return InteractionResult.PASS; // join NPCs can't be killed
            }
            if (target instanceof Player p && (p.isCreative() || p.isSpectator())) {
                return InteractionResult.PASS;
            }
            if (target instanceof Player && SubServers.lobbyMode() && SubServers.groupOf(level).equals(SubServers.LOBBY)) {
                return InteractionResult.FAIL; // no PvP in the lobby
            }
            DamageSource src = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(DamageTypes.GENERIC_KILL), player);
            target.hurtServer((ServerLevel) level, src, Float.MAX_VALUE);
            player.swing(hand, true);
            return InteractionResult.SUCCESS;
        });
    }

    private KillStick() {
    }
}
