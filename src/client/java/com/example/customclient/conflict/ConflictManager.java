package com.example.customclient.conflict;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModManager;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.Setting;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Detects modules that share a conflict group and resolves them with the
 * configured mode:
 *
 * <ul>
 * <li><b>Auto-Disable</b>: the newly enabled module takes control and older
 * conflicting standalone modules turn off. While Elytra Macing owns a group,
 * matching standalone modules stay off.</li>
 * <li><b>Block Enable</b>: the second module or sub-toggle is refused (or
 * turned back off) while the conflicting one is active.</li>
 * <li><b>Warn Only</b>: both stay on, and a warning is logged.</li>
 * </ul>
 *
 * <p>All automatic toggling runs behind a re-entrancy guard so circular
 * onEnable/onDisable calls cannot recurse. The manager also owns the runtime
 * hotbar and rotation locks for one tick.
 */
public final class ConflictManager {
	public static final String MODE_AUTO_DISABLE = "Auto-Disable";
	public static final String MODE_BLOCK_ENABLE = "Block Enable";
	public static final String MODE_WARN_ONLY = "Warn Only";
	public static final List<String> MODES = List.of(MODE_AUTO_DISABLE, MODE_BLOCK_ENABLE, MODE_WARN_ONLY);

	private static final Logger LOGGER = LoggerFactory.getLogger("customclient-conflicts");
	private static final int NOTIFY_COLOR = 0xFFFBBF24;
	private static final int WARN_COLOR = 0xFFF87171;

	private final ModManager manager;
	private final ModeSetting mode = new ModeSetting(
			"mode", "Conflict Handling Mode",
			"How the client resolves two modules that share a conflict group. Auto-Disable turns off the older "
					+ "conflicting standalone module, Block Enable keeps the second one off, and Warn Only allows "
					+ "both and logs a warning.",
			MODES, MODE_AUTO_DISABLE);
	private final BooleanSetting notifications = new BooleanSetting(
			"show_notifications", "Show Conflict Notifications",
			"Show a short chat message when a conflict is resolved automatically.", true);
	private final BooleanSetting lockLogging = new BooleanSetting(
			"debug_lock_logging", "Debug Lock Logging",
			"Write HotbarLock and RotationLock claims, updates, overrides, refused claims, releases and resets to "
					+ "the client log. Off by default.", false);

	private record PendingNotification(String message, int color) {
	}

	private record PendingToggleCheck(ClientMod mod, BooleanSetting toggle, ConflictGroup group) {
	}

	/** True while this manager toggles modules or sub-toggles to resolve a conflict. */
	private boolean resolving;
	/** Player that owned the runtime locks in the previous tick. */
	private LocalPlayer lockPlayer;
	/** World that owned the runtime locks in the previous tick. */
	private ClientLevel lockLevel;
	/** Conflict notices made before a player exists, shown after the world loads. */
	private final List<PendingNotification> pendingNotifications = new ArrayList<>();
	/** Sub-toggle changes made by callbacks during conflict resolution. */
	private final List<PendingToggleCheck> pendingToggleChecks = new ArrayList<>();

	public ConflictManager(ModManager manager) {
		this.manager = manager;
		this.mode.bindChangeListener(() -> this.onGlobalSettingChanged(true));
		this.notifications.bindChangeListener(() -> this.onGlobalSettingChanged(false));
		this.lockLogging.bindChangeListener(this::onLockLoggingChanged);
	}

	public ModeSetting getModeSetting() {
		return this.mode;
	}

	public BooleanSetting getNotificationsSetting() {
		return this.notifications;
	}

	public BooleanSetting getLockLoggingSetting() {
		return this.lockLogging;
	}

	public boolean isLockLoggingEnabled() {
		return this.lockLogging.get();
	}

	public String getMode() {
		return this.mode.get();
	}

	public boolean showsNotifications() {
		return this.notifications.get();
	}

	public boolean isResolving() {
		return this.resolving;
	}

	private void onGlobalSettingChanged(boolean modeChanged) {
		this.manager.saveConfig();

		if (!this.notifications.get()) {
			this.pendingNotifications.clear();
		}

		if (modeChanged && !this.resolving && MODE_AUTO_DISABLE.equals(this.mode.get())) {
			this.resolveStartupConflicts();
		}
	}

	private void onLockLoggingChanged() {
		this.applyLockLogging();
		this.manager.saveConfig();
		LOGGER.info("Debug lock logging {}", this.lockLogging.get() ? "enabled" : "disabled");
	}

	private void applyLockLogging() {
		boolean enabled = this.lockLogging.get();
		HotbarLock.setDebugLogging(enabled);
		RotationLock.setDebugLogging(enabled);
	}

	/**
	 * Checks a module that is about to turn on. Returns false when the enable
	 * must be refused, for example in Block Enable mode. In Auto-Disable mode
	 * this may turn off older conflicting modules.
	 */
	public boolean beforeModEnable(ClientMod mod) {
		if (mod == null) {
			return true;
		}

		if (this.resolving) {
			// A callback re-entered the manager during conflict resolution. Refuse
			// the enable so two conflicting modules cannot end up active.
			LOGGER.debug("Ignored re-entrant enable of {} during conflict resolution", mod.getName());
			return false;
		}

		this.resolving = true;
		boolean allowed;

		try {
			List<ClientMod> active = new ArrayList<>();

			for (ClientMod other : this.manager.getMods()) {
				if (other != mod && other.isEnabled()) {
					active.add(other);
				}
			}

			allowed = this.resolveActivation(mod, active);
		} finally {
			this.resolving = false;
		}

		this.drainPendingToggleChecks();
		return allowed;
	}

	/**
	 * Checks a sub-toggle that just turned on. Only sub-toggles registered with
	 * {@code addConflictToggle} are checked. Returns false when the toggle was
	 * switched back off in Block Enable mode or by Auto-Disable.
	 */
	public boolean onSettingChanged(ClientMod mod, Setting<?> setting) {
		if (mod == null || setting == null) {
			return true;
		}

		ConflictGroup group = mod.getConflictToggleGroup(setting);

		if (group == null || !(setting instanceof BooleanSetting toggle) || !toggle.get() || !mod.isEnabled()) {
			return true;
		}

		if (this.resolving) {
			// A callback changed another sub-toggle while a conflict was resolving.
			// Check it as soon as the current resolution finishes.
			this.pendingToggleChecks.add(new PendingToggleCheck(mod, toggle, group));
			return true;
		}

		this.resolving = true;
		boolean allowed;

		try {
			allowed = this.resolveToggleActivation(mod, toggle, group);
		} finally {
			this.resolving = false;
		}

		this.drainPendingToggleChecks();
		return allowed;
	}

	/**
	 * Resolves conflicts in enabled modules loaded from the config. Modules are
	 * handled in registration order so the later conflicting module is treated
	 * as the newly activated one.
	 */
	public void resolveStartupConflicts() {
		if (this.resolving) {
			return;
		}

		this.resolving = true;

		try {
			List<ClientMod> mods = new ArrayList<>(this.manager.getMods());

			for (int i = 0; i < mods.size(); i++) {
				ClientMod mod = mods.get(i);

				if (!mod.isEnabled()) {
					continue;
				}

				List<ClientMod> older = new ArrayList<>();

				for (int j = 0; j < i; j++) {
					ClientMod other = mods.get(j);

					if (other.isEnabled()) {
						older.add(other);
					}
				}

				if (!this.resolveActivation(mod, older)) {
					mod.setEnabled(false);
				}
			}
		} finally {
			this.resolving = false;
		}

		this.drainPendingToggleChecks();
	}

	private void drainPendingToggleChecks() {
		if (this.resolving || this.pendingToggleChecks.isEmpty()) {
			return;
		}

		int passes = 0;

		while (!this.pendingToggleChecks.isEmpty() && passes++ < 16) {
			List<PendingToggleCheck> queued = new ArrayList<>(this.pendingToggleChecks);
			this.pendingToggleChecks.clear();
			this.resolving = true;

			try {
				for (PendingToggleCheck check : queued) {
					if (!check.mod().isEnabled() || !check.toggle().get()
							|| check.mod().getConflictToggleGroup(check.toggle()) != check.group()) {
						continue;
					}

					this.resolveToggleActivation(check.mod(), check.toggle(), check.group());
				}
			} finally {
				this.resolving = false;
			}
		}

		if (!this.pendingToggleChecks.isEmpty()) {
			LOGGER.warn("Dropped {} pending sub-toggle conflict checks after repeated re-entry",
					this.pendingToggleChecks.size());
			this.pendingToggleChecks.clear();
		}
	}

	private boolean resolveActivation(ClientMod mod, List<ClientMod> candidates) {
		List<ClientMod> conflicts = new ArrayList<>();
		Set<ConflictGroup> overlap = EnumSet.noneOf(ConflictGroup.class);

		for (ClientMod other : candidates) {
			if (other == mod || !other.isEnabled()) {
				continue;
			}

			Set<ConflictGroup> shared = sharedGroups(mod, other);

			if (!shared.isEmpty()) {
				conflicts.add(other);
				overlap.addAll(shared);
			}
		}

		if (conflicts.isEmpty()) {
			return true;
		}

		String modeName = this.mode.get();

		if (MODE_WARN_ONLY.equals(modeName)) {
			String message = "Conflict warning: " + mod.getName() + " and " + joinNames(conflicts)
					+ " share " + formatGroups(overlap) + ". Both stay on (Warn Only).";
			this.logWarning(message);
			return true;
		}

		if (MODE_BLOCK_ENABLE.equals(modeName)) {
			String message = "Blocked " + mod.getName() + ": conflicts with " + joinNames(conflicts)
					+ " (" + formatGroups(overlap) + ").";
			this.notifyConflict(message, WARN_COLOR, false);
			return false;
		}

		// Auto-Disable: a dominant module (Elytra Macing) keeps control over
		// matching standalone modules.
		boolean modDominant = mod.isConflictDominant();
		ClientMod dominant = modDominant ? mod : firstDominant(conflicts);

		if (dominant != null && !modDominant) {
			String message = "Disabled standalone " + mod.getName() + " to avoid conflict with " + dominant.getName() + ".";
			this.notifyConflict(message, NOTIFY_COLOR, false);
			return false;
		}

		for (ClientMod other : conflicts) {
			if (!other.isEnabled()) {
				continue;
			}

			String message = "Disabled standalone " + other.getName() + " to avoid conflict with " + mod.getName() + ".";
			other.setEnabled(false);
			this.notifyConflict(message, NOTIFY_COLOR, false);
		}

		return true;
	}

	private boolean resolveToggleActivation(ClientMod mod, BooleanSetting toggle, ConflictGroup group) {
		List<ClientMod> conflicts = new ArrayList<>();

		for (ClientMod other : this.manager.getMods()) {
			if (other != mod && other.isEnabled() && other.getConflictGroups().contains(group)) {
				conflicts.add(other);
			}
		}

		if (conflicts.isEmpty()) {
			return true;
		}

		String modeName = this.mode.get();

		if (MODE_WARN_ONLY.equals(modeName)) {
			String message = "Conflict warning: " + mod.getName() + " (" + toggle.getName() + ") and "
					+ joinNames(conflicts) + " both use " + group.getDisplayName() + ". Both stay on (Warn Only).";
			this.logWarning(message);
			return true;
		}

		if (MODE_BLOCK_ENABLE.equals(modeName)) {
			toggle.set(false);
			String message = "Blocked " + mod.getName() + " (" + toggle.getName() + "): conflicts with "
					+ joinNames(conflicts) + ".";
			this.notifyConflict(message, WARN_COLOR, false);
			return false;
		}

		// Auto-Disable: a new dominant module sub-toggle disables the matching
		// standalone module.
		if (!mod.isConflictDominant()) {
			toggle.set(false);
			String message = "Blocked " + mod.getName() + " (" + toggle.getName() + "): conflicts with "
					+ joinNames(conflicts) + ".";
			this.notifyConflict(message, WARN_COLOR, false);
			return false;
		}

		for (ClientMod other : conflicts) {
			if (!other.isEnabled()) {
				continue;
			}

			String message = "Disabled standalone " + other.getName() + " to avoid conflict with " + mod.getName() + ".";
			other.setEnabled(false);
			this.notifyConflict(message, NOTIFY_COLOR, false);
		}

		return true;
	}

	private static ClientMod firstDominant(List<ClientMod> mods) {
		for (ClientMod mod : mods) {
			if (mod.isConflictDominant()) {
				return mod;
			}
		}

		return null;
	}

	private static Set<ConflictGroup> sharedGroups(ClientMod a, ClientMod b) {
		Set<ConflictGroup> shared = EnumSet.noneOf(ConflictGroup.class);
		shared.addAll(a.getConflictGroups());
		shared.retainAll(b.getConflictGroups());
		return shared;
	}

	/**
	 * Describes every currently enabled pair that shares at least one conflict
	 * group. Used by the Client settings panel.
	 */
	public List<String> describeActiveConflicts() {
		List<String> result = new ArrayList<>();
		List<ClientMod> mods = this.manager.getMods();

		for (int i = 0; i < mods.size(); i++) {
			ClientMod a = mods.get(i);

			if (!a.isEnabled()) {
				continue;
			}

			for (int j = i + 1; j < mods.size(); j++) {
				ClientMod b = mods.get(j);

				if (!b.isEnabled()) {
					continue;
				}

				Set<ConflictGroup> shared = sharedGroups(a, b);

				if (!shared.isEmpty()) {
					result.add(a.getName() + " + " + b.getName() + " (" + formatGroups(shared) + ")");
				}
			}
		}

		return result;
	}

	private static String joinNames(List<ClientMod> mods) {
		List<String> names = new ArrayList<>();

		for (ClientMod mod : mods) {
			names.add(mod.getName());
		}

		return String.join(", ", names);
	}

	private static String formatGroups(Set<ConflictGroup> groups) {
		List<String> names = new ArrayList<>();

		for (ConflictGroup group : groups) {
			names.add(group.getDisplayName());
		}

		return String.join(", ", names);
	}

	private void logWarning(String message) {
		this.notifyConflict(message, WARN_COLOR, true);
	}

	private void notifyConflict(String message, int color, boolean warning) {
		if (warning) {
			LOGGER.warn("Module conflict: {}", message);
		} else {
			LOGGER.info("Module conflict resolved: {}", message);
		}

		if (!this.notifications.get()) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client == null) {
			return;
		}

		if (client.player == null) {
			// Startup conflicts can resolve before a world is joined. Show them
			// once the player is in the world.
			this.pendingNotifications.add(new PendingNotification(message, color));
			return;
		}

		this.displayConflictMessage(client, message, color);
	}

	private void displayConflictMessage(Minecraft client, String message, int color) {
		client.execute(() -> {
			Minecraft current = Minecraft.getInstance();

			if (current != null && current.player != null) {
				current.player.displayClientMessage(
						Component.literal("[Conflict] " + message).withStyle(style -> style.withColor(color)),
						false);
			}
		});
	}

	private void flushPendingNotifications(Minecraft client) {
		if (this.pendingNotifications.isEmpty()) {
			return;
		}

		if (!this.notifications.get()) {
			this.pendingNotifications.clear();
			return;
		}

		if (client == null || client.player == null || client.level == null || client.getOverlay() != null) {
			return;
		}

		List<PendingNotification> queued = new ArrayList<>(this.pendingNotifications);
		this.pendingNotifications.clear();

		for (PendingNotification notification : queued) {
			this.displayConflictMessage(client, notification.message(), notification.color());
		}
	}

	// ----- Runtime lock lifecycle. -----

	/**
	 * Called at the start of every client tick before modules run. Clears
	 * locks from the previous tick and resets them when the player is gone,
	 * dead, in another world, or behind a screen or loading overlay.
	 */
	public void beginTick(Minecraft client) {
		this.flushPendingNotifications(client);
		LocalPlayer player = client == null ? null : client.player;
		ClientLevel level = client == null ? null : client.level;
		String resetReason = this.runtimeResetReason(client, player, level);

		if (resetReason != null) {
			this.resetRuntimeLocks(resetReason);
		} else {
			HotbarLock.reset("start of tick");
			RotationLock.reset("start of tick");
		}

		this.lockPlayer = player;
		this.lockLevel = level;
	}

	private String runtimeResetReason(Minecraft client, LocalPlayer player, ClientLevel level) {
		if (client == null) {
			return "client unavailable";
		}

		if (player == null) {
			return "no player";
		}

		if (level == null) {
			return "no world";
		}

		if (level != this.lockLevel) {
			return "world change";
		}

		if (player != this.lockPlayer) {
			return "player change";
		}

		if (player.isDeadOrDying() || !player.isAlive()) {
			return "player death";
		}

		if (player.isSpectator()) {
			return "spectator mode";
		}

		if (client.getOverlay() != null) {
			return "loading overlay";
		}

		if (client.screen != null) {
			return "screen open";
		}

		return null;
	}

	/**
	 * Called at the end of every client tick after modules run.
	 */
	public void endTick() {
		HotbarLock.endTick();
		RotationLock.endTick();
	}

	/**
	 * Releases both runtime locks immediately, for example on disconnect.
	 */
	public void resetRuntimeLocks() {
		this.resetRuntimeLocks("reset");
	}

	/**
	 * Releases both runtime locks and clears the per-world lock tracking.
	 *
	 * @param reason short reason for the debug lock log
	 * @return true when at least one lock was held
	 */
	public boolean resetRuntimeLocks(String reason) {
		boolean held = HotbarLock.isLocked() || RotationLock.isLocked();
		HotbarLock.reset(reason);
		RotationLock.reset(reason);
		this.lockPlayer = null;
		this.lockLevel = null;
		return held;
	}

	/**
	 * Called by {@link ModManager} when a module turns off, so its locks are not
	 * held by an inactive owner.
	 */
	public void onModDisabled(ClientMod mod) {
		if (mod != null) {
			HotbarLock.release(mod.getId());
			RotationLock.release(mod.getId());
		}
	}

	// ----- Config. -----

	public void toJson(JsonObject root) {
		JsonObject object = new JsonObject();
		object.addProperty("mode", this.mode.get());
		object.addProperty("show_notifications", this.notifications.get());
		object.addProperty("debug_lock_logging", this.lockLogging.get());
		root.add("conflicts", object);
	}

	public void fromJson(JsonElement element) {
		// fromJson sets the value without firing the change listener.
		this.mode.fromJson(new JsonPrimitive(MODE_AUTO_DISABLE));
		this.notifications.fromJson(new JsonPrimitive(true));
		this.lockLogging.fromJson(new JsonPrimitive(false));

		if (element == null || !element.isJsonObject()) {
			this.applyLockLogging();
			return;
		}

		JsonObject object = element.getAsJsonObject();
		JsonElement modeElement = object.get("mode");

		if (modeElement != null && modeElement.isJsonPrimitive() && modeElement.getAsJsonPrimitive().isString()) {
			String value = modeElement.getAsString();

			if (MODES.contains(value)) {
				this.mode.fromJson(modeElement);
			} else {
				LOGGER.warn("Unknown conflict handling mode '{}'; using {}", value, MODE_AUTO_DISABLE);
			}
		}

		JsonElement notifyElement = object.get("show_notifications");

		if (notifyElement != null && notifyElement.isJsonPrimitive() && notifyElement.getAsJsonPrimitive().isBoolean()) {
			this.notifications.fromJson(notifyElement);
		}

		JsonElement lockLoggingElement = object.get("debug_lock_logging");

		if (lockLoggingElement != null && lockLoggingElement.isJsonPrimitive()
				&& lockLoggingElement.getAsJsonPrimitive().isBoolean()) {
			this.lockLogging.fromJson(lockLoggingElement);
		}

		this.applyLockLogging();
	}
}
