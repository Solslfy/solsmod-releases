package dev.stone.solsmod;

import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class RodReel {
    private static final Map<UUID, RodReel.Wait> WAITING = new ConcurrentHashMap<>();

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(RodReel::tick);
    }

    public static void start(ServerPlayer player, FishingHook hook, double seconds) {
        if (hook != null) {
            long until = player.level().getServer().getTickCount() + Math.max(1L, Math.round(seconds * 20.0));
            WAITING.put(player.getUUID(), new RodReel.Wait(hook, until, false));
        }
    }

    public static boolean isWaiting(Player player) {
        if (player.level().isClientSide()) {
            return false;
        } else {
            RodReel.Wait w = WAITING.get(player.getUUID());
            return w != null && w.hook() == player.fishing && !w.hook().isRemoved();
        }
    }

    private static void tick(MinecraftServer server) {
        if (!WAITING.isEmpty()) {
            long now = server.getTickCount();

            for (Entry<UUID, RodReel.Wait> e : WAITING.entrySet()) {
                RodReel.Wait w = e.getValue();
                ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
                if (player == null || w.hook().isRemoved() || player.fishing != w.hook()) {
                    WAITING.remove(e.getKey());
                } else if (now >= w.until()) {
                    WAITING.remove(e.getKey());
                    ItemStack rod = player.getMainHandItem().is(Items.FISHING_ROD) ? player.getMainHandItem() : player.getOffhandItem();
                    w.hook().retrieve(rod);
                    player.level()
                        .playSound(
                            null,
                            player.getX(),
                            player.getY(),
                            player.getZ(),
                            SoundEvents.FISHING_BOBBER_RETRIEVE,
                            SoundSource.NEUTRAL,
                            1.0F,
                            0.4F / (player.getRandom().nextFloat() * 0.4F + 0.8F)
                        );
                    if (rod.isDamageableItem()) {
                        rod.setDamageValue(0);
                    }
                }
            }
        }
    }

    private RodReel() {
    }

    private record Wait(FishingHook hook, long until, boolean client) {
    }
}
