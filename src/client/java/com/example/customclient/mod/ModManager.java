package com.example.customclient.mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.example.customclient.config.ConfigManager;
import com.example.customclient.conflict.ConflictManager;
import com.example.customclient.gui.HudLayout;
import com.example.customclient.gui.PanelLayout;
import com.example.customclient.inventory.InventoryManager;
import com.example.customclient.keybind.KeybindManager;
import com.example.customclient.render.OverheadLayout;
import com.example.customclient.render.RenderFrame;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

/**
 * Keeps every registered mod, registers its key bind and runs its hooks.
 * Key bind input is handled by {@link KeybindManager}.
 */
public final class ModManager {
	private final KeyMapping.Category keyCategory;
	private final KeybindManager keybinds;
	private final ConflictManager conflicts;
	private final PanelLayout panelLayout = new PanelLayout();
	private final HudLayout hudLayout = new HudLayout();
	private final List<ClientMod> mods = new ArrayList<>();
	private final Map<String, ClientMod> modsById = new LinkedHashMap<>();
	private boolean started;

	public ModManager(KeyMapping.Category keyCategory) {
		this.keyCategory = keyCategory;
		this.conflicts = new ConflictManager(this);
		this.keybinds = new KeybindManager(this::saveConfig);
	}

	/**
	 * Adds a mod. Call this from {@code CustomClient.onInitializeClient()}.
	 * Every mod gets a key bind in Controls named "key.customclient.mod.<id>".
	 */
	public void register(ClientMod mod) {
		if (this.started) {
			throw new IllegalStateException("Mods must be registered during client startup");
		}

		if (this.modsById.containsKey(mod.getId())) {
			throw new IllegalArgumentException("A mod with id '" + mod.getId() + "' is already registered");
		}

		KeyMapping toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
				"key.customclient.mod." + mod.getId(),
				mod.getDefaultKeyCode(),
				this.keyCategory
		));

		mod.attach(this, toggleKey);
		this.mods.add(mod);
		this.modsById.put(mod.getId(), mod);
		this.keybinds.register(mod, toggleKey);
	}

	/**
	 * The central key bind manager of the client.
	 */
	public KeybindManager getKeybinds() {
		return this.keybinds;
	}

	/**
	 * The central conflict detection and runtime lock manager.
	 */
	public ConflictManager getConflicts() {
		return this.conflicts;
	}

	/**
	 * Saved ClickGUI panel positions and collapsed states of all categories.
	 */
	public PanelLayout getPanelLayout() {
		return this.panelLayout;
	}

	/**
	 * Saved positions of movable HUD widgets, such as ArmorDurability.
	 */
	public HudLayout getHudLayout() {
		return this.hudLayout;
	}

	/**
	 * Called by {@link ClientMod} whenever a mod turns on or off.
	 */
	void onModStateChanged(ClientMod mod, boolean enabled) {
		this.keybinds.onModStateChanged(mod, enabled);

		if (!enabled) {
			this.conflicts.onModDisabled(mod);
		}
	}

	public List<ClientMod> getMods() {
		return Collections.unmodifiableList(this.mods);
	}

	public ClientMod getMod(String id) {
		return this.modsById.get(id);
	}

	public boolean isEnabled(String id) {
		ClientMod mod = this.modsById.get(id);
		return mod != null && mod.isEnabled();
	}

	public boolean isStarted() {
		return this.started;
	}

	public void saveConfig() {
		ConfigManager.save(this);
	}

	/**
	 * Called every client tick.
	 */
	public void tick(Minecraft client) {
		if (client.level == null) {
			RenderFrame.clear();
		}

		this.conflicts.beginTick(client);

		try {
			if (!this.started) {
				// Resolve loaded conflicts before onEnable runs, so a module that
				// loses a conflict at startup never runs enable side effects.
				this.conflicts.resolveStartupConflicts();
				this.started = true;

				for (ClientMod mod : this.mods) {
					mod.activate();
				}
			}

			this.keybinds.tick(client);
			InventoryManager.tick(client);

			for (ClientMod mod : this.mods) {
				if (mod.isEnabled()) {
					mod.onTick(client);
				}
			}

			this.keybinds.afterModTick(client);
		} finally {
			this.conflicts.endTick();
		}
	}

	/**
	 * Called by the HUD layer after the vanilla HUD.
	 */
	public void renderHud(GuiGraphics graphics) {
		Minecraft client = Minecraft.getInstance();

		if (client.player == null || client.level == null || client.options.hideGui) {
			return;
		}

		OverheadLayout.beginFrame();

		try {
			for (ClientMod mod : this.mods) {
				if (mod.isEnabled()) {
					mod.onHudRender(graphics, client);
				}
			}
		} finally {
			RenderFrame.finishFrame();
		}
	}

	/**
	 * Called when the game closes, so mods can restore options they changed.
	 */
	public void shutdown() {
		this.conflicts.resetRuntimeLocks("shutdown");
		this.keybinds.releaseAll();

		if (this.started) {
			for (ClientMod mod : this.mods) {
				mod.deactivate();
			}

			this.started = false;
		}

		ConfigManager.save(this);
	}
}
