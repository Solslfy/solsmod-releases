package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.PlayerLeaves;
import dev.stone.solsmod.sub.SubServers;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Ties the galaxy to the game: ticking, saving, and what every click with its things does. */
public final class GalaxyEvents {
    /** When a player's click last did something: one click can arrive as up to three packets. */
    private static final Map<UUID, Integer> CLICKED = new HashMap<>();
    /** Logged in right here (the lobby is off): they get their ship back once they're really in the world. */
    private static final java.util.Set<UUID> ARRIVING = new java.util.HashSet<>();

    static void arrivesLater(ServerPlayer p) {
        ARRIVING.add(p.getUUID());
    }

    /** Before the sub servers' own events: someone who leaves in a ship must be out of it when their state is saved. */
    public static void register() {
        GalaxyCommands.register();
        PlayerLeaves.EVENT.register((handler, s) -> {
            Galaxy.leaving(handler.getPlayer());
            Arms.forget(handler.getPlayer().getUUID());
            CLICKED.remove(handler.getPlayer().getUUID());
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> {
            if (!SubServers.lobbyMode()) {
                ARRIVING.add(handler.getPlayer().getUUID()); // with the lobby on they go there first
            }
        });
        ServerEntityEvents.ENTITY_LOAD.register((e, level) -> {
            Rig.loaded(e, level);
            Invasion.trooperLoaded(e);
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((e, level) -> {
            Rig.unloaded(e);
            Invasion.trooperUnloaded(e);
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            ARRIVING.removeIf(id -> {
                ServerPlayer p = s.getPlayerList().getPlayer(id);
                if (p != null && !p.connection.hasClientLoaded()) {
                    return false; // their game is still loading the world
                }
                if (p != null && Rig.waits(p)) {
                    return false;
                }
                if (p != null) {
                    Galaxy.arrived(p);
                }
                return true;
            });
            Galaxy.tickAll();
            Rig.tickAll();
            Suit.tickAll(s);
            Arms.tickAll();
            SpaceProgram.tickAll();
            Fighter.tickAll();
            Invasion.tickCalled();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> {
            // passengers first: a ship is stored with its pilot once nobody else is in it
            List<ServerPlayer> all = s.getPlayerList().getPlayers();
            all.stream().filter(p -> Rig.under(p) != null && Rig.under(p).pilot() != p).forEach(Galaxy::leaving);
            all.forEach(Galaxy::leaving);
            Galaxy.all().forEach(g -> g.space.closing());
            Rig.storeAll();
            Galaxy.closeAll();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            Rig.clearAll();
            Arms.clear();
            SpaceProgram.clear();
            Suit.clear();
            Invasion.clearAll();
            Fighter.clearAll();
            Aliens.clearAll();
            Market.clearAll();
            CLICKED.clear();
            ARRIVING.clear();
        });
        ServerLifecycleEvents.BEFORE_SAVE.register((s, flush, force) -> {
            Rig.storeAll();
            Galaxy.all().forEach(g -> g.save(false));
        });
        ServerLifecycleEvents.AFTER_SAVE.register((s, flush, force) -> Galaxy.all().forEach(g -> g.worldSaved(force)));
        // a new planet's shield also stops arrows, and whoever shoots at others loses their own
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            Galaxy g = Galaxy.of(entity.level());
            if (g == null || !(source.getEntity() instanceof ServerPlayer by) || by == entity) {
                return true;
            }
            Planet there = g.planetAt(entity.position());
            if (there != null && g.shielded(there) && !g.welcome(there, by)) {
                return false;
            }
            if (entity instanceof ServerPlayer victim && SubServers.pvpAllowed(by, victim)) {
                g.attacked(by, entity.position());
            }
            return true;
        });
        // aliens and soldiers: only who means it hurts them, and they leave nothing behind
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            Fighter f = Fighter.of(entity);
            Aliens.Folk folk = f != null ? null : Aliens.folk(entity);
            Galaxy g = folk == null ? null : Galaxy.of(entity.level());
            return f != null ? f.mayHurt(source) : g == null || g.aliens.mayHurt(folk, source);
        });
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            Fighter f = Fighter.of(entity);
            Aliens.Folk folk = f != null ? null : Aliens.folk(entity);
            Galaxy g = folk == null ? null : Galaxy.of(entity.level());
            if (f != null) {
                f.fell(Fighter.behind(source));
            } else if (g != null) {
                g.aliens.folkFell(folk, Fighter.behind(source));
            }
            return f == null && g == null;
        });
        // whoever sits in something armored is safe until it's gone
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            Rig rig = entity.level().isClientSide() ? null : Rig.under(entity);
            if (rig == null || !rig.type.armored() || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
                return true;
            }
            if (!Arms.exploding() && (source.getEntity() != null || source.is(DamageTypeTags.IS_EXPLOSION))) {
                rig.hurt(amount, source.getEntity());
            }
            return false;
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (Invasion.isTrooper(entity) && source.getEntity() != null) {
                Invasion.trooperHurt(entity, source.getEntity());
            }
            ServerPlayer by = Fighter.behind(source);
            Galaxy g = by != null && by != entity ? Galaxy.of(entity.level()) : null;
            if (g != null) {
                if (entity instanceof ServerPlayer victim) {
                    Fighter.fought(by, victim);
                } else if (Fighter.of(entity) != null) {
                    Fighter.of(entity).hurtBy(by);
                } else if (Aliens.folk(entity) != null) {
                    g.aliens.folkHurt(Aliens.folk(entity), by);
                }
            }
        });
    }

    /** After the sub servers' own events: spawn protection, join NPCs and the lobby come first. */
    public static void registerClicks() {
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> {
            Galaxy g = Galaxy.of(level);
            if (player instanceof ServerPlayer p && Orbital.keepsOut(p, level, pos)) {
                tell(p, Orbital.KEEPS_OUT);
                return false;
            }
            if (g == null || !(player instanceof ServerPlayer p)) {
                return true;
            }
            if (g.keepsOut(p, pos)) {
                tell(p, "This planet is shielded");
                return false;
            }
            g.attacked(p, Vec3.atCenterOf(pos));
            return true;
        });
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
            Galaxy g = Galaxy.of(level);
            if (g != null && player instanceof ServerPlayer p) {
                g.aliens.broke(p, pos, state);
                Machines.dug(g, p, pos, state);
            }
        });
        // nobody builds a bridge over a shielded planet to drop things on it
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            Galaxy g = Galaxy.of(level);
            if (player instanceof ServerPlayer p && Orbital.keepsOut(p, level, hit.getBlockPos()) && !p.isSpectator() && !parksShip(p, hand)
                && (!p.getItemInHand(hand).isEmpty() || !Orbital.forGuests(level.getBlockState(hit.getBlockPos())))) {
                if (hand == InteractionHand.MAIN_HAND || !p.getItemInHand(hand).isEmpty()) {
                    tell(p, Orbital.KEEPS_OUT);
                }
                p.inventoryMenu.sendAllDataToRemote();
                return InteractionResult.FAIL;
            }
            if (g == null || !(player instanceof ServerPlayer p)) {
                return InteractionResult.PASS;
            }
            if (g.keepsOut(p, hit.getBlockPos())) {
                Planet there = g.cellPlanet(hit.getBlockPos().getX(), hit.getBlockPos().getZ());
                if (hand == InteractionHand.MAIN_HAND && !p.isSpectator() && parksShip(p, hand) && g.mayVisit(there, p)) {
                    // a guest who packed up their ship gets away again; right here, so the click opens no chest or door
                    use(p, Gear.of(p.getItemInHand(hand)), p.getItemInHand(hand), hit);
                } else if (hand == InteractionHand.MAIN_HAND || !p.getItemInHand(hand).isEmpty()) { // (a click comes for each hand)
                    tell(p, "This planet is shielded");
                }
                p.inventoryMenu.sendAllDataToRemote();
                return InteractionResult.FAIL;
            }
            if (level.getBlockEntity(hit.getBlockPos()) instanceof net.minecraft.world.Container) {
                g.attacked(p, hit.getLocation()); // going through someone's chests
                if (hand == InteractionHand.MAIN_HAND && !p.isSpectator() && !(p.isShiftKeyDown() && !p.getMainHandItem().isEmpty())) {
                    g.aliens.opened(p, hit.getBlockPos());
                }
            }
            return InteractionResult.PASS;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            Galaxy g = Galaxy.of(level);
            return player instanceof ServerPlayer p && p.getItemInHand(hand).getItem() instanceof net.minecraft.world.item.BucketItem
                && (g != null && g.keepsOut(p, p.blockPosition()) || Orbital.keepsOut(p, level, p.blockPosition())) ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            Rig rig = level.isClientSide() ? null : Rig.of(entity);
            if (guestTouches(player, entity, rig)) {
                return InteractionResult.FAIL;
            }
            if (rig == null || !(player instanceof ServerPlayer p) || p.isSpectator()) {
                return InteractionResult.PASS;
            }
            if (Rig.under(p) == rig) {
                return InteractionResult.FAIL;
            }
            if (rig.invasion == null && rig.missile == null && p.getUUID().equals(rig.owner())) {
                p.sendOverlayMessage(Component.literal("Yours. Sneak and right-click to pick it up").withStyle(ChatFormatting.GRAY));
                return InteractionResult.FAIL;
            }
            float strength = p.getAttackStrengthScale(0.5F);
            rig.hurt((float) p.getAttributeValue(Attributes.ATTACK_DAMAGE) * (0.2F + strength * strength * 0.8F), p);
            p.resetAttackStrengthTicker();
            return InteractionResult.SUCCESS;
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer p) || p.isSpectator()) {
                return InteractionResult.PASS;
            }
            Rig rig = Rig.of(entity);
            if (!getsIn(p, rig) && guestTouches(p, entity, rig)) {
                return InteractionResult.FAIL;
            }
            ItemStack held = p.getItemInHand(hand);
            Gear g = Gear.of(held);
            if (g != null && hand == InteractionHand.MAIN_HAND && Galaxy.is(level)) {
                boolean aboard = rig != null && Rig.under(p) == rig;
                boolean shoots = Arms.isGun(g) || g == Gear.GRENADE || g == Gear.DESIGNATOR || g == Gear.STATION;
                if (shoots && (rig == null || aboard || rig.invasion != null || rig.missile != null || !p.getUUID().equals(rig.owner()))) {
                    use(p, g, held, null);
                    return InteractionResult.SUCCESS;
                }
            }
            Galaxy galaxy = rig == null ? Galaxy.of(level) : null;
            if (galaxy != null && Aliens.ours(entity)) {
                return hand == InteractionHand.MAIN_HAND && !again(p) && galaxy.aliens.use(p, entity, hand) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            if (rig == null) {
                return Gear.of(held) != null ? InteractionResult.FAIL : InteractionResult.PASS;
            }
            return hand != InteractionHand.MAIN_HAND || again(p) ? InteractionResult.FAIL : rig.use(p, hand);
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer p) || p.isSpectator()) {
                return InteractionResult.PASS;
            }
            ItemStack held = p.getItemInHand(hand);
            Gear g = Gear.of(held);
            if (g == null) {
                return InteractionResult.PASS;
            }
            boolean gun = Arms.isGun(g) || g == Gear.GRENADE;
            if (!gun && !p.isShiftKeyDown()) {
                // chests, doors and buttons still work with these in the hand
                InteractionResult block = level.getBlockState(hit.getBlockPos()).useWithoutItem(level, p, hit);
                if (block.consumesAction()) {
                    return block;
                }
            }
            if (hand == InteractionHand.MAIN_HAND) {
                use(p, g, held, hit);
            }
            p.inventoryMenu.sendAllDataToRemote(); // their game may think it placed a block
            return InteractionResult.FAIL;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer p) || p.isSpectator()) {
                return InteractionResult.PASS;
            }
            ItemStack held = p.getItemInHand(hand);
            Galaxy galaxy = Galaxy.around(level);
            if (Galaxy.isGuide(held)) {
                if (galaxy != null && galaxy.home(galaxy.civ(p)) != null && !again(p)) {
                    GalaxyMenu.open(p, galaxy, GalaxyMenu.Page.MAIN);
                }
                return InteractionResult.SUCCESS;
            }
            Gear g = Gear.of(held);
            if (g == null) {
                return InteractionResult.PASS;
            }
            if (hand == InteractionHand.MAIN_HAND) {
                use(p, g, held, null);
            }
            return InteractionResult.FAIL;
        });
    }

    /** A guest on a shielded planet leaves its ships, machines, item frames and animals alone, too. Their own ship still works. */
    private static boolean guestTouches(net.minecraft.world.entity.player.Player player, net.minecraft.world.entity.Entity entity, Rig rig) {
        Galaxy g = Galaxy.of(player.level());
        if (g == null && rig == null && player instanceof ServerPlayer p && !p.isSpectator() && Orbital.keepsOut(p, p.level(), entity.blockPosition())
            && !(entity instanceof net.minecraft.world.entity.player.Player) && !(entity instanceof net.minecraft.world.entity.monster.Enemy)) {
            tell(p, "Only its owner and their friends can touch this"); // (ships are for whoever gets in, there too)
            return true;
        }
        if (g == null || !(player instanceof ServerPlayer p) || p.isSpectator() || !g.keepsOut(p, entity.blockPosition())
            || rig != null && (rig.type.vehicle() && p.getUUID().equals(rig.owner()) || Rig.under(p) == rig)) {
            return false;
        }
        boolean guests = rig != null && rig.type.vehicle() && !g.lives(g.cellPlanet(rig.position().x, rig.position().z), rig.owner());
        tell(p, guests ? "Get in once its pilot is in: this planet is shielded" : "This planet is shielded");
        return true;
    }

    /** A seat in another guest's ship on a shielded planet, once its pilot is in: then they come along and don't take it. */
    private static boolean getsIn(ServerPlayer p, Rig rig) {
        Galaxy g = Galaxy.of(p.level());
        if (g == null || rig == null || !rig.type.vehicle() || rig.invasion != null || rig.pilot() == null || Gear.of(p.getMainHandItem()) != null) {
            return false;
        }
        Planet there = g.cellPlanet(rig.position().x, rig.position().z);
        return there != null && !g.lives(there, rig.pilot().getUUID());
    }

    /** Putting a ship on the station's deck is fine although nobody can build there: without it they'd be stranded. */
    public static boolean parksShip(net.minecraft.world.entity.player.Player player, InteractionHand hand) {
        Gear g = Gear.of(player.getItemInHand(hand));
        return g != null && g.isVehicle();
    }

    public static boolean staysAboard(ServerPlayer p) {
        return Rig.staysAboard(p);
    }

    /** Would this mob stop a player from sleeping, although it only looks after the place? */
    public static boolean letsSleep(net.minecraft.world.entity.Entity e) {
        Fighter f = Fighter.of(e);
        return f != null && f.kind != Fighter.Kind.RAIDER;
    }

    /** True when this click was already handled (the same click again, as another packet). */
    private static boolean again(ServerPlayer p) {
        int now = p.level().getServer().getTickCount();
        Integer last = CLICKED.put(p.getUUID(), now);
        return last != null && now - last < 3;
    }

    private static void tell(ServerPlayer p, String text) {
        p.sendOverlayMessage(Component.literal(text).withStyle(ChatFormatting.RED));
    }

    private static void use(ServerPlayer p, Gear g, ItemStack held, BlockHitResult hit) {
        Galaxy galaxy = Galaxy.around(p.level());
        if (galaxy == null) {
            tell(p, "This only works in a galaxy");
            return;
        }
        if (Arms.isGun(g) || g == Gear.GRENADE) {
            Arms.trigger(p, g, held);
            return;
        }
        if (again(p)) {
            return;
        }
        if (g.material()) {
            tell(p, "Keep it in your inventory: you build other things with it (/galaxy)");
            return;
        }
        if (Rig.under(p) != null && g != Gear.DESIGNATOR && g != Gear.CRACKER && g != Gear.STATION) {
            tell(p, "Get out first");
            return;
        }
        boolean out = p.level() != galaxy.level();
        if (out && g != Gear.AMMO && g != Gear.ROCKET && g != Gear.STATION && !(g.isShip() && galaxy.space.orbital(p.position()) != null)) {
            tell(p, "You need a planet for that");
            return;
        }
        switch (g) {
            case AMMO, ROCKET -> tell(p, g == Gear.AMMO ? "Keep it in your inventory: your guns take it from there" : "Keep them in your inventory: the Rocket Launcher takes them from there");
            case DESIGNATOR -> bombard(p, galaxy, held);
            case CRACKER -> crack(p, galaxy, held);
            case INVASION -> invade(p, galaxy, held, hit);
            case STATION -> Orbital.use(p, galaxy, held);
            case EXPLORER -> SpaceProgram.put(p, held, hit == null ? p.position() : hit.getLocation());
            case ION_DRIVE, WARP_DRIVE -> tell(p, "Right-click your ship with it");
            case MODULE_VISOR, MODULE_SERVOS, MODULE_JETS, MODULE_MEDIC -> Suit.install(p, g, held);
            default -> place(p, galaxy, g, held, hit);
        }
    }

    private static void bombard(ServerPlayer p, Galaxy g, ItemStack held) {
        Vec3 eye = p.getEyePosition();
        BlockHitResult far = p.level().clip(new ClipContext(eye, Arms.reach(p.level(), eye, p.getLookAngle(), 128), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
        if (far.getType() == HitResult.Type.MISS) {
            tell(p, "Look at a spot on the ground, up to 128 blocks away");
            return;
        }
        Planet there = g.planetAt(far.getLocation());
        if (there != null && g.shielded(there) && !g.welcome(there, p)) {
            tell(p, there.name + " is shielded");
            return;
        }
        if (Arms.underGenerator(p.level(), p, far.getLocation())) {
            tell(p, "A Shield Generator protects " + there.name + ": shoot it down first");
            return;
        }
        held.consume(1, p);
        Invasion.call(p, far.getLocation());
        p.sendOverlayMessage(Component.literal("Orbital strike on its way").withStyle(ChatFormatting.GREEN));
    }

    /** What an attack needs, whichever it is. */
    private static boolean mayAttack(ServerPlayer p, Galaxy g, Planet planet) {
        String no = g.home(g.civ(p)) == null ? "You need a planet of your own first" : Invasion.refuse(g, p, planet);
        if (no != null) {
            tell(p, no);
            Galaxy.say(p, no, ChatFormatting.RED);
        }
        return no == null;
    }

    private static void crack(ServerPlayer p, Galaxy g, ItemStack held) {
        Vec3 at = p.position();
        Planet planet = g.cellPlanet(at.x, at.z);
        if (planet != null && (planet.destroyed || at.distanceTo(planet.center()) > planet.skyRadius() + 60)) {
            planet = null;
        }
        if (mayAttack(p, g, planet)) {
            held.consume(1, p);
            Invasion.start(g, p, planet, true, at);
            SubServers.savePlayer(p); // the attack is saved too: after a crash they'd have a second one
        }
    }

    private static void invade(ServerPlayer p, Galaxy g, ItemStack held, BlockHitResult hit) {
        if (hit == null) {
            tell(p, "Place it on the ground");
            return;
        }
        Vec3 at = spot(p, RigType.BEACON, hit);
        Planet planet = g.planetAt(hit.getLocation());
        if (at == null || !mayAttack(p, g, planet)) {
            return;
        }
        held.consume(1, p);
        Invasion.start(g, p, planet, false, at);
        SubServers.savePlayer(p);
    }

    private static void place(ServerPlayer p, Galaxy g, Gear gear, ItemStack held, BlockHitResult hit) {
        RigType type = RigType.of(gear);
        if (type == null) {
            return;
        }
        if (hit == null) {
            tell(p, "Place it on the ground");
            return;
        }
        Vec3 at = spot(p, type, hit);
        if (at == null) {
            return;
        }
        if (!type.vehicle()) {
            Planet planet = g.planetAt(at);
            if (planet == null || !p.getUUID().equals(planet.owner) && !p.isCreative()) {
                tell(p, "Machines only work on your own planet");
                return;
            }
            long there = Rig.all().stream().filter(r -> r.type == type && r.root.level() == p.level() && g.planetAt(r.position()) == planet).count();
            if (type == RigType.GENERATOR && planet.generator != null) {
                tell(p, "This planet already has a Shield Generator");
                return;
            }
            if (type == RigType.GENERATOR && g.invasionOf(planet) != null) {
                tell(p, "It takes calm to start up: stop the attack on this planet first");
                return;
            }
            if (type == RigType.CITADEL && there >= 1) {
                tell(p, "This planet already has a Citadel");
                return;
            }
            if (type == RigType.REACTOR && there >= 1) {
                tell(p, "This planet already has a Nuclear Reactor: one powers every machine on it");
                return;
            }
            if (there >= 16) {
                tell(p, "A planet holds up to 16 of these");
                return;
            }
        }
        Rig.place(p.level(), type, at, type.vehicle() ? p.getYRot() : Math.round(p.getYRot() / 90.0F) * 90.0F, p.getUUID(), Gear.state(held));
        held.consume(1, p);
        p.level().playSound(null, BlockPos.containing(at), SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.6F, 1.2F);
    }

    /** Where it stands when placed on what they clicked, or null (and says why) when it doesn't fit there. */
    private static Vec3 spot(ServerPlayer p, RigType type, BlockHitResult hit) {
        ServerLevel level = p.level();
        BlockPos pos = hit.getBlockPos();
        if (!level.getBlockState(pos).canBeReplaced() ) {
            pos = pos.relative(hit.getDirection());
        }
        double half = type.vehicle() || type.half > 1.1 ? type.half : 0.45; // a small machine may stand right against a wall or its chest
        double push = hit.getDirection().getAxis().isHorizontal() ? half - 0.5 : 0; // against a wall: far enough from it
        Direction d = hit.getDirection();
        Vec3 at = Vec3.atBottomCenterOf(pos).add(d.getStepX() * Math.max(0, push), 0, d.getStepZ() * Math.max(0, push));
        AABB box = new AABB(at.x - half, at.y, at.z - half, at.x + half, at.y + (type == RigType.MISSILE ? type.height : Math.min(type.height, 3)), at.z + half).deflate(0.05);
        // uneven ground: a big one may stand up to 2 higher than where they clicked
        for (int up = 0; up <= 2; up++) {
            AABB b = box.move(0, up, 0);
            if (level.noCollision(null, b) && Rig.all().stream().noneMatch(r -> r.root.level() == level && r.bounds(r.position()).intersects(b))) {
                return at.add(0, up, 0);
            }
        }
        tell(p, "There's no room for it here");
        return null;
    }

    private GalaxyEvents() {
    }
}
