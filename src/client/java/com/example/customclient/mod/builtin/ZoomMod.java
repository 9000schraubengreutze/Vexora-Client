package com.example.customclient.mod.builtin;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.NumberSetting;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Lowers the field of view while enabled, like looking through a spyglass.
 */
public final class ZoomMod extends ClientMod {
	public static final String ID = "zoom";

	private static final int ACCENT = 0xFF5EEAD4;
	private static final int TEXT = 0xFFF1F5F9;

	private final NumberSetting factor = this.add(new NumberSetting(
			"factor", "Zoom factor", "Higher values zoom in more. 2 means half the field of view.",
			1.2, 2.2, 0.1, 2.0));

	private boolean hasSavedFov;
	private int savedFov = 70;

	public ZoomMod() {
		super(ID, "Zoom", "Narrows your field of view for a closer look.", ModCategory.VISUAL, InputConstants.KEY_C);
	}

	@Override
	public void onEnable() {
		Minecraft client = Minecraft.getInstance();

		if (!this.hasSavedFov && client.options != null) {
			this.savedFov = client.options.fov().get();
			this.hasSavedFov = true;
		}

		this.applyZoom(client);
	}

	@Override
	public void onTick(Minecraft client) {
		this.applyZoom(client);
	}

	private void applyZoom(Minecraft client) {
		if (client.options == null || !this.hasSavedFov) {
			return;
		}

		int targetFov = (int) Math.round(this.savedFov / this.factor.get());
		targetFov = Math.max(30, Math.min(110, targetFov));

		if (client.options.fov().get() != targetFov) {
			client.options.fov().set(targetFov);
		}
	}

	@Override
	public void onDisable() {
		Minecraft client = Minecraft.getInstance();

		if (this.hasSavedFov && client.options != null) {
			client.options.fov().set(this.savedFov);
		}

		this.hasSavedFov = false;
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		// Skip the vanilla crosshair area: this sits just below the centre of the screen.
		String text = "Zoom " + this.factor.displayValue() + "x";
		int width = client.font.width(text) + 12;
		int x = graphics.guiWidth() - width - 5;
		int y = graphics.guiHeight() / 2 + 18;

		graphics.fill(x, y, x + width, y + 16, 0xB80B0F1A);
		graphics.fill(x, y, x + 2, y + 16, ACCENT);
		graphics.drawString(client.font, text, x + 7, y + 4, TEXT, true);
	}
}
