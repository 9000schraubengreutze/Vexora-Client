package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.customclient.combat.KnockbackEvent;
import com.example.customclient.combat.VelocityEvents;
import com.example.customclient.gui.AimbotOverlay;
import com.example.customclient.gui.VelocityOverlay;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.phys.Vec3;

/**
 * Velocity (AntiKnockback) detects, measures and visualizes incoming knockback
 * and other velocity changes on the local player.
 *
 * <p>It is an analysis and training tool only. It reads the player's real
 * delta movement before and after the game applies an incoming push (attack
 * knockback from a server motion update, explosion knockback, other pushes)
 * and never changes packets or knockback.
 *
 * <p>From the measured velocity the module derives the horizontal and vertical
 * change, the knockback strength and push direction (using vanilla knockback
 * math), repeated knockbacks, a history of recent changes, a crosshair badge,
 * a HUD panel, notifications and a singleplayer training panel that compares
 * the measured vertical velocity with the vanilla knockback formula.
 */
public final class VelocityMod extends ClientMod {
	public static final String ID = "velocity";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_ANALYSIS = "Analysis";
	private static final String GROUP_VISUALS = "Visuals";
	private static final String GROUP_HUD = "HUD";

	private static final List<String> CORNERS = List.of("Top Left", "Top Right", "Bottom Left", "Bottom Right");
	private static final List<String> INDICATOR_POSITIONS = List.of(
			"Above Crosshair", "Below Crosshair", "Left of Crosshair", "Right of Crosshair");
	private static final List<String> VELOCITY_COLOR_PAIRS = List.of(
			"Cyan / Orange", "Green / Yellow", "Blue / Purple", "Pink / White", "Red / Green", "White / Blue");
	private static final String DEFAULT_HORIZONTAL_COLOR = "Cyan";
	private static final String DEFAULT_VERTICAL_COLOR = "Orange";

	private static final int TEXT = 0xFFF8FAFC;
	private static final int MUTED = 0xFF94A3B8;
	private static final int DIM = 0xFF6B7280;
	private static final int GOOD = 0xFF4ADE80;
	private static final int WAIT = 0xFFFACC15;

	/** Seconds in one game tick. */
	private static final double TICKS_PER_SECOND = 20.0;
	/** Smallest total velocity change that counts as an incoming knockback, blocks per tick. */
	private static final double MIN_CHANGE = 0.02;
	/** Knockbacks closer together than this form a repeat chain (one second). */
	private static final int REPEAT_WINDOW_TICKS = 20;
	/** A motion update this soon after a push can be the echo of that push. */
	private static final int PUSH_ECHO_TICKS = 4;
	/** Largest difference at which a motion update counts as the echo of a push. */
	private static final double ECHO_TOLERANCE = 0.02;
	/** Ticks the indicator flashes after a knockback arrived. */
	private static final int FLASH_TICKS = 20;
	/** Most recent changes shown in the history list. */
	private static final int HISTORY_LINES = 5;
	/** Vanilla on-ground vertical cap from {@code LivingEntity.knockback}. */
	private static final double VANILLA_VERTICAL_CAP = 0.4;
	/** Vanilla travel constants: ground friction part, air friction, gravity and drag. */
	private static final double GROUND_FRICTION = 0.91;
	private static final double AIR_FRICTION = 0.91;
	private static final double GRAVITY = 0.08;
	private static final double DRAG = 0.98;

	// ----- General -----
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Velocity Tracking",
			"Turn Velocity on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final BooleanSetting showInfo = this.add(new BooleanSetting(
			"show_info", "Show Knockback Information",
			"Draw the Velocity HUD panel: current horizontal and vertical velocity, last knockback strength, "
					+ "direction, time since the last knockback and the recent velocity changes.",
			true), GROUP_GENERAL);
	private final BooleanSetting notifications = this.add(new BooleanSetting(
			"notifications", "Enable Knockback Notifications",
			"Show a short message above the hotbar each time an incoming knockback or push is detected.",
			false), GROUP_GENERAL);
	private final BooleanSetting trackHorizontal = this.add(new BooleanSetting(
			"track_horizontal", "Track Horizontal Velocity",
			"Measure horizontal velocity: current horizontal speed, horizontal change, push direction and "
					+ "knockback strength. Turn it off to skip every horizontal measurement and readout.",
			true), GROUP_GENERAL);
	private final BooleanSetting trackVertical = this.add(new BooleanSetting(
			"track_vertical", "Track Vertical Velocity",
			"Measure vertical velocity: current vertical speed, vertical change and the vanilla vertical check. "
					+ "Turn it off to skip every vertical measurement and readout.",
			true), GROUP_GENERAL);
	private final BooleanSetting trainingMode = this.add(new BooleanSetting(
			"training_mode", "Training Mode",
			"Singleplayer training panel: counts knockback events and compares the expected vanilla knockback "
					+ "with the velocity the game actually applied.",
			false), GROUP_GENERAL);

	// ----- Analysis -----
	private final BooleanSetting horizontalVelocityDisplay = this.add(new BooleanSetting(
			"horizontal_velocity", "Horizontal Velocity Display",
			"Show the current horizontal velocity in the Velocity HUD panel and the crosshair indicator.",
			true), GROUP_ANALYSIS);
	private final BooleanSetting verticalVelocityDisplay = this.add(new BooleanSetting(
			"vertical_velocity", "Vertical Velocity Display",
			"Show the current vertical velocity in the Velocity HUD panel and the crosshair indicator.",
			true), GROUP_ANALYSIS);
	private final BooleanSetting knockbackDirection = this.add(new BooleanSetting(
			"knockback_direction", "Knockback Direction",
			"Show the push direction as a compass point and relative to where you look, in the HUD panel, the "
					+ "indicator, the notification and the history.",
			true), GROUP_ANALYSIS);
	private final BooleanSetting knockbackStrength = this.add(new BooleanSetting(
			"knockback_strength", "Knockback Strength",
			"Show the knockback strength in blocks per tick: Last Knockback in the HUD panel, the strength part "
					+ "of the history and notification, and the indicator strength line.",
			true), GROUP_ANALYSIS);
	private final BooleanSetting knockbackHistory = this.add(new BooleanSetting(
			"knockback_history", "Knockback History",
			"Show the list of recent velocity changes in the HUD panel and the training panel.",
			true), GROUP_ANALYSIS);
	private final NumberSetting historyDuration = this.add(new NumberSetting(
			"history_duration", "History Duration",
			"Seconds a velocity change stays in the history list.",
			1.0, 30.0, 1.0, 10.0), GROUP_ANALYSIS);
	private final NumberSetting updateInterval = this.add(new NumberSetting(
			"update_interval", "Update Interval",
			"Ticks between two refreshes of the HUD readouts, the time counters and the history. Knockback "
					+ "detection and event capture still run every tick.",
			1.0, 10.0, 1.0, 1.0), GROUP_ANALYSIS);

	// ----- Visuals -----
	private final BooleanSetting showIndicator = this.add(new BooleanSetting(
			"show_indicator", "Show Velocity Indicator",
			"Show a small badge next to the crosshair with the current H / V velocity. It gets an outline in the "
					+ "Indicator Color while a knockback is fresh.",
			true), GROUP_VISUALS);
	private final BooleanSetting showDirectionIndicator = this.add(new BooleanSetting(
			"show_direction_indicator", "Show Direction Indicator",
			"Show the push direction in the crosshair indicator for one second after a knockback arrives.",
			true), GROUP_VISUALS);
	private final BooleanSetting showStrength = this.add(new BooleanSetting(
			"show_strength", "Show Knockback Strength",
			"Show the knockback strength in the crosshair indicator for one second after a knockback arrives.",
			true), GROUP_VISUALS);
	private final ModeSetting indicatorPosition = this.add(new ModeSetting(
			"indicator_position", "Indicator Position",
			"Where the Velocity indicator badge sits around the crosshair.",
			INDICATOR_POSITIONS, "Above Crosshair"), GROUP_VISUALS);
	private final ModeSetting indicatorColor = this.add(new ModeSetting(
			"indicator_color", "Indicator Color",
			"Color of the indicator outline, the indicator strength and direction lines, the Velocity panel "
					+ "accent and the knockback notification.",
			AimbotOverlay.colorNames(), "Red"), GROUP_VISUALS);
	private final ModeSetting velocityColors = this.add(new ModeSetting(
			"velocity_colors", "Horizontal / Vertical Color",
			"Color pair for horizontal and vertical values: the first color colors horizontal values, the "
					+ "second colors vertical values.",
			VELOCITY_COLOR_PAIRS, "Cyan / Orange"), GROUP_VISUALS);

	// ----- HUD -----
	private final BooleanSetting hudBackground = this.add(new BooleanSetting(
			"hud_background", "Background",
			"Draw a dark box behind the Velocity HUD panel.",
			true), GROUP_HUD);
	private final ModeSetting hudCorner = this.add(new ModeSetting(
			"hud_corner", "Screen Corner",
			"Where the Velocity HUD panel sits on screen.",
			CORNERS, "Bottom Right"), GROUP_HUD);

	/** Runs while the module is on and a world is loaded. */
	private int tickCounter;
	/** Level the current session belongs to. */
	private ClientLevel trackedLevel;
	/** Player the current session belongs to. */
	private LocalPlayer trackedPlayer;
	/** Velocity change fired since the last tick, waiting to be analysed. */
	private Pending pending;
	/** Recent knockback events inside the history duration, oldest first. */
	private final List<KnockbackEvent> history = new ArrayList<>();
	/** Latest knockback event of the session, or null. */
	private KnockbackEvent lastEvent;
	/** Session counters for the training panel. */
	private int trainingEvents;
	private int trainingKnockbacks;
	private int trainingPushes;
	private int trainingCompared;
	private int trainingMatches;
	/** Cached HUD lines, rebuilt when the analysis refreshes. */
	private List<VelocityOverlay.Line> panelLines = List.of();
	private List<VelocityOverlay.Line> indicatorLines = List.of();
	private boolean indicatorFlash;

	/**
	 * One incoming velocity change before it is turned into a knockback event.
	 */
	private static final class Pending {
		final int tick;
		final Vec3 before;
		Vec3 incoming;
		final boolean onGround;
		final float yaw;
		/** Horizontal factor the server tick applied to this velocity (friction). */
		final double frictionFactor;
		/** True in normal air or ground movement, where the travel values apply. */
		final boolean normalPhysics;
		/** True when the velocity was added as a push (explosion). */
		boolean push;

		Pending(int tick, Vec3 before, Vec3 incoming, boolean onGround, float yaw, double frictionFactor,
				boolean normalPhysics, boolean push) {
			this.tick = tick;
			this.before = before;
			this.incoming = incoming;
			this.onGround = onGround;
			this.yaw = yaw;
			this.frictionFactor = frictionFactor;
			this.normalPhysics = normalPhysics;
			this.push = push;
		}
	}

	public VelocityMod() {
		super(ID, "Velocity", "Detects, measures and visualizes incoming knockback and velocity changes.", ModCategory.COMBAT);
		VelocityEvents.register(this::onIncomingVelocity);
	}

	@Override
	public void onEnable() {
		this.resetSession();
		this.tickCounter = 0;
	}

	@Override
	public void onDisable() {
		this.resetSession();
		this.tickCounter = 0;
	}

	/**
	 * Drops everything measured so far: history, last event, counters, cached
	 * lines and the session's world and player. Safe to call at any time.
	 */
	private void resetSession() {
		this.trackedLevel = null;
		this.trackedPlayer = null;
		this.pending = null;
		this.history.clear();
		this.lastEvent = null;
		this.trainingEvents = 0;
		this.trainingKnockbacks = 0;
		this.trainingPushes = 0;
		this.trainingCompared = 0;
		this.trainingMatches = 0;
		this.panelLines = List.of();
		this.indicatorLines = List.of();
		this.indicatorFlash = false;
	}

	/**
	 * Called by {@link VelocityEvents} right before the game stores an
	 * incoming velocity change on the local player. Several changes before the
	 * next tick are merged into one net change.
	 */
	private void onIncomingVelocity(LocalPlayer player, Vec3 before, Vec3 incoming, boolean push) {
		if (!this.isEnabled()) {
			return;
		}

		Minecraft client = Minecraft.getInstance();

		if (client == null || client.player != player || client.level == null || !player.isAlive()) {
			return;
		}

		if (this.trackedLevel != null && client.level != this.trackedLevel) {
			return;
		}

		if (this.pending != null && this.pending.tick == this.tickCounter) {
			// A motion update right after a push can be the pushed velocity
			// after one server tick of friction and gravity. The push already
			// holds that velocity in full, so the repeat adds nothing.
			if (this.pending.push && !push && isTickTravel(this.pending.incoming, incoming, this.pending)) {
				return;
			}

			this.pending.incoming = incoming;
			this.pending.push = this.pending.push && push;
			return;
		}

		boolean onGround = player.onGround();
		double frictionFactor = AIR_FRICTION;

		if (onGround) {
			BlockPos below = player.getBlockPosBelowThatAffectsMyMovement();
			frictionFactor = player.level().getBlockState(below).getBlock().getFriction() * GROUND_FRICTION;
		}

		boolean normalPhysics = !player.isInWater() && !player.isInLava() && !player.onClimbable()
				&& !player.isFallFlying() && !player.isPassenger() && !player.getAbilities().flying
				&& !player.hasEffect(MobEffects.LEVITATION);

		this.pending = new Pending(this.tickCounter, before, incoming, onGround, player.getYRot(), frictionFactor,
				normalPhysics, push);
	}

	/** True when {@code to} is {@code from} after one tick of vanilla friction and gravity. */
	private static boolean isTickTravel(Vec3 from, Vec3 to, Pending change) {
		if (!change.normalPhysics) {
			return false;
		}

		double x = from.x * change.frictionFactor;
		double y = (from.y - GRAVITY) * DRAG;
		double z = from.z * change.frictionFactor;
		return Math.abs(to.x - x) <= ECHO_TOLERANCE && Math.abs(to.y - y) <= ECHO_TOLERANCE
				&& Math.abs(to.z - z) <= ECHO_TOLERANCE;
	}

	@Override
	public void onTick(Minecraft client) {
		this.tickCounter++;
		LocalPlayer player = client.player;
		ClientLevel level = client.level;

		if (player == null || level == null || !player.isAlive()) {
			// World unloaded, player gone or dead: drop the session so nothing stale survives.
			if (this.trackedLevel != null || this.trackedPlayer != null || this.pending != null
					|| this.lastEvent != null || !this.history.isEmpty()) {
				this.resetSession();
			}

			return;
		}

		if (level != this.trackedLevel || player != this.trackedPlayer) {
			// New world, another dimension or a respawned player: start the session fresh.
			// The first tick after switching the module on keeps a change caught before it.
			if (this.trackedLevel != null || this.trackedPlayer != null) {
				this.resetSession();
			}

			this.trackedLevel = level;
			this.trackedPlayer = player;
			this.refresh(player, client);
		}

		boolean tracking = this.trackHorizontal.get() || this.trackVertical.get();

		if (!tracking) {
			// Both channels are off: stop measuring and drop what was measured.
			this.pending = null;

			if (this.lastEvent != null || !this.history.isEmpty() || this.trainingEvents != 0) {
				this.clearMeasurements();
			}
		} else {
			Pending change = this.pending;
			this.pending = null;

			if (change != null) {
				this.record(change, player);
			}
		}

		if (this.tickCounter % this.updateIntervalTicks() == 0) {
			this.refresh(player, client);
		}
	}

	private void clearMeasurements() {
		this.pending = null;
		this.history.clear();
		this.lastEvent = null;
		this.trainingEvents = 0;
		this.trainingKnockbacks = 0;
		this.trainingPushes = 0;
		this.trainingCompared = 0;
		this.trainingMatches = 0;
		this.panelLines = List.of();
		this.indicatorLines = List.of();
		this.indicatorFlash = false;
	}

	/**
	 * Turns one measured velocity change into a knockback event: computes the
	 * horizontal and vertical parts, the knockback strength and push direction,
	 * the vanilla vertical prediction, repeat chain and the training counters.
	 * Sends the notification when it is on.
	 */
	private void record(Pending change, LocalPlayer player) {
		Vec3 before = change.before;
		Vec3 after = change.incoming;
		double dx = after.x - before.x;
		double dy = after.y - before.y;
		double dz = after.z - before.z;
		double totalChange = Math.sqrt(dx * dx + dy * dy + dz * dz);

		if (!(totalChange >= MIN_CHANGE)) {
			return;
		}

		boolean trackH = this.trackHorizontal.get();
		boolean trackV = this.trackVertical.get();

		// A push (explosion) can be followed by a server motion update that
		// repeats the same velocity after one tick of friction and gravity.
		// That echo is the same knockback, not a new one.
		if (!change.push && change.normalPhysics && this.lastEvent != null && this.lastEvent.push()) {
			int sincePush = change.tick - this.lastEvent.tick();

			if (sincePush >= 0 && sincePush <= PUSH_ECHO_TICKS) {
				double echoH = Math.hypot(after.x / change.frictionFactor, after.z / change.frictionFactor);
				double echoV = after.y / DRAG + GRAVITY;
				boolean sameH = !trackH || Math.abs(echoH - this.lastEvent.receivedHorizontal()) <= ECHO_TOLERANCE;
				boolean sameV = !trackV || Math.abs(echoV - this.lastEvent.receivedVertical()) <= ECHO_TOLERANCE;

				if (sameH && sameV) {
					return;
				}
			}
		}

		// A server motion update can carry the raw knockback velocity, or the
		// velocity after the server's movement tick (friction and gravity
		// applied). Undo that tick for the second form.
		double undoneX = after.x / change.frictionFactor;
		double undoneZ = after.z / change.frictionFactor;
		double undoneY = after.y / DRAG + GRAVITY;
		boolean tickApplied = false;

		if (!change.push && change.normalPhysics) {
			// Pick the form that fits the vanilla vertical knockback rule best.
			// The full velocity vectors are known, so this also works when only
			// one of the two channels is tracked.
			if (verticalResidual(before, change.onGround, undoneX, undoneZ, undoneY)
					< verticalResidual(before, change.onGround, after.x, after.z, after.y)) {
				tickApplied = true;
			}
		}

		double rawX = tickApplied ? undoneX : after.x;
		double rawZ = tickApplied ? undoneZ : after.z;
		double rawY = tickApplied ? undoneY : after.y;
		double beforeHorizontal = 0.0;
		double receivedHorizontal = 0.0;
		double knockbackHorizontal = 0.0;
		double horizontalChange = 0.0;
		double strengthHorizontal = 0.0;
		double pushBearing = 0.0;
		double relativeBearing = 0.0;

		if (trackH) {
			beforeHorizontal = Math.hypot(before.x, before.z);
			receivedHorizontal = Math.hypot(after.x, after.z);
			knockbackHorizontal = Math.hypot(rawX, rawZ);
			horizontalChange = Math.hypot(rawX - before.x, rawZ - before.z);
			// Vanilla knockback sets horizontal velocity to before / 2 - push,
			// so the push vector is the knockback velocity minus half the old one.
			double pushX = rawX - before.x * 0.5;
			double pushZ = rawZ - before.z * 0.5;
			strengthHorizontal = Math.hypot(pushX, pushZ);

			if (strengthHorizontal > 1.0E-6) {
				pushBearing = bearing(pushX, pushZ);
				// Minecraft yaw 0 faces south (+Z), so the facing bearing is yaw + 180.
				relativeBearing = normalize(pushBearing - (change.yaw + 180.0));
			}
		}

		double beforeVertical = 0.0;
		double receivedVertical = 0.0;
		double knockbackVertical = 0.0;
		double verticalChange = 0.0;
		double expectedVertical = Double.NaN;

		if (trackV) {
			beforeVertical = before.y;
			receivedVertical = after.y;
			knockbackVertical = rawY;
			verticalChange = knockbackVertical - beforeVertical;

			if (trackH && change.normalPhysics && !change.push) {
				// Vanilla knockback: on the ground the vertical velocity becomes
				// min(0.4, old / 2 + strength); in the air it stays the same.
				expectedVertical = expectedVertical(before, change.onGround, strengthHorizontal);
			}
		}

		int gapTicks = this.lastEvent == null ? -1 : Math.max(0, change.tick - this.lastEvent.tick());
		int chain = 1;

		if (this.lastEvent != null && gapTicks <= REPEAT_WINDOW_TICKS) {
			chain = this.lastEvent.chain() + 1;
		}

		KnockbackEvent event = new KnockbackEvent(change.tick, trackH, trackV, change.onGround, change.push,
				beforeHorizontal, receivedHorizontal, knockbackHorizontal, horizontalChange, strengthHorizontal,
				pushBearing, relativeBearing, beforeVertical, receivedVertical, knockbackVertical, verticalChange,
				expectedVertical, gapTicks, chain);

		this.lastEvent = event;
		this.history.add(event);
		this.trainingEvents++;

		if (change.push) {
			this.trainingPushes++;
		} else {
			this.trainingKnockbacks++;
		}

		if (event.hasVanillaCheck()) {
			this.trainingCompared++;

			if (event.vanillaMatch()) {
				this.trainingMatches++;
			}
		}

		if (this.notifications.get()) {
			int color = AimbotOverlay.colorFor(this.indicatorColor.get()) & 0xFFFFFF;
			player.displayClientMessage(
					Component.literal(this.notificationText(event)).withStyle(style -> style.withColor(color)), true);
		}
	}

	/** Vanilla knockback rule for the vertical velocity after a hit. */
	private static double expectedVertical(Vec3 before, boolean onGround, double strength) {
		return onGround ? Math.min(VANILLA_VERTICAL_CAP, before.y / 2.0 + strength) : before.y;
	}

	/** Distance between a candidate vertical velocity and the vanilla prediction. */
	private static double verticalResidual(Vec3 before, boolean onGround, double rawX, double rawZ, double rawY) {
		double pushX = rawX - before.x * 0.5;
		double pushZ = rawZ - before.z * 0.5;
		double strength = Math.hypot(pushX, pushZ);
		return Math.abs(rawY - expectedVertical(before, onGround, strength));
	}

	/**
	 * Refreshes the cached HUD lines and drops events that are older than the
	 * history duration. Runs every Update Interval ticks.
	 */
	private void refresh(LocalPlayer player, Minecraft client) {
		int durationTicks = this.historyDurationTicks();
		this.history.removeIf(event -> this.tickCounter - event.tick() > durationTicks);

		Vec3 motion = player.getDeltaMovement();
		boolean trackH = this.trackHorizontal.get();
		boolean trackV = this.trackVertical.get();
		double horizontalSpeed = trackH ? Math.hypot(motion.x, motion.z) : 0.0;
		double verticalSpeed = trackV ? motion.y : 0.0;
		int accent = AimbotOverlay.colorFor(this.indicatorColor.get());
		int horizontalColor = this.horizontalColor();
		int verticalColor = this.verticalColor();

		this.indicatorFlash = this.lastEvent != null && this.tickCounter - this.lastEvent.tick() <= FLASH_TICKS;
		this.indicatorLines = this.buildIndicatorLines(accent, horizontalColor, verticalColor, horizontalSpeed,
				verticalSpeed, trackH, trackV);
		this.panelLines = this.buildPanelLines(client, accent, horizontalColor, verticalColor, horizontalSpeed,
				verticalSpeed, trackH, trackV);
	}

	private List<VelocityOverlay.Line> buildIndicatorLines(int accent, int horizontalColor, int verticalColor,
			double horizontalSpeed, double verticalSpeed, boolean trackH, boolean trackV) {
		List<VelocityOverlay.Line> lines = new ArrayList<>();
		KnockbackEvent last = this.lastEvent;

		if (this.indicatorFlash && last != null) {
			if (this.showStrength.get() && this.knockbackStrength.get() && last.hasAnyChannel()) {
				lines.add(new VelocityOverlay.Line((last.push() ? "Push " : "Knockback ") + formatStrength(last), accent));
			}

			if (this.showDirectionIndicator.get() && this.knockbackDirection.get() && last.hasHorizontal()) {
				lines.add(new VelocityOverlay.Line("Dir: " + last.compassShort() + " (" + last.relativeShort() + ")", accent));
			}
		}

		if (trackH && this.horizontalVelocityDisplay.get()) {
			lines.add(new VelocityOverlay.Line(String.format(Locale.ROOT, "H %.2f b/t", horizontalSpeed), horizontalColor));
		}

		if (trackV && this.verticalVelocityDisplay.get()) {
			lines.add(new VelocityOverlay.Line(String.format(Locale.ROOT, "V %+.2f b/t", verticalSpeed), verticalColor));
		}

		return lines;
	}

	private List<VelocityOverlay.Line> buildPanelLines(Minecraft client, int accent, int horizontalColor,
			int verticalColor, double horizontalSpeed, double verticalSpeed, boolean trackH, boolean trackV) {
		List<VelocityOverlay.Line> lines = new ArrayList<>();
		boolean trainingHere = this.trainingMode.get() && client.hasSingleplayerServer();

		lines.add(new VelocityOverlay.Line(trainingHere ? "Velocity - Training" : "Velocity", accent));

		if (!trackH && !trackV) {
			lines.add(new VelocityOverlay.Line("Velocity tracking: off", WAIT));
			lines.add(new VelocityOverlay.Line("Turn on horizontal or vertical tracking.", DIM));
			return lines;
		}

		if (trainingHere) {
			this.addTrainingLines(lines, accent, horizontalColor, verticalColor, horizontalSpeed, verticalSpeed, trackH,
					trackV);
		} else {
			if (this.trainingMode.get()) {
				lines.add(new VelocityOverlay.Line("Training needs singleplayer", WAIT));
			}

			this.addNormalLines(lines, horizontalColor, verticalColor, horizontalSpeed, verticalSpeed, trackH, trackV);
		}

		return lines;
	}

	/**
	 * Lines of the normal Velocity HUD panel.
	 */
	private void addNormalLines(List<VelocityOverlay.Line> lines, int horizontalColor, int verticalColor,
			double horizontalSpeed, double verticalSpeed, boolean trackH, boolean trackV) {
		KnockbackEvent last = this.lastEvent;
		this.addVelocityLines(lines, horizontalColor, verticalColor, horizontalSpeed, verticalSpeed, trackH, trackV);

		if (this.knockbackStrength.get()) {
			if (last == null) {
				lines.add(new VelocityOverlay.Line("Last Knockback: none yet", DIM));
			} else {
				lines.add(new VelocityOverlay.Line("Last Knockback: " + formatStrength(last), TEXT));
			}
		}

		if (this.knockbackDirection.get()) {
			if (last == null) {
				lines.add(new VelocityOverlay.Line("Direction: none yet", DIM));
			} else if (last.hasHorizontal()) {
				lines.add(new VelocityOverlay.Line("Direction: " + last.directionLabel(), TEXT));
			}
		}

		if (last != null) {
			if (trackH && last.hasHorizontal()) {
				lines.add(new VelocityOverlay.Line(String.format(Locale.ROOT, "Last Change H: %.2f b/t", last.horizontalChange()),
						horizontalColor));
			}

			if (trackV && last.hasVertical()) {
				lines.add(new VelocityOverlay.Line(String.format(Locale.ROOT, "Last Change V: %+.2f b/t", last.verticalChange()),
						verticalColor));
			}

			lines.add(new VelocityOverlay.Line(repeatedText(last), last.repeated() ? WAIT : MUTED));
		}

		if (last == null) {
			lines.add(new VelocityOverlay.Line("Time Since Knockback: none yet", DIM));
		} else {
			lines.add(new VelocityOverlay.Line("Time Since Knockback: " + this.ageText(last), TEXT));
		}

		if (this.knockbackHistory.get()) {
			this.addHistoryLines(lines);
		}
	}

	/**
	 * Lines of the singleplayer training panel: session counters and the last
	 * knockback before and after, compared with the vanilla formula.
	 */
	private void addTrainingLines(List<VelocityOverlay.Line> lines, int accent, int horizontalColor, int verticalColor,
			double horizontalSpeed, double verticalSpeed, boolean trackH, boolean trackV) {
		KnockbackEvent last = this.lastEvent;
		this.addVelocityLines(lines, horizontalColor, verticalColor, horizontalSpeed, verticalSpeed, trackH, trackV);

		lines.add(new VelocityOverlay.Line("Events: " + this.trainingEvents + "   Knockbacks: " + this.trainingKnockbacks
				+ "   Pushes: " + this.trainingPushes, TEXT));

		if (this.trainingCompared > 0) {
			lines.add(new VelocityOverlay.Line("Vanilla matches: " + this.trainingMatches + " of " + this.trainingCompared,
					this.trainingMatches == this.trainingCompared ? GOOD : TEXT));
		}

		if (last == null) {
			lines.add(new VelocityOverlay.Line("Knockback: none yet", DIM));
			lines.add(new VelocityOverlay.Line("Let a mob hit you or blow up TNT near you.", DIM));
			return;
		}

		lines.add(new VelocityOverlay.Line("Last Knockback: " + this.ageText(last), MUTED));
		lines.add(new VelocityOverlay.Line("Trigger: " + (last.push() ? "Push" : "Knockback"), TEXT));
		lines.add(new VelocityOverlay.Line("Before: " + velocityPair(last.hasHorizontal(), last.hasVertical(),
				last.beforeHorizontal(), last.beforeVertical()), TEXT));
		lines.add(new VelocityOverlay.Line("Knockback: " + velocityPair(last.hasHorizontal(), last.hasVertical(),
				last.knockbackHorizontal(), last.knockbackVertical()), TEXT));
		lines.add(new VelocityOverlay.Line("Change: " + velocityPair(last.hasHorizontal(), last.hasVertical(),
				last.horizontalChange(), last.verticalChange()), TEXT));
		lines.add(new VelocityOverlay.Line("Received: " + velocityPair(last.hasHorizontal(), last.hasVertical(),
				last.receivedHorizontal(), last.receivedVertical()), MUTED));

		if (last.hasVanillaCheck()) {
			lines.add(new VelocityOverlay.Line(
					String.format(Locale.ROOT, "Expected V (vanilla): %+.2f b/t", last.expectedVertical()), MUTED));
			lines.add(new VelocityOverlay.Line(
					String.format(Locale.ROOT, "Actual V: %+.2f b/t", last.knockbackVertical()), TEXT));

			if (last.vanillaMatch()) {
				lines.add(new VelocityOverlay.Line("Result: Matches vanilla", GOOD));
			} else {
				lines.add(new VelocityOverlay.Line(
						String.format(Locale.ROOT, "Result: Differs by %+.2f b/t", last.verticalResidual()), WAIT));
			}
		}

		lines.add(new VelocityOverlay.Line(repeatedText(last), last.repeated() ? WAIT : MUTED));

		if (this.knockbackHistory.get()) {
			this.addHistoryLines(lines);
		}
	}

	private void addVelocityLines(List<VelocityOverlay.Line> lines, int horizontalColor, int verticalColor,
			double horizontalSpeed, double verticalSpeed, boolean trackH, boolean trackV) {
		if (trackH && this.horizontalVelocityDisplay.get()) {
			lines.add(new VelocityOverlay.Line(
					String.format(Locale.ROOT, "Horizontal Velocity: %.2f b/t", horizontalSpeed), horizontalColor));
		}

		if (trackV && this.verticalVelocityDisplay.get()) {
			lines.add(new VelocityOverlay.Line(
					String.format(Locale.ROOT, "Vertical Velocity: %+.2f b/t", verticalSpeed), verticalColor));
		}
	}

	private void addHistoryLines(List<VelocityOverlay.Line> lines) {
		lines.add(new VelocityOverlay.Line("History:", MUTED));

		if (this.history.isEmpty()) {
			lines.add(new VelocityOverlay.Line("  none yet", DIM));
			return;
		}

		int shown = 0;

		for (int index = this.history.size() - 1; index >= 0 && shown < HISTORY_LINES; index--, shown++) {
			KnockbackEvent event = this.history.get(index);
			lines.add(new VelocityOverlay.Line("  " + this.historyLine(event), event.repeated() ? WAIT : TEXT));
		}
	}

	/**
	 * One compact history line: age, strength, direction and repeat count.
	 */
	private String historyLine(KnockbackEvent event) {
		StringBuilder text = new StringBuilder(String.format(Locale.ROOT, "-%.1fs", this.ageSeconds(event)));

		if (this.knockbackStrength.get() && event.hasAnyChannel()) {
			text.append("  ").append(formatStrength(event));
		}

		if (this.knockbackDirection.get() && event.hasHorizontal()) {
			text.append("  ").append(event.compassShort()).append(" (").append(event.relativeShort()).append(')');
		}

		if (event.repeated()) {
			text.append("  x").append(event.chain());
		}

		return text.toString();
	}

	private String notificationText(KnockbackEvent event) {
		StringBuilder text = new StringBuilder(event.push() ? "Push" : "Knockback");

		if (this.knockbackStrength.get() && event.hasAnyChannel()) {
			text.append(' ').append(formatStrength(event));
		}

		if (this.knockbackDirection.get() && event.hasHorizontal()) {
			text.append("  ").append(event.directionLabel());
		}

		if (text.indexOf(" ") < 0) {
			text.append(" detected");
		}

		return text.toString();
	}

	private static String formatStrength(KnockbackEvent event) {
		return String.format(Locale.ROOT, "%.2f b/t", event.strength());
	}

	private static String repeatedText(KnockbackEvent event) {
		return event.repeated() ? "Repeated: Yes (" + event.chain() + " in a row)" : "Repeated: No";
	}

	/**
	 * "H 0.40  V +0.36 b/t" with only the tracked channels; the vertical value
	 * is always signed so up and down are clear.
	 */
	private static String velocityPair(boolean horizontal, boolean vertical, double horizontalValue,
			double verticalValue) {
		if (horizontal && vertical) {
			return String.format(Locale.ROOT, "H %.2f  V %+.2f b/t", horizontalValue, verticalValue);
		}

		if (horizontal) {
			return String.format(Locale.ROOT, "H %.2f b/t", horizontalValue);
		}

		return String.format(Locale.ROOT, "V %+.2f b/t", verticalValue);
	}

	private int ageTicks(KnockbackEvent event) {
		return Math.max(0, this.tickCounter - event.tick());
	}

	private double ageSeconds(KnockbackEvent event) {
		return this.ageTicks(event) / TICKS_PER_SECOND;
	}

	private String ageText(KnockbackEvent event) {
		if (this.ageTicks(event) <= 1) {
			return "just now";
		}

		return String.format(Locale.ROOT, "%.1f s ago", this.ageSeconds(event));
	}

	private int updateIntervalTicks() {
		return (int) Math.round(this.updateInterval.get());
	}

	private int historyDurationTicks() {
		return (int) Math.round(this.historyDuration.get() * TICKS_PER_SECOND);
	}

	private int horizontalColor() {
		return AimbotOverlay.colorFor(this.velocityColorPart(0));
	}

	private int verticalColor() {
		return AimbotOverlay.colorFor(this.velocityColorPart(1));
	}

	private String velocityColorPart(int index) {
		String[] parts = this.velocityColors.get().split(" / ");

		if (parts.length == 2) {
			return parts[index];
		}

		return index == 0 ? DEFAULT_HORIZONTAL_COLOR : DEFAULT_VERTICAL_COLOR;
	}

	/**
	 * Compass bearing of a horizontal vector in degrees: 0 = north (-Z),
	 * 90 = east (+X), 180 = south (+Z), 270 = west (-X).
	 */
	private static double bearing(double x, double z) {
		return normalize(Math.toDegrees(Math.atan2(x, -z)));
	}

	private static double normalize(double degrees) {
		double value = degrees % 360.0;
		return value < 0.0 ? value + 360.0 : value;
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || client.screen != null || this.trackedPlayer != player) {
			return;
		}

		int accent = AimbotOverlay.colorFor(this.indicatorColor.get());

		if (this.showIndicator.get()) {
			VelocityOverlay.drawIndicator(graphics, client.font, graphics.guiWidth(),
					graphics.guiHeight(), this.indicatorPosition.get(), this.indicatorLines, accent, this.indicatorFlash);
		}

		if (this.showInfo.get() || this.trainingMode.get()) {
			VelocityOverlay.drawPanel(graphics, client.font, graphics.guiWidth(),
					graphics.guiHeight(), this.panelLines, this.hudBackground.get(), this.hudCorner.get(), accent);
		}
	}
}
