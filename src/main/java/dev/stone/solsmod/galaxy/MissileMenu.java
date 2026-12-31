package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.ClickMenu;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/** Right-click on a Nuclear Missile: first the planet, then the spot on it, seen from above, then it takes off. */
final class MissileMenu {
    static final int PER_PAGE = 45;
    static final int BACK = 45;
    static final int EARLIER = 48;
    static final int HALF = 49;
    static final int LATER = 50;
    static final int CLOSE = 53;
    /** The map of a planet has 9 squares next to each other and 10 below each other, half of them at a time. */
    private static final int WIDE = 9;
    private static final int HIGH = 10;

    private final ServerPlayer player;
    private final Galaxy galaxy;
    private final Rig missile;
    private int page;
    private Planet target;
    private boolean south;
    /** The square that was clicked once: again, and it takes off. */
    private int aimed = -1;

    static void open(ServerPlayer p, Rig missile) {
        Galaxy g = Galaxy.of(p.level());
        MissileMenu m = g == null ? null : new MissileMenu(p, g, missile);
        if (m != null) {
            ClickMenu.open(p, "Nuclear Missile: where to?", 6, () -> !missile.root.isRemoved() && missile.root.level() == p.level()
                && missile.position().distanceTo(p.position()) < 16, m::draw);
        }
    }

    private MissileMenu(ServerPlayer player, Galaxy galaxy, Rig missile) {
        this.player = player;
        this.galaxy = galaxy;
        this.missile = missile;
    }

    static ItemStack icon(ItemStack s, String name, ChatFormatting color, List<Component> lore, boolean glint) {
        s.set(DataComponents.CUSTOM_NAME, Gear.line(name, color));
        s.set(DataComponents.LORE, new ItemLore(lore));
        s.remove(DataComponents.ATTRIBUTE_MODIFIERS);
        if (glint) {
            s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return s;
    }

    private void draw(ClickMenu menu) {
        if (this.target != null) {
            // it may be shielded, shot at or gone since they chose it
            this.target = this.galaxy.planet(this.target.id);
        }
        if (this.target != null && Missile.refuse(this.galaxy, this.player, this.target) == null) {
            this.drawAim(menu);
        } else {
            this.target = null;
            this.drawPlanets(menu);
        }
        menu.button(CLOSE, icon(new ItemStack(Items.BARRIER), "Close", ChatFormatting.RED, List.of(), false), this.player::closeContainer);
    }

    private void drawPlanets(ClickMenu menu) {
        List<Planet> all = new ArrayList<>(this.galaxy.planets().stream().filter(p -> !p.destroyed && (p.alien() && this.galaxy.aliens.on || p.owner != null && !p.owner.equals(this.player.getUUID()))).toList());
        all.sort(Comparator.<Planet>comparingInt(p -> Missile.refuse(this.galaxy, this.player, p) == null ? 0 : 1).thenComparingDouble(p -> p.center().distanceToSqr(this.player.position())));
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        this.page = Math.clamp(this.page, 0, pages - 1);
        for (int i = 0; i < PER_PAGE && this.page * PER_PAGE + i < all.size(); i++) {
            Planet p = all.get(this.page * PER_PAGE + i);
            String no = Missile.refuse(this.galaxy, this.player, p);
            Item look = PlanetType.block(p.type.ground).getBlock().asItem();
            List<Component> lore = List.of(Gear.line(p.alien() ? "Home of the " + p.aliens.title : "Owner: " + this.galaxy.ownerName(p), ChatFormatting.WHITE),
                Gear.line(Math.round(p.center().distanceTo(this.player.position())) + " blocks away", ChatFormatting.GRAY),
                no == null ? Gear.line("Click to choose where on it", ChatFormatting.YELLOW) : Gear.line(no, ChatFormatting.RED));
            menu.button(i, icon(new ItemStack(no != null ? Items.STRUCTURE_VOID : look == Items.AIR ? Items.STONE : look), p.name, no == null ? ChatFormatting.RED : ChatFormatting.DARK_GRAY, lore, false), () -> {
                if (no == null) {
                    this.target = p;
                    this.aimed = -1;
                    this.south = false;
                }
                this.sound(no == null ? 1.4F : 0.5F);
            });
        }
        if (all.isEmpty()) {
            menu.button(22, icon(new ItemStack(Items.PAPER), "Nobody else has a planet yet", ChatFormatting.GRAY, List.of(), false), () -> { });
        }
        if (this.page > 0) {
            menu.button(EARLIER, icon(new ItemStack(Items.PAPER), "Previous page", ChatFormatting.YELLOW, List.of(), false), () -> this.page--);
        }
        if (this.page < pages - 1) {
            menu.button(LATER, icon(new ItemStack(Items.PAPER), "Next page", ChatFormatting.YELLOW, List.of(), false), () -> this.page++);
        }
    }

    /** How many blocks one square of a planet's map is wide. */
    static int step(Planet planet) {
        return Math.max(6, (int) Math.ceil(planet.radius * 2 / 9.8));
    }

    /** The middle of a square of the map (0 is in the northwest), in blocks from the planet's middle. */
    static int[] square(Planet planet, int column, int row) {
        int step = step(planet);
        return new int[] {(column - WIDE / 2) * step, row * step - HIGH * step / 2 + step / 2};
    }

    private void drawAim(ClickMenu menu) {
        Planet to = this.target;
        PlanetShape shape = to.shape();
        for (int slot = 0; slot < 45; slot++) {
            int square = slot + (this.south ? 45 : 0);
            int[] at = square(to, square % WIDE, square / WIDE);
            int top = shape.top(at[0], at[1]);
            if (top == Integer.MIN_VALUE) {
                continue;
            }
            var block = shape.at(at[0], top, at[1]);
            Item look = block == null ? Items.STONE : block.getBlock().asItem();
            boolean again = this.aimed == square;
            List<Component> lore = new ArrayList<>();
            if (shape instanceof LandShape land) {
                String title = land.land(at[0], at[1]).title;
                lore.add(Gear.line(Character.toUpperCase(title.charAt(0)) + title.substring(1), ChatFormatting.DARK_GREEN));
            }
            int far = (int) Math.round(Math.hypot(at[0], at[1]));
            lore.add(Gear.line(far < 12 ? "The middle: the first house is around here" : far + " blocks " + way(at[0], at[1]) + " of the first house", ChatFormatting.GRAY));
            lore.add(again ? Gear.line("Click again to launch!", ChatFormatting.RED) : Gear.line("Click to aim here", ChatFormatting.YELLOW));
            menu.button(slot, icon(new ItemStack(again ? Items.REDSTONE_BLOCK : look == Items.AIR ? Items.STONE : look), again ? "Launch at this spot?" : to.name, again ? ChatFormatting.RED : ChatFormatting.GOLD, lore, again), () -> {
                if (this.aimed != square) {
                    this.aimed = square;
                    this.sound(1.4F);
                } else if (Missile.launch(this.galaxy, this.player, this.missile, to, to.x() + at[0], to.z() + at[1])) {
                    this.player.closeContainer();
                }
            });
        }
        menu.button(BACK, icon(new ItemStack(Items.ARROW), "Choose another planet", ChatFormatting.YELLOW, List.of(), false), () -> this.target = null);
        menu.button(HALF, icon(new ItemStack(Items.FILLED_MAP), this.south ? "The south half of " + to.name : "The north half of " + to.name, ChatFormatting.GOLD, List.of(
            Gear.line("Seen from above, north is up. The crater is as wide as two of", ChatFormatting.GRAY), Gear.line("these squares, and the radiation reaches further.", ChatFormatting.GRAY),
            Gear.line("Click to see the " + (this.south ? "north" : "south") + " half", ChatFormatting.YELLOW)), false), () -> {
                this.south = !this.south;
                this.sound(1.4F);
            });
    }

    private static String way(int x, int z) {
        String[] ways = {"east", "southeast", "south", "southwest", "west", "northwest", "north", "northeast"};
        return ways[Math.floorMod((int) Math.round(Math.toDegrees(Math.atan2(z, x)) / 45), 8)];
    }

    private void sound(float pitch) {
        this.player.level().playSound(null, BlockPos.containing(this.player.position()), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4F, pitch);
    }
}
