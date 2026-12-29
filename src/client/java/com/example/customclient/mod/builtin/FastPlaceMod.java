package com.example.customclient.mod.builtin;

import com.example.customclient.mixin.MinecraftAccessor;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.BlockItem;

/**
 * FastPlace: lowers Minecraft's right-click delay so blocks and items can be
 * used again sooner.
 *
 * <p>The vanilla delay after a right click is 4 ticks. FastPlace caps the
 * remaining delay to the Right Click Delay setting while the module is on and
 * no screen is open. With Only With Blocks on, it only changes the delay while
 * your main hand holds a block item.
 */
public final class FastPlaceMod extends ClientMod {
	public static final String ID = "fast_place";

	private static final String GROUP_GENERAL = "General";

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable FastPlace",
			"Turn FastPlace on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting rightClickDelay = this.add(new NumberSetting(
			"right_click_delay", "Right Click Delay",
			"Most delay left after a right click, in ticks. 0 lets you use the item again every tick; 4 is vanilla.",
			0.0, 4.0, 1.0, 0.0, " ticks"), GROUP_GENERAL);
	private final BooleanSetting onlyWithBlocks = this.add(new BooleanSetting(
			"only_with_blocks", "Only With Blocks",
			"Only lower the delay while your main hand holds a block item.", true), GROUP_GENERAL);

	public FastPlaceMod() {
		super(ID, "FastPlace", "Lowers the right-click delay so you can place blocks faster.",
				ModCategory.PLAYER_UTILITIES);
	}

	@Override
	public void onTick(Minecraft client) {
		if (client.player == null || client.level == null || client.screen != null || client.getOverlay() != null) {
			return;
		}

		int target = (int) Math.round(this.rightClickDelay.get());
		MinecraftAccessor accessor = (MinecraftAccessor) client;

		if (accessor.customclient$getRightClickDelay() <= target) {
			return;
		}

		if (this.onlyWithBlocks.get() && !(client.player.getMainHandItem().getItem() instanceof BlockItem)) {
			return;
		}

		accessor.customclient$setRightClickDelay(target);
	}
}
