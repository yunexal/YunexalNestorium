package com.yunexal.nestorium.climate;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.MusicInstrument;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Campfire;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Lightable;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmokingRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.MusicInstrumentMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Medieval Navigation, Seasonality, Baking Chain &amp; Hypothermia Manager for YunexalNestorium.
 */
public final class ClimateAndNavigationManager implements Listener {

    public static final String ID_BRASS_SEXTANT = "brass_sextant";
    public static final String ID_SIGNAL_BONFIRE = "signal_bonfire";
    public static final String ID_WAR_HORN = "war_horn";
    public static final String ID_WHEAT_FLOUR = "wheat_flour";
    public static final String ID_BREAD_DOUGH = "bread_dough";
    public static final String ID_MEAT_PIE = "meat_pie";
    public static final String ID_BAKED_BREAD = "baked_bread";

    private static final String EXT_OIL_LANTERN = "oil_lantern";
    private static final String EXT_AGED_BARLEY_ALE = "aged_barley_ale";
    private static final String EXT_ROYAL_MEAD = "royal_mead";
    private static final String EXT_NESTOR_RESERVE = "nestor_reserve";

    private static final long WARMTH_TASK_TICKS = 40L;
    private static final long BONFIRE_TASK_TICKS = 8L;
    private static final int BONFIRE_SMOKE_HEIGHT = 48;
    private static final double BONFIRE_ALERT_RADIUS = 500.0;
    private static final long BONFIRE_ALERT_COOLDOWN_MS = 15_000L;

    private static final double WAR_HORN_RADIUS = 300.0;
    private static final long WAR_HORN_COOLDOWN_MS = 6_000L;
    private static final long SEXTANT_COOLDOWN_MS = 750L;
    private static final long HINT_COOLDOWN_MS = 2_500L;

    private static final int HEAT_SOURCE_RADIUS = 6;
    private static final double COLD_CROP_TEMP_THRESHOLD = 0.25;
    private static final int HIGH_ALTITUDE_CROP_Y = 120;
    private static final double COLD_CROP_CANCEL_CHANCE = 0.75;

    private static final double WARMTH_MIN = 0.0;
    private static final double WARMTH_MAX = 100.0;
    private static final double WARMTH_COLD_WATER_DRAIN = 3.5;
    private static final double WARMTH_SNOW_BIOME_DRAIN = 1.5;
    private static final double WARMTH_RAIN_CHILL_DRAIN = 1.2;
    private static final double WARMTH_CAMPFIRE_RECOVERY = 6.0;
    private static final double WARMTH_SHELTER_RECOVERY = 1.5;
    private static final double WARMTH_HYPOTHERMIA_THRESHOLD = 25.0;
    private static final double WARMTH_FROSTBITE_THRESHOLD = 10.0;
    private static final double WARMTH_DRINK_BOOST = 40.0;
    private static final double WARMTH_PIE_BOOST = 25.0;

    private static final Set<Material> SEASONAL_CROPS = EnumSet.of(
            Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS,
            Material.PUMPKIN_STEM, Material.MELON_STEM, Material.TORCHFLOWER_CROP,
            Material.PITCHER_CROP, Material.SWEET_BERRY_BUSH, Material.SUGAR_CANE
    );
    private static final Set<Material> LEATHER_ARMOR_SET = EnumSet.of(
            Material.LEATHER_HELMET, Material.LEATHER_CHESTPLATE,
            Material.LEATHER_LEGGINGS, Material.LEATHER_BOOTS
    );
    private static final Set<Material> TORCH_HEAT_ITEMS = EnumSet.of(Material.TORCH, Material.SOUL_TORCH);
    private static final Set<Material> COOKED_PIE_MEATS = EnumSet.of(
            Material.COOKED_BEEF, Material.COOKED_PORKCHOP, Material.COOKED_MUTTON
    );

    private static final Map<String, String> BIOME_NAMES_UK = Map.ofEntries(
            Map.entry("plains", "Рівнини"), Map.entry("sunflower_plains", "Соняшникові луки"),
            Map.entry("forest", "Ліс"), Map.entry("flower_forest", "Квітковий ліс"),
            Map.entry("birch_forest", "Березовий гай"), Map.entry("dark_forest", "Темнолісся"),
            Map.entry("taiga", "Тайга"), Map.entry("old_growth_pine_taiga", "Соснова тайга"),
            Map.entry("old_growth_spruce_taiga", "Смерекова тайга"), Map.entry("snowy_taiga", "Засніжена тайга"),
            Map.entry("snowy_plains", "Засніжені рівнини"), Map.entry("ice_spikes", "Крижані шпилі"),
            Map.entry("snowy_slopes", "Снігові схили"), Map.entry("frozen_peaks", "Крижані вершини"),
            Map.entry("jagged_peaks", "Скелясті піки"), Map.entry("stony_peaks", "Кам'яні піки"),
            Map.entry("grove", "Сніговий гай"), Map.entry("meadow", "Високогірні луки"),
            Map.entry("cherry_grove", "Вишневий гай"), Map.entry("windswept_hills", "Вітряні пагорби"),
            Map.entry("windswept_forest", "Вітряний ліс"), Map.entry("swamp", "Болото"),
            Map.entry("mangrove_swamp", "Мангрові болота"), Map.entry("river", "Річка"),
            Map.entry("frozen_river", "Крижана річка"), Map.entry("beach", "Узбережжя"),
            Map.entry("snowy_beach", "Засніжений берег"), Map.entry("stony_shore", "Скелястий берег"),
            Map.entry("ocean", "Океан"), Map.entry("cold_ocean", "Холодний океан"),
            Map.entry("frozen_ocean", "Крижаний океан"), Map.entry("deep_ocean", "Глибокий океан"),
            Map.entry("deep_cold_ocean", "Холодні глибини"), Map.entry("deep_frozen_ocean", "Крижані глибини"),
            Map.entry("desert", "Пустеля"), Map.entry("savanna", "Савана"),
            Map.entry("badlands", "Пустище"), Map.entry("jungle", "Джунглі")
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;

    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Set<Location> activeSignalBonfires = ConcurrentHashMap.newKeySet();
    private final Map<Location, Long> bonfireAlertCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> hornCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> sextantCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> craftHintCooldowns = new ConcurrentHashMap<>();

    private BukkitTask warmthTask;
    private BukkitTask bonfireTask;
    private boolean frostDamageToggle = false;

    public ClimateAndNavigationManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.keys = Objects.requireNonNull(keys, "keys");
    }

    public void start() {
        registerRecipes();
        scanLoadedSignalBonfires();

        if (warmthTask != null) warmthTask.cancel();
        warmthTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickPlayerWarmth, WARMTH_TASK_TICKS, WARMTH_TASK_TICKS);

        if (bonfireTask != null) bonfireTask.cancel();
        bonfireTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickSignalBonfires, BONFIRE_TASK_TICKS, BONFIRE_TASK_TICKS);

        for (Player player : Bukkit.getOnlinePlayers()) {
            ensureWarmthInitialized(player);
        }
    }

    public void shutdown() {
        if (warmthTask != null) {
            warmthTask.cancel();
            warmthTask = null;
        }
        if (bonfireTask != null) {
            bonfireTask.cancel();
            bonfireTask = null;
        }
        for (NamespacedKey key : registeredRecipes) {
            Bukkit.removeRecipe(key);
        }
        registeredRecipes.clear();
        activeSignalBonfires.clear();
        bonfireAlertCooldowns.clear();
        hornCooldowns.clear();
        sextantCooldowns.clear();
        craftHintCooldowns.clear();
    }

    public List<String> getItemIds() {
        return List.of(ID_BRASS_SEXTANT, ID_SIGNAL_BONFIRE, ID_WAR_HORN, ID_WHEAT_FLOUR, ID_BREAD_DOUGH, ID_MEAT_PIE);
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) return null;
        int qty = Math.max(1, Math.min(64, amount));
        long now = System.currentTimeMillis();

        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_BRASS_SEXTANT, "sextant" -> createBrassSextant(qty);
            case ID_SIGNAL_BONFIRE, "bonfire" -> createSignalBonfire(qty);
            case ID_WAR_HORN, "horn" -> createWarHorn(qty);
            case ID_WHEAT_FLOUR, "flour" -> createWheatFlour(qty);
            case ID_BREAD_DOUGH, "dough" -> createBreadDough(qty);
            case ID_MEAT_PIE, "pie" -> createMeatPie(qty, now);
            case ID_BAKED_BREAD -> createBakedBread(qty, now);
            default -> null;
        };
    }

    // =========================================================================
    // CUSTOM ITEM BUILDERS & RECIPES
    // =========================================================================

    private ItemStack createBrassSextant(int amount) {
        return buildItem(Material.COMPASS, amount, ID_BRASS_SEXTANT, "Мідний Секстант (Навігатор)",
                TextColor.color(0xE09F3E), true, null, List.of(
                        line("Точний мореплавний прилад для орієнтування без карт.", NamedTextColor.GRAY),
                        Component.empty(),
                        line("▸ ПКМ — зняти пеленг, висоту, час доби та курс на базу", NamedTextColor.YELLOW),
                        line("▸ Shift + ПКМ — зафіксувати Точку Орієнтиру (База / Замок)", NamedTextColor.AQUA),
                        line("▸ Стрілка компаса автоматично вказує на збережений дім.", NamedTextColor.DARK_GRAY)
                ));
    }

    private ItemStack createSignalBonfire(int amount) {
        return buildItem(Material.CAMPFIRE, amount, ID_SIGNAL_BONFIRE, "Сигнальне Вогнище Тривоги",
                TextColor.color(0xFF6B35), true, null, List.of(
                        line("Смоляна сигнальна жаровня, набита сирим сіном і вугіллям.", NamedTextColor.GRAY),
                        Component.empty(),
                        line("▸ Піднімає стовп чорного диму на +48 блоків у небо", NamedTextColor.GOLD),
                        line("▸ Сповіщає союзників за 500 блоків напрямком на тривогу", NamedTextColor.YELLOW),
                        line("▸ Також слугує потужним джерелом тепла від морозу.", NamedTextColor.AQUA)
                ));
    }

    private ItemStack createWarHorn(int amount) {
        ItemStack horn = buildItem(Material.GOAT_HORN, amount, ID_WAR_HORN, "Бойовий Ріг Скликання",
                NamedTextColor.GOLD, true, null, List.of(
                        line("Окутий міддю та золотом ріг фортечної варти.", NamedTextColor.GRAY),
                        Component.empty(),
                        line("▸ ПКМ — засурмити на всю округу (чутно за 300 блоків)", NamedTextColor.YELLOW),
                        line("▸ Вказує союзникам точний напрямок і відстань до вас", NamedTextColor.GREEN),
                        line("▸ Перезарядка сигналу: 6 секунд.", NamedTextColor.DARK_GRAY)
                ));
        ItemMeta meta = horn.getItemMeta();
        if (meta != null) {
            if (meta instanceof MusicInstrumentMeta instrumentMeta) {
                instrumentMeta.setInstrument(MusicInstrument.CALL_GOAT_HORN);
            }
            meta.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
            horn.setItemMeta(meta);
        }
        return horn;
    }

    private ItemStack createWheatFlour(int amount) {
        return buildItem(Material.BONE_MEAL, amount, ID_WHEAT_FLOUR, "Пшеничне Борошно",
                NamedTextColor.WHITE, true, null, List.of(
                        line("Біле млинове борошно тонкого помолу.", NamedTextColor.GRAY),
                        Component.empty(),
                        line("▸ Змішайте з Відром або Пляшкою Води для Тіста", NamedTextColor.YELLOW),
                        line("▸ Непридатне для підживлення посівів на землі.", NamedTextColor.DARK_GRAY)
                ));
    }

    private ItemStack createBreadDough(int amount) {
        return buildItem(Material.CLAY_BALL, amount, ID_BREAD_DOUGH, "Сире Хлібне Тісто",
                TextColor.color(0xF4D35E), true, null, List.of(
                        line("Пружний заміс борошна на джерельній воді.", NamedTextColor.GRAY),
                        Component.empty(),
                        line("▸ Випікайте у Печі або Коптильні, щоб спекти Хліб", NamedTextColor.GOLD),
                        line("▸ З'єднайте зі смаженим м'ясом для М'ясного Пирога.", NamedTextColor.YELLOW)
                ));
    }

    private ItemStack createMeatPie(int amount, long timestampMs) {
        return buildItem(Material.PUMPKIN_PIE, amount, ID_MEAT_PIE, "Ситний М'ясний Пиріг",
                TextColor.color(0xE07A5F), true, timestampMs, List.of(
                        line("Рум'яна скоринка з соковитою м'ясною начинкою.", NamedTextColor.GRAY),
                        Component.empty(),
                        line("▸ Відновлює +6 ситості та високе насичення", NamedTextColor.GOLD),
                        line("▸ Зігріває тіло в лютий холод (+25% тепла).", NamedTextColor.AQUA)
                ));
    }

    private ItemStack createBakedBread(int amount, long timestampMs) {
        return buildItem(Material.BREAD, amount, null, "Хрусткий Печений Хліб",
                TextColor.color(0xE9C46A), false, timestampMs, List.of(
                        line("Свіжоспечений буханець з рум'яною скоринкою.", NamedTextColor.GRAY),
                        line("Можна засолити у Похідні Сухарі.", NamedTextColor.DARK_GRAY)
                ));
    }

    private ItemStack buildItem(Material material, int amount, String itemId, String title, TextColor titleColor,
                                boolean bold, Long foodTimestampMs, List<Component> lore) {
        ItemStack item = new ItemStack(material, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            Component display = Component.text(title, titleColor).decoration(TextDecoration.ITALIC, false);
            if (bold) {
                display = display.decoration(TextDecoration.BOLD, true);
            }
            meta.displayName(display);
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            if (itemId != null) {
                pdc.set(keys.itemId, PersistentDataType.STRING, itemId);
            }
            if (foodTimestampMs != null) {
                pdc.set(keys.foodTimestamp, PersistentDataType.LONG, foodTimestampMs);
                pdc.set(keys.foodPreserved, PersistentDataType.INTEGER, 0);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private void registerRecipes() {
        NamespacedKey sextantKey = new NamespacedKey(plugin, "recipe_" + ID_BRASS_SEXTANT);
        ShapedRecipe sextant = new ShapedRecipe(sextantKey, createBrassSextant(1));
        sextant.shape(" C ", "CMC", " G ");
        sextant.setIngredient('C', Material.COPPER_INGOT);
        sextant.setIngredient('M', Material.COMPASS);
        sextant.setIngredient('G', Material.GLASS_PANE);
        registerRecipe(sextantKey, sextant);

        NamespacedKey bonfireKey = new NamespacedKey(plugin, "recipe_" + ID_SIGNAL_BONFIRE);
        ShapedRecipe bonfire = new ShapedRecipe(bonfireKey, createSignalBonfire(1));
        bonfire.shape(" H ", "BFB", " H ");
        bonfire.setIngredient('H', Material.HAY_BLOCK);
        bonfire.setIngredient('B', Material.COAL_BLOCK);
        bonfire.setIngredient('F', Material.CAMPFIRE);
        registerRecipe(bonfireKey, bonfire);

        NamespacedKey hornKey = new NamespacedKey(plugin, "recipe_" + ID_WAR_HORN);
        ShapedRecipe horn = new ShapedRecipe(hornKey, createWarHorn(1));
        horn.shape("C C", " H ", " G ");
        horn.setIngredient('C', Material.COPPER_INGOT);
        horn.setIngredient('H', Material.GOAT_HORN);
        horn.setIngredient('G', Material.GOLD_NUGGET);
        registerRecipe(hornKey, horn);

        NamespacedKey flourKey = new NamespacedKey(plugin, "recipe_" + ID_WHEAT_FLOUR);
        ShapelessRecipe flour = new ShapelessRecipe(flourKey, createWheatFlour(2));
        flour.addIngredient(3, Material.WHEAT);
        registerRecipe(flourKey, flour);

        NamespacedKey doughBucketKey = new NamespacedKey(plugin, "recipe_" + ID_BREAD_DOUGH + "_bucket");
        ShapelessRecipe doughBucket = new ShapelessRecipe(doughBucketKey, createBreadDough(2));
        doughBucket.addIngredient(Material.BONE_MEAL);
        doughBucket.addIngredient(Material.WATER_BUCKET);
        registerRecipe(doughBucketKey, doughBucket);

        NamespacedKey doughBottleKey = new NamespacedKey(plugin, "recipe_" + ID_BREAD_DOUGH + "_bottle");
        ShapelessRecipe doughBottle = new ShapelessRecipe(doughBottleKey, createBreadDough(2));
        doughBottle.addIngredient(Material.BONE_MEAL);
        doughBottle.addIngredient(Material.POTION);
        registerRecipe(doughBottleKey, doughBottle);

        NamespacedKey pieKey = new NamespacedKey(plugin, "recipe_" + ID_MEAT_PIE);
        ShapelessRecipe pie = new ShapelessRecipe(pieKey, createMeatPie(1, System.currentTimeMillis()));
        pie.addIngredient(Material.CLAY_BALL);
        pie.addIngredient(new RecipeChoice.MaterialChoice(Material.COOKED_BEEF, Material.COOKED_PORKCHOP, Material.COOKED_MUTTON));
        registerRecipe(pieKey, pie);

        RecipeChoice doughChoice = new RecipeChoice.ExactChoice(createBreadDough(1));
        ItemStack bakedSample = createBakedBread(1, 0L);

        NamespacedKey furnaceKey = new NamespacedKey(plugin, "recipe_bake_bread_furnace");
        registerRecipe(furnaceKey, new FurnaceRecipe(furnaceKey, bakedSample, doughChoice, 0.35f, 200));

        NamespacedKey smokerKey = new NamespacedKey(plugin, "recipe_bake_bread_smoker");
        registerRecipe(smokerKey, new SmokingRecipe(smokerKey, bakedSample, doughChoice, 0.35f, 100));
    }

    private void registerRecipe(NamespacedKey key, Recipe recipe) {
        Bukkit.removeRecipe(key);
        if (Bukkit.addRecipe(recipe)) {
            registeredRecipes.add(key);
        }
    }

    // =========================================================================
    // SEXTANT, WAR HORN, FLOUR PROTECTION & BONFIRE INTERACTION
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        Player player = event.getPlayer();

        // Prevent wheat_flour (BONE_MEAL) in either hand from fertilizing crops or grass
        if (action == Action.RIGHT_CLICK_BLOCK && isCustomItem(event.getItem(), ID_WHEAT_FLOUR)) {
            event.setCancelled(true);
            sendThrottledHint(player, craftHintCooldowns,
                    "🌾 Пшеничне Борошно не є добривом — змішайте його з водою для тіста!", NamedTextColor.YELLOW);
            return;
        }

        if (event.getHand() != EquipmentSlot.HAND || (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }

        Block clicked = event.getClickedBlock();
        boolean blockStation = action == Action.RIGHT_CLICK_BLOCK && clicked != null && isInteractiveStation(clicked) && !player.isSneaking();
        ItemStack mainHand = player.getInventory().getItemInMainHand();

        if (isCustomItem(mainHand, ID_BRASS_SEXTANT)) {
            if (blockStation) return;
            event.setCancelled(true);
            handleBrassSextant(player, mainHand);
            return;
        }

        if (isCustomItem(mainHand, ID_WAR_HORN)) {
            if (blockStation) return;
            event.setCancelled(true);
            handleWarHorn(player);
            return;
        }

        if (action == Action.RIGHT_CLICK_BLOCK && clicked != null && isSignalBonfireBlock(clicked)) {
            boolean wasLit = clicked.getBlockData() instanceof org.bukkit.block.data.type.Campfire data && data.isLit();
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!isSignalBonfireBlock(clicked)) return;
                boolean nowLit = clicked.getBlockData() instanceof org.bukkit.block.data.type.Campfire data && data.isLit();
                Location norm = normalizeBlockLoc(clicked.getLocation());
                activeSignalBonfires.add(norm);
                if (!wasLit && nowLit) {
                    announceSignalBonfire(norm, player);
                }
            });
        }
    }

    private void handleBrassSextant(Player player, ItemStack sextant) {
        long now = System.currentTimeMillis();
        Long readyAt = sextantCooldowns.get(player.getUniqueId());
        if (readyAt != null && now < readyAt) return;
        sextantCooldowns.put(player.getUniqueId(), now + SEXTANT_COOLDOWN_MS);

        Location current = player.getLocation();
        if (player.isSneaking()) {
            saveSextantAnchor(player, sextant, current);
            return;
        }

        String facing = directionFromYaw(current.getYaw());
        String timeLabel = formatWorldTime(current.getWorld());
        String biomeName = formatBiomeName(current.getBlock().getBiome());
        String anchorSegment = resolveAnchorSegment(player, sextant, current);

        player.playSound(current, Sound.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 0.8f, 1.25f);
        player.sendMessage(Component.text("🧭 Секстант: ", NamedTextColor.GOLD)
                .append(Component.text("Курс " + facing, NamedTextColor.WHITE))
                .append(Component.text(" | Висота: " + current.getBlockY() + "м", NamedTextColor.AQUA))
                .append(Component.text(" | Час: " + timeLabel, NamedTextColor.YELLOW))
                .append(Component.text(" | Біом: " + biomeName, NamedTextColor.GREEN))
                .append(Component.text(" | " + anchorSegment, NamedTextColor.LIGHT_PURPLE)));
    }

    private void saveSextantAnchor(Player player, ItemStack sextant, Location loc) {
        World world = loc.getWorld();
        ItemMeta meta = sextant.getItemMeta();
        if (world == null || meta == null) return;

        int bx = loc.getBlockX(), by = loc.getBlockY(), bz = loc.getBlockZ();
        meta.getPersistentDataContainer().set(keys.sextantAnchor, PersistentDataType.STRING, world.getName() + ";" + bx + ";" + by + ";" + bz);
        meta.lore(List.of(
                line("Точний мореплавний прилад для орієнтування без карт.", NamedTextColor.GRAY),
                Component.empty(),
                line("⚓ Точка Орієнтиру зафіксована (Висота: " + by + "м)", NamedTextColor.GREEN),
                line("▸ ПКМ — зняти пеленг, час доби, біом та курс на базу", NamedTextColor.YELLOW),
                line("▸ Shift + ПКМ — оновити Точку Орієнтиру (База / Замок)", NamedTextColor.AQUA)
        ));
        sextant.setItemMeta(meta);
        player.setCompassTarget(new Location(world, bx + 0.5, by, bz + 0.5));
        player.playSound(loc, Sound.ITEM_LODESTONE_COMPASS_LOCK, 1.0f, 1.15f);
        world.spawnParticle(Particle.WAX_ON, loc.clone().add(0, 1.2, 0), 12, 0.3, 0.3, 0.3, 0.02);

        player.sendMessage(Component.text("⚓ [Секстант] ", NamedTextColor.GOLD)
                .append(Component.text("Точку Орієнтиру (База / Замок) зафіксовано на висоті " + by + "м! Стрілка компаса вказує додому.", NamedTextColor.GREEN)));
    }

    private String resolveAnchorSegment(Player player, ItemStack sextant, Location current) {
        ItemMeta meta = sextant.getItemMeta();
        String raw = meta != null ? meta.getPersistentDataContainer().get(keys.sextantAnchor, PersistentDataType.STRING) : null;
        if (raw == null || raw.isBlank()) return "База: не задана (Shift+ПКМ)";

        String[] parts = raw.split(";");
        if (parts.length != 4) return "База: пошкоджений запис";

        World anchorWorld = Bukkit.getWorld(parts[0]);
        if (anchorWorld == null || !anchorWorld.equals(current.getWorld())) {
            return "База: інший вимір (" + parts[0] + ")";
        }
        try {
            Location anchor = new Location(anchorWorld, Integer.parseInt(parts[1]) + 0.5,
                    Integer.parseInt(parts[2]), Integer.parseInt(parts[3]) + 0.5);
            player.setCompassTarget(anchor);
            double dx = anchor.getX() - current.getX();
            double dz = anchor.getZ() - current.getZ();
            long distance = Math.round(Math.hypot(dx, dz));
            return distance <= 4 ? "До бази: поруч (" + distance + "м)"
                    : "До бази: " + distance + "м (" + directionFromDelta(dx, dz) + ")";
        } catch (NumberFormatException ex) {
            return "База: невірно збережена";
        }
    }

    private void handleWarHorn(Player player) {
        long now = System.currentTimeMillis();
        Long readyAt = hornCooldowns.get(player.getUniqueId());
        if (readyAt != null && now < readyAt) {
            long secLeft = Math.max(1L, (readyAt - now + 999L) / 1000L);
            player.sendActionBar(Component.text("📯 Бойовий ріг перезаряджається (" + secLeft + "с)...", NamedTextColor.GRAY));
            return;
        }
        hornCooldowns.put(player.getUniqueId(), now + WAR_HORN_COOLDOWN_MS);

        Location origin = player.getLocation();
        World world = origin.getWorld();
        if (world == null) return;

        world.playSound(origin, Sound.EVENT_RAID_HORN, 19.0f, 0.92f);
        world.playSound(origin, Sound.ITEM_GOAT_HORN_SOUND_0, 19.0f, 0.88f);
        world.spawnParticle(Particle.CLOUD, origin.clone().add(0, 1.5, 0), 18, 0.6, 0.25, 0.6, 0.04);
        world.spawnParticle(Particle.WAX_ON, origin.clone().add(0, 1.5, 0), 12, 0.4, 0.3, 0.4, 0.02);

        int heardCount = 0;
        for (Player other : world.getPlayers()) {
            if (other.equals(player)) continue;
            double dist = other.getLocation().distance(origin);
            if (dist <= WAR_HORN_RADIUS) {
                heardCount++;
                String dir = directionFromDelta(origin.getX() - other.getLocation().getX(), origin.getZ() - other.getLocation().getZ());
                long approxDist = Math.max(5L, Math.round(dist / 5.0) * 5L);
                other.sendMessage(Component.text("📯 [Бойовий Ріг] ", NamedTextColor.GOLD)
                        .append(Component.text("З боку " + dir + " (~" + approxDist + "м) лунає заклик від ", NamedTextColor.YELLOW))
                        .append(Component.text(player.getName(), NamedTextColor.WHITE))
                        .append(Component.text("!", NamedTextColor.YELLOW)));
            }
        }
        String allyNote = heardCount > 0 ? " (почули: " + heardCount + ")" : " (поблизу нікого немає)";
        player.sendActionBar(Component.text("📯 Ви засурмили в Бойовий Ріг!" + allyNote, NamedTextColor.GOLD));
    }

    // =========================================================================
    // SIGNAL BONFIRE TOWERS (500-BLOCK ALERT & +48B BLACK SMOKE COLUMN)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        Player player = event.getPlayer();

        if (block.getType() == Material.CAMPFIRE && isCustomItem(event.getItemInHand(), ID_SIGNAL_BONFIRE)) {
            boolean isLit = false;
            if (block.getBlockData() instanceof org.bukkit.block.data.type.Campfire campfireData) {
                campfireData.setSignalFire(true);
                isLit = campfireData.isLit();
                block.setBlockData(campfireData, false);
            }
            if (block.getState() instanceof Campfire campfireState) {
                campfireState.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_SIGNAL_BONFIRE);
                campfireState.update(true);
            }
            Location normalized = normalizeBlockLoc(block.getLocation());
            activeSignalBonfires.add(normalized);
            if (isLit) announceSignalBonfire(normalized, player);
            return;
        }

        if (block.getWorld().getEnvironment() == World.Environment.NORMAL && SEASONAL_CROPS.contains(block.getType())
                && (block.getTemperature() < COLD_CROP_TEMP_THRESHOLD || block.getY() > HIGH_ALTITUDE_CROP_Y)
                && !hasNearbyHeatSource(block, HEAT_SOURCE_RADIUS, true)) {
            sendThrottledHint(player, craftHintCooldowns,
                    "❄ Холодний клімат сповільнює ріст на 75%! Поставте поруч вогнище, піч або смолоскип (до 6 бл.).",
                    NamedTextColor.AQUA);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (!isSignalBonfireBlock(block)) return;

        Location norm = normalizeBlockLoc(block.getLocation());
        activeSignalBonfires.remove(norm);
        bonfireAlertCooldowns.remove(norm);
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE && event.isDropItems()) {
            event.setDropItems(false);
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), createSignalBonfire(1));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        handleExplodedBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        handleExplodedBlocks(event.blockList());
    }

    private void handleExplodedBlocks(List<Block> blocks) {
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block block = it.next();
            if (isSignalBonfireBlock(block)) {
                Location norm = normalizeBlockLoc(block.getLocation());
                activeSignalBonfires.remove(norm);
                bonfireAlertCooldowns.remove(norm);
                it.remove();
                block.setType(Material.AIR);
                block.getWorld().dropItemNaturally(norm.clone().add(0.5, 0.5, 0.5), createSignalBonfire(1));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChunkLoad(ChunkLoadEvent event) {
        scanChunkForSignalBonfires(event.getChunk());
    }

    private void scanLoadedSignalBonfires() {
        for (World world : Bukkit.getWorlds()) {
            for (Chunk chunk : world.getLoadedChunks()) {
                scanChunkForSignalBonfires(chunk);
            }
        }
    }

    private void scanChunkForSignalBonfires(Chunk chunk) {
        for (BlockState state : chunk.getTileEntities(block -> block.getType() == Material.CAMPFIRE, false)) {
            if (state instanceof Campfire campfire
                    && ID_SIGNAL_BONFIRE.equals(campfire.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING))) {
                activeSignalBonfires.add(normalizeBlockLoc(state.getLocation()));
            }
        }
    }

    private void announceSignalBonfire(Location bonfireLoc, Player igniter) {
        long now = System.currentTimeMillis();
        Long cooldownUntil = bonfireAlertCooldowns.get(bonfireLoc);
        if (cooldownUntil != null && now < cooldownUntil) return;
        bonfireAlertCooldowns.put(bonfireLoc, now + BONFIRE_ALERT_COOLDOWN_MS);

        World world = bonfireLoc.getWorld();
        if (world == null) return;
        Location center = bonfireLoc.clone().add(0.5, 0.8, 0.5);
        world.playSound(center, Sound.ITEM_FIRECHARGE_USE, 2.5f, 0.7f);
        world.spawnParticle(Particle.FLAME, center, 24, 0.3, 0.3, 0.3, 0.06, null, true);

        for (Player recipient : world.getPlayers()) {
            double dist = recipient.getLocation().distance(center);
            if (dist > BONFIRE_ALERT_RADIUS) continue;

            if (igniter != null && recipient.equals(igniter)) {
                recipient.sendMessage(Component.text("🔥 [Сигнальна Вежа] ", NamedTextColor.GOLD)
                        .append(Component.text("Ви запалили Сигнальне Вогнище! Стовп чорного диму здіймається на +48 блоків.", NamedTextColor.YELLOW)));
                continue;
            }
            String dir = directionFromDelta(center.getX() - recipient.getLocation().getX(), center.getZ() - recipient.getLocation().getZ());
            long approxDist = Math.max(10L, Math.round(dist / 10.0) * 10L);
            recipient.sendMessage(Component.text(
                    "🔥 На обрії піднявся стовп чорного диму сигнальної вежі (" + dir + ", ~" + approxDist + "м)!",
                    NamedTextColor.GOLD));
        }
    }

    private void tickSignalBonfires() {
        long timeMs = System.currentTimeMillis();
        Iterator<Location> it = activeSignalBonfires.iterator();
        while (it.hasNext()) {
            Location loc = it.next();
            World world = loc.getWorld();
            if (world == null) {
                it.remove();
                continue;
            }
            if (!world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) continue;

            Block block = loc.getBlock();
            if (!isSignalBonfireBlock(block)) {
                it.remove();
                continue;
            }
            if (!(block.getBlockData() instanceof org.bukkit.block.data.type.Campfire data) || !data.isLit()) continue;

            double cx = loc.getX() + 0.5;
            double cz = loc.getZ() + 0.5;
            world.spawnParticle(Particle.FLAME, cx, loc.getY() + 0.65, cz, 4, 0.18, 0.15, 0.18, 0.02, null, true);
            for (int dy = 2; dy <= BONFIRE_SMOKE_HEIGHT; dy += 4) {
                double swayX = Math.sin((dy + timeMs * 0.002) * 0.18) * 0.28;
                double swayZ = Math.cos((dy + timeMs * 0.002) * 0.18) * 0.28;
                Location columnLoc = new Location(world, cx + swayX, loc.getY() + dy, cz + swayZ);
                world.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, columnLoc, 2, 0.25, 0.9, 0.25, 0.015, null, true);
                if (dy <= 26) {
                    world.spawnParticle(Particle.LARGE_SMOKE, columnLoc, 2, 0.22, 0.65, 0.22, 0.01, null, true);
                }
            }
        }
    }

    // =========================================================================
    // BAKING CHAIN (FLOUR -> DOUGH -> BREAD / MEAT PIE) & SEASONAL FARMING
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareItemCraft(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        ItemStack result = inv.getResult();
        if (result == null || result.getType().isAir()) return;

        if (result.getType() == Material.BREAD && hasMaterialInMatrix(inv.getMatrix(), Material.WHEAT)) {
            if (isOnlyWheatIngredients(inv.getMatrix(), 3)) {
                inv.setResult(createWheatFlour(2));
                notifyViewers(inv, "🌾 Прямий крафт хліба вимкнено! Змелено Борошно — замісіть Тісто з водою та спечіть у Печі.", NamedTextColor.YELLOW);
            } else {
                inv.setResult(null);
                notifyViewers(inv, "🌾 Прямий крафт хліба з пшениці заборонено! Борошно -> Тісто -> Піч.", NamedTextColor.RED);
            }
            return;
        }

        String resultId = getCustomItemId(result);
        if (resultId == null) {
            if (hasCustomItemInMatrix(inv.getMatrix(), ID_WHEAT_FLOUR) || hasCustomItemInMatrix(inv.getMatrix(), ID_BREAD_DOUGH)) {
                inv.setResult(null);
            }
            return;
        }

        if (ID_BREAD_DOUGH.equals(resultId) && !validateBreadDoughMatrix(inv.getMatrix())) {
            inv.setResult(null);
            notifyViewers(inv, "🌾 Для Тіста потрібні саме Пшеничне Борошно та чиста вода!", NamedTextColor.RED);
        } else if (ID_MEAT_PIE.equals(resultId)) {
            if (!validateMeatPieMatrix(inv.getMatrix())) {
                inv.setResult(null);
                notifyViewers(inv, "🥧 Для М'ясного Пирога потрібне саме Сире Хлібне Тісто!", NamedTextColor.RED);
            } else {
                inv.setResult(createMeatPie(1, System.currentTimeMillis()));
            }
        }
    }

    private boolean validateBreadDoughMatrix(ItemStack[] matrix) {
        boolean foundFlour = false;
        boolean foundWater = false;
        for (ItemStack item : matrix) {
            if (item == null || item.getType().isAir()) continue;
            Material type = item.getType();
            if (type == Material.BONE_MEAL) {
                if (!isCustomItem(item, ID_WHEAT_FLOUR)) return false;
                foundFlour = true;
            } else if (type == Material.WATER_BUCKET) {
                foundWater = true;
            } else if (type == Material.POTION) {
                if (!isPlainWaterBottle(item)) return false;
                foundWater = true;
            } else {
                return false;
            }
        }
        return foundFlour && foundWater;
    }

    private boolean validateMeatPieMatrix(ItemStack[] matrix) {
        boolean foundDough = false;
        boolean foundMeat = false;
        for (ItemStack item : matrix) {
            if (item == null || item.getType().isAir()) continue;
            Material type = item.getType();
            if (type == Material.CLAY_BALL) {
                if (!isCustomItem(item, ID_BREAD_DOUGH)) return false;
                foundDough = true;
            } else if (COOKED_PIE_MEATS.contains(type)) {
                foundMeat = true;
            } else {
                return false;
            }
        }
        return foundDough && foundMeat;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onFurnaceSmelt(FurnaceSmeltEvent event) {
        ItemStack source = event.getSource();
        if (source == null || source.getType() != Material.CLAY_BALL) return;

        if (isCustomItem(source, ID_BREAD_DOUGH)) {
            event.setResult(createBakedBread(1, System.currentTimeMillis()));
            return;
        }
        if (event.getBlock().getType() == Material.SMOKER) {
            event.setCancelled(true);
        } else if (event.getResult().getType() == Material.BREAD) {
            event.setResult(new ItemStack(Material.BRICK));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockGrow(BlockGrowEvent event) {
        Block block = event.getBlock();
        if (block.getWorld().getEnvironment() != World.Environment.NORMAL || !SEASONAL_CROPS.contains(block.getType())) {
            return;
        }
        if (block.getTemperature() >= COLD_CROP_TEMP_THRESHOLD && block.getY() <= HIGH_ALTITUDE_CROP_Y) {
            return;
        }
        if (hasNearbyHeatSource(block, HEAT_SOURCE_RADIUS, true)) {
            return;
        }
        if (ThreadLocalRandom.current().nextDouble() < COLD_CROP_CANCEL_CHANCE) {
            event.setCancelled(true);
            if (ThreadLocalRandom.current().nextDouble() < 0.15) {
                block.getWorld().spawnParticle(Particle.SNOWFLAKE, block.getLocation().add(0.5, 0.6, 0.5), 2, 0.25, 0.2, 0.25, 0.01);
            }
        }
    }

    // =========================================================================
    // HYPOTHERMIA, RAIN CHILL, CAMPFIRE WARMTH & CONSUMABLES
    // =========================================================================

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        ensureWarmthInitialized(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        event.getPlayer().setFreezeTicks(0);
        setPlayerWarmth(event.getPlayer(), WARMTH_MAX);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerItemConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (!item.hasItemMeta()) return;

        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        String drinkType = pdc.get(keys.drinkType, PersistentDataType.STRING);
        if (EXT_AGED_BARLEY_ALE.equals(drinkType) || EXT_ROYAL_MEAD.equals(drinkType) || EXT_NESTOR_RESERVE.equals(drinkType)) {
            double oldWarmth = getPlayerWarmth(player);
            double updated = clampWarmth(oldWarmth + WARMTH_DRINK_BOOST);
            setPlayerWarmth(player, updated);
            player.setFreezeTicks(0);
            if (oldWarmth < 75.0) {
                player.sendMessage(Component.text("🔥 Зігріваючий напій розливає тепло по тілу (+"
                        + (int) WARMTH_DRINK_BOOST + "% тепла, зараз " + Math.round(updated) + "%)!", NamedTextColor.GOLD));
            }
            return;
        }

        if (ID_MEAT_PIE.equals(pdc.get(keys.itemId, PersistentDataType.STRING))) {
            player.setFoodLevel(Math.min(20, player.getFoodLevel() + 6));
            player.setSaturation(Math.min(20.0f, player.getSaturation() + 10.0f));
            setPlayerWarmth(player, clampWarmth(getPlayerWarmth(player) + WARMTH_PIE_BOOST));
            player.setFreezeTicks(Math.max(0, player.getFreezeTicks() - 80));
            player.sendActionBar(Component.text("🥧 Ситний М'ясний Пиріг насичує та зігріває (+25% тепла)!", NamedTextColor.GOLD));
        }
    }

    private void tickPlayerWarmth() {
        frostDamageToggle = !frostDamageToggle;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isOnline() || player.isDead()) continue;
            GameMode mode = player.getGameMode();
            if (mode != GameMode.SURVIVAL && mode != GameMode.ADVENTURE) continue;

            double oldWarmth = getPlayerWarmth(player);
            boolean nearFire = hasNearbyHeatSource(player.getLocation().getBlock(), HEAT_SOURCE_RADIUS, false);
            double newWarmth = clampWarmth(oldWarmth + calculateWarmthDelta(player, nearFire));
            setPlayerWarmth(player, newWarmth);
            applyHypothermiaState(player, oldWarmth, newWarmth, nearFire);
        }
    }

    private double calculateWarmthDelta(Player player, boolean nearFire) {
        World world = player.getWorld();
        if (world.getEnvironment() == World.Environment.NETHER || nearFire) {
            return WARMTH_CAMPFIRE_RECOVERY;
        }

        Location loc = player.getLocation();
        double temp = loc.getBlock().getTemperature();
        double coldDrain = 0.0;

        if (player.isInWater() && (temp < 0.9 || isNightTime(world))) coldDrain += WARMTH_COLD_WATER_DRAIN;
        if (temp < 0.2 || loc.getBlockY() > 150) coldDrain += WARMTH_SNOW_BIOME_DRAIN;
        if (world.hasStorm() && temp < 1.5 && isExposedToSky(player, world)) coldDrain += WARMTH_RAIN_CHILL_DRAIN;

        if (coldDrain <= 0.0) {
            return temp >= 0.25 ? WARMTH_SHELTER_RECOVERY : 0.0;
        }

        int leatherPieces = countLeatherArmorPieces(player);
        if (leatherPieces > 0) {
            coldDrain *= (1.0 - 0.125 * leatherPieces); // Full leather set (4 pcs) halves cold drain
        }
        if (hasHeldWarmthDefense(player)) {
            coldDrain *= 0.65;
        }
        return -coldDrain;
    }

    private void applyHypothermiaState(Player player, double oldWarmth, double newWarmth, boolean nearFire) {
        int warmthPct = (int) Math.round(newWarmth);
        if (newWarmth < WARMTH_HYPOTHERMIA_THRESHOLD) {
            player.setFreezeTicks(Math.min(180, player.getFreezeTicks() + 30));
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 70, 0, true, false, true));

            if (newWarmth < WARMTH_FROSTBITE_THRESHOLD && frostDamageToggle) {
                player.damage(1.0, DamageSource.builder(DamageType.FREEZE).build());
                player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT_FREEZE, 0.7f, 1.0f);
            }

            NamedTextColor color = newWarmth < WARMTH_FROSTBITE_THRESHOLD ? NamedTextColor.RED : NamedTextColor.AQUA;
            player.sendActionBar(Component.text(
                    "❄ Переохолодження (" + warmthPct + "%)! Зігрійтесь біля вогнища, одягніть шкіряне хутро або випийте медовухи!",
                    color));
            return;
        }

        if (player.getFreezeTicks() > 0) {
            player.setFreezeTicks(Math.max(0, player.getFreezeTicks() - (nearFire ? 60 : 30)));
        }
        if (nearFire && oldWarmth < 95.0 && newWarmth > oldWarmth) {
            player.sendActionBar(Component.text("🔥 Тепло вогнища зігріває вас (" + warmthPct + "%)", NamedTextColor.GOLD));
        }
    }

    // =========================================================================
    // HELPERS
    // =========================================================================

    private boolean hasNearbyHeatSource(Block center, int radius, boolean includeTorches) {
        World world = center.getWorld();
        int cx = center.getX(), cy = center.getY(), cz = center.getZ(), rSq = radius * radius;
        int minY = Math.max(world.getMinHeight(), cy - radius);
        int maxY = Math.min(world.getMaxHeight() - 1, cy + radius);

        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                int horizSq = dx * dx + dz * dz;
                if (horizSq > rSq) continue;
                for (int y = minY; y <= maxY; y++) {
                    int dy = y - cy;
                    if (horizSq + dy * dy <= rSq && isHeatBlock(world.getBlockAt(cx + dx, y, cz + dz), includeTorches)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isHeatBlock(Block block, boolean includeTorches) {
        Material type = block.getType();
        if (type == Material.FIRE || type == Material.SOUL_FIRE || type == Material.LAVA) return true;
        if (includeTorches && (type == Material.TORCH || type == Material.WALL_TORCH
                || type == Material.SOUL_TORCH || type == Material.SOUL_WALL_TORCH)) return true;
        if (type == Material.CAMPFIRE || type == Material.SOUL_CAMPFIRE
                || type == Material.FURNACE || type == Material.BLAST_FURNACE || type == Material.SMOKER) {
            return block.getBlockData() instanceof Lightable lightable && lightable.isLit();
        }
        return false;
    }

    private boolean isInteractiveStation(Block block) {
        Material type = block.getType();
        return block.getState() instanceof InventoryHolder || Tag.DOORS.isTagged(type)
                || Tag.TRAPDOORS.isTagged(type) || Tag.FENCE_GATES.isTagged(type)
                || Tag.BUTTONS.isTagged(type) || Tag.ANVIL.isTagged(type)
                || type == Material.CRAFTING_TABLE || type == Material.LEVER
                || type == Material.SMITHING_TABLE || type == Material.CARTOGRAPHY_TABLE
                || type == Material.ENCHANTING_TABLE;
    }

    private boolean isExposedToSky(Player player, World world) {
        Location eyeLoc = player.getEyeLocation();
        Block highest = world.getHighestBlockAt(eyeLoc.getBlockX(), eyeLoc.getBlockZ(), HeightMap.MOTION_BLOCKING);
        return eyeLoc.getBlockY() > highest.getY();
    }

    private int countLeatherArmorPieces(Player player) {
        PlayerInventory inv = player.getInventory();
        int count = 0;
        for (ItemStack armor : new ItemStack[]{inv.getHelmet(), inv.getChestplate(), inv.getLeggings(), inv.getBoots()}) {
            if (armor != null && LEATHER_ARMOR_SET.contains(armor.getType())) count++;
        }
        return count;
    }

    private boolean hasHeldWarmthDefense(Player player) {
        PlayerInventory inv = player.getInventory();
        return isWarmthHandItem(inv.getItemInMainHand()) || isWarmthHandItem(inv.getItemInOffHand());
    }

    private boolean isWarmthHandItem(ItemStack item) {
        return item != null && !item.getType().isAir()
                && (TORCH_HEAT_ITEMS.contains(item.getType()) || isCustomItem(item, EXT_OIL_LANTERN));
    }

    private void ensureWarmthInitialized(Player player) {
        if (!player.getPersistentDataContainer().has(keys.warmth, PersistentDataType.DOUBLE)) {
            setPlayerWarmth(player, WARMTH_MAX);
        }
    }

    private double getPlayerWarmth(Player player) {
        Double val = player.getPersistentDataContainer().get(keys.warmth, PersistentDataType.DOUBLE);
        return val != null ? clampWarmth(val) : WARMTH_MAX;
    }

    private void setPlayerWarmth(Player player, double warmth) {
        player.getPersistentDataContainer().set(keys.warmth, PersistentDataType.DOUBLE, clampWarmth(warmth));
    }

    private static double clampWarmth(double value) {
        return Math.max(WARMTH_MIN, Math.min(WARMTH_MAX, value));
    }

    private static boolean isNightTime(World world) {
        long time = world.getTime() % 24000L;
        return time >= 12500L && time <= 23500L;
    }

    private boolean isSignalBonfireBlock(Block block) {
        return block != null && block.getType() == Material.CAMPFIRE
                && block.getState() instanceof Campfire campfire
                && ID_SIGNAL_BONFIRE.equals(campfire.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING));
    }

    private static Location normalizeBlockLoc(Location loc) {
        return new Location(loc.getWorld(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
    }

    private boolean isCustomItem(ItemStack item, String expectedId) {
        return expectedId.equals(getCustomItemId(item));
    }

    private String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        return meta != null ? meta.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING) : null;
    }

    private boolean hasMaterialInMatrix(ItemStack[] matrix, Material material) {
        for (ItemStack item : matrix) {
            if (item != null && item.getType() == material) return true;
        }
        return false;
    }

    private boolean hasCustomItemInMatrix(ItemStack[] matrix, String expectedId) {
        for (ItemStack item : matrix) {
            if (isCustomItem(item, expectedId)) return true;
        }
        return false;
    }

    private boolean isOnlyWheatIngredients(ItemStack[] matrix, int expectedCount) {
        int count = 0;
        for (ItemStack item : matrix) {
            if (item == null || item.getType().isAir()) continue;
            if (item.getType() != Material.WHEAT) return false;
            count++;
        }
        return count == expectedCount;
    }

    private boolean isPlainWaterBottle(ItemStack item) {
        return item != null && item.getType() == Material.POTION && item.hasItemMeta()
                && item.getItemMeta() instanceof PotionMeta pm
                && !pm.getPersistentDataContainer().has(keys.drinkType, PersistentDataType.STRING)
                && pm.getBasePotionType() == PotionType.WATER;
    }

    private void notifyViewers(CraftingInventory inv, String message, TextColor color) {
        for (HumanEntity viewer : inv.getViewers()) {
            if (viewer instanceof Player player) {
                sendThrottledHint(player, craftHintCooldowns, message, color);
            }
        }
    }

    private void sendThrottledHint(Player player, Map<UUID, Long> cooldownMap, String message, TextColor color) {
        long now = System.currentTimeMillis();
        Long nextAllowed = cooldownMap.get(player.getUniqueId());
        if (nextAllowed != null && now < nextAllowed) return;
        cooldownMap.put(player.getUniqueId(), now + HINT_COOLDOWN_MS);
        player.sendActionBar(Component.text(message, color));
    }

    private static String directionFromDelta(double dx, double dz) {
        return directionFromYaw((float) Math.toDegrees(Math.atan2(-dx, dz)));
    }

    private static String directionFromYaw(float yaw) {
        double rot = ((yaw % 360.0) + 360.0) % 360.0;
        if (rot < 22.5 || rot >= 337.5) return "Південь (S)";
        if (rot < 67.5) return "Південний Захід (SW)";
        if (rot < 112.5) return "Захід (W)";
        if (rot < 157.5) return "Північний Захід (NW)";
        if (rot < 202.5) return "Північ (N)";
        if (rot < 247.5) return "Північний Схід (NE)";
        if (rot < 292.5) return "Схід (E)";
        return "Південний Схід (SE)";
    }

    private static String formatWorldTime(World world) {
        long t = world.getTime() % 24000L;
        if (t < 1500L) return "Світанок";
        if (t < 4500L) return "Ранок";
        if (t < 8500L) return "Полудень";
        if (t < 11500L) return "Надвечір'я";
        if (t < 13500L) return "Захід сонця";
        if (t < 17000L) return "Сутінки";
        if (t < 21000L) return "Опівніч";
        return "Передсвітання";
    }

    private static String formatBiomeName(Biome biome) {
        String key = biome.getKey().getKey();
        String translated = BIOME_NAMES_UK.get(key);
        if (translated != null) return translated;
        StringBuilder sb = new StringBuilder();
        for (String w : key.split("_")) {
            if (w.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    private static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }
}
