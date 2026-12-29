package com.example.customclient.render;

import com.example.customclient.mod.builtin.ViewBobMod;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.ClientAvatarState;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.util.Mth;

/**
 * Builds the walking bob pose for {@link ViewBobMod}.
 *
 * <p>Vanilla {@code GameRenderer.bobView} moves a pose stack by the walk
 * distance and the bob height of the camera entity: a small sideways and
 * downward movement plus a side roll and a forward tilt. The game applies that
 * pose to the camera projection in {@code renderLevel} and to the first-person
 * hand in {@code renderItemInHand}.
 *
 * <p>{@link #applyBob} writes the same pose with the ViewBob strengths in place
 * of the vanilla ones:
 * <ul>
 * <li>the camera movement scale is the Walking or the Sprinting Bob Intensity
 * (0 while Disable ViewBob is ON),</li>
 * <li>the camera roll and tilt also take the Camera Sway scale,</li>
 * <li>the hand pass takes the Hand Bob Intensity for every part of the
 * pose.</li>
 * </ul>
 * With every strength at 100% the pose is exactly the vanilla pose. The walk
 * distance and the bob height still come from the game, so the timing, the
 * camera rotation and the player movement stay untouched. The hand pass uses
 * the same bob phase as the camera, with the Hand Bob Intensity as its own
 * strength.
 *
 * <p>While Smooth Transitions is ON, the strengths move toward their targets
 * with a short exponential ease that uses the real frame time. This keeps the
 * change smooth when sprinting starts or stops, when a slider moves or when
 * Disable ViewBob is switched. With Smooth Transitions OFF a new strength
 * applies in the same frame. The first frame after a pause or after the
 * module turned on sets the time step only, so the ease starts from the
 * current strengths without a jump. The current strengths are reset to 100%
 * whenever the module turns on or off; with the module OFF the vanilla pose
 * runs unchanged because the hook lets the game's own {@code bobView} do the
 * work.
 */
public final class ViewBobRenderer {
	/** Time constant in seconds of the ease toward a new strength. */
	private static final float TRANSITION_TIME = 0.12F;
	/** Largest time step in seconds that one frame can take from the ease. */
	private static final float MAX_STEP = 0.05F;
	/** Longer gaps without a bob pass start a fresh ease instead of a large step. */
	private static final float MAX_GAP = 0.25F;
	/** Closer than this to the target, the ease snaps onto it. */
	private static final float SNAP_EPSILON = 0.002F;

	/** Current camera movement scale; 1 is the vanilla strength. */
	private static float cameraMove = 1.0F;
	/** Current camera roll and tilt scale, the camera movement scale times the Camera Sway; 1 is vanilla. */
	private static float cameraSway = 1.0F;
	/** Current hand bob scale; 1 is the vanilla strength. */
	private static float handMove = 1.0F;
	/** Time of the last ease step, or 0 before the first step. */
	private static long lastUpdateNanos;

	private ViewBobRenderer() {
	}

	/**
	 * Sets the strengths back to 100% and clears the time step. Called when the
	 * module turns on or off.
	 */
	public static void reset() {
		cameraMove = 1.0F;
		cameraSway = 1.0F;
		handMove = 1.0F;
		lastUpdateNanos = 0L;
	}

	/**
	 * Writes the bob pose with the ViewBob strengths onto the pose stack, in
	 * place of the vanilla {@code GameRenderer.bobView}.
	 *
	 * @param hand true while the game builds the first-person hand pose, false
	 *             for the camera projection
	 */
	public static void applyBob(PoseStack poseStack, float partialTick, ViewBobMod mod, boolean hand) {
		Minecraft client = Minecraft.getInstance();

		if (!(client.getCameraEntity() instanceof AbstractClientPlayer player)) {
			return;
		}

		updateStrengths(mod, player.isSprinting());

		float move;
		float sway;

		if (hand) {
			move = handMove;
			sway = handMove;
		} else {
			move = cameraMove;
			sway = cameraSway;
		}

		if (move == 0.0F && sway == 0.0F) {
			return;
		}

		// Same walk distance and bob height as the vanilla bob, so the pose
		// keeps the vanilla timing and stays smooth from frame to frame.
		ClientAvatarState avatarState = player.avatarState();
		float walkDistance = avatarState.getBackwardsInterpolatedWalkDistance(partialTick);
		float bob = avatarState.getInterpolatedBob(partialTick);
		float phase = walkDistance * (float) Math.PI;
		float sin = Mth.sin(phase);

		poseStack.translate(sin * bob * 0.5F * move, -Math.abs(Mth.cos(phase) * bob) * move, 0.0F);
		poseStack.mulPose(Axis.ZP.rotationDegrees(sin * bob * 3.0F * sway));
		poseStack.mulPose(Axis.XP.rotationDegrees(Math.abs(Mth.cos(phase - 0.2F) * bob) * 5.0F * sway));
	}

	/**
	 * Moves the camera and hand strengths toward the values of the current
	 * settings. With Smooth Transitions ON the move takes a short time that
	 * comes from the real frame time; OFF sets them at once.
	 */
	private static void updateStrengths(ViewBobMod mod, boolean sprinting) {
		double walk = mod.walkingBob();
		double sprint = mod.sprintingBob();
		double movementTarget = mod.disableViewBob() ? 0.0 : (sprinting ? sprint : walk);
		double swayTarget = movementTarget * mod.cameraSway();
		double handTarget = mod.handBob();
		long now = System.nanoTime();

		if (!mod.smoothTransitions()) {
			cameraMove = (float) movementTarget;
			cameraSway = (float) swayTarget;
			handMove = (float) handTarget;
			lastUpdateNanos = now;
			return;
		}

		if (lastUpdateNanos == 0L) {
			lastUpdateNanos = now;
			return;
		}

		float elapsed = (now - lastUpdateNanos) / 1.0E9F;
		lastUpdateNanos = now;

		if (elapsed > MAX_GAP) {
			// No bob pass ran for a while (pause, another camera entity, module just on):
			// start the ease from this frame so the strengths do not jump.
			return;
		}

		float step = Math.max(0.0F, Math.min(MAX_STEP, elapsed));

		float rate = 1.0F - (float) Math.exp(-step / TRANSITION_TIME);
		cameraMove = ease(cameraMove, movementTarget, rate);
		cameraSway = ease(cameraSway, swayTarget, rate);
		handMove = ease(handMove, handTarget, rate);
	}

	private static float ease(float current, double target, float rate) {
		float goal = (float) target;
		float next = current + (goal - current) * rate;

		if (Math.abs(goal - next) < SNAP_EPSILON) {
			return goal;
		}

		return next;
	}
}
