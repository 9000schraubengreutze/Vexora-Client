package com.example.customclient.mod.builtin;

import java.util.List;

import com.example.customclient.CustomClient;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

/**
 * Movement mod: Jesus / WaterWalk. Walk on water and lava instead of sinking.
 *
 * <p>Jesus finds the liquid surface under your feet with the game's own fluid
 * heights and collision shapes: the highest block of a walkable liquid in the
 * column under your centre, at any depth below the top block. Still water,
 * flowing water at every level and lava all work. Water is used while Water
 * Walk is on, lava while Lava Walk is on, and each works without the other.
 *
 * <p>Modes:
 * <ul>
 * <li><b>Solid</b> (default): the liquid surface works like a solid floor. Your
 * feet are held on the surface with the game's ground state, so you walk,
 * sprint (also diagonally), step up onto a shore and jump with Space exactly
 * as on land. It never bounces.</li>
 * <li><b>Bounce</b>: every contact with the surface gives a small upward
 * impulse of Bounce Strength, so you skip across the liquid with air control.
 * With Bounce off, the surface just stops your fall and you float on it
 * without ground movement; at a shore you step up like in Solid.</li>
 * <li><b>Vanilla</b>: you float a little under the surface and move with
 * Minecraft's own water movement: water acceleration, drag, diagonal handling
 * and the game's hop out of the water onto a shore. It never bounces. Lava is
 * never floated in, because under its surface is the lava box itself: lava is
 * held the Solid way, on the clearance above the surface.</li>
 * <li><b>Custom</b>: Solid walking plus the Bounce switch: with Bounce on,
 * every landing on the surface bounces you back up with Bounce Strength while
 * you keep ground movement; with Bounce off it is the same as Solid.</li>
 * </ul>
 *
 * <p>Prevent Sinking (default on) stops downward movement at the surface: a
 * fall ends on the surface, a walk off a bank lands on it, and below the
 * surface in the liquid Jesus lifts you back up to it. With Prevent Sinking
 * off, the surface does not stop downward movement: you sink into the liquid
 * like in normal water, Solid, Vanilla and Custom do nothing, and Bounce still
 * adds its impulse when you fall through the surface. Require Movement makes
 * Jesus act only while you move: a movement key is held or you still slide
 * with some speed.
 *
 * <p>The feet are held exactly on the water surface. At that height the game's
 * fluid check does not count the player as being in the liquid, so the game's
 * air and ground movement runs; the held ground state gives ground friction,
 * sprinting and jumping. For lava the feet are held a small clearance above
 * the lava surface, so on the client the feet stay out of the lava box and
 * the fire overlay stays off. A fall onto a surface is cut to end exactly on
 * it in {@code PlayerTravelMixin} before the game moves you, so the feet never
 * go under the surface and the game's liquid movement never starts.
 *
 * <p>Lava limit in Minecraft 1.21.11: the server simulates the player's fall
 * itself every tick, with its own motion and its own move. In singleplayer and
 * on a 1.21.11 server that simulation can end a tick with the player inside the
 * lava box, below the clearance the client holds. In Creative this does no
 * harm. In Survival the server then sets the player on fire and deals lava
 * damage (Fire Resistance prevents the damage), so on lava Lava Walk keeps you
 * on the surface and carries you across, but it is not a guarantee against
 * lava damage outside Creative or Fire Resistance.
 *
 * <p>Compatibility: while Fly or Glide is on, Jesus does nothing, so two mods
 * never move the player at once. AutoSprint, Spider, Bunny Hop and LongJump
 * work as usual on the surface. Riding, ladders and vines, real flight, an
 * Elytra and a Riptide spin are left to the game, and so is Spectator mode.
 * Turning Jesus off gives back normal liquid physics at once. On a multiplayer
 * server Jesus changes only your own client-side movement and works only as
 * far as the server accepts the movement; many servers treat this as a cheat.
 */
public final class JesusMod extends ClientMod {
	public static final String ID = "jesus";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_MOVEMENT = "Movement";

	private static final String MODE_SOLID = "Solid";
	private static final String MODE_BOUNCE = "Bounce";
	private static final String MODE_VANILLA = "Vanilla";
	private static final String MODE_CUSTOM = "Custom";

	/** How far under the liquid surface the feet float in Vanilla mode, in blocks. */
	private static final double FLOAT_DEPTH = 0.10;
	/** In Vanilla mode, feet this far or less under the float height still count as at the surface. */
	private static final double FLOAT_BAND = 0.05;
	/** Upward speed used to bring the player back to the surface from below it, blocks per tick. */
	private static final double RISE_SPEED = 0.12;
	/** An upward speed at or above this means the game's own hop out of the water: the rise is left alone. */
	private static final double JUMP_OUT_SPEED = 0.20;
	/** Height kept above a lava surface, so the client's feet stay clear of the lava box. */
	private static final double LAVA_CLEARANCE = 0.02;
	/** The feet count as touching the surface when they are at most this far above it. */
	private static final double CONTACT_TOLERANCE = 0.02;
	/** How many blocks below the feet the surface search looks for the top liquid block. */
	private static final int SCAN_DOWN = 4;
	/** How many liquid blocks above the feet the rescue looks for the top of the liquid column. */
	private static final int RESCUE_SCAN_UP = 16;
	/** Horizontal speed above this counts as still moving for Require Movement, blocks per tick. */
	private static final double MOVING_SPEED = 0.02;
	/** Small distance used for "is at the surface" checks, in blocks. */
	private static final double EPSILON = 1.0E-4;

	// ----- General -----
	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Jesus",
			"Turn Jesus on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Mode",
			"Solid: the liquid surface works like a solid floor: walk, sprint and jump on it like on the ground; no "
					+ "bounce. Bounce: every contact with the surface gives the upward impulse of Bounce Strength and "
					+ "you cross with air control; with Bounce off the surface just stops your fall and holds you, and "
					+ "at a shore you step up. "
					+ "Vanilla: you float at the surface in the water and move with the game's own water movement: "
					+ "swim speed, drag and the game's hop onto a shore; no bounce. On lava you are not floated in: "
					+ "lava is held the Solid way, on the clearance above the surface. Custom: Solid walking plus the "
					+ "Bounce switch: with Bounce on every landing on the surface bounces you back up with Bounce "
					+ "Strength; with Bounce off it is the same as Solid.",
			List.of(MODE_SOLID, MODE_BOUNCE, MODE_VANILLA, MODE_CUSTOM), MODE_SOLID), GROUP_GENERAL);
	private final BooleanSetting waterWalk = this.add(new BooleanSetting(
			"water_walk", "Water Walk",
			"ON: Jesus works on water: still water and flowing water at any depth and at every water level. OFF: "
					+ "water is left to the game, so you sink and swim in it as usual.",
			true), GROUP_GENERAL);
	private final BooleanSetting lavaWalk = this.add(new BooleanSetting(
			"lava_walk", "Lava Walk",
			"ON: Jesus works on lava the same way as on water. OFF: lava is left to the game. Lava Walk works "
					+ "without Water Walk, and Water Walk without Lava Walk.",
			false), GROUP_GENERAL);
	private final BooleanSetting requireMovement = this.add(new BooleanSetting(
			"require_movement", "Require Movement",
			"ON: Jesus only acts while you move: a movement key (W, A, S or D) is held or you still slide with some "
					+ "speed. When you stand still, the liquid is left to the game and you sink. OFF: Jesus also "
					+ "holds you when you stand still.",
			false), GROUP_GENERAL);
	private final BooleanSetting preventSinking = this.add(new BooleanSetting(
			"prevent_sinking", "Prevent Sinking",
			"ON: the liquid surface stops downward movement, so you cannot sink. Fall, walk and jump on it as "
					+ "usual. If you are below the surface in the liquid, Jesus lifts you back to the surface. OFF: "
					+ "the surface does not stop downward movement: you go under and sink like in normal liquid. "
					+ "Then Solid, Vanilla and Custom do nothing, and Bounce still adds its impulse when you fall "
					+ "through the surface.",
			true), GROUP_GENERAL);

	// ----- Movement -----
	private final BooleanSetting bounce = this.add(new BooleanSetting(
			"bounce", "Bounce",
			"ON: the upward bounce is on. In Bounce mode and in Custom every contact with the liquid surface gives "
					+ "the upward impulse of Bounce Strength. OFF: no impulse: in Bounce mode the surface just stops "
					+ "your fall and holds you, and Custom is the same as Solid. Solid and Vanilla never bounce.",
			true), GROUP_MOVEMENT);
	private final NumberSetting bounceStrength = this.add(new NumberSetting(
			"bounce_strength", "Bounce Strength",
			"The upward impulse of a bounce, in blocks per tick. The game's own jump is 0.42; 0.20 gives a hop of "
					+ "about a third of a block, 0.50 a hop of about 1.7 blocks. Used in Bounce mode and in Custom "
					+ "with Bounce on.",
			0.10, 0.50, 0.05, 0.20), GROUP_MOVEMENT);

	/** The mod instance, for the travel hook the mixin calls. */
	private static JesusMod instance;

	/** Feet height at the end of the last tick: where the player starts this tick. */
	private double prevFeetY;
	/** Player this state belongs to, so a respawn or a new player starts fresh. */
	private LocalPlayer trackedPlayer;
	/** Level this state belongs to, so a world change starts fresh. */
	private ClientLevel trackedLevel;
	/** Reused position for the block lookups, so a tick does not allocate a BlockPos for every block. */
	private final BlockPos.MutableBlockPos scratchPos = new BlockPos.MutableBlockPos();

	public JesusMod() {
		super(ID, "Jesus / WaterWalk", "Walk on water and lava. Solid, Bounce, Vanilla and Custom modes.",
				ModCategory.MOVEMENT);
		instance = this;
	}

	@Override
	public void onEnable() {
		this.forget();
	}

	@Override
	public void onDisable() {
		this.forget();
	}

	/**
	 * Drops the tracked player and level, so the next tick starts clean with no old height left over.
	 */
	private void forget() {
		this.trackedPlayer = null;
		this.trackedLevel = null;
		this.prevFeetY = 0.0;
	}

	@Override
	public void onTick(Minecraft client) {
		LocalPlayer player = client.player;

		if (player == null || client.level == null || !player.isAlive()) {
			// World unloaded, player gone or dead: drop the state. A new player or world starts clean.
			this.forget();
			return;
		}

		this.track(player, client.level);

		if (this.canAct(player)) {
			String mode = this.mode.get();

			if (MODE_VANILLA.equals(mode)) {
				this.tickVanilla(player);
			} else {
				this.tickWalk(player, mode);
			}
		}

		// Where the player starts the next tick: the reference for "came from above the surface".
		this.prevFeetY = player.getY();
	}

	/**
	 * Start of the tick, before the game moves the player for this tick: cuts the downward speed of a
	 * fall so the move ends exactly on the held surface instead of going under it.
	 *
	 * <p>Called by {@code PlayerTravelMixin} at the head of {@code Player.travel} for the local player.
	 * This runs for every mode that holds the surface (Solid, Bounce, Vanilla and Custom with Prevent
	 * Sinking on, while the mod is enabled and the selected liquid is switched on). When the move would
	 * take the feet below the held height, the vertical speed is set so the feet land exactly on it. The
	 * feet then never go under the surface, so the game's liquid movement does not start and the client's
	 * feet stay out of the lava box (the server still simulates the fall itself on lava; see the class
	 * description). In every other case nothing changes and vanilla travel runs unchanged.
	 */
	public static void beforeTravel(LocalPlayer player) {
		JesusMod mod = instance;

		if (mod == null || !mod.isEnabled() || !mod.canAct(player) || !mod.preventSinking.get()) {
			return; // not holding the surface: vanilla travel
		}

		Vec3 delta = player.getDeltaMovement();

		if (delta.y >= 0.0) {
			return; // rising or not moving vertically: nothing to cut
		}

		double feetY = player.getY();
		JesusSurface surface = mod.findSurfaceBelow(player, feetY);

		if (surface == null) {
			return; // no walkable liquid under the player
		}

		double heldHeight = heldHeight(surface, mod.mode.get());

		if (feetY >= heldHeight - EPSILON && feetY + delta.y < heldHeight && canStandAt(player, heldHeight)) {
			// The move would end below the held height: cut the downward speed so the move ends on it.
			player.setDeltaMovement(delta.x, heldHeight - feetY, delta.z);
		}
	}

	/**
	 * One tick of Solid, Bounce and Custom on the walkable liquid surface under the player.
	 */
	private void tickWalk(LocalPlayer player, String mode) {
		boolean holding = this.preventSinking.get();
		boolean bounceMode = MODE_BOUNCE.equals(mode);
		boolean bounceOn = this.bounce.get();
		boolean bounceHit = bounceOn && (bounceMode || MODE_CUSTOM.equals(mode));
		double strength = this.bounceStrength.get();
		double feetY = player.getY();
		Vec3 delta = player.getDeltaMovement();
		JesusSurface surface = this.findSurfaceBelow(player, feetY);

		if (surface == null) {
			if (holding) {
				this.rescue(player, 0.0);
			}

			return;
		}

		double top = surface.top;

		if (feetY <= top + CONTACT_TOLERANCE && this.prevFeetY >= top - EPSILON && delta.y <= 0.0) {
			// Contact: at the surface and coming from above it, or held there. Land, bounce or hold.
			if (holding) {
				// Solid and Custom stand on the surface like on the ground (onGround); Bounce keeps air control, and
				// takes the ground state only while a block is in the way, so it can step up onto a shore.
				this.holdAt(player, top, bounceHit ? strength : 0.0, !bounceMode || player.horizontalCollision);
			} else if (bounceHit) {
				// Prevent Sinking off: the surface does not hold you, but a bounce still fires as you fall through it.
				player.setDeltaMovement(delta.x, strength, delta.z);
				player.resetFallDistance();
			}

			return;
		}

		if (holding && feetY < top - 1.0E-3) {
			// Below the surface in the liquid: rise back to it.
			this.riseTo(player, top, feetY);
		}
	}

	/**
	 * One tick of Vanilla mode: float a little under the water surface and let Minecraft's own water movement
	 * move the player (water acceleration, drag, diagonals and the game's hop out onto a shore). Lava is
	 * never floated in, because under the lava surface is the lava box itself: on lava the Solid walk runs.
	 */
	private void tickVanilla(LocalPlayer player) {
		if (!this.preventSinking.get()) {
			return; // Prevent Sinking off: normal vanilla swimming, diving and sinking
		}

		double feetY = player.getY();
		Vec3 delta = player.getDeltaMovement();
		JesusSurface surface = this.findSurfaceBelow(player, feetY);

		if (surface == null) {
			this.rescue(player, FLOAT_DEPTH);
			return;
		}

		if (surface.lava()) {
			this.tickWalk(player, MODE_SOLID);
			return;
		}

		double top = surface.top();

		if (feetY > top + CONTACT_TOLERANCE) {
			return; // in the air above the surface
		}

		if (delta.y >= JUMP_OUT_SPEED) {
			return; // leaving the water: the game's own hop onto a shore
		}

		double target = heldHeight(surface, MODE_VANILLA);

		if (feetY >= target - FLOAT_BAND) {
			// At the surface: hold the float depth. The game's water movement still runs every tick on top of this.
			this.holdAt(player, target, 0.0, false);
			return;
		}

		// Below the float depth in the liquid: rise back to it.
		this.riseTo(player, target, feetY);
	}

	/**
	 * Height at which the feet are held for a surface in the given mode: in Vanilla mode water is floated in
	 * FLOAT_DEPTH under the surface; lava is never floated in, because that would put the feet inside the lava
	 * box. In every other case the feet rest on the surface top (which includes the lava clearance).
	 */
	private static double heldHeight(JesusSurface surface, String mode) {
		return MODE_VANILLA.equals(mode) && !surface.lava() ? surface.top() - FLOAT_DEPTH : surface.top();
	}

	/**
	 * Holds the player on the surface: snaps the feet to {@code holdY}, sets the vertical speed to
	 * {@code liftY} (0 to stand or float, Bounce Strength to bounce) and sets the ground flag (Solid and
	 * Custom stand like on the ground; Bounce and Vanilla do not). Does nothing when a block is in the
	 * way at that height.
	 */
	private void holdAt(LocalPlayer player, double holdY, double liftY, boolean onGround) {
		if (!canStandAt(player, holdY)) {
			return; // a ceiling or block in the way: leave the liquid physics alone
		}

		Vec3 delta = player.getDeltaMovement();
		setFeet(player, holdY);
		player.setDeltaMovement(delta.x, liftY, delta.z);
		player.setOnGround(onGround);
		player.resetFallDistance();
	}

	/**
	 * Brings the feet from below the surface up to {@code target}. Far below it rises at RISE_SPEED; within
	 * one step it snaps to the target, so the player arrives exactly on the held height without jumping
	 * past it.
	 */
	private void riseTo(LocalPlayer player, double target, double feetY) {
		double gap = target - feetY;

		if (gap <= 0.0) {
			return;
		}

		Vec3 delta = player.getDeltaMovement();

		if (gap <= RISE_SPEED) {
			if (canStandAt(player, target)) {
				setFeet(player, target);
				player.setDeltaMovement(delta.x, 0.0, delta.z);
				player.resetFallDistance();
			}

			return;
		}

		player.setDeltaMovement(delta.x, RISE_SPEED, delta.z);
	}

	/**
	 * Brings the player back up to the surface from below it: finds the top of the walkable liquid column
	 * the player's feet are in and rises to {@code floatDepth} under that top for water, or to the top for
	 * lava (lava is never floated in). Does nothing when the feet are not in a walkable liquid, or when the
	 * column is very tall (deep water or a falling column).
	 */
	private void rescue(LocalPlayer player, double floatDepth) {
		JesusSurface surface = this.columnTopAbove(player);

		if (surface == null) {
			return;
		}

		this.riseTo(player, surface.top() - (surface.lava() ? 0.0 : floatDepth), player.getY());
	}

	/**
	 * Top of the walkable liquid column the player's feet are in: the highest block of the same liquid above
	 * the feet block, plus its fluid height (plus the lava clearance for lava). Null when the feet block is
	 * not a walkable liquid, or when the column is taller than RESCUE_SCAN_UP blocks.
	 */
	private JesusSurface columnTopAbove(LocalPlayer player) {
		Level level = player.level();
		int bx = Mth.floor(player.getX());
		int bz = Mth.floor(player.getZ());
		int y = Mth.floor(player.getY());
		BlockPos.MutableBlockPos pos = this.scratchPos;
		FluidState state = level.getFluidState(pos.set(bx, y, bz));

		if (!this.isWalkable(state)) {
			return null;
		}

		int steps = 0;

		while (steps < RESCUE_SCAN_UP && level.getFluidState(pos.set(bx, y + 1, bz)).is(state.getType())) {
			y++;
			steps++;
		}

		if (steps >= RESCUE_SCAN_UP) {
			return null; // very tall column, or a falling column of water: leave the liquid physics alone
		}

		FluidState topState = level.getFluidState(pos.set(bx, y, bz));
		boolean lava = topState.is(FluidTags.LAVA);
		return new JesusSurface(y + topState.getHeight(level, pos) + (lava ? LAVA_CLEARANCE : 0.0), lava);
	}

	/**
	 * Finds the walkable liquid surface at or below the player's feet, in the column under the player's
	 * centre. Scans down from the feet block: the first block that is a walkable liquid with no more of
	 * the same liquid above it is the top of the liquid column. Its height is the block height plus the
	 * fluid height from the game (so still water and flowing water at every level give their real
	 * surface); for lava LAVA_CLEARANCE is added on top, so the feet stay out of the lava box.
	 * Returns null when there is no walkable liquid in the scanned blocks.
	 */
	private JesusSurface findSurfaceBelow(LocalPlayer player, double feetY) {
		Level level = player.level();
		int bx = Mth.floor(player.getX());
		int bz = Mth.floor(player.getZ());
		int startY = Mth.floor(feetY);
		BlockPos.MutableBlockPos pos = this.scratchPos;

		for (int y = startY; y >= startY - SCAN_DOWN; y--) {
			pos.set(bx, y, bz);
			FluidState state = level.getFluidState(pos);

			if (state.isEmpty() || !(state.is(FluidTags.WATER) || state.is(FluidTags.LAVA))) {
				continue; // no liquid here: look further down
			}

			if (level.getFluidState(pos.above()).is(state.getType())) {
				continue; // more of the same liquid above: not the top of the column
			}

			if (!this.isWalkable(state)) {
				return null; // the liquid at the top of this column is switched off: leave it to the game
			}

			double top = y + state.getHeight(level, pos);
			boolean lava = state.is(FluidTags.LAVA);

			if (lava) {
				top += LAVA_CLEARANCE;
			}

			return new JesusSurface(top, lava);
		}

		return null;
	}

	/**
	 * True for a liquid the current settings let Jesus walk on: water with Water Walk on, lava with Lava
	 * Walk on.
	 */
	private boolean isWalkable(FluidState state) {
		if (state.isEmpty()) {
			return false;
		}

		if (state.is(FluidTags.WATER)) {
			return this.waterWalk.get();
		}

		return state.is(FluidTags.LAVA) && this.lavaWalk.get();
	}

	/**
	 * True when Jesus may touch the player this tick.
	 */
	private boolean canAct(LocalPlayer player) {
		if (!this.isEnabled() || player == null || !player.isAlive() || player.isSpectator()) {
			return false;
		}

		if (CustomClient.isModActive(FlyMod.ID) || CustomClient.isModActive(GlideMod.ID)) {
			// Fly and Glide move the player themselves while they are on: Jesus stays off, so two mods never
			// fight over the same velocity.
			return false;
		}

		if (player.isPassenger() || player.onClimbable() || player.getAbilities().flying || player.isFallFlying()
				|| player.isAutoSpinAttack()) {
			// Riding, on a ladder or vine, in real flight, on an Elytra or in a Riptide spin: the game moves you.
			return false;
		}

		return !this.requireMovement.get() || isMoving(player);
	}

	/**
	 * True while the player moves: a movement key is held, or the player still slides with some speed.
	 */
	private static boolean isMoving(LocalPlayer player) {
		Vec2 move = player.input.getMoveVector();

		if (move.x != 0.0F || move.y != 0.0F) {
			return true;
		}

		Vec3 delta = player.getDeltaMovement();
		return delta.x * delta.x + delta.z * delta.z > MOVING_SPEED * MOVING_SPEED;
	}

	/**
	 * Starts fresh after a respawn, a world change or a new player, so no old height is carried over.
	 */
	private void track(LocalPlayer player, ClientLevel level) {
		if (player != this.trackedPlayer || level != this.trackedLevel) {
			this.trackedPlayer = player;
			this.trackedLevel = level;
			this.prevFeetY = player.getY();
		}
	}

	/**
	 * True when the player's box does not collide with any block at {@code y}.
	 */
	private static boolean canStandAt(LocalPlayer player, double y) {
		AABB box = player.getBoundingBox();
		return player.level().noCollision(player, box.move(0.0, y - box.minY, 0.0));
	}

	/**
	 * Puts the player's feet at {@code y}, x and z unchanged.
	 */
	private static void setFeet(LocalPlayer player, double y) {
		player.setPos(player.getX(), y, player.getZ());
	}

	/** A walkable liquid surface under the player: {@code top} is the held height on the surface, {@code lava} is true for lava. */
	private record JesusSurface(double top, boolean lava) {
	}
}
