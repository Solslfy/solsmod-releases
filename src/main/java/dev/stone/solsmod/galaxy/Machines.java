package dev.stone.solsmod.galaxy;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The machines that turn one thing into another: the Uranium Extractor, the Centrifuge and the Fusion Reactor. They take
 * what they need out of any chest next to them and put what they make back, so machines around one chest feed each other.
 */
final class Machines {
    private record Takes(Predicate<ItemStack> what, String name, int count) {
    }

    private record Makes(List<Takes> takes, Gear gives, int ticks) {
    }

    private static final Map<RigType, Makes> MAKES = Map.of(
        RigType.EXTRACTOR, new Makes(List.of(new Takes(s -> s.is(ItemTags.STONE_TOOL_MATERIALS) && Gear.of(s) == null, "cobblestone (or cobbled deepslate)", 16)), Gear.URANIUM, 200),
        RigType.CENTRIFUGE, new Makes(List.of(gear(Gear.URANIUM, 2)), Gear.FUEL_ROD, 200),
        RigType.FUSION, new Makes(List.of(gear(Gear.FUEL_ROD, 2), new Takes(s -> s.is(Items.QUARTZ) && Gear.of(s) == null, "nether quartz", 4)), Gear.FUSION_CORE, 600));

    /** How many of one thing somebody can put into a machine by hand. */
    private static final int HOLDS = 64;
    /** One in so many deepslate ores has uranium with it. */
    static final int URANIUM_IN = 3;

    private static Takes gear(Gear g, int count) {
        return new Takes(s -> Gear.of(s) == g, g.title, count);
    }

    static boolean is(RigType type) {
        return MAKES.containsKey(type);
    }

    /** Works twice as fast while a Nuclear Reactor runs on its planet. */
    static boolean boosted(RigType type) {
        return is(type) || type == RigType.DRILL || type == RigType.QUANTUM_DRILL || type == RigType.REFINERY || type == RigType.FORGE;
    }

    // ------------------------------------------------------------------ uranium

    /** Did this ore have uranium with it? Only deepslate ore does, and only for a civilization that knows what to do with it. */
    static boolean uranium(ServerLevel level, BlockState ore, Civ who) {
        String id = BuiltInRegistries.BLOCK.getKey(ore.getBlock()).getPath();
        return who != null && who.age.ordinal() >= Age.NUCLEAR.ordinal() && id.startsWith("deepslate_") && id.endsWith("_ore") && level.getRandom().nextInt(URANIUM_IN) == 0;
    }

    /** Someone dug out a block by hand. (With silk touch the ore comes along whole, uranium and all.) */
    static void dug(Galaxy g, ServerPlayer p, BlockPos pos, BlockState was) {
        var silk = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH);
        if (!p.isCreative() && p.hasCorrectToolForDrops(was) && EnchantmentHelper.getItemEnchantmentLevel(silk, p.getMainHandItem()) == 0 && uranium(p.level(), was, g.civ(p))) {
            Block.popResource(p.level(), pos, Gear.URANIUM.stack());
        }
    }

    // ------------------------------------------------------------------ the chests next to a machine

    /** Takes up to this many of something out of the chests next to a machine. Says how many it got. */
    static int take(Rig rig, Predicate<ItemStack> what, int most) {
        ServerLevel level = rig.level();
        int got = 0;
        for (BlockPos pos : rig.around()) {
            Container c = got >= most || !level.getBlockState(pos).hasBlockEntity() ? null : HopperBlockEntity.getContainerAt(level, pos);
            for (int i = 0; c != null && i < c.getContainerSize() && got < most; i++) {
                ItemStack s = c.getItem(i);
                if (!s.isEmpty() && what.test(s)) {
                    int n = Math.min(most - got, s.getCount());
                    c.removeItem(i, n);
                    got += n;
                }
            }
            if (c != null) {
                c.setChanged();
            }
        }
        return got;
    }

    // ------------------------------------------------------------------ making things

    static void work(Rig rig) {
        Makes makes = MAKES.get(rig.type);
        int busy = rig.more.getIntOr("busy", 0);
        Vec3 at = rig.position();
        ServerLevel level = rig.level();
        if (busy > 0) {
            rig.more.putInt("busy", --busy);
            if (busy % 10 == 0) {
                hum(rig, level, at, busy);
            }
            if (busy == 0) {
                rig.output(level, BlockPos.containing(at), makes.gives().stack());
                rig.changed();
            }
            return;
        }
        if (rig.age() % 20 != 0) {
            return;
        }
        boolean all = true;
        for (int i = 0; i < makes.takes().size(); i++) {
            Takes t = makes.takes().get(i);
            int in = rig.more.getIntOr("in" + i, 0);
            if (in < t.count()) {
                in += take(rig, t.what(), t.count() - in);
                rig.more.putInt("in" + i, in);
            }
            all &= in >= t.count();
        }
        if (all) {
            for (int i = 0; i < makes.takes().size(); i++) {
                rig.more.putInt("in" + i, rig.more.getIntOr("in" + i, 0) - makes.takes().get(i).count());
            }
            rig.more.putInt("busy", makes.ticks());
            rig.changed();
        }
    }

    private static void hum(Rig rig, ServerLevel level, Vec3 at, int busy) {
        switch (rig.type) {
            case EXTRACTOR -> {
                level.sendParticles(ParticleTypes.SMOKE, at.x, at.y + 2.0, at.z, 4, 0.3, 0.05, 0.3, 0.01);
                if (busy % 40 == 0) {
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.5F, 0.5F);
                }
            }
            case CENTRIFUGE -> {
                level.sendParticles(new DustParticleOptions(0x7CFF4A, 0.8F), at.x, at.y + 1.3, at.z, 3, 0.45, 0.3, 0.45, 0);
                if (busy % 40 == 0) {
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.7F, 1.8F);
                }
            }
            default -> {
                level.sendParticles(ParticleTypes.END_ROD, at.x, at.y + 1.4, at.z, 3, 0.35, 0.35, 0.35, 0.02);
                if (busy % 60 == 0) {
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 1.0F, 0.6F);
                }
            }
        }
    }

    /** Right-click: puts in what it needs, or says what it's doing and what it needs. */
    static void use(Rig rig, ServerPlayer p, ItemStack held) {
        Makes makes = MAKES.get(rig.type);
        for (int i = 0; i < makes.takes().size(); i++) {
            Takes t = makes.takes().get(i);
            int in = rig.more.getIntOr("in" + i, 0);
            if (!held.isEmpty() && t.what().test(held)) {
                int n = Math.min(held.getCount(), HOLDS - in);
                if (n > 0) {
                    held.consume(n, p);
                    rig.more.putInt("in" + i, in + n);
                    rig.changed();
                    p.level().playSound(null, p.blockPosition(), SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.PLAYERS, 1.0F, 0.8F);
                }
                Galaxy.say(p, n > 0 ? "Put in " + n + " " + t.name() + ". There's " + (in + n) + " in it now" : "It's full: it holds up to " + HOLDS, n > 0 ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
                return;
            }
        }
        StringBuilder text = new StringBuilder(rig.type.gear.title + ": makes 1 " + makes.gives().title + " out of ");
        StringBuilder needs = new StringBuilder();
        for (int i = 0; i < makes.takes().size(); i++) {
            Takes t = makes.takes().get(i);
            text.append(i == 0 ? "" : " and ").append(t.count()).append(" ").append(t.name());
            int missing = t.count() - rig.more.getIntOr("in" + i, 0);
            if (missing > 0) {
                needs.append(needs.isEmpty() ? "" : " and ").append(missing).append(" more ").append(t.name());
            }
        }
        Galaxy.say(p, text.toString(), ChatFormatting.GOLD);
        int busy = rig.more.getIntOr("busy", 0);
        boolean fast = Reactor.powers(rig);
        if (busy > 0) {
            Galaxy.say(p, "It's working: done in " + Math.max(1, busy / (fast ? 40 : 20)) + " seconds" + (fast ? ", twice as fast thanks to your reactor" : ""), ChatFormatting.GREEN);
        } else {
            Galaxy.say(p, needs.isEmpty() ? "It's about to start" : "It needs " + needs + ": put it in a chest next to it, or right-click it with it", ChatFormatting.YELLOW);
        }
    }

    private Machines() {
    }
}
