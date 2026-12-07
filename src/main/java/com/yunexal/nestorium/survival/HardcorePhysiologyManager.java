package com.yunexal.nestorium.survival;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Hardcore Physiology, Thirst, Stamina &amp; Death Penalties Manager (Phase 2 - Module 17).
 * <ul>
 *     <li>Disables vanilla saturation regeneration (heal via medicine, campfire rest or beds) and direct Golden Carrot / Sus Stew spam.</li>
 *     <li>Implements full Thirst mechanics: Leather Waterskin, boiling raw water on campfires, Covered Well Pulley, plus Shift+RMB raw river drinking.</li>
 *     <li>Implements Stamina bar, heavy armor drowning pull, shield posture guard breaks, and light combat dodge.</li>
 *     <li>Adds post-death weakness debuff, siege bed cooldown, and sheltered housing requirement for bed spawns.</li>
 * </ul>
 */
public class HardcorePhysiologyManager implements Listener {

    public static final String ID_LEATHER_WATERSKIN = "leather_waterskin";
    public static final String ID_WELL_PULLEY = "well_pulley";

    private static final int MAX_SIPS = 4;
    private static final double MAX_STAT = 100.0;
    private static final long CAMPFIRE_HEAL_INTERVAL_MS = 8000L;
    private static final long SIEGE_BED_LOCK_MS = 45_000L;

    private static final Set<Material> HEAT_STATIONS = EnumSet.of(
            Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.FURNACE, Material.BLAST_FURNACE, Material.SMOKER
    );

    private static final Set<Material> ARTIFICIAL_WALL_BLOCKS = EnumSet.of(
            Material.COBBLESTONE, Material.STONE_BRICKS, Material.MOSSY_STONE_BRICKS, Material.CRACKED_STONE_BRICKS,
            Material.DEEPSLATE_BRICKS, Material.COBBLED_DEEPSLATE, Material.BRICKS, Material.MUD_BRICKS,
            Material.SMOOTH_STONE, Material.POLISHED_ANDESITE, Material.POLISHED_DIORITE, Material.POLISHED_GRANITE,
            Material.GLASS, Material.GLASS_PANE, Material.IRON_BARS
    );

    private static final class WellSite {
        final String id;
        final UUID worldId;
        final String worldName;
        final int x, y, z;
        UUID displayUuid;

        WellSite(String id, UUID worldId, String worldName, int x, int y, int z) {
            this.id = id;
            this.worldId = worldId;
            this.worldName = worldName;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        String blockKey() {
            return worldName + ":" + x + ":" + y + ":" + z;
        }
    }

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final File wellsFile;

    private final Map<UUID, Double> staminaByPlayer = new ConcurrentHashMap<>();
    private final Map<UUID, BossBar> hudBars = new ConcurrentHashMap<>();
    private final Map<UUID, Long> dodgeCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastCampfireHealAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> deathBedLockUntil = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> eatingSlowTasks = new ConcurrentHashMap<>();
    private final Map<String, WellSite> wellsById = new ConcurrentHashMap<>();
    private final Map<String, String> wellIdByBlock = new ConcurrentHashMap<>();
    private final Map<String, Long> messageCooldowns = new ConcurrentHashMap<>();

    private BukkitTask physiologyTask;
    private long tickCounter = 0L;

    public HardcorePhysiologyManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
        this.wellsFile = new File(plugin.getDataFolder(), "wells.yml");
    }

    public void start() {
        for (World world : Bukkit.getWorlds()) {
            disableNaturalRegen(world);
        }
        registerRecipes();
        loadWells();
        for (Player p : Bukkit.getOnlinePlayers()) {
            initPlayer(p);
        }
        this.physiologyTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickPhysiology, 10L, 10L);
    }

    public void shutdown() {
        if (physiologyTask != null) {
            physiologyTask.cancel();
            physiologyTask = null;
        }
        for (BukkitTask task : eatingSlowTasks.values()) {
            if (task != null) task.cancel();
        }
        eatingSlowTasks.clear();
        for (BossBar bar : hudBars.values()) {
            bar.removeAll();
        }
        hudBars.clear();
        saveWells();
    }

    public List<String> getItemIds() {
        return List.of(ID_LEATHER_WATERSKIN, ID_WELL_PULLEY);
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) return null;
        int qty = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_LEATHER_WATERSKIN -> buildWaterskin(MAX_SIPS, true);
            case ID_WELL_PULLEY -> buildWellPulley(qty);
            default -> null;
        };
    }

    public ItemStack buildWaterskin(int sips, boolean clean) {
        int clamped = Math.max(0, Math.min(MAX_SIPS, sips));
        ItemStack stack = new ItemStack(Material.POTION, 1);
        ItemMeta raw = stack.getItemMeta();
        if (raw instanceof PotionMeta meta) {
            meta.setColor(clamped <= 0 ? Color.fromRGB(115, 78, 45)
                    : (clean ? Color.fromRGB(55, 175, 240) : Color.fromRGB(95, 130, 88)));
            String stateText = clamped <= 0
                    ? "Порожня"
                    : (clean ? "Чиста кип'ячена (" + clamped + "/" + MAX_SIPS + ")" : "Сира річкова (" + clamped + "/" + MAX_SIPS + ")");
            meta.displayName(Component.text("Шкіряна Фляга", clamped <= 0 ? NamedTextColor.GRAY : (clean ? NamedTextColor.AQUA : NamedTextColor.DARK_GREEN))
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            meta.lore(List.of(
                    Component.text("Стан: ", NamedTextColor.DARK_GRAY)
                            .append(Component.text(stateText, clean ? NamedTextColor.AQUA : NamedTextColor.YELLOW))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("• ПКМ по воді або Колодязю — набрати.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("• ПКМ сирою флягою по багаттю/печі — перекип'ятити.", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false)
            ));
            meta.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(keys.itemId, PersistentDataType.STRING, ID_LEATHER_WATERSKIN);
            pdc.set(keys.waterskinSips, PersistentDataType.INTEGER, clamped);
            pdc.set(keys.waterskinClean, PersistentDataType.BYTE, (byte) (clean ? 1 : 0));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public ItemStack buildWellPulley(int amount) {
        ItemStack stack = new ItemStack(Material.OAK_FENCE, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Колодязь із Корбою", NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            meta.lore(List.of(
                    Component.text("Встановіть над водою для чистої питної води.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("• ПКМ рукою або Флягою — чиста вода без дизентерії.", NamedTextColor.GREEN).decoration(TextDecoration.ITALIC, false)
            ));
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_WELL_PULLEY);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void registerRecipes() {
        NamespacedKey skinKey = new NamespacedKey(plugin, ID_LEATHER_WATERSKIN);
        Bukkit.removeRecipe(skinKey);
        ShapedRecipe skinRecipe = new ShapedRecipe(skinKey, buildWaterskin(0, true));
        skinRecipe.shape(" S ", "L L", "LLL");
        skinRecipe.setIngredient('S', Material.STRING);
        skinRecipe.setIngredient('L', Material.LEATHER);
        Bukkit.addRecipe(skinRecipe);

        NamespacedKey wellKey = new NamespacedKey(plugin, ID_WELL_PULLEY);
        Bukkit.removeRecipe(wellKey);
        ShapedRecipe wellRecipe = new ShapedRecipe(wellKey, buildWellPulley(1));
        wellRecipe.shape("OCO", "FBF", "SSS");
        wellRecipe.setIngredient('O', Material.OAK_LOG);
        wellRecipe.setIngredient('C', Material.CHAIN);
        wellRecipe.setIngredient('F', Material.OAK_FENCE);
        wellRecipe.setIngredient('B', Material.BUCKET);
        wellRecipe.setIngredient('S', Material.COBBLESTONE);
        Bukkit.addRecipe(wellRecipe);
    }

    // =========================================================================
    // 1. LIFECYCLE, NATURAL REGEN CUT & WELL PERSISTENCE
    // =========================================================================

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        disableNaturalRegen(event.getWorld());
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        disableNaturalRegen(event.getPlayer().getWorld());
        initPlayer(event.getPlayer());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        BossBar bar = hudBars.remove(id);
        if (bar != null) bar.removeAll();
        BukkitTask task = eatingSlowTasks.remove(id);
        if (task != null) task.cancel();
        staminaByPlayer.remove(id);
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        UUID worldId = chunk.getWorld().getUID();
        int cx = chunk.getX();
        int cz = chunk.getZ();
        for (WellSite well : wellsById.values()) {
            if (well.worldId.equals(worldId) && (well.x >> 4) == cx && (well.z >> 4) == cz) {
                ensureWellDisplay(well);
            }
        }
    }

    private void disableNaturalRegen(World world) {
        if (world != null && Boolean.TRUE.equals(world.getGameRuleValue(GameRule.NATURAL_REGENERATION))) {
            world.setGameRule(GameRule.NATURAL_REGENERATION, false);
        }
    }

    private void initPlayer(Player player) {
        if (!player.getPersistentDataContainer().has(keys.thirst, PersistentDataType.DOUBLE)) {
            setThirst(player, MAX_STAT);
        }
        staminaByPlayer.putIfAbsent(player.getUniqueId(), MAX_STAT);
        ensureHudBar(player);
    }

    // =========================================================================
    // 2. THIRST, WATERSKIN, BOILING, WELLS & DIRECT RIVER DRINKING
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        Action action = event.getAction();
        Block clicked = event.getClickedBlock();
        ItemStack hand = event.getItem();
        String customId = getCustomItemId(hand);

        // Interact with placed Covered Well Pulley
        if (action == Action.RIGHT_CLICK_BLOCK && clicked != null) {
            WellSite well = getWellAt(clicked);
            if (well != null) {
                event.setCancelled(true);
                if (ID_LEATHER_WATERSKIN.equals(customId)) {
                    player.getInventory().setItemInMainHand(buildWaterskin(MAX_SIPS, true));
                    player.playSound(clicked.getLocation(), Sound.ITEM_BUCKET_FILL, 1.0f, 1.1f);
                    player.sendActionBar(Component.text("Флягу наповнено чистою водою з колодязя (4/4).", NamedTextColor.AQUA));
                } else {
                    addThirst(player, 35.0);
                    player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 1.05f);
                    player.sendActionBar(Component.text("Ви напилися чистої колодязної води (+35%).", NamedTextColor.AQUA));
                }
                return;
            }
        }

        // Handling Leather Waterskin interactions (Boil / Fill / Empty Block)
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) && ID_LEATHER_WATERSKIN.equals(customId) && hand != null) {
            if (clicked != null && HEAT_STATIONS.contains(clicked.getType())) {
                int sips = getWaterskinSips(hand);
                boolean clean = isWaterskinClean(hand);
                if (sips > 0 && !clean) {
                    event.setCancelled(true);
                    player.getInventory().setItemInMainHand(buildWaterskin(sips, true));
                    clicked.getWorld().spawnParticle(Particle.CLOUD, clicked.getLocation().add(0.5, 1.1, 0.5), 10, 0.2, 0.2, 0.2, 0.02);
                    clicked.getWorld().playSound(clicked.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.9f, 1.3f);
                    player.sendActionBar(Component.text("Воду у флязі прокип'ячено та очищено!", NamedTextColor.AQUA));
                    return;
                }
            }

            RayTraceResult waterTrace = player.rayTraceBlocks(4.5, FluidCollisionMode.ALWAYS);
            if (waterTrace != null && waterTrace.getHitBlock() != null && waterTrace.getHitBlock().getType() == Material.WATER) {
                event.setCancelled(true);
                player.getInventory().setItemInMainHand(buildWaterskin(MAX_SIPS, false));
                player.playSound(player.getLocation(), Sound.ITEM_BUCKET_FILL, 1.0f, 0.9f);
                player.sendActionBar(Component.text("Набрано сиру воду (4/4). Перекип'ятіть на вогні перед питтям!", NamedTextColor.YELLOW));
                return;
            }

            if (getWaterskinSips(hand) <= 0) {
                event.setCancelled(true);
                player.sendActionBar(Component.text("Фляга порожня — наберіть води у річці або в колодязі!", NamedTextColor.RED));
                return;
            }
        }

        // Direct river drinking: Shift + RMB with empty hand looking at water
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK)
                && player.isSneaking()
                && (hand == null || hand.getType().isAir())) {
            RayTraceResult waterTrace = player.rayTraceBlocks(4.2, FluidCollisionMode.ALWAYS);
            if (waterTrace != null && waterTrace.getHitBlock() != null && waterTrace.getHitBlock().getType() == Material.WATER) {
                if (acquireCooldown(player.getUniqueId(), "river_drink", 1800L)) {
                    addThirst(player, 22.0);
                    player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 0.95f);
                    boolean sick = ThreadLocalRandom.current().nextDouble() < 0.30;
                    if (sick) {
                        applyDysentery(player);
                        player.sendActionBar(Component.text("Ви напилися з річки (+22%), але сира вода дала дизентерію!", NamedTextColor.RED));
                    } else {
                        player.sendActionBar(Component.text("Ви напилися прохолодної річкової води (+22%).", NamedTextColor.AQUA));
                    }
                }
                return;
            }
        }

        // Slow movement while actively chewing edible items (A5)
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK)
                && hand != null && hand.getType().isEdible()
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE)) {
            if (hand.getType() == Material.GOLDEN_CARROT || hand.getType() == Material.SUSPICIOUS_STEW) {
                event.setCancelled(true);
                player.sendActionBar(Component.text("Золота морква й Загадковий суп — не ліки, а лише алхімічна сировина!", NamedTextColor.RED));
                return;
            }
            scheduleEatingSlow(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerItemConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        clearEatingSlow(player);
        ItemStack item = event.getItem();
        Material type = item.getType();

        if (type == Material.GOLDEN_CARROT || type == Material.SUSPICIOUS_STEW) {
            event.setCancelled(true);
            player.sendMessage(Component.text("Пряме поїдання Золотої моркви та Загадкового супу вимкнене!", NamedTextColor.RED));
            return;
        }

        if (ID_LEATHER_WATERSKIN.equals(getCustomItemId(item))) {
            int sips = getWaterskinSips(item);
            if (sips <= 0) {
                event.setCancelled(true);
                return;
            }
            boolean clean = isWaterskinClean(item);
            addThirst(player, clean ? 34.0 : 24.0);
            if (!clean && ThreadLocalRandom.current().nextDouble() < 0.30) {
                applyDysentery(player);
                player.sendMessage(Component.text("Сира вода викликала дизентерію — кип'ятіть флягу на багатті!", NamedTextColor.RED));
            }
            event.setReplacement(buildWaterskin(sips - 1, clean));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWellPlace(BlockPlaceEvent event) {
        if (!ID_WELL_PULLEY.equals(getCustomItemId(event.getItemInHand()))) {
            return;
        }
        Block placed = event.getBlockPlaced();
        boolean waterBelow = false;
        for (int dy = 1; dy <= 5; dy++) {
            Material below = placed.getRelative(0, -dy, 0).getType();
            if (below == Material.WATER) {
                waterBelow = true;
                break;
            }
        }
        if (!waterBelow) {
            event.setCancelled(true);
            event.getPlayer().sendActionBar(Component.text("Колодязь треба ставити над відкритим джерелом води (до 5м глибини)!", NamedTextColor.RED));
            return;
        }
        World world = placed.getWorld();
        String id = UUID.randomUUID().toString().substring(0, 8);
        WellSite well = new WellSite(id, world.getUID(), world.getName(), placed.getX(), placed.getY(), placed.getZ());
        wellsById.put(id, well);
        wellIdByBlock.put(well.blockKey(), id);
        ensureWellDisplay(well);
        saveWells();
        event.getPlayer().sendMessage(Component.text("Колодязь змонтовано — чиста питна вода без дизентерії!", NamedTextColor.AQUA));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWellBreak(BlockBreakEvent event) {
        WellSite well = getWellAt(event.getBlock());
        if (well == null) return;
        event.setDropItems(false);
        wellsById.remove(well.id);
        wellIdByBlock.remove(well.blockKey());
        if (well.displayUuid != null) {
            Entity e = Bukkit.getEntity(well.displayUuid);
            if (e != null) e.remove();
        }
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            event.getBlock().getWorld().dropItemNaturally(event.getBlock().getLocation().add(0.5, 0.5, 0.5), buildWellPulley(1));
        }
        saveWells();
    }

    // =========================================================================
    // 3. STAMINA, DODGE, SHIELD GUARD BREAK & HEAVY ARMOR SINKING (A9)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerJump(PlayerJumpEvent event) {
        Player player = event.getPlayer();
        if (isCreativeOrSpectator(player)) return;

        if (player.isSneaking() && !isWearingHeavyChest(player)) {
            long now = System.currentTimeMillis();
            if (now >= dodgeCooldowns.getOrDefault(player.getUniqueId(), 0L) && getStamina(player) >= 22.0) {
                dodgeCooldowns.put(player.getUniqueId(), now + 2400L);
                consumeStamina(player, 22.0);
                Vector dir = player.getLocation().getDirection().setY(0.0);
                if (dir.lengthSquared() < 0.001) dir = new Vector(0, 0, 1);
                Vector dash = dir.normalize().multiply(0.95).setY(0.28);
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) player.setVelocity(dash);
                });
                player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 0.7f, 1.35f);
                return;
            }
        }
        consumeStamina(player, 3.5);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombatStamina(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player attacker && !isCreativeOrSpectator(attacker)) {
            double stam = getStamina(attacker);
            if (stam < 12.0) {
                event.setDamage(event.getDamage() * 0.55);
                if (acquireCooldown(attacker.getUniqueId(), "low_stam", 1500L)) {
                    attacker.sendActionBar(Component.text("Ви знесилені — удар ослаб (-45%)!", NamedTextColor.RED));
                }
            }
            consumeStamina(attacker, 6.0);
        }

        if (event.getEntity() instanceof Player defender && defender.isBlocking() && !isCreativeOrSpectator(defender)) {
            consumeStamina(defender, 16.0);
            if (getStamina(defender) < 12.0) {
                defender.setCooldown(Material.SHIELD, 80);
                defender.getWorld().playSound(defender.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.1f, 0.8f);
                defender.sendActionBar(Component.text("Щит вибито через брак витривалості (4 с)!", NamedTextColor.RED));
            }
        }
    }

    // =========================================================================
    // 4. POST-DEATH WEAKNESS, SIEGE COOLDOWN & SHELTERED BED RULES (A18)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        Long combatUntil = player.getPersistentDataContainer().get(keys.combatTagUntil, PersistentDataType.LONG);
        if (combatUntil != null && combatUntil > System.currentTimeMillis()) {
            deathBedLockUntil.put(player.getUniqueId(), System.currentTimeMillis() + SIEGE_BED_LOCK_MS);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        Long bedLock = deathBedLockUntil.remove(player.getUniqueId());
        if (bedLock != null && bedLock > now && event.isBedSpawn()) {
            Location worldSpawn = Bukkit.getWorlds().getFirst().getSpawnLocation();
            event.setRespawnLocation(worldSpawn);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.sendMessage(Component.text("Загибель у бою: спавн біля ліжка тимчасово заблокований, ви опритомніли на безпечній землі!", NamedTextColor.RED));
                }
            });
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!player.isOnline()) return;
            setThirst(player, 75.0);
            staminaByPlayer.put(player.getUniqueId(), 65.0);
            player.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, 20 * 300, 0, true, false, true));
            player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20 * 180, 0, true, false, true));
            player.sendMessage(Component.text("Важке поранення: післясмертна слабкість (5 хв) та сповільнення (3 хв).", NamedTextColor.DARK_RED));
        });
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBedHousingCheck(PlayerBedEnterEvent event) {
        Player player = event.getPlayer();
        if (isCreativeOrSpectator(player)) return;

        Long combatUntil = player.getPersistentDataContainer().get(keys.combatTagUntil, PersistentDataType.LONG);
        if (combatUntil != null && combatUntil > System.currentTimeMillis()) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("Не можна прив'язуватися до ліжка або спати під час бою!", NamedTextColor.RED));
            return;
        }
        if (!isInsideShelteredBuilding(event.getBed())) {
            event.setCancelled(true);
            player.sendActionBar(Component.text("Ліжко має стояти в укріпленій будівлі з дахом і стінами (без польових ліжок у лісі/шахті)!", NamedTextColor.RED));
        }
    }

    private boolean isInsideShelteredBuilding(Block bedBlock) {
        World world = bedBlock.getWorld();
        int bx = bedBlock.getX();
        int by = bedBlock.getY();
        int bz = bedBlock.getZ();

        boolean hasRoof = false;
        for (int dy = 2; dy <= 7; dy++) {
            Material roofMat = world.getBlockAt(bx, by + dy, bz).getType();
            if (roofMat.isSolid() && !Tag.LEAVES.isTagged(roofMat)) {
                hasRoof = true;
                break;
            }
        }
        if (!hasRoof) return false;

        int buildingBlocks = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = 0; dy <= 3; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    Material m = world.getBlockAt(bx + dx, by + dy, bz + dz).getType();
                    if (Tag.PLANKS.isTagged(m) || Tag.LOGS.isTagged(m) || Tag.DOORS.isTagged(m)
                            || ARTIFICIAL_WALL_BLOCKS.contains(m)) {
                        buildingBlocks++;
                        if (buildingBlocks >= 12) return true;
                    }
                }
            }
        }
        return false;
    }

    // =========================================================================
    // 5. PERIODIC TICK: THIRST, STAMINA, SINKING, CAMPFIRE REST HEAL & HUD
    // =========================================================================

    private void tickPhysiology() {
        tickCounter++;
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isCreativeOrSpectator(player) || player.isDead()) {
                updateHudBar(player, MAX_STAT, MAX_STAT);
                continue;
            }

            double stamina = getStamina(player);
            boolean inWater = player.isInWater();
            boolean sprinting = player.isSprinting();
            double stamDelta = sprinting ? -2.6 : (inWater ? -1.4 : (player.isSneaking() ? 4.4 : 2.3));
            if (hasNearbyLitCampfire(player.getLocation(), 5)) {
                stamDelta += 1.5;
            }
            stamina = Math.max(0.0, Math.min(MAX_STAT, stamina + stamDelta));
            staminaByPlayer.put(player.getUniqueId(), stamina);

            if (stamina < 15.0) {
                if (sprinting) player.setSprinting(false);
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 0, true, false, false));
                player.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, 30, 0, true, false, false));
            }

            // Heavy armor buoyancy drag
            if (inWater && isWearingHeavyArmorSet(player) && isDeepWaterAt(player.getLocation())) {
                Vector vel = player.getVelocity();
                if (vel.getY() > -0.14) {
                    vel.setY(-0.14);
                    player.setVelocity(vel);
                }
                if (acquireCooldown(player.getUniqueId(), "armor_sink", 3000L)) {
                    player.sendActionBar(Component.text("Важкі лати тягнуть на дно — зніміть броню перед переправою!", NamedTextColor.RED));
                }
            }

            // Thirst updates every 3 seconds (6 ticks of 10L)
            double thirst = getThirst(player);
            if (tickCounter % 6 == 0) {
                double drain = 0.45;
                if (sprinting) drain += 0.35;
                if (isHotEnvironment(player.getLocation())) drain += 0.45;
                if (isWearingHeavyArmorSet(player)) drain += 0.25;
                thirst = Math.max(0.0, thirst - drain);
                setThirst(player, thirst);

                if (thirst < 20.0) {
                    player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 0, true, false, true));
                    if (acquireCooldown(player.getUniqueId(), "thirst_warn", 12000L)) {
                        player.sendMessage(Component.text("Сильна спрага! Напийтеся з фляги або колодязя.", NamedTextColor.YELLOW));
                    }
                }
                if (thirst <= 2.0 && player.getHealth() > 2.0) {
                    player.damage(1.0);
                }
            }

            // Campfire natural slow healing (since GameRule.NATURAL_REGENERATION is false)
            if (tickCounter % 4 == 0 && player.getHealth() > 0.0 && player.getHealth() < 20.0
                    && player.getFoodLevel() >= 12 && thirst >= 30.0
                    && hasNearbyLitCampfire(player.getLocation(), 4)) {
                long lastHeal = lastCampfireHealAt.getOrDefault(player.getUniqueId(), 0L);
                if (now - lastHeal >= CAMPFIRE_HEAL_INTERVAL_MS) {
                    lastCampfireHealAt.put(player.getUniqueId(), now);
                    player.setHealth(Math.min(20.0, player.getHealth() + 1.0));
                }
            }

            updateHudBar(player, thirst, stamina);
        }
    }

    private void ensureHudBar(Player player) {
        hudBars.computeIfAbsent(player.getUniqueId(), uuid -> {
            BossBar bar = Bukkit.createBossBar("Спрага: 100% | Витривалість: 100%", BarColor.GREEN, BarStyle.SEGMENTED_10);
            bar.addPlayer(player);
            bar.setVisible(true);
            return bar;
        });
    }

    private void updateHudBar(Player player, double thirst, double stamina) {
        BossBar bar = hudBars.get(player.getUniqueId());
        if (bar == null) {
            ensureHudBar(player);
            bar = hudBars.get(player.getUniqueId());
        }
        if (bar == null) return;
        int tPct = (int) Math.round(thirst);
        int sPct = (int) Math.round(stamina);
        bar.setTitle("Спрага: " + tPct + "%  |  Витривалість: " + sPct + "%");
        double minVal = Math.min(thirst, stamina) / 100.0;
        bar.setProgress(Math.max(0.0, Math.min(1.0, minVal)));
        if (minVal < 0.25) bar.setColor(BarColor.RED);
        else if (minVal < 0.55) bar.setColor(BarColor.YELLOW);
        else bar.setColor(BarColor.GREEN);
    }

    // =========================================================================
    // PUBLIC ACCESSORS & HELPERS
    // =========================================================================

    public double getStamina(Player player) {
        return staminaByPlayer.getOrDefault(player.getUniqueId(), MAX_STAT);
    }

    public void consumeStamina(Player player, double amount) {
        double next = Math.max(0.0, getStamina(player) - amount);
        staminaByPlayer.put(player.getUniqueId(), next);
    }

    public void restoreStamina(Player player, double amount) {
        double next = Math.min(MAX_STAT, getStamina(player) + amount);
        staminaByPlayer.put(player.getUniqueId(), next);
    }

    public double getThirst(Player player) {
        return player.getPersistentDataContainer().getOrDefault(keys.thirst, PersistentDataType.DOUBLE, MAX_STAT);
    }

    public void setThirst(Player player, double value) {
        player.getPersistentDataContainer().set(keys.thirst, PersistentDataType.DOUBLE, Math.max(0.0, Math.min(MAX_STAT, value)));
    }

    public void addThirst(Player player, double delta) {
        setThirst(player, getThirst(player) + delta);
    }

    private void applyDysentery(Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 20 * 14, 0, true, false, true));
        player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 20 * 7, 0, true, false, true));
    }

    private void scheduleEatingSlow(Player player) {
        clearEatingSlow(player);
        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 36, 1, true, false, false));
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> eatingSlowTasks.remove(player.getUniqueId()), 36L);
        eatingSlowTasks.put(player.getUniqueId(), task);
    }

    private void clearEatingSlow(Player player) {
        BukkitTask prev = eatingSlowTasks.remove(player.getUniqueId());
        if (prev != null) prev.cancel();
    }

    private boolean isWearingHeavyChest(Player player) {
        ItemStack chest = player.getInventory().getChestplate();
        if (chest == null || chest.getType().isAir()) return false;
        String name = chest.getType().name();
        return name.contains("IRON_") || name.contains("DIAMOND_") || name.contains("CHAINMAIL_");
    }

    private boolean isWearingHeavyArmorSet(Player player) {
        int heavy = 0;
        for (ItemStack armor : player.getInventory().getArmorContents()) {
            if (armor == null || armor.getType().isAir()) continue;
            String n = armor.getType().name();
            if (n.contains("IRON_") || n.contains("DIAMOND_") || n.contains("CHAINMAIL_")) {
                heavy++;
            }
        }
        return heavy >= 2;
    }

    private boolean isDeepWaterAt(Location loc) {
        Block feet = loc.getBlock();
        return feet.getType() == Material.WATER && feet.getRelative(BlockFace.DOWN).getType() == Material.WATER;
    }

    private boolean hasNearbyLitCampfire(Location loc, int radius) {
        World world = loc.getWorld();
        if (world == null) return false;
        int ox = loc.getBlockX(), oy = loc.getBlockY(), oz = loc.getBlockZ();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Block b = world.getBlockAt(ox + dx, oy + dy, oz + dz);
                    if ((b.getType() == Material.CAMPFIRE || b.getType() == Material.SOUL_CAMPFIRE)
                            && b.getBlockData() instanceof org.bukkit.block.data.Lightable lit && lit.isLit()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isHotEnvironment(Location loc) {
        if (loc.getBlock().getTemperature() >= 1.5) return true;
        World world = loc.getWorld();
        if (world == null) return false;
        int ox = loc.getBlockX(), oy = loc.getBlockY(), oz = loc.getBlockZ();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    Material m = world.getBlockAt(ox + dx, oy + dy, oz + dz).getType();
                    if ((m == Material.BLAST_FURNACE || m == Material.FURNACE)
                            && world.getBlockAt(ox + dx, oy + dy, oz + dz).getBlockData() instanceof org.bukkit.block.data.Lightable lit && lit.isLit()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private WellSite getWellAt(Block block) {
        if (block == null) return null;
        String id = wellIdByBlock.get(block.getWorld().getName() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ());
        return id != null ? wellsById.get(id) : null;
    }

    private void ensureWellDisplay(WellSite well) {
        World world = Bukkit.getWorld(well.worldId);
        if (world == null || !world.isChunkLoaded(well.x >> 4, well.z >> 4)) return;
        if (well.displayUuid != null && Bukkit.getEntity(well.displayUuid) instanceof TextDisplay td && td.isValid()) return;
        Location loc = new Location(world, well.x + 0.5, well.y + 1.45, well.z + 0.5);
        TextDisplay td = world.spawn(loc, TextDisplay.class, d -> {
            d.setBillboard(Display.Billboard.CENTER);
            d.setShadowed(true);
            d.setViewRange(0.35f);
            d.text(Component.text("Колодязь (Чиста вода)", NamedTextColor.AQUA, TextDecoration.BOLD));
        });
        well.displayUuid = td.getUniqueId();
    }

    private void loadWells() {
        wellsById.clear();
        wellIdByBlock.clear();
        if (!wellsFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(wellsFile);
        ConfigurationSection sec = cfg.getConfigurationSection("wells");
        if (sec == null) return;
        for (String id : sec.getKeys(false)) {
            ConfigurationSection n = sec.getConfigurationSection(id);
            if (n == null) continue;
            try {
                WellSite w = new WellSite(id, UUID.fromString(n.getString("worldId", "")),
                        n.getString("worldName", "world"), n.getInt("x"), n.getInt("y"), n.getInt("z"));
                String disp = n.getString("displayUuid", "");
                if (!disp.isEmpty()) w.displayUuid = UUID.fromString(disp);
                wellsById.put(id, w);
                wellIdByBlock.put(w.blockKey(), id);
            } catch (Exception ignored) {
            }
        }
    }

    private void saveWells() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (WellSite w : wellsById.values()) {
            String p = "wells." + w.id + ".";
            cfg.set(p + "worldId", w.worldId.toString());
            cfg.set(p + "worldName", w.worldName);
            cfg.set(p + "x", w.x);
            cfg.set(p + "y", w.y);
            cfg.set(p + "z", w.z);
            cfg.set(p + "displayUuid", w.displayUuid != null ? w.displayUuid.toString() : "");
        }
        try {
            cfg.save(wellsFile);
        } catch (IOException e) {
            plugin.getLogger().warning("[Physiology] Failed saving wells.yml: " + e.getMessage());
        }
    }

    private int getWaterskinSips(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return 0;
        return item.getItemMeta().getPersistentDataContainer().getOrDefault(keys.waterskinSips, PersistentDataType.INTEGER, 0);
    }

    private boolean isWaterskinClean(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return true;
        return item.getItemMeta().getPersistentDataContainer().getOrDefault(keys.waterskinClean, PersistentDataType.BYTE, (byte) 1) == 1;
    }

    private String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        return meta == null ? null : meta.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    private boolean isCreativeOrSpectator(Player player) {
        GameMode mode = player.getGameMode();
        return mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR;
    }

    private boolean acquireCooldown(UUID uuid, String key, long cooldownMs) {
        long now = System.currentTimeMillis();
        String mapKey = uuid + ":" + key;
        Long prev = messageCooldowns.get(mapKey);
        if (prev != null && now - prev < cooldownMs) return false;
        messageCooldowns.put(mapKey, now);
        return true;
    }
}
