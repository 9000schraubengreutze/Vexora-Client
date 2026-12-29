package com.example.customclient.config;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;

import com.example.customclient.CustomClient;
import com.example.customclient.combat.Friends;
import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModManager;
import com.example.customclient.mod.builtin.FullbrightMod;
import com.example.customclient.mod.builtin.ItemEspMod;
import com.example.customclient.setting.Setting;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Reads and writes {@code config/customclient.json} inside the Minecraft folder.
 */
public final class ConfigManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
	private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("customclient.json");
	/** Settings of the former LootESP module, moved into ItemESP when an old config loads. */
	private static final String[] LOOTESP_SETTINGS = {
		"render_distance", "through_walls", "show_item_name", "show_stack_count", "show_enchantments", "minimum_value",
		"weapons", "armor", "tools", "ores", "rare_items", "enchanted_items", "food", "potions", "resources",
		"custom_items", "all_items", "custom_item_list", "mode", "outline_thickness", "box_opacity",
		"background_opacity", "tracer_thickness", "common_color", "uncommon_color", "rare_color", "epic_color",
		"loot_color"
	};
	/** Item Filters switches of the former ItemESP module, turned off when old LootESP was active. */
	private static final String[] ITEMESP_FILTER_SETTINGS = {
		"filter_weapons", "filter_armor", "filter_tools", "filter_food", "filter_potions", "filter_blocks", "filter_other"
	};

	private ConfigManager() {
	}

	public static Path getConfigPath() {
		return CONFIG_PATH;
	}

	public static void load(ModManager manager) {
		if (!Files.isRegularFile(CONFIG_PATH)) {
			return;
		}

		JsonObject root;

		try (Reader reader = Files.newBufferedReader(CONFIG_PATH, StandardCharsets.UTF_8)) {
			JsonElement rootElement = JsonParser.parseReader(reader);

			if (!rootElement.isJsonObject()) {
				CustomClient.LOGGER.warn("Ignored config at {}: expected a JSON object", CONFIG_PATH);
				return;
			}

			root = rootElement.getAsJsonObject();
		} catch (Exception exception) {
			CustomClient.LOGGER.warn("Could not read config at {}", CONFIG_PATH, exception);
			return;
		}

		runLoadStep("legacy Loot ESP migration", () -> migrateLootEsp(root));
		runLoadStep("legacy FullBright migration", () -> migrateFullbrightCustom(root));
		JsonElement friendsElement = root.get("friends");

		if (friendsElement != null) {
			if (friendsElement.isJsonArray()) {
				runLoadStep("friends", () -> Friends.load(friendsElement));
			} else {
				CustomClient.LOGGER.warn("Ignored friends config: expected an array");
			}
		}

		runLoadStep("keybinds", () -> manager.getKeybinds().fromJson(root.get("keybinds")));
		loadObjectSection(root, "panelLayout", "panel layout", manager.getPanelLayout()::fromJson);
		loadObjectSection(root, "hudLayout", "HUD layout", manager.getHudLayout()::fromJson);
		loadObjectSection(root, "conflicts", "conflicts", manager.getConflicts()::fromJson);

		JsonElement modsElement = root.get("mods");

		if (modsElement == null) {
			return;
		}

		if (!modsElement.isJsonObject()) {
			CustomClient.LOGGER.warn("Ignored mods config: expected an object");
			return;
		}

		JsonObject modsObject = modsElement.getAsJsonObject();

		for (ClientMod mod : manager.getMods()) {
			JsonElement modElement = modsObject.get(mod.getId());

			if (modElement == null) {
				continue;
			}

			if (!modElement.isJsonObject()) {
				CustomClient.LOGGER.warn("Ignored mod config for {}: expected an object", mod.getId());
				continue;
			}

			loadMod(mod, modElement.getAsJsonObject());
		}
	}

	/** Loads a config section that must be a JSON object and warns when its type is wrong. */
	private static void loadObjectSection(JsonObject root, String key, String name, Consumer<JsonElement> loader) {
		JsonElement element = root.get(key);

		if (element == null) {
			return;
		}

		if (!element.isJsonObject()) {
			CustomClient.LOGGER.warn("Ignored {} config: expected an object", name);
			return;
		}

		runLoadStep(name, () -> loader.accept(element));
	}

	/** Runs one config section so a bad section cannot stop the sections after it. */
	private static void runLoadStep(String name, Runnable step) {
		try {
			step.run();
		} catch (RuntimeException exception) {
			CustomClient.LOGGER.warn("Ignored invalid {} config: {}", name, exception.getMessage());
		}
	}

	/** Loads one module entry; bad values inside it keep their defaults. */
	private static void loadMod(ClientMod mod, JsonObject modObject) {
		try {
			JsonElement enabledElement = modObject.get("enabled");

			if (enabledElement != null) {
				if (enabledElement.isJsonPrimitive() && enabledElement.getAsJsonPrimitive().isBoolean()) {
					mod.applyLoadedState(enabledElement.getAsBoolean());
				} else {
					CustomClient.LOGGER.warn("Ignored invalid enabled value for {}: expected true or false", mod.getId());
				}
			}

			JsonElement settingsElement = modObject.get("settings");

			if (settingsElement == null) {
				return;
			}

			if (!settingsElement.isJsonObject()) {
				CustomClient.LOGGER.warn("Ignored invalid settings for {}: expected an object", mod.getId());
				return;
			}

			JsonObject settingsObject = settingsElement.getAsJsonObject();

			for (Setting<?> setting : mod.getSettings()) {
				JsonElement valueElement = settingsObject.get(setting.getId());

				if (valueElement == null) {
					continue;
				}

				try {
					setting.fromJson(valueElement);
				} catch (RuntimeException exception) {
					CustomClient.LOGGER.warn("Ignored invalid value for {}.{}: {}", mod.getId(), setting.getId(), exception.getMessage());
				}
			}
		} catch (RuntimeException exception) {
			CustomClient.LOGGER.warn("Ignored invalid config for {}: {}", mod.getId(), exception.getMessage());
		}
	}

	/**
	 * Gives an old FullBright Custom config the mix it showed before the Gamma,
	 * Ambient Light and Night Vision sliders existed. Old Custom mode followed
	 * Preserve Colors for its gamma and ambient part and Night Vision Effect for
	 * its night vision part. Configs without any new Custom mix setting load:
	 * Balanced (5% / 8% / 35%) for Preserve Colors ON, Neutral (5% / 40% / 12%)
	 * for Preserve Colors OFF, and the Custom preset with Gamma 5%, Ambient Light
	 * 8% or 40% and Night Vision 100% when Night Vision Effect was ON, which
	 * keeps the old full night vision part.
	 */
	private static void migrateFullbrightCustom(JsonObject root) {
		JsonObject mods = getObject(root, "mods");
		JsonObject fullbright = mods == null ? null : getObject(mods, "fullbright");
		JsonObject settings = fullbright == null ? null : getObject(fullbright, "settings");

		if (settings == null || settings.has("custom_preset") || settings.has("custom_gamma")
				|| settings.has("custom_ambient") || settings.has("custom_night_vision")) {
			return;
		}

		JsonElement mode = settings.get("mode");

		if (mode == null || !mode.isJsonPrimitive() || !mode.getAsJsonPrimitive().isString()
				|| !FullbrightMod.MODE_CUSTOM.equals(mode.getAsString())) {
			return;
		}

		Boolean preserveColors = getBoolean(settings, "preserve_colors");
		Boolean nightVisionEffect = getBoolean(settings, "night_vision_effect");
		boolean neutral = Boolean.FALSE.equals(preserveColors);

		if (Boolean.TRUE.equals(nightVisionEffect)) {
			settings.addProperty("custom_preset", FullbrightMod.PRESET_CUSTOM);
			settings.addProperty("custom_gamma", FullbrightMod.PRESET_BALANCED_GAMMA);
			settings.addProperty("custom_ambient", neutral
					? FullbrightMod.PRESET_NEUTRAL_AMBIENT
					: FullbrightMod.PRESET_BALANCED_AMBIENT);
			settings.addProperty("custom_night_vision", 100.0);
		} else if (neutral) {
			settings.addProperty("custom_preset", FullbrightMod.PRESET_NEUTRAL);
			settings.addProperty("custom_gamma", FullbrightMod.PRESET_NEUTRAL_GAMMA);
			settings.addProperty("custom_ambient", FullbrightMod.PRESET_NEUTRAL_AMBIENT);
			settings.addProperty("custom_night_vision", FullbrightMod.PRESET_NEUTRAL_NIGHT_VISION);
		} else {
			settings.addProperty("custom_preset", FullbrightMod.PRESET_BALANCED);
			settings.addProperty("custom_gamma", FullbrightMod.PRESET_BALANCED_GAMMA);
			settings.addProperty("custom_ambient", FullbrightMod.PRESET_BALANCED_AMBIENT);
			settings.addProperty("custom_night_vision", FullbrightMod.PRESET_BALANCED_NIGHT_VISION);
		}
	}

	/**
	 * Moves saved state of the removed LootESP module into the merged ItemESP
	 * module. When old LootESP was enabled and old ItemESP was disabled or
	 * missing, LootESP was the active module: its mode, shared visual settings,
	 * LootESP-only settings, color choice and keybind replace the old ItemESP
	 * values. Filter Mode is set to Loot Filters and the old ItemESP Item
	 * Filters switches turn off, so the LootESP filters decide which items
	 * show. When the old LootESP keybind is missing, the ItemESP keybind is
	 * removed instead. In other old configs LootESP settings only fill missing
	 * ItemESP settings.
	 * The old mode names Box and Label map to 2D Box and Nametag, an old
	 * LootESP enabled state turns ItemESP on, and the old color switches map to
	 * Color Mode.
	 */
	private static void migrateLootEsp(JsonObject root) {
		JsonObject mods = getObject(root, "mods");
		boolean lootActive = mods != null && isLootEspActiveSource(mods);

		if (mods != null) {
			migrateLootEspMod(mods, lootActive);
		}

		migrateLootEspKeybind(root, lootActive);
	}

	/**
	 * True when the old LootESP module was enabled and the old ItemESP module
	 * was disabled or missing, so the old config showed LootESP only.
	 */
	private static boolean isLootEspActiveSource(JsonObject mods) {
		JsonObject lootMod = getObject(mods, "lootesp");

		if (lootMod == null || !Boolean.TRUE.equals(getBoolean(lootMod, "enabled"))) {
			return false;
		}

		JsonObject itemMod = getObject(mods, "itemesp");
		return itemMod == null || !Boolean.TRUE.equals(getBoolean(itemMod, "enabled"));
	}

	private static void migrateLootEspMod(JsonObject mods, boolean lootActive) {
		JsonObject lootMod = getObject(mods, "lootesp");
		JsonObject itemMod = getObject(mods, "itemesp");
		JsonObject lootSettings = lootMod == null ? null : getObject(lootMod, "settings");
		JsonObject itemSettings = itemMod == null ? null : getObject(itemMod, "settings");
		boolean legacyColor = itemSettings != null
				&& (itemSettings.has("dynamic_colors") || itemSettings.has("rarity_colors"));

		if (lootMod == null && !legacyColor) {
			return;
		}

		if (itemMod == null) {
			itemMod = new JsonObject();
			mods.add("itemesp", itemMod);
		}

		if (itemSettings == null) {
			itemSettings = new JsonObject();
			itemMod.add("settings", itemSettings);
		}

		if (lootSettings != null) {
			for (String id : LOOTESP_SETTINGS) {
				JsonElement value = lootSettings.get(id);

				if (value != null && (lootActive || !itemSettings.has(id))) {
					itemSettings.add(id, value.deepCopy());
				}
			}
		}

		if (lootActive) {
			itemSettings.addProperty("filter_mode", ItemEspMod.FILTER_LOOT);

			for (String id : ITEMESP_FILTER_SETTINGS) {
				itemSettings.addProperty(id, false);
			}
		}

		JsonElement modeElement = itemSettings.get("mode");

		if (modeElement != null && modeElement.isJsonPrimitive() && modeElement.getAsJsonPrimitive().isString()) {
			String mode = modeElement.getAsString();

			if ("Box".equals(mode)) {
				itemSettings.addProperty("mode", ItemEspMod.MODE_2D);
			} else if ("Label".equals(mode)) {
				itemSettings.addProperty("mode", ItemEspMod.MODE_NAMETAG);
			}
		}

		if (lootMod != null) {
			Boolean lootEnabled = getBoolean(lootMod, "enabled");
			Boolean itemEnabled = getBoolean(itemMod, "enabled");

			if (lootActive) {
				itemMod.addProperty("enabled", true);
			} else if (itemEnabled == null && lootEnabled != null) {
				itemMod.addProperty("enabled", lootEnabled);
			}
		}

		if (!itemSettings.has("color_mode")) {
			String colorMode = migratedColorMode(getBoolean(itemSettings, "dynamic_colors"),
					lootSettings == null ? null : getBoolean(lootSettings, "rarity_colors"), lootActive);

			if (colorMode != null) {
				itemSettings.addProperty("color_mode", colorMode);
			}
		}

		itemSettings.remove("dynamic_colors");
		itemSettings.remove("rarity_colors");

		if (lootMod != null) {
			mods.remove("lootesp");
		}
	}

	/**
	 * Picks the Color Mode from the old color switches. The old LootESP rarity
	 * switch wins when LootESP was the active module; else the old ItemESP
	 * dynamic color switch wins when it exists.
	 */
	private static String migratedColorMode(Boolean itemDynamic, Boolean lootRarity, boolean lootActive) {
		if (lootActive && lootRarity != null) {
			return lootRarity ? ItemEspMod.COLOR_RARITY : ItemEspMod.COLOR_LOOT;
		}

		if (itemDynamic != null) {
			return itemDynamic ? ItemEspMod.COLOR_CATEGORY : ItemEspMod.COLOR_ITEM;
		}

		if (lootRarity != null) {
			return lootRarity ? ItemEspMod.COLOR_RARITY : ItemEspMod.COLOR_LOOT;
		}

		return null;
	}

	private static void migrateLootEspKeybind(JsonObject root, boolean lootActive) {
		JsonObject keybinds = getObject(root, "keybinds");

		if (keybinds == null) {
			return;
		}

		JsonObject bindings = getObject(keybinds, "bindings");

		if (bindings == null) {
			return;
		}

		JsonElement lootElement = bindings.get("lootesp");
		boolean lootObject = lootElement != null && lootElement.isJsonObject();

		if (lootActive) {
			if (lootObject) {
				bindings.add("itemesp", lootElement.deepCopy());
			} else {
				bindings.remove("itemesp");
			}
		} else if (lootElement != null) {
			JsonObject itemBinding = getObject(bindings, "itemesp");
			boolean unboundItem = itemBinding == null
					|| (isUnboundBinding(itemBinding) && lootObject && !isUnboundBinding(lootElement.getAsJsonObject()));

			if (unboundItem) {
				bindings.add("itemesp", lootElement.deepCopy());
			}
		}

		bindings.remove("lootesp");
	}

	private static boolean isUnboundBinding(JsonObject binding) {
		JsonElement key = binding.get("key");

		if (key == null || !key.isJsonPrimitive() || !key.getAsJsonPrimitive().isString()) {
			return true;
		}

		String name = key.getAsString();
		return name.isEmpty() || InputConstants.UNKNOWN.getName().equals(name);
	}

	private static JsonObject getObject(JsonObject parent, String key) {
		JsonElement element = parent.get(key);
		return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
	}

	private static Boolean getBoolean(JsonObject object, String key) {
		JsonElement element = object.get(key);

		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isBoolean()) {
			return null;
		}

		return element.getAsBoolean();
	}

	public static void save(ModManager manager) {
		JsonObject root = new JsonObject();
		root.addProperty("configVersion", 1);

		JsonObject modsObject = new JsonObject();

		for (ClientMod mod : manager.getMods()) {
			JsonObject modObject = new JsonObject();
			modObject.addProperty("enabled", mod.isEnabled());

			JsonObject settingsObject = new JsonObject();

			for (Setting<?> setting : mod.getSettings()) {
				settingsObject.add(setting.getId(), setting.toJson());
			}

			modObject.add("settings", settingsObject);
			modsObject.add(mod.getId(), modObject);
		}

		root.add("mods", modsObject);
		root.add("friends", Friends.toJson());
		root.add("keybinds", manager.getKeybinds().toJson());
		root.add("panelLayout", manager.getPanelLayout().toJson());
		root.add("hudLayout", manager.getHudLayout().toJson());
		manager.getConflicts().toJson(root);

		Path temporaryPath = CONFIG_PATH.resolveSibling(CONFIG_PATH.getFileName() + ".tmp");

		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			Files.writeString(temporaryPath, GSON.toJson(root), StandardCharsets.UTF_8);

			try {
				Files.move(temporaryPath, CONFIG_PATH, StandardCopyOption.REPLACE_EXISTING,
						StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException exception) {
				Files.move(temporaryPath, CONFIG_PATH, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (Exception exception) {
			try {
				Files.deleteIfExists(temporaryPath);
			} catch (IOException ignored) {
				// Keep the original save error.
			}

			CustomClient.LOGGER.warn("Could not save config at {}", CONFIG_PATH, exception);
		}
	}
}
