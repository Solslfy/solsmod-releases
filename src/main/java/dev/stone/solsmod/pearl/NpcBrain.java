package dev.stone.solsmod.pearl;

import com.mojang.serialization.Codec;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.assistant.Assistant;
import dev.stone.solsmod.assistant.AssistantPlayer;
import dev.stone.solsmod.mixin.EntityFlagInvoker;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.Map.Entry;
import java.util.function.ToDoubleFunction;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.golem.AbstractGolem;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AirBlock;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class NpcBrain {
    private static final double WALK_SPEED = 0.216;
    private static final double RUN_SPEED = 0.281;
    private static final double WANDER_RADIUS = 8.0;
    private static final double SIGHT = 16.0;
    /** Chungie mode: how far away NPCs see and chase a player. */
    private static final double HUNT_RANGE = 32.0;
    /** While a chungie NPC hits a player, see NpcPeacefulDamageMixin. */
    private static boolean hunting;
    /** Chungie mode: how far from the player the front ring stands (they hit from 2.8), how far apart the rings are, and the room each gets in one. */
    private static final double FIRST_RING = 2.0;
    private static final double RING_GAP = 1.2;
    private static final double RING_SPACE = 1.2;
    private static final Map<LivingEntity, NpcBrain.State> NPCS = new WeakHashMap<>();
    /** The NPCs this tick is about: all of them, or in a crowd the ones that aren't resting. */
    private static Map<LivingEntity, NpcBrain.State> NOW = NPCS;
    /** Everyone in NPCS who isn't a Pearl Drop NPC (the assistant). */
    /** Worlds where NPCs eat, heal and build. */
    private static final Set<ServerLevel> LIVELY = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private static final Set<LivingEntity> TRACKED = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    private static final Map<LivingEntity, Integer> ATTACKERS = new HashMap<>();
    private static final int PATH_BUDGET = 12;
    private static int pathBudget;
    private static final Map<LivingEntity, Integer> SLOT = new HashMap<>();
    private static final Map<UUID, NpcPath.Field> FIELDS = new HashMap<>();
    private static final Map<UUID, NpcPath.Field> FIELDS_NEXT = new HashMap<>();
    private static final Map<LivingEntity, Integer> GROUP = new HashMap<>();
    private static final int PER_V = 10;
    private static final Map<UUID, double[]> HEADINGS = new HashMap<>();
    private static final Vec3 OWNER = new Vec3(Double.NaN, Double.NaN, Double.NaN);
    public static final AttachmentType<Integer> FOOD = AttachmentRegistry.createPersistent(Identifier.fromNamespaceAndPath("solsmod", "npc_food"), Codec.INT);
    private static final BlockState COBBLE = Blocks.COBBLESTONE.defaultBlockState();
    static final Set<Item> JUNK = Set.of(
        Items.DIRT,
        Items.COBBLESTONE,
        Items.COBBLED_DEEPSLATE,
        Items.NETHERRACK,
        Items.ANDESITE,
        Items.DIORITE,
        Items.GRANITE,
        Items.TUFF,
        Items.STONE,
        Items.DEEPSLATE,
        Items.BLACKSTONE,
        Items.END_STONE
    );

    private static boolean elytra(LivingEntity bot, LivingEntity owner) {
        boolean assistant = bot instanceof ServerPlayer;
        if (!assistant && !bot.getItemBySlot(EquipmentSlot.CHEST).has(DataComponents.GLIDER)) {
            return false;
        } else {
            ServerLevel level = (ServerLevel)bot.level();
            double fx = owner.getX() - bot.getX();
            double fz = owner.getZ() - bot.getZ();
            double flat = Math.sqrt(fx * fx + fz * fz);
            boolean ownerFlying = owner.isFallFlying();
            if (assistant && owner instanceof Player op && op.getAbilities().flying) {
                ServerPlayer sp = (ServerPlayer)bot;
                if (!sp.getAbilities().mayfly || !sp.getAbilities().flying) {
                    sp.getAbilities().mayfly = true;
                    sp.getAbilities().flying = true;
                    sp.onUpdateAbilities();
                }

                if (bot.isFallFlying()) {
                    setGliding(bot, false);
                }

                Vec3 side = owner.getLookAngle().multiply(1.0, 0.0, 1.0).normalize().yRot((float) (Math.PI / 2)).scale(2.5);
                Vec3 spot = owner.position().add(side).add(0.0, 0.3, 0.0);
                Vec3 go = spot.subtract(bot.position());
                double gl = go.length();
                bot.setDeltaMovement(gl < 0.3 ? Vec3.ZERO : go.scale(Math.min(1.0, Math.max(0.2, gl * 0.25)) / gl));
                lookAt(bot, owner.getEyePosition());
                bot.fallDistance = 0.0;
                return true;
            } else {
                if (assistant && ((ServerPlayer)bot).getAbilities().flying && !(owner instanceof Player op2 && op2.getAbilities().flying)) {
                    ServerPlayer spx = (ServerPlayer)bot;
                    spx.getAbilities().flying = false;
                    spx.getAbilities().mayfly = spx.isCreative() || spx.isSpectator();
                    spx.onUpdateAbilities();
                    bot.fallDistance = 0.0;
                }

                double groundY = floorY(level, bot.getX(), bot.getZ(), bot.getY());
                double height = bot.getY() - groundY;
                if (bot.isFallFlying()) {
                    bot.fallDistance = 0.0;
                    if (bot.isInWater() || bot.onGround() || !ownerFlying && flat < 6.0 && height < 1.6) {
                        setGliding(bot, false);
                        bot.fallDistance = 0.0;
                        stop(bot);
                        return false;
                    }
                } else if (flat <= 24.0 && !ownerFlying
                    || bot.isInWater()
                    || bot.isPassenger()
                    || !ownerFlying && Math.abs(owner.getY() - bot.getY()) < 3.0 && flat <= 32.0) {
                    return false;
                }

                ItemStack chest = bot.getItemBySlot(EquipmentSlot.CHEST);
                if (assistant && !chest.is(Items.ELYTRA)) {
                    ServerPlayer spx = (ServerPlayer)bot;
                    ItemStack wings = new ItemStack(Items.ELYTRA);
                    wings.set(DataComponents.UNBREAKABLE, Unit.INSTANCE);
                    if (!chest.isEmpty() && !spx.getInventory().add(chest.copy())) {
                        spx.drop(chest.copy(), false);
                    }

                    bot.setItemSlot(EquipmentSlot.CHEST, wings);
                }

                if (!bot.isFallFlying()) {
                    if (bot.onGround()) {
                        bot.setDeltaMovement(bot.getDeltaMovement().x, 0.9, bot.getDeltaMovement().z);
                    } else if (bot.getDeltaMovement().y < 0.1) {
                        setGliding(bot, true);
                        level.playSound(null, bot.getX(), bot.getY(), bot.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 0.6F, 1.0F);
                    }

                    return true;
                } else {
                    Vec3 v = bot.getDeltaMovement();
                    double speed;
                    Vec3 dest;
                    if (ownerFlying) {
                        Vec3 look = owner.getLookAngle();
                        dest = owner.position().subtract(look.scale(4.0)).add((bot.getId() % 5 - 2) * 1.5, 1.0, 0.0);
                        speed = Math.max(0.8, Math.min(2.6, owner.getDeltaMovement().length() + bot.position().distanceTo(dest) * 0.15));
                    } else if (flat > 18.0) {
                        dest = new Vec3(owner.getX(), Math.max(owner.getY() + 6.0, groundY + 8.0), owner.getZ());
                        speed = Math.min(2.0, Math.max(1.0, flat / 12.0));
                    } else {
                        double side = Math.max(1.0, flat);
                        double lx = owner.getX() - fx / side * 2.0;
                        double lz = owner.getZ() - fz / side * 2.0;
                        double ly = owner.onGround() ? owner.getY() : floorY(level, lx, lz, owner.getY());
                        dest = new Vec3(lx, ly + 0.2, lz);
                        double above = bot.getY() - ly;
                        speed = flat < 6.0 && above > 2.0 ? 0.45 : Math.max(0.35, Math.min(1.0, flat / 10.0));
                    }

                    Vec3 dir = dest.subtract(bot.position());
                    double dist = dir.length();
                    if (dist < 0.5) {
                        dir = new Vec3(v.x, 0.0, v.z);
                    }

                    dir = dir.lengthSqr() < 1.0E-6 ? new Vec3(0.0, -0.1, 0.0) : dir.normalize();
                    Vec3 want = dir.scale(speed);
                    double vy = Math.max(-0.45, want.y);
                    double hx = want.x;
                    double hz = want.z;
                    double hl = Math.sqrt(hx * hx + hz * hz);
                    if (hl > 0.001) {
                        double reach = Math.max(6.0, Math.min(28.0, speed * 12.0));

                        for (double ahead = 2.0; ahead <= reach; ahead += 3.0) {
                            double ax = bot.getX() + hx / hl * ahead;
                            double az = bot.getZ() + hz / hl * ahead;
                            double top = floorY(level, ax, az, bot.getY() + 24.0);
                            double clearance = !(flat > 18.0) && !ownerFlying ? 1.2 : 3.0;
                            if (bot.getY() < top + clearance) {
                                double close = 1.0 - ahead / (reach + 1.0);
                                vy = Math.max(vy, 0.45 + 0.6 * close);
                                want = want.scale(0.85 - 0.5 * close);
                                break;
                            }
                        }
                    }

                    if (bot.horizontalCollision) {
                        vy = 0.7;
                        want = want.scale(0.3);
                    }

                    Vec3 next = new Vec3(v.x + (want.x - v.x) * 0.35, v.y + (vy - v.y) * 0.4, v.z + (want.z - v.z) * 0.35);
                    bot.setDeltaMovement(next);
                    float yaw = (float)(Mth.atan2(next.z, next.x) * (180.0 / Math.PI)) - 90.0F;
                    float pitch = (float)(-Mth.atan2(next.y, Math.sqrt(next.x * next.x + next.z * next.z)) * (180.0 / Math.PI));
                    bot.setYRot(yaw);
                    bot.setYHeadRot(yaw);
                    bot.setYBodyRot(yaw);
                    bot.setXRot(pitch);
                    NpcBrain.State st = NPCS.get(bot);
                    if (st != null) {
                        st.lookTick = bot.tickCount;
                    }

                    if (bot.tickCount % 10 == 0 && speed > 1.2) {
                        level.sendParticles(ParticleTypes.FIREWORK, bot.getX(), bot.getY(), bot.getZ(), 2, 0.1, 0.1, 0.1, 0.02);
                    }

                    return true;
                }
            }
        }
    }

    private static boolean creativeFlying(LivingEntity e) {
        return e instanceof Player p && p.getAbilities().flying;
    }

    private static double floorY(ServerLevel level, double x, double z, double fromY) {
        MutableBlockPos m = new MutableBlockPos(Mth.floor(x), Mth.floor(fromY), Mth.floor(z));

        for (int i = 0; i < 48 && m.getY() > level.getMinY(); i++) {
            BlockState st = level.getBlockState(m);
            if (!st.getCollisionShape(level, m).isEmpty() || !st.getFluidState().isEmpty()) {
                return m.getY() + 1.0;
            }

            m.move(0, -1, 0);
        }

        return fromY - 48.0;
    }

    private static int needed(LivingEntity t) {
        if (t instanceof Player) {
            return 3;
        } else {
            double toughness = t.getMaxHealth() + t.getArmorValue() * 2.0;
            return (int)Math.max(1.0, Math.min(60.0, Math.ceil(toughness / 20.0)));
        }
    }

    private static boolean wants(LivingEntity t, NpcBrain.State s) {
        return s.target == t || ATTACKERS.getOrDefault(t, 0) < needed(t);
    }

    private static void claim(LivingEntity t, NpcBrain.State s) {
        if (s.target != t) {
            s.target = t;
            ATTACKERS.merge(t, 1, Integer::sum);
        }
    }

    private static void setGliding(LivingEntity e, boolean on) {
        if (e instanceof Player p) {
            if (on) {
                p.startFallFlying();
            } else {
                p.stopFallFlying();
            }
        } else {
            ((EntityFlagInvoker)e).solsmod$setSharedFlag(7, on);
        }
    }

    /** Whether the hit that's happening right now is by an NPC hunting a player (chungie mode). */
    public static boolean huntingHit() {
        return hunting;
    }

    public static void track(LivingEntity e, UUID owner) {
        NpcBrain.State s = new NpcBrain.State();
        s.home = e.position();
        s.owner = owner;
        NPCS.put(e, s);
        TRACKED.add(e);
    }

    public static void untrack(LivingEntity e) {
        NPCS.remove(e);
        TRACKED.remove(e);
    }

    public static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Mannequin m && m.entityTags().contains("solsmod_npc")) {
                NpcBrain.State s = new NpcBrain.State();
                s.home = m.position();
                s.idleTicks = level.getRandom().nextInt(60);
                s.owner = ownerOf(m);
                NPCS.put(m, s);
                NpcDrops.loaded(level, m);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity instanceof Mannequin m) {
                NPCS.remove(m);
            }
        });
        ServerTickEvents.END_LEVEL_TICK.register(NpcBrain::tick);
    }

    /** How many NPCs are loaded, in every world. */
    static int loaded() {
        return NPCS.size();
    }

    /** Whether this NPC is mining or building, or still has blocks of its own to clear away. */
    static boolean hasWork(Mannequin m) {
        NpcBrain.State s = NPCS.get(m);
        return s != null && (s.job != null || s.build != null || !s.pillars.isEmpty());
    }

    /** An NPC of a crowd rested this long (ticks): it healed meanwhile like one that ticks (see hunger). */
    public static void healed(Mannequin npc, long ticks) {
        long times = ticks / 80;
        if (times > 0 && npc.isAlive() && npc.getHealth() < npc.getMaxHealth() && LIVELY.contains(npc.level()) && food(npc) >= 18) {
            npc.heal(times);
        }
    }

    /** Resting NPCs of a crowd don't join a build by themselves: takes as many as it still needs. */
    private static void fillBuilders(ServerLevel level) {
        for (NpcBuild.Plan plan : NpcBuild.PLANS.values()) {
            if (plan.level != level || plan.tasks.isEmpty()) {
                continue;
            }
            int missing = plan.workers <= 0 ? Integer.MAX_VALUE : plan.workers - workersOn(plan);
            for (Entry<LivingEntity, NpcBrain.State> e : NPCS.entrySet()) {
                if (missing <= 0) {
                    break;
                }
                NpcBrain.State s = e.getValue();
                if (e.getKey() instanceof Mannequin m && m.level() == level && m.isAlive() && s.build == null && s.job == null && plan.owner.equals(s.owner)) {
                    s.build = plan;
                    missing--;
                    ((NpcCrowd.Member) m).solsmod$happened();
                }
            }
        }
    }

    private static void tick(ServerLevel level) {
        NpcPath.beginTick();
        try {
            tickNpcs(level);
        } finally {
            NpcPath.endTick();
        }
    }

    private static void tickNpcs(ServerLevel level) {
        pathBudget = 12;
        NpcPath.nodesLeft = 5000;
        ATTACKERS.clear();
        String mode = OrbitalStrikeWemmbuMod.getConfig().getNpcBehavior();
        boolean shields = OrbitalStrikeWemmbuMod.getConfig().isNpcSmartShield();
        NpcCrowd.setBusy(level, !mode.equals("idle") || shields);
        boolean lively = !mode.equals("idle") || shields || Assistant.enabled();
        if (lively) {
            LIVELY.add(level);
        } else {
            LIVELY.remove(level);
        }
        // in a crowd the resting ones are left alone: only those that ticked just now, and players' assistants
        NOW = NPCS;
        if (NpcCrowd.on()) {
            Map<LivingEntity, NpcBrain.State> awake = new LinkedHashMap<>();
            for (LivingEntity e : NpcCrowd.takeAwake(level)) {
                NpcBrain.State st = NPCS.get(e);
                if (st == null) {
                    continue;
                }
                if (!(e instanceof Mannequin m) || mode.equals("idle") || NpcCrowd.needed(m)) {
                    awake.put(e, st);
                } else {
                    // too many to all walk and fight at once: this one isn't among the nearest, so it stops where it is
                    st.target = null;
                    st.path = null;
                    e.stopUsingItem();
                    e.setSprinting(false);
                    e.setJumping(false);
                    Vec3 v = e.getDeltaMovement();
                    e.setDeltaMovement(v.x * 0.5, v.y, v.z * 0.5);
                }
            }
            for (LivingEntity e : TRACKED) {
                NpcBrain.State st = NPCS.get(e);
                if (st != null) {
                    awake.put(e, st);
                }
            }
            NOW = awake;
            if (lively && level.getGameTime() % 40 == 0) {
                fillBuilders(level);
            }
        }

        if (!NOW.isEmpty() && lively) {
            for (NpcBrain.State st : NOW.values()) {
                if (st.target != null && st.target.isAlive()) {
                    ATTACKERS.merge(st.target, 1, Integer::sum);
                }
            }

            Map<UUID, List<LivingEntity>> formation = new HashMap<>();
            SLOT.clear();
            GROUP.clear();

            for (Entry<LivingEntity, NpcBrain.State> e : NOW.entrySet()) {
                LivingEntity m = e.getKey();
                if (m instanceof Mannequin && m.level() == level && m.isAlive() && !m.isRemoved() && e.getValue().owner != null) {
                    formation.computeIfAbsent(e.getValue().owner, kx -> new ArrayList<>()).add(m);
                }
            }

            formation.values().forEach(list -> {
                list.sort(Comparator.comparing(Entity::getUUID));

                for (int i = 0; i < list.size(); i++) {
                    SLOT.put(list.get(i), i);
                    GROUP.put(list.get(i), list.size());
                }
            });
            boolean chungie = mode.equals("chungie");
            if (chungie) {
                surround(level);
            } else {
                crowd(level, false);
            }
            updateFields(level);
            Entry<LivingEntity, NpcBrain.State>[] all = NOW.entrySet().toArray(new Entry[0]);
            int start = all.length == 0 ? 0 : Math.floorMod(level.getGameTime() * 7L, all.length);

            for (int k = 0; k < all.length; k++) {
                Entry<LivingEntity, NpcBrain.State> ex = all[(start + k) % all.length];
                LivingEntity npc = ex.getKey();
                if (npc.level() == level && npc.isAlive() && !npc.isRemoved()) {
                    NpcBrain.State s = ex.getValue();
                    if (PortalDrop.stillFlying(npc)) {
                        continue; // shot out of a portal: let it fly until it lands
                    }
                    if (s.owner == null && npc.tickCount % 20 == 0) {
                        s.owner = ownerOf(npc);
                    }

                    if (!chungie) {
                        s.ringOf = null;
                    }

                    if (s.cooldown > 0) {
                        s.cooldown--;
                    }

                    hunger(level, npc, s);
                    if (!s.pillars.isEmpty() && npc.tickCount % 5 == 0) {
                        expirePillars(level, npc, s);
                        LivingEntity own = s.owner == null ? null : (level.getEntity(s.owner) instanceof LivingEntity le ? le : null);
                        boolean arrived = (s.path == null || s.pathIdx >= s.path.size()) && own != null && npc.distanceTo(own) < 8.0;
                        if (s.build == null && s.job == null && s.target == null && npc.onGround() && arrived && cleanUpPillars(level, npc, s)) {
                            continue;
                        }
                    }

                    if (shields) {
                        shield(level, npc, s, mode);
                    } else if (npc.isUsingItem()) {
                        npc.stopUsingItem();
                    }

                    if (s.job != null) {
                        jobTick(level, npc, s);
                    } else {
                        if (s.build == null && s.owner != null && npc instanceof Mannequin && npc.tickCount % 40 == 0) {
                            NpcBuild.Plan running = NpcBuild.PLANS.get(s.owner);
                            if (running != null
                                && !running.tasks.isEmpty()
                                && running.level == level
                                && (running.workers <= 0 || workersOn(running) < running.workers)) {
                                s.build = running;
                            }
                        }

                        if (s.build == null || !buildTick(level, npc, s)) {
                            if (npc instanceof AssistantPlayer) {
                                ServerPlayer owner = s.owner == null ? null : level.getServer().getPlayerList().getPlayer(s.owner);
                                if (owner == null || owner.level() != level || Vanish.is(owner)) {
                                    owner = Assistant.owner(level.getServer());
                                    if (owner != null && owner.level() != level) {
                                        owner = null;
                                    }

                                    s.owner = owner == null ? null : owner.getUUID();
                                }

                                if (owner != null) {
                                    LivingEntity order = ownerTarget(owner, npc);
                                    if (order != null && wants(order, s)) {
                                        claim(order, s);
                                    }
                                }

                                if ((owner == null || !elytra(npc, owner))
                                    && (s.target == null || !fight(level, npc, s))
                                    && (owner == null || !follow(npc, s, owner))) {
                                    if (owner != null) {
                                        lookAt(npc, owner.getEyePosition());
                                    }

                                    stop(npc);
                                }
                            } else if (!mode.equals("idle")) {
                                if (mode.equals("life")) {
                                    if (!fight(level, npc, s) && !gather(level, npc, s)) {
                                        wander(level, npc, s);
                                    }
                                } else if (mode.equals("chungie")) {
                                    if (!(s.target instanceof ServerPlayer sp && huntable(sp, npc))) {
                                        s.target = null;
                                        if (npc.tickCount % 10 == 0) {
                                            double best = Double.MAX_VALUE;

                                            for (ServerPlayer p : level.players()) {
                                                double d = npc.distanceToSqr(p);
                                                if (huntable(p, npc) && d < best && npc.hasLineOfSight(p)) {
                                                    best = d;
                                                    s.target = p;
                                                }
                                            }
                                        }
                                    }

                                    if (s.target == null || !fight(level, npc, s)) {
                                        wander(level, npc, s);
                                    }
                                } else if (mode.equals("wedge")) {
                                    ServerPlayer ownerx = s.owner == null ? null : level.getServer().getPlayerList().getPlayer(s.owner);
                                    if (ownerx != null && ownerx.level() == level && !ownerx.isSpectator() && !Vanish.is(ownerx) && ownerx.isAlive()) {
                                        double radius = OrbitalStrikeWemmbuMod.getConfig().getNpcGuardRadius();
                                        guardTarget(level, npc, s, ownerx, radius);
                                        if (s.target == null || !fight(level, npc, s)) {
                                            wedge(level, npc, s, ownerx, formation);
                                        }
                                    } else {
                                        wander(level, npc, s);
                                    }
                                } else {
                                    if (mode.equals("fight")) {
                                        ServerPlayer ownerx = s.owner == null ? null : level.getServer().getPlayerList().getPlayer(s.owner);
                                        if (ownerx != null && (ownerx.level() != level || ownerx.isSpectator() || Vanish.is(ownerx) || !ownerx.isAlive())) {
                                            ownerx = null;
                                        }

                                        if (ownerx != null) {
                                            LivingEntity order = ownerTarget(ownerx, npc);
                                            if (order != null && wants(order, s)) {
                                                claim(order, s);
                                            }
                                        }

                                        if (ownerx != null
                                                && (
                                                    npc.isFallFlying()
                                                        || ownerx.isFallFlying()
                                                        || npc.distanceTo(ownerx) > 32.0
                                                        || creativeFlying(npc)
                                                        || npc instanceof ServerPlayer && creativeFlying(ownerx)
                                                )
                                                && elytra(npc, ownerx)
                                            || fight(level, npc, s)
                                            || ownerx != null && elytra(npc, ownerx)
                                            || ownerx != null && follow(npc, s, ownerx)) {
                                            continue;
                                        }

                                        if (ownerx != null && (!npc.onGround() || npc.getY() > ownerx.getY() + 1.5 || npc.getY() < ownerx.getY() - 1.5)) {
                                            stop(npc);
                                            lookAt(npc, ownerx.getEyePosition());
                                            continue;
                                        }
                                    }

                                    wander(level, npc, s);
                                }
                            }
                        }
                    }
                }
            }

            if (chungie) {
                crowd(level, true); // after they chose where to go: a chase sets its own speed, and undid the push of before it
            }

            for (Entry<LivingEntity, NpcBrain.State> ex : NOW.entrySet()) {
                LivingEntity npc = ex.getKey();
                if (npc instanceof Mannequin && npc.level() == level && npc.isAlive() && npc.tickCount % 2 == 0) {
                    openDoors(level, npc);
                }

                if (npc.level() == level && npc.isFallFlying() && (npc.onGround() || npc.isInWater() || npc.isPassenger())) {
                    setGliding(npc, false);
                    npc.fallDistance = 0.0;
                }

                if (npc.level() == level && npc.isAlive() && ex.getValue().lookTick != npc.tickCount && (!(npc instanceof ServerPlayer) || !npc.isFallFlying())
                    )
                 {
                    if (npc.isFallFlying()) {
                        Vec3 v = npc.getDeltaMovement();
                        npc.setDeltaMovement(v.x * 0.9, Math.max(v.y, -0.35), v.z * 0.9);
                        npc.fallDistance = 0.0;
                        if (npc.onGround() || npc.isInWater() || npc.getY() - floorY(level, npc.getX(), npc.getZ(), npc.getY()) < 1.2) {
                            setGliding(npc, false);
                        }
                    }

                    faceMovement(npc);
                }
            }
        }
    }

    private static void remember(NpcBrain.State s, BlockPos p, Level level) {
        s.pillars.put(p.immutable(), level.getGameTime());

        while (s.pillars.size() > 96) {
            s.pillars.remove(s.pillars.keySet().iterator().next());
        }
    }

    private static boolean cleanUpPillars(ServerLevel level, LivingEntity npc, NpcBrain.State s) {
        BlockPos feet = BlockPos.containing(npc.getX(), npc.getY() - 0.5, npc.getZ());
        BlockPos best = null;
        double bd = 4.5;
        Iterator<BlockPos> it = s.pillars.keySet().iterator();

        while (it.hasNext()) {
            BlockPos q = it.next();
            if (!level.getBlockState(q).canBeReplaced() && !NpcBuild.isBuildBlock(q)) {
                if ((Math.abs(q.getX() - feet.getX()) + Math.abs(q.getZ() - feet.getZ()) > 1 || q.getY() > feet.getY())
                    && level.getEntitiesOfClass(LivingEntity.class, new AABB(q.above()).inflate(0.3)).isEmpty()) {
                    double d = npc.getEyePosition().distanceTo(Vec3.atCenterOf(q));
                    if (d < bd) {
                        bd = d;
                        best = q;
                    }
                }
            } else {
                it.remove();
            }
        }

        if (best == null) {
            return false;
        } else {
            if (dig(npc, s, best, false)) {
                s.pillars.remove(best);
            }

            return true;
        }
    }

    private static void expirePillars(ServerLevel level, LivingEntity npc, NpcBrain.State s) {
        long now = level.getGameTime();
        int done = 0;
        Iterator<Entry<BlockPos, Long>> it = s.pillars.entrySet().iterator();

        while (it.hasNext() && done < 2) {
            Entry<BlockPos, Long> e = it.next();
            BlockPos q = e.getKey();
            if (now - e.getValue() >= 600L && level.isLoaded(q)) {
                BlockState st = level.getBlockState(q);
                if (!st.canBeReplaced() && !NpcBuild.isBuildBlock(q)) {
                    if (level.getEntitiesOfClass(LivingEntity.class, new AABB(q).inflate(3.0)).isEmpty()) {
                        level.destroyBlock(q, false);
                        NpcPath.changed(q);
                        NpcInventory.add(npc, new ItemStack(st.getBlock().asItem()));
                        it.remove();
                        done++;
                    }
                } else {
                    it.remove();
                }
            }
        }
    }

    private static void openDoors(ServerLevel level, LivingEntity npc) {
        Vec3 v = npc.getDeltaMovement();
        if (!(v.x * v.x + v.z * v.z < 1.0E-4)) {
            Vec3 d = new Vec3(v.x, 0.0, v.z).normalize();

            for (double ahead : new double[]{0.0, 0.7}) {
                BlockPos p = BlockPos.containing(npc.getX() + d.x * ahead, npc.getY() + 0.2, npc.getZ() + d.z * ahead);

                for (BlockPos q : new BlockPos[]{p, p.above()}) {
                    BlockState st = level.getBlockState(q);
                    if (st.is(BlockTags.WOODEN_DOORS) && st.getBlock() instanceof DoorBlock door && !st.getValue(DoorBlock.OPEN)) {
                        door.setOpen(npc, level, st, q, true);
                        npc.swing(InteractionHand.MAIN_HAND, true);
                        return;
                    }

                    if (st.is(BlockTags.FENCE_GATES) && !st.getValue(FenceGateBlock.OPEN)) {
                        level.setBlockAndUpdate(q, st.setValue(FenceGateBlock.OPEN, true));
                        NpcPath.changed(q);
                        level.playSound(null, q, SoundEvents.FENCE_GATE_OPEN, SoundSource.BLOCKS, 1.0F, 1.0F);
                        npc.swing(InteractionHand.MAIN_HAND, true);
                        return;
                    }
                }
            }
        }
    }

    private static void faceMovement(LivingEntity npc) {
        Vec3 v = npc.getDeltaMovement();
        float pitch = npc.getXRot();
        if (v.x * v.x + v.z * v.z > 0.0025) {
            float want = (float)(Mth.atan2(v.z, v.x) * (180.0 / Math.PI)) - 90.0F;
            float yaw = Mth.approachDegrees(npc.getYRot(), want, 30.0F);
            npc.setYRot(yaw);
            npc.setYHeadRot(yaw);
            npc.setYBodyRot(yaw);
            float wantPitch = npc.isFallFlying()
                ? (float)(-Mth.atan2(v.y, Math.sqrt(v.x * v.x + v.z * v.z)) * (180.0 / Math.PI))
                : (v.y > 0.2 ? -15.0F : (v.y < -0.3 ? 35.0F : 10.0F));
            npc.setXRot(Mth.approach(pitch, wantPitch, 8.0F));
        } else {
            npc.setXRot(Mth.approach(pitch, 0.0F, 4.0F));
        }
    }

    private static void guardTarget(ServerLevel level, LivingEntity npc, NpcBrain.State s, ServerPlayer owner, double radius) {
        if (s.target != null
            && (
                !s.target.isAlive()
                    || s.target.isRemoved()
                    || s.target.level() != level
                    || s.target.distanceTo(owner) > radius * 1.5
                    || !guardable(s.target, owner)
            )) {
            s.target = null;
        }

        if (s.target == null && npc.tickCount % 5 == 0) {
            double best = Double.MAX_VALUE;
            LivingEntity pick = null;

            for (LivingEntity x : level.getEntitiesOfClass(
                LivingEntity.class, owner.getBoundingBox().inflate(radius), xx -> xx.isAlive() && guardable(xx, owner) && wants(xx, s)
            )) {
                double d = x.distanceToSqr(owner);
                if (d <= radius * radius && d < best) {
                    best = d;
                    pick = x;
                }
            }

            if (pick != null) {
                claim(pick, s);
            }
        }
    }

    private static boolean guardable(LivingEntity x, ServerPlayer owner) {
        if (x == owner) {
            return false;
        } else if (!(x instanceof Player p)) {
            return x instanceof Mannequin m && m.entityTags().contains("solsmod_pd_owner:" + owner.getUUID()) ? false : x instanceof Enemy;
        } else {
            return !p.isCreative() && !p.isSpectator() && !Vanish.is(p);
        }
    }

    private static NpcPath.Field fieldFor(Level level, BlockPos target) {
        for (NpcPath.Field f : FIELDS.values()) {
            if (f.level == level && f.goal.distManhattan(target) <= 6) {
                return f;
            }
        }

        return null;
    }

    private static void updateFields(ServerLevel level) {
        Set<UUID> owners = new HashSet<>();

        for (NpcBrain.State st : NOW.values()) {
            if (st.owner != null) {
                owners.add(st.owner);
            }
        }

        FIELDS.keySet().retainAll(owners);
        FIELDS_NEXT.keySet().retainAll(owners);
        int budget = 3000;

        for (UUID id : owners) {
            if (level.getEntity(id) instanceof ServerPlayer owner && owner.level() == level) {
                BlockPos feet = groundNear(level, BlockPos.containing(owner.getX(), owner.getY() + 0.2, owner.getZ()));
                NpcPath.Field cur = FIELDS.get(id);
                NpcPath.Field nxt = FIELDS_NEXT.get(id);
                boolean stale = cur == null || cur.goal.distManhattan(feet) > 2;
                if (stale && (nxt == null || nxt.goal.distManhattan(feet) > 2)) {
                    nxt = new NpcPath.Field(level, feet, 40, level.getGameTime());
                    FIELDS_NEXT.put(id, nxt);
                }

                if (nxt != null) {
                    int slice = Math.min(budget, 2000);
                    nxt.grow(slice);
                    budget -= slice;
                    if (nxt.finished() || nxt.done.size() > 4000 || cur == null) {
                        FIELDS.put(id, nxt);
                        if (nxt.finished()) {
                            FIELDS_NEXT.remove(id);
                        }
                    }
                }

                if (budget <= 0) {
                    break;
                }
            }
        }
    }

    private static Vec3 followSpot(LivingEntity npc, LivingEntity owner) {
        int i = SLOT.getOrDefault(npc, 0);
        double r = 2.2 + 1.05 * Math.sqrt(i + 1);
        double a = i * 2.399963229728653 + (owner.getUUID().hashCode() & 7);
        Vec3 want = owner.position().add(Math.cos(a) * r, 0.0, Math.sin(a) * r);
        BlockPos base = BlockPos.containing(want.x, owner.getY() + 0.2, want.z);

        for (int dy : new int[]{0, 1, -1, 2, -2, 3, -3}) {
            BlockPos q = base.above(dy);
            if (NpcPath.standable(npc.level(), q)) {
                return new Vec3(want.x, q.getY(), want.z);
            }
        }

        return owner.position();
    }

    /** Gives every hunter of a player a place of its own around them: a ring that can hit them, the rest in rings behind it. */
    private static void surround(ServerLevel level) {
        Map<LivingEntity, List<LivingEntity>> hunters = new HashMap<>();
        for (Entry<LivingEntity, NpcBrain.State> e : NOW.entrySet()) {
            LivingEntity npc = e.getKey();
            NpcBrain.State s = e.getValue();
            if (npc instanceof Mannequin && npc.level() == level && npc.isAlive() && s.job == null && s.build == null
                && s.target instanceof ServerPlayer p && p.level() == level) {
                hunters.computeIfAbsent(p, k -> new ArrayList<>()).add(npc);
                if (s.ringOf != p) {
                    s.ringOf = p;
                    s.ring = -1;
                    s.canReach = canReach(npc, p);
                } else if (npc.tickCount % 10 == 0) {
                    s.canReach = canReach(npc, p);
                }
            } else if (npc.level() == level) {
                s.ringOf = null;
            }
        }

        hunters.forEach((t, all) -> {
            // the nearest go in front, but whoever has a place there already doesn't swap it all the time
            Map<LivingEntity, Double> order = new HashMap<>();
            for (LivingEntity npc : all) {
                double d = flat(npc, t);
                NpcBrain.State s = NPCS.get(npc);
                double near = s.ring < 0 ? d : (d + FIRST_RING + s.ring * RING_GAP) / 2.0;
                order.put(npc, s.canReach ? near : near + 1000.0); // (one under a bridge doesn't keep a place from one on it)
            }
            all.sort(Comparator.comparingDouble(order::get));

            int from = 0;
            for (int ring = 0; from < all.size(); ring++) {
                double r = FIRST_RING + ring * RING_GAP;
                int n = Math.min(all.size() - from, (int)(Math.PI * 2.0 * r / RING_SPACE));
                List<LivingEntity> in = all.subList(from, from + n);
                from += n;
                Map<LivingEntity, Double> angles = new HashMap<>();
                for (LivingEntity npc : in) {
                    angles.put(npc, Math.atan2(npc.getZ() - t.getZ(), npc.getX() - t.getX()));
                }
                in.sort(Comparator.comparingDouble(angles::get));

                // the same gap between all of them, turned to where they are now
                double step = Math.PI * 2.0 / n;
                double x = 0.0;
                double z = 0.0;
                for (int i = 0; i < n; i++) {
                    double a = angles.get(in.get(i)) - i * step;
                    x += Math.cos(a);
                    z += Math.sin(a);
                }
                double turn = Math.atan2(z, x);
                for (int i = 0; i < n; i++) {
                    NpcBrain.State s = NPCS.get(in.get(i));
                    s.ring = ring;
                    s.ringAngle = turn + i * step;
                }
            }
        });
    }

    /** Whether a hunter in the front ring could hit them from where it is: not far below, above or behind a wall. */
    private static boolean canReach(LivingEntity npc, LivingEntity t) {
        return Math.abs(npc.getY() - t.getY()) < 2.8 && npc.hasLineOfSight(t);
    }

    /** Goes to its place around the player it hunts (see surround), then circles them in front or waits behind. */
    private static void hunt(ServerLevel level, LivingEntity npc, NpcBrain.State s, LivingEntity t, double reach) {
        double r = FIRST_RING + s.ring * RING_GAP;
        double flat = flat(npc, t);
        boolean front = s.ring == 0;
        if (front && flat < r + 0.7 && npc.distanceTo(t) > reach - 0.3) {
            moveToward(npc, s, t.position(), RUN_SPEED); // they stand higher or lower: closer, or it can't reach them
            return;
        }

        double angle = s.ringAngle;
        if (front) {
            angle += (level.getGameTime() / 80L & 1L) == 0L ? 0.4 : -0.4;
        }
        if (flat < r + 2.5) {
            // around the player, not through them
            double now = Math.atan2(npc.getZ() - t.getZ(), npc.getX() - t.getX());
            double off = Math.IEEEremainder(angle - now, Math.PI * 2.0);
            if (Math.abs(off) > 0.7) {
                angle = now + Math.copySign(0.7, off);
            }
        }

        Vec3 spot = ringSpot(level, t, r, angle);
        if (spot == null) {
            // a wall or a drop there: straight at them, the ones behind stop at their distance
            if (front ? flat > 1.2 : flat > r) {
                moveToward(npc, s, t.position(), RUN_SPEED);
            } else {
                stop(npc);
            }
            return;
        }

        double d = Math.hypot(spot.x - npc.getX(), spot.z - npc.getZ());
        if (d < 0.35) {
            stop(npc);
        } else if (d < 1.2) {
            moveToward(npc, s, spot, 0.13);
        } else {
            moveToward(npc, s, spot, RUN_SPEED);
        }
    }

    /** Where to stand at this angle and distance from the player, or null when that's in a wall, behind one or over a drop. */
    private static Vec3 ringSpot(ServerLevel level, LivingEntity t, double r, double angle) {
        double x = t.getX() + Math.cos(angle) * r;
        double z = t.getZ() + Math.sin(angle) * r;
        BlockPos base = BlockPos.containing(x, t.getY() + 0.2, z);
        for (int dy : new int[]{0, -1, 1, -2, 2}) {
            BlockPos q = base.above(dy);
            if (NpcPath.standable(level, q)) {
                Vec3 spot = new Vec3(x, q.getY(), z);
                HitResult wall = level.clip(new ClipContext(t.getEyePosition(), spot.add(0.0, 1.6, 0.0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, t));
                return wall.getType() == HitResult.Type.MISS ? spot : null;
            }
        }
        return null;
    }

    private static double flat(LivingEntity a, LivingEntity b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /** Keeps NPCs out of each other. Wide: a full block apart, for a horde that all runs at the same player. */
    private static void crowd(ServerLevel level, boolean wide) {
        double gap = wide ? 1.0 : 0.7;
        double force = wide ? 0.12 : 0.05;
        double most = wide ? 0.16 : 0.09;
        if (wide || (level.getGameTime() & 1L) == 0L) {
            Map<Long, List<LivingEntity>> grid = new HashMap<>();

            for (LivingEntity n : NOW.keySet()) {
                if (n instanceof Mannequin && n.level() == level && n.isAlive()) {
                    grid.computeIfAbsent(BlockPos.asLong(Mth.floor(n.getX()), Mth.floor(n.getY()), Mth.floor(n.getZ())), kx -> new ArrayList<>()).add(n);
                }
            }

            for (Entry<Long, List<LivingEntity>> cell : grid.entrySet()) {
                for (LivingEntity nx : cell.getValue()) {
                    NpcBrain.State st = NOW.get(nx);
                    // (whoever flies out of a portal was thrown to where there's a floor: a push takes them off it)
                    if (PortalDrop.stillFlying(nx) || wide && (st.job != null || st.build != null || nx.isFallFlying() || leaping(nx, st))) {
                        unstickFromBlocks(level, nx);
                        continue;
                    }
                    double px = 0.0;
                    double pz = 0.0;
                    int bx = Mth.floor(nx.getX());
                    int by = Mth.floor(nx.getY());
                    int bz = Mth.floor(nx.getZ());

                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dz = -1; dz <= 1; dz++) {
                            for (int dy = -1; dy <= 1; dy++) {
                                List<LivingEntity> near = grid.get(BlockPos.asLong(bx + dx, by + dy, bz + dz));
                                if (near != null) {
                                    for (LivingEntity o : near) {
                                        if (o != nx) {
                                            double ox = nx.getX() - o.getX();
                                            double oz = nx.getZ() - o.getZ();
                                            double d2 = ox * ox + oz * oz;
                                            if (!(d2 > gap * gap) && !(Math.abs(nx.getY() - o.getY()) > 1.5)) {
                                                double apart = Math.sqrt(d2);
                                                if (d2 < 1.0E-4) { // on the same spot: any way will do
                                                    ox = nx.getId() % 7 - 3;
                                                    oz = nx.getId() % 5 - 2;
                                                    d2 = ox * ox + oz * oz + 0.001;
                                                }

                                                double d = Math.sqrt(d2);
                                                double push = (gap - Math.min(gap, apart)) / gap;
                                                px += ox / d * push;
                                                pz += oz / d * push;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (px != 0.0 || pz != 0.0) {
                        double len = Math.sqrt(px * px + pz * pz);
                        double k = Math.min(most, force * len) / len;
                        BlockPos to = BlockPos.containing(nx.getX() + px / len * 0.5, nx.getY() + 0.2, nx.getZ() + pz / len * 0.5);
                        if (nx.onGround() ? NpcPath.standable(level, to) && !edgeAhead(nx, px, pz) : !wide || nx.isInWater() || !edgeAhead(nx, px, pz)) {
                            Vec3 v = nx.getDeltaMovement();
                            nx.setDeltaMovement(v.x + px * k, v.y, v.z + pz * k);
                        }
                    }

                    unstickFromBlocks(level, nx);
                }
            }
        }
    }

    /** In the middle of a jump over a gap. */
    private static boolean leaping(LivingEntity npc, NpcBrain.State s) {
        return !npc.onGround() && s.path != null && s.pathIdx < s.path.size() && s.path.get(s.pathIdx).move() == NpcPath.Move.JUMP_GAP;
    }

    private static void unstickFromBlocks(ServerLevel level, LivingEntity n) {
        if (!n.noPhysics && !level.noCollision(n, n.getBoundingBox().deflate(0.08))) {
            BlockPos at = n.blockPosition();
            BlockPos best = null;
            double bd = Double.MAX_VALUE;

            for (int dy = 0; dy <= 2; dy++) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        BlockPos q = at.offset(dx, dy, dz);
                        if (NpcPath.standable(level, q)) {
                            double d = Vec3.atBottomCenterOf(q).distanceToSqr(n.position()) + dy * 0.5;
                            if (d < bd) {
                                bd = d;
                                best = q;
                            }
                        }
                    }
                }
            }

            if (best != null) {
                n.teleportTo(best.getX() + 0.5, best.getY(), best.getZ() + 0.5);
                n.setDeltaMovement(Vec3.ZERO);
            }
        }
    }

    private static double heading(ServerPlayer owner) {
        double[] h = HEADINGS.get(owner.getUUID());
        if (h == null) {
            double yaw = Math.toRadians(owner.getYRot());
            h = new double[]{owner.getX(), owner.getZ(), Math.atan2(Math.cos(yaw), -Math.sin(yaw))};
            HEADINGS.put(owner.getUUID(), h);
        }

        double dx = owner.getX() - h[0];
        double dz = owner.getZ() - h[1];
        if (dx * dx + dz * dz >= 4.0) {
            h[2] = Math.atan2(dz, dx);
            h[0] = owner.getX();
            h[1] = owner.getZ();
        }

        return h[2];
    }

    private static void wedge(ServerLevel level, LivingEntity npc, NpcBrain.State s, ServerPlayer owner, Map<UUID, List<LivingEntity>> formation) {
        List<LivingEntity> list = formation.get(owner.getUUID());
        int i = SLOT.getOrDefault(npc, 0);
        int v = i / 10;
        int j = i % 10;
        int wave = v / 3;
        int slot = v % 3;
        int row = j / 2 + 1;
        double side = j % 2 == 0 ? -1.0 : 1.0;
        double back = wave * 8.0 + (slot == 0 ? 0.0 : 3.0) + 1.4 * row;
        double out = (slot == 0 ? 0.0 : (slot == 1 ? -8.5 : 8.5)) + 1.1 * row * side;
        double a = heading(owner);
        double fx = Math.cos(a);
        double fz = Math.sin(a);
        double rx = -fz;
        Vec3 spot = new Vec3(owner.getX() - fx * back + rx * out, npc.getY(), owner.getZ() - fz * back + fx * out);
        double d = Math.hypot(spot.x - npc.getX(), spot.z - npc.getZ());
        s.home = owner.position();
        s.goal = null;
        if (d > 0.6) {
            lookAt(npc, spot);
            if (npc instanceof Mannequin && (d > 24.0 || npc.isFallFlying() || owner.isFallFlying()) && elytra(npc, owner)) {
                return;
            }

            moveToward(npc, s, spot, d > 6.0 ? 0.281 : (d > 1.5 ? 0.281 : 0.216));
        } else {
            stop(npc);
            float y = (float)Math.toDegrees(Math.atan2(-fx, fz));
            npc.setYRot(y);
            npc.setYHeadRot(y);
            npc.setYBodyRot(y);
        }
    }

    public static void teleported(LivingEntity npc) {
        NpcBrain.State s = NPCS.get(npc);
        if (s != null) {
            s.path = null;
            s.pathIdx = 0;
            s.pathTarget = null;
            s.repath = 0;
            s.digPos = null;
            s.digTicks = 0;
            s.stuck = 0;
            s.target = null;
            s.home = npc.position();
            s.goal = null;
            s.gather = null;
        }
    }

    public static UUID ownerOf(LivingEntity m) {
        for (String t : m.entityTags()) {
            if (t.startsWith("solsmod_pd_owner:")) {
                try {
                    return UUID.fromString(t.substring("solsmod_pd_owner:".length()));
                } catch (IllegalArgumentException var4) {
                }
            }
        }

        return null;
    }

    private static boolean huntable(ServerPlayer p, LivingEntity npc) {
        return p.isAlive() && !p.isRemoved() && p.level() == npc.level() && !p.isSpectator() && !p.isCreative() && !Vanish.is(p) && npc.distanceTo(p) <= HUNT_RANGE;
    }

    private static boolean hasShield(LivingEntity npc) {
        return npc.getItemBySlot(EquipmentSlot.OFFHAND).has(DataComponents.BLOCKS_ATTACKS);
    }

    private static void shield(ServerLevel level, LivingEntity npc, NpcBrain.State s, String mode) {
        if (!hasShield(npc)) {
            if (npc.isUsingItem()) {
                npc.stopUsingItem();
            }
        } else {
            NpcBrain.Threat t = threat(level, npc, s);
            boolean attackReady = s.cooldown <= 0
                && s.target != null
                && s.target.isAlive()
                && npc.distanceTo(s.target) <= 2.5 + s.target.getBbWidth() / 2.0
                && !mode.equals("idle")
                && !mode.equals("walk");
            boolean block = t != null && (!t.melee || !attackReady);
            if (block) {
                lookAt(npc, t.pos);
                if (!npc.isUsingItem() || npc.getUsedItemHand() != InteractionHand.OFF_HAND) {
                    npc.startUsingItem(InteractionHand.OFF_HAND);
                }

                s.blockTicks = 10;
            } else if (npc.isUsingItem() && (--s.blockTicks <= 0 || attackReady)) {
                npc.stopUsingItem();
            }
        }
    }

    private static NpcBrain.Threat threat(ServerLevel level, LivingEntity npc, NpcBrain.State s) {
        Vec3 me = npc.position().add(0.0, npc.getBbHeight() * 0.6, 0.0);

        for (Creeper c : level.getEntitiesOfClass(Creeper.class, npc.getBoundingBox().inflate(6.0))) {
            if (c.isAlive() && c.getSwelling(1.0F) > 0.0F) {
                return new NpcBrain.Threat(c.position(), false);
            }
        }

        for (Projectile p : level.getEntitiesOfClass(Projectile.class, npc.getBoundingBox().inflate(32.0))) {
            if (p.getOwner() != npc && !p.onGround() && !p.isRemoved()) {
                Vec3 v = p.getDeltaMovement();
                if (!(v.lengthSqr() < 0.04)) {
                    Vec3 to = me.subtract(p.position());
                    double along = to.dot(v.normalize());
                    if (!(along <= 0.0)) {
                        double miss = to.subtract(v.normalize().scale(along)).length();
                        if (miss < 1.6) {
                            return new NpcBrain.Threat(p.position(), false);
                        }
                    }
                }
            }
        }

        for (LivingEntity shooter : level.getEntitiesOfClass(
            LivingEntity.class, npc.getBoundingBox().inflate(24.0), x -> x != npc && x.isAlive() && x.isUsingItem()
        )) {
            ItemStack use = shooter.getUseItem();
            if ((use.getItem() instanceof BowItem || use.getItem() instanceof CrossbowItem || use.getItem() instanceof TridentItem) && !friendly(shooter, npc)) {
                Vec3 look = shooter.getViewVector(1.0F);
                Vec3 dir = me.subtract(shooter.getEyePosition()).normalize();
                if (look.dot(dir) > 0.97 && npc.hasLineOfSight(shooter)) {
                    return new NpcBrain.Threat(shooter.position(), false);
                }
            }
        }

        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(4.0), x -> x != npc && x.isAlive())) {
            if (!friendly(e, npc) && !(npc.distanceTo(e) > 3.5)) {
                boolean coming = false;
                if (e instanceof Mob mob && mob.getTarget() == npc) {
                    coming = true;
                } else if (e instanceof Player pl && !pl.isSpectator() && !Vanish.is(pl)) {
                    Vec3 dir = me.subtract(pl.getEyePosition()).normalize();
                    coming = pl.getViewVector(1.0F).dot(dir) > 0.9 || npc.getLastHurtByMob() == pl && npc.tickCount - npc.getLastHurtByMobTimestamp() < 40;
                } else if (e == s.target || npc.getLastHurtByMob() == e && npc.tickCount - npc.getLastHurtByMobTimestamp() < 40) {
                    coming = true;
                }

                if (coming) {
                    return new NpcBrain.Threat(e.position(), true);
                }
            }
        }

        return null;
    }

    private static boolean friendly(LivingEntity e, LivingEntity npc) {
        if (e instanceof Mannequin m && m.entityTags().contains("solsmod_npc")) {
            return true;
        } else if (e instanceof AssistantPlayer) {
            return true;
        } else if (!(e instanceof Player p)) {
            return false;
        } else {
            NpcBrain.State s = NPCS.get(npc);
            return s != null && p.getUUID().equals(s.owner) && !OrbitalStrikeWemmbuMod.getConfig().getNpcBehavior().equals("chungie");
        }
    }

    private static boolean fight(ServerLevel level, LivingEntity npc, NpcBrain.State s) {
        String mode = OrbitalStrikeWemmbuMod.getConfig().getNpcBehavior();
        boolean chungie = mode.equals("chungie");
        if (s.target == null
            || !s.target.isAlive()
            || s.target.isRemoved()
            || s.target.level() != level
            || npc.distanceTo(s.target) > (chungie && s.target instanceof Player ? HUNT_RANGE : 24.0)
            || untouchable(s.target)
            || !chungie && isOwner(s.target, s)) {
            s.target = null;
            if (npc.tickCount % 10 == 0) {
                boolean all = mode.equals("fight") && OrbitalStrikeWemmbuMod.getConfig().isNpcAttackAll();
                double best = Double.MAX_VALUE;

                for (LivingEntity mob : level.getEntitiesOfClass(
                    LivingEntity.class,
                    npc.getBoundingBox().inflate(16.0),
                    x -> x.isAlive() && x != npc && (x instanceof Enemy || all && fairGame(x, s)) && wants(x, s)
                )) {
                    double d = npc.distanceToSqr(mob);
                    if (d < best && npc.hasLineOfSight(mob)) {
                        best = d;
                        s.target = mob;
                    }
                }

                if (s.target != null) {
                    ATTACKERS.merge(s.target, 1, Integer::sum);
                }
            }

            if (s.target == null) {
                return false;
            }
        }

        LivingEntity t = s.target;
        lookAt(npc, t.position());
        double reach = 2.5 + t.getBbWidth() / 2.0;
        double dist = npc.distanceTo(t);
        if (chungie && s.ringOf == t && s.ring >= 0) {
            hunt(level, npc, s, t, reach);
            lookAt(npc, t.position());
        } else if (dist > reach - 0.5) {
            moveToward(npc, s, t.position(), 0.281);
            npc.setSprinting(true);
        } else {
            strafe(level, npc, s, t);
        }

        if (dist <= reach + 1.5 && npc.onGround() && s.cooldown > 0 && s.cooldown <= 6 && !npc.isInWater() && level.getRandom().nextFloat() < 0.6F) {
            npc.setJumping(true);
        }

        boolean rising = !npc.onGround() && npc.getDeltaMovement().y > 0.0 && !npc.isInWater() && !npc.onClimbable();
        if (dist <= reach + 3.0 && npc.tickCount % 10 == 0) {
            hold(npc, NpcBrain::weaponScore);
        }

        if (dist <= reach && s.cooldown <= 0 && !rising && npc.hasLineOfSight(t)) {
            ItemStack weapon = npc.getItemBySlot(EquipmentSlot.MAINHAND);
            ItemAttributeModifiers mods = weapon.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
            float damage = (float)mods.compute(Attributes.ATTACK_DAMAGE, 1.0, EquipmentSlot.MAINHAND);
            double speed = mods.compute(Attributes.ATTACK_SPEED, 4.0, EquipmentSlot.MAINHAND);
            boolean crit = !npc.onGround() && npc.getDeltaMovement().y < 0.0 && !npc.isInWater() && !npc.onClimbable();
            if (crit) {
                damage *= 1.5F;
            }

            if (npc.isUsingItem()) {
                npc.stopUsingItem();
            }

            npc.swing(InteractionHand.MAIN_HAND, true);
            DamageSource src = level.damageSources().mobAttack(npc);
            hunting = chungie && t instanceof Player;
            boolean hurt;
            try {
                hurt = t.hurtServer(level, src, damage);
            } finally {
                hunting = false;
            }

            if (hurt) {
                t.knockback(0.4, npc.getX() - t.getX(), npc.getZ() - t.getZ(), src, damage);
                npc.setLastHurtMob(t);
                if (crit) {
                    level.sendParticles(ParticleTypes.CRIT, t.getX(), t.getY(0.5), t.getZ(), 12, 0.3, 0.4, 0.3, 0.2);
                    level.playSound(null, t.getX(), t.getY(), t.getZ(), SoundEvents.PLAYER_ATTACK_CRIT, SoundSource.HOSTILE, 1.0F, 1.0F);
                }
            }

            s.cooldown = Math.max(5, (int)Math.round(20.0 / Math.max(0.5, speed)));
        }

        return true;
    }

    private static void strafe(ServerLevel level, LivingEntity npc, NpcBrain.State s, LivingEntity t) {
        npc.setJumping(false);
        npc.setSprinting(false);
        if (--s.strafeTicks <= 0) {
            s.strafeTicks = 15 + level.getRandom().nextInt(25);
            s.strafeDir = level.getRandom().nextBoolean() ? 1 : -1;
        }

        Vec3 to = new Vec3(t.getX() - npc.getX(), 0.0, t.getZ() - npc.getZ());
        if (to.lengthSqr() < 1.0E-4) {
            stop(npc);
        } else {
            to = to.normalize();
            Vec3 side = new Vec3(-to.z * s.strafeDir, 0.0, to.x * s.strafeDir);
            double in = npc.distanceTo(t) < 1.5 ? -0.08 : 0.0;
            Vec3 v = npc.getDeltaMovement();
            double sx = side.x * 0.13 + to.x * in;
            double sz = side.z * 0.13 + to.z * in;
            if (edgeAhead(npc, sx, sz)) {
                s.strafeDir = -s.strafeDir;
                stop(npc);
            } else {
                npc.setDeltaMovement(sx, v.y, sz);
            }
        }
    }

    private static boolean isOwner(LivingEntity e, NpcBrain.State s) {
        return e instanceof Player p && s.owner != null && p.getUUID().equals(s.owner);
    }

    private static boolean fairGame(LivingEntity x, NpcBrain.State s) {
        if (x instanceof Mannequin) {
            return false;
        } else {
            return x instanceof Player p
                ? !untouchable(p) && !isOwner(p, s)
                : x instanceof Animal || x instanceof AbstractVillager || x instanceof AbstractGolem;
        }
    }

    private static boolean untouchable(LivingEntity e) {
        return e instanceof Player p && (p.isCreative() || p.isSpectator() || Vanish.is(p));
    }

    private static LivingEntity ownerTarget(ServerPlayer owner, LivingEntity npc) {
        LivingEntity attacker = owner.getLastHurtByMob();
        if (attacker != null && owner.tickCount - owner.getLastHurtByMobTimestamp() < 100 && ok(attacker, owner, npc)) {
            return attacker;
        } else {
            LivingEntity hit = owner.getLastHurtMob();
            return hit != null && owner.tickCount - owner.getLastHurtMobTimestamp() < 100 && ok(hit, owner, npc) ? hit : null;
        }
    }

    private static boolean ok(LivingEntity t, ServerPlayer owner, LivingEntity npc) {
        return t.isAlive() && t != owner && t != npc && t.level() == npc.level() && !(npc.distanceTo(t) > 32.0) && !untouchable(t)
            ? !(t instanceof Mannequin m && m.entityTags().contains("solsmod_pd_owner:" + owner.getUUID()))
            : false;
    }

    private static boolean follow(LivingEntity npc, NpcBrain.State s, ServerPlayer owner) {
        double d = npc.distanceTo(owner);
        double ring = 2.2 + 1.05 * Math.sqrt(GROUP.getOrDefault(npc, 1).intValue());
        Vec3 spot = d > ring + 3.0 ? owner.position() : followSpot(npc, owner);
        double toSpot = Math.sqrt(npc.distanceToSqr(spot.x, npc.getY(), spot.z));
        boolean climbing = npc.onClimbable() && !npc.onGround() && owner.getY() > npc.getY() + 0.5 || npc.isInWater();
        if (!(d > ring + 4.0) && (!(toSpot > 1.2) || s.goal != OWNER) && !climbing) {
            if (s.goal == OWNER) {
                s.goal = null;
                s.idleTicks = 20 + npc.getRandom().nextInt(40);
                s.home = owner.position();
            }

            if (d <= ring + 4.0) {
                s.home = owner.position();
            }

            return false;
        } else {
            s.goal = OWNER;
            lookAt(npc, owner.position());
            moveToward(npc, s, spot, d > ring + 2.0 ? 0.281 : 0.216);
            s.home = owner.position();
            return true;
        }
    }

    private static void wander(ServerLevel level, LivingEntity npc, NpcBrain.State s) {
        if (s.goal == OWNER) {
            s.goal = null;
        }

        if (s.goal == null) {
            if (s.idleTicks-- > 0) {
                stop(npc);
                return;
            }

            double a = level.getRandom().nextDouble() * Math.PI * 2.0;
            double r = 2.0 + level.getRandom().nextDouble() * 6.0;
            s.goal = new Vec3(s.home.x + Math.cos(a) * r, npc.getY(), s.home.z + Math.sin(a) * r);
            s.stuck = 0;
        }

        Vec3 flat = new Vec3(s.goal.x - npc.getX(), 0.0, s.goal.z - npc.getZ());
        if (!(flat.lengthSqr() < 0.5) && s.stuck <= 60) {
            lookAt(npc, s.goal);
            moveToward(npc, s, s.goal, 0.216);
        } else {
            s.goal = null;
            s.idleTicks = 40 + level.getRandom().nextInt(100);
            stop(npc);
        }
    }

    private static void moveToward(LivingEntity npc, NpcBrain.State s, Vec3 goal, double speed) {
        Level level = npc.level();
        npc.setJumping(false);
        if (!boat(npc, s, goal)) {
            if (!swim(npc, s, goal, speed)) {
                npc.setSprinting(speed >= 0.281);
                BlockPos feet = BlockPos.containing(npc.getX(), npc.getY() + 0.2, npc.getZ());
                BlockPos target = groundNear(level, BlockPos.containing(goal.x, goal.y + 0.2, goal.z));
                if (directOk(level, npc, feet, target, goal)) {
                    s.path = null;
                    steer(npc, s, goal, speed);
                } else {
                    boolean moved = s.pathTarget == null || s.pathTarget.distManhattan(target) > 2;
                    if (s.path != null && s.pathIdx < s.path.size()) {
                        BlockPos n = s.path.get(s.pathIdx).pos();
                        double ox = n.getX() + 0.5 - npc.getX();
                        double oz = n.getZ() + 0.5 - npc.getZ();
                        if (ox * ox + oz * oz > 196.0 || Math.abs(n.getY() - npc.getY()) > 4.0) {
                            moved = true;
                        }
                    }

                    boolean urgent = s.path == null || moved || s.stuck > 15;
                    boolean routine = !urgent && --s.repath <= 0;
                    if (routine && NpcPath.nodesLeft < 2500) {
                        s.repath = 5 + npc.getRandom().nextInt(10);
                        routine = false;
                    }

                    NpcPath.Field field = s.build == null && s.job == null ? fieldFor(level, target) : null;
                    if (field != null && s.ringOf != null && field.goal.distManhattan(target) > 1 && npc.distanceToSqr(goal) < 64.0) {
                        field = null; // it leads to the player's feet, not to its own place around them
                    }
                    if ((urgent || routine) && field != null && field.knows(feet)) {
                        s.path = field.pathFrom(feet, 24);
                        s.pathIdx = 0;
                        s.pathTarget = target;
                        s.repath = 10;
                        s.stuck = 0;
                    } else if ((urgent || routine) && pathBudget > 0 && NpcPath.nodesLeft > 200) {
                        pathBudget--;
                        boolean wasStuck = s.stuck > 15;
                        s.path = NpcPath.find(level, feet, target);
                        int dig = s.build != null && s.job == null ? 0 : (s.job != null ? Math.max(1, digMode()) : digMode());
                        boolean walkFails = s.path.isEmpty() || s.path.get(s.path.size() - 1).pos().distManhattan(target) > 2;
                        boolean mustDig = s.job != null || NpcPath.lastExhausted || wasStuck || s.path.isEmpty();
                        if (dig > 0 && walkFails && mustDig && pathBudget > 0 && NpcPath.nodesLeft > 500) {
                            pathBudget--;
                            s.path = NpcPath.find(level, feet, target, dig, NpcInventory.has(npc, NpcInventory::buildable));
                        }

                        s.pathIdx = 0;
                        s.pathTarget = target;
                        s.repath = 30 + npc.getRandom().nextInt(10);
                        s.stuck = 0;
                    }

                    if (s.path != null && s.pathIdx < s.path.size()) {
                        while (s.pathIdx < s.path.size()) {
                            NpcPath.Node n = s.path.get(s.pathIdx);
                            double dx = n.pos().getX() + 0.5 - npc.getX();
                            double dz = n.pos().getZ() + 0.5 - npc.getZ();
                            if (needsWork(level, n)) {
                                break;
                            }

                            double close = n.move() != NpcPath.Move.CLIMB && n.move() != NpcPath.Move.SWIM ? 0.45 : 0.6;
                            if (!(dx * dx + dz * dz < close * close) || !(npc.getY() > n.pos().getY() - 0.6) || !(npc.getY() < n.pos().getY() + 1.2)) {
                                break;
                            }

                            s.pathIdx++;
                        }

                        if (s.pathIdx >= s.path.size()) {
                            steer(npc, s, goal, speed);
                        } else {
                            NpcPath.Node nx = s.path.get(s.pathIdx);
                            Vec3 c = new Vec3(nx.pos().getX() + 0.5, nx.pos().getY(), nx.pos().getZ() + 0.5);
                            double dxx = c.x - npc.getX();
                            double dzx = c.z - npc.getZ();
                            double flat = Math.sqrt(dxx * dxx + dzx * dzx);
                            if (work(npc, s, nx, feet)) {
                                s.stuck = 0;
                                s.repath = Math.max(s.repath, 20);
                            } else {
                                double sp = speed;
                                boolean wet = npc.isInWater();
                                switch (nx.move()) {
                                    case JUMP_GAP:
                                        sp = Math.max(speed, 0.3);
                                        npc.setSprinting(true);
                                        BlockPos ahead = BlockPos.containing(
                                            npc.getX() + dxx / Math.max(flat, 0.001) * 0.6, npc.getY(), npc.getZ() + dzx / Math.max(flat, 0.001) * 0.6
                                        );
                                        if (npc.onGround() && !NpcPath.standable(level, ahead)) {
                                            npc.setJumping(true);
                                        }
                                        break;
                                    case STEP_UP:
                                        if (npc.onGround() && flat < 1.3 && npc.getY() < c.y - 0.4) {
                                            npc.setJumping(true);
                                        }
                                        break;
                                    case CLIMB:
                                        if (npc.onClimbable()) {
                                            Vec3 v = npc.getDeltaMovement();
                                            npc.setDeltaMovement(v.x, c.y > npc.getY() + 0.1 ? 0.2 : -0.15, v.z);
                                        }
                                        break;
                                    case SWIM:
                                        sp = Math.min(speed, 0.12);
                                        if (wet && c.y >= npc.getY() - 0.3) {
                                            npc.setJumping(true);
                                        }
                                }

                                if (wet && nx.move() != NpcPath.Move.SWIM) {
                                    npc.setJumping(true);
                                }

                                if (flat > 0.001) {
                                    Vec3 v = npc.getDeltaMovement();
                                    double k = Math.min(sp, flat);
                                    boolean planned = nx.move() != NpcPath.Move.WALK && nx.move() != NpcPath.Move.STEP_UP && nx.move() != NpcPath.Move.SWIM;
                                    if (!planned && npc.onGround() && edgeAhead(npc, dxx, dzx)) {
                                        s.path = null;
                                        stop(npc);
                                        return;
                                    }

                                    npc.setDeltaMovement(dxx / flat * k, v.y, dzx / flat * k);
                                    if (nx.move() != NpcPath.Move.WALK || flat > 0.6) {
                                        lookAt(npc, c);
                                    }
                                }

                                if (npc.horizontalCollision && npc.onGround()) {
                                    npc.setJumping(true);
                                }

                                s.stuck = !npc.horizontalCollision && (!(npc.getDeltaMovement().horizontalDistanceSqr() < 1.0E-4) || !(flat > 0.3))
                                    ? 0
                                    : s.stuck + 1;
                                if (s.stuck > 100 && npc instanceof Mannequin) {
                                    Vec3 dir = new Vec3(goal.x - npc.getX(), 0.0, goal.z - npc.getZ());
                                    dir = dir.lengthSqr() < 1.0E-4 ? new Vec3(1.0, 0.0, 0.0) : dir.normalize();

                                    for (double step : new double[]{1.5, 1.0, 2.5}) {
                                        for (int dy : new int[]{0, 1, -1}) {
                                            BlockPos q = BlockPos.containing(npc.getX() + dir.x * step, npc.getY() + 0.2 + dy, npc.getZ() + dir.z * step);
                                            if (NpcPath.standable(npc.level(), q) && npc.level().getEntitiesOfClass(LivingEntity.class, new AABB(q)).isEmpty()) {
                                                npc.teleportTo(q.getX() + 0.5, q.getY(), q.getZ() + 0.5);
                                                s.stuck = 0;
                                                s.path = null;
                                                return;
                                            }
                                        }
                                    }

                                    s.stuck = 60;
                                }
                            }
                        }
                    } else if (s.path != null && s.path.isEmpty()) {
                        stop(npc);
                    } else {
                        steer(npc, s, goal, speed);
                    }
                }
            }
        }
    }

    private static boolean edgeAhead(LivingEntity npc, double vx, double vz) {
        double len = Math.sqrt(vx * vx + vz * vz);
        if (len < 1.0E-4) {
            return false;
        } else {
            Level level = npc.level();

            for (double side = -0.25; side <= 0.26; side += 0.5) {
                double px = npc.getX() + vx / len * 0.7 + -vz / len * side;
                double pz = npc.getZ() + vz / len * 0.7 + vx / len * side;
                BlockPos feet = BlockPos.containing(px, npc.getY() + 0.2, pz);
                if (!NpcPath.passable(level, feet) && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) {
                    return true;
                }

                if (!NpcPath.passable(level, feet.above()) && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty()) {
                    return true;
                }

                if (NpcPath.passable(level, feet) && !NpcPath.safeBelow(level, feet, 3)) {
                    return true;
                }
            }

            return false;
        }
    }

    private static boolean gather(ServerLevel level, LivingEntity npc, NpcBrain.State s) {
        if (s.gather == null) {
            if ((npc.tickCount + npc.getId() * 7) % 200 != 0 || level.getRandom().nextInt(3) != 0) {
                return false;
            }

            BlockPos base = npc.blockPosition();
            double best = Double.MAX_VALUE;

            for (BlockPos q : BlockPos.betweenClosed(base.offset(-10, -3, -10), base.offset(10, 6, 10))) {
                BlockState st = level.getBlockState(q);
                String id = BuiltInRegistries.BLOCK.getKey(st.getBlock()).getPath();
                boolean want = st.is(BlockTags.LOGS) || id.endsWith("_ore");
                if (want) {
                    boolean exposed = false;

                    for (Direction d : Direction.values()) {
                        if (level.getBlockState(q.relative(d)).isAir()) {
                            exposed = true;
                            break;
                        }
                    }

                    double dist = q.distSqr(base);
                    if (exposed && dist < best) {
                        best = dist;
                        s.gather = q.immutable();
                    }
                }
            }

            s.gatherTicks = 0;
            if (s.gather == null) {
                return false;
            }
        }

        BlockPos g = s.gather;
        BlockState st = level.getBlockState(g);
        if (st.isAir() || ++s.gatherTicks > 600) {
            s.gather = null;
            return false;
        } else if (npc.getEyePosition().distanceTo(Vec3.atCenterOf(g)) <= 4.5) {
            if (dig(npc, s, g, false)) {
                s.gather = null;
            }

            return true;
        } else {
            moveToward(npc, s, Vec3.atCenterOf(g), 0.216);
            return true;
        }
    }

    public static int startBuilding(ServerPlayer owner) {
        NpcBuild.Plan plan = NpcBuild.PLANS.get(owner.getUUID());
        setWorkers(owner, plan.workers);
        return workersOn(plan);
    }

    public static int workersOn(NpcBuild.Plan plan) {
        int n = 0;

        for (NpcBrain.State st : NPCS.values()) {
            if (st.build == plan) {
                n++;
            }
        }

        return n;
    }

    public static int setWorkers(ServerPlayer owner, int count) {
        NpcBuild.Plan plan = NpcBuild.PLANS.get(owner.getUUID());
        if (plan == null) {
            return 0;
        } else {
            plan.workers = Math.max(0, count);
            BlockPos site = plan.tasks.isEmpty() ? owner.blockPosition() : plan.tasks.get(0).pos();
            List<Entry<LivingEntity, NpcBrain.State>> mine = new ArrayList<>();

            for (Entry<LivingEntity, NpcBrain.State> e : NPCS.entrySet()) {
                LivingEntity m = e.getKey();
                if (m instanceof Mannequin && m.isAlive() && m.level() == owner.level() && owner.getUUID().equals(e.getValue().owner)) {
                    mine.add(e);
                }
            }

            mine.sort(
                Comparator.<Entry<LivingEntity, NpcBrain.State>>comparingInt(ex -> ((NpcBrain.State)ex.getValue()).build == plan ? 0 : 1)
                    .thenComparingDouble(ex -> ((LivingEntity)ex.getKey()).blockPosition().distSqr(site))
            );
            int limit = plan.workers <= 0 ? Integer.MAX_VALUE : plan.workers;
            int n = 0;

            for (Entry<LivingEntity, NpcBrain.State> ex : mine) {
                NpcBrain.State st = ex.getValue();
                if (n < limit) {
                    st.build = plan;
                    if (ex.getKey() instanceof NpcCrowd.Member npc) {
                        npc.solsmod$happened();
                    }
                    n++;
                } else if (st.build == plan) {
                    if (st.task != null) {
                        plan.claimed.remove(st.task.pos());
                    }

                    st.task = null;
                    st.build = null;
                }
            }

            return n;
        }
    }

    public static int equipNpcs(ServerPlayer owner, EquipmentSlot slot, ItemStack stack) {
        return equipNpcs(owner, slot, stack, null);
    }

    public static int equipNpcs(ServerPlayer owner, EquipmentSlot slot, ItemStack stack, String group) {
        int n = 0;

        for (Entry<LivingEntity, NpcBrain.State> e : NPCS.entrySet()) {
            if (e.getKey() instanceof Mannequin m
                && m.isAlive()
                && owner.getUUID().equals(e.getValue().owner)
                && (group == null || m.entityTags().contains(group))) {
                m.setItemSlot(slot, stack.copy());
                n++;
            }
        }

        return n;
    }

    public static int giveToNpcs(ServerPlayer owner, ItemStack proto, int count) {
        int n = 0;

        for (Entry<LivingEntity, NpcBrain.State> e : NPCS.entrySet()) {
            LivingEntity m = e.getKey();
            if (m instanceof Mannequin && m.isAlive() && owner.getUUID().equals(e.getValue().owner)) {
                int left = count;

                while (left > 0) {
                    int k = Math.min(left, proto.getMaxStackSize());
                    ItemStack rest = NpcInventory.add(m, proto.copyWithCount(k));
                    left -= k - rest.getCount();
                    if (!rest.isEmpty()) {
                        break;
                    }
                }

                n++;
            }
        }

        return n;
    }

    private static boolean buildTick(ServerLevel level, LivingEntity npc, NpcBrain.State s) {
        NpcBuild.Plan plan = s.build;
        if (plan.tasks.isEmpty()) {
            plan.scaffold.removeAll(plan.footprint);

            for (BlockPos sc : plan.scaffold) {
                BlockState st = level.getBlockState(sc);
                if (!st.isAir()) {
                    NpcInventory.add(npc, new ItemStack(st.getBlock().asItem()));
                    level.setBlockAndUpdate(sc, Blocks.AIR.defaultBlockState());
                    NpcPath.changed(sc);
                }
            }

            plan.scaffold.clear();
            if (NpcBuild.PLANS.remove(plan.owner) != null) {
                ServerPlayer owner = level.getServer().getPlayerList().getPlayer(plan.owner);
                if (owner != null) {
                    owner.sendSystemMessage(Component.literal("Your NPCs finished building!").withStyle(ChatFormatting.GREEN));
                }
            }

            s.build = null;
            s.task = null;
            return false;
        } else if (NpcBuild.PLANS.get(plan.owner) != plan) {
            s.build = null;
            s.task = null;
            return false;
        } else {
            if (s.buildWait > 0) {
                s.buildWait--;
                if (s.buildWait % 10 != 0 || !canDoAny(npc, plan)) {
                    return false;
                }

                s.buildWait = 0;
            }

            if (s.task == null || !plan.tasks.contains(s.task)) {
                s.task = null;
                int minY = Integer.MAX_VALUE;

                for (NpcBuild.Task t : plan.tasks) {
                    minY = Math.min(minY, t.pos().getY());
                }

                NpcBuild.Task best = null;
                NpcBuild.Task bestAny = null;
                double bs = Double.MAX_VALUE;
                double ba = Double.MAX_VALUE;
                Map<Item, Boolean> has = new HashMap<>();
                int looked = 0;

                for (NpcBuild.Task t : plan.tasks) {
                    if (looked++ > 5000) {
                        break;
                    }

                    NpcBuild.LivingRef who = plan.claimed.get(t.pos());
                    if ((who == null || who.npc().equals(npc.getUUID()))
                        && (t.state().isAir() || t.pos().getY() <= minY + 1 || supported(level, t.pos()))
                        && (!(t.state().getBlock() instanceof BaseFireBlock) || plan.tasks.size() <= NpcBuild.fireTasks(plan))
                        && (t.state().isAir() || plan.tasks.size() <= 1 || t.state().canSurvive(level, t.pos()))) {
                        double score = Math.sqrt(t.pos().distSqr(npc.blockPosition()))
                            + (t.pos().getY() - minY) * 4.0
                            + plan.fails.getOrDefault(t.pos(), 0).intValue() * 25.0;
                        if (!plan.claimed.isEmpty() && score < bs + 12.0) {
                            for (BlockPos c : plan.claimed.keySet()) {
                                if (Math.abs(c.getX() - t.pos().getX()) <= 2
                                    && Math.abs(c.getZ() - t.pos().getZ()) <= 2
                                    && Math.abs(c.getY() - t.pos().getY()) <= 2) {
                                    score += 4.0;
                                }
                            }
                        }

                        boolean can = freeTask(t)
                            || npc instanceof ServerPlayer
                            || has.computeIfAbsent(t.state().getBlock().asItem(), it -> NpcInventory.count(npc, it) > 0);
                        if (can && score < bs) {
                            bs = score;
                            best = t;
                        }

                        if (score < ba) {
                            ba = score;
                            bestAny = t;
                        }
                    }
                }

                s.task = best != null ? best : bestAny;
                if (s.task == null) {
                    return false;
                }

                plan.claimed.put(s.task.pos(), new NpcBuild.LivingRef(npc.getUUID()));
                s.buildTicks = 0;
                s.path = null;
            }

            NpcBuild.Task t = s.task;
            BlockPos under = BlockPos.containing(npc.getX(), npc.getY() - 0.5, npc.getZ());
            double tdx = t.pos().getX() + 0.5 - npc.getX();
            double tdz = t.pos().getZ() + 0.5 - npc.getZ();
            boolean climbingForIt = s.reachScaffold && s.reachFor == t;
            boolean belowOrAway = t.pos().getY() < npc.getY() - 1.0 || tdx * tdx + tdz * tdz > 16.0;
            if (plan.scaffold.contains(under)
                && npc.onGround()
                && !climbingForIt
                && belowOrAway
                && npc.getEyePosition().distanceTo(Vec3.atCenterOf(t.pos())) > 4.5) {
                if (!(level.getBlockState(under).getBlock() instanceof AirBlock)) {
                    if (dig(npc, s, under, false)) {
                        plan.scaffold.remove(under);
                    }

                    return true;
                }

                plan.scaffold.remove(under);
            }

            BlockState here = level.getBlockState(t.pos());
            if (NpcBuild.done(level, t, here)) {
                finishTask(plan, s);
                return true;
            } else {
                boolean placing = !t.state().isAir();
                Item need = t.state().getBlock().asItem();
                if (level.getGameTime() - plan.lastProgress <= 600L
                    || !(npc.position().distanceTo(Vec3.atCenterOf(t.pos())) < 24.0)
                    || placing && !freeTask(t) && NpcInventory.count(npc, need) <= 0 && !(npc instanceof ServerPlayer)) {
                    boolean free = freeTask(t);
                    if (placing && !free && !(npc instanceof ServerPlayer) && NpcInventory.count(npc, need) == 0) {
                        return fetch(level, npc, s, plan, need);
                    } else if (++s.buildTicks > 240) {
                        int fails = plan.fails.merge(t.pos(), 1, Integer::sum);
                        if (fails >= 3 && npc.position().distanceTo(Vec3.atCenterOf(t.pos())) < 10.0) {
                            if (placing) {
                                if (!free && !(npc instanceof ServerPlayer)) {
                                    NpcInventory.takeOne(npc, st -> st.is(need));
                                }

                                NpcBuild.place(level, plan, t);
                                npc.swing(InteractionHand.MAIN_HAND, true);
                                level.playSound(null, t.pos(), t.state().getSoundType().getPlaceSound(), SoundSource.BLOCKS, 1.0F, 0.9F);
                            } else if (!level.getBlockState(t.pos()).isAir()) {
                                level.destroyBlock(t.pos(), true, npc);
                                NpcPath.changed(t.pos());
                            }

                            finishTask(plan, s);
                            return true;
                        } else {
                            plan.claimed.remove(t.pos());
                            plan.tasks.remove(t);
                            plan.tasks.add(t);
                            s.task = null;
                            return true;
                        }
                    } else if (npc.getEyePosition().distanceTo(Vec3.atCenterOf(t.pos())) <= 4.5) {
                        stop(npc);
                        lookAt(npc, Vec3.atCenterOf(t.pos()));
                        if (!here.isAir() && !here.canBeReplaced()) {
                            if (NpcPath.breakableAny(level, t.pos(), 2)) {
                                dig(npc, s, t.pos(), false);
                            } else {
                                finishTask(plan, s);
                            }

                            return true;
                        } else if (!placing) {
                            finishTask(plan, s);
                            return true;
                        } else {
                            List<LivingEntity> inTheWay = level.getEntitiesOfClass(LivingEntity.class, new AABB(t.pos()));
                            boolean playerThere = false;

                            for (LivingEntity o : inTheWay) {
                                if (!(o instanceof Mannequin) && o != npc) {
                                    if (!(o instanceof Player p2 && p2.isSpectator())) {
                                        playerThere = true;
                                    }
                                } else {
                                    BlockPos up = t.pos().above();
                                    if (NpcPath.passable(level, up) && NpcPath.passable(level, up.above())) {
                                        o.teleportTo(o.getX(), t.pos().getY() + 1.0, o.getZ());
                                    } else {
                                        Vec3 away = o.position().subtract(Vec3.atCenterOf(t.pos())).multiply(1.0, 0.0, 1.0);
                                        away = away.lengthSqr() < 1.0E-4 ? new Vec3(1.0, 0.0, 0.0) : away.normalize();
                                        o.teleportTo(o.getX() + away.x * 0.9, o.getY(), o.getZ() + away.z * 0.9);
                                    }
                                }
                            }

                            if (playerThere) {
                                return true;
                            } else {
                                if (!free && !(npc instanceof ServerPlayer)) {
                                    NpcInventory.takeOne(npc, st -> st.is(need));
                                }

                                NpcBuild.place(level, plan, t);
                                npc.swing(InteractionHand.MAIN_HAND, true);
                                SoundType sound = t.state().getSoundType();
                                level.playSound(null, t.pos(), sound.getPlaceSound(), SoundSource.BLOCKS, 1.0F, 0.9F);
                                finishTask(plan, s);
                                return true;
                            }
                        }
                    } else {
                        if (s.reachFor != t || s.reachSpot == null || s.buildTicks % 60 == 0 && !s.reachScaffold && !NpcPath.standable(level, s.reachSpot)) {
                            if (NpcPath.nodesLeft < 300) {
                                return true;
                            }

                            s.reachFor = t;
                            s.reachSpot = reachSpot(level, npc, plan, t.pos());
                            s.reachScaffold = false;
                            if (s.reachSpot == null) {
                                s.reachSpot = scaffoldSpot(level, npc, plan, t.pos());
                                s.reachScaffold = s.reachSpot != null;
                            }

                            s.path = null;
                        }

                        BlockPos spot = s.reachSpot;
                        if (spot == null) {
                            s.buildTicks += 40;
                            moveToward(npc, s, Vec3.atCenterOf(t.pos()), 0.281);
                            return true;
                        } else {
                            double sx = spot.getX() + 0.5 - npc.getX();
                            double sz = spot.getZ() + 0.5 - npc.getZ();
                            boolean onColumn = sx * sx + sz * sz < 0.2025 && npc.getY() >= spot.getY() - 0.5;
                            if (s.reachScaffold && onColumn && t.pos().getY() - npc.getY() > 2.5) {
                                BlockPos base = BlockPos.containing(npc.getX(), npc.getY() + 0.1, npc.getZ());
                                npc.setDeltaMovement((spot.getX() + 0.5 - npc.getX()) * 0.5, npc.getDeltaMovement().y, (spot.getZ() + 0.5 - npc.getZ()) * 0.5);
                                if (!NpcInventory.has(npc, NpcInventory::buildable)) {
                                    s.buildTicks += 20;
                                    return true;
                                } else {
                                    if (npc.onGround()) {
                                        if (!NpcPath.passable(level, base.above(2))) {
                                            s.reachSpot = null;
                                            return true;
                                        }

                                        npc.setJumping(true);
                                        s.scaffoldBase = base;
                                    } else if (s.scaffoldBase != null
                                        && npc.getY() >= s.scaffoldBase.getY() + 1.0
                                        && level.getBlockState(s.scaffoldBase).canBeReplaced()) {
                                        lookAt(npc, Vec3.atCenterOf(s.scaffoldBase));
                                        if (placeBlock(npc, s.scaffoldBase)) {
                                            plan.scaffold.add(s.scaffoldBase);
                                        }

                                        s.scaffoldBase = null;
                                    }

                                    return true;
                                }
                            } else if (sx * sx + sz * sz < 0.09 && Math.abs(npc.getY() - spot.getY()) < 0.6) {
                                s.reachSpot = null;
                                stop(npc);
                                return true;
                            } else {
                                moveToward(npc, s, new Vec3(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5), 0.281);
                                return true;
                            }
                        }
                    }
                } else {
                    if (placing) {
                        if (!freeTask(t) && !(npc instanceof ServerPlayer)) {
                            NpcInventory.takeOne(npc, st -> st.is(need));
                        }

                        NpcBuild.place(level, plan, t);
                        npc.swing(InteractionHand.MAIN_HAND, true);
                    } else if (!level.getBlockState(t.pos()).isAir()) {
                        level.destroyBlock(t.pos(), true, npc);
                        NpcPath.changed(t.pos());
                    }

                    long stuckSince = plan.lastProgress;
                    finishTask(plan, s);
                    plan.lastProgress = stuckSince;
                    return true;
                }
            }
        }
    }

    private static BlockPos reachSpot(ServerLevel level, LivingEntity npc, NpcBuild.Plan plan, BlockPos target) {
        Set<BlockPos> todo = plan.openPositions();
        List<BlockPos> spots = new ArrayList<>();

        for (int dy = -4; dy <= 1; dy++) {
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockPos f = target.offset(dx, dy, dz);
                    if (!f.equals(target) && !f.above().equals(target)) {
                        Vec3 eye = new Vec3(f.getX() + 0.5, f.getY() + 1.62, f.getZ() + 0.5);
                        if (!(eye.distanceTo(Vec3.atCenterOf(target)) > 4.3) && !todo.contains(f) && !todo.contains(f.above()) && NpcPath.standable(level, f)) {
                            spots.add(f);
                        }
                    }
                }
            }
        }

        BlockPos me = npc.blockPosition();
        spots.sort(Comparator.comparingDouble(fx -> fx.distSqr(me)));

        for (int i = 0; i < Math.min(4, spots.size()); i++) {
            if (canWalkTo(level, npc, spots.get(i))) {
                return spots.get(i);
            }
        }

        return null;
    }

    private static boolean canWalkTo(ServerLevel level, LivingEntity npc, BlockPos spot) {
        BlockPos feet = BlockPos.containing(npc.getX(), npc.getY() + 0.2, npc.getZ());
        if (feet.distManhattan(spot) <= 1) {
            return true;
        } else {
            List<NpcPath.Node> path = NpcPath.findNear(level, feet, spot, 250);
            return !path.isEmpty() && path.get(path.size() - 1).pos().distManhattan(spot) <= 1;
        }
    }

    private static BlockPos scaffoldSpot(ServerLevel level, LivingEntity npc, NpcBuild.Plan plan, BlockPos target) {
        Set<BlockPos> todo = plan.openPositions();
        List<BlockPos> found = new ArrayList<>();

        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (dx != 0 || dz != 0) {
                    MutableBlockPos m = new MutableBlockPos(target.getX() + dx, target.getY() - 1, target.getZ() + dz);

                    int depth;
                    for (depth = 0; depth < 24 && NpcPath.passable(level, m) && !todo.contains(m.immutable()); depth++) {
                        m.move(0, -1, 0);
                    }

                    BlockPos feet = m.above().immutable();
                    if (depth >= 2 && depth < 24 && NpcPath.standable(level, feet)) {
                        boolean clear = true;

                        for (int y = feet.getY(); y <= target.getY() + 1 && clear; y++) {
                            BlockPos q = new BlockPos(feet.getX(), y, feet.getZ());
                            clear = (NpcPath.passable(level, q) || y >= target.getY()) && !todo.contains(q);
                        }

                        if (clear) {
                            found.add(feet);
                        }
                    }
                }
            }
        }

        BlockPos me = npc.blockPosition();
        found.sort(Comparator.comparingDouble(f -> Math.abs(f.getX() - target.getX()) + Math.abs(f.getZ() - target.getZ()) + f.distSqr(me) * 0.01));

        for (int i = 0; i < Math.min(4, found.size()); i++) {
            if (canWalkTo(level, npc, found.get(i))) {
                return found.get(i);
            }
        }

        return null;
    }

    static boolean freeTask(NpcBuild.Task t) {
        BlockState st = t.state();
        return st.isAir()
            || st.getBlock().asItem() == Items.AIR
            || st.getBlock() instanceof BedBlock && st.getValue(BedBlock.PART) == BedPart.HEAD
            || st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;
    }

    private static boolean supported(ServerLevel level, BlockPos p) {
        for (Direction d : Direction.values()) {
            if (!level.getBlockState(p.relative(d)).canBeReplaced()) {
                return true;
            }
        }

        return false;
    }

    private static boolean canDoAny(LivingEntity npc, NpcBuild.Plan plan) {
        int looked = 0;
        Set<Item> seen = new HashSet<>();

        for (NpcBuild.Task t : plan.tasks) {
            if (looked++ <= 400) {
                if (plan.claimed.containsKey(t.pos())) {
                    continue;
                }

                Item it = t.state().getBlock().asItem();
                if (!freeTask(t) && (!seen.add(it) || NpcInventory.count(npc, it) <= 0)) {
                    continue;
                }

                return true;
            }
            break;
        }

        return false;
    }

    private static void finishTask(NpcBuild.Plan plan, NpcBrain.State s) {
        plan.scaffold.remove(s.task.pos());
        if (plan.level != null) {
            plan.lastProgress = plan.level.getGameTime();
        }

        plan.tasks.remove(s.task);
        plan.claimed.remove(s.task.pos());
        s.task = null;
        s.buildTicks = 0;
    }

    private static boolean fetch(ServerLevel level, LivingEntity npc, NpcBrain.State s, NpcBuild.Plan plan, Item need) {
        if (plan.supplied) {
            int left = 0;

            for (NpcBuild.Task t : plan.tasks) {
                if (t.state().getBlock().asItem() == need) {
                    left++;
                }
            }

            NpcInventory.add(npc, new ItemStack(need, Math.max(1, Math.min(64, left))));
            return true;
        } else {
            LivingEntity mate = null;
            double best = 2304.0;

            for (Entry<LivingEntity, NpcBrain.State> e : NPCS.entrySet()) {
                LivingEntity o = e.getKey();
                NpcBrain.State os = e.getValue();
                boolean mateNeedsIt = os.task != null && os.task.state().getBlock().asItem() == need && NpcInventory.count(o, need) <= 1;
                if (o != npc
                    && o instanceof Mannequin
                    && o.isAlive()
                    && o.level() == level
                    && plan.owner.equals(os.owner)
                    && NpcInventory.count(o, need) >= 1
                    && !mateNeedsIt) {
                    double d = o.distanceToSqr(npc);
                    if (d < best) {
                        best = d;
                        mate = o;
                    }
                }
            }

            if (mate != null) {
                if (!(npc.distanceTo(mate) <= 3.0)) {
                    moveToward(npc, s, mate.position(), 0.281);
                    return true;
                } else {
                    int take = Math.max(1, Math.min(64, NpcInventory.count(mate, need) / 2));
                    int moved = 0;

                    for (int i = 0; i < take; i++) {
                        ItemStack one = NpcInventory.takeOne(mate, st -> st.is(need));
                        if (one.isEmpty()) {
                            break;
                        }

                        ItemStack rest = NpcInventory.add(npc, one);
                        if (!rest.isEmpty()) {
                            NpcInventory.add(mate, rest);
                            break;
                        }

                        moved++;
                    }

                    if (moved > 0) {
                        lookAt(npc, mate.getEyePosition());
                        level.playSound(null, npc.getX(), npc.getY(), npc.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.3F, 1.2F);
                    }

                    return true;
                }
            } else {
                if (s.jobTarget == null || !NpcBuild.sourcesFor(need).contains(level.getBlockState(s.jobTarget).getBlock())) {
                    s.jobTarget = null;
                    List<BlockPos> spots = NpcJobs.scan(level, npc.blockPosition(), NpcBuild.sourcesFor(need));
                    spots.removeIf(p -> plan.tasks.stream().anyMatch(tx -> tx.pos().equals(p)));
                    if (spots.isEmpty()) {
                        long now = level.getGameTime();
                        if (now - plan.warned.getOrDefault(need, -100000L) > 1200L) {
                            plan.warned.put(need, now);
                            ServerPlayer owner = level.getServer().getPlayerList().getPlayer(plan.owner);
                            if (owner != null) {
                                owner.sendSystemMessage(
                                    Component.literal(
                                            "Your NPCs need "
                                                + new ItemStack(need).getHoverName().getString()
                                                + " to keep building (none to mine nearby). /npc-build supply gives them everything missing; they carry on by themselves once they have it"
                                        )
                                        .withStyle(ChatFormatting.YELLOW)
                                );
                            }
                        }

                        plan.claimed.remove(s.task.pos());
                        s.task = null;
                        s.buildWait = 100;
                        return false;
                    }

                    s.jobTarget = spots.get(0);
                    s.jobTicks = 0;
                }

                if (++s.jobTicks > 900) {
                    s.jobTarget = null;
                    return true;
                } else {
                    BlockPos tx = s.jobTarget;
                    if (npc.getEyePosition().distanceTo(Vec3.atCenterOf(tx)) <= 4.5) {
                        if (dig(npc, s, tx, false)) {
                            s.jobTarget = null;
                        }

                        return true;
                    } else {
                        moveToward(npc, s, Vec3.atCenterOf(tx), 0.281);
                        return true;
                    }
                }
            }
        }
    }

    public static int assignJob(ServerPlayer owner, NpcJobs.Job job, int max) {
        List<LivingEntity> mine = new ArrayList<>();

        for (Entry<LivingEntity, NpcBrain.State> e : NPCS.entrySet()) {
            LivingEntity m = e.getKey();
            if (m.isAlive() && m.level() == owner.level() && owner.getUUID().equals(e.getValue().owner) && m.distanceTo(owner) < 64.0F) {
                mine.add(m);
            }
        }

        mine.sort(Comparator.comparingDouble(mx -> mx.distanceToSqr(owner)));
        int n = 0;

        for (LivingEntity m : mine) {
            if (n >= max) {
                break;
            }

            NpcBrain.State s = NPCS.get(m);
            s.job = job;
            if (m instanceof NpcCrowd.Member npc) {
                npc.solsmod$happened();
            }
            s.jobTarget = null;
            s.target = null;
            s.path = null;
            n++;
        }

        return n;
    }

    public static int stopJobs(UUID owner) {
        int n = 0;

        for (NpcBrain.State s : NPCS.values()) {
            if (s.job != null && s.job.owner.equals(owner)) {
                s.job.remaining = 0;
                n++;
            }
        }

        return n;
    }

    private static void jobTick(ServerLevel level, LivingEntity npc, NpcBrain.State s) {
        NpcJobs.Job job = s.job;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(job.owner);
        boolean done = job.remaining <= 0 || job.spots.isEmpty() && s.jobTarget == null;
        if (done) {
            if (s.digPos != null) {
                level.destroyBlockProgress(npc.getId(), s.digPos, -1);
                s.digPos = null;
            }

            if (owner == null || owner.level() != level) {
                s.job = null;
            } else if (npc.distanceTo(owner) > 3.0) {
                moveToward(npc, s, owner.position(), 0.281);
            } else {
                synchronized (job.bag) {
                    for (ItemStack st : job.bag) {
                        ItemEntity item = new ItemEntity(level, owner.getX(), owner.getY() + 0.5, owner.getZ(), st);
                        item.setNoPickUpDelay();
                        level.addFreshEntity(item);
                    }

                    if (!job.bag.isEmpty()) {
                        owner.sendOverlayMessage(Component.literal("Your NPCs brought back the " + job.what + "!").withStyle(ChatFormatting.AQUA));
                    }

                    job.bag.clear();
                }

                s.job = null;
                stop(npc);
            }
        } else {
            if (s.jobTarget == null || !job.blocks.contains(level.getBlockState(s.jobTarget).getBlock())) {
                s.jobTarget = null;
                BlockPos best = null;
                double bd = Double.MAX_VALUE;

                for (BlockPos b : job.spots) {
                    double d = b.distSqr(npc.blockPosition());
                    if (d < bd) {
                        bd = d;
                        best = b;
                    }
                }

                if (best == null) {
                    return;
                }

                job.spots.remove(best);
                if (!job.blocks.contains(level.getBlockState(best).getBlock())) {
                    return;
                }

                s.jobTarget = best;
                s.jobTicks = 0;
                s.path = null;
            }

            if (++s.jobTicks > 1200) {
                s.jobTarget = null;
            } else {
                BlockPos t = s.jobTarget;
                if (npc.getEyePosition().distanceTo(Vec3.atCenterOf(t)) <= 4.5) {
                    if (dig(npc, s, t, true)) {
                        job.remaining--;
                        s.jobTarget = null;
                    }
                } else {
                    moveToward(npc, s, Vec3.atCenterOf(t), 0.281);
                }
            }
        }
    }

    private static boolean boat(LivingEntity npc, NpcBrain.State s, Vec3 goal) {
        ServerLevel level = (ServerLevel)npc.level();
        if (npc.getVehicle() instanceof AbstractBoat boat) {
            Vec3 to = new Vec3(goal.x - boat.getX(), 0.0, goal.z - boat.getZ());
            double d = to.length();
            Vec3 dir = d < 0.001 ? Vec3.ZERO : to.scale(1.0 / d);
            BlockPos ahead = BlockPos.containing(boat.getX() + dir.x * 1.6, boat.getY() - 0.2, boat.getZ() + dir.z * 1.6);
            boolean waterAhead = level.getFluidState(ahead).is(FluidTags.WATER)
                || level.getFluidState(ahead.below()).is(FluidTags.WATER)
                || level.getFluidState(ahead.above()).is(FluidTags.WATER);
            if (!(d < 2.0) && waterAhead) {
                float yaw = (float)Math.toDegrees(Math.atan2(-dir.x, dir.z));
                boat.setYRot(yaw);
                boat.setDeltaMovement(dir.x * 0.38, boat.getDeltaMovement().y, dir.z * 0.38);
                lookAt(npc, goal);
                return true;
            } else {
                npc.stopRiding();
                ItemStack item = new ItemStack(BuiltInRegistries.ITEM.getValue(BuiltInRegistries.ENTITY_TYPE.getKey(boat.getType())));
                boat.discard();
                ItemStack left = NpcInventory.add(npc, item);
                if (!left.isEmpty()) {
                    npc.spawnAtLocation(level, left);
                }

                npc.setDeltaMovement(dir.x * 0.5, 0.5, dir.z * 0.5);
                s.boatCooldown = 80;
                s.path = null;
                return true;
            }
        } else {
            BlockPos under = BlockPos.containing(npc.getX(), npc.getY() - 0.3, npc.getZ());
            boolean onWater = npc.isInWater() || level.getFluidState(under).is(FluidTags.WATER);
            if (s.boatCooldown > 0) {
                s.boatCooldown--;
                return false;
            } else if (onWater && !npc.isPassenger() && !(npc instanceof Player)) {
                Vec3 to = new Vec3(goal.x - npc.getX(), 0.0, goal.z - npc.getZ());
                if (to.length() < 6.0) {
                    return false;
                } else {
                    Vec3 dir = to.normalize();
                    BlockPos far = BlockPos.containing(npc.getX() + dir.x * 4.0, npc.getY(), npc.getZ() + dir.z * 4.0);
                    if (!level.getFluidState(far).is(FluidTags.WATER) && !level.getFluidState(far.below()).is(FluidTags.WATER)) {
                        return false;
                    } else {
                        ItemStack boatItem = NpcInventory.takeOne(npc, st -> st.getItem() instanceof BoatItem);
                        if (boatItem.isEmpty()) {
                            return false;
                        } else {
                            Identifier id = BuiltInRegistries.ITEM.getKey(boatItem.getItem());
                            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
                            if ((type == null ? null : type.create(level, EntitySpawnReason.SPAWN_ITEM_USE)) instanceof AbstractBoat boatx) {
                                boatx.snapTo(npc.getX(), npc.getY() + 0.3, npc.getZ(), (float)Math.toDegrees(Math.atan2(-dir.x, dir.z)), 0.0F);
                                level.addFreshEntity(boatx);
                                npc.startRiding(boatx, true, true);
                                s.path = null;
                                return true;
                            } else {
                                NpcInventory.add(npc, boatItem);
                                return false;
                            }
                        }
                    }
                }
            } else {
                return false;
            }
        }
    }

    private static boolean swim(LivingEntity npc, NpcBrain.State s, Vec3 goal, double speed) {
        Level level = npc.level();
        BlockPos feet = BlockPos.containing(npc.getX(), npc.getY() + 0.1, npc.getZ());
        boolean w0 = level.getFluidState(feet).is(FluidTags.WATER);
        boolean w1 = level.getFluidState(feet.below()).is(FluidTags.WATER);
        boolean w2 = level.getFluidState(feet.below(2)).is(FluidTags.WATER);
        boolean deep = w0 && w1 || w1 && w2;
        if (deep && !w0) {
            feet = feet.below();
        }

        if (deep && !npc.isPassenger()) {
            Vec3 target = goal;
            if (s.path != null && s.pathIdx < s.path.size()) {
                BlockPos n = s.path.get(s.pathIdx).pos();
                target = new Vec3(n.getX() + 0.5, n.getY(), n.getZ() + 0.5);
                if (new Vec3(target.x - npc.getX(), 0.0, target.z - npc.getZ()).length() < 0.8) {
                    s.pathIdx++;
                }
            }

            Vec3 to = new Vec3(target.x - npc.getX(), 0.0, target.z - npc.getZ());
            double d = to.length();
            if (d < 0.5) {
                return false;
            } else {
                int top = feet.getY();

                while (level.getFluidState(new BlockPos(feet.getX(), top + 1, feet.getZ())).is(FluidTags.WATER) && top < feet.getY() + 20) {
                    top++;
                }

                double wantY = Math.min(top - 0.6, Math.max(target.y, top - 1.6));
                if (target.y > top - 0.5) {
                    wantY = target.y;
                }

                double vy = Math.max(-0.12, Math.min(0.12, (wantY - npc.getY()) * 0.15));
                Vec3 dir = to.scale(1.0 / d);
                npc.setSwimming(true);
                npc.setPose(Pose.SWIMMING);
                npc.setSprinting(true);
                npc.setDeltaMovement(dir.x * 0.28, vy, dir.z * 0.28);
                lookAt(npc, new Vec3(target.x, npc.getEyeY(), target.z));
                if (npc.horizontalCollision) {
                    npc.setDeltaMovement(dir.x * 0.2, 0.3, dir.z * 0.2);
                }

                return true;
            }
        } else {
            if (npc.isSwimming() && !npc.isInWater()) {
                npc.setSwimming(false);
                npc.setPose(Pose.STANDING);
            }

            return false;
        }
    }

    public static int food(LivingEntity npc) {
        Integer f = (Integer)npc.getAttached(FOOD);
        return f == null ? 20 : f;
    }

    private static void setFood(LivingEntity npc, int f) {
        npc.setAttached(FOOD, Math.max(0, Math.min(20, f)));
    }

    private static void hunger(ServerLevel level, LivingEntity npc, NpcBrain.State s) {
        if (!(npc instanceof Player)) {
            int t = npc.tickCount;
            int f = food(npc);
            if (t % 600 == 0 || npc.isSprinting() && t % 200 == 0) {
                setFood(npc, --f);
            }

            if (t % 10 == 0) {
                pickUpFood(level, npc);
            }

            if (s.eatCooldown > 0) {
                s.eatCooldown--;
            }

            if (s.eatCooldown == 0 && (f <= 14 || f < 18 && npc.getHealth() < npc.getMaxHealth() * 0.6F)) {
                ItemStack meal = NpcInventory.takeOne(npc, st -> st.has(DataComponents.FOOD));
                if (!meal.isEmpty()) {
                    FoodProperties props = meal.get(DataComponents.FOOD);
                    int n = props == null ? 4 : props.nutrition();
                    setFood(npc, f + n);
                    f = food(npc);
                    Item eaten = meal.getItem();
                    meal.finishUsingItem(level, npc);
                    npc.swing(InteractionHand.MAIN_HAND, true);
                    s.eatCooldown = 40;
                    level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, eaten), npc.getX(), npc.getEyeY() - 0.2, npc.getZ(), 8, 0.2, 0.1, 0.2, 0.05);
                }
            }

            if (t % 80 == 0) {
                if (f >= 18 && npc.getHealth() < npc.getMaxHealth()) {
                    npc.heal(1.0F);
                } else if (f <= 0 && npc.getHealth() > Math.min(10.0F, npc.getMaxHealth() * 0.5F)) {
                    npc.hurtServer(level, level.damageSources().starve(), 1.0F);
                }
            }

            if (f < 10 && s.target == null && t % 20 == 0 && !NpcInventory.has(npc, st -> st.has(DataComponents.FOOD))) {
                LivingEntity prey = null;
                double best = 576.0;

                for (Animal a : level.getEntitiesOfClass(
                    Animal.class,
                    npc.getBoundingBox().inflate(24.0),
                    x -> x.isAlive() && !x.isBaby() && !x.hasCustomName() && !x.isLeashed() && isFoodAnimal(x)
                )) {
                    double d = a.distanceToSqr(npc);
                    if (d < best) {
                        best = d;
                        prey = a;
                    }
                }

                if (prey != null) {
                    claim(prey, s);
                }
            }
        }
    }

    private static boolean isFoodAnimal(Animal a) {
        String id = BuiltInRegistries.ENTITY_TYPE.getKey(a.getType()).getPath();

        return switch (id) {
            case "cow", "pig", "chicken", "sheep", "rabbit", "mooshroom", "goat", "hoglin" -> true;
            default -> false;
        };
    }

    private static void pickUpFood(ServerLevel level, LivingEntity npc) {
        for (ItemEntity item : level.getEntitiesOfClass(
            ItemEntity.class, npc.getBoundingBox().inflate(2.0), it -> it.isAlive() && !it.hasPickUpDelay() && it.getItem().has(DataComponents.FOOD)
        )) {
            ItemStack left = NpcInventory.add(npc, item.getItem().copy());
            if (left.isEmpty()) {
                level.playSound(null, npc.getX(), npc.getY(), npc.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL, 0.2F, 1.4F);
                item.discard();
            } else {
                item.setItem(left);
            }
        }
    }

    private static int digMode() {
        String var0 = OrbitalStrikeWemmbuMod.getConfig().getNpcDig();

        return switch (var0) {
            case "off" -> 0;
            case "anything" -> 2;
            default -> 1;
        };
    }

    private static boolean work(LivingEntity npc, NpcBrain.State s, NpcPath.Node n, BlockPos feet) {
        Level level = npc.level();
        BlockPos at = n.pos();
        switch (n.move()) {
            case DIG:
            case DIG_DOWN:
                List<BlockPos> cells = new ArrayList<>();
                if (n.move() == NpcPath.Move.DIG_DOWN) {
                    cells.add(at);
                } else {
                    if (at.getY() > feet.getY()) {
                        cells.add(feet.above(2));
                    }

                    cells.add(at.above());
                    cells.add(at);
                }

                for (BlockPos c : cells) {
                    if (!NpcPath.passable(level, c) && !level.getBlockState(c).getCollisionShape(level, c).isEmpty()) {
                        dig(npc, s, c, false);
                        return true;
                    }
                }

                if (n.move() == NpcPath.Move.DIG_DOWN) {
                    Vec3 v = npc.getDeltaMovement();
                    npc.setDeltaMovement((at.getX() + 0.5 - npc.getX()) * 0.3, v.y, (at.getZ() + 0.5 - npc.getZ()) * 0.3);
                    return true;
                }

                if (at.getY() > feet.getY() && npc.onGround()) {
                    npc.setJumping(true);
                }

                return false;
            case BRIDGE:
                BlockPos floor = at.below();
                double bx = floor.getX() + 0.5 - npc.getX();
                double bz = floor.getZ() + 0.5 - npc.getZ();
                if (level.getBlockState(floor).canBeReplaced() && npc.onGround() && bx * bx + bz * bz <= 2.5600000000000005) {
                    lookAt(npc, Vec3.atCenterOf(floor));
                    stop(npc);
                    if (placeBlock(npc, floor)) {
                        if (s.build != null) {
                            s.build.scaffold.add(floor);
                        } else {
                            remember(s, floor, level);
                        }
                    }

                    return true;
                }

                return false;
            case PILLAR:
                BlockPos below = at.below();
                BlockPos head = at.above();
                if (level.getBlockState(below).canBeReplaced()
                    && !NpcPath.passable(level, head)
                    && !level.getBlockState(head).getCollisionShape(level, head).isEmpty()) {
                    dig(npc, s, head, false);
                    return true;
                } else {
                    if (level.getBlockState(below).canBeReplaced()) {
                        lookAt(npc, new Vec3(below.getX() + 0.5, below.getY(), below.getZ() + 0.5));
                        Vec3 v = npc.getDeltaMovement();
                        npc.setDeltaMovement((below.getX() + 0.5 - npc.getX()) * 0.5, v.y, (below.getZ() + 0.5 - npc.getZ()) * 0.5);
                        if (npc.onGround()) {
                            npc.setJumping(true);
                        } else if (npc.getY() >= below.getY() + 1.0
                            && Math.abs(below.getX() + 0.5 - npc.getX()) < 0.45
                            && Math.abs(below.getZ() + 0.5 - npc.getZ()) < 0.45
                            && placeBlock(npc, below)) {
                            if (s.build != null) {
                                s.build.scaffold.add(below);
                            } else {
                                remember(s, below, level);
                            }
                        }

                        return true;
                    }

                    return false;
                }
            default:
                return false;
        }
    }

    private static void hold(LivingEntity npc, ToDoubleFunction<ItemStack> score) {
        if (!(npc instanceof Player)) {
            List<ItemStack> inv = NpcInventory.of(npc);
            ItemStack cur = npc.getMainHandItem();
            double best = score.applyAsDouble(cur);
            int pick = -1;

            for (int i = 0; i < 9; i++) {
                ItemStack it = inv.get(i);
                if (!it.isEmpty()) {
                    double v = score.applyAsDouble(it);
                    if (v > best + 1.0E-6) {
                        best = v;
                        pick = i;
                    }
                }
            }

            if (pick >= 0) {
                ItemStack chosen = inv.get(pick);
                inv.set(pick, cur.copy());
                npc.setItemSlot(EquipmentSlot.MAINHAND, chosen);
            }
        }
    }

    private static double weaponScore(ItemStack st) {
        if (st.isEmpty()) {
            return 1.0;
        } else {
            ItemAttributeModifiers mods = st.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
            return mods.compute(Attributes.ATTACK_DAMAGE, 1.0, EquipmentSlot.MAINHAND);
        }
    }

    private static ItemStack bestTool(LivingEntity npc, BlockState state) {
        ItemStack best = npc.getMainHandItem();
        float bs = best.getDestroySpeed(state);
        if (!(npc instanceof Player)) {
            for (ItemStack it : NpcInventory.of(npc)) {
                if (!it.isEmpty() && it.getDestroySpeed(state) > bs) {
                    best = it;
                    bs = it.getDestroySpeed(state);
                }
            }
        }

        return best;
    }

    private static boolean needsWork(Level level, NpcPath.Node n) {
        return switch (n.move()) {
            case DIG -> !NpcPath.passable(level, n.pos()) || !NpcPath.passable(level, n.pos().above());
            case DIG_DOWN -> !NpcPath.passable(level, n.pos());
            case BRIDGE, PILLAR -> level.getBlockState(n.pos().below()).canBeReplaced();
            default -> false;
        };
    }

    private static boolean placeBlock(LivingEntity npc, BlockPos pos) {
        Level level = npc.level();
        boolean against = false;

        for (Direction d : Direction.values()) {
            BlockPos q = pos.relative(d);
            if (!level.getBlockState(q).canBeReplaced()) {
                against = true;
                break;
            }
        }

        if (against && !(npc.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) > 4.5)) {
            NpcBrain.State me = NPCS.get(npc);
            Set<Item> keep = me != null && me.build != null ? me.build.materials : Set.of();
            ItemStack block = NpcInventory.takeOne(npc, st -> NpcInventory.buildable(st) && JUNK.contains(st.getItem()));
            if (block.isEmpty()) {
                block = NpcInventory.takeOne(npc, st -> NpcInventory.buildable(st) && !keep.contains(st.getItem()));
            }

            if (!block.isEmpty() && block.getItem() instanceof BlockItem bi) {
                BlockState var15 = bi.getBlock().defaultBlockState();
                level.setBlockAndUpdate(pos, var15);
                NpcPath.changed(pos);
                npc.swing(InteractionHand.MAIN_HAND, true);
                SoundType sound = var15.getSoundType();
                level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, 1.0F, 0.9F);
                return true;
            } else {
                NPCS.computeIfPresent(npc, (k, st) -> {
                    st.path = null;
                    return (NpcBrain.State)st;
                });
                return false;
            }
        } else {
            return false;
        }
    }

    static boolean dig(LivingEntity npc, NpcBrain.State s, BlockPos pos, boolean keep) {
        ServerLevel level = (ServerLevel)npc.level();
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            s.digPos = null;
            return true;
        } else {
            if (!pos.equals(s.digPos)) {
                s.digPos = pos;
                s.digTicks = 0;
                hold(npc, it -> it.getDestroySpeed(state) + (it.isCorrectToolForDrops(state) ? 0.5 : 0.0));
            }

            stop(npc);
            lookAt(npc, Vec3.atCenterOf(pos));
            float hardness = Math.max(0.0F, state.getDestroySpeed(level, pos));
            ItemStack tool = bestTool(npc, state);
            float speed = Math.max(1.0F, tool.getDestroySpeed(state));
            boolean right = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state) || npc instanceof Player;
            if (npc instanceof Player) {
                speed = Math.max(speed, 6.0F);
            }

            int total = Math.max(2, (int)Math.ceil(hardness * (right ? 30.0F : 100.0F) / speed));
            s.digTicks++;
            if (s.digTicks % 5 == 1) {
                npc.swing(InteractionHand.MAIN_HAND, true);
            }

            level.destroyBlockProgress(npc.getId(), pos, Math.min(9, s.digTicks * 10 / total));
            if (s.digTicks < total) {
                return false;
            } else {
                level.destroyBlockProgress(npc.getId(), pos, -1);
                boolean drops = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state) || npc instanceof Player;
                List<ItemStack> got = drops
                    ? Block.getDrops(state, level, pos, level.getBlockEntity(pos), npc, tool.isEmpty() ? new ItemStack(Items.IRON_PICKAXE) : tool)
                    : List.of();
                level.destroyBlock(pos, false, npc);
                NpcPath.changed(pos);

                for (ItemStack drop : got) {
                    if (keep && s.job != null) {
                        s.job.bag.add(drop);
                    } else {
                        ItemStack left = NpcInventory.add(npc, drop);
                        if (!left.isEmpty()) {
                            Block.popResource(level, pos, left);
                        }
                    }
                }

                s.digPos = null;
                s.digTicks = 0;
                return true;
            }
        }
    }

    private static void steer(LivingEntity npc, NpcBrain.State s, Vec3 goal, double speed) {
        Vec3 dir = new Vec3(goal.x - npc.getX(), 0.0, goal.z - npc.getZ());
        if (dir.lengthSqr() < 1.0E-4) {
            stop(npc);
        } else {
            dir = dir.normalize();
            if (edgeAhead(npc, dir.x, dir.z) && !npc.isInWater()) {
                s.goal = null;
                s.path = null;
                stop(npc);
            } else {
                Vec3 v = npc.getDeltaMovement();
                npc.setDeltaMovement(dir.x * speed, v.y, dir.z * speed);
                boolean wet = npc.isInWater() || npc.isInLava();
                npc.setJumping(npc.horizontalCollision && npc.onGround() || wet);
                s.stuck = npc.horizontalCollision ? s.stuck + 1 : 0;
            }
        }
    }

    private static boolean directOk(Level level, LivingEntity npc, BlockPos feet, BlockPos target, Vec3 goal) {
        if (target.getY() == feet.getY() && !npc.isInWater() && !npc.onClimbable()) {
            double dx = goal.x - npc.getX();
            double dz = goal.z - npc.getZ();
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len > 24.0) {
                return false;
            } else {
                int steps = (int)Math.ceil(len / 0.5);

                for (int i = 1; i <= steps; i++) {
                    double f = (double)i / steps;

                    for (double off = -0.3; off <= 0.31; off += 0.6) {
                        double px = npc.getX() + dx * f + -dz / Math.max(len, 0.001) * off;
                        double pz = npc.getZ() + dz * f + dx / Math.max(len, 0.001) * off;
                        BlockPos c = BlockPos.containing(px, feet.getY(), pz);
                        if (!NpcPath.standable(level, c) || level.getFluidState(c).is(FluidTags.WATER)) {
                            return false;
                        }
                    }
                }

                return true;
            }
        } else {
            return false;
        }
    }

    private static BlockPos groundNear(Level level, BlockPos p) {
        if (NpcPath.standable(level, p)) {
            return p;
        } else {
            for (int k = 1; k <= 4; k++) {
                if (NpcPath.standable(level, p.below(k))) {
                    return p.below(k);
                }

                if (NpcPath.standable(level, p.above(k))) {
                    return p.above(k);
                }
            }

            return p;
        }
    }

    private static void separate(LivingEntity npc) {
        if (npc.tickCount % 5 == 0) {
            Iterator var1 = npc.level()
                .getEntitiesOfClass(LivingEntity.class, npc.getBoundingBox().inflate(0.15), o -> o != npc && NPCS.containsKey(o))
                .iterator();
            if (var1.hasNext()) {
                LivingEntity other = (LivingEntity)var1.next();
                double dx = npc.getX() - other.getX();
                double dz = npc.getZ() - other.getZ();
                double len = Math.sqrt(dx * dx + dz * dz);
                if (len < 0.001) {
                    dx = npc.getRandom().nextDouble() - 0.5;
                    dz = npc.getRandom().nextDouble() - 0.5;
                    len = Math.sqrt(dx * dx + dz * dz);
                }

                BlockPos to = BlockPos.containing(npc.getX() + dx / len * 0.6, npc.getY() + 0.2, npc.getZ() + dz / len * 0.6);
                if (npc.onGround() && NpcPath.standable(npc.level(), to) && !edgeAhead(npc, dx, dz)) {
                    Vec3 v = npc.getDeltaMovement();
                    npc.setDeltaMovement(v.x + dx / len * 0.12, v.y, v.z + dz / len * 0.12);
                }
            }
        }
    }

    private static void stop(LivingEntity npc) {
        Vec3 v = npc.getDeltaMovement();
        npc.setDeltaMovement(v.x * 0.5, npc.onClimbable() && !npc.onGround() ? Math.max(v.y, 0.0) : v.y, v.z * 0.5);
        npc.setJumping(npc.isInWater() || npc.isInLava());
        npc.setSprinting(false);
        separate(npc);
    }

    private static void lookAt(LivingEntity npc, Vec3 p) {
        double dx = p.x - npc.getX();
        double dz = p.z - npc.getZ();
        double dy = p.y - npc.getEyeY();
        float yaw = (float)(Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        npc.setYRot(yaw);
        npc.setYHeadRot(yaw);
        npc.setYBodyRot(yaw);
        npc.setXRot(Mth.clamp((float)(-Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * (180.0 / Math.PI)), -90.0F, 90.0F));
        NpcBrain.State s = NPCS.get(npc);
        if (s != null) {
            s.lookTick = npc.tickCount;
        }
    }

    private NpcBrain() {
    }

    private static final class State {
        Vec3 home;
        Vec3 goal;
        int idleTicks;
        int cooldown;
        LivingEntity target;
        int stuck;
        UUID owner;
        int blockTicks;
        List<NpcPath.Node> path;
        int pathIdx;
        BlockPos pathTarget;
        int repath;
        BlockPos digPos;
        int digTicks;
        NpcJobs.Job job;
        BlockPos jobTarget;
        int jobTicks;
        NpcBuild.Plan build;
        NpcBuild.Task task;
        int buildTicks;
        int buildWait;
        BlockPos scaffoldBase;
        BlockPos reachSpot;
        NpcBuild.Task reachFor;
        boolean reachScaffold;
        int boatCooldown;
        BlockPos gather;
        int gatherTicks;
        int strafeDir = 1;
        int strafeTicks;
        /** Its place around the player it hunts (chungie mode), see surround. */
        LivingEntity ringOf;
        int ring;
        double ringAngle;
        boolean canReach;
        int lookTick = -1;
        final LinkedHashMap<BlockPos, Long> pillars = new LinkedHashMap<>();
        int eatCooldown;
    }

    private record Threat(Vec3 pos, boolean melee) {
    }
}
