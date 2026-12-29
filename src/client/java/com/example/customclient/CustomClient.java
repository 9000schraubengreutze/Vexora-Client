package com.example.customclient;

import com.example.customclient.commands.CustomClientCommand;
import com.example.customclient.config.ConfigManager;
import com.example.customclient.gui.ClientBranding;
import com.example.customclient.gui.ModMenuScreen;
import com.example.customclient.mod.ModManager;
import com.example.customclient.mod.builtin.AimbotMod;
import com.example.customclient.mod.builtin.AnchorAuraMod;
import com.example.customclient.mod.builtin.ArmorDurabilityMod;
import com.example.customclient.mod.builtin.AutoArmorMod;
import com.example.customclient.mod.builtin.AutoClickerMod;
import com.example.customclient.mod.builtin.AutoCrystalBotMod;
import com.example.customclient.mod.builtin.AutoCrystalMod;
import com.example.customclient.mod.builtin.AutoEatMod;
import com.example.customclient.mod.builtin.AutoPotMod;
import com.example.customclient.mod.builtin.AutoSprintMod;
import com.example.customclient.mod.builtin.AutoToolMod;
import com.example.customclient.mod.builtin.AutoTotemMod;
import com.example.customclient.mod.builtin.AutoXPMod;
import com.example.customclient.mod.builtin.AutoWindChargeMod;
import com.example.customclient.mod.builtin.BedAuraMod;
import com.example.customclient.mod.builtin.BreachSwapMod;
import com.example.customclient.mod.builtin.BunnyHopMod;
import com.example.customclient.mod.builtin.ChestEspMod;
import com.example.customclient.mod.builtin.CriticalsMod;
import com.example.customclient.mod.builtin.EspMod;
import com.example.customclient.mod.builtin.FallHeightSpoofMod;
import com.example.customclient.mod.builtin.ElytraMacingMod;
import com.example.customclient.mod.builtin.FastPlaceMod;
import com.example.customclient.mod.builtin.TracersMod;
import com.example.customclient.mod.builtin.ViewBobMod;
import com.example.customclient.mod.builtin.FlyMod;
import com.example.customclient.mod.builtin.FullbrightMod;
import com.example.customclient.mod.builtin.GlideMod;
import com.example.customclient.mod.builtin.HealthbarsMod;
import com.example.customclient.mod.builtin.HitboxesMod;
import com.example.customclient.mod.builtin.HudMod;
import com.example.customclient.mod.builtin.ItemEspMod;
import com.example.customclient.mod.builtin.JesusMod;
import com.example.customclient.mod.builtin.KillAuraMod;
import com.example.customclient.mod.builtin.LongJumpMod;
import com.example.customclient.mod.builtin.MaceSwapMod;
import com.example.customclient.mod.builtin.ModHudMod;
import com.example.customclient.mod.builtin.NametagsMod;
import com.example.customclient.mod.builtin.NoFallMod;
import com.example.customclient.mod.builtin.NoSlowMod;
import com.example.customclient.mod.builtin.NoWebMod;
import com.example.customclient.mod.builtin.PearlCatchMod;
import com.example.customclient.mod.builtin.PearlTrajectoryMod;
import com.example.customclient.mod.builtin.PopCounterMod;
import com.example.customclient.mod.builtin.ScaffoldMod;
import com.example.customclient.mod.builtin.SpearLungeMod;
import com.example.customclient.mod.builtin.SpiderMod;
import com.example.customclient.mod.builtin.StepMod;
import com.example.customclient.mod.builtin.StunSlamMod;
import com.example.customclient.mod.builtin.ElytraDiveBombMod;
import com.example.customclient.mod.builtin.VelocityMod;
import com.example.customclient.mod.builtin.WallhackMod;
import com.example.customclient.mod.builtin.XRayMod;
import com.example.customclient.mod.builtin.ZoomMod;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client entry point. Registers the built-in mods, the mod HUD key,
 * the HUD layer and the config file.
 */
public final class CustomClient implements ClientModInitializer {
	public static final String MOD_ID = "customclient";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static CustomClient instance;

	private ModManager modManager;
	private KeyMapping openMenuKey;

	public static CustomClient getInstance() {
		return instance;
	}

	/**
	 * Shared mod manager, or null before client setup. Other Mace modules use
	 * it for narrow cross-module checks such as Stun Slam's blocking-target
	 * handoff.
	 */
	public static ModManager getModManager() {
		return instance == null ? null : instance.modManager;
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	/**
	 * Used by mixins and other code that needs to know if a mod is on.
	 */
	public static boolean isModActive(String modId) {
		CustomClient client = instance;
		return client != null && client.modManager != null && client.modManager.isEnabled(modId);
	}

	@Override
	public void onInitializeClient() {
		instance = this;
		ClientBranding.registerReloadListener();

		KeyMapping.Category keyCategory = KeyMapping.Category.register(id("main"));
		this.modManager = new ModManager(keyCategory);

		// Built-in mods.
		this.modManager.register(new KillAuraMod());
		this.modManager.register(new AimbotMod());
		this.modManager.register(new AutoCrystalMod());
		this.modManager.register(new AutoCrystalBotMod());
		this.modManager.register(new AnchorAuraMod());
		this.modManager.register(new BedAuraMod());
		this.modManager.register(new AutoClickerMod());
		this.modManager.register(new CriticalsMod());
		this.modManager.register(new HitboxesMod());
		this.modManager.register(new VelocityMod());
		this.modManager.register(new PearlCatchMod());
		this.modManager.register(new BreachSwapMod());
		this.modManager.register(new StunSlamMod());
		this.modManager.register(new ElytraDiveBombMod());
		this.modManager.register(new SpearLungeMod());
		this.modManager.register(new AutoWindChargeMod());
		this.modManager.register(new MaceSwapMod());
		this.modManager.register(new FallHeightSpoofMod());
		this.modManager.register(new ElytraMacingMod());
		this.modManager.register(new HudMod());
		this.modManager.register(new FullbrightMod());
		this.modManager.register(new ZoomMod());
		this.modManager.register(new AutoSprintMod());
		this.modManager.register(new FlyMod());
		this.modManager.register(new GlideMod());
		this.modManager.register(new SpiderMod());
		this.modManager.register(new BunnyHopMod());
		this.modManager.register(new LongJumpMod());
		this.modManager.register(new JesusMod());
		this.modManager.register(new NoSlowMod());
		this.modManager.register(new NoWebMod());
		this.modManager.register(new StepMod());
		this.modManager.register(new EspMod());
		this.modManager.register(new TracersMod());
		this.modManager.register(new ViewBobMod());
		this.modManager.register(new ChestEspMod());
		this.modManager.register(new ItemEspMod());
		this.modManager.register(new XRayMod());
		this.modManager.register(new WallhackMod());
		this.modManager.register(new NametagsMod());
		this.modManager.register(new HealthbarsMod());
		this.modManager.register(new PopCounterMod());
		this.modManager.register(new ArmorDurabilityMod(this.modManager));
		this.modManager.register(new PearlTrajectoryMod());
		this.modManager.register(new ScaffoldMod());
		this.modManager.register(new AutoEatMod());
		this.modManager.register(new AutoToolMod());
		this.modManager.register(new FastPlaceMod());
		this.modManager.register(new NoFallMod());
		this.modManager.register(new AutoTotemMod());
		this.modManager.register(new AutoArmorMod());
		this.modManager.register(new AutoXPMod());
		this.modManager.register(new AutoPotMod());
		this.modManager.register(new ModHudMod(this.modManager));

		// >>> Register your own custom mods here. Example:
		// this.modManager.register(new ClockMod());

		// Client-side commands: /customclient friends add|remove|list|clear, reset, status.
		CustomClientCommand.register(this.modManager);

		// Saved states replace the defaults, when the config file exists.
		ConfigManager.load(this.modManager);

		this.openMenuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.customclient.open_gui",
				InputConstants.KEY_H,
				keyCategory
		));

		ModManager manager = this.modManager;
		KeyMapping menuKey = this.openMenuKey;

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (menuKey.consumeClick()) {
				if (client.screen == null) {
					client.setScreen(new ModMenuScreen(manager, menuKey));
				}
			}

			manager.tick(client);
		});

		HudElementRegistry.addLast(id("hud"), (graphics, tickCounter) -> {
			// The interactive mod HUD draws its own overlay. Hide the world HUD elements while it is open.
			if (!(Minecraft.getInstance().screen instanceof ModMenuScreen)) {
				manager.renderHud(graphics);
			}
		});
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> manager.shutdown());
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			manager.getConflicts().resetRuntimeLocks("disconnect");
			PopCounterMod.onDisconnect();
		});

		LOGGER.info("VEXORA loaded with {} mods. Press H in game to open the mod HUD.", manager.getMods().size());
	}
}
