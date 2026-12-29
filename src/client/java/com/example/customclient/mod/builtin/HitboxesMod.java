package com.example.customclient.mod.builtin;

import com.example.customclient.combat.CombatTargets;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;

/**
 * Combat mod: makes target hitboxes larger for your own attacks and aiming,
 * and can draw the expanded hitboxes in the world.
 *
 * <p>The expansion is client-side only: it changes the bounding box this
 * client uses for target picking (crosshair pick, attack ray and aim helpers).
 * The server still checks its own reach and the real entity boxes. Show
 * Hitboxes draws the expanded box as a world-space outline, optionally through
 * walls with Through Walls on.
 */
public final class HitboxesMod extends ClientMod {
	public static final String ID = "hitboxes";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_VISUAL = "Visual";
	private static final double RENDER_DISTANCE = 64.0;
	private static HitboxesMod instance;

	private final ModuleEnabledSetting enabledSetting = this.add(new ModuleEnabledSetting(
			"enabled", "Enable Hitboxes",
			"Turn Hitboxes on or off. The card header, the mod row and the hotkey switch the same thing.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);
	private final NumberSetting expand = this.add(new NumberSetting(
			"expand", "Expand Hitboxes",
			"Extra hitbox size in blocks added on every side of target entities for your attacks and aiming. "
					+ "0 keeps the normal hitbox and only shows the outline.",
			0.0, 1.0, 0.05, 0.25, " blocks"), GROUP_GENERAL);
	private final BooleanSetting targetPlayers = this.add(new BooleanSetting(
			"target_players", "Target Players",
			"Expand the hitboxes of other players.", true), GROUP_GENERAL);
	private final BooleanSetting targetMobs = this.add(new BooleanSetting(
			"target_mobs", "Target Mobs",
			"Expand the hitboxes of mobs and animals.", true), GROUP_GENERAL);
	private final BooleanSetting showBoxes = this.add(new BooleanSetting(
			"show_boxes", "Show Hitboxes",
			"Draw the expanded hitboxes as outlines in the world.", true), GROUP_VISUAL);
	private final BooleanSetting throughWalls = this.add(new BooleanSetting(
			"through_walls", "Through Walls",
			"Draw the hitbox outlines on top of blocks, even when the entity is behind cover.", false), GROUP_VISUAL);

	public HitboxesMod() {
		super(ID, "Hitboxes", "Makes target hitboxes larger for your attacks and draws them in the world.",
				ModCategory.COMBAT);
		instance = this;
	}

	/** The registered Hitboxes module while it is on, otherwise null. */
	public static HitboxesMod active() {
		return instance != null && instance.isEnabled() ? instance : null;
	}

	/** Called by {@code EntityHitboxMixin} from {@code Entity.getBoundingBox}. */
	public static AABB expandBox(Entity entity, AABB box) {
		HitboxesMod mod = active();

		if (mod == null || box == null || !mod.isTarget(entity)) {
			return box;
		}

		double amount = mod.expand.get();
		return amount > 0.0 ? box.inflate(amount) : box;
	}

	/**
	 * True for entities this module affects: other living players and, when
	 * enabled, mobs and animals. The local player is never changed.
	 */
	public boolean isTarget(Entity entity) {
		if (entity == null || entity.level() == null || !entity.level().isClientSide()) {
			return false;
		}

		if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isRemoved()
				|| living.isSpectator()) {
			return false;
		}

		Minecraft client = Minecraft.getInstance();

		if (client.player == null || living == client.player || living instanceof LocalPlayer) {
			return false;
		}

		if (living instanceof Player) {
			return this.targetPlayers.get();
		}

		CombatTargets.Kind kind = CombatTargets.kindOf(living);
		return (kind == CombatTargets.Kind.MOB || kind == CombatTargets.Kind.ANIMAL) && this.targetMobs.get();
	}

	public double renderDistance() {
		return RENDER_DISTANCE;
	}

	public boolean showBoxes() {
		return this.showBoxes.get();
	}

	public boolean throughWalls() {
		return this.throughWalls.get();
	}

	public int colorFor(Entity entity) {
		return entity instanceof Player ? 0xFFFF5555 : 0xFFFFD166;
	}
}
