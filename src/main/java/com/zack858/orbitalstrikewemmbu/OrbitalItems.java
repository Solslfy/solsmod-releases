package com.zack858.orbitalstrikewemmbu;

import dev.stone.eventdetector.DetectorEvents;
import dev.stone.eventdetector.DetectorMode;
import java.util.List;
import java.util.TimerTask;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.HitResult.Type;

public class OrbitalItems {
    private static final int DEFAULT_RINGS = 10;
    private static final String CAST_ID_KEY = "solsmod_cast_id";

    public static ItemStack applyRodVanishing(ItemStack stack, ServerPlayer player) {
        if (OrbitalStrikeWemmbuMod.getConfig().isRodVanishing()) {
            stack.enchant(player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.VANISHING_CURSE), 1);
        }

        return stack;
    }

    public static ItemStack createStabShot() {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Stab Shot"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static ItemStack createNukeShot(Integer ringSize) {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Nuke Shot"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        if (ringSize != null) {
            nbt.putInt("nuke_ring_size", ringSize);
        }

        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static ItemStack createMinecartNuke(Integer ringSize) {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Minecart Nuke"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        if (ringSize != null) {
            nbt.putInt("nuke_ring_size", ringSize);
        }

        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static ItemStack createPortalCannon(Integer portals, Integer seconds) {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Portal Cannon"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        if (portals != null) {
            nbt.putInt("portal_count", portals);
        }

        if (seconds != null) {
            nbt.putInt("portal_seconds", seconds);
        }

        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static ItemStack createWitherNuke(Integer ringSize) {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Wither Nuke"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        if (ringSize != null) {
            nbt.putInt("nuke_ring_size", ringSize);
        }

        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static ItemStack createWitherStab() {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Wither Stab"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    /** The Orbital Fox rod: a pack of foxes with maxed netherite swords that fight for you like wolves. */
    public static ItemStack createFoxShot(int foxAmount) {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Orbital Fox"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        nbt.putInt("fox_amount", foxAmount);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static ItemStack createWolfShot(int wolfAmount) {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Orbital Wolf"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        nbt.putInt("wolf_amount", wolfAmount);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static ItemStack createMobShot(String mobType, int amount, Component mobName) {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Orbital Mobs"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        stack.set(
            DataComponents.LORE,
            new ItemLore(List.of(Component.literal(amount + "x ").append(mobName).withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY))))
        );
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        nbt.putString("mob_type", mobType);
        nbt.putInt("mob_amount", amount);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static ItemStack createStasis(int x, int y, int z) {
        ItemStack stack = new ItemStack(Items.FISHING_ROD);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("Stasis"));
        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        nbt.putInt("stasis_x", x);
        nbt.putInt("stasis_y", y);
        nbt.putInt("stasis_z", z);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static ItemStack createRailgun(String type, double radius) {
        ItemStack stack = new ItemStack(Items.CROSSBOW);
        if (type.equalsIgnoreCase("orbital")) {
            stack.set(DataComponents.CUSTOM_NAME, Component.literal("Orbital Railgun"));
        } else {
            stack.set(DataComponents.CUSTOM_NAME, Component.literal("Railgun"));
        }

        stack.set(DataComponents.DAMAGE, stack.getMaxDamage() - 1);
        ItemStack arrow = new ItemStack(Items.ARROW);
        stack.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(ItemStackTemplate.fromNonEmptyStack(arrow)));
        CompoundTag nbt = new CompoundTag();
        nbt.putString("item_uuid", UUID.randomUUID().toString());
        nbt.putString("railgun_type", type);
        nbt.putDouble("railgun_radius", radius);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
        return stack;
    }

    public static void registerItemUsageHandler() {
        UseItemCallback.EVENT
            .register(
                (player, world, hand) -> {
                    if (!world.isClientSide() && player instanceof ServerPlayer serverPlayer) {
                        ItemStack stack = player.getItemInHand(hand);
                        if (stack.getItem() == Items.CROSSBOW) {
                            Component name = stack.get(DataComponents.CUSTOM_NAME);
                            if (name != null && name.getString().equals("Railgun")) {
                                ChargedProjectiles charged = stack.get(DataComponents.CHARGED_PROJECTILES);
                                if (charged != null && !charged.isEmpty()) {
                                    handleRailgunFired(serverPlayer, stack, hand);
                                    return InteractionResult.CONSUME;
                                }
                            }

                            return InteractionResult.PASS;
                        } else if (stack.getItem() != Items.FISHING_ROD) {
                            return InteractionResult.PASS;
                        } else if (serverPlayer.fishing != null) {
                            return InteractionResult.PASS;
                        } else {
                            Component name = stack.get(DataComponents.CUSTOM_NAME);
                            if (name == null) {
                                return InteractionResult.PASS;
                            } else {
                                String itemName = name.getString();
                                if (!itemName.equals("Stab Shot")
                                    && !itemName.equals("Nuke Shot")
                                    && !itemName.equals("Minecart Nuke")
                                    && !itemName.equals("Portal Cannon")
                                    && !itemName.equals("Wither Nuke")
                                    && !itemName.equals("Wither Stab")
                                    && !itemName.equals("Orbital Wolf")
                                    && !itemName.equals("Orbital Fox")
                                    && !itemName.equals("Orbital Mobs")
                                    && !itemName.equals("Stasis")) {
                                    return InteractionResult.PASS;
                                } else {
                                    CustomData customData = stack.get(DataComponents.CUSTOM_DATA);
                                    if (customData == null) {
                                        return InteractionResult.PASS;
                                    } else {
                                        CompoundTag nbt = customData.copyTag();
                                        String uuidString = nbt.getString("item_uuid").orElse("");
                                        if (uuidString.isEmpty()) {
                                            return InteractionResult.PASS;
                                        } else {
                                            UUID itemUUID;
                                            try {
                                                itemUUID = UUID.fromString(uuidString);
                                            } catch (IllegalArgumentException var23) {
                                                return InteractionResult.PASS;
                                            }

                                            ServerLevel serverWorld = serverPlayer.level();
                                            switch (itemName) {
                                                case "Orbital Fox": {
                                                    int foxAmount = nbt.getInt("fox_amount").orElse(150);
                                                    int finalFoxAmount = foxAmount <= 0 ? 150 : foxAmount;
                                                    InteractionResult rodResult = useUpRod(serverPlayer, hand, stack, itemUUID);
                                                    runAfterRodDelay(serverWorld, () -> dev.stone.solsmod.FoxCannon.summon(serverPlayer, finalFoxAmount));
                                                    return rodResult;
                                                }
                                                case "Orbital Wolf": {
                                                    int wolfAmount = nbt.getInt("wolf_amount").orElse(150);
                                                    int finalWolfAmount = wolfAmount <= 0 ? 150 : wolfAmount;
                                                    InteractionResult rodResult = useUpRod(serverPlayer, hand, stack, itemUUID);
                                                    runAfterRodDelay(serverWorld, () -> OrbitalStrikeLogic.summonWolves(serverPlayer, finalWolfAmount));
                                                    return rodResult;
                                                }
                                                case "Orbital Mobs": {
                                                    String mobType = nbt.getString("mob_type").orElse("minecraft:zombie");
                                                    int mobAmount = Math.max(1, Math.min(500, nbt.getInt("mob_amount").orElse(10)));
                                                    InteractionResult rodResult = useUpRod(serverPlayer, hand, stack, itemUUID);
                                                    runAfterRodDelay(serverWorld, () -> OrbitalStrikeLogic.summonMobs(serverPlayer, mobType, mobAmount));
                                                    return rodResult;
                                                }
                                                case "Stasis": {
                                                    int storedX = nbt.getInt("stasis_x").orElse(Integer.MIN_VALUE);
                                                    int storedY = nbt.getInt("stasis_y").orElse(Integer.MIN_VALUE);
                                                    int storedZ = nbt.getInt("stasis_z").orElse(Integer.MIN_VALUE);
                                                    boolean needsCrosshair = storedX == Integer.MIN_VALUE
                                                        || storedY == Integer.MIN_VALUE
                                                        || storedZ == Integer.MIN_VALUE;
                                                    BlockPos crosshairPos = null;
                                                    if (needsCrosshair) {
                                                        HitResult hit = serverPlayer.pick(10000.0, 0.0F, false);
                                                        if (hit.getType() != Type.BLOCK) {
                                                            serverPlayer.sendSystemMessage(
                                                                Component.literal("No block in crosshair to determine coordinates!")
                                                                    .withStyle(ChatFormatting.RED)
                                                            );
                                                            return InteractionResult.FAIL;
                                                        }

                                                        crosshairPos = ((BlockHitResult)hit).getBlockPos();
                                                    }

                                                    int finalX = storedX == Integer.MIN_VALUE ? crosshairPos.getX() : storedX;
                                                    int finalY = storedY == Integer.MIN_VALUE ? crosshairPos.getY() : storedY;
                                                    int finalZ = storedZ == Integer.MIN_VALUE ? crosshairPos.getZ() : storedZ;
                                                    InteractionResult rodResult = useUpRod(serverPlayer, hand, stack, itemUUID);
                                                    runAfterRodDelay(serverWorld, () -> OrbitalStrikeLogic.teleportStasis(serverPlayer, finalX, finalY, finalZ));
                                                    return rodResult;
                                                }
                                                default:
                                                    BlockPos pos = OrbitalStrikeLogic.aimOrSelf(serverPlayer, 500.0);
                                                    int targetX = pos.getX();
                                                    int targetZ = pos.getZ();
                                                    int groundY = pos.getY();
                                                    InteractionResult rodResultx = useUpRod(serverPlayer, hand, stack, itemUUID);
                                                    if (itemName.equals("Nuke Shot")) {
                                                        int ringSize = nbt.getInt("nuke_ring_size").orElse(10);
                                                        runAfterRodDelay(
                                                            serverWorld,
                                                            () -> OrbitalStrikeLogic.summonNuke(serverWorld, targetX, groundY + 72, targetZ, ringSize)
                                                        );
                                                    } else if (itemName.equals("Portal Cannon")) {
                                                        int portals = nbt.getInt("portal_count").orElse(250);
                                                        int seconds = nbt.getInt("portal_seconds").orElse(4);
                                                        runAfterRodDelay(serverWorld, () -> PortalCannon.fire(serverWorld, targetX, targetZ, portals, seconds));
                                                    } else if (itemName.equals("Minecart Nuke")) {
                                                        int ringSize = nbt.getInt("nuke_ring_size").orElse(4);
                                                        runAfterRodDelay(
                                                            serverWorld,
                                                            () -> OrbitalStrikeLogic.summonMinecartNuke(serverWorld, targetX, groundY, targetZ, ringSize)
                                                        );
                                                    } else if (itemName.equals("Wither Stab")) {
                                                        runAfterRodDelay(
                                                            serverWorld, () -> OrbitalStrikeLogic.summonWitherStab(serverWorld, targetX, groundY, targetZ)
                                                        );
                                                    } else if (itemName.equals("Wither Nuke")) {
                                                        int ringSize = nbt.getInt("nuke_ring_size").orElse(10);
                                                        runAfterRodDelay(
                                                            serverWorld,
                                                            () -> OrbitalStrikeLogic.summonWitherNuke(serverWorld, targetX, groundY, targetZ, ringSize)
                                                        );
                                                    } else {
                                                        runAfterRodDelay(
                                                            serverWorld, () -> OrbitalStrikeLogic.summonStab(serverWorld, targetX, targetZ, groundY)
                                                        );
                                                    }

                                                    return rodResultx;
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        return InteractionResult.PASS;
                    }
                }
            );
    }

    private static void runAfterRodDelay(final ServerLevel world, final Runnable action) {
        long delayMillis = (long)(OrbitalStrikeWemmbuMod.getConfig().getRodDelay() * 1000.0);
        if (delayMillis <= 0L) {
            world.getServer().execute(action);
        } else {
            OrbitalStrikeWemmbuMod.DELAYS.schedule(new TimerTask() {
                @Override
                public void run() {
                    world.getServer().execute(action);
                }
            }, delayMillis);
        }
    }

    private static InteractionResult useUpRod(ServerPlayer player, InteractionHand hand, ItemStack stack, UUID itemUUID) {
        if (OrbitalStrikeWemmbuMod.getConfig().isRodUnbreakable()) {
            stack.setDamageValue(0);
            return InteractionResult.PASS;
        } else if (OrbitalStrikeWemmbuMod.getConfig().getRodBreakDelay() > 0.0) {
            breakRodLater(player, hand, stack);
            return InteractionResult.PASS;
        } else {
            if (DetectorEvents.isLinked(stack)) {
                DetectorEvents.fire(player.level().getServer(), stack.copy(), DetectorMode.FISHING_ROD, player.level());
            }

            player.onEquippedItemBroken(stack.getItem(), hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
            player.setItemInHand(hand, ItemStack.EMPTY);
            return InteractionResult.SUCCESS;
        }
    }

    public static void breakRodLater(ServerPlayer player, final InteractionHand hand, ItemStack rod) {
        long delayMillis = Math.max(1L, (long)(OrbitalStrikeWemmbuMod.getConfig().getRodBreakDelay() * 1000.0));
        final Item item = rod.getItem();
        final String castId = UUID.randomUUID().toString();
        final ItemStack before = stripCastId(rod.copy());
        CompoundTag tag = rod.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putString("solsmod_cast_id", castId);
        rod.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        final UUID playerId = player.getUUID();
        final MinecraftServer server = player.level().getServer();
        OrbitalStrikeWemmbuMod.DELAYS.schedule(new TimerTask() {
            @Override
            public void run() {
                server.execute(() -> {
                    if (!OrbitalStrikeWemmbuMod.getConfig().isRodUnbreakable()) {
                        ServerPlayer p = server.getPlayerList().getPlayer(playerId);
                        if (p != null) {
                            EquipmentSlot slot = null;
                            ItemStack found = null;

                            for (int pass = 0; pass < 2 && found == null; pass++) {
                                boolean byCopy = pass == 1;
                                Predicate<ItemStack> match = st -> byCopy ? OrbitalItems.sameRod(st, before) : OrbitalItems.isCast(st, castId);
                                if (match.test(p.getMainHandItem())) {
                                    slot = EquipmentSlot.MAINHAND;
                                    found = p.getMainHandItem();
                                } else if (match.test(p.getOffhandItem())) {
                                    slot = EquipmentSlot.OFFHAND;
                                    found = p.getOffhandItem();
                                } else {
                                    Inventory inv = p.getInventory();

                                    for (int i = 0; i < inv.getContainerSize(); i++) {
                                        if (match.test(inv.getItem(i))) {
                                            found = inv.getItem(i);
                                            break;
                                        }
                                    }

                                    if (found == null && match.test(p.containerMenu.getCarried())) {
                                        found = p.containerMenu.getCarried();
                                    }
                                }
                            }

                            if (found != null) {
                                found.shrink(1);
                                p.onEquippedItemBroken(item, slot != null ? slot : hand.asEquipmentSlot());
                                p.containerMenu.broadcastChanges();
                                p.inventoryMenu.broadcastChanges();
                            }
                        }
                    }
                });
            }
        }, delayMillis);
    }

    private static ItemStack stripCastId(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null && data.copyTag().contains("solsmod_cast_id")) {
            CompoundTag tag = data.copyTag();
            tag.remove("solsmod_cast_id");
            if (tag.isEmpty()) {
                stack.remove(DataComponents.CUSTOM_DATA);
            } else {
                stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            }
        }

        return stack;
    }

    private static boolean sameRod(ItemStack stack, ItemStack before) {
        return !stack.isEmpty() && ItemStack.isSameItemSameComponents(stripCastId(stack.copy()), before);
    }

    private static boolean isCast(ItemStack stack, String castId) {
        if (stack.isEmpty()) {
            return false;
        } else {
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            return data != null && castId.equals(data.copyTag().getStringOr("solsmod_cast_id", ""));
        }
    }

    private static void handleRailgunFired(ServerPlayer player, ItemStack crossbow, InteractionHand hand) {
        CustomData customData = crossbow.get(DataComponents.CUSTOM_DATA);
        if (customData != null) {
            CompoundTag nbt = customData.copyTag();
            if (nbt.contains("railgun_type")) {
                double radius = nbt.getDouble("railgun_radius").orElse(1.0);
                if (radius <= 0.0) {
                    radius = 1.0;
                }

                HitResult result = player.pick(10000.0, 0.0F, false);
                if (result.getType() == Type.BLOCK) {
                    BlockPos targetPos = ((BlockHitResult)result).getBlockPos();
                    OrbitalStrikeLogic.Location targetLoc = new OrbitalStrikeLogic.Location(targetPos.getX(), targetPos.getY(), targetPos.getZ());
                    ServerLevel serverWorld = player.level();
                    long railgunDelayMs = OrbitalStrikeWemmbuMod.getConfig().parseRailgunDelayToMillis(OrbitalStrikeWemmbuMod.getConfig().getRailgunDelay());
                    double finalRadius = radius;
                    serverWorld.getServer().execute(() -> OrbitalStrikeWemmbuMod.DELAYS.schedule(new TimerTask() {
                        @Override
                        public void run() {
                            serverWorld.getServer().execute(() -> OrbitalStrikeLogic.fireStraightRailgun(player, targetLoc, finalRadius));
                        }
                    }, railgunDelayMs));
                    crossbow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
                    player.onEquippedItemBroken(crossbow.getItem(), hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
                    player.setItemInHand(hand, ItemStack.EMPTY);
                }
            }
        }
    }
}
