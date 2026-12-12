package dev.stone.solsmod.guardian;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeConfig;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.SolsMod;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffectUtil;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

public class ElderGuardianBlockEntity extends BlockEntity {
    private int timer;
    private boolean forceNext;

    public ElderGuardianBlockEntity(BlockPos pos, BlockState state) {
        super(SolsMod.ELDER_GUARDIAN_BE, pos, state);
    }

    void pulseNow() {
        this.timer = 0;
        this.forceNext = true;
        if (this.level instanceof ServerLevel sl) {
            serverTick(sl, this.worldPosition, this.getBlockState(), this);
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, ElderGuardianBlockEntity be) {
        if (level instanceof ServerLevel sl) {
            OrbitalStrikeConfig cfg = OrbitalStrikeWemmbuMod.getConfig();
            double radius = cfg.getGuardianRadius();
            Vec3 center = Vec3.atCenterOf(pos);
            if (state.getValue(ElderGuardianBlock.POWERED) && cfg.isGuardianClearOnLeave()) {
                for (ServerPlayer p : sl.players()) {
                    if (p.position().closerThan(center, radius)) {
                        GuardianFatigue.covered(p, sl.getGameTime());
                    }
                }
            }

            if (state.getValue(ElderGuardianBlock.POWERED) && --be.timer <= 0) {
                be.timer = 5;
                List<ServerPlayer> hit;
                if (be.forceNext) {
                    be.forceNext = false;
                    hit = new ArrayList<>();

                    for (ServerPlayer px : sl.players()) {
                        if (px.isAlive() && !px.isSpectator() && !px.getAbilities().invulnerable && px.position().closerThan(center, radius)) {
                            px.addEffect(new MobEffectInstance(MobEffects.MINING_FATIGUE, 6000, 2));
                            hit.add(px);
                        }
                    }
                } else {
                    hit = MobEffectUtil.addEffectToPlayersAround(sl, null, center, radius, new MobEffectInstance(MobEffects.MINING_FATIGUE, 6000, 2), 1200);
                }

                for (ServerPlayer pxx : hit) {
                    GuardianFatigue.gave(pxx);
                    pxx.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.GUARDIAN_ELDER_EFFECT, 1.0F));
                }
            }

            if (cfg.isShowRadiusGuardian() && level.getGameTime() % 8L == 0L) {
                showRadius(sl, center, radius, state.getValue(ElderGuardianBlock.POWERED));
            }
        }
    }

    private static void showRadius(ServerLevel level, Vec3 c, double r, boolean powered) {
        DustParticleOptions dust = new DustParticleOptions(powered ? 3080191 : 10132122, powered ? 2.2F : 1.8F);
        double step = Math.toRadians(r < 10.0 ? 30.0 : 15.0);
        double spacing = Math.max(0.6, r / 70.0);
        List<Vec3> pts = new ArrayList<>();

        for (double lat = (-Math.PI / 2) + step; lat < 1.5707953267948966; lat += step) {
            double ringR = r * Math.cos(lat);
            double y = r * Math.sin(lat);
            int n = Math.max(8, (int)((Math.PI * 2) * ringR / spacing));

            for (int i = 0; i < n; i++) {
                double a = (Math.PI * 2) * i / n;
                pts.add(new Vec3(c.x + ringR * Math.cos(a), c.y + y, c.z + ringR * Math.sin(a)));
            }
        }

        int n = Math.max(8, (int)(Math.PI * r / spacing));

        for (double lon = 0.0; lon < 6.283184307179586; lon += step) {
            for (int i = 1; i < n; i++) {
                double lat = (-Math.PI / 2) + Math.PI * i / n;
                pts.add(new Vec3(c.x + r * Math.cos(lat) * Math.cos(lon), c.y + r * Math.sin(lat), c.z + r * Math.cos(lat) * Math.sin(lon)));
            }
        }

        for (ServerPlayer p : level.players()) {
            if (!(p.position().distanceTo(c) > r + 64.0)) {
                for (Vec3 v : pts) {
                    if (p.distanceToSqr(v) <= 4096.0) {
                        level.sendParticles(p, dust, true, true, v.x, v.y, v.z, 1, 0.0, 0.0, 0.0, 0.0);
                    }
                }
            }
        }
    }
}
