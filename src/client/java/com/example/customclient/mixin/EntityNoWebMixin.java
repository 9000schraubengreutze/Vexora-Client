package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.NoWebMod;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Lets NoWeb change the movement effect of cobwebs for the local player.
 *
 * <p>At the head of {@code Entity.makeStuckInBlock}, {@link
 * NoWebMod#stuckVector} returns the vector to use instead of the vanilla one
 * when the local player touches a cobweb block. The mixin then resets the fall
 * distance and stores that vector, exactly like the vanilla method does with
 * the vanilla vector; with Vec3.ZERO the cobweb does not stick at all.
 *
 * <p>In {@code Entity.move}, where the game clears the velocity after it used
 * the stuck vector, {@link NoWebMod#keptVelocity} returns the velocity to set
 * instead. The plan behind it belongs to one move only, so other entities,
 * other blocks that stick (powder snow) and vanilla cobwebs use the game's own
 * reset unchanged.
 */
@Mixin(Entity.class)
public abstract class EntityNoWebMixin {
	@Shadow
	protected Vec3 stuckSpeedMultiplier;

	@Shadow
	public abstract void resetFallDistance();

	@Inject(method = "makeStuckInBlock", at = @At("HEAD"), cancellable = true)
	private void customclient$nowebStuck(BlockState state, Vec3 multiplier, CallbackInfo info) {
		if ((Object) this instanceof LocalPlayer player) {
			Vec3 replacement = state.is(Blocks.COBWEB) ? NoWebMod.stuckVector(player) : null;

			if (replacement != null) {
				this.resetFallDistance();
				this.stuckSpeedMultiplier = replacement;
				info.cancel();
			} else {
				// Vanilla vector stays (NoWeb off, Vanilla mode or another block that sticks):
				// drop any plan left from an earlier cobweb contact.
				NoWebMod.clearPlan();
			}
		}
	}

	// ordinal = 0: the first setDeltaMovement(Vec3) call in Entity.move is the velocity reset inside
	// the stuck branch (if stuckSpeedMultiplier is non-zero). No other call comes before it.
	@Redirect(
			method = "move",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/world/entity/Entity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V",
					ordinal = 0))
	private void customclient$nowebVelocity(Entity entity, Vec3 velocity) {
		Vec3 kept = entity instanceof LocalPlayer player
				? NoWebMod.keptVelocity(player, player.getDeltaMovement())
				: null;

		entity.setDeltaMovement(kept != null ? kept : velocity);
	}
}
