package com.example.customclient.mixin;

import com.example.customclient.mod.builtin.ViewBobMod;
import com.example.customclient.render.ViewBobRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Hook for the ViewBob module. Vanilla adds the walking bob twice per frame
 * through {@code GameRenderer.bobView}: once to the camera projection in
 * {@code renderLevel} and once to the hand pose in {@code renderItemInHand}.
 * Both calls sit behind the {@code options.bobView().get()} check of the View
 * Bobbing video setting.
 *
 * <p>While ViewBob is enabled, the two redirects on the {@code bobView} calls
 * write the pose with the ViewBob strengths through
 * {@link ViewBobRenderer#applyBob} instead of the vanilla code, and the
 * redirect on the {@code bobView()} option opens the video setting check. The
 * module therefore works with the View Bobbing video setting on or off. With
 * ViewBob off the redirects call the vanilla {@code bobView} through
 * {@link GameRendererAccessor} and read the real video setting, so the normal
 * bobbing returns unchanged.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererViewBobMixin {
	/** Always-ON stand-in for the View Bobbing setting while ViewBob controls the bob. */
	private static final OptionInstance<Boolean> customclient$BOB_ON = OptionInstance.createBoolean(
			"options.viewBobbing", true);

	@Redirect(method = {"renderLevel", "renderItemInHand"},
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;bobView()Lnet/minecraft/client/OptionInstance;"))
	private OptionInstance<Boolean> customclient$viewBobGate(Options options) {
		return ViewBobMod.active() != null ? customclient$BOB_ON : options.bobView();
	}

	@Redirect(method = "renderLevel",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"))
	private void customclient$viewBobCamera(GameRenderer renderer, PoseStack poseStack, float partialTick) {
		ViewBobMod mod = ViewBobMod.active();

		if (mod == null) {
			((GameRendererAccessor) renderer).customclient$callBobView(poseStack, partialTick);
			return;
		}

		ViewBobRenderer.applyBob(poseStack, partialTick, mod, false);
	}

	@Redirect(method = "renderItemInHand",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"))
	private void customclient$viewBobHand(GameRenderer renderer, PoseStack poseStack, float partialTick) {
		ViewBobMod mod = ViewBobMod.active();

		if (mod == null) {
			((GameRendererAccessor) renderer).customclient$callBobView(poseStack, partialTick);
			return;
		}

		ViewBobRenderer.applyBob(poseStack, partialTick, mod, true);
	}
}
