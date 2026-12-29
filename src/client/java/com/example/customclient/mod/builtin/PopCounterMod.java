package com.example.customclient.mod.builtin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * Tracks how many Totems of Undying each player has popped from the vanilla
 * entity status event 35. Counts are stored per player UUID with the last
 * known player name, so name changes and duplicate display names cannot mix
 * entries.
 *
 * <p>Counts reset when a tracked player dies (Reset On Death), when a tracked
 * player disconnects or goes beyond the effective render distance (Reset On
 * Leave), when the local player dies, when the world or dimension changes,
 * when the client disconnects from the world, and when the module turns off.
 * Counts are shown in chat, in an optional HUD list, and as an extra line in
 * Nametags labels while both modules are on.
 */
public final class PopCounterMod extends ClientMod {
	public static final String ID = "pop_counter";

	private static final String GROUP_DISPLAY = "Display";
	private static final String GROUP_BEHAVIOR = "Behavior";
	private static final String GROUP_COLORS = "Colors";

	private static final int DEFAULT_HIGHLIGHT_COLOR = 0xFBBF24;
	private static final int DEFAULT_TEXT_COLOR = 0xF3F4F6;

	/** Upper bound for retained player entries when Reset On Leave is off or players are far away. */
	private static final int MAX_TRACKED_PLAYERS = 512;
	private static final int HUD_MAX_ROWS = 10;
	private static final int HUD_X = 5;
	private static final int HUD_Y = 64;
	private static final int HUD_PADDING_X = 6;
	private static final int HUD_PADDING_Y = 5;
	private static final int HUD_ROW_GAP = 2;
	private static final int HUD_BACKGROUND = 0xB80B0F1A;

	private static volatile PopCounterMod activeInstance;
	private static volatile Rules rules = Rules.INACTIVE;

	private final BooleanSetting showInChat = this.add(new BooleanSetting(
			"show_in_chat", "Show In Chat",
			"Write a chat message with the current pop count when a player pops a Totem of Undying.", true),
			GROUP_DISPLAY);
	private final BooleanSetting showOnHudList = this.add(new BooleanSetting(
			"show_on_hud_list", "Show On HUD List",
			"Show tracked players and their pop counts in a list on your HUD.", true),
			GROUP_DISPLAY);
	private final BooleanSetting showOnNametag = this.add(new BooleanSetting(
			"show_on_nametag", "Show On Nametag",
			"Add a Pops line to Nametags labels of players with at least one pop. Requires the Nametags module.", true),
			GROUP_DISPLAY);

	private final BooleanSetting resetOnDeath = this.add(new BooleanSetting(
			"reset_on_death", "Reset On Death",
			"Remove a player's pop count when that player dies. Your own death always clears all counts.", true),
			GROUP_BEHAVIOR);
	private final BooleanSetting resetOnLeave = this.add(new BooleanSetting(
			"reset_on_leave", "Reset On Leave",
			"Remove a player's pop count when that player disconnects or leaves your effective render distance.", true),
			GROUP_BEHAVIOR);
	private final BooleanSetting includeSelfPops = this.add(new BooleanSetting(
			"include_self_pops", "Include Self Pops",
			"Also count and show Totem pops of your own player.", true),
			GROUP_BEHAVIOR);

	private final ColorSetting highlightColor = this.add(new ColorSetting(
			"highlight_color", "Highlight Color",
			"Color of pop counts, the HUD list title, and the Pops line on standard Nametags labels.", DEFAULT_HIGHLIGHT_COLOR),
			GROUP_COLORS);
	private final ColorSetting textColor = this.add(new ColorSetting(
			"text_color", "Text Color",
			"Color of player names and normal text in chat and the HUD list.", DEFAULT_TEXT_COLOR),
			GROUP_COLORS);

	/** Access-ordered map, so the oldest entries leave first when the cap is reached. */
	private final Map<UUID, TrackedPlayer> tracked = new LinkedHashMap<>(16, 0.75F, true);
	private ClientLevel lastLevel;
	private ResourceKey<Level> lastDimension;
	private LocalPlayer lastPlayer;
	/** Sorted view of the tracked map, rebuilt only after the map changes. */
	private List<TrackedPlayer> sortedCache;

	public PopCounterMod() {
		super(ID, "PopCounter",
				"Tracks how many Totems of Undying each player has popped and shows the counts in chat, on the HUD list and on Nametags labels.",
				ModCategory.RENDER);
	}

	/** One tracked player with the last known name and current pop count. */
	private record TrackedPlayer(UUID playerId, String playerName, int count) {
	}

	/** Immutable copy of one tracked player for HUD and external reads. */
	public record TrackedPop(UUID playerId, String playerName, int count) {
	}

	/** Immutable settings snapshot used by rendering and packet listeners. */
	private static final class Rules {
		static final Rules INACTIVE = new Rules(false, false, false, false, false, false, false,
				DEFAULT_HIGHLIGHT_COLOR, DEFAULT_TEXT_COLOR);

		final boolean active;
		final boolean showInChat;
		final boolean showOnHudList;
		final boolean showOnNametag;
		final boolean resetOnDeath;
		final boolean resetOnLeave;
		final boolean includeSelfPops;
		final int highlightColor;
		final int textColor;

		Rules(boolean active, boolean showInChat, boolean showOnHudList, boolean showOnNametag,
				boolean resetOnDeath, boolean resetOnLeave, boolean includeSelfPops,
				int highlightColor, int textColor) {
			this.active = active;
			this.showInChat = showInChat;
			this.showOnHudList = showOnHudList;
			this.showOnNametag = showOnNametag;
			this.resetOnDeath = resetOnDeath;
			this.resetOnLeave = resetOnLeave;
			this.includeSelfPops = includeSelfPops;
			this.highlightColor = highlightColor;
			this.textColor = textColor;
		}
	}

	/** True while the module is on. */
	public static boolean isActive() {
		return rules.active;
	}

	/** True while the module is on and shows the HUD list. */
	public static boolean showsOnHudList() {
		return rules.active && rules.showOnHudList;
	}

	/** True while the module is on and adds its line to Nametags labels. */
	public static boolean showsOnNametag() {
		return rules.active && rules.showOnNametag;
	}

	/** Current highlight color as opaque ARGB. */
	public static int highlightColor() {
		return rules.highlightColor;
	}

	/** Current normal text color as opaque ARGB. */
	public static int textColor() {
		return rules.textColor;
	}

	/**
	 * The Nametags line for this entity, or {@code null} when the entity is not
	 * a player, Show On Nametag is off, or the player has no tracked pop yet.
	 * Only positive counts add a line, which keeps labels clean before a fight.
	 */
	public static String nametagLine(Entity entity) {
		Rules snapshot = rules;
		PopCounterMod instance = activeInstance;

		if (!snapshot.active || !snapshot.showOnNametag || instance == null || !(entity instanceof Player player)) {
			return null;
		}

		int count = instance.getCount(player.getUUID());
		return count > 0 ? "Pops " + count : null;
	}

	/**
	 * Current pop count for one player UUID, or 0 when the player is not
	 * tracked or the module is off.
	 */
	public static int getPopCount(UUID playerId) {
		PopCounterMod instance = activeInstance;
		return instance == null || playerId == null ? 0 : instance.getCount(playerId);
	}

	/** Current pop count for a player entity. */
	public static int getPopCount(Player player) {
		return player == null ? 0 : getPopCount(player.getUUID());
	}

	/**
	 * Current pop count for a player name, matched without case. Names are the
	 * last known names stored with each UUID entry.
	 */
	public static int getPopCount(String playerName) {
		PopCounterMod instance = activeInstance;

		if (instance == null || playerName == null) {
			return 0;
		}

		for (TrackedPlayer entry : instance.tracked.values()) {
			if (entry.playerName.equalsIgnoreCase(playerName)) {
				return entry.count;
			}
		}

		return 0;
	}

	/**
	 * Immutable snapshot of all tracked players, sorted by count from high to
	 * low and then by name.
	 */
	public static List<TrackedPop> getSnapshot() {
		PopCounterMod instance = activeInstance;
		List<TrackedPop> snapshot = new ArrayList<>();

		if (instance != null) {
			for (TrackedPlayer entry : instance.sortedEntries()) {
				snapshot.add(new TrackedPop(entry.playerId, entry.playerName, entry.count));
			}
		}

		return List.copyOf(snapshot);
	}

	/** Immutable UUID-to-count map, sorted in the same order as {@link #getSnapshot()}. */
	public static Map<UUID, Integer> getPopCounts() {
		PopCounterMod instance = activeInstance;

		if (instance == null) {
			return Collections.emptyMap();
		}

		Map<UUID, Integer> snapshot = new LinkedHashMap<>();

		for (TrackedPlayer entry : instance.sortedEntries()) {
			snapshot.put(entry.playerId, entry.count);
		}

		return Collections.unmodifiableMap(snapshot);
	}

	/**
	 * Handles the entity status packets PopCounter needs: 35 (Totem of Undying
	 * pop) and 3 (death animation). Called from the packet mixin after vanilla
	 * processing, on the client thread.
	 */
	public static void handleEntityEvent(Minecraft client, ClientboundEntityEventPacket packet) {
		PopCounterMod instance = activeInstance;

		if (client == null || packet == null || instance == null || !rules.active) {
			return;
		}

		byte eventId = packet.getEventId();

		if (eventId != 35 && eventId != 3) {
			return;
		}

		ClientLevel level = client.level;

		if (level == null) {
			return;
		}

		Entity entity = packet.getEntity(level);

		if (!(entity instanceof Player player)) {
			return;
		}

		if (eventId == 35) {
			instance.onTotemPop(client, player);
		} else {
			instance.onPlayerDeath(client, player);
		}
	}

	/** Full disconnect: every player is gone, so the session list is cleared. */
	public static void onDisconnect() {
		PopCounterMod instance = activeInstance;

		if (instance != null) {
			instance.resetSession();
		}
	}

	@Override
	public void onEnable() {
		this.resetSession();
		activeInstance = this;
		this.refreshRules();
	}

	@Override
	public void onDisable() {
		this.resetSession();

		if (activeInstance == this) {
			activeInstance = null;
		}

		rules = Rules.INACTIVE;
	}

	@Override
	protected void onSettingChanged(Setting<?> setting) {
		this.refreshRules();

		if (setting == this.includeSelfPops && !this.includeSelfPops.get()) {
			Minecraft client = Minecraft.getInstance();

			if (client != null && client.player != null) {
				this.tracked.remove(client.player.getUUID());
				this.sortedCache = null;
			}
		}
	}

	@Override
	public void onTick(Minecraft client) {
		if (client == null) {
			return;
		}

		ClientLevel level = client.level;
		LocalPlayer player = client.player;

		if (level == null || player == null) {
			if (!this.tracked.isEmpty() || this.lastLevel != null || this.lastDimension != null) {
				this.resetSession();
			}

			return;
		}

		ResourceKey<Level> dimension = level.dimension();
		// A same-dimension respawn or world transfer keeps the ClientLevel but replaces the local player.
		boolean worldChanged = (this.lastLevel != null && this.lastLevel != level)
				|| (this.lastDimension != null && !this.lastDimension.equals(dimension))
				|| (this.lastPlayer != null && this.lastPlayer != player);

		if (worldChanged) {
			this.tracked.clear();
			this.sortedCache = null;
		}

		this.lastLevel = level;
		this.lastDimension = dimension;
		this.lastPlayer = player;

		if (isDead(player)) {
			// Keep the list empty through the whole death screen, not only on the first dead tick.
			this.tracked.clear();
			this.sortedCache = null;
		}

		if (!this.tracked.isEmpty()) {
			this.checkTrackedPlayers(client, level, player);
		}
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		Rules snapshot = rules;

		if (!snapshot.active || !snapshot.showOnHudList || client == null || client.player == null || client.level == null) {
			return;
		}

		List<TrackedPlayer> entries = this.sortedEntries();

		if (entries.isEmpty()) {
			return;
		}

		Font font = client.font;
		int shown = Math.min(entries.size(), HUD_MAX_ROWS);
		int nameWidth = 0;
		int countWidth = 0;

		for (int index = 0; index < shown; index++) {
			TrackedPlayer entry = entries.get(index);
			nameWidth = Math.max(nameWidth, font.width(entry.playerName));
			countWidth = Math.max(countWidth, font.width(Integer.toString(entry.count)));
		}

		String title = "PopCounter";
		int countGap = 10;
		int contentWidth = Math.max(font.width(title), nameWidth + countGap + countWidth);
		int width = contentWidth + HUD_PADDING_X * 2 + 2;
		int lineStep = font.lineHeight + HUD_ROW_GAP;
		int hidden = entries.size() - shown;
		int rowCount = shown + (hidden > 0 ? 1 : 0);
		int height = HUD_PADDING_Y * 2 + font.lineHeight + 3 + rowCount * lineStep - 2;
		int y = Math.min(HUD_Y, Math.max(5, graphics.guiHeight() - height - 5));
		int x = HUD_X;
		int highlight = snapshot.highlightColor;
		int text = snapshot.textColor;

		graphics.fill(x, y, x + width, y + height, HUD_BACKGROUND);
		graphics.fill(x, y, x + 2, y + height, highlight);

		int textX = x + HUD_PADDING_X + 2;
		int right = x + width - HUD_PADDING_X;
		int textY = y + HUD_PADDING_Y;

		graphics.drawString(font, title, textX, textY, highlight, true);
		textY += font.lineHeight + 3;

		for (int index = 0; index < shown; index++) {
			TrackedPlayer entry = entries.get(index);
			String countText = Integer.toString(entry.count);
			graphics.drawString(font, entry.playerName, textX, textY, text, true);
			graphics.drawString(font, countText, right - font.width(countText), textY, highlight, true);
			textY += lineStep;
		}

		if (hidden > 0) {
			graphics.drawString(font, "+" + hidden + " more", textX, textY, text, true);
		}
	}

	private void onTotemPop(Minecraft client, Player player) {
		Rules snapshot = rules;
		LocalPlayer localPlayer = client.player;

		if (localPlayer != null && isDead(localPlayer)) {
			return;
		}

		boolean self = localPlayer != null && player.getUUID().equals(localPlayer.getUUID());

		if (self && !snapshot.includeSelfPops) {
			return;
		}

		String playerName = nameOf(player);
		TrackedPlayer existing = this.tracked.get(player.getUUID());
		int count = existing == null ? 1 : existing.count + 1;
		this.tracked.put(player.getUUID(), new TrackedPlayer(player.getUUID(), playerName, count));
		this.sortedCache = null;
		this.trimToLimit();

		if (snapshot.showInChat && localPlayer != null) {
			localPlayer.displayClientMessage(buildChatMessage(playerName, count, snapshot), false);
		}
	}

	private void onPlayerDeath(Minecraft client, Player player) {
		LocalPlayer localPlayer = client.player;

		if (localPlayer != null && player.getUUID().equals(localPlayer.getUUID())) {
			this.tracked.clear();
			this.sortedCache = null;
			return;
		}

		if (rules.resetOnDeath) {
			this.tracked.remove(player.getUUID());
			this.sortedCache = null;
		}
	}

	private void checkTrackedPlayers(Minecraft client, ClientLevel level, LocalPlayer localPlayer) {
		Rules snapshot = rules;
		double renderDistance = Math.max(1, client.options.getEffectiveRenderDistance()) * 16.0;
		double renderDistanceSq = renderDistance * renderDistance;
		Iterator<Map.Entry<UUID, TrackedPlayer>> iterator = this.tracked.entrySet().iterator();

		boolean removed = false;

		while (iterator.hasNext()) {
			TrackedPlayer entry = iterator.next().getValue();
			Player online = level.getPlayerByUUID(entry.playerId);

			if (online != null && snapshot.resetOnDeath && isDead(online)) {
				iterator.remove();
				removed = true;
				continue;
			}

			if (snapshot.resetOnLeave) {
				if (online == null || online.isRemoved() || online.level() != level
						|| localPlayer.distanceToSqr(online) > renderDistanceSq) {
					iterator.remove();
					removed = true;
				}
			}
		}

		if (removed) {
			this.sortedCache = null;
		}
	}

	private int getCount(UUID playerId) {
		TrackedPlayer entry = this.tracked.get(playerId);
		return entry == null ? 0 : entry.count;
	}

	private List<TrackedPlayer> sortedEntries() {
		if (this.sortedCache == null) {
			List<TrackedPlayer> entries = new ArrayList<>(this.tracked.values());
			entries.sort(Comparator.comparingInt(TrackedPlayer::count).reversed()
					.thenComparing(TrackedPlayer::playerName, String.CASE_INSENSITIVE_ORDER));
			this.sortedCache = entries;
		}

		return this.sortedCache;
	}

	private void trimToLimit() {
		if (this.tracked.size() <= MAX_TRACKED_PLAYERS) {
			return;
		}

		Iterator<Map.Entry<UUID, TrackedPlayer>> iterator = this.tracked.entrySet().iterator();

		while (this.tracked.size() > MAX_TRACKED_PLAYERS && iterator.hasNext()) {
			iterator.next();
			iterator.remove();
			this.sortedCache = null;
		}
	}

	private void refreshRules() {
		rules = new Rules(activeInstance == this && this.isEnabled(), this.showInChat.get(), this.showOnHudList.get(),
				this.showOnNametag.get(), this.resetOnDeath.get(), this.resetOnLeave.get(), this.includeSelfPops.get(),
				this.highlightColor.getArgb(), this.textColor.getArgb());
	}

	private void resetSession() {
		this.tracked.clear();
		this.sortedCache = null;
		this.lastLevel = null;
		this.lastDimension = null;
		this.lastPlayer = null;
	}

	private static boolean isDead(Player player) {
		return !player.isAlive() || player.isDeadOrDying() || player.getHealth() <= 0.0F;
	}

	private static String nameOf(Player player) {
		String name = player.getScoreboardName();

		if (name == null || name.isBlank()) {
			return player.getUUID().toString();
		}

		return name.length() > 48 ? name.substring(0, 48) : name;
	}

	private static Component buildChatMessage(String playerName, int count, Rules snapshot) {
		Style text = Style.EMPTY.withColor(snapshot.textColor & 0xFFFFFF);
		Style highlight = Style.EMPTY.withColor(snapshot.highlightColor & 0xFFFFFF);

		return Component.literal("[PopCounter] ").withStyle(highlight)
				.append(Component.literal(playerName).withStyle(text))
				.append(Component.literal(" popped a Totem of Undying ").withStyle(text))
				.append(Component.literal("(" + count + ")").withStyle(highlight));
	}
}
