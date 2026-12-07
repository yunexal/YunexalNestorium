package com.yunexal.nestorium.worldcraft;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Lightable;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Horse;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Pillager;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vindicator;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.FurnaceBurnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.MapInitializeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

/**
 * Module 20 (Phase 5): Engineering (Windmills, Waterwheels, Drawbridges, Overhangs, Scaffolding Pulleys),
 * Crime Traces (Footsteps + Blood), Stealth & Intelligence (Scout Cloak, No-GPS Maps, Falcon Interception,
 * Secret Floor Stash), Dynamic Trampled Paths, Medieval Music Instruments & Highway Bandits.
 */
public final class EngineeringPathsAndStealthManager implements Listener {

    public static final String ID_WINDMILL_CORE = "windmill_core";
    public static final String ID_WATERWHEEL_CORE = "waterwheel_core";
    public static final String ID_DRAWBRIDGE_WINCH = "drawbridge_winch";
    public static final String ID_SCAFFOLDING_PULLEY = "scaffolding_pulley";
    public static final String ID_SCOUT_CLOAK = "scout_cloak";
    public static final String ID_HUNTING_FALCON = "hunting_falcon";
    public static final String ID_SECRET_STASH = "secret_floor_stash";
    public static final String ID_MEDIEVAL_LUTE = "medieval_lute";
    public static final String ID_WAR_DRUM = "war_drum";

    private static final String HIDDEN_TEAM_NAME = "nestorium_stealth";
    private static final String BANDIT_TAG = "nestorium_highway_bandit";

    private record BlockKey(UUID worldId, int x, int y, int z) {
        static BlockKey of(Block b) {
            return new BlockKey(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ());
        }
        static BlockKey of(Location l) {
            return new BlockKey(l.getWorld().getUID(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
        }
        Location toLocation() {
            World w = Bukkit.getWorld(worldId);
            return w == null ? null : new Location(w, x, y, z);
        }
        String serialize() {
            return worldId + ":" + x + ":" + y + ":" + z;
        }
        static BlockKey deserialize(String raw) {
            String[] p = raw.split(":");
            if (p.length != 4) return null;
            return new BlockKey(UUID.fromString(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]));
        }
    }

    private static final class MillNode {
        final BlockKey key;
        final boolean isWaterwheel;
        final BlockFace facing;
        final List<UUID> sailDisplayUuids = new ArrayList<>();
        float angleRad = 0f;
        int tickCounter = 0;

        MillNode(BlockKey key, boolean isWaterwheel, BlockFace facing) {
            this.key = key;
            this.isWaterwheel = isWaterwheel;
            this.facing = facing;
        }
    }

    private static final class DrawbridgeNode {
        final BlockKey key;
        final BlockFace direction;
        boolean extended = false;
        int length = 0;

        DrawbridgeNode(BlockKey key, BlockFace direction) {
            this.key = key;
            this.direction = direction;
        }
    }

    private static final class SecretStashNode {
        final BlockKey key;
        final ItemStack[] items = new ItemStack[9];

        SecretStashNode(BlockKey key) {
            this.key = key;
        }
    }

    private static final class StashHolder implements InventoryHolder {
        final BlockKey key;
        Inventory inv;
        StashHolder(BlockKey key) { this.key = key; }
        @Override
        public @NotNull Inventory getInventory() { return inv; }
    }

    private enum CrimeType {
        THEFT("Сліди взуття та зламу біля сховища"),
        BLOOD("Свіжі плями крові від нападу");
        final String hint;
        CrimeType(String hint) { this.hint = hint; }
    }

    private record CrimeTrace(Location loc, CrimeType type, UUID culpritUuid, long createdAt, long expiresAt) {}

    private static final class PathState {
        double wear;
        long lastSteppedAt;
        PathState(double wear, long lastSteppedAt) {
            this.wear = wear;
            this.lastSteppedAt = lastSteppedAt;
        }
    }

    private static final Set<Material> HEAVY_STRUCTURAL_STONE = EnumSet.of(
            Material.STONE, Material.COBBLESTONE, Material.STONE_BRICKS,
            Material.MOSSY_STONE_BRICKS, Material.DEEPSLATE, Material.COBBLED_DEEPSLATE,
            Material.DEEPSLATE_BRICKS, Material.BRICKS, Material.MUD_BRICKS
    );

    private static final Set<Material> CONTAINERS = EnumSet.of(
            Material.CHEST, Material.TRAPPED_CHEST, Material.BARREL
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final BiFunction<String, Integer, ItemStack> itemFactory;
    private final BiFunction<Player, Double, Boolean> falconInterceptor;
    private final BiConsumer<Player, Double> staminaRestorer;
    private final File storageFile;

    private final Map<BlockKey, MillNode> mills = new HashMap<>();
    private final Map<BlockKey, DrawbridgeNode> drawbridges = new HashMap<>();
    private final Map<BlockKey, BlockKey> pulleySet = new HashMap<>();
    private final Map<BlockKey, SecretStashNode> stashes = new HashMap<>();
    private final Deque<CrimeTrace> crimeTraces = new ArrayDeque<>();
    private final Map<BlockKey, PathState> pathGrid = new HashMap<>();
    private final Map<UUID, Location> lastSampledPos = new HashMap<>();

    private final Map<UUID, Long> falconCooldowns = new HashMap<>();
    private final Map<UUID, Long> musicCooldowns = new HashMap<>();
    private final Map<UUID, Long> banditCooldowns = new HashMap<>();

    private BukkitTask fastTask;
    private BukkitTask slowTask;
    private BukkitTask ambushTask;

    public EngineeringPathsAndStealthManager(
            JavaPlugin plugin,
            NestoriumKeys keys,
            BiFunction<String, Integer, ItemStack> itemFactory,
            BiFunction<Player, Double, Boolean> falconInterceptor,
            BiConsumer<Player, Double> staminaRestorer
    ) {
        this.plugin = plugin;
        this.keys = keys;
        this.itemFactory = itemFactory;
        this.falconInterceptor = falconInterceptor;
        this.staminaRestorer = staminaRestorer;
        this.storageFile = new File(plugin.getDataFolder(), "engineering_data.yml");
    }

    public void start() {
        loadData();
        registerRecipes();

        // 4L fast tick: rotating mill sails & smooth particle/display rotation
        this.fastTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickMillsAndVisuals, 10L, 4L);
        // 20L tick: trampled paths, scout cloak nametag stealth, crime trace clues, regrowth
        this.slowTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickStealthPathsAndCrimes, 20L, 20L);
        // 400L (20s) tick: highway bandit ambushes on wealthy travelers
        this.ambushTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickBanditAmbushes, 300L, 400L);
    }

    public void shutdown() {
        if (fastTask != null) fastTask.cancel();
        if (slowTask != null) slowTask.cancel();
        if (ambushTask != null) ambushTask.cancel();
        for (MillNode mill : mills.values()) {
            clearMillDisplays(mill);
        }
        cleanupStealthTeam();
        saveData();
    }

    public List<String> getItemIds() {
        return List.of(
                ID_WINDMILL_CORE, ID_WATERWHEEL_CORE, ID_DRAWBRIDGE_WINCH, ID_SCAFFOLDING_PULLEY,
                ID_SCOUT_CLOAK, ID_HUNTING_FALCON, ID_SECRET_STASH, ID_MEDIEVAL_LUTE, ID_WAR_DRUM
        );
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) return null;
        int qty = Math.max(1, amount);
        return switch (id) {
            case ID_WINDMILL_CORE -> buildItem(Material.FLETCHING_TABLE, qty, ID_WINDMILL_CORE, 5101,
                    Component.text("Вал Вітряного Млина", NamedTextColor.GOLD, TextDecoration.BOLD),
                    List.of(
                            Component.text("Меле пшеницю з сусідньої скрині в борошно", NamedTextColor.GRAY),
                            Component.text("Прискорює горни/печі поруч; працює краще на висоті", NamedTextColor.YELLOW)
                    ));
            case ID_WATERWHEEL_CORE -> buildItem(Material.COMPOSTER, qty, ID_WATERWHEEL_CORE, 5102,
                    Component.text("Вал Водяного Колеса", NamedTextColor.AQUA, TextDecoration.BOLD),
                    List.of(
                            Component.text("Встановіть поруч із течією води для приводу млина", NamedTextColor.GRAY),
                            Component.text("Автоматично меле зерно і піддуває печі поруч", NamedTextColor.YELLOW)
                    ));
            case ID_DRAWBRIDGE_WINCH -> buildItem(Material.GRINDSTONE, qty, ID_DRAWBRIDGE_WINCH, 5103,
                    Component.text("Лебідка Розвідного Мосту", NamedTextColor.GRAY, TextDecoration.BOLD),
                    List.of(
                            Component.text("ПКМ або важіль поруч: висуває/ховає дубовий міст", NamedTextColor.GRAY),
                            Component.text("Перекриває провали й рови довжиною до 6 блоків", NamedTextColor.YELLOW)
                    ));
            case ID_SCAFFOLDING_PULLEY -> buildItem(Material.SCAFFOLDING, qty, ID_SCAFFOLDING_PULLEY, 5104,
                    Component.text("Будівельний Блок-Підйомник", NamedTextColor.YELLOW, TextDecoration.BOLD),
                    List.of(
                            Component.text("ПКМ порожньою рукою: швидкий підйом будівельника вгору", NamedTextColor.GRAY),
                            Component.text("Стримує перевантаження риштувань на високих стінах", NamedTextColor.AQUA)
                    ));
            case ID_SCOUT_CLOAK -> buildScoutCloak(qty);
            case ID_HUNTING_FALCON -> buildItem(Material.FEATHER, qty, ID_HUNTING_FALCON, 5105,
                    Component.text("Мисливський Сокіл", NamedTextColor.GOLD, TextDecoration.BOLD),
                    List.of(
                            Component.text("ПКМ свистом у небо: перехоплює ворожих поштових голубів", NamedTextColor.GRAY),
                            Component.text("Радіус пошуку в небі — 90 блоків", NamedTextColor.YELLOW)
                    ));
            case ID_SECRET_STASH -> buildItem(Material.OAK_PLANKS, qty, ID_SECRET_STASH, 5106,
                    Component.text("Скритий Тайник Підлоги", NamedTextColor.DARK_GRAY, TextDecoration.BOLD),
                    List.of(
                            Component.text("Виглядає як звичайна дубова дошка підлоги", NamedTextColor.GRAY),
                            Component.text("Присівши (Shift + ПКМ): відкриває потайну схованку на 9 слотів", NamedTextColor.YELLOW)
                    ));
            case ID_MEDIEVAL_LUTE -> buildItem(Material.STICK, qty, ID_MEDIEVAL_LUTE, 5107,
                    Component.text("Лютня Трубадура", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD),
                    List.of(
                            Component.text("ПКМ: грає середньовічний мотив та відновлює витривалість", NamedTextColor.GRAY),
                            Component.text("Біля багаття лікує бойовий дух союзників", NamedTextColor.GREEN)
                    ));
            case ID_WAR_DRUM -> buildItem(Material.NOTE_BLOCK, qty, ID_WAR_DRUM, 5108,
                    Component.text("Бойовий Барабан", NamedTextColor.RED, TextDecoration.BOLD),
                    List.of(
                            Component.text("ПКМ: бойовий ритм, швидкість та сила союзникам поруч", NamedTextColor.GRAY),
                            Component.text("Повертає сили втомленому загону на марші", NamedTextColor.GOLD)
                    ));
            default -> null;
        };
    }

    private ItemStack buildScoutCloak(int amount) {
        ItemStack chest = buildItem(Material.LEATHER_CHESTPLATE, amount, ID_SCOUT_CLOAK, 0,
                Component.text("Плащ Розвідника", NamedTextColor.DARK_GREEN, TextDecoration.BOLD),
                List.of(
                        Component.text("Приховує ваш нікнейм уночі та під час присідання", NamedTextColor.GRAY),
                        Component.text("Незамінний для нічної розвідки й засідок", NamedTextColor.GREEN)
                ));
        ItemMeta meta = chest.getItemMeta();
        if (meta instanceof LeatherArmorMeta lam) {
            lam.setColor(Color.fromRGB(0x2B, 0x3D, 0x28));
            chest.setItemMeta(lam);
        }
        return chest;
    }

    private ItemStack buildItem(Material mat, int amount, String id, int cmd, Component name, List<Component> lore) {
        ItemStack stack = new ItemStack(mat, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(name.decoration(TextDecoration.ITALIC, false));
            meta.lore(lore.stream().map(c -> c.decoration(TextDecoration.ITALIC, false)).toList());
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, id);
            if (cmd > 0) meta.setCustomModelData(cmd);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_DYE);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public String getItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    private void registerRecipes() {
        addShaped("nestorium_windmill_core", createItem(ID_WINDMILL_CORE, 1),
                "WFW", "FIF", "WFW", 'W', Material.OAK_PLANKS, 'F', Material.OAK_FENCE, 'I', Material.IRON_INGOT);
        addShaped("nestorium_waterwheel_core", createItem(ID_WATERWHEEL_CORE, 1),
                "SDS", "DID", "SDS", 'S', Material.DARK_OAK_SLAB, 'D', Material.DARK_OAK_PLANKS, 'I', Material.IRON_INGOT);
        addShaped("nestorium_drawbridge_winch", createItem(ID_DRAWBRIDGE_WINCH, 1),
                "III", "LGL", " S ", 'I', Material.IRON_INGOT, 'L', Material.OAK_LOG, 'G', Material.GRINDSTONE, 'S', Material.STICK);
        addShaped("nestorium_scaffolding_pulley", createItem(ID_SCAFFOLDING_PULLEY, 2),
                " I ", "SSS", "R R", 'I', Material.IRON_INGOT, 'S', Material.SCAFFOLDING, 'R', Material.STRING);
        addShaped("nestorium_scout_cloak", createItem(ID_SCOUT_CLOAK, 1),
                "L L", "WLC", "W W", 'L', Material.LEATHER, 'W', Material.GREEN_WOOL, 'C', Material.BLACK_DYE);
        addShaped("nestorium_hunting_falcon", createItem(ID_HUNTING_FALCON, 1),
                " F ", "LGL", " S ", 'F', Material.FEATHER, 'L', Material.LEATHER, 'G', Material.GOLD_INGOT, 'S', Material.STRING);
        addShaped("nestorium_secret_stash", createItem(ID_SECRET_STASH, 1),
                "PPP", "PCP", "PIP", 'P', Material.OAK_PLANKS, 'C', Material.CHEST, 'I', Material.IRON_NUGGET);
        addShaped("nestorium_medieval_lute", createItem(ID_MEDIEVAL_LUTE, 1),
                "  S", " PT", "BP ", 'S', Material.STICK, 'P', Material.OAK_PLANKS, 'T', Material.STRING, 'B', Material.BOWL);
        addShaped("nestorium_war_drum", createItem(ID_WAR_DRUM, 1),
                "LLL", "PNP", "PPP", 'L', Material.LEATHER, 'P', Material.DARK_OAK_PLANKS, 'N', Material.NOTE_BLOCK);
    }

    private void addShaped(String keyName, ItemStack result, String r1, String r2, String r3, Object... args) {
        NamespacedKey key = new NamespacedKey(plugin, keyName);
        Bukkit.removeRecipe(key);
        ShapedRecipe recipe = new ShapedRecipe(key, result);
        recipe.shape(r1, r2, r3);
        for (int i = 0; i < args.length; i += 2) {
            recipe.setIngredient((Character) args[i], (Material) args[i + 1]);
        }
        Bukkit.addRecipe(recipe);
    }

    // ==================== A19: MAPS WITHOUT GPS PIN ====================

    @EventHandler
    public void onMapInit(MapInitializeEvent event) {
        event.getMap().setTrackingPosition(false);
    }

    // ==================== PLACE & BREAK STRUCTURES + OVERHANG PHYSICS ====================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlockPlaced();
        ItemStack hand = event.getItemInHand();
        String id = getItemId(hand);

        // War drum is played, not placed
        if (ID_WAR_DRUM.equals(id)) {
            event.setCancelled(true);
            playWarDrum(player);
            return;
        }

        if (ID_WINDMILL_CORE.equals(id)) {
            BlockKey k = BlockKey.of(block);
            BlockFace facing = player.getFacing().getOppositeFace();
            mills.put(k, new MillNode(k, false, facing));
            player.sendMessage(Component.text("[Інженерія] ", NamedTextColor.GOLD)
                    .append(Component.text("Вітряк встановлено! Поставте скриню з пшеницею поруч.", NamedTextColor.YELLOW)));
            return;
        }

        if (ID_WATERWHEEL_CORE.equals(id)) {
            BlockKey k = BlockKey.of(block);
            BlockFace facing = player.getFacing().getOppositeFace();
            mills.put(k, new MillNode(k, true, facing));
            player.sendMessage(Component.text("[Інженерія] ", NamedTextColor.AQUA)
                    .append(Component.text("Водяне колесо встановлено! Підведіть потік води поруч.", NamedTextColor.YELLOW)));
            return;
        }

        if (ID_DRAWBRIDGE_WINCH.equals(id)) {
            BlockKey k = BlockKey.of(block);
            BlockFace dir = player.getFacing();
            drawbridges.put(k, new DrawbridgeNode(k, dir));
            player.sendMessage(Component.text("[Інженерія] ", NamedTextColor.GRAY)
                    .append(Component.text("Лебідку мосту встановлено (напрям: " + dir.name() + "). ПКМ щоб висунути міст!", NamedTextColor.YELLOW)));
            return;
        }

        if (ID_SCAFFOLDING_PULLEY.equals(id)) {
            BlockKey k = BlockKey.of(block);
            pulleySet.put(k, k);
            player.sendActionBar(Component.text("Блок-підйомник встановлено (ПКМ піднімає нагору)", NamedTextColor.YELLOW));
            return;
        }

        if (ID_SECRET_STASH.equals(id)) {
            BlockKey k = BlockKey.of(block);
            stashes.put(k, new SecretStashNode(k));
            saveData();
            player.sendActionBar(Component.text("Скритий тайник замасковано! Shift+ПКМ щоб відкрити", NamedTextColor.DARK_GREEN));
            return;
        }

        // A14: Structural overhang limit on unsupported heavy masonry
        Material placedMat = block.getType();
        if (player.getGameMode() != org.bukkit.GameMode.CREATIVE && HEAVY_STRUCTURAL_STONE.contains(placedMat)) {
            int overhang = computeUnsupportedSpan(block);
            if (overhang >= 6) {
                event.setCancelled(true);
                player.sendActionBar(Component.text(
                        "Обвал навису (" + overhang + " бл. без опори)! Поставте колону знизу.",
                        NamedTextColor.RED));
                World w = block.getWorld();
                FallingBlock fb = w.spawnFallingBlock(block.getLocation().add(0.5, 0.5, 0.5), block.getBlockData());
                fb.setDropItem(true);
                w.playSound(block.getLocation(), Sound.BLOCK_STONE_BREAK, 1.0f, 0.7f);
            }
        }
    }

    private int computeUnsupportedSpan(Block start) {
        if (start.getRelative(BlockFace.DOWN).getType().isSolid()) return 0;
        int bestToSupport = 99;
        BlockFace[] horiz = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
        for (BlockFace dir : horiz) {
            Block cur = start;
            for (int step = 1; step <= 7; step++) {
                cur = cur.getRelative(dir);
                if (!cur.getType().isSolid()) break;
                if (cur.getRelative(BlockFace.DOWN).getType().isSolid()) {
                    bestToSupport = Math.min(bestToSupport, step);
                    break;
                }
            }
        }
        return bestToSupport == 99 ? 7 : bestToSupport;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        BlockKey key = BlockKey.of(block);

        MillNode mill = mills.remove(key);
        if (mill != null) {
            clearMillDisplays(mill);
            event.setDropItems(false);
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                    createItem(mill.isWaterwheel ? ID_WATERWHEEL_CORE : ID_WINDMILL_CORE, 1));
        }

        DrawbridgeNode bridge = drawbridges.remove(key);
        if (bridge != null) {
            retractDrawbridgeBlocks(bridge);
            event.setDropItems(false);
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                    createItem(ID_DRAWBRIDGE_WINCH, 1));
        }

        if (pulleySet.remove(key) != null) {
            event.setDropItems(false);
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5),
                    createItem(ID_SCAFFOLDING_PULLEY, 1));
        }

        SecretStashNode stash = stashes.remove(key);
        if (stash != null) {
            event.setDropItems(false);
            Location dropLoc = block.getLocation().add(0.5, 0.5, 0.5);
            for (ItemStack item : stash.items) {
                if (item != null && !item.getType().isAir()) {
                    block.getWorld().dropItemNaturally(dropLoc, item);
                }
            }
            block.getWorld().dropItemNaturally(dropLoc, createItem(ID_SECRET_STASH, 1));
            saveData();
        }

        // A17: Breaking containers or oak/iron doors records crime trace (footprints)
        Material t = block.getType();
        if (CONTAINERS.contains(t) || t == Material.OAK_DOOR || t == Material.IRON_DOOR) {
            recordCrimeTrace(block.getLocation().add(0.5, 0.2, 0.5), CrimeType.THEFT, event.getPlayer().getUniqueId());
        }
    }

    // ==================== INTERACTIONS: DRAWBRIDGE, PULLEY, STASH, FALCON, MUSIC ====================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        ItemStack hand = event.getItem();
        String id = getItemId(hand);

        // Hunting Falcon aerial interception
        if (ID_HUNTING_FALCON.equals(id)) {
            event.setCancelled(true);
            launchHuntingFalcon(player);
            return;
        }

        // Musical Instruments
        if (ID_MEDIEVAL_LUTE.equals(id)) {
            event.setCancelled(true);
            playLute(player);
            return;
        }
        if (ID_WAR_DRUM.equals(id)) {
            event.setCancelled(true);
            playWarDrum(player);
            return;
        }

        if (action == Action.RIGHT_CLICK_BLOCK && event.getClickedBlock() != null) {
            Block clicked = event.getClickedBlock();
            BlockKey key = BlockKey.of(clicked);

            // Secret floor stash: ONLY opens when sneaking
            SecretStashNode stash = stashes.get(key);
            if (stash != null) {
                if (player.isSneaking()) {
                    event.setCancelled(true);
                    openStashGui(player, stash);
                }
                return;
            }

            // Drawbridge Winch direct toggle
            DrawbridgeNode bridge = drawbridges.get(key);
            if (bridge != null) {
                event.setCancelled(true);
                toggleDrawbridge(bridge, player);
                return;
            }

            // Adjacent lever toggle for drawbridge winch
            if (clicked.getType() == Material.LEVER) {
                for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN}) {
                    DrawbridgeNode adj = drawbridges.get(BlockKey.of(clicked.getRelative(f)));
                    if (adj != null) {
                        toggleDrawbridge(adj, player);
                        break;
                    }
                }
            }

            // Scaffolding pulley hoist
            if (pulleySet.containsKey(key)) {
                event.setCancelled(true);
                player.setVelocity(new Vector(player.getVelocity().getX() * 0.4, 0.85, player.getVelocity().getZ() * 0.4));
                clicked.getWorld().playSound(clicked.getLocation(), Sound.ITEM_ARMOR_EQUIP_CHAIN, 0.6f, 1.4f);
            }
        }
    }

    private void toggleDrawbridge(DrawbridgeNode bridge, Player actor) {
        Location origin = bridge.key.toLocation();
        if (origin == null) return;
        Block base = origin.getBlock().getRelative(BlockFace.DOWN);
        if (!bridge.extended) {
            int placed = 0;
            for (int i = 1; i <= 6; i++) {
                Block target = base.getRelative(bridge.direction, i);
                Material m = target.getType();
                if (m.isAir() || m == Material.WATER) {
                    target.setType(Material.OAK_PLANKS);
                    placed = i;
                } else {
                    break;
                }
            }
            bridge.extended = placed > 0;
            bridge.length = placed;
            origin.getWorld().playSound(origin, Sound.BLOCK_WOODEN_DOOR_OPEN, 1.0f, 0.6f);
            actor.sendActionBar(Component.text("Розвідний міст опущено (" + placed + " бл.)", NamedTextColor.GOLD));
        } else {
            retractDrawbridgeBlocks(bridge);
            origin.getWorld().playSound(origin, Sound.BLOCK_WOODEN_DOOR_CLOSE, 1.0f, 0.6f);
            actor.sendActionBar(Component.text("Розвідний міст піднято", NamedTextColor.GRAY));
        }
    }

    private void retractDrawbridgeBlocks(DrawbridgeNode bridge) {
        Location origin = bridge.key.toLocation();
        if (origin == null) return;
        Block base = origin.getBlock().getRelative(BlockFace.DOWN);
        for (int i = 1; i <= bridge.length; i++) {
            Block target = base.getRelative(bridge.direction, i);
            if (target.getType() == Material.OAK_PLANKS) {
                target.setType(Material.AIR);
            }
        }
        bridge.extended = false;
        bridge.length = 0;
    }

    private void openStashGui(Player player, SecretStashNode stash) {
        StashHolder holder = new StashHolder(stash.key);
        Inventory inv = Bukkit.createInventory(holder, 9, Component.text("Тайник у підлозі", NamedTextColor.DARK_GRAY));
        holder.inv = inv;
        inv.setContents(stash.items);
        player.openInventory(inv);
        player.playSound(player.getLocation(), Sound.BLOCK_BARREL_OPEN, 0.45f, 0.7f);
    }

    @EventHandler
    public void onStashClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof StashHolder holder) {
            SecretStashNode node = stashes.get(holder.key);
            if (node != null) {
                ItemStack[] contents = event.getInventory().getContents();
                for (int i = 0; i < 9; i++) {
                    node.items[i] = i < contents.length ? contents[i] : null;
                }
                saveData();
            }
        }
    }

    // ==================== A17: CRIME TRACES & BANDIT LOOT ====================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onContainerTheftClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory clicked = event.getClickedInventory();
        if (clicked == null || clicked.getLocation() == null) return;
        Material type = clicked.getLocation().getBlock().getType();
        if (CONTAINERS.contains(type) && event.getCurrentItem() != null && !event.getCurrentItem().getType().isAir()) {
            recordCrimeTrace(clicked.getLocation().clone().add(0.5, 0.2, 0.5), CrimeType.THEFT, player.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerPvpDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        if (event.getFinalDamage() < 2.0) return;
        UUID culprit = (event.getDamager() instanceof Player attacker) ? attacker.getUniqueId() : victim.getUniqueId();
        recordCrimeTrace(victim.getLocation().clone(), CrimeType.BLOOD, culprit);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeathCrime(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        recordCrimeTrace(victim.getLocation().clone(), CrimeType.BLOOD, killer != null ? killer.getUniqueId() : victim.getUniqueId());
    }

    private void recordCrimeTrace(Location loc, CrimeType type, UUID culprit) {
        if (loc.getWorld() == null) return;
        long now = System.currentTimeMillis();
        // Avoid spamming traces within 1.5m inside 4s
        for (CrimeTrace existing : crimeTraces) {
            if (existing.type() == type && now - existing.createdAt() < 4000L
                    && existing.loc().getWorld() == loc.getWorld()
                    && existing.loc().distanceSquared(loc) < 2.25) {
                return;
            }
        }
        while (crimeTraces.size() >= 256) {
            crimeTraces.pollFirst();
        }
        crimeTraces.addLast(new CrimeTrace(loc.clone(), type, culprit, now, now + 600_000L));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBanditDeath(EntityDeathEvent event) {
        LivingEntity e = event.getEntity();
        if (!e.getPersistentDataContainer().has(keys.itemId, PersistentDataType.STRING)) return;
        if (!BANDIT_TAG.equals(e.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING))) return;

        int bonusCoins = ThreadLocalRandom.current().nextInt(2, 6);
        ItemStack coins = itemFactory != null ? itemFactory.apply("silver_denarius", bonusCoins) : null;
        if (coins != null) {
            event.getDrops().add(coins);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFurnaceBurnBoost(FurnaceBurnEvent event) {
        Block furnace = event.getBlock();
        Location loc = furnace.getLocation();
        for (MillNode mill : mills.values()) {
            Location ml = mill.key.toLocation();
            if (ml != null && ml.getWorld() == loc.getWorld() && ml.distanceSquared(loc) <= 36.0 && isMillPowered(mill, ml)) {
                event.setBurnTime((int) (event.getBurnTime() * 1.45));
                break;
            }
        }
    }

    // ==================== FALCON & MUSIC ACTIONS ====================

    private void launchHuntingFalcon(Player player) {
        long now = System.currentTimeMillis();
        long cd = falconCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < cd) {
            player.sendActionBar(Component.text("Сокіл ще повертається... (" + Math.max(1, (cd - now) / 1000L) + "с)", NamedTextColor.GRAY));
            return;
        }
        falconCooldowns.put(player.getUniqueId(), now + 8000L);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PARROT_FLY, 1.2f, 1.5f);
        player.getWorld().spawnParticle(Particle.CLOUD, player.getEyeLocation().add(0, 1.2, 0), 10, 0.4, 0.6, 0.4, 0.05);

        boolean hit = falconInterceptor != null && falconInterceptor.apply(player, 90.0);
        if (!hit) {
            player.sendActionBar(Component.text("Мисливський сокіл облетів небо (90 бл.): голубів не знайдено", NamedTextColor.YELLOW));
        }
    }

    private void playLute(Player player) {
        long now = System.currentTimeMillis();
        if (now < musicCooldowns.getOrDefault(player.getUniqueId(), 0L)) return;
        musicCooldowns.put(player.getUniqueId(), now + 3500L);

        Location loc = player.getLocation();
        float[] notes = {0.79f, 1.0f, 1.19f, 1.5f};
        for (int i = 0; i < notes.length; i++) {
            final float pitch = notes[i];
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    player.getWorld().playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_GUITAR, 1.0f, pitch);
                    player.getWorld().spawnParticle(Particle.NOTE, player.getEyeLocation().add(0, 0.5, 0), 2, 0.4, 0.2, 0.4);
                }
            }, i * 3L);
        }

        boolean nearFire = isNearLitCampfire(loc, 7);
        for (Player nearby : loc.getWorld().getPlayers()) {
            if (nearby.getLocation().distanceSquared(loc) <= 100.0) {
                if (staminaRestorer != null) staminaRestorer.accept(nearby, 18.0);
                if (nearFire) {
                    nearby.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 80, 0, true, false, true));
                }
            }
        }
        player.sendActionBar(Component.text(nearFire
                ? "Багаття та лютня зігрівають серце (відновлення сил)"
                : "Мелодія лютні повертає витривалість", NamedTextColor.LIGHT_PURPLE));
    }

    private void playWarDrum(Player player) {
        long now = System.currentTimeMillis();
        long cd = musicCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < cd) return;
        musicCooldowns.put(player.getUniqueId(), now + 10_000L);

        Location loc = player.getLocation();
        player.getWorld().playSound(loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1.8f, 0.7f);
        Bukkit.getScheduler().runTaskLater(plugin, () ->
                loc.getWorld().playSound(loc, Sound.BLOCK_NOTE_BLOCK_BASEDRUM, 1.8f, 0.85f), 4L);
        Bukkit.getScheduler().runTaskLater(plugin, () ->
                loc.getWorld().playSound(loc, Sound.BLOCK_NOTE_BLOCK_SNARE, 1.4f, 0.9f), 8L);

        for (Player nearby : loc.getWorld().getPlayers()) {
            if (nearby.getLocation().distanceSquared(loc) <= 144.0) {
                if (staminaRestorer != null) staminaRestorer.accept(nearby, 25.0);
                nearby.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 120, 0, true, false, true));
                nearby.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 100, 0, true, false, true));
                nearby.sendActionBar(Component.text("Бій барабанів запалює бойовий дух!", NamedTextColor.RED));
            }
        }
    }

    private boolean isNearLitCampfire(Location loc, int radius) {
        World w = loc.getWorld();
        if (w == null) return false;
        int bx = loc.getBlockX(), by = loc.getBlockY(), bz = loc.getBlockZ();
        for (int dx = -radius; dx <= radius; dx += 2) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -radius; dz <= radius; dz += 2) {
                    Block b = w.getBlockAt(bx + dx, by + dy, bz + dz);
                    if ((b.getType() == Material.CAMPFIRE || b.getType() == Material.SOUL_CAMPFIRE)
                            && b.getBlockData() instanceof Lightable l && l.isLit()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    // ==================== WINDMILL & WATERWHEEL TICK (4L) ====================

    private void tickMillsAndVisuals() {
        for (MillNode mill : new ArrayList<>(mills.values())) {
            Location center = mill.key.toLocation();
            if (center == null || center.getWorld() == null) continue;
            if (!center.getWorld().isChunkLoaded(mill.key.x() >> 4, mill.key.z() >> 4)) {
                clearMillDisplays(mill);
                continue;
            }
            if (center.getBlock().getType() != (mill.isWaterwheel ? Material.COMPOSTER : Material.FLETCHING_TABLE)) {
                clearMillDisplays(mill);
                mills.remove(mill.key);
                continue;
            }

            if (!isMillPowered(mill, center)) continue;

            mill.angleRad = (float) ((mill.angleRad + (mill.isWaterwheel ? 0.14 : 0.09)) % (Math.PI * 2.0));
            syncMillDisplays(mill, center);

            mill.tickCounter++;
            if (mill.tickCounter % 40 == 0) { // every ~8 seconds
                grindAdjacentWheat(center);
            }
        }
    }

    private boolean isMillPowered(MillNode mill, Location loc) {
        if (mill.isWaterwheel) {
            Block b = loc.getBlock();
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = -2; dy <= 1; dy++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        if (b.getRelative(dx, dy, dz).getType() == Material.WATER) return true;
                    }
                }
            }
            return false;
        }
        // Windmill needs open air / elevation >= 62
        return loc.getBlockY() >= 62 && loc.getWorld().getHighestBlockYAt(loc) <= loc.getBlockY() + 6;
    }

    private void syncMillDisplays(MillNode mill, Location center) {
        World w = center.getWorld();
        if (w == null) return;
        Location hub = center.clone().add(0.5, 0.5, 0.5);
        Vector offsetDir = mill.facing.getDirection().multiply(0.65);
        Location axleCenter = hub.clone().add(offsetDir);

        boolean needsSpawn = mill.sailDisplayUuids.size() != 4;
        if (!needsSpawn) {
            for (UUID uid : mill.sailDisplayUuids) {
                Entity e = Bukkit.getEntity(uid);
                if (e == null || !e.isValid()) {
                    needsSpawn = true;
                    break;
                }
            }
        }
        if (needsSpawn) {
            clearMillDisplays(mill);
            Material mat = mill.isWaterwheel ? Material.DARK_OAK_PLANKS : Material.WHITE_WOOL;
            for (int i = 0; i < 4; i++) {
                BlockDisplay bd = w.spawn(axleCenter, BlockDisplay.class, d -> {
                    d.setBlock(mat.createBlockData());
                    d.setPersistent(false);
                });
                mill.sailDisplayUuids.add(bd.getUniqueId());
            }
        }

        double armLen = mill.isWaterwheel ? 1.5 : 2.3;
        boolean alongZ = Math.abs(mill.facing.getModZ()) > 0;
        for (int i = 0; i < 4; i++) {
            Entity e = Bukkit.getEntity(mill.sailDisplayUuids.get(i));
            if (!(e instanceof BlockDisplay bd)) continue;
            double ang = mill.angleRad + (i * Math.PI * 0.5);
            double u = Math.cos(ang) * armLen;
            double v = Math.sin(ang) * armLen;

            Location target = alongZ
                    ? axleCenter.clone().add(u, v, 0)
                    : axleCenter.clone().add(0, v, u);
            bd.teleport(target);
            float sx = alongZ ? (mill.isWaterwheel ? 0.8f : 1.1f) : 0.18f;
            float sy = mill.isWaterwheel ? 0.35f : 0.45f;
            float sz = alongZ ? 0.18f : (mill.isWaterwheel ? 0.8f : 1.1f);
            AxisAngle4f rot = alongZ
                    ? new AxisAngle4f((float) ang, 0f, 0f, 1f)
                    : new AxisAngle4f((float) ang, 1f, 0f, 0f);
            bd.setTransformation(new Transformation(
                    new Vector3f(-sx * 0.5f, -sy * 0.5f, -sz * 0.5f),
                    rot,
                    new Vector3f(sx, sy, sz),
                    new AxisAngle4f(0f, 0f, 0f, 1f)
            ));
        }
    }

    private void clearMillDisplays(MillNode mill) {
        for (UUID uid : mill.sailDisplayUuids) {
            Entity e = Bukkit.getEntity(uid);
            if (e != null) e.remove();
        }
        mill.sailDisplayUuids.clear();
    }

    private void grindAdjacentWheat(Location center) {
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.DOWN};
        for (BlockFace face : faces) {
            Block b = center.getBlock().getRelative(face);
            if (b.getState() instanceof Chest chest) {
                Inventory inv = chest.getInventory();
                for (int i = 0; i < inv.getSize(); i++) {
                    ItemStack item = inv.getItem(i);
                    if (item != null && item.getType() == Material.WHEAT && item.getAmount() > 0) {
                        item.setAmount(item.getAmount() - 1);
                        ItemStack flour = itemFactory != null ? itemFactory.apply("wheat_flour", 2) : null;
                        if (flour != null) {
                            Map<Integer, ItemStack> leftover = inv.addItem(flour);
                            for (ItemStack drop : leftover.values()) {
                                center.getWorld().dropItemNaturally(center.clone().add(0.5, 1.0, 0.5), drop);
                            }
                        }
                        center.getWorld().playSound(center, Sound.BLOCK_GRINDSTONE_USE, 0.35f, 1.1f);
                        return;
                    }
                }
            }
        }
    }

    // ==================== STEALTH, PATHS & CRIME TRACE TICK (20L) ====================

    private void tickStealthPathsAndCrimes() {
        long now = System.currentTimeMillis();

        // Purge expired crime traces
        while (!crimeTraces.isEmpty() && crimeTraces.peekFirst().expiresAt() < now) {
            crimeTraces.pollFirst();
        }

        Scoreboard mainBoard = Bukkit.getScoreboardManager() != null
                ? Bukkit.getScoreboardManager().getMainScoreboard() : null;
        Team stealthTeam = ensureStealthTeam(mainBoard);

        for (Player player : Bukkit.getOnlinePlayers()) {
            // A19: Scout cloak nametag stealth
            if (stealthTeam != null) {
                boolean wearingCloak = ID_SCOUT_CLOAK.equals(getItemId(player.getInventory().getChestplate()));
                long time = player.getWorld().getTime();
                boolean dark = (time >= 13000L && time <= 23000L) || player.getLocation().getBlock().getLightLevel() < 7;
                boolean hidden = wearingCloak && (player.isSneaking() || dark);
                if (hidden) {
                    if (!stealthTeam.hasEntry(player.getName())) stealthTeam.addEntry(player.getName());
                } else {
                    if (stealthTeam.hasEntry(player.getName())) stealthTeam.removeEntry(player.getName());
                }
            }

            // A17: Crime traces visible while sneaking or holding lantern
            ItemStack mainHand = player.getInventory().getItemInMainHand();
            ItemStack offHand = player.getInventory().getItemInOffHand();
            boolean inspecting = player.isSneaking()
                    || mainHand.getType() == Material.LANTERN || offHand.getType() == Material.LANTERN
                    || "oil_lantern".equals(getItemId(mainHand)) || "oil_lantern".equals(getItemId(offHand));
            if (inspecting) {
                showNearbyCrimeTraces(player, now);
            }

            // A20: Dynamic trampled paths from player steps
            if (player.getGameMode() == org.bukkit.GameMode.SURVIVAL) {
                sampleEntityStep(player, computePlayerWeight(player), now);
                Block ground = player.getLocation().clone().subtract(0, 0.25, 0).getBlock();
                if (ground.getType() == Material.DIRT_PATH && player.isSprinting()) {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 28, 0, true, false, false));
                }

                // Sample nearby moving heavy mobs/mounts too
                for (Entity nearby : player.getNearbyEntities(24, 6, 24)) {
                    if (nearby instanceof LivingEntity le && !(le instanceof Player) && le.isOnGround()) {
                        double mobWeight = switch (le.getType()) {
                            case HORSE, DONKEY, MULE, RAVAGER, IRON_GOLEM -> 2.1;
                            case COW, MOOSHROOM, POLAR_BEAR -> 1.5;
                            default -> 0.65;
                        };
                        sampleEntityStep(le, mobWeight, now);
                    }
                }
            }
        }

        // Regrow abandoned dynamic paths every ~20s via random slice / sweep
        Iterator<Map.Entry<BlockKey, PathState>> pit = pathGrid.entrySet().iterator();
        int inspected = 0;
        while (pit.hasNext() && inspected < 450) {
            inspected++;
            Map.Entry<BlockKey, PathState> entry = pit.next();
            PathState st = entry.getValue();
            if (now - st.lastSteppedAt < 360_000L) continue; // 6 minutes of disuse before regrowth
            Location loc = entry.getKey().toLocation();
            if (loc == null || !loc.getWorld().isChunkLoaded(entry.getKey().x() >> 4, entry.getKey().z() >> 4)) continue;

            Block b = loc.getBlock();
            if (b.getType() == Material.DIRT_PATH) {
                b.setType(Material.COARSE_DIRT);
                st.wear = 9.0;
                st.lastSteppedAt = now - 280_000L;
            } else if (b.getType() == Material.COARSE_DIRT) {
                b.setType(Material.GRASS_BLOCK);
                pit.remove();
            } else {
                pit.remove();
            }
        }
    }

    private void showNearbyCrimeTraces(Player inspector, long now) {
        Location pLoc = inspector.getLocation();
        CrimeTrace closest = null;
        double closestSq = 25.0; // 5m radius

        for (CrimeTrace trace : crimeTraces) {
            if (trace.loc().getWorld() != pLoc.getWorld()) continue;
            double dSq = trace.loc().distanceSquared(pLoc);
            if (dSq > 36.0) continue;

            Color color = trace.type() == CrimeType.BLOOD
                    ? Color.fromRGB(0xB2, 0x10, 0x10)
                    : Color.fromRGB(0x68, 0x4A, 0x2E);
            inspector.spawnParticle(Particle.DUST, trace.loc().clone().add(0, 0.15, 0),
                    4, 0.25, 0.08, 0.25, new Particle.DustOptions(color, 1.15f));

            if (dSq < closestSq) {
                closestSq = dSq;
                closest = trace;
            }
        }
        if (closest != null) {
            long secsAgo = Math.max(1L, (now - closest.createdAt()) / 1000L);
            inspector.sendActionBar(Component.text("[" + closest.type().hint + " | " + secsAgo + "с тому]",
                    closest.type() == CrimeType.BLOOD ? NamedTextColor.RED : NamedTextColor.GOLD));
        }
    }

    private double computePlayerWeight(Player p) {
        double weight = 1.0;
        for (ItemStack armor : p.getInventory().getArmorContents()) {
            if (armor == null) continue;
            String n = armor.getType().name();
            if (n.contains("IRON") || n.contains("NETHERITE") || n.contains("GOLD")) weight += 0.35;
            else if (n.contains("CHAINMAIL")) weight += 0.22;
        }
        if (p.getVehicle() instanceof Horse) weight += 1.1;
        if (p.isSneaking()) weight *= 0.25;
        return weight;
    }

    private void sampleEntityStep(LivingEntity entity, double weight, long now) {
        if (!entity.isOnGround()) return;
        Location cur = entity.getLocation();
        Location prev = lastSampledPos.put(entity.getUniqueId(), cur.clone());
        if (prev != null && prev.getWorld() == cur.getWorld() && prev.distanceSquared(cur) < 0.08) {
            return; // standing still doesn't trample roads
        }

        Block ground = cur.clone().subtract(0, 0.25, 0).getBlock();
        Material t = ground.getType();
        if (t != Material.GRASS_BLOCK && t != Material.COARSE_DIRT && t != Material.DIRT_PATH) return;

        if (pathGrid.size() > 12000) return;
        BlockKey key = BlockKey.of(ground);
        PathState state = pathGrid.computeIfAbsent(key, k -> new PathState(0.0, now));
        state.lastSteppedAt = now;

        double rainMult = cur.getWorld().hasStorm() ? 1.8 : 1.0;
        state.wear += weight * rainMult;

        if (t == Material.GRASS_BLOCK && state.wear >= 10.0) {
            ground.setType(Material.COARSE_DIRT);
        } else if (t == Material.COARSE_DIRT && state.wear >= 22.0) {
            ground.setType(Material.DIRT_PATH);
        }
    }

    // ==================== A20: HIGHWAY BANDIT AMBUSHES ====================

    private void tickBanditAmbushes() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead() || player.getGameMode() != org.bukkit.GameMode.SURVIVAL) continue;
            World w = player.getWorld();
            if (w.getEnvironment() != World.Environment.NORMAL) continue;
            if (now < banditCooldowns.getOrDefault(player.getUniqueId(), 0L)) continue;
            if (player.getLocation().getBlock().getLightFromBlocks() >= 5) continue;

            int silver = countCoin(player, "silver_denarius");
            int gold = countCoin(player, "gold_florin");
            if (silver < 12 && gold < 3) continue;

            if (ThreadLocalRandom.current().nextDouble() >= 0.07) continue;

            banditCooldowns.put(player.getUniqueId(), now + 360_000L);
            Vector dir = player.getLocation().getDirection().setY(0);
            if (dir.lengthSquared() < 0.01) dir = new Vector(1, 0, 0);
            Location ambushLoc = player.getLocation().clone().add(dir.normalize().multiply(16));
            ambushLoc.setY(w.getHighestBlockYAt(ambushLoc) + 1);

            for (int i = 0; i < 2; i++) {
                Location s = ambushLoc.clone().add((i == 0 ? -1.5 : 1.5), 0, 0);
                if (i == 0) {
                    Vindicator v = (Vindicator) w.spawnEntity(s, EntityType.VINDICATOR, CreatureSpawnEvent.SpawnReason.CUSTOM);
                    v.customName(Component.text("Розбійник зі шляху", NamedTextColor.RED));
                    v.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, BANDIT_TAG);
                    v.setTarget(player);
                } else {
                    Pillager p = (Pillager) w.spawnEntity(s, EntityType.PILLAGER, CreatureSpawnEvent.SpawnReason.CUSTOM);
                    p.customName(Component.text("Грабіжник тракту", NamedTextColor.RED));
                    p.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, BANDIT_TAG);
                    p.setTarget(player);
                }
            }
            player.sendMessage(Component.text("[Засідка!] ", NamedTextColor.DARK_RED, TextDecoration.BOLD)
                    .append(Component.text("Розбійники почули дзвін ваших монет на тракті!", NamedTextColor.RED)));
        }
    }

    private int countCoin(Player p, String coinId) {
        int total = 0;
        for (ItemStack item : p.getInventory().getContents()) {
            if (coinId.equals(getItemId(item))) {
                total += item.getAmount();
            }
        }
        return total;
    }

    // ==================== STEALTH SCOREBOARD & STORAGE ====================

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        lastSampledPos.remove(p.getUniqueId());
        Scoreboard mainBoard = Bukkit.getScoreboardManager() != null
                ? Bukkit.getScoreboardManager().getMainScoreboard() : null;
        if (mainBoard != null) {
            Team t = mainBoard.getTeam(HIDDEN_TEAM_NAME);
            if (t != null) t.removeEntry(p.getName());
        }
    }

    private Team ensureStealthTeam(Scoreboard board) {
        if (board == null) return null;
        Team team = board.getTeam(HIDDEN_TEAM_NAME);
        if (team == null) {
            team = board.registerNewTeam(HIDDEN_TEAM_NAME);
        }
        team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        return team;
    }

    private void cleanupStealthTeam() {
        if (Bukkit.getScoreboardManager() == null) return;
        Team team = Bukkit.getScoreboardManager().getMainScoreboard().getTeam(HIDDEN_TEAM_NAME);
        if (team != null) {
            team.unregister();
        }
    }

    private void loadData() {
        if (!storageFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(storageFile);

        ConfigurationSection millSec = cfg.getConfigurationSection("mills");
        if (millSec != null) {
            for (String rawKey : millSec.getKeys(false)) {
                try {
                    BlockKey key = BlockKey.deserialize(rawKey);
                    if (key == null) continue;
                    boolean water = millSec.getBoolean(rawKey + ".water");
                    BlockFace face = BlockFace.valueOf(millSec.getString(rawKey + ".facing", "NORTH"));
                    mills.put(key, new MillNode(key, water, face));
                } catch (Exception ignored) {
                }
            }
        }

        ConfigurationSection brSec = cfg.getConfigurationSection("drawbridges");
        if (brSec != null) {
            for (String rawKey : brSec.getKeys(false)) {
                try {
                    BlockKey key = BlockKey.deserialize(rawKey);
                    if (key == null) continue;
                    BlockFace dir = BlockFace.valueOf(brSec.getString(rawKey + ".dir", "NORTH"));
                    DrawbridgeNode dn = new DrawbridgeNode(key, dir);
                    dn.extended = brSec.getBoolean(rawKey + ".extended");
                    dn.length = brSec.getInt(rawKey + ".length");
                    drawbridges.put(key, dn);
                } catch (Exception ignored) {
                }
            }
        }

        for (String rawPulley : cfg.getStringList("pulleys")) {
            try {
                BlockKey key = BlockKey.deserialize(rawPulley);
                if (key != null) pulleySet.put(key, key);
            } catch (Exception ignored) {
            }
        }

        ConfigurationSection stSec = cfg.getConfigurationSection("stashes");
        if (stSec != null) {
            for (String rawKey : stSec.getKeys(false)) {
                try {
                    BlockKey key = BlockKey.deserialize(rawKey);
                    if (key == null) continue;
                    SecretStashNode node = new SecretStashNode(key);
                    List<?> items = stSec.getList(rawKey + ".items");
                    if (items != null) {
                        for (int i = 0; i < Math.min(9, items.size()); i++) {
                            if (items.get(i) instanceof ItemStack stack && !stack.getType().isAir()) {
                                node.items[i] = stack;
                            }
                        }
                    }
                    stashes.put(key, node);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void saveData() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (MillNode m : mills.values()) {
            String p = "mills." + m.key.serialize();
            cfg.set(p + ".water", m.isWaterwheel);
            cfg.set(p + ".facing", m.facing.name());
        }
        for (DrawbridgeNode d : drawbridges.values()) {
            String p = "drawbridges." + d.key.serialize();
            cfg.set(p + ".dir", d.direction.name());
            cfg.set(p + ".extended", d.extended);
            cfg.set(p + ".length", d.length);
        }
        List<String> pulleysList = new ArrayList<>();
        for (BlockKey k : pulleySet.keySet()) {
            pulleysList.add(k.serialize());
        }
        cfg.set("pulleys", pulleysList);
        for (SecretStashNode node : stashes.values()) {
            cfg.set("stashes." + node.key.serialize() + ".items", new ArrayList<>(Arrays.asList(node.items)));
        }
        try {
            File parent = storageFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            cfg.save(storageFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("[Engineering] Failed to save engineering_data.yml: " + ex.getMessage());
        }
    }
}
