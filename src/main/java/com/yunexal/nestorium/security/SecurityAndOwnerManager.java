package com.yunexal.nestorium.security;

import com.yunexal.nestorium.NestoriumKeys;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.Crafter;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.GlowItemFrame;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.minecart.HopperMinecart;
import org.bukkit.entity.minecart.StorageMinecart;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.hanging.HangingBreakEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTakeLecternBookEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

public final class SecurityAndOwnerManager implements Listener, CommandExecutor, TabCompleter {

    public static final String ITEM_IRON_SHACKLES = "iron_shackles";
    public static final String ITEM_SHACKLE_KEY = "shackle_key";
    public static final String ITEM_CARRIER_PIGEON = "carrier_pigeon";
    public static final String ITEM_WAX_SCROLL = "wax_scroll";

    private static final double LOCAL_CHAT_RADIUS = 120.0;
    private static final double SHOUT_CHAT_RADIUS = 260.0;
    private static final long SHACKLE_DURATION_MS = 15L * 60L * 1000L;
    private static final long TELEPORT_INVENTORY_GUARD_MS = 850L;
    private static final long RACE_GUARD_WINDOW_MS = 120L;
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault());

    private static final BlockFace[] ADJACENT_FACES = {
            BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH,
            BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;

    private Connection sqliteConnection;
    private ExecutorService dbExecutor;
    private BukkitTask shackleTask;
    private BukkitTask cacheCleanupTask;

    private final Set<UUID> activeInspectors = ConcurrentHashMap.newKeySet();
    private final Set<UUID> chatSpyEnabled = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> playerPortalTeleportGuard = new ConcurrentHashMap<>();
    private final Map<UUID, Long> entityRaceGuard = new ConcurrentHashMap<>();
    private final Map<String, Long> blockRaceGuard = new ConcurrentHashMap<>();
    private final Map<String, Long> alertRateLimit = new ConcurrentHashMap<>();
    private final Map<UUID, ContainerSnapshot> openContainerSnapshots = new ConcurrentHashMap<>();

    private final AtomicLong blockedPistonDupes = new AtomicLong(0);
    private final AtomicLong blockedPortalDupes = new AtomicLong(0);
    private final AtomicLong blockedInventoryDupes = new AtomicLong(0);
    private final AtomicLong blockedRaceDupes = new AtomicLong(0);

    private record ContainerSnapshot(String world, int x, int y, int z, Map<String, Integer> counts) {}

    public SecurityAndOwnerManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
    }

    public void start() {
        this.dbExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "Nestorium-Audit-SQLite");
            t.setDaemon(true);
            return t;
        });
        initDatabase();
        registerRecipes();

        this.shackleTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickShackledPrisoners, 10L, 10L);
        this.cacheCleanupTask = Bukkit.getScheduler().runTaskTimer(plugin, this::cleanupGuards, 600L, 600L);
    }

    public void shutdown() {
        if (shackleTask != null) {
            shackleTask.cancel();
            shackleTask = null;
        }
        if (cacheCleanupTask != null) {
            cacheCleanupTask.cancel();
            cacheCleanupTask = null;
        }
        if (dbExecutor != null) {
            dbExecutor.shutdown();
            try {
                dbExecutor.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        closeDatabase();
    }

    // =========================================================================
    // SQLITE AUDIT DATABASE INITIALIZATION & LOGGING
    // =========================================================================

    private void initDatabase() {
        try {
            if (!plugin.getDataFolder().exists()) {
                plugin.getDataFolder().mkdirs();
            }
            File dbFile = new File(plugin.getDataFolder(), "nestorium_audit.db");
            Class.forName("org.sqlite.JDBC");
            this.sqliteConnection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
            try (Statement st = sqliteConnection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL;");
                st.execute("PRAGMA synchronous=NORMAL;");
                st.execute("""
                        CREATE TABLE IF NOT EXISTS block_audit (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            world TEXT NOT NULL,
                            x INTEGER NOT NULL,
                            y INTEGER NOT NULL,
                            z INTEGER NOT NULL,
                            actor TEXT NOT NULL,
                            action TEXT NOT NULL,
                            material TEXT NOT NULL,
                            timestamp INTEGER NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_block_coords ON block_audit(world, x, y, z, timestamp DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS container_audit (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            world TEXT NOT NULL,
                            x INTEGER NOT NULL,
                            y INTEGER NOT NULL,
                            z INTEGER NOT NULL,
                            actor TEXT NOT NULL,
                            summary TEXT NOT NULL,
                            timestamp INTEGER NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_container_coords ON container_audit(world, x, y, z, timestamp DESC);");

                st.execute("""
                        CREATE TABLE IF NOT EXISTS exploit_logs (
                            id INTEGER PRIMARY KEY AUTOINCREMENT,
                            world TEXT NOT NULL,
                            x INTEGER NOT NULL,
                            y INTEGER NOT NULL,
                            z INTEGER NOT NULL,
                            actor TEXT NOT NULL,
                            exploit_type TEXT NOT NULL,
                            details TEXT NOT NULL,
                            timestamp INTEGER NOT NULL
                        );
                        """);
                st.execute("CREATE INDEX IF NOT EXISTS idx_exploit_time ON exploit_logs(timestamp DESC);");
            }
        } catch (Exception e) {
            plugin.getLogger().severe("Не вдалося ініціалізувати SQLite базу аудиту Nestorium: " + e.getMessage());
        }
    }

    private synchronized void closeDatabase() {
        if (sqliteConnection != null) {
            try {
                sqliteConnection.close();
            } catch (SQLException e) {
                plugin.getLogger().warning("Помилка закриття SQLite: " + e.getMessage());
            } finally {
                sqliteConnection = null;
            }
        }
    }

    private void logBlockAuditAsync(String world, int x, int y, int z, String actor, String action, String material) {
        if (dbExecutor == null || dbExecutor.isShutdown()) return;
        long now = System.currentTimeMillis();
        dbExecutor.submit(() -> {
            if (sqliteConnection == null) return;
            String sql = "INSERT INTO block_audit(world, x, y, z, actor, action, material, timestamp) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = sqliteConnection.prepareStatement(sql)) {
                ps.setString(1, world);
                ps.setInt(2, x);
                ps.setInt(3, y);
                ps.setInt(4, z);
                ps.setString(5, actor);
                ps.setString(6, action);
                ps.setString(7, material);
                ps.setLong(8, now);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Помилка запису block_audit: " + e.getMessage());
            }
        });
    }

    private void logContainerAuditAsync(String world, int x, int y, int z, String actor, String summary) {
        if (dbExecutor == null || dbExecutor.isShutdown()) return;
        long now = System.currentTimeMillis();
        dbExecutor.submit(() -> {
            if (sqliteConnection == null) return;
            String sql = "INSERT INTO container_audit(world, x, y, z, actor, summary, timestamp) VALUES (?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = sqliteConnection.prepareStatement(sql)) {
                ps.setString(1, world);
                ps.setInt(2, x);
                ps.setInt(3, y);
                ps.setInt(4, z);
                ps.setString(5, actor);
                ps.setString(6, summary);
                ps.setLong(7, now);
                ps.executeUpdate();
            } catch (SQLException e) {
                plugin.getLogger().warning("Помилка запису container_audit: " + e.getMessage());
            }
        });
    }

    private void logExploitAsync(Location loc, String actor, String exploitType, String details) {
        String world = loc.getWorld() != null ? loc.getWorld().getName() : "world";
        int x = loc.getBlockX();
        int y = loc.getBlockY();
        int z = loc.getBlockZ();
        long now = System.currentTimeMillis();

        String rateKey = exploitType + ":" + world + ":" + (x >> 4) + ":" + (z >> 4);
        Long lastAlert = alertRateLimit.get(rateKey);
        if (lastAlert == null || now - lastAlert > 4000L) {
            alertRateLimit.put(rateKey, now);
            Player owner = Bukkit.getPlayerExact(NestoriumKeys.OWNER_NAME);
            if (owner != null && owner.isOnline()) {
                owner.sendMessage(Component.text("[Щит Несторіуму] ", NamedTextColor.DARK_RED)
                        .append(Component.text("Заблоковано дюп/експлойт ", NamedTextColor.RED))
                        .append(Component.text("[" + exploitType + "] ", NamedTextColor.GOLD))
                        .append(Component.text("від " + actor + " на (" + x + ", " + y + ", " + z + "): " + details, NamedTextColor.GRAY)));
            }
            if (dbExecutor != null && !dbExecutor.isShutdown()) {
                dbExecutor.submit(() -> {
                    if (sqliteConnection == null) return;
                    String sql = "INSERT INTO exploit_logs(world, x, y, z, actor, exploit_type, details, timestamp) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
                    try (PreparedStatement ps = sqliteConnection.prepareStatement(sql)) {
                        ps.setString(1, world);
                        ps.setInt(2, x);
                        ps.setInt(3, y);
                        ps.setInt(4, z);
                        ps.setString(5, actor);
                        ps.setString(6, exploitType);
                        ps.setString(7, details);
                        ps.setLong(8, now);
                        ps.executeUpdate();
                    } catch (SQLException e) {
                        plugin.getLogger().warning("Помилка запису exploit_logs: " + e.getMessage());
                    }
                });
            }
        }
    }

    // =========================================================================
    // CUSTOM ITEMS & RECIPES
    // =========================================================================

    public ItemStack createIronShackles() {
        ItemStack item = new ItemStack(Material.CHAIN);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Важкі Залізні Кайдани", NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Ковані ланцюги з надійним замком.", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("ПКМ по гравцю:", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false),
                Component.text("• Заковує ціль, якщо вона здається (Shift)", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("  або поранена (< 4 сердець).", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("• Тримайте Повідець, щоб вести в'язня.", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ITEM_IRON_SHACKLES);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createShackleKey() {
        ItemStack item = new ItemStack(Material.TRIPWIRE_HOOK);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Кований Ключ від Кайданів", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Відмикає замки важких залізних кайданів.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("ПКМ по закутому в'язню, щоб звільнити.", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ITEM_SHACKLE_KEY);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createCarrierPigeon() {
        ItemStack item = new ItemStack(Material.FEATHER);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Поштовий Голуб", NamedTextColor.AQUA)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Навчений птах для доставки сургучних листів.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Використайте: /pigeon <гравець> <текст>", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ITEM_CARRIER_PIGEON);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createWaxScroll() {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Сувій з Сургучем", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Чистий пергамент та червоний віск для печатки.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Використайте: /pigeon <гравець> <текст>", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ITEM_WAX_SCROLL);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createSealedScrollLetter(String senderName, String recipientName, String message, String coordsText, boolean ownerSeal) {
        ItemStack item = new ItemStack(Material.PAPER);
        ItemMeta meta = item.getItemMeta();
        NamedTextColor titleColor = ownerSeal ? NamedTextColor.RED : NamedTextColor.GOLD;
        meta.displayName(Component.text(ownerSeal ? "📜 Указ з Печаткою Несторіуму" : "📜 Сургучний Лист", titleColor)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));

        List<Component> lore = new ArrayList<>();
        lore.add(Component.text("Відправник: ", NamedTextColor.GRAY)
                .append(Component.text(senderName, ownerSeal ? NamedTextColor.RED : NamedTextColor.WHITE))
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("Одержувач: ", NamedTextColor.GRAY)
                .append(Component.text(recipientName, NamedTextColor.YELLOW))
                .decoration(TextDecoration.ITALIC, false));
        lore.add(Component.text("Час: " + DATE_FORMATTER.format(Instant.now()), NamedTextColor.DARK_GRAY)
                .decoration(TextDecoration.ITALIC, false));
        if (coordsText != null && !coordsText.isBlank()) {
            lore.add(Component.text("Координати: " + coordsText, NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false));
        }
        lore.add(Component.empty());

        for (String line : wrapText(message, 36)) {
            lore.add(Component.text("«" + line + "»", NamedTextColor.WHITE)
                    .decoration(TextDecoration.ITALIC, false));
        }

        lore.add(Component.empty());
        if (ownerSeal) {
            lore.add(Component.text("⚜ Іменна Сургучна Печатка Нестора ⚜", NamedTextColor.RED)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            meta.getPersistentDataContainer().set(keys.masterStamp, PersistentDataType.STRING, NestoriumKeys.OWNER_NAME);
        } else {
            lore.add(Component.text("• Запечатано червоним сургучем •", NamedTextColor.DARK_RED)
                    .decoration(TextDecoration.ITALIC, false));
        }
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }

    private void registerRecipes() {
        NamespacedKey shacklesKey = new NamespacedKey(plugin, "recipe_iron_shackles");
        Bukkit.removeRecipe(shacklesKey);
        ShapedRecipe shacklesRecipe = new ShapedRecipe(shacklesKey, createIronShackles());
        shacklesRecipe.shape(" I ", "CHC", " I ");
        shacklesRecipe.setIngredient('I', Material.IRON_INGOT);
        shacklesRecipe.setIngredient('C', Material.CHAIN);
        shacklesRecipe.setIngredient('H', Material.TRIPWIRE_HOOK);
        Bukkit.addRecipe(shacklesRecipe);

        NamespacedKey keyRecipeKey = new NamespacedKey(plugin, "recipe_shackle_key");
        Bukkit.removeRecipe(keyRecipeKey);
        ShapelessRecipe keyRecipe = new ShapelessRecipe(keyRecipeKey, createShackleKey());
        keyRecipe.addIngredient(Material.TRIPWIRE_HOOK);
        keyRecipe.addIngredient(Material.IRON_INGOT);
        keyRecipe.addIngredient(Material.GOLD_NUGGET);
        Bukkit.addRecipe(keyRecipe);

        NamespacedKey scrollKey = new NamespacedKey(plugin, "recipe_wax_scroll");
        Bukkit.removeRecipe(scrollKey);
        ShapelessRecipe scrollRecipe = new ShapelessRecipe(scrollKey, createWaxScroll());
        scrollRecipe.addIngredient(Material.PAPER);
        scrollRecipe.addIngredient(Material.HONEYCOMB);
        scrollRecipe.addIngredient(Material.RED_DYE);
        Bukkit.addRecipe(scrollRecipe);
    }

    public String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    // =========================================================================
    // 1. HARDCORE VANILLA ANTI-DUPE SHIELD (ZERO DUPES ALLOWED)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (checkPistonBlocksForDupe(event.getBlock(), event.getBlocks(), event.getDirection(), false)) {
            event.setCancelled(true);
            blockedPistonDupes.incrementAndGet();
            logExploitAsync(event.getBlock().getLocation(), "Redstone/Piston", "PISTON_EXTEND_DUPE",
                    "Спроба зсуву рейок/килимів/ТНТ/коралів поршнем");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (checkPistonBlocksForDupe(event.getBlock(), event.getBlocks(), event.getDirection(), true)) {
            event.setCancelled(true);
            blockedPistonDupes.incrementAndGet();
            logExploitAsync(event.getBlock().getLocation(), "Redstone/Piston", "PISTON_RETRACT_DUPE",
                    "Спроба втягування рейок/килимів/ТНТ/коралів липким поршнем");
        }
    }

    private boolean checkPistonBlocksForDupe(Block piston, List<Block> movedBlocks, BlockFace direction, boolean retract) {
        boolean hasSlimeOrHoney = false;
        boolean hasCoral = false;
        boolean hasTnt = false;
        boolean hasDetectorOrRail = false;

        for (Block b : movedBlocks) {
            Material type = b.getType();
            if (type == Material.SLIME_BLOCK || type == Material.HONEY_BLOCK) {
                hasSlimeOrHoney = true;
            }
            if (Tag.RAILS.isTagged(type) || isCarpet(type)) {
                return true;
            }
            if (type == Material.DRAGON_EGG) {
                return true;
            }
            if (type == Material.TNT) {
                hasTnt = true;
            }
            if (isCoralMaterial(type)) {
                hasCoral = true;
            }
            Block above = b.getRelative(BlockFace.UP);
            Material aboveType = above.getType();
            if (Tag.RAILS.isTagged(aboveType) || isCarpet(aboveType) || aboveType == Material.DRAGON_EGG) {
                return true;
            }
            for (BlockFace face : ADJACENT_FACES) {
                Material adj = b.getRelative(face).getType();
                if (Tag.RAILS.isTagged(adj)) {
                    hasDetectorOrRail = true;
                }
                if (isCoralMaterial(adj)) {
                    hasCoral = true;
                }
                if (retract && (Tag.RAILS.isTagged(adj) || isCarpet(adj))) {
                    return true;
                }
            }
        }

        if (hasTnt && (hasSlimeOrHoney || hasCoral || hasDetectorOrRail)) {
            return true;
        }
        if (hasSlimeOrHoney && (hasCoral || hasDetectorOrRail)) {
            return true;
        }

        Block front = piston.getRelative(direction);
        if (Tag.RAILS.isTagged(front.getType()) || isCarpet(front.getType()) || front.getType() == Material.DRAGON_EGG) {
            return true;
        }
        return false;
    }

    private boolean isCarpet(Material mat) {
        return Tag.WOOL_CARPETS.isTagged(mat)
                || mat == Material.MOSS_CARPET
                || mat.name().endsWith("_CARPET");
    }

    private boolean isCoralMaterial(Material mat) {
        return Tag.CORALS.isTagged(mat)
                || Tag.WALL_CORALS.isTagged(mat)
                || Tag.CORAL_BLOCKS.isTagged(mat)
                || mat.name().contains("CORAL");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof FallingBlock) {
            event.setCancelled(true);
            blockedPortalDupes.incrementAndGet();
            logExploitAsync(entity.getLocation(), "FallingBlock", "GRAVITY_PORTAL_DUPE",
                    "Блокування падіння гравітаційного блоку (" + ((FallingBlock) entity).getBlockData().getMaterial() + ") у портал");
            return;
        }
        if (isContainerEntity(entity)) {
            if (forceCloseEntityInventoryViewers(entity) || !entity.getPassengers().isEmpty()) {
                event.setCancelled(true);
                blockedPortalDupes.incrementAndGet();
                logExploitAsync(entity.getLocation(), entity.getType().name(), "PORTAL_CONTAINER_DUPE",
                        "Спроба переміщення сутності зі скринею у портал під час взаємодії");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityPortalEnter(EntityPortalEnterEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof Player player) {
            playerPortalTeleportGuard.put(player.getUniqueId(), System.currentTimeMillis());
            return;
        }
        if (isContainerEntity(entity)) {
            forceCloseEntityInventoryViewers(entity);
        }
    }

    private boolean isContainerEntity(Entity entity) {
        if (entity instanceof ChestedHorse horse && horse.isCarryingChest()) return true;
        return entity instanceof ChestBoat
                || entity instanceof StorageMinecart
                || entity instanceof HopperMinecart
                || (entity instanceof Vehicle && entity instanceof InventoryHolder);
    }

    private boolean forceCloseEntityInventoryViewers(Entity entity) {
        boolean hadViewers = false;
        if (entity instanceof InventoryHolder holder) {
            Inventory inv = holder.getInventory();
            List<HumanEntity> viewers = new ArrayList<>(inv.getViewers());
            if (!viewers.isEmpty()) {
                hadViewers = true;
                for (HumanEntity viewer : viewers) {
                    viewer.closeInventory();
                }
            }
        }
        return hadViewers;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerTeleportGuard(PlayerTeleportEvent event) {
        playerPortalTeleportGuard.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerPortalGuard(PlayerPortalEvent event) {
        playerPortalTeleportGuard.put(event.getPlayer().getUniqueId(), System.currentTimeMillis());
        event.getPlayer().closeInventory();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuitGuard(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        playerPortalTeleportGuard.put(player.getUniqueId(), System.currentTimeMillis());
        openContainerSnapshots.remove(player.getUniqueId());
        activeInspectors.remove(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeathGuard(PlayerDeathEvent event) {
        playerPortalTeleportGuard.put(event.getEntity().getUniqueId(), System.currentTimeMillis());
    }

    private boolean isPlayerInUnsafeInventoryState(Player player) {
        if (player.isDead() || player.getHealth() <= 0.0 || !player.isOnline()) {
            return true;
        }
        Long lastTransition = playerPortalTeleportGuard.get(player.getUniqueId());
        return lastTransition != null && (System.currentTimeMillis() - lastTransition) < TELEPORT_INVENTORY_GUARD_MS;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClickAntiDupe(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        if (isPlayerInUnsafeInventoryState(player)) {
            event.setCancelled(true);
            blockedInventoryDupes.incrementAndGet();
            logExploitAsync(player.getLocation(), player.getName(), "DEAD_OR_PORTAL_INV_CLICK",
                    "Клік в інвентарі під час смерті/телепортації");
            return;
        }

        // Prevent ShulkerBox / Bundle self-insertion or hotbar swap race while viewing a ShulkerBox
        if (event.getInventory().getType() == InventoryType.SHULKER_BOX) {
            ItemStack current = event.getCurrentItem();
            ItemStack cursor = event.getCursor();
            if (isShulkerOrBundle(current) || isShulkerOrBundle(cursor)) {
                event.setCancelled(true);
                blockedInventoryDupes.incrementAndGet();
                return;
            }
            if (event.getClick() == ClickType.NUMBER_KEY || event.getClick() == ClickType.SWAP_OFFHAND) {
                int button = event.getHotbarButton();
                ItemStack swapped = button >= 0 ? player.getInventory().getItem(button) : player.getInventory().getItemInOffHand();
                if (isShulkerOrBundle(swapped)) {
                    event.setCancelled(true);
                    blockedInventoryDupes.incrementAndGet();
                }
            }
        }
    }

    private boolean isShulkerOrBundle(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        Material type = item.getType();
        return Tag.SHULKER_BOXES.isTagged(type) || type.name().endsWith("BUNDLE");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDropAntiDupe(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (isPlayerInUnsafeInventoryState(player)) {
            event.setCancelled(true);
            blockedInventoryDupes.incrementAndGet();
            logExploitAsync(player.getLocation(), player.getName(), "UNSAFE_ITEM_DROP",
                    "Спроба викинути предмет під час смерті або телепортації");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerSwapHandsAntiDupe(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (isPlayerInUnsafeInventoryState(player)) {
            event.setCancelled(true);
            blockedInventoryDupes.incrementAndGet();
        }
    }

    // Item Frame / Glow Item Frame / Armor Stand / Lectern / Crafter Race-Condition Guards
    private boolean checkAndMarkEntityRace(Entity entity) {
        long now = System.currentTimeMillis();
        Long last = entityRaceGuard.put(entity.getUniqueId(), now);
        return last != null && (now - last) < RACE_GUARD_WINDOW_MS;
    }

    private boolean checkAndMarkBlockRace(Block block) {
        long now = System.currentTimeMillis();
        String key = block.getWorld().getName() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ();
        Long last = blockRaceGuard.put(key, now);
        return last != null && (now - last) < RACE_GUARD_WINDOW_MS;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
        if (isPlayerInUnsafeInventoryState(event.getPlayer()) || checkAndMarkEntityRace(event.getRightClicked())) {
            event.setCancelled(true);
            blockedRaceDupes.incrementAndGet();
            logExploitAsync(event.getRightClicked().getLocation(), event.getPlayer().getName(),
                    "ARMOR_STAND_RACE", "Одночасна взаємодія/руйнування стійки для броні в один тік");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityDamageRaceGuard(EntityDamageEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof ItemFrame || entity instanceof GlowItemFrame || entity instanceof ArmorStand) {
            if (checkAndMarkEntityRace(entity)) {
                event.setCancelled(true);
                blockedRaceDupes.incrementAndGet();
                String actor = (event instanceof EntityDamageByEntityEvent byEntity)
                        ? byEntity.getDamager().getName() : event.getCause().name();
                logExploitAsync(entity.getLocation(), actor, "FRAME_STAND_DAMAGE_RACE",
                        "Спроба вибити предмет із рамки/стійки одночасно з іншою дією");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHangingBreakRaceGuard(HangingBreakEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof ItemFrame || entity instanceof GlowItemFrame) {
            if (checkAndMarkEntityRace(entity)) {
                event.setCancelled(true);
                blockedRaceDupes.incrementAndGet();
                logExploitAsync(entity.getLocation(), "HangingBreak", "ITEM_FRAME_BREAK_RACE",
                        "Спроба зламати рамку в один тік зі взяттям предмета");
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLecternTakeBookRace(PlayerTakeLecternBookEvent event) {
        if (checkAndMarkBlockRace(event.getLectern().getBlock())) {
            event.setCancelled(true);
            blockedRaceDupes.incrementAndGet();
            logExploitAsync(event.getLectern().getLocation(), event.getPlayer().getName(),
                    "LECTERN_BOOK_RACE", "Одночасне взяття книги з кафедри під час її ламання");
        }
    }

    // =========================================================================
    // 2. SQLITE BLOCK & CONTAINER AUDIT + /inspect MODE + SHACKLE RESTRICTIONS
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();

        // Inspector mode intercepts clicks on blocks
        if (activeInspectors.contains(player.getUniqueId()) && event.getClickedBlock() != null) {
            if (event.getHand() == EquipmentSlot.OFF_HAND) {
                event.setCancelled(true);
                return;
            }
            if (event.getAction() == Action.LEFT_CLICK_BLOCK || event.getAction() == Action.RIGHT_CLICK_BLOCK) {
                event.setCancelled(true);
                queryAndDisplayBlockInspection(player, event.getClickedBlock().getLocation());
                return;
            }
        }

        // Shackle checks: block ender pearls & chorus fruit while shackled
        if (isShackled(player)) {
            ItemStack item = event.getItem();
            if (item != null && (item.getType() == Material.ENDER_PEARL
                    || item.getType() == Material.CHORUS_FRUIT
                    || item.getType() == Material.WIND_CHARGE)) {
                event.setCancelled(true);
                player.sendActionBar(Component.text("⛓ Ви закуті в кайдани і не можете використати це!", NamedTextColor.RED));
                return;
            }
        }

        // Lectern race guard when interacting
        if (event.getClickedBlock() != null && event.getClickedBlock().getType() == Material.LECTERN) {
            blockRaceGuard.put(
                    event.getClickedBlock().getWorld().getName() + ":"
                            + event.getClickedBlock().getX() + ":"
                            + event.getClickedBlock().getY() + ":"
                            + event.getClickedBlock().getZ(),
                    System.currentTimeMillis()
            );
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlock();

        if (activeInspectors.contains(player.getUniqueId())) {
            event.setCancelled(true);
            queryAndDisplayBlockInspection(player, block.getLocation());
            return;
        }

        if (isShackled(player)) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("⛓ Ваші руки скуті залізними кайданами!", NamedTextColor.RED));
            return;
        }

        if (block.getType() == Material.LECTERN && checkAndMarkBlockRace(block)) {
            event.setCancelled(true);
            blockedRaceDupes.incrementAndGet();
            logExploitAsync(block.getLocation(), player.getName(), "LECTERN_BREAK_RACE",
                    "Ламання кафедри в один тік із взяттям книги");
            return;
        }

        BlockState state = block.getState();
        if (state instanceof Crafter || state instanceof Container) {
            if (state instanceof InventoryHolder holder) {
                for (HumanEntity viewer : new ArrayList<>(holder.getInventory().getViewers())) {
                    viewer.closeInventory();
                }
            }
        }

        logBlockAuditAsync(block.getWorld().getName(), block.getX(), block.getY(), block.getZ(),
                player.getName(), "ЗЛАМАВ", block.getType().name());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (isShackled(player)) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("⛓ Ваші руки скуті залізними кайданами!", NamedTextColor.RED));
            return;
        }

        Block block = event.getBlockPlaced();
        logBlockAuditAsync(block.getWorld().getName(), block.getX(), block.getY(), block.getZ(),
                player.getName(), "ПОСТАВИВ", block.getType().name());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplodeAudit(EntityExplodeEvent event) {
        String actor = "Вибух:" + event.getEntityType().name();
        for (Block b : event.blockList()) {
            if (!b.getType().isAir()) {
                logBlockAuditAsync(b.getWorld().getName(), b.getX(), b.getY(), b.getZ(),
                        actor, "ВИБУХ", b.getType().name());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplodeAudit(BlockExplodeEvent event) {
        for (Block b : event.blockList()) {
            if (!b.getType().isAir()) {
                logBlockAuditAsync(b.getWorld().getName(), b.getX(), b.getY(), b.getZ(),
                        "ВибухБлоку", "ВИБУХ", b.getType().name());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryOpenAuditAndShackle(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;

        if (isShackled(player) && event.getInventory().getType() != InventoryType.PLAYER) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("⛓ В'язень у кайданах не може відкривати скрині!", NamedTextColor.RED));
            return;
        }

        Location loc = event.getInventory().getLocation();
        if (loc != null && loc.getWorld() != null && isAuditableContainer(event.getInventory().getType())) {
            openContainerSnapshots.put(
                    player.getUniqueId(),
                    new ContainerSnapshot(
                            loc.getWorld().getName(),
                            loc.getBlockX(),
                            loc.getBlockY(),
                            loc.getBlockZ(),
                            snapshotInventoryCounts(event.getInventory())
                    )
            );
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryCloseAudit(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        ContainerSnapshot before = openContainerSnapshots.remove(player.getUniqueId());
        if (before == null) return;

        Map<String, Integer> after = snapshotInventoryCounts(event.getInventory());
        Set<String> allMaterials = new HashSet<>(before.counts().keySet());
        allMaterials.addAll(after.keySet());

        List<String> diffs = new ArrayList<>();
        for (String mat : allMaterials) {
            int prev = before.counts().getOrDefault(mat, 0);
            int curr = after.getOrDefault(mat, 0);
            int delta = curr - prev;
            if (delta > 0) {
                diffs.add("+" + delta + " " + mat);
            } else if (delta < 0) {
                diffs.add(delta + " " + mat);
            }
        }

        if (!diffs.isEmpty()) {
            String summary = String.join(", ", diffs);
            if (summary.length() > 220) {
                summary = summary.substring(0, 217) + "...";
            }
            logContainerAuditAsync(before.world(), before.x(), before.y(), before.z(), player.getName(), summary);
        }
    }

    private boolean isAuditableContainer(InventoryType type) {
        return type == InventoryType.CHEST
                || type == InventoryType.BARREL
                || type == InventoryType.SHULKER_BOX
                || type == InventoryType.HOPPER
                || type == InventoryType.DISPENSER
                || type == InventoryType.DROPPER
                || type == InventoryType.CRAFTER;
    }

    private Map<String, Integer> snapshotInventoryCounts(Inventory inventory) {
        Map<String, Integer> map = new HashMap<>();
        for (ItemStack item : inventory.getStorageContents()) {
            if (item == null || item.getType().isAir()) continue;
            map.merge(item.getType().name(), item.getAmount(), Integer::sum);
        }
        return map;
    }

    private void queryAndDisplayBlockInspection(Player player, Location loc) {
        String world = loc.getWorld().getName();
        int x = loc.getBlockX();
        int y = loc.getBlockY();
        int z = loc.getBlockZ();

        dbExecutor.submit(() -> {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.text("━━━ [Аудит Несторіуму: (" + x + ", " + y + ", " + z + ")] ━━━", NamedTextColor.GOLD));
            long now = System.currentTimeMillis();

            try {
                if (sqliteConnection != null) {
                    String cSql = "SELECT actor, summary, timestamp FROM container_audit WHERE world=? AND x=? AND y=? AND z=? ORDER BY timestamp DESC LIMIT 10";
                    try (PreparedStatement ps = sqliteConnection.prepareStatement(cSql)) {
                        ps.setString(1, world);
                        ps.setInt(2, x);
                        ps.setInt(3, y);
                        ps.setInt(4, z);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                String actor = rs.getString("actor");
                                String summary = rs.getString("summary");
                                long ts = rs.getLong("timestamp");
                                lines.add(Component.text(" • [Скриня] ", NamedTextColor.AQUA)
                                        .append(Component.text(actor + ": ", NamedTextColor.YELLOW))
                                        .append(Component.text(summary + " ", NamedTextColor.WHITE))
                                        .append(Component.text("(" + formatRelativeTime(now - ts) + ")", NamedTextColor.GRAY)));
                            }
                        }
                    }

                    String bSql = "SELECT actor, action, material, timestamp FROM block_audit WHERE world=? AND x=? AND y=? AND z=? ORDER BY timestamp DESC LIMIT 10";
                    try (PreparedStatement ps = sqliteConnection.prepareStatement(bSql)) {
                        ps.setString(1, world);
                        ps.setInt(2, x);
                        ps.setInt(3, y);
                        ps.setInt(4, z);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                String actor = rs.getString("actor");
                                String action = rs.getString("action");
                                String mat = rs.getString("material");
                                long ts = rs.getLong("timestamp");
                                NamedTextColor actionColor = "ПОСТАВИВ".equals(action) ? NamedTextColor.GREEN : NamedTextColor.RED;
                                lines.add(Component.text(" • [Блок] ", NamedTextColor.GRAY)
                                        .append(Component.text(actor + " ", NamedTextColor.YELLOW))
                                        .append(Component.text(action + " ", actionColor))
                                        .append(Component.text(mat + " ", NamedTextColor.WHITE))
                                        .append(Component.text("(" + formatRelativeTime(now - ts) + ")", NamedTextColor.DARK_GRAY)));
                            }
                        }
                    }
                }
            } catch (SQLException e) {
                lines.add(Component.text("Помилка читання SQLite: " + e.getMessage(), NamedTextColor.RED));
            }

            if (lines.size() == 1) {
                lines.add(Component.text(" Записів для цієї точки ще немає.", NamedTextColor.GRAY));
            }

            Bukkit.getScheduler().runTask(plugin, () -> {
                for (Component c : lines) {
                    player.sendMessage(c);
                }
            });
        });
    }

    private void queryAndDisplayRadiusInspection(Player player, int radius) {
        Location loc = player.getLocation();
        String world = loc.getWorld().getName();
        int cx = loc.getBlockX();
        int cy = loc.getBlockY();
        int cz = loc.getBlockZ();

        dbExecutor.submit(() -> {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.text("━━━ [Аудит Радіусу " + radius + "м навколо (" + cx + ", " + cy + ", " + cz + ")] ━━━", NamedTextColor.GOLD));
            long now = System.currentTimeMillis();

            try {
                if (sqliteConnection != null) {
                    String cSql = """
                            SELECT x, y, z, actor, summary, timestamp FROM container_audit
                            WHERE world=? AND x BETWEEN ? AND ? AND y BETWEEN ? AND ? AND z BETWEEN ? AND ?
                            ORDER BY timestamp DESC LIMIT 10
                            """;
                    try (PreparedStatement ps = sqliteConnection.prepareStatement(cSql)) {
                        ps.setString(1, world);
                        ps.setInt(2, cx - radius);
                        ps.setInt(3, cx + radius);
                        ps.setInt(4, cy - radius);
                        ps.setInt(5, cy + radius);
                        ps.setInt(6, cz - radius);
                        ps.setInt(7, cz + radius);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                int x = rs.getInt("x");
                                int y = rs.getInt("y");
                                int z = rs.getInt("z");
                                String actor = rs.getString("actor");
                                String summary = rs.getString("summary");
                                long ts = rs.getLong("timestamp");
                                lines.add(Component.text(" • [Скриня " + x + "," + y + "," + z + "] ", NamedTextColor.AQUA)
                                        .append(Component.text(actor + ": ", NamedTextColor.YELLOW))
                                        .append(Component.text(summary + " ", NamedTextColor.WHITE))
                                        .append(Component.text("(" + formatRelativeTime(now - ts) + ")", NamedTextColor.GRAY)));
                            }
                        }
                    }

                    String bSql = """
                            SELECT x, y, z, actor, action, material, timestamp FROM block_audit
                            WHERE world=? AND x BETWEEN ? AND ? AND y BETWEEN ? AND ? AND z BETWEEN ? AND ?
                            ORDER BY timestamp DESC LIMIT 10
                            """;
                    try (PreparedStatement ps = sqliteConnection.prepareStatement(bSql)) {
                        ps.setString(1, world);
                        ps.setInt(2, cx - radius);
                        ps.setInt(3, cx + radius);
                        ps.setInt(4, cy - radius);
                        ps.setInt(5, cy + radius);
                        ps.setInt(6, cz - radius);
                        ps.setInt(7, cz + radius);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                int x = rs.getInt("x");
                                int y = rs.getInt("y");
                                int z = rs.getInt("z");
                                String actor = rs.getString("actor");
                                String action = rs.getString("action");
                                String mat = rs.getString("material");
                                long ts = rs.getLong("timestamp");
                                NamedTextColor actionColor = "ПОСТАВИВ".equals(action) ? NamedTextColor.GREEN : NamedTextColor.RED;
                                lines.add(Component.text(" • [" + x + "," + y + "," + z + "] ", NamedTextColor.GRAY)
                                        .append(Component.text(actor + " ", NamedTextColor.YELLOW))
                                        .append(Component.text(action + " " + mat + " ", actionColor))
                                        .append(Component.text("(" + formatRelativeTime(now - ts) + ")", NamedTextColor.DARK_GRAY)));
                            }
                        }
                    }
                }
            } catch (SQLException e) {
                lines.add(Component.text("Помилка SQLite: " + e.getMessage(), NamedTextColor.RED));
            }

            if (lines.size() == 1) {
                lines.add(Component.text(" Активності в радіусі " + radius + " блоків не знайдено.", NamedTextColor.GRAY));
            }

            Bukkit.getScheduler().runTask(plugin, () -> {
                for (Component c : lines) {
                    player.sendMessage(c);
                }
            });
        });
    }

    private String formatRelativeTime(long diffMs) {
        long seconds = Math.max(1L, diffMs / 1000L);
        if (seconds < 60) return seconds + " с тому";
        long minutes = seconds / 60;
        if (minutes < 60) return minutes + " хв тому";
        long hours = minutes / 60;
        if (hours < 24) return hours + " год тому";
        long days = hours / 24;
        return days + " дн тому";
    }

    // =========================================================================
    // 3. OWNER WORLD CONTROLS (`Nestor_Churin` — "Бо то мій світ")
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onOwnerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (NestoriumKeys.isOwner(player)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!player.isOnline()) return;
                try {
                    player.setViewDistance(24);
                    player.setSendViewDistance(24);
                    player.setSimulationDistance(14);
                } catch (Exception ignored) {
                }
                player.sendMessage(Component.text(
                        "[Nestorium] Ласкаво просимо у власний світ. Твоя промальовка: 24 чанки, симуляція: 14 чанків",
                        NamedTextColor.GOLD
                ));
            }, 10L);
        }
    }

    // =========================================================================
    // 4. REALISTIC LOCAL CHAT & CARRIER PIGEON / WAX SCROLLS
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAsyncChat(AsyncChatEvent event) {
        Player sender = event.getPlayer();
        String rawMessage = PlainTextComponentSerializer.plainText().serialize(event.message()).trim();
        if (rawMessage.isEmpty()) return;

        event.setCancelled(true);
        Bukkit.getScheduler().runTask(plugin, () -> handleRealisticChatSync(sender, rawMessage));
    }

    private void handleRealisticChatSync(Player sender, String rawMessage) {
        if (!sender.isOnline()) return;

        // Owner World-Wide Voice (!! prefix)
        if (rawMessage.startsWith("!!") && NestoriumKeys.isOwner(sender)) {
            String content = rawMessage.substring(2).trim();
            if (content.isEmpty()) return;
            Component broadcast = Component.text("[Голос Несторіуму] ", NamedTextColor.RED, TextDecoration.BOLD)
                    .append(Component.text(sender.getName() + ": ", NamedTextColor.GOLD)
                            .decoration(TextDecoration.BOLD, false))
                    .append(Component.text(content, NamedTextColor.WHITE)
                            .decoration(TextDecoration.BOLD, false));
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.sendMessage(broadcast);
                online.playSound(online.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.6f, 0.8f);
            }
            plugin.getLogger().info("[Голос Несторіуму] " + sender.getName() + ": " + content);
            return;
        }

        // Whisper (. or ? prefix, 8m), Local (default), Shout (! prefix, up to 260 blocks)
        boolean isShout = rawMessage.startsWith("!") && rawMessage.length() > 1;
        boolean isWhisper = !isShout && (rawMessage.startsWith(".") || rawMessage.startsWith("?")) && rawMessage.length() > 1;
        String content = (isShout || isWhisper) ? rawMessage.substring(1).trim() : rawMessage;
        if (content.isEmpty()) return;

        if (isShout && !NestoriumKeys.isOwner(sender)) {
            if (sender.getFoodLevel() < 2) {
                sender.sendMessage(Component.text("Ви надто виснажені, щоб кричати! З'їжте щось.", NamedTextColor.RED));
                return;
            }
            sender.setFoodLevel(Math.max(0, sender.getFoodLevel() - 1));
        }

        double maxRadius = isShout ? SHOUT_CHAT_RADIUS : (isWhisper ? 8.0 : LOCAL_CHAT_RADIUS);
        double maxRadiusSq = maxRadius * maxRadius;
        Location senderLoc = sender.getLocation();
        World senderWorld = sender.getWorld();

        Component prefix = isShout
                ? Component.text("[Крик] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                : (isWhisper
                        ? Component.text("[Шепіт] ", NamedTextColor.DARK_GRAY, TextDecoration.ITALIC)
                        : Component.text("[Локально] ", NamedTextColor.GRAY));
        NamedTextColor nameColor = NestoriumKeys.isOwner(sender) ? NamedTextColor.RED : NamedTextColor.YELLOW;
        NamedTextColor textColor = isShout ? NamedTextColor.WHITE : NamedTextColor.GRAY;

        Component formatted = prefix
                .append(Component.text(sender.getName() + ": ", nameColor).decoration(TextDecoration.BOLD, false))
                .append(Component.text(content, textColor).decoration(TextDecoration.BOLD, false));

        int heardCount = 0;
        for (Player recipient : Bukkit.getOnlinePlayers()) {
            if (recipient.equals(sender)) {
                recipient.sendMessage(formatted);
                continue;
            }
            boolean sameWorld = recipient.getWorld().equals(senderWorld);
            double distSq = sameWorld ? recipient.getLocation().distanceSquared(senderLoc) : Double.MAX_VALUE;
            if (sameWorld && distSq <= maxRadiusSq) {
                recipient.sendMessage(formatted);
                heardCount++;
            } else if (chatSpyEnabled.contains(recipient.getUniqueId()) && (NestoriumKeys.isOwner(recipient) || recipient.isOp())) {
                int dist = sameWorld ? (int) Math.sqrt(distSq) : -1;
                String distLabel = dist >= 0 ? dist + "м" : senderWorld.getName();
                recipient.sendMessage(Component.text("[Шпигун • " + distLabel + "] ", NamedTextColor.DARK_GRAY)
                        .append(formatted));
            }
        }

        if (heardCount == 0) {
            sender.sendActionBar(Component.text(
                    "Навколо немає нікого, хто міг би вас почути... Використайте /pigeon для голубиної пошти.",
                    NamedTextColor.DARK_GRAY
            ));
        }
        plugin.getLogger().info((isShout ? "[Крик] " : "[Локально] ") + sender.getName() + ": " + content);
    }

    private void handleCarrierPigeonCommand(Player sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Component.text("Використання: /pigeon <гравець> <текст повідомлення> (додайте #gps щоб вказати свої координати)", NamedTextColor.YELLOW));
            return;
        }
        if (isShackled(sender)) {
            sender.sendMessage(Component.text("⛓ Ви закуті в кайдани і не можете відправляти голубів!", NamedTextColor.RED));
            return;
        }

        Player target = Bukkit.getPlayer(args[0]);
        if (target == null || !target.isOnline()) {
            sender.sendMessage(Component.text("Гравця не знайдено або він не в мережі.", NamedTextColor.RED));
            return;
        }

        boolean isOwner = NestoriumKeys.isOwner(sender);
        if (!isOwner && !consumePigeonOrScrollSupply(sender)) {
            sender.sendMessage(Component.text(
                    "Для відправки листа потрібен «Поштовий Голуб», «Сувій з Сургучем» або Папір у інвентарі!",
                    NamedTextColor.RED
            ));
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
            if (i > 1) sb.append(' ');
            sb.append(args[i]);
        }
        String rawMsg = sb.toString();
        boolean includeCoords = rawMsg.contains("#gps") || rawMsg.contains("[coords]");
        String cleanMsg = rawMsg.replace("#gps", "").replace("[coords]", "").trim();
        if (cleanMsg.isEmpty()) {
            cleanMsg = "Таємне послання без слів.";
        }

        Location sLoc = sender.getLocation();
        String coordsText = includeCoords
                ? sLoc.getBlockX() + ", " + sLoc.getBlockY() + ", " + sLoc.getBlockZ() + " (" + sLoc.getWorld().getName() + ")"
                : null;

        double distance = sender.getWorld().equals(target.getWorld())
                ? sLoc.distance(target.getLocation())
                : 600.0;
        int flightSeconds = Math.max(3, Math.min(45, (int) Math.round(distance / 30.0)));

        // Visual & sound flutter on departure
        sLoc.getWorld().playSound(sLoc, Sound.ENTITY_PARROT_FLY, 1.2f, 1.1f);
        sLoc.getWorld().playSound(sLoc, Sound.ITEM_BOOK_PAGE_TURN, 1.0f, 1.0f);
        sLoc.getWorld().spawnParticle(Particle.CLOUD, sLoc.clone().add(0, 1.5, 0), 18, 0.35, 0.35, 0.35, 0.04);

        sender.sendMessage(Component.text("🕊 Поштовий голуб злетів у небо до ", NamedTextColor.AQUA)
                .append(Component.text(target.getName(), NamedTextColor.YELLOW))
                .append(Component.text("! Орієнтовний час польоту: ~" + flightSeconds + " с.", NamedTextColor.GRAY)));

        final String finalMsg = cleanMsg;
        final String senderName = sender.getName();
        final UUID targetUuid = target.getUniqueId();

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player recipient = Bukkit.getPlayer(targetUuid);
            if (recipient == null || !recipient.isOnline()) return;

            Location rLoc = recipient.getLocation();
            rLoc.getWorld().playSound(rLoc, Sound.ENTITY_PARROT_FLY, 1.3f, 1.0f);
            rLoc.getWorld().playSound(rLoc, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.4f);
            rLoc.getWorld().spawnParticle(Particle.CLOUD, rLoc.clone().add(0, 1.6, 0), 22, 0.4, 0.4, 0.4, 0.05);

            ItemStack letter = createSealedScrollLetter(senderName, recipient.getName(), finalMsg, coordsText, isOwner);
            Map<Integer, ItemStack> leftovers = recipient.getInventory().addItem(letter);
            if (!leftovers.isEmpty()) {
                for (ItemStack drop : leftovers.values()) {
                    rLoc.getWorld().dropItemNaturally(rLoc, drop);
                }
            }

            if (isOwner) {
                recipient.sendMessage(Component.text("🦅 Прибув Королівський Голуб із Сургучним Указом від ", NamedTextColor.RED)
                        .append(Component.text(senderName, NamedTextColor.GOLD, TextDecoration.BOLD))
                        .append(Component.text("!", NamedTextColor.RED)));
            } else {
                recipient.sendMessage(Component.text("🕊 До вас прилетів поштовий голуб із сургучним листом від ", NamedTextColor.AQUA)
                        .append(Component.text(senderName, NamedTextColor.YELLOW))
                        .append(Component.text("!", NamedTextColor.AQUA)));
            }
        }, flightSeconds * 20L);
    }

    private boolean consumePigeonOrScrollSupply(Player player) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType().isAir()) continue;
            String id = getCustomItemId(item);
            if (ITEM_CARRIER_PIGEON.equals(id)) {
                // Carrier pigeon is reusable if player also has paper, or consumes 1 wax scroll/paper
                return consumePaperOrScrollOnly(player, i);
            }
            if (ITEM_WAX_SCROLL.equals(id)) {
                item.setAmount(item.getAmount() - 1);
                return true;
            }
        }
        // Fallback: consume 1 regular PAPER
        for (ItemStack item : contents) {
            if (item != null && item.getType() == Material.PAPER) {
                item.setAmount(item.getAmount() - 1);
                return true;
            }
        }
        return false;
    }

    private boolean consumePaperOrScrollOnly(Player player, int pigeonSlot) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (item == null || item.getType().isAir()) continue;
            if (item.getType() == Material.PAPER) {
                item.setAmount(item.getAmount() - 1);
                return true;
            }
        }
        // If no paper, consume the pigeon item itself
        ItemStack pigeon = player.getInventory().getItem(pigeonSlot);
        if (pigeon != null) {
            pigeon.setAmount(pigeon.getAmount() - 1);
            return true;
        }
        return false;
    }

    // =========================================================================
    // 5. MEDIEVAL JUSTICE: IRON SHACKLES & PRISONER LEAD (`Залізні Кайдани`)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        Entity rightClicked = event.getRightClicked();

        if (isPlayerInUnsafeInventoryState(player)) {
            event.setCancelled(true);
            blockedInventoryDupes.incrementAndGet();
            return;
        }

        // ItemFrame / GlowItemFrame / ArmorStand same-tick race guard
        if (rightClicked instanceof ItemFrame || rightClicked instanceof GlowItemFrame || rightClicked instanceof ArmorStand) {
            if (checkAndMarkEntityRace(rightClicked)) {
                event.setCancelled(true);
                blockedRaceDupes.incrementAndGet();
                logExploitAsync(rightClicked.getLocation(), player.getName(), "ENTITY_INTERACT_RACE",
                        "Взаємодія з рамкою/стійкою в один тік із її пошкодженням");
                return;
            }
        }

        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!(rightClicked instanceof Player target)) return;

        ItemStack hand = player.getInventory().getItemInMainHand();
        String itemId = getCustomItemId(hand);

        if (ITEM_IRON_SHACKLES.equals(itemId)) {
            event.setCancelled(true);
            attemptShackleTarget(player, target, hand);
        } else if (ITEM_SHACKLE_KEY.equals(itemId)) {
            event.setCancelled(true);
            attemptUnlockTarget(player, target);
        }
    }

    private void attemptShackleTarget(Player captor, Player target, ItemStack shacklesItem) {
        if (NestoriumKeys.isOwner(target)) {
            captor.sendMessage(Component.text("⚜ Ви не можете закувати Володаря Несторіуму!", NamedTextColor.RED));
            return;
        }
        if (isShackled(target)) {
            captor.sendMessage(Component.text("Цей гравець вже закутий у залізні кайдани.", NamedTextColor.YELLOW));
            return;
        }

        boolean isOwner = NestoriumKeys.isOwner(captor);
        boolean surrendering = target.isSneaking();
        boolean wounded = target.getHealth() <= 8.0;

        if (!isOwner && !surrendering && !wounded) {
            captor.sendMessage(Component.text(
                    "Ціль чинить опір! Щоб закувати гравця, він має здатися (Shift) або мати менше 4 сердець (≤ 8 HP).",
                    NamedTextColor.RED
            ));
            return;
        }

        long until = System.currentTimeMillis() + SHACKLE_DURATION_MS;
        PersistentDataContainer pdc = target.getPersistentDataContainer();
        pdc.set(keys.shackledBy, PersistentDataType.STRING, captor.getUniqueId().toString());
        pdc.set(keys.shackledUntil, PersistentDataType.LONG, until);

        shacklesItem.setAmount(shacklesItem.getAmount() - 1);

        target.getWorld().playSound(target.getLocation(), Sound.BLOCK_CHAIN_PLACE, 1.3f, 0.7f);
        target.getWorld().playSound(target.getLocation(), Sound.BLOCK_IRON_DOOR_CLOSE, 0.9f, 0.6f);
        target.getWorld().spawnParticle(Particle.CRIT, target.getLocation().add(0, 1.0, 0), 15, 0.3, 0.3, 0.3, 0.05);

        captor.sendMessage(Component.text("⛓ Ви закували гравця ", NamedTextColor.GOLD)
                .append(Component.text(target.getName(), NamedTextColor.YELLOW))
                .append(Component.text(" у важкі залізні кайдани на 15 хвилин! Візьміть Повідець, щоб вести його за собою.", NamedTextColor.GRAY)));
        target.sendMessage(Component.text("⛓ Вас закував у залізні кайдани гравець ", NamedTextColor.RED)
                .append(Component.text(captor.getName(), NamedTextColor.GOLD))
                .append(Component.text("!", NamedTextColor.RED)));
    }

    private void attemptUnlockTarget(Player rescuer, Player target) {
        if (!isShackled(target)) {
            rescuer.sendMessage(Component.text("Цей гравець не закутий у кайдани.", NamedTextColor.GRAY));
            return;
        }
        releasePrisoner(target);
        rescuer.getInventory().addItem(createIronShackles());
        rescuer.sendMessage(Component.text("🔓 Ви відімкнули кайдани та звільнили ", NamedTextColor.GREEN)
                .append(Component.text(target.getName(), NamedTextColor.YELLOW))
                .append(Component.text(".", NamedTextColor.GREEN)));
        target.sendMessage(Component.text("🔓 Гравець " + rescuer.getName() + " зняв з вас залізні кайдани!", NamedTextColor.GREEN));
    }

    public boolean isShackled(Player player) {
        if (player == null) return false;
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        Long until = pdc.get(keys.shackledUntil, PersistentDataType.LONG);
        if (until == null) return false;
        if (System.currentTimeMillis() > until) {
            pdc.remove(keys.shackledUntil);
            pdc.remove(keys.shackledBy);
            return false;
        }
        return true;
    }

    public void releasePrisoner(Player prisoner) {
        PersistentDataContainer pdc = prisoner.getPersistentDataContainer();
        pdc.remove(keys.shackledUntil);
        pdc.remove(keys.shackledBy);
        prisoner.removePotionEffect(PotionEffectType.SLOWNESS);
        prisoner.removePotionEffect(PotionEffectType.MINING_FATIGUE);
        prisoner.getWorld().playSound(prisoner.getLocation(), Sound.BLOCK_IRON_TRAPDOOR_OPEN, 1.0f, 1.2f);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShackledAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player attacker && isShackled(attacker)) {
            event.setCancelled(true);
            attacker.sendActionBar(Component.text("⛓ Ви не можете битися у кайданах!", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShackledPearlTeleport(PlayerTeleportEvent event) {
        if ((event.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || event.getCause() == PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT)
                && isShackled(event.getPlayer())) {
            event.setCancelled(true);
            event.getPlayer().sendActionBar(Component.text("⛓ Кайдани не дають вам втекти телепортацією!", NamedTextColor.RED));
        }
    }

    private void tickShackledPrisoners() {
        long now = System.currentTimeMillis();
        for (Player prisoner : Bukkit.getOnlinePlayers()) {
            PersistentDataContainer pdc = prisoner.getPersistentDataContainer();
            Long until = pdc.get(keys.shackledUntil, PersistentDataType.LONG);
            if (until == null) continue;

            if (now >= until) {
                releasePrisoner(prisoner);
                prisoner.sendMessage(Component.text("🔓 Замок залізних кайданів ослаб і ви звільнилися!", NamedTextColor.GREEN));
                continue;
            }

            prisoner.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 35, 1, false, false, true));
            prisoner.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 35, 2, false, false, true));

            String captorUuidStr = pdc.get(keys.shackledBy, PersistentDataType.STRING);
            if (captorUuidStr == null) continue;

            try {
                Player captor = Bukkit.getPlayer(UUID.fromString(captorUuidStr));
                if (captor != null && captor.isOnline() && captor.getWorld().equals(prisoner.getWorld())) {
                    double dist = captor.getLocation().distance(prisoner.getLocation());
                    boolean holdingLead = captor.getInventory().getItemInMainHand().getType() == Material.LEAD
                            || captor.getInventory().getItemInOffHand().getType() == Material.LEAD;
                    double maxEscortDist = holdingLead ? 14.0 : 11.0;

                    if (dist > 3.2 && dist <= maxEscortDist) {
                        Vector pull = captor.getLocation().toVector().subtract(prisoner.getLocation().toVector()).normalize();
                        double strength = Math.min(0.65, (dist - 2.8) * (holdingLead ? 0.14 : 0.09));
                        Vector velocity = pull.multiply(strength);
                        velocity.setY(Math.max(prisoner.getVelocity().getY(), captor.getLocation().getY() > prisoner.getLocation().getY() + 0.6 ? 0.32 : 0.08));
                        prisoner.setVelocity(velocity);
                        prisoner.getWorld().playSound(prisoner.getLocation(), Sound.BLOCK_CHAIN_STEP, 0.45f, 0.9f);
                    }
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void cleanupGuards() {
        long cutoff = System.currentTimeMillis() - 10_000L;
        playerPortalTeleportGuard.entrySet().removeIf(e -> e.getValue() < cutoff);
        entityRaceGuard.entrySet().removeIf(e -> e.getValue() < cutoff);
        blockRaceGuard.entrySet().removeIf(e -> e.getValue() < cutoff);
        alertRateLimit.entrySet().removeIf(e -> e.getValue() < cutoff);
    }

    // =========================================================================
    // 6. COMMANDS & TAB COMPLETION (/nestorium, /inspect, /pigeon, /shackle)
    // =========================================================================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        return switch (cmd) {
            case "nestorium" -> handleNestoriumCommand(sender, args);
            case "inspect" -> handleInspectCommand(sender, args);
            case "pigeon" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage(Component.text("Тільки для гравців.", NamedTextColor.RED));
                    yield true;
                }
                handleCarrierPigeonCommand(p, args);
                yield true;
            }
            case "shackle" -> handleShackleCommand(sender, args);
            default -> false;
        };
    }

    private boolean hasOwnerOrAdminAccess(CommandSender sender) {
        if (sender instanceof Player player) {
            return NestoriumKeys.isOwner(player) || player.isOp();
        }
        return true;
    }

    private boolean handleNestoriumCommand(CommandSender sender, String[] args) {
        if (!hasOwnerOrAdminAccess(sender)) {
            sender.sendMessage(Component.text("⚜ Ця команда доступна лише Володарю Несторіуму (Nestor_Churin)!", NamedTextColor.RED));
            return true;
        }

        if (args.length == 0 || "status".equalsIgnoreCase(args[0])) {
            sendWorldAndShieldStatus(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "view" -> {
                if (args.length < 2) {
                    sender.sendMessage(Component.text("Використання: /nestorium view <4..32>", NamedTextColor.YELLOW));
                    return true;
                }
                int dist = parseClampedInt(args[1], 4, 32, 16);
                if (sender instanceof Player p) {
                    p.setViewDistance(dist);
                    p.setSendViewDistance(dist);
                    p.getWorld().setViewDistance(dist);
                    p.getWorld().setSendViewDistance(dist);
                } else {
                    for (World w : Bukkit.getWorlds()) {
                        w.setViewDistance(dist);
                        w.setSendViewDistance(dist);
                    }
                }
                sender.sendMessage(Component.text("[Nestorium] Дистанцію промальовки встановлено на " + dist + " чанків.", NamedTextColor.GREEN));
            }
            case "sim" -> {
                if (args.length < 2) {
                    sender.sendMessage(Component.text("Використання: /nestorium sim <4..24>", NamedTextColor.YELLOW));
                    return true;
                }
                int sim = parseClampedInt(args[1], 4, 24, 10);
                if (sender instanceof Player p) {
                    p.setSimulationDistance(sim);
                    p.getWorld().setSimulationDistance(sim);
                } else {
                    for (World w : Bukkit.getWorlds()) {
                        w.setSimulationDistance(sim);
                    }
                }
                sender.sendMessage(Component.text("[Nestorium] Дистанцію симуляції встановлено на " + sim + " чанків.", NamedTextColor.GREEN));
            }
            case "playerdist" -> {
                if (args.length < 4) {
                    sender.sendMessage(Component.text("Використання: /nestorium playerdist <гравець> <view 4..32> <sim 4..24>", NamedTextColor.YELLOW));
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    sender.sendMessage(Component.text("Гравця не знайдено.", NamedTextColor.RED));
                    return true;
                }
                int view = parseClampedInt(args[2], 4, 32, 12);
                int sim = parseClampedInt(args[3], 4, 24, 8);
                target.setViewDistance(view);
                target.setSendViewDistance(view);
                target.setSimulationDistance(sim);
                sender.sendMessage(Component.text(
                        "[Nestorium] Для " + target.getName() + " встановлено view=" + view + ", sim=" + sim + " чанків.",
                        NamedTextColor.GREEN
                ));
            }
            case "spy" -> {
                if (!(sender instanceof Player p)) return true;
                if (chatSpyEnabled.remove(p.getUniqueId())) {
                    p.sendMessage(Component.text("[Nestorium] Прослуховування далекого локального чату ВИМКНЕНО.", NamedTextColor.YELLOW));
                } else {
                    chatSpyEnabled.add(p.getUniqueId());
                    p.sendMessage(Component.text("[Nestorium] Прослуховування далекого локального чату УВІМКНЕНО.", NamedTextColor.GREEN));
                }
            }
            case "compass" -> {
                if (!(sender instanceof Player p)) return true;
                Location loc = p.getLocation();
                float yaw = ((loc.getYaw() % 360.0f) + 360.0f) % 360.0f;
                String cardinal;
                if (yaw >= 337.5 || yaw < 22.5) cardinal = "Південь (+Z)";
                else if (yaw < 67.5) cardinal = "Південний Захід";
                else if (yaw < 112.5) cardinal = "Захід (-X)";
                else if (yaw < 157.5) cardinal = "Північний Захід";
                else if (yaw < 202.5) cardinal = "Північ (-Z)";
                else if (yaw < 247.5) cardinal = "Північний Схід";
                else if (yaw < 292.5) cardinal = "Схід (+X)";
                else cardinal = "Південний Схід";
                String biomeKey = loc.getBlock().getBiome().getKey().getKey();
                p.sendMessage(Component.text("[Несторіум Навігатор] ", NamedTextColor.GOLD)
                        .append(Component.text(String.format(Locale.ROOT,
                                "Світ: %s | X:%d Y:%d Z:%d | Курс: %s (%.1f°) | Біом: %s",
                                loc.getWorld().getName(),
                                loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(),
                                cardinal, yaw, biomeKey), NamedTextColor.AQUA)));
            }
            case "audit" -> sendLatestExploitLogs(sender);
            case "give" -> {
                if (!(sender instanceof Player p)) return true;
                if (args.length < 2) {
                    p.sendMessage(Component.text("Використання: /nestorium give <id_предмета> [кількість] (Напр.: brass_sextant, arquebus_musket, field_mortar, battering_ram)", NamedTextColor.YELLOW));
                    return true;
                }
                int amount = args.length >= 3 ? parseClampedInt(args[2], 1, 64, 1) : 1;
                ItemStack item = switch (args[1].toLowerCase(Locale.ROOT)) {
                    case ITEM_IRON_SHACKLES -> createIronShackles();
                    case ITEM_SHACKLE_KEY -> createShackleKey();
                    case ITEM_WAX_SCROLL -> createWaxScroll();
                    default -> (plugin instanceof com.yunexal.nestorium.NestoriumPlugin np)
                            ? np.createCustomItem(args[1], amount)
                            : null;
                };
                if (item == null) {
                    p.sendMessage(Component.text("Невідомий предмет: " + args[1], NamedTextColor.RED));
                    return true;
                }
                item.setAmount(amount);
                p.getInventory().addItem(item);
                p.sendMessage(Component.text("[Nestorium] Видано " + amount + "x " + args[1], NamedTextColor.GREEN));
            }
            case "nether" -> {
                if (!(plugin instanceof com.yunexal.nestorium.NestoriumPlugin np)) {
                    return true;
                }
                if (args.length < 2 || "status".equalsIgnoreCase(args[1])) {
                    boolean open = np.getRealismManager().isNetherEventOpen();
                    sender.sendMessage(Component.text(
                            "[Nestorium] Статус Пекла (Незер): " + (open ? "ВІДКРИТО (Івент)" : "ЗАПЕЧАТАНО"),
                            open ? NamedTextColor.GOLD : NamedTextColor.RED
                    ));
                    return true;
                }
                if ("open".equalsIgnoreCase(args[1])) {
                    np.getRealismManager().setNetherEventOpen(true);
                    Bukkit.broadcast(Component.text("Володар Несторіуму тимчасово відкрив Врата Пекла для івенту!", NamedTextColor.GOLD));
                } else if ("close".equalsIgnoreCase(args[1])) {
                    np.getRealismManager().setNetherEventOpen(false);
                    Bukkit.broadcast(Component.text("Врата Пекла знову запечатані наказом Володаря!", NamedTextColor.RED));
                } else {
                    sender.sendMessage(Component.text("Використання: /nestorium nether <open|close|status>", NamedTextColor.YELLOW));
                }
            }
            case "caravan" -> {
                if (!(sender instanceof Player p) || !(plugin instanceof com.yunexal.nestorium.NestoriumPlugin np)) {
                    sender.sendMessage(Component.text("Тільки для гравця-адміністратора.", NamedTextColor.RED));
                    return true;
                }
                np.getEconomyAndBannerManager().spawnCaravanNearPlayer(p);
                sender.sendMessage(Component.text("[Nestorium] Гільдійський торговий караван з охороною викликано поруч із вами.", NamedTextColor.GREEN));
            }
            default -> sender.sendMessage(Component.text(
                    "Використання: /nestorium [status|compass|view|sim|playerdist|audit|spy|give|nether|caravan]",
                    NamedTextColor.YELLOW
            ));
        }
        return true;
    }

    private void sendWorldAndShieldStatus(CommandSender sender) {
        double tps = Bukkit.getTPS()[0];
        double mspt = Bukkit.getAverageTickTime();
        World world = (sender instanceof Player p) ? p.getWorld() : Bukkit.getWorlds().getFirst();
        int chunks = world.getLoadedChunks().length;
        int entities = world.getEntityCount();

        sender.sendMessage(Component.text("━━━ [Статус Світу Несторіуму] ━━━", NamedTextColor.GOLD));
        sender.sendMessage(Component.text(String.format(Locale.US, " • TPS: %.2f | MSPT: %.2f мс", tps, mspt), NamedTextColor.GREEN));
        sender.sendMessage(Component.text(" • Світ: " + world.getName() + " | Чанків: " + chunks + " | Сутностей: " + entities, NamedTextColor.AQUA));
        sender.sendMessage(Component.text(" • Дистанція світу: View=" + world.getViewDistance() + ", Sim=" + world.getSimulationDistance(), NamedTextColor.YELLOW));
        if (sender instanceof Player p) {
            sender.sendMessage(Component.text(" • Ваша персональна дистанція: View=" + p.getViewDistance() + ", Sim=" + p.getSimulationDistance(), NamedTextColor.GOLD));
        }
        sender.sendMessage(Component.text(
                " • Анти-Дюп Щит: Поршні=" + blockedPistonDupes.get()
                        + ", Портали=" + blockedPortalDupes.get()
                        + ", Інвентар=" + blockedInventoryDupes.get()
                        + ", Рейс-умови=" + blockedRaceDupes.get(),
                NamedTextColor.RED
        ));
    }

    private void sendLatestExploitLogs(CommandSender sender) {
        dbExecutor.submit(() -> {
            List<Component> lines = new ArrayList<>();
            lines.add(Component.text("━━━ [Останні заблоковані експлойти / дюпи] ━━━", NamedTextColor.RED));
            long now = System.currentTimeMillis();
            try {
                if (sqliteConnection != null) {
                    String sql = "SELECT world, x, y, z, actor, exploit_type, details, timestamp FROM exploit_logs ORDER BY timestamp DESC LIMIT 12";
                    try (PreparedStatement ps = sqliteConnection.prepareStatement(sql);
                         ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            String pos = rs.getString("world") + " (" + rs.getInt("x") + "," + rs.getInt("y") + "," + rs.getInt("z") + ")";
                            String type = rs.getString("exploit_type");
                            String actor = rs.getString("actor");
                            String details = rs.getString("details");
                            long ts = rs.getLong("timestamp");
                            lines.add(Component.text(" • [" + type + "] ", NamedTextColor.GOLD)
                                    .append(Component.text(actor + " @ " + pos + ": ", NamedTextColor.YELLOW))
                                    .append(Component.text(details + " ", NamedTextColor.WHITE))
                                    .append(Component.text("(" + formatRelativeTime(now - ts) + ")", NamedTextColor.GRAY)));
                        }
                    }
                }
            } catch (SQLException e) {
                lines.add(Component.text("Помилка SQLite: " + e.getMessage(), NamedTextColor.RED));
            }
            if (lines.size() == 1) {
                lines.add(Component.text(" Жодних спроб дюпу ще не зафіксовано.", NamedTextColor.GREEN));
            }
            Bukkit.getScheduler().runTask(plugin, () -> lines.forEach(sender::sendMessage));
        });
    }

    private boolean handleInspectCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Тільки для гравців.", NamedTextColor.RED));
            return true;
        }
        if (!hasOwnerOrAdminAccess(player)) {
            player.sendMessage(Component.text("⚜ Режим інспектора доступний лише Володарю Світу (Nestor_Churin)!", NamedTextColor.RED));
            return true;
        }

        if (args.length >= 1) {
            int radius = -1;
            if ("radius".equalsIgnoreCase(args[0]) && args.length >= 2) {
                radius = parseClampedInt(args[1], 1, 50, 10);
            } else {
                try {
                    radius = Math.max(1, Math.min(50, Integer.parseInt(args[0])));
                } catch (NumberFormatException ignored) {
                }
            }
            if (radius > 0) {
                queryAndDisplayRadiusInspection(player, radius);
                return true;
            }
        }

        if (activeInspectors.remove(player.getUniqueId())) {
            player.sendMessage(Component.text("🔍 [Інспектор Несторіуму] Режим перевірки ВИМКНЕНО.", NamedTextColor.YELLOW));
        } else {
            activeInspectors.add(player.getUniqueId());
            player.sendMessage(Component.text("🔍 [Інспектор Несторіуму] Режим перевірки УВІМКНЕНО! Клікніть по будь-якому блоку чи скрині (або введіть /inspect radius 10).", NamedTextColor.GREEN));
        }
        return true;
    }

    private boolean handleShackleCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Тільки для гравців.", NamedTextColor.RED));
            return true;
        }

        if (args.length >= 1 && "release".equalsIgnoreCase(args[0])) {
            Player target = args.length >= 2 ? Bukkit.getPlayer(args[1]) : null;
            if (target == null) {
                // Find nearest shackled prisoner within 8 blocks
                for (Player nearby : player.getWorld().getPlayers()) {
                    if (!nearby.equals(player) && isShackled(nearby) && nearby.getLocation().distanceSquared(player.getLocation()) <= 64.0) {
                        target = nearby;
                        break;
                    }
                }
            }
            if (target == null || !isShackled(target)) {
                player.sendMessage(Component.text("Поруч немає закутих в'язнів (або вкажіть /shackle release <гравець>).", NamedTextColor.RED));
                return true;
            }

            String captorUuid = target.getPersistentDataContainer().get(keys.shackledBy, PersistentDataType.STRING);
            boolean isCaptor = captorUuid != null && captorUuid.equals(player.getUniqueId().toString());
            if (!isCaptor && !hasOwnerOrAdminAccess(player)) {
                player.sendMessage(Component.text("Звільнити в'язня без ключа може лише той, хто його закував, або Володар Несторіуму!", NamedTextColor.RED));
                return true;
            }

            releasePrisoner(target);
            player.sendMessage(Component.text("🔓 Ви звільнили " + target.getName() + " від залізних кайданів.", NamedTextColor.GREEN));
            target.sendMessage(Component.text("🔓 Гравець " + player.getName() + " звільнив вас від кайданів!", NamedTextColor.GREEN));
            return true;
        }

        if (isShackled(player)) {
            Long until = player.getPersistentDataContainer().get(keys.shackledUntil, PersistentDataType.LONG);
            long remSec = until != null ? Math.max(0L, (until - System.currentTimeMillis()) / 1000L) : 0L;
            player.sendMessage(Component.text("⛓ Ви закуті в залізні кайдани. Залишилось: " + (remSec / 60) + " хв " + (remSec % 60) + " с.", NamedTextColor.RED));
        } else {
            player.sendMessage(Component.text("Ви вільні. Використайте «Важкі Залізні Кайдани» (ПКМ) на пораненому або гравці на Shift, або /shackle release.", NamedTextColor.GRAY));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        String cmd = command.getName().toLowerCase(Locale.ROOT);
        if ("nestorium".equals(cmd)) {
            if (args.length == 1) {
                return filterStartsWith(List.of("status", "compass", "view", "sim", "playerdist", "audit", "spy", "give", "nether", "caravan"), args[0]);
            }
            if (args.length == 2 && "nether".equalsIgnoreCase(args[0])) {
                return filterStartsWith(List.of("open", "close", "status"), args[1]);
            }
            if (args.length == 2 && "give".equalsIgnoreCase(args[0])) {
                List<String> ids = (plugin instanceof com.yunexal.nestorium.NestoriumPlugin np)
                        ? np.getAllCustomItemIds()
                        : List.of(ITEM_IRON_SHACKLES, ITEM_SHACKLE_KEY, ITEM_CARRIER_PIGEON, ITEM_WAX_SCROLL);
                return filterStartsWith(ids, args[1]);
            }
            if (args.length == 2 && "playerdist".equalsIgnoreCase(args[0])) {
                return null;
            }
        } else if ("inspect".equals(cmd)) {
            if (args.length == 1) {
                return filterStartsWith(List.of("radius", "5", "10", "20"), args[0]);
            }
        } else if ("shackle".equals(cmd)) {
            if (args.length == 1) {
                return filterStartsWith(List.of("release", "status"), args[0]);
            }
            if (args.length == 2 && "release".equalsIgnoreCase(args[0])) {
                return null;
            }
        } else if ("pigeon".equals(cmd)) {
            if (args.length == 1) {
                return null;
            }
            if (args.length >= 2) {
                return List.of("#gps");
            }
        }
        return Collections.emptyList();
    }

    private List<String> filterStartsWith(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String opt : options) {
            if (opt.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(opt);
            }
        }
        return out;
    }

    private int parseClampedInt(String input, int min, int max, int fallback) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(input)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private List<String> wrapText(String text, int maxLineLength) {
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split("\\s+")) {
            if (current.length() + word.length() + 1 > maxLineLength && !current.isEmpty()) {
                lines.add(current.toString());
                current.setLength(0);
            }
            if (!current.isEmpty()) current.append(' ');
            current.append(word);
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }
}
