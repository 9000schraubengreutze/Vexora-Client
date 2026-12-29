package com.example.customclient.mod.builtin;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.example.customclient.mod.ClientMod;
import com.example.customclient.mod.ModCategory;
import com.example.customclient.render.ItemEspRenderer;
import com.example.customclient.setting.BooleanSetting;
import com.example.customclient.setting.ColorSetting;
import com.example.customclient.setting.ItemListSetting;
import com.example.customclient.setting.ModeSetting;
import com.example.customclient.setting.ModuleEnabledSetting;
import com.example.customclient.setting.NumberSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PotionItem;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TippedArrowItem;
import net.minecraft.world.item.enchantment.ItemEnchantments;

/**
 * Render mod: ItemESP, the shared dropped-item overlay. It merges the former
 * ItemESP and LootESP modules into one overlay with both filter sets, all
 * modes, all colors and one marker per item stack.
 *
 * <p>Filter Mode chooses which filter sets decide whether a dropped item is a
 * target: Both (default) accepts an item when it passes either set, Item
 * Filters accepts only items that pass the Item Filters set, and Loot Filters
 * accepts only items that pass the Loot Filters set. The sets are:
 * <ul>
 * <li><b>Item Filters</b> (the former ItemESP set): every item belongs to
 * exactly one category: Weapons, Armor, Tools, Food, Potions, Blocks or Other
 * Items. A category switch shows its whole category.</li>
 * <li><b>Loot Filters</b> (the former LootESP set): Weapons, Armor, Tools,
 * Ores and Minerals, Rare Items, Enchanted Items, Food, Potions, Resources,
 * Custom Items and All Items. The Minimum Value Filter applies to this set,
 * and the Custom Item List picks single item IDs for Custom Items.</li>
 * </ul>
 * Every dropped {@link ItemEntity} with a non-empty stack inside the render
 * distance that passes the active Filter Mode is a target. An item that
 * passes both sets in Both mode is still collected once, so the overlay never
 * draws two markers on one stack. Each target is found once from the shared
 * per-frame entity list of {@link com.example.customclient.render.RenderFrame}.
 *
 * <p>Modes:
 * <ul>
 * <li><b>2D Box</b>: a screen-aligned rectangle around the projected item
 * bounding box, with a fill and a border.</li>
 * <li><b>3D Box</b>: a wireframe box around the item bounding box in the
 * world, with an optional translucent fill.</li>
 * <li><b>Outline</b>: the outline of the projected item bounding box
 * silhouette, with a fill.</li>
 * <li><b>Glow</b>: the vanilla entity glow outline (glow shader) in the item
 * color.</li>
 * <li><b>Nametag</b>: only the floating label above the item, without a
 * marker.</li>
 * <li><b>Tracer</b>: a line from the bottom center of the screen to the
 * item.</li>
 * </ul>
 *
 * <p>2D Box, Outline, Tracer and all labels are drawn in the HUD layer above
 * the world with the same camera projection as Entity ESP. 3D Box goes
 * through the vanilla gizmo pipeline of {@code LevelRenderer} (see
 * {@code LevelRendererEspMixin}); with Through Walls ON it is added to the
 * always-on-top pass. Glow uses the vanilla entity outline pass through
 * {@code MinecraftGlowMixin} and {@code EntityGlowMixin}. Labels show the item
 * name, the stack count, the distance and the enchantments, each behind its
 * own switch, in every mode. With Through Walls OFF a block sight test hides
 * items that blocks cover, Glow mode included.
 *
 * <p>Colors: the Color Mode setting picks one of the existing color sets:
 * Category Colors (the former ItemESP Dynamic Colors: Weapon, Armor, Tool,
 * Food, Potion, Block and Other colors, with Item Color for an unknown item),
 * Rarity Colors (the former LootESP Item Rarity Colors: Common, Uncommon, Rare
 * and Epic colors, with the rarity the game gives enchanted items), Item Color
 * (one color for every item) or Loot Color (one color for every item).
 *
 * <p>Item categories and loot kinds are cached per item, so the frame loop
 * only reads the cached flags, the filter switches, the rarity, the
 * enchantments and the custom list. ItemESP is a client-side visual only. It
 * does not change what the game or a server sends, and some multiplayer
 * servers do not allow client-side ESP in their rules; use it only where it is
 * permitted.
 */
public final class ItemEspMod extends ClientMod {
	public static final String ID = "itemesp";

	public static final String MODE_2D = "2D Box";
	public static final String MODE_3D = "3D Box";
	public static final String MODE_OUTLINE = "Outline";
	public static final String MODE_GLOW = "Glow";
	public static final String MODE_NAMETAG = "Nametag";
	public static final String MODE_TRACER = "Tracer";

	public static final String FILTER_BOTH = "Both";
	public static final String FILTER_ITEM = "Item Filters";
	public static final String FILTER_LOOT = "Loot Filters";

	public static final String COLOR_CATEGORY = "Category Colors";
	public static final String COLOR_RARITY = "Rarity Colors";
	public static final String COLOR_ITEM = "Item Color";
	public static final String COLOR_LOOT = "Loot Color";

	public static final String MIN_ALL = "All";
	public static final String MIN_UNCOMMON = "Uncommon or Higher";
	public static final String MIN_RARE = "Rare or Higher";
	public static final String MIN_EPIC = "Epic Only";

	private static final String GROUP_GENERAL = "General";
	private static final String GROUP_ITEM_FILTERS = "Item Filters";
	private static final String GROUP_LOOT_FILTERS = "Loot Filters";
	private static final String GROUP_CUSTOM = "Custom List";
	private static final String GROUP_VISUAL = "Visual";
	private static final String GROUP_COLORS = "Colors";

	/** Defaults of the category color pickers, also used as the automatic colors. */
	public static final int AUTO_WEAPON = 0xF87171;
	public static final int AUTO_ARMOR = 0x60A5FA;
	public static final int AUTO_TOOL = 0x4ADE80;
	public static final int AUTO_FOOD = 0xFB923C;
	public static final int AUTO_POTION = 0xC084FC;
	public static final int AUTO_BLOCK = 0x94A3B8;
	public static final int AUTO_OTHER = 0xFDE047;

	public static final String DEFAULT_CUSTOM_LIST =
			"minecraft:diamond, minecraft:netherite_ingot, minecraft:enchanted_golden_apple, minecraft:totem_of_undying";

	/** Item paths of weapons that item tags do not cover. */
	private static final Set<String> WEAPON_IDS = Set.of("mace", "trident", "bow", "crossbow", "shield");
	/** Item paths of armor pieces that are not in the armor item tags. */
	private static final Set<String> ARMOR_IDS = Set.of("elytra", "wolf_armor");
	/** Item paths of work tools that are not in the tool item tags. */
	private static final Set<String> TOOL_IDS = Set.of("shears", "flint_and_steel", "fishing_rod", "brush", "spyglass",
			"compass", "recovery_compass", "clock", "lead", "name_tag");
	/** Item paths of ores, raw materials, ingots, nuggets, gems, dusts and mineral blocks. */
	private static final Set<String> ORE_IDS = Set.of("coal", "raw_iron", "raw_copper", "raw_gold", "iron_nugget",
			"copper_nugget", "gold_nugget", "iron_ingot", "copper_ingot", "gold_ingot", "netherite_scrap",
			"netherite_ingot", "diamond", "emerald", "lapis_lazuli", "quartz", "amethyst_shard", "redstone",
			"glowstone_dust", "ancient_debris", "obsidian", "crying_obsidian", "coal_ore", "deepslate_coal_ore",
			"iron_ore", "deepslate_iron_ore", "copper_ore", "deepslate_copper_ore", "gold_ore", "deepslate_gold_ore",
			"redstone_ore", "deepslate_redstone_ore", "emerald_ore", "deepslate_emerald_ore", "lapis_ore",
			"deepslate_lapis_ore", "diamond_ore", "deepslate_diamond_ore", "nether_gold_ore", "nether_quartz_ore",
			"coal_block", "raw_iron_block", "raw_copper_block", "raw_gold_block", "iron_block", "copper_block",
			"gold_block", "diamond_block", "emerald_block", "lapis_block", "redstone_block", "netherite_block",
			"quartz_block", "amethyst_block");
	/** Item paths of valuable loot that has the common rarity. */
	private static final Set<String> RARE_IDS = Set.of("totem_of_undying", "elytra", "dragon_egg", "nether_star",
			"beacon", "shulker_shell", "heavy_core", "mace", "trident", "wither_skeleton_skull", "heart_of_the_sea",
			"echo_shard", "end_crystal");
	/** Item paths of potion-like items that are not potion item classes. */
	private static final Set<String> POTION_IDS = Set.of("ominous_bottle", "tipped_arrow");
	/** Item paths of food that has no food component, such as cake. */
	private static final Set<String> FOOD_IDS = Set.of("cake");
	/** Item paths of crafting materials and other resources. */
	private static final Set<String> RESOURCE_IDS = Set.of("stick", "string", "leather", "rabbit_hide", "feather",
			"flint", "gunpowder", "blaze_rod", "blaze_powder", "magma_cream", "ghast_tear", "slime_ball",
			"ender_pearl", "ender_eye", "nether_wart", "prismarine_shard", "prismarine_crystals", "nautilus_shell",
			"turtle_scute", "armadillo_scute", "phantom_membrane", "ink_sac", "glow_ink_sac", "honeycomb",
			"clay_ball", "brick", "nether_brick", "paper", "book", "sugar", "egg", "wheat", "wheat_seeds", "bone",
			"bone_meal", "arrow", "spectral_arrow", "glass_bottle", "dragon_breath", "firework_rocket",
			"firework_star", "resin_clump", "experience_bottle");
	private static final String MINECRAFT_NAMESPACE = "minecraft:";

	// Category flags of an item for the Loot Filters set, cached per Item.
	private static final int KIND_WEAPON = 1;
	private static final int KIND_ARMOR = 2;
	private static final int KIND_TOOL = 4;
	private static final int KIND_ORE = 8;
	private static final int KIND_RARE = 16;
	private static final int KIND_CAKE = 32;
	private static final int KIND_POTION = 64;
	private static final int KIND_RESOURCE = 128;

	/** Single category of an item for the Item Filters set, cached per Item. */
	private static final Map<Item, Category> CATEGORY_CACHE = new ConcurrentHashMap<>();
	/** Loot filter flags of an item, cached per Item. */
	private static final Map<Item, Integer> KIND_CACHE = new ConcurrentHashMap<>();

	/** The registered instance; the renderer and the glow mixins read the settings from it. */
	private static ItemEspMod instance;

	/** The Item Filters categories. Every item belongs to exactly one category. */
	public enum Category {
		WEAPON, ARMOR, TOOL, FOOD, POTION, BLOCK, OTHER
	}

	private final ModuleEnabledSetting enabled = this.add(new ModuleEnabledSetting(
			"enabled", "Enable ItemESP",
			"ON: ItemESP marks the selected dropped items. OFF: nothing is drawn.",
			this::isEnabled, this::setEnabled), GROUP_GENERAL);

	// ----- General settings. -----

	private final NumberSetting renderDistance = this.add(new NumberSetting(
			"render_distance", "Render Distance",
			"Maximum distance between the camera and a dropped item for ItemESP to draw it. Items farther away "
					+ "are skipped.",
			8.0, 256.0, 4.0, 64.0, "m"), GROUP_GENERAL);

	private final BooleanSetting throughWalls = this.add(new BooleanSetting(
			"through_walls", "Through Walls",
			"ON: markers stay visible when an item is behind blocks. OFF: markers are hidden when blocks hide the "
					+ "item (Glow mode included).",
			true), GROUP_GENERAL);

	private final BooleanSetting showItemName = this.add(new BooleanSetting(
			"show_item_name", "Show Item Name",
			"ON: show the item name in the label. Renamed items show their custom name.",
			true), GROUP_GENERAL);

	private final BooleanSetting showStackCount = this.add(new BooleanSetting(
			"show_stack_count", "Show Stack Count",
			"ON: show how many items are in the stack next to the item name, for example x12.",
			true), GROUP_GENERAL);

	private final BooleanSetting showDistance = this.add(new BooleanSetting(
			"show_distance", "Show Distance",
			"ON: show the distance from the camera to the item in its label.",
			true), GROUP_GENERAL);

	private final BooleanSetting showEnchantments = this.add(new BooleanSetting(
			"show_enchantments", "Show Enchantments",
			"ON: list the enchantments of enchanted items in the label, for example Sharpness V.",
			true), GROUP_GENERAL);

	private final ModeSetting minimumValue = this.add(new ModeSetting(
			"minimum_value", "Minimum Value Filter",
			"Loot Filters set: show only items at or above this value tier. The tier is the rarity of the item: "
					+ "common, uncommon, rare or epic. The game raises the rarity of enchanted items, so an "
					+ "enchanted iron sword counts as rare. All: every item. Uncommon or Higher: uncommon, rare and "
					+ "epic items. Rare or Higher: rare and epic items. Epic Only: only epic items.",
			List.of(MIN_ALL, MIN_UNCOMMON, MIN_RARE, MIN_EPIC), MIN_ALL), GROUP_GENERAL);

	private final ModeSetting filterMode = this.add(new ModeSetting(
			"filter_mode", "Filter Mode",
			"Both: ItemESP marks every dropped item that passes the Item Filters set or the Loot Filters set. "
					+ "Item Filters: only the Item Filters set decides, and the Loot Filters and Minimum Value Filter do "
					+ "nothing. Loot Filters: only the Loot Filters set decides, and the Item Filters switches do nothing.",
			List.of(FILTER_BOTH, FILTER_ITEM, FILTER_LOOT), FILTER_BOTH), GROUP_GENERAL);

	// ----- Item Filters (the former ItemESP categories). -----

	private final BooleanSetting filterWeapons = this.add(new BooleanSetting(
			"filter_weapons", "Weapons",
			"Item Filters: ON shows dropped weapons: swords, axes, maces, bows, crossbows, tridents and shields.",
			true), GROUP_ITEM_FILTERS);

	private final BooleanSetting filterArmor = this.add(new BooleanSetting(
			"filter_armor", "Armor",
			"Item Filters: ON shows dropped armor: helmets, chestplates, leggings, boots, elytra and wolf armor.",
			true), GROUP_ITEM_FILTERS);

	private final BooleanSetting filterTools = this.add(new BooleanSetting(
			"filter_tools", "Tools",
			"Item Filters: ON shows dropped tools: pickaxes, shovels, hoes, shears, flint and steel, fishing rods "
					+ "and other work tools.",
			true), GROUP_ITEM_FILTERS);

	private final BooleanSetting filterFood = this.add(new BooleanSetting(
			"filter_food", "Food",
			"Item Filters: ON shows dropped food and drinks.",
			true), GROUP_ITEM_FILTERS);

	private final BooleanSetting filterPotions = this.add(new BooleanSetting(
			"filter_potions", "Potions",
			"Item Filters: ON shows dropped potions, splash potions, lingering potions, tipped arrows and ominous "
					+ "bottles.",
			true), GROUP_ITEM_FILTERS);

	private final BooleanSetting filterBlocks = this.add(new BooleanSetting(
			"filter_blocks", "Blocks",
			"Item Filters: ON shows dropped block items: every item that places a block.",
			true), GROUP_ITEM_FILTERS);

	private final BooleanSetting filterOther = this.add(new BooleanSetting(
			"filter_other", "Other Items",
			"Item Filters: ON shows every other dropped item: materials, resources, books, buckets and similar "
					+ "items.",
			true), GROUP_ITEM_FILTERS);

	// ----- Loot Filters (the former LootESP categories). -----

	private final BooleanSetting weapons = this.add(new BooleanSetting(
			"weapons", "Weapons",
			"Loot Filters: ON shows dropped weapons: swords, axes, maces, bows, crossbows, tridents and shields.",
			true), GROUP_LOOT_FILTERS);

	private final BooleanSetting armor = this.add(new BooleanSetting(
			"armor", "Armor",
			"Loot Filters: ON shows dropped armor: helmets, chestplates, leggings, boots, elytra and wolf armor.",
			true), GROUP_LOOT_FILTERS);

	private final BooleanSetting tools = this.add(new BooleanSetting(
			"tools", "Tools",
			"Loot Filters: ON shows dropped tools: pickaxes, axes, shovels, hoes, shears, flint and steel, fishing "
					+ "rods and other work tools.",
			true), GROUP_LOOT_FILTERS);

	private final BooleanSetting ores = this.add(new BooleanSetting(
			"ores", "Ores and Minerals",
			"Loot Filters: ON shows dropped ores, ingots, nuggets, raw materials, gems, dusts and mineral blocks.",
			true), GROUP_LOOT_FILTERS);

	private final BooleanSetting rareItems = this.add(new BooleanSetting(
			"rare_items", "Rare Items",
			"Loot Filters: ON shows rare and valuable items: items with uncommon, rare or epic rarity, netherite "
					+ "items and special loot such as totems, elytra, nether stars and beacons.",
			true), GROUP_LOOT_FILTERS);

	private final BooleanSetting enchantedItems = this.add(new BooleanSetting(
			"enchanted_items", "Enchanted Items",
			"Loot Filters: ON shows dropped items with enchantments, also when their item type is not selected "
					+ "above.",
			true), GROUP_LOOT_FILTERS);

	private final BooleanSetting food = this.add(new BooleanSetting(
			"food", "Food",
			"Loot Filters: ON shows dropped food and drinks.",
			true), GROUP_LOOT_FILTERS);

	private final BooleanSetting potions = this.add(new BooleanSetting(
			"potions", "Potions",
			"Loot Filters: ON shows dropped potions, splash potions, lingering potions, tipped arrows and ominous "
					+ "bottles.",
			true), GROUP_LOOT_FILTERS);

	private final BooleanSetting resources = this.add(new BooleanSetting(
			"resources", "Resources",
			"Loot Filters: ON shows dropped crafting materials and resources such as sticks, string, leather, "
					+ "gunpowder, blaze rods, ender pearls and paper.",
			true), GROUP_LOOT_FILTERS);

	private final BooleanSetting customItems = this.add(new BooleanSetting(
			"custom_items", "Custom Items",
			"Loot Filters: ON shows every item on the Custom Item List, also when its item type is not selected "
					+ "above.",
			false), GROUP_LOOT_FILTERS);

	private final BooleanSetting allItems = this.add(new BooleanSetting(
			"all_items", "All Items",
			"Loot Filters: ON shows every dropped item, whatever the Loot Filters switches say. The Minimum Value "
					+ "Filter still applies.",
			false), GROUP_LOOT_FILTERS);

	// ----- Custom item list. -----

	private final ItemListSetting customItemList = this.add(new ItemListSetting(
			"custom_item_list", "Custom Item List",
			"Item IDs shown by the Custom Items switch, separated by commas, for example minecraft:diamond, "
					+ "minecraft:netherite_ingot. An ID without a namespace gets minecraft:. Left-click the row to "
					+ "type the list, Enter saves it and Esc cancels.",
			DEFAULT_CUSTOM_LIST), GROUP_CUSTOM);

	// ----- Visual settings. -----

	private final ModeSetting mode = this.add(new ModeSetting(
			"mode", "Render Mode",
			"2D Box: screen box around the item with an optional fill. 3D Box: wireframe box in the world with an "
					+ "optional fill. Outline: outline of the projected item silhouette. Glow: vanilla glow outline "
					+ "in the item color (hidden by blocks with Through Walls OFF). Nametag: only the label, without "
					+ "a marker. Tracer: line from the bottom center of the screen to the item. The Show switches "
					+ "add the label to every mode.",
			List.of(MODE_2D, MODE_3D, MODE_OUTLINE, MODE_GLOW, MODE_NAMETAG, MODE_TRACER), MODE_2D),
			GROUP_VISUAL);

	private final NumberSetting outlineThickness = this.add(new NumberSetting(
			"outline_thickness", "Outline Thickness",
			"Line width in pixels of 2D boxes, 3D boxes and silhouette outlines.",
			1.0, 8.0, 0.5, 2.0, " px"), GROUP_VISUAL);

	private final NumberSetting boxOpacity = this.add(new NumberSetting(
			"box_opacity", "Box Opacity",
			"Fill opacity of the box interior. 0% draws no fill; only the outline shows.",
			0.0, 100.0, 5.0, 15.0, "%"), GROUP_VISUAL);

	private final NumberSetting backgroundOpacity = this.add(new NumberSetting(
			"background_opacity", "Background Opacity",
			"Opacity of the dark background behind labels. 0% draws no background.",
			0.0, 100.0, 5.0, 50.0, "%"), GROUP_VISUAL);

	private final NumberSetting tracerThickness = this.add(new NumberSetting(
			"tracer_thickness", "Tracer Thickness",
			"Line width in pixels of tracers.",
			1.0, 8.0, 0.5, 1.5, " px"), GROUP_VISUAL);

	// ----- Colors. -----

	private final ModeSetting colorMode = this.add(new ModeSetting(
			"color_mode", "Color Mode",
			"Category Colors: every item uses the color of its Item Filters category (Weapon, Armor, Tool, Food, "
					+ "Potion, Block or Other Color). Rarity Colors: every item uses the color of its rarity (Common, "
					+ "Uncommon, Rare or Epic Color; enchanted items count at least as rare). Item Color: every item "
					+ "uses the Item Color. Loot Color: every item uses the Loot Color.",
			List.of(COLOR_CATEGORY, COLOR_RARITY, COLOR_ITEM, COLOR_LOOT), COLOR_CATEGORY), GROUP_COLORS);

	private final ColorSetting itemColor = this.add(new ColorSetting(
			"item_color", "Item Color",
			"Color of every dropped item in Item Color mode, and fallback color of Category Colors mode.",
			AUTO_OTHER), GROUP_COLORS);

	private final ColorSetting weaponColor = this.add(new ColorSetting(
			"weapon_color", "Weapon Color",
			"Color of dropped weapons in Category Colors mode.",
			AUTO_WEAPON), GROUP_COLORS);

	private final ColorSetting armorColor = this.add(new ColorSetting(
			"armor_color", "Armor Color",
			"Color of dropped armor in Category Colors mode.",
			AUTO_ARMOR), GROUP_COLORS);

	private final ColorSetting toolColor = this.add(new ColorSetting(
			"tool_color", "Tool Color",
			"Color of dropped tools in Category Colors mode.",
			AUTO_TOOL), GROUP_COLORS);

	private final ColorSetting foodColor = this.add(new ColorSetting(
			"food_color", "Food Color",
			"Color of dropped food in Category Colors mode.",
			AUTO_FOOD), GROUP_COLORS);

	private final ColorSetting potionColor = this.add(new ColorSetting(
			"potion_color", "Potion Color",
			"Color of dropped potions in Category Colors mode.",
			AUTO_POTION), GROUP_COLORS);

	private final ColorSetting blockColor = this.add(new ColorSetting(
			"block_color", "Block Color",
			"Color of dropped block items in Category Colors mode.",
			AUTO_BLOCK), GROUP_COLORS);

	private final ColorSetting otherColor = this.add(new ColorSetting(
			"other_color", "Other Color",
			"Color of all other dropped items in Category Colors mode.",
			AUTO_OTHER), GROUP_COLORS);

	private final ColorSetting commonColor = this.add(new ColorSetting(
			"common_color", "Common Color",
			"Color of common-rarity items in Rarity Colors mode.",
			0xFFFFFF), GROUP_COLORS);

	private final ColorSetting uncommonColor = this.add(new ColorSetting(
			"uncommon_color", "Uncommon Color",
			"Color of uncommon-rarity items in Rarity Colors mode.",
			0xFFFF55), GROUP_COLORS);

	private final ColorSetting rareColor = this.add(new ColorSetting(
			"rare_color", "Rare Color",
			"Color of rare-rarity items in Rarity Colors mode.",
			0x55FFFF), GROUP_COLORS);

	private final ColorSetting epicColor = this.add(new ColorSetting(
			"epic_color", "Epic Color",
			"Color of epic-rarity items in Rarity Colors mode.",
			0xFF55FF), GROUP_COLORS);

	private final ColorSetting lootColor = this.add(new ColorSetting(
			"loot_color", "Loot Color",
			"Color of every dropped item in Loot Color mode.",
			0xFDE047), GROUP_COLORS);

	public ItemEspMod() {
		super(ID, "ItemESP",
				"Highlights dropped items and loot with boxes, outlines, glow, labels or tracers, also through walls.",
				ModCategory.RENDER);
		instance = this;
	}

	/**
	 * The mod when it is on, or null when ItemESP draws nothing.
	 */
	public static ItemEspMod active() {
		ItemEspMod mod = instance;
		return mod != null && mod.isEnabled() ? mod : null;
	}

	@Override
	public void onHudRender(GuiGraphics graphics, Minecraft client) {
		ItemEspRenderer.renderHud(graphics, client, this);
	}

	// ----- Target filter and categories. -----

	/**
	 * Tells whether an entity is a dropped item that ItemESP marks: it must be
	 * an ItemEntity with a stack that is not empty, not removed and alive, and
	 * it must pass the active Filter Mode. Removed, dead and picked-up item
	 * entities are never targets.
	 */
	public boolean isTarget(Entity entity, Entity localPlayer, Entity cameraEntity) {
		if (entity == null || entity == localPlayer || entity == cameraEntity) {
			return false;
		}

		if (entity.isRemoved() || !entity.isAlive()) {
			return false;
		}

		if (!(entity instanceof ItemEntity itemEntity)) {
			return false;
		}

		ItemStack stack = itemEntity.getItem();

		if (stack.isEmpty()) {
			return false;
		}

		return this.matchesActiveFilters(stack);
	}

	/**
	 * Tells whether a stack passes the active Filter Mode. Both accepts a stack
	 * that passes the Item Filters set or the Loot Filters set; Item Filters
	 * and Loot Filters accept only a stack that passes that set.
	 */
	public boolean matchesActiveFilters(ItemStack stack) {
		return switch (this.filterMode.get()) {
			case FILTER_ITEM -> this.matchesItemFilters(stack);
			case FILTER_LOOT -> this.matchesLootFilters(stack);
			default -> this.matchesItemFilters(stack) || this.matchesLootFilters(stack);
		};
	}

	/**
	 * Tells whether a stack passes the Item Filters set: every item belongs to
	 * exactly one category, and the switch of that category decides.
	 */
	public boolean matchesItemFilters(ItemStack stack) {
		Category category = categoryOf(stack);
		return category != null && this.isCategoryEnabled(category);
	}

	/**
	 * Tells whether a stack passes the Loot Filters set: the value filter and
	 * at least one enabled Loot Filters switch. Uses the registry identifier
	 * of the item, its item tags and its data components.
	 */
	public boolean matchesLootFilters(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}

		if (stack.getRarity().ordinal() < this.minimumRank()) {
			return false;
		}

		if (this.allItems.get()) {
			return true;
		}

		int bits = kindBits(stack.getItem());

		if (this.weapons.get() && (bits & KIND_WEAPON) != 0) {
			return true;
		}

		if (this.armor.get() && (bits & KIND_ARMOR) != 0) {
			return true;
		}

		if (this.tools.get() && (bits & KIND_TOOL) != 0) {
			return true;
		}

		if (this.ores.get() && (bits & KIND_ORE) != 0) {
			return true;
		}

		if (this.rareItems.get() && ((bits & KIND_RARE) != 0 || baseRarity(stack) != Rarity.COMMON)) {
			return true;
		}

		if (this.enchantedItems.get() && hasEnchantments(stack)) {
			return true;
		}

		if (this.food.get() && ((bits & KIND_CAKE) != 0 || stack.has(DataComponents.FOOD))) {
			return true;
		}

		if (this.potions.get() && (bits & KIND_POTION) != 0) {
			return true;
		}

		if (this.resources.get() && (bits & KIND_RESOURCE) != 0) {
			return true;
		}

		return this.customItems.get() && this.customItemList.contains(itemId(stack));
	}

	/**
	 * The category of a stack for the Item Filters set, or null for an empty
	 * stack. The category is computed once per item and cached, so the frame
	 * loop reads the cache only.
	 */
	public static Category categoryOf(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return null;
		}

		return CATEGORY_CACHE.computeIfAbsent(stack.getItem(), ItemEspMod::baseCategory);
	}

	/** The category of an item, computed once per item. */
	private static Category baseCategory(Item item) {
		var holder = item.builtInRegistryHolder();
		String path = itemPath(item);

		if (holder.is(ItemTags.HEAD_ARMOR) || holder.is(ItemTags.CHEST_ARMOR) || holder.is(ItemTags.LEG_ARMOR)
				|| holder.is(ItemTags.FOOT_ARMOR) || ARMOR_IDS.contains(path)) {
			return Category.ARMOR;
		}

		if (holder.is(ItemTags.SWORDS) || holder.is(ItemTags.AXES) || WEAPON_IDS.contains(path)) {
			return Category.WEAPON;
		}

		if (holder.is(ItemTags.PICKAXES) || holder.is(ItemTags.SHOVELS) || holder.is(ItemTags.HOES)
				|| TOOL_IDS.contains(path)) {
			return Category.TOOL;
		}

		if (item instanceof PotionItem || item instanceof TippedArrowItem || POTION_IDS.contains(path)) {
			return Category.POTION;
		}

		if (FOOD_IDS.contains(path) || item.getDefaultInstance().has(DataComponents.FOOD)) {
			return Category.FOOD;
		}

		if (item instanceof BlockItem) {
			return Category.BLOCK;
		}

		return Category.OTHER;
	}

	/** Category flags of an item for the Loot Filters set, computed once and reused every frame. */
	private static int kindBits(Item item) {
		return KIND_CACHE.computeIfAbsent(item, ItemEspMod::computeKindBits);
	}

	private static int computeKindBits(Item item) {
		var holder = item.builtInRegistryHolder();
		String path = itemPath(item);
		int bits = 0;

		if (holder.is(ItemTags.SWORDS) || holder.is(ItemTags.AXES) || WEAPON_IDS.contains(path)) {
			bits |= KIND_WEAPON;
		}

		if (holder.is(ItemTags.HEAD_ARMOR) || holder.is(ItemTags.CHEST_ARMOR) || holder.is(ItemTags.LEG_ARMOR)
				|| holder.is(ItemTags.FOOT_ARMOR) || ARMOR_IDS.contains(path)) {
			bits |= KIND_ARMOR;
		}

		if (holder.is(ItemTags.PICKAXES) || holder.is(ItemTags.SHOVELS) || holder.is(ItemTags.HOES)
				|| holder.is(ItemTags.AXES) || TOOL_IDS.contains(path)) {
			bits |= KIND_TOOL;
		}

		if (ORE_IDS.contains(path)) {
			bits |= KIND_ORE;
		}

		if (path.contains("netherite_") || RARE_IDS.contains(path)) {
			bits |= KIND_RARE;
		}

		if (FOOD_IDS.contains(path)) {
			bits |= KIND_CAKE;
		}

		if (item instanceof PotionItem || item instanceof TippedArrowItem || POTION_IDS.contains(path)) {
			bits |= KIND_POTION;
		}

		if (RESOURCE_IDS.contains(path)) {
			bits |= KIND_RESOURCE;
		}

		return bits;
	}

	private static String itemPath(Item item) {
		String id = registryId(item);
		return id.startsWith(MINECRAFT_NAMESPACE) ? id.substring(MINECRAFT_NAMESPACE.length()) : id;
	}

	private static String registryId(Item item) {
		Identifier id = BuiltInRegistries.ITEM.getKey(item);
		return id == null ? "minecraft:air" : id.toString();
	}

	/** True when the Item Filters switch of the category is on. */
	public boolean isCategoryEnabled(Category category) {
		return switch (category) {
			case WEAPON -> this.filterWeapons.get();
			case ARMOR -> this.filterArmor.get();
			case TOOL -> this.filterTools.get();
			case FOOD -> this.filterFood.get();
			case POTION -> this.filterPotions.get();
			case BLOCK -> this.filterBlocks.get();
			case OTHER -> this.filterOther.get();
		};
	}

	/**
	 * True when the stack carries enchantments: the normal enchantments of an
	 * enchanted item or the stored enchantments of an enchanted book.
	 */
	public static boolean hasEnchantments(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}

		return stack.isEnchanted()
				|| !stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).isEmpty();
	}

	/**
	 * The rarity of the item itself, before the game raises it for
	 * enchantments.
	 */
	public static Rarity baseRarity(ItemStack stack) {
		return stack.getOrDefault(DataComponents.RARITY, Rarity.COMMON);
	}

	/**
	 * The full registry identifier of the item, for example
	 * {@code minecraft:diamond_sword}.
	 */
	public static String itemId(ItemStack stack) {
		return registryId(stack.getItem());
	}

	/**
	 * The lowest rarity tier that passes the Minimum Value Filter: 0 for All,
	 * 1 for Uncommon or Higher, 2 for Rare or Higher and 3 for Epic Only.
	 */
	public int minimumRank() {
		return switch (this.minimumValue.get()) {
			case MIN_UNCOMMON -> 1;
			case MIN_RARE -> 2;
			case MIN_EPIC -> 3;
			default -> 0;
		};
	}

	// ----- Color. -----

	/**
	 * The opaque ARGB color of a dropped item, selected by Color Mode:
	 * Category Colors, Rarity Colors, Item Color or Loot Color.
	 */
	public int colorFor(ItemStack stack) {
		return switch (this.colorMode.get()) {
			case COLOR_RARITY -> this.rarityColor(stack);
			case COLOR_ITEM -> this.itemColor.getArgb();
			case COLOR_LOOT -> this.lootColor.getArgb();
			default -> this.categoryColor(stack);
		};
	}

	/** Category Colors mode: the color picker of the Item Filters category of the stack. */
	private int categoryColor(ItemStack stack) {
		Category category = categoryOf(stack);

		if (category == null) {
			return this.itemColor.getArgb();
		}

		return switch (category) {
			case WEAPON -> this.weaponColor.getArgb();
			case ARMOR -> this.armorColor.getArgb();
			case TOOL -> this.toolColor.getArgb();
			case FOOD -> this.foodColor.getArgb();
			case POTION -> this.potionColor.getArgb();
			case BLOCK -> this.blockColor.getArgb();
			case OTHER -> this.otherColor.getArgb();
		};
	}

	/** Rarity Colors mode: the color picker of the stack rarity, as the game reports it. */
	private int rarityColor(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return this.lootColor.getArgb();
		}

		return switch (stack.getRarity()) {
			case COMMON -> this.commonColor.getArgb();
			case UNCOMMON -> this.uncommonColor.getArgb();
			case RARE -> this.rareColor.getArgb();
			case EPIC -> this.epicColor.getArgb();
		};
	}

	// ----- Values for the renderer. -----

	public String mode() {
		return this.mode.get();
	}

	public double renderDistance() {
		return this.renderDistance.get();
	}

	public boolean throughWalls() {
		return this.throughWalls.get();
	}

	public boolean showItemName() {
		return this.showItemName.get();
	}

	public boolean showStackCount() {
		return this.showStackCount.get();
	}

	public boolean showDistance() {
		return this.showDistance.get();
	}

	public boolean showEnchantments() {
		return this.showEnchantments.get();
	}

	public double outlineThickness() {
		return this.outlineThickness.get();
	}

	/** Opacity of box fills, 0.0 to 1.0. */
	public double boxOpacity() {
		return this.boxOpacity.get() / 100.0;
	}

	/** Opacity of label backgrounds, 0.0 to 1.0. */
	public double backgroundOpacity() {
		return this.backgroundOpacity.get() / 100.0;
	}

	public double tracerThickness() {
		return this.tracerThickness.get();
	}
}
