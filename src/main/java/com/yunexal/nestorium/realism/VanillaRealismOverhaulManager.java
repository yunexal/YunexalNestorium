package com.yunexal.nestorium.realism;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.type.Door;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.event.world.PortalCreateEvent;
import org.bukkit.event.world.TimeSkipEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Hardcore Vanilla Cuts, Physics &amp; Death Realism Manager for YunexalNestorium.
 * <p>
 * Disables non-medieval progression (End dimension, Elytra, End Crystals, Nether roof,
 * ice boat highways, Enchanting Tables, Brewing Stands, Mending/Thorns/FireAspect/Infinity/Flame,
 * Totems of Undying, Notch/Golden Apple magic, Netherite, villager curing exploits,
 * iron golem/spawner XP/cramming farms, 2x2 infinite water, Ender Chests, Shulker Boxes,
 * and F3 coordinates) while enforcing hardcore nights, cave/night darkness, slow smelting,
 * anti-MLG water trauma, 18s PvP combat-tag, corpse grave chests, and physical inventory weight.
 */
public class VanillaRealismOverhaulManager implements Listener {

    private static final String TAG_SPAWNER_MOB = "spawner_mob";
    private static final String ID_OIL_LANTERN = "oil_lantern";
    private static final String ID_PACK_SADDLEBAGS = "pack_saddlebags";
    private static final String ID_LUMBER_AXE = "lumber_axe";
    private static final String ID_BATTERING_RAM = "battering_ram";

    private static final double NETHER_ROOF_Y = 127.0;
    private static final double ICE_BOAT_MAX_SPEED = 0.24;
    private static final double STORM_BOAT_MAX_SPEED = 0.30;
    private static final double ANTI_MLG_FALL_THRESHOLD = 8.5;
    private static final double OVERCROWD_RADIUS = 1.5;
    private static final int OVERCROWD_MAX_NEIGHBORS = 4;
    private static final long COMBAT_TAG_DURATION_MS = 18_000L;
    private static final long GRAVE_LIFETIME_MS = 20 * 60_000L;
    private static final double BASE_CARRY_WEIGHT_KG = 120.0;
    private static final double PACK_BONUS_WEIGHT_KG = 30.0;
    private static final double EMPTY_SLOT_BONUS_KG = 0.5;
    private static final int MLG_FRACTURE_SECONDS = 90;

    private static final Set<Material> ICE_SURFACE_MATERIALS = EnumSet.of(
            Material.ICE, Material.PACKED_ICE, Material.BLUE_ICE, Material.FROSTED_ICE
    );

    private static final Set<Material> BANNED_RECIPE_MATERIALS = EnumSet.of(
            Material.ELYTRA, Material.END_CRYSTAL, Material.ENDER_CHEST,
            Material.ENCHANTING_TABLE, Material.BREWING_STAND,
            Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE,
            Material.NETHERITE_HELMET, Material.NETHERITE_CHESTPLATE,
            Material.NETHERITE_LEGGINGS, Material.NETHERITE_BOOTS,
            Material.NETHERITE_SWORD, Material.NETHERITE_PICKAXE,
            Material.NETHERITE_AXE, Material.NETHERITE_SHOVEL, Material.NETHERITE_HOE,
            Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE,
            Material.DIAMOND_LEGGINGS, Material.DIAMOND_BOOTS,
            Material.DIAMOND_SWORD,
            Material.WOODEN_SWORD, Material.WOODEN_PICKAXE,
            Material.WOODEN_AXE, Material.WOODEN_SHOVEL, Material.WOODEN_HOE,
            Material.STONE_SWORD, Material.STONE_PICKAXE,
            Material.STONE_AXE, Material.STONE_SHOVEL, Material.STONE_HOE,
            Material.BEACON, Material.CONDUIT, Material.WIND_CHARGE, Material.MACE,
            Material.CRAFTER, Material.OBSERVER, Material.PISTON, Material.STICKY_PISTON,
            Material.HOPPER, Material.HOPPER_MINECART, Material.COMPARATOR, Material.REPEATER,
            Material.REDSTONE_BLOCK, Material.REDSTONE_TORCH, Material.REDSTONE_LAMP,
            Material.DAYLIGHT_DETECTOR, Material.SCULK_SENSOR, Material.CALIBRATED_SCULK_SENSOR,
            Material.TARGET, Material.FIREWORK_ROCKET, Material.NAME_TAG,
            Material.TORCH, Material.SOUL_TORCH
    );

    private static final Set<Material> BANNED_AUTOMATION_BLOCKS = EnumSet.of(
            Material.CRAFTER, Material.OBSERVER, Material.PISTON, Material.STICKY_PISTON,
            Material.HOPPER, Material.COMPARATOR, Material.REPEATER,
            Material.REDSTONE_WIRE, Material.REDSTONE_TORCH, Material.REDSTONE_WALL_TORCH,
            Material.REDSTONE_BLOCK, Material.REDSTONE_LAMP, Material.DAYLIGHT_DETECTOR,
            Material.SCULK_SENSOR, Material.CALIBRATED_SCULK_SENSOR, Material.SCULK_SHRIEKER,
            Material.TRIAL_SPAWNER, Material.VAULT, Material.TARGET
    );

    private static final Set<Material> REMOVED_LOOT_MATERIALS = EnumSet.of(
            Material.ELYTRA, Material.TOTEM_OF_UNDYING, Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE,
            Material.ENDER_PEARL, Material.CHORUS_FRUIT, Material.BEACON, Material.CONDUIT,
            Material.WIND_CHARGE, Material.BREEZE_ROD, Material.HEAVY_CORE, Material.MACE,
            Material.TRIDENT, Material.NETHER_STAR, Material.CRAFTER, Material.OBSERVER,
            Material.PISTON, Material.STICKY_PISTON, Material.HOPPER, Material.HOPPER_MINECART,
            Material.COMPARATOR, Material.REPEATER,
            Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE, Material.DIAMOND_LEGGINGS,
            Material.DIAMOND_BOOTS, Material.DIAMOND_SWORD,
            Material.WOODEN_SWORD, Material.WOODEN_PICKAXE, Material.WOODEN_AXE,
            Material.WOODEN_SHOVEL, Material.WOODEN_HOE,
            Material.TRIAL_KEY, Material.OMINOUS_TRIAL_KEY, Material.NAME_TAG, Material.FIREWORK_ROCKET
    );

    private static final Set<Material> BANNED_ARMOR_GEAR = EnumSet.of(
            Material.ELYTRA, Material.NETHERITE_HELMET, Material.NETHERITE_CHESTPLATE,
            Material.NETHERITE_LEGGINGS, Material.NETHERITE_BOOTS,
            Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE,
            Material.DIAMOND_LEGGINGS, Material.DIAMOND_BOOTS
    );

    private static final Set<Enchantment> BANNED_ENCHANTMENTS = Set.of(
            Enchantment.MENDING, Enchantment.FIRE_ASPECT, Enchantment.THORNS,
            Enchantment.INFINITY, Enchantment.FLAME, Enchantment.RIPTIDE,
            Enchantment.LOYALTY, Enchantment.CHANNELING
    );

    private static final Set<Material> SLOW_SMELT_MATERIALS = EnumSet.of(
            Material.RAW_IRON, Material.RAW_GOLD, Material.RAW_COPPER,
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
            Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE, Material.ANCIENT_DEBRIS
    );

    private static final Set<Material> EXTRA_WEAR_ROCKS = EnumSet.of(
            Material.OBSIDIAN, Material.CRYING_OBSIDIAN, Material.DEEPSLATE, Material.COBBLED_DEEPSLATE
    );

    private static final Set<Biome> NATURAL_WATER_BIOMES = Set.of(
            Biome.RIVER, Biome.FROZEN_RIVER, Biome.OCEAN, Biome.DEEP_OCEAN,
            Biome.COLD_OCEAN, Biome.DEEP_COLD_OCEAN, Biome.LUKEWARM_OCEAN,
            Biome.DEEP_LUKEWARM_OCEAN, Biome.WARM_OCEAN, Biome.FROZEN_OCEAN, Biome.DEEP_FROZEN_OCEAN
    );

    private static final Set<Biome> FOREST_WOLF_BIOMES = Set.of(
            Biome.FOREST, Biome.FLOWER_FOREST, Biome.BIRCH_FOREST, Biome.OLD_GROWTH_BIRCH_FOREST,
            Biome.DARK_FOREST, Biome.PALE_GARDEN, Biome.TAIGA, Biome.OLD_GROWTH_PINE_TAIGA,
            Biome.OLD_GROWTH_SPRUCE_TAIGA, Biome.SNOWY_TAIGA, Biome.WINDSWEPT_FOREST, Biome.GROVE
    );

    private static final Set<Material> CARRIED_LIGHT_MATERIALS = EnumSet.of(
            Material.TORCH, Material.SOUL_TORCH, Material.LANTERN, Material.SOUL_LANTERN,
            Material.JACK_O_LANTERN, Material.GLOWSTONE, Material.SEA_LANTERN, Material.SHROOMLIGHT
    );

    private static final Set<Material> HEAVY_BLOCK_MATERIALS = EnumSet.of(
            Material.IRON_BLOCK, Material.RAW_IRON_BLOCK, Material.GOLD_BLOCK, Material.RAW_GOLD_BLOCK,
            Material.COPPER_BLOCK, Material.RAW_COPPER_BLOCK, Material.DIAMOND_BLOCK, Material.EMERALD_BLOCK,
            Material.COAL_BLOCK, Material.NETHERITE_BLOCK, Material.ANVIL, Material.CHIPPED_ANVIL,
            Material.DAMAGED_ANVIL, Material.OBSIDIAN, Material.CRYING_OBSIDIAN, Material.LODESTONE,
            Material.BELL, Material.CAULDRON, Material.BLAST_FURNACE, Material.FURNACE,
            Material.SMOKER, Material.STONECUTTER
    );

    private static final Set<Material> MEDIUM_ROCK_ORE_MATERIALS = EnumSet.of(
            Material.COBBLESTONE, Material.COBBLED_DEEPSLATE, Material.DEEPSLATE, Material.STONE,
            Material.GRANITE, Material.DIORITE, Material.ANDESITE, Material.TUFF, Material.CALCITE,
            Material.BASALT, Material.BLACKSTONE, Material.SANDSTONE, Material.RED_SANDSTONE,
            Material.NETHERRACK, Material.END_STONE, Material.GRAVEL, Material.SAND, Material.RED_SAND,
            Material.CLAY, Material.DIRT, Material.COARSE_DIRT, Material.MUD, Material.BRICKS,
            Material.STONE_BRICKS, Material.DEEPSLATE_BRICKS, Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE,
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE, Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE, Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE,
            Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE, Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE,
            Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE, Material.NETHER_GOLD_ORE, Material.NETHER_QUARTZ_ORE,
            Material.RAW_IRON, Material.RAW_GOLD, Material.RAW_COPPER,
            Material.IRON_INGOT, Material.GOLD_INGOT, Material.COPPER_INGOT, Material.COAL, Material.CHARCOAL
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final Map<String, Long> messageCooldowns = new ConcurrentHashMap<>();
    private final Set<UUID> overloadedPlayers = ConcurrentHashMap.newKeySet();
    private final Map<String, ActiveGrave> activeGravesById = new ConcurrentHashMap<>();
    private final Map<BlockCoord, String> graveIdByChest = new ConcurrentHashMap<>();
    private final Map<BlockCoord, Integer> doorBatterHits = new HashMap<>();

    private BukkitTask darknessTask;
    private BukkitTask weightTask;
    private BukkitTask worldEcologyTask;
    private BukkitTask graveCleanupTask;
    private volatile boolean netherEventOpen = false;

    public VanillaRealismOverhaulManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
    }

    // =========================================================================
    // 1. LIFECYCLE, WORLD GAMERULES & BANNED RECIPE CLEANUP
    // =========================================================================

    /**
     * Applies world debug rules, removes banned vanilla recipes, and starts periodic tasks.
     */
    public void start() {
        this.netherEventOpen = plugin.getConfig().getBoolean("realism.nether-event-open", false);
        for (World world : Bukkit.getWorlds()) {
            applyWorldRules(world);
        }
        int removed = cleanBannedRecipes();
        if (removed > 0) {
            plugin.getLogger().info("[VanillaRealism] Removed " + removed + " banned non-medieval recipes.");
        }
        registerMedievalBlackPowderRecipe();
        this.darknessTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickTrueDarkness, 30L, 30L);
        this.weightTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickInventoryWeight, 40L, 40L);
        this.worldEcologyTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickEcologyAndNightDangers, 100L, 100L);
        this.graveCleanupTask = Bukkit.getScheduler().runTaskTimer(plugin, this::cleanupExpiredGraves, 200L, 200L);
    }

    private void registerMedievalBlackPowderRecipe() {
        NamespacedKey powderKey = new NamespacedKey(plugin, "medieval_black_powder");
        Bukkit.removeRecipe(powderKey);
        ShapelessRecipe powderRecipe = new ShapelessRecipe(powderKey, new ItemStack(Material.GUNPOWDER, 2));
        powderRecipe.addIngredient(2, Material.CHARCOAL);
        powderRecipe.addIngredient(1, Material.COAL);
        powderRecipe.addIngredient(1, Material.FLINT);
        Bukkit.addRecipe(powderRecipe);
    }

    public boolean isNetherEventOpen() {
        return netherEventOpen;
    }

    public void setNetherEventOpen(boolean open) {
        this.netherEventOpen = open;
        plugin.getConfig().set("realism.nether-event-open", open);
        plugin.saveConfig();
    }

    /**
     * Stops periodic tasks and clears transient runtime caches.
     */
    public void shutdown() {
        for (BukkitTask task : new BukkitTask[]{darknessTask, weightTask, worldEcologyTask, graveCleanupTask}) {
            if (task != null) {
                task.cancel();
            }
        }
        darknessTask = null;
        weightTask = null;
        worldEcologyTask = null;
        graveCleanupTask = null;
        messageCooldowns.clear();
        overloadedPlayers.clear();
        doorBatterHits.clear();
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onWorldLoad(WorldLoadEvent event) {
        applyWorldRules(event.getWorld());
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        applyWorldRules(player.getWorld());
        Long tagUntil = player.getPersistentDataContainer().get(keys.combatTagUntil, PersistentDataType.LONG);
        if (tagUntil != null && tagUntil <= System.currentTimeMillis()) {
            player.getPersistentDataContainer().remove(keys.combatTagUntil);
        }
    }

    private void applyWorldRules(World world) {
        if (world == null) {
            return;
        }
        if (!Boolean.TRUE.equals(world.getGameRuleValue(GameRule.REDUCED_DEBUG_INFO))) {
            world.setGameRule(GameRule.REDUCED_DEBUG_INFO, true);
        }
        if (world.getEnvironment() == World.Environment.NORMAL) {
            Integer sleepPct = world.getGameRuleValue(GameRule.PLAYERS_SLEEPING_PERCENTAGE);
            if (sleepPct == null || sleepPct < 100) {
                world.setGameRule(GameRule.PLAYERS_SLEEPING_PERCENTAGE, 100);
            }
        }
    }

    private int cleanBannedRecipes() {
        List<NamespacedKey> toRemove = new ArrayList<>();
        Iterator<Recipe> iterator = Bukkit.recipeIterator();
        while (iterator.hasNext()) {
            Recipe recipe = iterator.next();
            if (recipe instanceof Keyed keyed && isBannedRecipeResult(recipe.getResult())) {
                toRemove.add(keyed.getKey());
            }
        }
        int count = 0;
        for (NamespacedKey key : toRemove) {
            if (Bukkit.removeRecipe(key)) {
                count++;
            }
        }
        return count;
    }

    public boolean isBannedRecipeResult(ItemStack result) {
        if (result == null || result.getType().isAir()) {
            return false;
        }
        if (getCustomItemId(result) != null) {
            return false;
        }
        Material type = result.getType();
        return BANNED_RECIPE_MATERIALS.contains(type) || Tag.SHULKER_BOXES.isTagged(type);
    }

    // =========================================================================
    // 2. END DIMENSION, ELYTRA, END CRYSTALS, NETHER ROOF & ICE BOATS
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPortalCreate(PortalCreateEvent event) {
        if (!netherEventOpen && event.getReason() == PortalCreateEvent.CreateReason.FIRE) {
            event.setCancelled(true);
            if (event.getEntity() instanceof Player player) {
                sendThrottledMessage(player, "nether_locked", 3000L,
                        Component.text("Врата Пекла запечатані — Незер відкривається лише під час королівських івентів!", NamedTextColor.RED));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerPortal(PlayerPortalEvent event) {
        if (isEndTeleport(event.getCause(), event.getTo())) {
            event.setCancelled(true);
            sendThrottledMessage(event.getPlayer(), "end_portal", 3000L,
                    Component.text("Шлях у Край запечатаний назавжди — історія світу твориться на землі!", NamedTextColor.RED));
            return;
        }
        if (!netherEventOpen && isNetherTeleport(event.getCause(), event.getTo())) {
            event.setCancelled(true);
            sendThrottledMessage(event.getPlayer(), "nether_locked", 3000L,
                    Component.text("Врата Пекла запечатані — Незер відкривається лише під час королівських івентів!", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {
        boolean targetsEnd = event.getTo() != null && event.getTo().getWorld() != null
                && event.getTo().getWorld().getEnvironment() == World.Environment.THE_END;
        boolean targetsNether = event.getTo() != null && event.getTo().getWorld() != null
                && event.getTo().getWorld().getEnvironment() == World.Environment.NETHER;
        Material fromType = event.getFrom().getBlock().getType();
        if (targetsEnd || event.getPortalType() == PortalType.ENDER || event.getPortalType() == PortalType.END_GATEWAY
                || fromType == Material.END_PORTAL || fromType == Material.END_GATEWAY) {
            event.setCancelled(true);
            return;
        }
        if (!netherEventOpen && (targetsNether || event.getPortalType() == PortalType.NETHER
                || fromType == Material.NETHER_PORTAL)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityToggleGlide(EntityToggleGlideEvent event) {
        if (!event.isGliding()) {
            return;
        }
        event.setCancelled(true);
        if (event.getEntity() instanceof Player player) {
            player.setGliding(false);
            sendThrottledActionBar(player, "elytra", 2500L,
                    Component.text("Крила Елітри безсилі — світ Несторіуму створений для коней та вітрил!", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (event.getEntity() instanceof EnderCrystal) {
            event.setCancelled(true);
            event.blockList().clear();
            return;
        }
        if (event.getEntity() instanceof Creeper) {
            event.setCancelled(true);
            event.blockList().clear();
            return;
        }
        event.blockList().removeIf(this::isTrackedGraveChest);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (event.getEntity() instanceof Enderman) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (isCreativeOrSpectator(player)) {
            return;
        }
        Location to = event.getTo();
        if (to.getWorld() == null || to.getWorld().getEnvironment() != World.Environment.NETHER || to.getY() < NETHER_ROOF_Y) {
            return;
        }
        Location from = event.getFrom();
        if (from.getY() < NETHER_ROOF_Y) {
            event.setCancelled(true);
        } else {
            Location safe = findLocationBelowNetherRoof(to);
            event.setTo(safe != null ? safe : from.clone().subtract(0.0, 0.5, 0.0));
        }
        player.setVelocity(new Vector(0.0, -0.4, 0.0));
        player.setFireTicks(Math.max(player.getFireTicks(), 30));
        sendThrottledActionBar(player, "nether_roof", 2000L,
                Component.text("🔥 Склепіння Пекла (Y ≥ 127) обпалює! Вихід на дах заборонено.", NamedTextColor.RED));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL) {
            event.setCancelled(true);
            sendThrottledMessage(player, "no_pearl", 2000L,
                    Component.text("Ендер-перлини заборонені: магічна телепортація крізь мури неможлива!", NamedTextColor.RED));
            return;
        }
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT) {
            event.setCancelled(true);
            sendThrottledMessage(player, "no_chorus", 2000L,
                    Component.text("Плоди хорусу не мають магічної сили у світі Несторіуму!", NamedTextColor.RED));
            return;
        }
        Location to = event.getTo();
        if (to.getWorld() == null) {
            return;
        }
        if (isEndTeleport(event.getCause(), to)) {
            event.setCancelled(true);
            sendThrottledMessage(player, "end_tp", 3000L,
                    Component.text("Шлях у Край запечатаний назавжди — історія світу твориться на землі!", NamedTextColor.RED));
            return;
        }
        if (!netherEventOpen && isNetherTeleport(event.getCause(), to)
                && (event.getCause() == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL || !isCreativeOrSpectator(player))) {
            event.setCancelled(true);
            sendThrottledMessage(player, "nether_locked", 3000L,
                    Component.text("Врата Пекла запечатані — Незер відкривається лише під час королівських івентів!", NamedTextColor.RED));
            return;
        }
        if (!isCreativeOrSpectator(player) && to.getWorld().getEnvironment() == World.Environment.NETHER && to.getY() >= NETHER_ROOF_Y) {
            event.setCancelled(true);
            player.setVelocity(new Vector(0.0, -0.4, 0.0));
            sendThrottledMessage(player, "nether_roof_tp", 2000L,
                    Component.text("🔥 Телепортація вище пекельного склепіння (Y ≥ 127) заблокована!", NamedTextColor.RED));
        }
    }

    private boolean isEndTeleport(PlayerTeleportEvent.TeleportCause cause, Location to) {
        return cause == PlayerTeleportEvent.TeleportCause.END_PORTAL
                || cause == PlayerTeleportEvent.TeleportCause.END_GATEWAY
                || (to != null && to.getWorld() != null && to.getWorld().getEnvironment() == World.Environment.THE_END);
    }

    private boolean isNetherTeleport(PlayerTeleportEvent.TeleportCause cause, Location to) {
        return cause == PlayerTeleportEvent.TeleportCause.NETHER_PORTAL
                || (to != null && to.getWorld() != null && to.getWorld().getEnvironment() == World.Environment.NETHER);
    }

    private Location findLocationBelowNetherRoof(Location origin) {
        World world = origin.getWorld();
        if (world == null) {
            return null;
        }
        int bx = origin.getBlockX();
        int bz = origin.getBlockZ();
        for (int y = 123; y >= 32; y--) {
            Block feet = world.getBlockAt(bx, y, bz);
            Block head = world.getBlockAt(bx, y + 1, bz);
            Block floor = world.getBlockAt(bx, y - 1, bz);
            if (feet.isPassable() && head.isPassable() && floor.getType().isSolid() && floor.getType() != Material.LAVA) {
                return new Location(world, origin.getX(), y, origin.getZ(), origin.getYaw(), origin.getPitch());
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleMove(VehicleMoveEvent event) {
        if (!(event.getVehicle() instanceof Boat boat)) {
            return;
        }
        Location loc = boat.getLocation();
        Material underLower = loc.clone().subtract(0.0, 0.25, 0.0).getBlock().getType();
        Material underBlock = loc.getBlock().getRelative(BlockFace.DOWN).getType();
        if (ICE_SURFACE_MATERIALS.contains(underLower) || ICE_SURFACE_MATERIALS.contains(underBlock)) {
            boat.setMaxSpeed(ICE_BOAT_MAX_SPEED);
            Vector vel = boat.getVelocity();
            double horiz = Math.hypot(vel.getX(), vel.getZ());
            double stepDist = Math.hypot(event.getTo().getX() - event.getFrom().getX(), event.getTo().getZ() - event.getFrom().getZ());
            if (horiz > ICE_BOAT_MAX_SPEED) {
                double scale = ICE_BOAT_MAX_SPEED / horiz;
                boat.setVelocity(new Vector(vel.getX() * scale, vel.getY(), vel.getZ() * scale));
            } else if (stepDist > ICE_BOAT_MAX_SPEED + 0.04) {
                double scale = ICE_BOAT_MAX_SPEED / stepDist;
                boat.setVelocity(new Vector((event.getTo().getX() - event.getFrom().getX()) * scale * 0.5, vel.getY(),
                        (event.getTo().getZ() - event.getFrom().getZ()) * scale * 0.5));
            }
            for (Entity passenger : boat.getPassengers()) {
                if (passenger instanceof Player p) {
                    sendThrottledActionBar(p, "ice_boat", 3000L,
                            Component.text("🧊 Обледеніла поверхня — човен не розганяється по льоду!", NamedTextColor.AQUA));
                }
            }
            return;
        }

        Boat.Status status = boat.getStatus();
        boolean inWater = status == Boat.Status.IN_WATER || status == Boat.Status.UNDER_WATER || status == Boat.Status.UNDER_FLOWING_WATER;
        if (boat.getWorld().hasStorm() && inWater) {
            boat.setMaxSpeed(STORM_BOAT_MAX_SPEED);
            Vector vel = boat.getVelocity();
            double horiz = Math.hypot(vel.getX(), vel.getZ());
            if (horiz > STORM_BOAT_MAX_SPEED) {
                double scale = STORM_BOAT_MAX_SPEED / horiz;
                vel.setX(vel.getX() * scale);
                vel.setZ(vel.getZ() * scale);
            }
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            double bob = (rng.nextDouble() - 0.5) * 0.045;
            boat.setVelocity(new Vector(vel.getX() + (rng.nextDouble() - 0.5) * 0.018,
                    Math.max(-0.18, Math.min(0.12, vel.getY() + bob)),
                    vel.getZ() + (rng.nextDouble() - 0.5) * 0.018));
            boat.setRotation(loc.getYaw() + (rng.nextFloat() - 0.5f) * 2.4f, (rng.nextFloat() - 0.5f) * 2.0f);
        } else {
            boat.setMaxSpeed(0.4);
        }
    }

    // =========================================================================
    // 3. NON-MEDIEVAL MAGIC, ENCHANTS, BREWING, TOTEMS, APPLES & VILLAGERS
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        Action action = event.getAction();
        Block clicked = event.getClickedBlock();
        ItemStack item = event.getItem();

        if (action == Action.RIGHT_CLICK_BLOCK && clicked != null) {
            Material blockType = clicked.getType();
            if (blockType == Material.END_PORTAL_FRAME && item != null && item.getType() == Material.ENDER_EYE) {
                event.setCancelled(true);
                player.playSound(clicked.getLocation(), Sound.ITEM_SHIELD_BLOCK, 0.9f, 0.6f);
                sendThrottledMessage(player, "end_frame", 2000L,
                        Component.text("Шлях у Край запечатаний назавжди — історія світу твориться на землі!", NamedTextColor.RED));
                return;
            }
            if (blockType == Material.ENCHANTING_TABLE || blockType == Material.BREWING_STAND) {
                event.setCancelled(true);
                sendThrottledMessage(player, "magic_block", 2500L,
                        Component.text(blockType == Material.ENCHANTING_TABLE
                                ? "Магія Столу Зачарувань заборонена — гартуйте зброю на ковадлі!"
                                : "Алхімічні стійки заборонені — варіть напої у Дерев'яних Бочках!", NamedTextColor.RED));
                return;
            }
            if (blockType == Material.BEACON || blockType == Material.CONDUIT) {
                event.setCancelled(true);
                sendThrottledMessage(player, "beacon_cut", 2500L,
                        Component.text("Маяки та Морські Провідники вирізані! Використовуйте Королівський Бойовий Штандарт.", NamedTextColor.RED));
                return;
            }
            if (BANNED_AUTOMATION_BLOCKS.contains(blockType)) {
                event.setCancelled(true);
                sendThrottledMessage(player, "redstone_cut", 2500L,
                        Component.text("Автоматика та складні редстоун-механізми заборонені! Доступні лише важелі та кнопки.", NamedTextColor.RED));
                return;
            }
            if (blockType == Material.ENDER_CHEST || Tag.SHULKER_BOXES.isTagged(blockType)) {
                event.setCancelled(true);
                sendShulkerEnderReminder(player);
                return;
            }
            if (item != null && item.getType() == Material.END_CRYSTAL) {
                event.setCancelled(true);
                sendThrottledMessage(player, "end_crystal", 2500L,
                        Component.text("Кристали Краю заборонені — їхня магія знищена!", NamedTextColor.RED));
                return;
            }
            if (item != null && item.getType() == Material.HOPPER_MINECART) {
                event.setCancelled(true);
                sendThrottledMessage(player, "hopper_cut", 2500L,
                        Component.text("Воронки та вагонетки з воронками заборонені — носіть вантажі вручну або на мулах!", NamedTextColor.RED));
                return;
            }
        }

        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) && item != null) {
            Material itemType = item.getType();
            String customId = getCustomItemId(item);
            if (itemType == Material.ENDER_PEARL && customId == null) {
                event.setCancelled(true);
                sendThrottledMessage(player, "no_pearl", 2000L,
                        Component.text("Ендер-перлини заборонені: телепортація крізь мури ламає облоги!", NamedTextColor.RED));
                return;
            }
            if (itemType == Material.WIND_CHARGE && customId == null) {
                event.setCancelled(true);
                sendThrottledMessage(player, "no_wind_charge", 2000L,
                        Component.text("Вітряні заряди вирізані зі світу Несторіуму!", NamedTextColor.RED));
                return;
            }
            if (itemType == Material.NETHER_STAR && customId == null) {
                event.setCancelled(true);
                sendThrottledMessage(player, "no_nether_star", 2000L,
                        Component.text("Зірка Незера втратила силу в цьому світі!", NamedTextColor.RED));
                return;
            }
            if (itemType == Material.FIREWORK_ROCKET && customId == null) {
                event.setCancelled(true);
                sendThrottledMessage(player, "no_firework", 2000L,
                        Component.text("Декоративні феєрверки вирізані — використовуйте Сигнальну Ракету!", NamedTextColor.RED));
                return;
            }
            if (itemType == Material.DIAMOND_SWORD && customId == null) {
                event.setCancelled(true);
                sendThrottledMessage(player, "no_vanilla_diamond_sword", 2000L,
                        Component.text("Простий алмазний меч заборонено — викуйте Булатний Меч у горні (850°C)!", NamedTextColor.RED));
                return;
            }
            if (itemType == Material.TRIDENT && customId == null
                    && item.hasItemMeta() && item.getItemMeta().hasEnchant(Enchantment.RIPTIDE)) {
                stripBannedEnchantments(item);
                event.setCancelled(true);
                sendThrottledMessage(player, "no_riptide", 2000L,
                        Component.text("Чар Рвучкого Потоку (Riptide) заборонено!", NamedTextColor.RED));
                return;
            }
            if (isBannedEquipGear(item)) {
                event.setCancelled(true);
                sendBannedGearMessage(player);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        InventoryType type = event.getInventory().getType();
        if (type != InventoryType.ENCHANTING && type != InventoryType.BREWING
                && type != InventoryType.ENDER_CHEST && type != InventoryType.SHULKER_BOX
                && type != InventoryType.BEACON && type != InventoryType.CRAFTER && type != InventoryType.HOPPER) {
            return;
        }
        event.setCancelled(true);
        if (event.getPlayer() instanceof Player player) {
            if (type == InventoryType.ENDER_CHEST || type == InventoryType.SHULKER_BOX) {
                sendShulkerEnderReminder(player);
            } else if (type == InventoryType.BEACON) {
                sendThrottledMessage(player, "beacon_cut", 2500L,
                        Component.text("Маяки вирізані! Використовуйте Королівський Бойовий Штандарт.", NamedTextColor.RED));
            } else if (type == InventoryType.CRAFTER || type == InventoryType.HOPPER) {
                sendThrottledMessage(player, "redstone_cut", 2500L,
                        Component.text("Автоматичні пристрої та воронки заборонені в епоху Несторіуму!", NamedTextColor.RED));
            } else {
                sendThrottledMessage(player, "banned_station_" + type.name(), 2500L,
                        Component.text("Цей магічний верстак запечатано в епоху Несторіуму!", NamedTextColor.RED));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Material type = event.getBlockPlaced().getType();
        if (getCustomItemId(event.getItemInHand()) != null) {
            return;
        }
        if (type == Material.ENDER_CHEST || Tag.SHULKER_BOXES.isTagged(type)) {
            event.setCancelled(true);
            sendShulkerEnderReminder(event.getPlayer());
        } else if (type == Material.ENCHANTING_TABLE || type == Material.BREWING_STAND) {
            event.setCancelled(true);
            sendThrottledMessage(event.getPlayer(), "place_magic", 2500L,
                    Component.text("Стіл зачарувань та зіллєварку заборонено встановлювати!", NamedTextColor.RED));
        } else if (type == Material.BEACON || type == Material.CONDUIT) {
            event.setCancelled(true);
            sendThrottledMessage(event.getPlayer(), "beacon_cut", 2500L,
                    Component.text("Маяки та Морські Провідники вирізані — встановіть Королівський Бойовий Штандарт!", NamedTextColor.RED));
        } else if (BANNED_AUTOMATION_BLOCKS.contains(type)) {
            event.setCancelled(true);
            sendThrottledMessage(event.getPlayer(), "redstone_cut", 2500L,
                    Component.text("Редстоун-схеми, поршні, воронки й автокрафтер заборонені! Доступні лише важелі та кнопки.", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonExtendCut(BlockPistonExtendEvent event) {
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPistonRetractCut(BlockPistonRetractEvent event) {
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDispenseAutomationCut(BlockDispenseEvent event) {
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHopperMoveItem(InventoryMoveItemEvent event) {
        if (event.getSource().getType() == InventoryType.HOPPER
                || event.getDestination().getType() == InventoryType.HOPPER
                || event.getInitiator().getType() == InventoryType.HOPPER) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRedstoneCircuitCut(BlockRedstoneEvent event) {
        Material type = event.getBlock().getType();
        if (BANNED_AUTOMATION_BLOCKS.contains(type) && event.getNewCurrent() > 0) {
            event.setNewCurrent(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onProjectileLaunchCut(ProjectileLaunchEvent event) {
        Projectile proj = event.getEntity();
        if (proj instanceof EnderPearl) {
            event.setCancelled(true);
            if (proj.getShooter() instanceof Player p) {
                sendThrottledMessage(p, "no_pearl", 2000L,
                        Component.text("Ендер-перлини заборонені!", NamedTextColor.RED));
            }
        } else if (proj instanceof AbstractWindCharge) {
            event.setCancelled(true);
            if (proj.getShooter() instanceof Player p) {
                sendThrottledMessage(p, "no_wind_charge", 2000L,
                        Component.text("Вітряні заряди вирізані зі світу Несторіуму!", NamedTextColor.RED));
            }
        } else if (proj instanceof Firework) {
            event.setCancelled(true);
            if (proj.getShooter() instanceof Player p) {
                sendThrottledMessage(p, "no_firework", 2000L,
                        Component.text("Феєрверки для арбалетів заборонені!", NamedTextColor.RED));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onNameTagEntityCut(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        ItemStack used = event.getHand() == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();
        if (used.getType() == Material.NAME_TAG && getCustomItemId(used) == null) {
            event.setCancelled(true);
            sendThrottledMessage(player, "no_nametag", 2000L,
                    Component.text("Магічні бірки вирізані — використовуйте Чорнило й Перо!", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerRiptideCut(PlayerRiptideEvent event) {
        Player player = event.getPlayer();
        stripBannedEnchantments(event.getItem());
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) {
                player.setVelocity(new Vector(0.0, -0.35, 0.0));
                sendThrottledMessage(player, "no_riptide", 2000L,
                        Component.text("Польоти тризубом (Riptide) заборонені!", NamedTextColor.RED));
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareItemCraft(PrepareItemCraftEvent event) {
        if (event.getRecipe() != null && isBannedRecipeResult(event.getRecipe().getResult())) {
            event.getInventory().setResult(new ItemStack(Material.AIR));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCraftItem(CraftItemEvent event) {
        if (isBannedRecipeResult(event.getRecipe().getResult())) {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof Player player) {
                sendThrottledMessage(player, "craft_banned", 2500L,
                        Component.text("Цей несередньовічний предмет вилучено з рецептів світу!", NamedTextColor.RED));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrepareItemEnchant(PrepareItemEnchantEvent event) {
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBrew(BrewEvent event) {
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBrewingStandFuel(BrewingStandFuelEvent event) {
        event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityResurrect(EntityResurrectEvent event) {
        event.setCancelled(true);
        if (event.getEntity() instanceof Player player) {
            PlayerInventory inv = player.getInventory();
            if (inv.getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                    || inv.getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) {
                sendThrottledMessage(player, "totem", 2000L,
                        Component.text("☠ Тотем Безсмертя розсипався на попіл — смерть невідворотна!", NamedTextColor.DARK_RED));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerItemConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        Material type = event.getItem().getType();
        if (type == Material.CHORUS_FRUIT) {
            event.setCancelled(true);
            sendThrottledMessage(player, "no_chorus", 2500L,
                    Component.text("Плоди хорусу заборонені у світі Несторіуму!", NamedTextColor.RED));
            return;
        }
        if (type == Material.ENCHANTED_GOLDEN_APPLE) {
            event.setCancelled(true);
            sendThrottledMessage(player, "notch_apple", 2500L,
                    Component.text("🍎 Зачароване Золоте Яблуко неможливо спожити — його магія мертва!", NamedTextColor.RED));
            return;
        }
        if (type == Material.GOLDEN_APPLE) {
            PotionEffect prevRegen = player.getPotionEffect(PotionEffectType.REGENERATION);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) {
                    return;
                }
                player.removePotionEffect(PotionEffectType.ABSORPTION);
                player.removePotionEffect(PotionEffectType.REGENERATION);
                if (prevRegen != null) {
                    player.addPotionEffect(prevRegen);
                }
            });
            sendThrottledActionBar(player, "golden_apple", 2500L,
                    Component.text("🍏 Золоте яблуко втамовує голод, але не надає магічних сердець.", NamedTextColor.YELLOW));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrepareAnvil(PrepareAnvilEvent event) {
        ItemStack result = event.getResult();
        if (result == null || result.getType().isAir()) {
            return;
        }
        if (isBannedEquipGear(result) || result.getType().name().startsWith("NETHERITE_")
                || (result.getType() == Material.DIAMOND_SWORD && getCustomItemId(result) == null)
                || (result.getType() == Material.MACE && getCustomItemId(result) == null)) {
            event.setResult(null);
            return;
        }
        AnvilInventory inv = event.getInventory();
        ItemStack second = inv.getSecondItem();
        if (stripBannedEnchantments(result)) {
            if (isEmptyEnchantedBook(result) || (isOnlyBannedStoredEnchants(second)
                    && inv.getFirstItem() != null
                    && inv.getFirstItem().getEnchantments().equals(result.getEnchantments()))) {
                event.setResult(null);
                return;
            }
            event.setResult(result);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPrepareSmithing(PrepareSmithingEvent event) {
        SmithingInventory inv = event.getInventory();
        ItemStack result = event.getResult();
        ItemStack template = inv.getInputTemplate();
        ItemStack mineral = inv.getInputMineral();
        if ((result != null && result.getType().name().startsWith("NETHERITE_"))
                || (template != null && template.getType() == Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE)
                || (mineral != null && mineral.getType() == Material.NETHERITE_INGOT)) {
            event.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        boolean blocked = false;
        if (event.getSlotType() == InventoryType.SlotType.ARMOR) {
            if (isBannedEquipGear(event.getCursor())) {
                blocked = true;
            } else if (event.getClick() == ClickType.NUMBER_KEY && event.getHotbarButton() >= 0) {
                blocked = isBannedEquipGear(player.getInventory().getItem(event.getHotbarButton()));
            } else if (event.getClick() == ClickType.SWAP_OFFHAND) {
                blocked = isBannedEquipGear(player.getInventory().getItemInOffHand());
            }
        } else if (event.isShiftClick() && isBannedEquipGear(event.getCurrentItem())
                && event.getView().getTopInventory().getType() == InventoryType.CRAFTING) {
            blocked = true;
        }
        if (blocked) {
            event.setCancelled(true);
            sendBannedGearMessage(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockDispenseArmor(BlockDispenseArmorEvent event) {
        if (isBannedEquipGear(event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityPickupItem(EntityPickupItemEvent event) {
        ItemStack stack = event.getItem().getItemStack();
        Material type = stack.getType();
        if (Tag.SHULKER_BOXES.isTagged(type) || type == Material.ENDER_CHEST) {
            if (event.getEntity() instanceof Player player) {
                event.setCancelled(true);
                sendShulkerEnderReminder(player);
            }
            return;
        }
        if (stripBannedEnchantments(stack)) {
            event.getItem().setItemStack(stack);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLootGenerate(LootGenerateEvent event) {
        Iterator<ItemStack> it = event.getLoot().iterator();
        List<ItemStack> replacements = new ArrayList<>();
        while (it.hasNext()) {
            ItemStack item = it.next();
            if (item == null || item.getType().isAir()) {
                continue;
            }
            if (getCustomItemId(item) != null) {
                continue;
            }
            Material type = item.getType();
            if (type == Material.ENCHANTED_GOLDEN_APPLE) {
                it.remove();
                replacements.add(new ItemStack(Material.GOLDEN_APPLE, item.getAmount()));
            } else if (REMOVED_LOOT_MATERIALS.contains(type)
                    || type.name().startsWith("NETHERITE_")
                    || Tag.SHULKER_BOXES.isTagged(type)) {
                it.remove();
            } else if (stripBannedEnchantments(item) && isEmptyEnchantedBook(item)) {
                it.remove();
            }
        }
        event.getLoot().addAll(replacements);
    }

    public boolean stripBannedEnchantments(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        boolean modified = false;
        for (Enchantment banned : BANNED_ENCHANTMENTS) {
            if (meta.hasEnchant(banned)) {
                meta.removeEnchant(banned);
                modified = true;
            }
            if (meta instanceof EnchantmentStorageMeta storage && storage.hasStoredEnchant(banned)) {
                storage.removeStoredEnchant(banned);
                modified = true;
            }
        }
        // A3: Remove all enchants of level >= 2 (preserving only rare level-1 royal scrolls)
        for (Map.Entry<Enchantment, Integer> e : new HashMap<>(meta.getEnchants()).entrySet()) {
            if (e.getValue() > 1) {
                meta.removeEnchant(e.getKey());
                modified = true;
            }
        }
        if (meta instanceof EnchantmentStorageMeta storage) {
            for (Map.Entry<Enchantment, Integer> e : new HashMap<>(storage.getStoredEnchants()).entrySet()) {
                if (e.getValue() > 1) {
                    storage.removeStoredEnchant(e.getKey());
                    modified = true;
                }
            }
        }
        if (modified) {
            item.setItemMeta(meta);
        }
        return modified;
    }

    public boolean isEmptyEnchantedBook(ItemStack item) {
        return item.getType() == Material.ENCHANTED_BOOK
                && item.getItemMeta() instanceof EnchantmentStorageMeta storage
                && !storage.hasStoredEnchants();
    }

    private boolean isOnlyBannedStoredEnchants(ItemStack book) {
        if (book == null || !(book.getItemMeta() instanceof EnchantmentStorageMeta storage) || !storage.hasStoredEnchants()) {
            return false;
        }
        return storage.getStoredEnchants().keySet().stream().allMatch(BANNED_ENCHANTMENTS::contains);
    }

    private boolean isBannedEquipGear(ItemStack item) {
        return item != null && !item.getType().isAir() && BANNED_ARMOR_GEAR.contains(item.getType());
    }

    private void sendBannedGearMessage(Player player) {
        sendThrottledMessage(player, "banned_gear", 2500L,
                Component.text("Алмазна/Незеритова броня, простий алмазний меч та Елітри заборонені! (Доступний лише кований Булат)", NamedTextColor.RED));
    }

    private void sendShulkerEnderReminder(Player player) {
        sendThrottledMessage(player, "shulker_ender", 2500L,
                Component.text("📦 Скрині Краю та Шалкерові ящики заборонені! Використовуйте ", NamedTextColor.RED)
                        .append(Component.text("В'ючні сакви мулів і скрині погребів", NamedTextColor.GOLD)));
    }

    // =========================================================================
    // 4. ANTI-FARMING (IRON GOLEMS, SPAWNER XP, INFINITE WATER & CRAMMING)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntitySpawnCut(EntitySpawnEvent event) {
        EntityType type = event.getEntityType();
        if (type == EntityType.HOPPER_MINECART) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        EntityType type = event.getEntityType();
        if (type == EntityType.WITHER || type == EntityType.PHANTOM
                || type == EntityType.CREEPER || type == EntityType.ENDERMAN
                || type == EntityType.BREEZE || type == EntityType.BOGGED
                || type == EntityType.WITCH || type == EntityType.GHAST
                || type == EntityType.GUARDIAN || type == EntityType.ELDER_GUARDIAN
                || type == EntityType.CREAKING || type == EntityType.WARDEN) {
            event.setCancelled(true);
            return;
        }
        CreatureSpawnEvent.SpawnReason reason = event.getSpawnReason();
        if (reason == CreatureSpawnEvent.SpawnReason.TRIAL_SPAWNER) {
            event.setCancelled(true);
            return;
        }
        if (type == EntityType.IRON_GOLEM && reason != CreatureSpawnEvent.SpawnReason.CUSTOM) {
            event.setCancelled(true);
            return;
        }
        if (reason == CreatureSpawnEvent.SpawnReason.SPAWNER) {
            event.getEntity().addScoreboardTag(TAG_SPAWNER_MOB);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSculkOrTrialEvent(BlockReceiveGameEvent event) {
        Material m = event.getBlock().getType();
        if (m == Material.SCULK_SHRIEKER || m == Material.SCULK_SENSOR || m == Material.CALIBRATED_SCULK_SENSOR) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawnerSpawn(SpawnerSpawnEvent event) {
        EntityType type = event.getEntityType();
        if (type == EntityType.CREEPER || type == EntityType.ENDERMAN || type == EntityType.PHANTOM) {
            event.setCancelled(true);
            return;
        }
        event.getEntity().addScoreboardTag(TAG_SPAWNER_MOB);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onEntityDeath(EntityDeathEvent event) {
        if (event.getEntity().getScoreboardTags().contains(TAG_SPAWNER_MOB)) {
            event.setDroppedExp(0);
        }
        event.getDrops().removeIf(drop -> drop != null && getCustomItemId(drop) == null
                && REMOVED_LOOT_MATERIALS.contains(drop.getType()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFluidLevelChange(FluidLevelChangeEvent event) {
        if (event.getNewData().getMaterial() != Material.WATER
                || !(event.getNewData() instanceof Levelled newLevel) || newLevel.getLevel() != 0) {
            return;
        }
        Block block = event.getBlock();
        boolean wasFlowingOrAir = block.getType().isAir()
                || (block.getType() == Material.WATER && block.getBlockData() instanceof Levelled oldLevel && oldLevel.getLevel() > 0);
        if (wasFlowingOrAir && (block.getY() > 64 || !isRiverOrOceanBiome(block.getBiome()))) {
            event.setCancelled(true);
        }
    }

    private boolean isRiverOrOceanBiome(Biome biome) {
        if (NATURAL_WATER_BIOMES.contains(biome)) {
            return true;
        }
        String key = biome.getKey().getKey();
        return key.contains("river") || key.contains("ocean");
    }

    // =========================================================================
    // 5. HARDCORE NIGHT, BEDS, DARKNESS, SLOW SMELTING & ANTI-MLG WATER
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerBedEnter(PlayerBedEnterEvent event) {
        if (event.getBedEnterResult() != PlayerBedEnterEvent.BedEnterResult.OK) {
            return;
        }
        event.setUseBed(Event.Result.ALLOW);
        Player player = event.getPlayer();
        player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 0, true, false, true));
        sendThrottledMessage(player, "bed_enter", 4000L,
                Component.text("🛏 Ви лягли перепочити. Точка відродження збережена; щоб проминути ніч, заснути мають 100% гравців!", NamedTextColor.YELLOW));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTimeSkip(TimeSkipEvent event) {
        if (event.getSkipReason() != TimeSkipEvent.SkipReason.NIGHT_SKIP || event.getWorld().getEnvironment() != World.Environment.NORMAL) {
            return;
        }
        int totalActive = 0;
        int sleeping = 0;
        for (Player p : event.getWorld().getPlayers()) {
            if (p.getGameMode() != GameMode.SPECTATOR) {
                totalActive++;
                if (p.isSleeping()) {
                    sleeping++;
                }
            }
        }
        if (totalActive > 0 && sleeping < totalActive) {
            event.setCancelled(true);
            for (Player p : event.getWorld().getPlayers()) {
                if (p.isSleeping()) {
                    sendThrottledActionBar(p, "night_wait", 4000L,
                            Component.text("🌙 Ніч триває: для світанку мають спати 100% гравців (" + sleeping + "/" + totalActive + ")", NamedTextColor.GOLD));
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFurnaceStartSmelt(FurnaceStartSmeltEvent event) {
        ItemStack source = event.getSource();
        if (source != null && SLOW_SMELT_MATERIALS.contains(source.getType())) {
            event.setTotalCookTime(Math.max(1, (int) Math.round(event.getTotalCookTime() * 2.5)));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (block.getType() == Material.CHEST) {
            handleGraveChestBreak(block);
        }
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE && EXTRA_WEAR_ROCKS.contains(block.getType())) {
            applyExtraPickaxeWear(event.getPlayer());
        }
    }

    private void applyExtraPickaxeWear(Player player) {
        ItemStack tool = player.getInventory().getItemInMainHand();
        if (!tool.getType().name().endsWith("_PICKAXE") || !(tool.getItemMeta() instanceof Damageable dmg)) {
            return;
        }
        int maxDurability = dmg.hasMaxDamage() ? dmg.getMaxDamage() : tool.getType().getMaxDurability();
        if (maxDurability <= 0) {
            return;
        }
        int nextDamage = dmg.getDamage() + 1;
        if (nextDamage >= maxDurability) {
            tool.setAmount(0);
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.0f, 1.0f);
        } else {
            dmg.setDamage(nextDamage);
            tool.setItemMeta(dmg);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerBucketEmpty(PlayerBucketEmptyEvent event) {
        if (event.getBucket() != Material.WATER_BUCKET) {
            return;
        }
        Player player = event.getPlayer();
        if (isCreativeOrSpectator(player) || player.getFallDistance() <= ANTI_MLG_FALL_THRESHOLD) {
            return;
        }
        double traumaDamage = (player.getFallDistance() - 6.0f) * 0.65;
        player.setFallDistance(0.0f);
        player.damage(traumaDamage);

        PersistentDataContainer pdc = player.getPersistentDataContainer();
        int currentFracture = pdc.getOrDefault(keys.fractureTicks, PersistentDataType.INTEGER, 0);
        pdc.set(keys.fractureTicks, PersistentDataType.INTEGER, Math.max(currentFracture, MLG_FRACTURE_SECONDS));
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 0, false, false, true));
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_SKELETON_HURT, 1.0f, 0.7f);
        player.sendMessage(Component.text("💧 Вода з відра не рятує від удару при падінні з висоти!", NamedTextColor.RED));
    }

    private void tickTrueDarkness() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isOnline() || player.isDead() || isCreativeOrSpectator(player)) {
                continue;
            }
            World world = player.getWorld();
            if (world.getEnvironment() != World.Environment.NORMAL) {
                continue;
            }
            Location loc = player.getLocation();
            Block feet = loc.getBlock();
            Block eyes = player.getEyeLocation().getBlock();
            int blockLight = Math.max(feet.getLightFromBlocks(), eyes.getLightFromBlocks());
            int skyLight = Math.max(feet.getLightFromSky(), eyes.getLightFromSky());
            long time = world.getTime();

            boolean darkUnderground = loc.getY() < 50.0 && skyLight <= 4 && blockLight <= 4;
            boolean darkNight = time >= 13500L && time <= 22500L && blockLight <= 3;
            if ((darkUnderground || darkNight) && !hasLightSourceInHotbarOrHands(player)) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 70, 0, true, false, true));
                sendThrottledActionBar(player, "darkness", 5000L,
                        Component.text("🌑 Непроглядна темрява — тримайте смолоскип або Шахтарський ліхтар!", NamedTextColor.DARK_GRAY));
            }
        }
    }

    private boolean hasLightSourceInHotbarOrHands(Player player) {
        PlayerInventory inv = player.getInventory();
        if (isCarriedLightItem(inv.getItemInMainHand()) || isCarriedLightItem(inv.getItemInOffHand())) {
            return true;
        }
        for (int slot = 0; slot <= 8; slot++) {
            if (isCarriedLightItem(inv.getItem(slot))) {
                return true;
            }
        }
        return false;
    }

    private boolean isCarriedLightItem(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        return CARRIED_LIGHT_MATERIALS.contains(item.getType()) || ID_OIL_LANTERN.equalsIgnoreCase(getCustomItemId(item));
    }

    private void tickEcologyAndNightDangers() {
        Set<UUID> checkedLivestock = new HashSet<>();
        Set<UUID> checkedZombies = new HashSet<>();
        Set<UUID> checkedWolves = new HashSet<>();

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isOnline() || player.isDead()) {
                continue;
            }
            World world = player.getWorld();
            boolean isOverworldNight = world.getEnvironment() == World.Environment.NORMAL
                    && world.getTime() >= 13000L && world.getTime() <= 23000L;
            if (isOverworldNight && player.isSleeping()) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 110, 0, true, false, true));
            }
            for (Entity nearby : player.getNearbyEntities(40.0, 24.0, 40.0)) {
                if (isLivestock(nearby) && checkedLivestock.add(nearby.getUniqueId())) {
                    checkLivestockOvercrowding((Animals) nearby);
                } else if (isOverworldNight && nearby instanceof Zombie zombie && checkedZombies.add(zombie.getUniqueId())) {
                    batterNearbyWoodenDoor(zombie);
                } else if (isOverworldNight && nearby instanceof Wolf wolf && checkedWolves.add(wolf.getUniqueId())) {
                    boostNightForestWolf(wolf);
                }
            }
        }
        if (doorBatterHits.size() > 512) {
            doorBatterHits.clear();
        }
    }

    private boolean isLivestock(Entity entity) {
        return entity instanceof Cow || entity instanceof Pig || entity instanceof Sheep || entity instanceof Chicken;
    }

    private void checkLivestockOvercrowding(Animals animal) {
        if (animal.isDead() || !animal.isValid()) {
            return;
        }
        int neighbors = 0;
        double maxDistSq = OVERCROWD_RADIUS * OVERCROWD_RADIUS;
        for (Entity other : animal.getNearbyEntities(OVERCROWD_RADIUS, OVERCROWD_RADIUS, OVERCROWD_RADIUS)) {
            if (isLivestock(other) && !other.isDead() && other.getLocation().distanceSquared(animal.getLocation()) <= maxDistSq) {
                if (++neighbors >= OVERCROWD_MAX_NEIGHBORS) {
                    break;
                }
            }
        }
        if (neighbors >= OVERCROWD_MAX_NEIGHBORS) {
            animal.damage(1.5);
            animal.getWorld().spawnParticle(Particle.SMOKE, animal.getLocation().add(0.0, 0.6, 0.0), 4, 0.2, 0.2, 0.2, 0.01);
            for (Entity nearby : animal.getNearbyEntities(16.0, 8.0, 16.0)) {
                if (nearby instanceof Player player) {
                    sendThrottledActionBar(player, "cramming", 6000L,
                            Component.text("🐄 Тварини задихаються у тісняві — зробіть просторий загін!", NamedTextColor.RED));
                }
            }
        }
    }

    private void batterNearbyWoodenDoor(Zombie zombie) {
        if (zombie.isDead() || !zombie.isValid()) {
            return;
        }
        Location loc = zombie.getLocation();
        World world = zombie.getWorld();
        int zx = loc.getBlockX(), zy = loc.getBlockY(), zz = loc.getBlockZ();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (dx * dx + dy * dy + dz * dz > 9 || !world.isChunkLoaded((zx + dx) >> 4, (zz + dz) >> 4)) {
                        continue;
                    }
                    Block candidate = world.getBlockAt(zx + dx, zy + dy, zz + dz);
                    if (!Tag.WOODEN_DOORS.isTagged(candidate.getType())) {
                        continue;
                    }
                    Block baseDoor = resolveDoorBase(candidate);
                    BlockCoord coord = BlockCoord.of(baseDoor);
                    int hits = doorBatterHits.getOrDefault(coord, 0) + 1;
                    if (hits >= 2 || ThreadLocalRandom.current().nextDouble() < 0.35) {
                        doorBatterHits.remove(coord);
                        world.playSound(baseDoor.getLocation(), Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 1.0f, 0.9f);
                        world.spawnParticle(Particle.BLOCK, baseDoor.getLocation().add(0.5, 0.8, 0.5),
                                18, 0.3, 0.5, 0.3, 0.05, baseDoor.getBlockData());
                        baseDoor.breakNaturally();
                    } else {
                        doorBatterHits.put(coord, hits);
                        world.playSound(baseDoor.getLocation(), Sound.ENTITY_ZOMBIE_ATTACK_WOODEN_DOOR, 0.9f, 0.95f);
                        world.spawnParticle(Particle.BLOCK, baseDoor.getLocation().add(0.5, 0.8, 0.5),
                                8, 0.25, 0.4, 0.25, 0.02, baseDoor.getBlockData());
                    }
                    return;
                }
            }
        }
    }

    private Block resolveDoorBase(Block doorBlock) {
        if (doorBlock.getBlockData() instanceof Door door && door.getHalf() == Bisected.Half.TOP) {
            Block lower = doorBlock.getRelative(BlockFace.DOWN);
            if (Tag.WOODEN_DOORS.isTagged(lower.getType())) {
                return lower;
            }
        }
        return doorBlock;
    }

    private void boostNightForestWolf(Wolf wolf) {
        if (wolf.isDead() || wolf.isTamed() || !wolf.isValid()) {
            return;
        }
        Biome biome = wolf.getLocation().getBlock().getBiome();
        if (!FOREST_WOLF_BIOMES.contains(biome) && !biome.getKey().getKey().contains("forest") && !biome.getKey().getKey().contains("taiga")) {
            return;
        }
        wolf.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 120, 0, true, false, false));
        if (wolf.getTarget() != null) {
            return;
        }
        Player nearest = null;
        double bestDistSq = 14.0 * 14.0;
        for (Entity nearby : wolf.getNearbyEntities(14.0, 8.0, 14.0)) {
            if (nearby instanceof Player p && !isCreativeOrSpectator(p) && !p.isDead()) {
                double distSq = p.getLocation().distanceSquared(wolf.getLocation());
                if (distSq < bestDistSq) {
                    bestDistSq = distSq;
                    nearest = p;
                }
            }
        }
        if (nearest != null) {
            wolf.setAngry(true);
            wolf.setTarget(nearest);
        }
    }

    // =========================================================================
    // 6. COMBAT TAG (18s), ANTI-RELOG, CORPSE GRAVE CHESTS & INVENTORY WEIGHT
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof EnderCrystal || event.getEntity() instanceof EnderCrystal
                || event.getDamager() instanceof AbstractWindCharge) {
            event.setCancelled(true);
            return;
        }
        if (event.getDamager() instanceof Player meleeAttacker) {
            ItemStack mainHand = meleeAttacker.getInventory().getItemInMainHand();
            if (mainHand.getType() == Material.MACE && getCustomItemId(mainHand) == null) {
                event.setCancelled(true);
                sendThrottledMessage(meleeAttacker, "no_mace", 2500L,
                        Component.text("Ванільна Булава вирізана — викуйте Бойовий Молот (Клевець) у коваля!", NamedTextColor.RED));
                return;
            }
        }
        if (event.getFinalDamage() <= 0.0 || !(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = resolveAttacker(event.getDamager());
        if (attacker != null && !attacker.getUniqueId().equals(victim.getUniqueId())) {
            tagPlayerCombat(victim);
            tagPlayerCombat(attacker);
        }
    }

    private Player resolveAttacker(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile proj && proj.getShooter() instanceof Player shooter) {
            return shooter;
        }
        if (damager instanceof TNTPrimed tnt && tnt.getSource() instanceof Player source) {
            return source;
        }
        return null;
    }

    private void tagPlayerCombat(Player player) {
        if (isCreativeOrSpectator(player) || player.isDead()) {
            return;
        }
        long now = System.currentTimeMillis();
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        long prev = pdc.getOrDefault(keys.combatTagUntil, PersistentDataType.LONG, 0L);
        pdc.set(keys.combatTagUntil, PersistentDataType.LONG, now + COMBAT_TAG_DURATION_MS);
        if (prev <= now) {
            player.sendMessage(Component.text("⚔ Ви у стані бою (18 с) — вихід із гри призведе до смерті та втрати луту!", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        overloadedPlayers.remove(player.getUniqueId());
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        long tagUntil = pdc.getOrDefault(keys.combatTagUntil, PersistentDataType.LONG, 0L);
        pdc.remove(keys.combatTagUntil);

        if (tagUntil > System.currentTimeMillis() && !player.isDead() && !isCreativeOrSpectator(player)) {
            Bukkit.broadcast(Component.text("☠ " + player.getName() + " вийшов під час бою (Combat-Log) і загинув на місці!", NamedTextColor.DARK_RED));
            player.setHealth(0.0);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        player.getPersistentDataContainer().remove(keys.combatTagUntil);
        overloadedPlayers.remove(player.getUniqueId());
        if (event.getKeepInventory() || event.getDrops().isEmpty()) {
            return;
        }

        List<ItemStack> items = new ArrayList<>();
        for (ItemStack drop : event.getDrops()) {
            if (drop != null && !drop.getType().isAir()) {
                items.add(drop.clone());
            }
        }
        Block primary = items.isEmpty() ? null : findSafeGraveBlock(player.getLocation());
        if (primary == null) {
            return;
        }

        String graveId = UUID.randomUUID().toString();
        String ownerName = player.getName();
        int firstBatch = Math.min(27, items.size());
        placeAndPopulateGraveChest(primary, ownerName, graveId, items.subList(0, firstBatch));

        Block secondary = items.size() > 27 ? findSecondaryGraveBlock(primary) : null;
        int storedCount = firstBatch;
        if (secondary != null) {
            int secondEnd = Math.min(54, items.size());
            placeAndPopulateGraveChest(secondary, ownerName, graveId, items.subList(27, secondEnd));
            storedCount = secondEnd;
        }

        event.getDrops().clear();
        if (storedCount < items.size()) {
            event.getDrops().addAll(items.subList(storedCount, items.size()));
        }

        TextDisplay tombstone = primary.getWorld().spawn(primary.getLocation().add(0.5, 1.35, 0.5), TextDisplay.class, td -> {
            td.text(Component.text("✝ Могила: " + ownerName, NamedTextColor.RED).decoration(TextDecoration.BOLD, true)
                    .append(Component.newline())
                    .append(Component.text("Відкрита скриня загиблого (20 хв)", NamedTextColor.GRAY).decoration(TextDecoration.BOLD, false)));
            td.setBillboard(Display.Billboard.CENTER);
            td.setShadowed(true);
            td.setSeeThrough(false);
            td.setPersistent(true);
            td.getPersistentDataContainer().set(keys.graveOwner, PersistentDataType.STRING, graveId);
        });

        activeGravesById.put(graveId, new ActiveGrave(graveId, primary.getLocation(),
                secondary != null ? secondary.getLocation() : null, tombstone.getUniqueId(),
                System.currentTimeMillis() + GRAVE_LIFETIME_MS));
        graveIdByChest.put(BlockCoord.of(primary), graveId);
        if (secondary != null) {
            graveIdByChest.put(BlockCoord.of(secondary), graveId);
        }
        if (player.isOnline()) {
            player.sendMessage(Component.text("✝ На місці вашої загибелі постала Могила-Скриня (зникне через 20 хв).", NamedTextColor.GOLD));
        }
    }

    private void placeAndPopulateGraveChest(Block block, String ownerName, String graveId, List<ItemStack> batch) {
        block.setType(Material.CHEST, false);
        if (block.getBlockData() instanceof org.bukkit.block.data.type.Chest chestData) {
            chestData.setType(org.bukkit.block.data.type.Chest.Type.SINGLE);
            block.setBlockData(chestData, false);
        }
        if (block.getState() instanceof Chest state) {
            state.customName(Component.text("✝ Могила: " + ownerName, NamedTextColor.DARK_RED));
            state.getPersistentDataContainer().set(keys.graveOwner, PersistentDataType.STRING, graveId);
            state.update(true, false);
        }
        if (block.getState() instanceof Chest liveChest) {
            Inventory inv = liveChest.getBlockInventory();
            for (int i = 0; i < batch.size() && i < inv.getSize(); i++) {
                inv.setItem(i, batch.get(i));
            }
        }
    }

    private Block findSafeGraveBlock(Location deathLoc) {
        World world = deathLoc.getWorld();
        if (world == null || deathLoc.getY() < world.getMinHeight() + 1 || deathLoc.getY() >= world.getMaxHeight() - 2) {
            return null;
        }
        Block center = deathLoc.getBlock();
        if (center.getType() == Material.LAVA) {
            return null;
        }
        if (isReplaceableForGrave(center)) {
            return center;
        }
        return findSecondaryGraveBlock(center);
    }

    private Block findSecondaryGraveBlock(Block origin) {
        Block above = origin.getRelative(BlockFace.UP);
        if (isReplaceableForGrave(above)) {
            return above;
        }
        for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Block rel = origin.getRelative(face);
            if (isReplaceableForGrave(rel)) {
                return rel;
            }
        }
        return null;
    }

    private boolean isReplaceableForGrave(Block block) {
        Material type = block.getType();
        if (type == Material.LAVA || type == Material.BEDROCK || type == Material.CHEST || type == Material.TRAPPED_CHEST) {
            return false;
        }
        return type.isAir() || type == Material.WATER || type == Material.SNOW
                || type == Material.SHORT_GRASS || type == Material.TALL_GRASS
                || type == Material.FERN || type == Material.DEAD_BUSH || type == Material.VINE;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof Chest chest) || event.getViewers().size() > 1) {
            return;
        }
        String graveId = chest.getPersistentDataContainer().get(keys.graveOwner, PersistentDataType.STRING);
        if (graveId == null || !chest.getBlockInventory().isEmpty()) {
            return;
        }
        Block block = chest.getBlock();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (block.getState() instanceof Chest liveChest && liveChest.getBlockInventory().isEmpty()) {
                block.setType(Material.AIR, true);
                block.getWorld().playSound(block.getLocation(), Sound.BLOCK_WOOD_BREAK, 0.8f, 0.9f);
                detachGraveChest(block, graveId);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isTrackedGraveChest);
    }

    private boolean isTrackedGraveChest(Block block) {
        if (block.getType() != Material.CHEST) {
            return false;
        }
        return graveIdByChest.containsKey(BlockCoord.of(block))
                || (block.getState() instanceof Chest chest && chest.getPersistentDataContainer().has(keys.graveOwner, PersistentDataType.STRING));
    }

    private void handleGraveChestBreak(Block block) {
        String graveId = graveIdByChest.remove(BlockCoord.of(block));
        if (graveId == null && block.getState() instanceof Chest chest) {
            graveId = chest.getPersistentDataContainer().get(keys.graveOwner, PersistentDataType.STRING);
        }
        if (graveId != null) {
            final String resolvedId = graveId;
            Bukkit.getScheduler().runTask(plugin, () -> detachGraveChest(block, resolvedId));
        }
    }

    private void detachGraveChest(Block brokenBlock, String graveId) {
        graveIdByChest.remove(BlockCoord.of(brokenBlock));
        ActiveGrave grave = activeGravesById.get(graveId);
        if (grave == null) {
            removeOrphanTombstonesNear(brokenBlock.getLocation(), graveId);
            return;
        }
        boolean primaryExists = isGraveChestIntact(grave.primaryLoc, graveId);
        boolean secondaryExists = isGraveChestIntact(grave.secondaryLoc, graveId);
        if (!primaryExists && !secondaryExists) {
            removeTombstoneEntity(grave.displayUuid, grave.primaryLoc, graveId);
            activeGravesById.remove(graveId);
        }
    }

    private boolean isGraveChestIntact(Location loc, String graveId) {
        if (loc == null || loc.getBlock().getType() != Material.CHEST) {
            return false;
        }
        return loc.getBlock().getState() instanceof Chest chest
                && graveId.equals(chest.getPersistentDataContainer().get(keys.graveOwner, PersistentDataType.STRING));
    }

    private void cleanupExpiredGraves() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, ActiveGrave>> it = activeGravesById.entrySet().iterator();
        while (it.hasNext()) {
            ActiveGrave grave = it.next().getValue();
            if (now >= grave.expiresAt) {
                expireGraveChest(grave.primaryLoc);
                expireGraveChest(grave.secondaryLoc);
                removeTombstoneEntity(grave.displayUuid, grave.primaryLoc, grave.id);
                it.remove();
            }
        }
    }

    private void expireGraveChest(Location loc) {
        if (loc == null || loc.getWorld() == null) {
            return;
        }
        if (!loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
            loc.getChunk().load();
        }
        Block block = loc.getBlock();
        graveIdByChest.remove(BlockCoord.of(block));
        if (block.getState() instanceof Chest chest) {
            chest.getBlockInventory().clear();
        }
        if (block.getType() == Material.CHEST) {
            block.setType(Material.AIR, true);
        }
    }

    private void removeTombstoneEntity(UUID displayUuid, Location nearLoc, String graveId) {
        if (displayUuid != null) {
            Entity entity = Bukkit.getEntity(displayUuid);
            if (entity != null) {
                entity.remove();
                return;
            }
        }
        if (nearLoc != null) {
            removeOrphanTombstonesNear(nearLoc, graveId);
        }
    }

    private void removeOrphanTombstonesNear(Location loc, String graveId) {
        if (loc.getWorld() == null) {
            return;
        }
        for (Entity entity : loc.getWorld().getNearbyEntities(loc, 3.0, 4.0, 3.0)) {
            if (entity instanceof TextDisplay td
                    && graveId.equals(td.getPersistentDataContainer().get(keys.graveOwner, PersistentDataType.STRING))) {
                td.remove();
            }
        }
    }

    private void tickInventoryWeight() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isOnline() || player.isDead() || isCreativeOrSpectator(player)) {
                clearWeightSlowness(player);
                continue;
            }
            PlayerInventory inv = player.getInventory();
            enforceHeavyStackAndContainerLimits(player, inv);
            double totalWeightKg = 0.0;
            int emptyMainSlots = 0;
            boolean hasPackSaddlebags = false;

            for (ItemStack item : inv.getStorageContents()) {
                if (item == null || item.getType().isAir()) {
                    emptyMainSlots++;
                } else {
                    if (ID_PACK_SADDLEBAGS.equalsIgnoreCase(getCustomItemId(item))) {
                        hasPackSaddlebags = true;
                    }
                    totalWeightKg += getUnitWeightKg(item) * Math.max(1, item.getAmount());
                }
            }
            for (ItemStack armor : inv.getArmorContents()) {
                if (armor != null && !armor.getType().isAir()) {
                    totalWeightKg += getUnitWeightKg(armor) * Math.max(1, armor.getAmount());
                }
            }
            ItemStack offHand = inv.getItemInOffHand();
            if (!offHand.getType().isAir()) {
                if (ID_PACK_SADDLEBAGS.equalsIgnoreCase(getCustomItemId(offHand))) {
                    hasPackSaddlebags = true;
                }
                totalWeightKg += getUnitWeightKg(offHand) * Math.max(1, offHand.getAmount());
            }

            double maxCapacityKg = BASE_CARRY_WEIGHT_KG + (emptyMainSlots * EMPTY_SLOT_BONUS_KG)
                    + (hasPackSaddlebags ? PACK_BONUS_WEIGHT_KG : 0.0);
            double encumbrancePct = (totalWeightKg / maxCapacityKg) * 100.0;

            if (encumbrancePct > 100.0) {
                int amplifier = encumbrancePct > 130.0 ? 1 : 0;
                PotionEffect currentSlow = player.getPotionEffect(PotionEffectType.SLOWNESS);
                if (currentSlow == null || currentSlow.getAmplifier() <= amplifier) {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, amplifier, true, false, true));
                }
                overloadedPlayers.add(player.getUniqueId());
                PersistentDataContainer pdc = player.getPersistentDataContainer();
                boolean hasMedicalAlert = pdc.getOrDefault(keys.bleedingTicks, PersistentDataType.INTEGER, 0) > 0
                        || pdc.getOrDefault(keys.fractureTicks, PersistentDataType.INTEGER, 0) > 0;
                if (!hasMedicalAlert) {
                    sendThrottledActionBar(player, "weight_overload", 7500L,
                            Component.text("⚖ Перевантаження (" + Math.round(encumbrancePct) + "%): викладіть камінь/руду в сакви мула!",
                                    amplifier > 0 ? NamedTextColor.RED : NamedTextColor.GOLD));
                }
            } else {
                clearWeightSlowness(player);
            }
        }
    }

    private void clearWeightSlowness(Player player) {
        if (!overloadedPlayers.remove(player.getUniqueId())) {
            return;
        }
        if (player.getPersistentDataContainer().getOrDefault(keys.fractureTicks, PersistentDataType.INTEGER, 0) <= 0) {
            player.removePotionEffect(PotionEffectType.SLOWNESS);
        }
    }

    private double getUnitWeightKg(ItemStack item) {
        Material type = item.getType();
        String customId = getCustomItemId(item);
        if (ID_BATTERING_RAM.equalsIgnoreCase(customId)) {
            return 8.0;
        }
        if (ID_LUMBER_AXE.equalsIgnoreCase(customId)) {
            return 5.0;
        }
        if (ID_PACK_SADDLEBAGS.equalsIgnoreCase(customId)) {
            return 1.5;
        }
        if (HEAVY_BLOCK_MATERIALS.contains(type)) {
            return 8.0;
        }
        if (MEDIUM_ROCK_ORE_MATERIALS.contains(type) || Tag.LOGS.isTagged(type)) {
            return 0.8;
        }
        String name = type.name();
        if (name.endsWith("_CHESTPLATE")) {
            return type == Material.LEATHER_CHESTPLATE ? 2.5 : 6.0;
        }
        if (name.endsWith("_LEGGINGS")) {
            return type == Material.LEATHER_LEGGINGS ? 2.0 : 5.0;
        }
        if (name.endsWith("_HELMET")) {
            return type == Material.LEATHER_HELMET ? 1.5 : 3.5;
        }
        if (name.endsWith("_BOOTS")) {
            return type == Material.LEATHER_BOOTS ? 1.2 : 3.0;
        }
        if (type == Material.SHIELD) {
            return 5.5;
        }
        if (name.endsWith("_SWORD") || name.endsWith("_AXE") || name.endsWith("_PICKAXE")
                || name.endsWith("_SHOVEL") || name.endsWith("_HOE")
                || type == Material.TRIDENT || type == Material.CROSSBOW || type == Material.BOW || type == Material.MACE) {
            return 3.5;
        }
        return 0.05;
    }

    private void enforceHeavyStackAndContainerLimits(Player player, PlayerInventory inv) {
        if (player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) {
            return; // Do not reorder stacks while player actively interacts with external chest/gui
        }
        boolean splitWarn = false;
        boolean containerWarn = false;
        int containersRemaining = 3;

        ItemStack[] contents = inv.getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType().isAir() || getCustomItemId(item) != null) continue;
            Material m = item.getType();

            if (isHeavyStack16(m) && item.getAmount() > 16) {
                int excess = item.getAmount() - 16;
                item.setAmount(16);
                contents[i] = item;
                splitWarn = true;
                while (excess > 0) {
                    int chunk = Math.min(16, excess);
                    excess -= chunk;
                    ItemStack split = item.clone();
                    split.setAmount(chunk);
                    int emptySlot = findEmptyStorageSlot(contents);
                    if (emptySlot >= 0) {
                        contents[emptySlot] = split;
                    } else {
                        player.getWorld().dropItemNaturally(player.getLocation(), split);
                    }
                }
            } else if (isPocketLimitedContainer(m)) {
                if (containersRemaining <= 0) {
                    player.getWorld().dropItemNaturally(player.getLocation(), item.clone());
                    contents[i] = null;
                    containerWarn = true;
                } else if (item.getAmount() > containersRemaining) {
                    ItemStack drop = item.clone();
                    drop.setAmount(item.getAmount() - containersRemaining);
                    item.setAmount(containersRemaining);
                    contents[i] = item;
                    containersRemaining = 0;
                    player.getWorld().dropItemNaturally(player.getLocation(), drop);
                    containerWarn = true;
                } else {
                    containersRemaining -= item.getAmount();
                }
            }
        }
        if (splitWarn || containerWarn) {
            inv.setStorageContents(contents);
        }

        if (containerWarn) {
            sendThrottledActionBar(player, "container_limit", 4000L,
                    Component.text("Неможливо нести в кишені більше 3 скринь/бочок! Користуйтесь Ручним Візком або Мулом.", NamedTextColor.RED));
        } else if (splitWarn) {
            sendThrottledActionBar(player, "stack16_limit", 4000L,
                    Component.text("Важкі блоки, руди й колоди складаються максимум по 16 шт. у слоті!", NamedTextColor.GOLD));
        }
    }

    private int findEmptyStorageSlot(ItemStack[] contents) {
        for (int i = 0; i < contents.length; i++) {
            if (contents[i] == null || contents[i].getType().isAir()) return i;
        }
        return -1;
    }

    private boolean isHeavyStack16(Material m) {
        return MEDIUM_ROCK_ORE_MATERIALS.contains(m) || HEAVY_BLOCK_MATERIALS.contains(m) || Tag.LOGS.isTagged(m);
    }

    private boolean isPocketLimitedContainer(Material m) {
        return m == Material.CHEST || m == Material.TRAPPED_CHEST || m == Material.BARREL;
    }

    // =========================================================================
    // 7. SHARED UTILITIES & RECORDS
    // =========================================================================

    private boolean isCreativeOrSpectator(Player player) {
        GameMode mode = player.getGameMode();
        return mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR;
    }

    private String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        return meta == null ? null : meta.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    private void sendThrottledMessage(Player player, String channel, long cooldownMs, Component message) {
        if (acquireCooldown(player.getUniqueId(), channel, cooldownMs)) {
            player.sendMessage(message);
        }
    }

    private void sendThrottledActionBar(Player player, String channel, long cooldownMs, Component message) {
        if (acquireCooldown(player.getUniqueId(), channel, cooldownMs)) {
            player.sendActionBar(message);
        }
    }

    private boolean acquireCooldown(UUID uuid, String channel, long cooldownMs) {
        long now = System.currentTimeMillis();
        String key = uuid + ":" + channel;
        Long prev = messageCooldowns.get(key);
        if (prev != null && (now - prev) < cooldownMs) {
            return false;
        }
        messageCooldowns.put(key, now);
        return true;
    }

    private record BlockCoord(String worldName, int x, int y, int z) {
        static BlockCoord of(Block block) {
            return new BlockCoord(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        }
    }

    private record ActiveGrave(String id, Location primaryLoc, Location secondaryLoc, UUID displayUuid, long expiresAt) {
    }
}
