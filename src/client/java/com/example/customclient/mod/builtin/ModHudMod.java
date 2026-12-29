package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.List;

import com.example.customclient.gui.ModHudRenderer;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.mod.ModManager;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;

/**
 * Draws the enabled mods as category panels in the corner of the screen, like a
 * small click GUI. H opens the interactive version, where the rows and
 * panel headers can be clicked.
 */
public final class ModHudMod extends ClientMod {
	public static final String ID = "mod_hud";

	private final BooleanSetting showDisabled = this.add(new BooleanSetting(
			"show_disabled", "Show off mods", "Also show disabled mods in the in-game HUD.", false));
	private final BooleanSetting background = this.add(new BooleanSetting(
			"background", "Background", "Draw a dark background behind each panel.", true));
	private final BooleanSetting animations = this.add(new BooleanSetting(
			"animations", "Animations", "Slide, fade and collapse panels smoothly.", true));
	private final ModeSetting side = this.add(new ModeSetting(
			"side", "Screen corner", "Which screen corner the mod HUD sits in.",
			List.of("Top Right", "Top Left", "Bottom Right", "Bottom Left"),
			"Top Right"));

	private final ModManager modManager;
	private final ModHudRenderer renderer;

	public ModHudMod(ModManager modManager) {
		super(ID, "Mod HUD", "Shows your mods in category panels. Press H to click them.", ModCategory.HUD, InputConstants.UNKNOWN.getValue(), true);
		this.modManager = modManager;
		this.renderer = new ModHudRenderer(modManager);
	}

	public boolean isShowDisabled() {
		return this.showDisabled.get();
	}

	public boolean hasBackground() {
		return this.background.get();
	}

	public boolean useAnimations() {
		return this.animations.get();
	}

	public String getSide() {
		return this.side.get();
	}

	@Override
	public void onEnable() {
		this.renderer.reset();
	}

	@Override
	public void onDisable() {
		this.renderer.reset();
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		// The interactive HUD draws its own panels, so skip the passive one while any screen is open.
		if (client.screen != null) {
			return;
		}

		String corner = this.side.get();
		boolean alignRight = corner.endsWith("Right");
		boolean anchorBottom = corner.startsWith("Bottom");
		int guiWidth = graphics.guiWidth();
		int guiHeight = graphics.guiHeight();
		List<ModHudRenderer.Overlay> overlays = new ArrayList<>();
		int toastHeight = ModHudRenderer.activeToastHeight(client);

		if (toastHeight > 0) {
			overlays.add(new ModHudRenderer.Overlay(guiWidth - Toast.DEFAULT_WIDTH, 0,
					Toast.DEFAULT_WIDTH, toastHeight));
		}

		ClientMod hudInfo = this.modManager.getMod(HudMod.ID);

		if (hudInfo instanceof HudMod hudMod && hudMod.isEnabled()) {
			HudMod.Bounds bounds = hudMod.getPassiveBounds(client, client.font, guiWidth, guiHeight);

			if (bounds != null && bounds.y() < guiHeight / 2) {
				overlays.add(new ModHudRenderer.Overlay(bounds.x(), bounds.y(), bounds.width(), bounds.height()));
			}
		}

		this.renderer.render(graphics, client.font,
				mod -> mod.isEnabled() || this.isShowDisabled(),
				alignRight, anchorBottom, false, this.background.get(), this.animations.get(),
				ModHudRenderer.MARGIN, ModHudRenderer.MARGIN, 0, 0, 0, 0, null, null, overlays);
	}
}
