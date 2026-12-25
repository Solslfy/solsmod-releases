package dev.stone.solsmod;

import dev.stone.eventdetector.DetectorMode;
import dev.stone.eventdetector.EventDetectorBlock;
import dev.stone.solsmod.pulse.PulseConverterBlock;
import dev.stone.solsmod.pulse.PulseShortenerBlock;
import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import eu.pb4.polymer.virtualentity.api.BlockWithElementHolder;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.BlockAwareAttachment;
import eu.pb4.polymer.virtualentity.api.attachment.HolderAttachment;
import eu.pb4.polymer.virtualentity.api.elements.DisplayElement;
import eu.pb4.polymer.virtualentity.api.elements.ItemDisplayElement;
import java.util.ArrayList;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What a vanilla stand-in can't show by itself, drawn over it for players without Solsmod, so a block looks like it
 * really does: the picture on an event detector, wireless redstone block, elder guardian block and pearl drop (only
 * without the resource pack, which has the real textures), what tells a block sensor from an observer and the pulse
 * blocks from a repeater (the same), and the sorter hopper's colours (no block is free for a hopper's shape, so also
 * with the pack).
 */
final class StandInLook implements BlockWithElementHolder {
    /** How far a picture is in front of the block, so the two never flicker. */
    private static final double IN_FRONT = 0.004;
    /** The item models (in our pack) that are the sorter hopper's block models. */
    static final Identifier SORTER_DOWN = Identifier.fromNamespaceAndPath("solsmod", "sorter_hopper_block");
    static final Identifier SORTER_SIDE = Identifier.fromNamespaceAndPath("solsmod", "sorter_hopper_block_side");

    static void register(Block block, String path) {
        switch (path) {
            case "event_detector", "wireless_redstone_block", "elder_guardian_block", "pearl_drop", "sorter_hopper", "block_sensor", "pulse_converter", "pulse_shortener" ->
                BlockWithElementHolder.registerOverlay(block, new StandInLook(path));
            default -> {
            }
        }
    }

    private final String path;

    private StandInLook(String path) {
        this.path = path;
    }

    @Override
    public ElementHolder createElementHolder(ServerLevel world, BlockPos pos, BlockState state) {
        return new Holder(this.path, state);
    }

    private static final class Holder extends ElementHolder implements SolsPolymer.PackLook {
        private final String path;
        private Object drawn;

        Holder(String path, BlockState state) {
            this.path = path;
            this.draw(state);
        }

        // Solsmod players have the real block
        @Override
        public boolean startWatching(ServerGamePacketListenerImpl player) {
            return !SolsPolymer.hasSolsmodClient(player) && super.startWatching(player);
        }

        @Override
        public void notifyUpdate(HolderAttachment.UpdateType type) {
            super.notifyUpdate(type);
            if (type == BlockAwareAttachment.BLOCK_STATE_UPDATE && this.getAttachment() instanceof BlockAwareAttachment at) {
                this.draw(at.getBlockState());
            }
        }

        private void draw(BlockState state) {
            Object look = switch (this.path) {
                case "event_detector" -> state.getValue(EventDetectorBlock.MODE);
                case "elder_guardian_block" -> state.getValue(BlockStateProperties.POWERED);
                case "sorter_hopper" -> state.getValue(HopperBlock.FACING);
                case "pulse_converter", "pulse_shortener" -> state;
                default -> this.path;
            };
            if (look.equals(this.drawn)) {
                return; // only its signal changed
            }
            this.drawn = look;
            new ArrayList<>(this.getElements()).forEach(this::removeElement);
            switch (this.path) {
                case "event_detector" -> this.item(((DetectorMode) look).icon());
                case "pearl_drop" -> this.item(Items.ENDER_PEARL);
                case "wireless_redstone_block" -> this.square(Blocks.REDSTONE_BLOCK, 12, 12, 1);
                case "elder_guardian_block" -> {
                    this.square((Boolean) look ? Blocks.SNOW_BLOCK : Blocks.CLAY, 6, 4, 1);
                    this.square((Boolean) look ? Blocks.CONCRETE.pick(DyeColor.ORANGE) : Blocks.DYED_TERRACOTTA.pick(DyeColor.BROWN), 2, 2, 2);
                }
                case "sorter_hopper" -> this.sorter((Direction) look);
                case "block_sensor" -> this.square(Blocks.STAINED_GLASS.pick(DyeColor.RED), 16, 16, 1); // it's an observer, but red
                case "pulse_converter" -> { // the button on it, around the repeater's second torch
                    boolean on = state.getValue(BlockStateProperties.POWERED);
                    this.bar(state.getValue(PulseConverterBlock.WOOD) ? Blocks.OAK_PLANKS : Blocks.STONE, state, 5, 9, 11, 13, on ? 6.8 : 7.5);
                }
                case "pulse_shortener" -> { // its bar, longer for a longer pulse like the real one, around the repeater's second torch
                    int length = state.getValue(PulseShortenerBlock.LENGTH);
                    this.bar(state.getValue(BlockStateProperties.POWERED) ? Blocks.REDSTONE_BLOCK : Blocks.POLISHED_BLACKSTONE, state, 6, 12 - 2 * length, 10, 14, 7.5);
                }
                default -> {
                }
            }
        }

        /** This item's picture on every side of the block. */
        private void item(Item item) {
            if (item == null) {
                return;
            }
            for (Direction side : Direction.values()) {
                DisplayElement e = new PackItem(new ItemStack(item), false);
                e.setLeftRotation(facing(side));
                e.setScale(new Vector3f(1, 1, 0.05F));
                this.onSide(e, side, 1);
            }
        }

        /** A rectangle of this block, so many pixels wide and high, in the middle of every side. */
        private void square(Block block, int wide, int high, int layer) {
            for (Direction side : Direction.values()) {
                DisplayElement e = new SolsPolymer.PackDisplay(block.defaultBlockState(), false);
                Vector3f size = new Vector3f(wide / 16F, high / 16F, 0.002F);
                Quaternionf turn = facing(side);
                e.setLeftRotation(turn);
                e.setScale(size);
                e.setTranslation(turn.transform(new Vector3f(size).mul(-0.5F))); // a block display starts at its corner
                this.onSide(e, side, layer);
            }
        }

        /** It's in the space in front of that side: inside the block it would be as dark as in there. */
        private void onSide(DisplayElement e, Direction side, int layer) {
            e.setOffset(new Vec3(side.getUnitVec3f()).scale(0.5 + IN_FRONT * layer));
            this.show(e);
        }

        private void sorter(Direction facing) {
            // the real model for players with the pack, a little bigger so the hopper under it doesn't show
            ItemStack model = new ItemStack(Items.HOPPER);
            model.set(DataComponents.ITEM_MODEL, facing == Direction.DOWN ? SORTER_DOWN : SORTER_SIDE);
            DisplayElement real = new PackItem(model, true);
            // the model points north, and an item display shows it turned around
            real.setLeftRotation(facing(facing == Direction.DOWN ? Direction.SOUTH : facing.getOpposite()));
            real.setScale(new Vector3f(1.015F));
            this.show(real);
            // without it: a green spout where the items on the list go, and a red one down for the others
            if (facing == Direction.DOWN) {
                this.spout(Blocks.CONCRETE.pick(DyeColor.GREEN), 0, 2, 0, 4);
            } else {
                this.spout(Blocks.CONCRETE.pick(DyeColor.GREEN), facing.getStepX() * 6, 6, facing.getStepZ() * 6, 4);
                this.spout(Blocks.CONCRETE.pick(DyeColor.RED), 0, 2.5, 0, 3);
            }
        }

        /** A block on top of a repeater: x and z in pixels like in the repeater's model, which points south, and how high it ends. */
        private void bar(Block block, BlockState state, double x0, double z0, double x1, double z1, double top) {
            DisplayElement e = new SolsPolymer.PackDisplay(block.defaultBlockState(), false);
            Quaternionf turn = new Quaternionf().rotationY((float) Math.toRadians(-state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot()));
            e.setLeftRotation(turn);
            e.setScale(new Vector3f((float) (x1 - x0) / 16F, (float) (top - 2) / 16F, (float) (z1 - z0) / 16F));
            e.setTranslation(turn.transform(new Vector3f((float) (x0 - 8) / 16F, (2 - 8) / 16F, (float) (z0 - 8) / 16F)));
            this.show(e);
        }

        /** 4 pixels wide, x and z from the middle of the block and y from its bottom, in pixels. */
        private void spout(Block block, double x, double y, double z, double high) {
            DisplayElement e = new SolsPolymer.PackDisplay(block.defaultBlockState(), false);
            float wide = 4 / 16F + 0.02F;
            float tall = (float) high / 16F + 0.02F;
            e.setScale(new Vector3f(wide, tall, wide));
            e.setTranslation(new Vector3f((float) x / 16F - wide / 2, (float) y / 16F - 0.5F - tall / 2, (float) z / 16F - wide / 2));
            this.show(e);
        }

        private void show(DisplayElement e) {
            e.setViewRange(3); // 192 blocks, like copycats: at the normal 64 only the plain stand-in was left
            this.addElement(e);
        }

        /** Turns a display's front to this side, with its top up (north for the top and bottom, like the game draws a block). */
        private static Quaternionf facing(Direction side) {
            // an item display's front is north
            return switch (side) {
                case NORTH -> new Quaternionf();
                case EAST -> new Quaternionf().rotationY((float) -Math.PI / 2);
                case SOUTH -> new Quaternionf().rotationY((float) Math.PI);
                case WEST -> new Quaternionf().rotationY((float) Math.PI / 2);
                case UP -> new Quaternionf().rotationX((float) Math.PI / 2).rotateZ((float) Math.PI);
                case DOWN -> new Quaternionf().rotationX((float) -Math.PI / 2).rotateZ((float) Math.PI);
            };
        }
    }

    /**
     * An item display only for players with the resource pack, or only for those without. (Not with a visibility
     * predicate: that also hides removing it, so someone who gets the pack while playing would keep seeing what they had.)
     */
    private static final class PackItem extends ItemDisplayElement {
        private final boolean pack;

        PackItem(ItemStack item, boolean pack) {
            super(item);
            this.pack = pack;
        }

        @Override
        public void startWatching(ServerPlayer player, Consumer<Packet<ClientGamePacketListener>> packets) {
            if (PolymerResourcePackUtils.hasMainPack(player.connection) == this.pack) {
                super.startWatching(player, packets);
            }
        }
    }
}
