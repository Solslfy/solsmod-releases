package dev.stone.solsmod.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Off rails, vanilla minecarts are capped at 0.4 blocks/tick sideways, which made the Portal Cannon's TNT carts
 * drift lazily out of the portals. Carts it shoots (tag solsmod_portal_cart) skip that cap and keep the rest of
 * vanilla's off-rail movement (air drag, ground friction).
 */
@Mixin(AbstractMinecart.class)
public abstract class PortalCartSpeedMixin {
    @Inject(method = "comeOffTrack", at = @At("HEAD"), cancellable = true)
    private void solsmod$fastPortalCart(ServerLevel level, CallbackInfo ci) {
        AbstractMinecart cart = (AbstractMinecart) (Object) this;
        if (!cart.entityTags().contains("solsmod_portal_cart")) {
            return;
        }
        if (cart.onGround()) {
            cart.setDeltaMovement(cart.getDeltaMovement().scale(0.5));
        }
        cart.move(MoverType.SELF, cart.getDeltaMovement());
        if (!cart.onGround()) {
            Vec3 v = cart.getDeltaMovement();
            cart.setDeltaMovement(v.scale(0.95));
        }
        ci.cancel();
    }
}
