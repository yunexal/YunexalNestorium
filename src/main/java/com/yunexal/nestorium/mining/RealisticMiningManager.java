package com.yunexal.nestorium.mining;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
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

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Realistic Underground Mining, Cave-Ins & Firedamp Gas System for YunexalNestorium.
 * <p>
 * Features:
 * <ul>
 *     <li><b>Miner's Oil Lantern ("oil_lantern")</b>: Provides smooth underground vision when carried
 *     in hands or hotbar and detects invisible deep Firedamp (methane) gas pockets via blue flame flickers.</li>
 *     <li><b>Firedamp Gas Pockets (Рудниковий газ)</b>: Deterministic deep deepslate chunk pockets (Y &lt;= -10)
 *     that ignite into a flash-fire if exposed to bare torches, campfires, or flint &amp; steel.</li>
 *     <li><b>Timber Pit Props &amp; Cave-Ins ("mine_support_beam")</b>: Underground tunnels (Y &lt;= 38)
 *     require timber support within 6 blocks; unsupported excavation triggers warning tremors followed
 *     by localized rockfall cave-ins.</li>
 * </ul>
 */
public class RealisticMiningManager implements Listener {

    public static final String ITEM_OIL_LANTERN = "oil_lantern";
    public static final String ITEM_MINE_SUPPORT_BEAM = "mine_support_beam";

    private static final int LANTERN_CHECK_INTERVAL_TICKS = 30;
    private static final int LANTERN_UNDERGROUND_MAX_Y = 50;
    private static final int FIREDAMP_MAX_Y = -10;
    private static final int CAVE_IN_MAX_Y = 38;
    private static final int SUPPORT_SCAN_RADIUS = 6;
    private static final double ORE_TREMOR_CHANCE = 0.14;
    private static final double STONE_TREMOR_CHANCE = 0.05;
    private static final long TREMOR_EXPIRY_MS = 90_000L;

    private static final Set<Material> UNDERGROUND_ROCK_MATERIALS = EnumSet.of(
            Material.STONE,
            Material.DEEPSLATE,
            Material.GRANITE,
            Material.DIORITE,
            Material.ANDESITE,
            Material.TUFF,
            Material.CALCITE,
            Material.DRIPSTONE_BLOCK,
            Material.COBBLESTONE,
            Material.COBBLED_DEEPSLATE
    );

    private static final Set<Material> ORE_MATERIALS = EnumSet.of(
            Material.COAL_ORE,
            Material.DEEPSLATE_COAL_ORE,
            Material.IRON_ORE,
            Material.DEEPSLATE_IRON_ORE,
            Material.COPPER_ORE,
            Material.DEEPSLATE_COPPER_ORE,
            Material.GOLD_ORE,
            Material.DEEPSLATE_GOLD_ORE,
            Material.REDSTONE_ORE,
            Material.DEEPSLATE_REDSTONE_ORE,
            Material.EMERALD_ORE,
            Material.DEEPSLATE_EMERALD_ORE,
            Material.LAPIS_ORE,
            Material.DEEPSLATE_LAPIS_ORE,
            Material.DIAMOND_ORE,
            Material.DEEPSLATE_DIAMOND_ORE,
            Material.RAW_IRON_BLOCK,
            Material.RAW_COPPER_BLOCK,
            Material.RAW_GOLD_BLOCK
    );

    private static final Set<Material> OPEN_FLAME_BLOCKS = EnumSet.of(
            Material.TORCH,
            Material.WALL_TORCH,
            Material.CAMPFIRE,
            Material.SOUL_CAMPFIRE
    );

    private static final Set<Material> STRIPPED_PILLAR_MATERIALS = EnumSet.of(
            Material.STRIPPED_OAK_LOG,
            Material.STRIPPED_SPRUCE_LOG,
            Material.STRIPPED_DARK_OAK_LOG,
            Material.STRIPPED_BIRCH_LOG,
            Material.STRIPPED_JUNGLE_LOG,
            Material.STRIPPED_ACACIA_LOG,
            Material.STRIPPED_MANGROVE_LOG,
            Material.STRIPPED_CHERRY_LOG,
            Material.STRIPPED_OAK_WOOD,
            Material.STRIPPED_SPRUCE_WOOD,
            Material.STRIPPED_DARK_OAK_WOOD,
            Material.STRIPPED_BIRCH_WOOD,
            Material.STRIPPED_JUNGLE_WOOD,
            Material.STRIPPED_ACACIA_WOOD,
            Material.STRIPPED_MANGROVE_WOOD,
            Material.STRIPPED_CHERRY_WOOD,
            Material.STRIPPED_BAMBOO_BLOCK
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final Set<String> ventedChunks = ConcurrentHashMap.newKeySet();
    private final Map<UUID, TremorRecord> playerTremors = new ConcurrentHashMap<>();
    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private BukkitTask lanternTask;

    public RealisticMiningManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
    }

    public void start() {
        registerRecipes();
        if (this.lanternTask != null) {
            this.lanternTask.cancel();
        }
        this.lanternTask = Bukkit.getScheduler().runTaskTimer(
                this.plugin,
                this::tickUndergroundLanternsAndGas,
                LANTERN_CHECK_INTERVAL_TICKS,
                LANTERN_CHECK_INTERVAL_TICKS
        );
    }

    public void shutdown() {
        if (this.lanternTask != null) {
            this.lanternTask.cancel();
            this.lanternTask = null;
        }
        for (NamespacedKey recipeKey : this.registeredRecipes) {
            Bukkit.removeRecipe(recipeKey);
        }
        this.registeredRecipes.clear();
        this.playerTremors.clear();
        this.ventedChunks.clear();
    }

    private void registerRecipes() {
        NamespacedKey lanternKey = new NamespacedKey(this.plugin, "recipe_" + ITEM_OIL_LANTERN);
        Bukkit.removeRecipe(lanternKey);
        ShapelessRecipe oilLanternRecipe = new ShapelessRecipe(lanternKey, createItem(ITEM_OIL_LANTERN, 1));
        oilLanternRecipe.addIngredient(Material.LANTERN);
        oilLanternRecipe.addIngredient(Material.COAL);
        oilLanternRecipe.addIngredient(Material.HONEYCOMB);
        oilLanternRecipe.addIngredient(Material.IRON_NUGGET);
        Bukkit.addRecipe(oilLanternRecipe);
        this.registeredRecipes.add(lanternKey);

        NamespacedKey supportKey = new NamespacedKey(this.plugin, "recipe_" + ITEM_MINE_SUPPORT_BEAM);
        Bukkit.removeRecipe(supportKey);
        ShapedRecipe supportBeamRecipe = new ShapedRecipe(supportKey, createItem(ITEM_MINE_SUPPORT_BEAM, 6));
        supportBeamRecipe.shape(
                "LIL",
                "S S",
                "L L"
        );
        supportBeamRecipe.setIngredient('L', Material.OAK_LOG);
        supportBeamRecipe.setIngredient('S', Material.STICK);
        supportBeamRecipe.setIngredient('I', Material.IRON_NUGGET);
        Bukkit.addRecipe(supportBeamRecipe);
        this.registeredRecipes.add(supportKey);
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) {
            return null;
        }
        int safeAmount = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase()) {
            case ITEM_OIL_LANTERN -> createOilLantern(safeAmount);
            case ITEM_MINE_SUPPORT_BEAM -> createMineSupportBeam(safeAmount);
            default -> null;
        };
    }

    private ItemStack createOilLantern(int amount) {
        ItemStack item = new ItemStack(Material.LANTERN, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Шахтарський Олійний Ліхтар", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));

            List<Component> lore = List.of(
                    Component.text("Герметичний мідно-залізний ліхтар із сіткою Дейві.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.empty(),
                    Component.text("• М'яко освітлює глибокі штольні (Y < 50)", NamedTextColor.YELLOW)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("  при носінні в руці або на панелі швидкого доступу.", NamedTextColor.YELLOW)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("• Синіє при виявленні рудникового газу (Y <= -10),", NamedTextColor.AQUA)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("  попереджаючи про вибухонебезпечний метан.", NamedTextColor.AQUA)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("• ПКМ (крадучись): перевірити повітря та склепіння.", NamedTextColor.DARK_GRAY)
                            .decoration(TextDecoration.ITALIC, false)
            );
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(this.keys.itemId, PersistentDataType.STRING, ITEM_OIL_LANTERN);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack createMineSupportBeam(int amount) {
        ItemStack item = new ItemStack(Material.OAK_FENCE, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Шахтна Підпорка (Кріплення)", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));

            List<Component> lore = List.of(
                    Component.text("Масивна дубова балка, окута залізними скобами.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.empty(),
                    Component.text("• Утримує склепіння шахти в радіусі 6 блоків", NamedTextColor.GREEN)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("  та на 100% захищає гірників від обвалів породи.", NamedTextColor.GREEN)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("• Встановіть у тунелі під час видобутку руди.", NamedTextColor.DARK_GRAY)
                            .decoration(TextDecoration.ITALIC, false)
            );
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(this.keys.itemId, PersistentDataType.STRING, ITEM_MINE_SUPPORT_BEAM);
            item.setItemMeta(meta);
        }
        return item;
    }

    public boolean isCustomItem(ItemStack item, String expectedId) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        String foundId = pdc.get(this.keys.itemId, PersistentDataType.STRING);
        return expectedId.equalsIgnoreCase(foundId);
    }

    private void tickUndergroundLanternsAndGas() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isOnline() || player.isDead() || player.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            World world = player.getWorld();
            if (world.getEnvironment() != World.Environment.NORMAL) {
                continue;
            }
            Location loc = player.getLocation();
            int y = loc.getBlockY();
            if (y >= LANTERN_UNDERGROUND_MAX_Y) {
                continue;
            }

            if (!hasOilLanternEquipped(player)) {
                continue;
            }

            // Grant smooth underground illumination (14 seconds = 280 ticks prevents vanilla Night Vision flashing)
            player.addPotionEffect(new PotionEffect(
                    PotionEffectType.NIGHT_VISION,
                    280,
                    0,
                    true,
                    false,
                    true
            ));

            // Check if the player is inside an unvented deep Firedamp Gas Pocket at Y <= -10
            if (y <= FIREDAMP_MAX_Y && isUnventedFiredampChunk(loc.getChunk())) {
                Location flameLoc = loc.clone().add(0.0, 1.15, 0.0);
                world.spawnParticle(Particle.SOUL_FIRE_FLAME, flameLoc, 10, 0.45, 0.35, 0.45, 0.01);
                world.spawnParticle(Particle.SMOKE, flameLoc, 5, 0.4, 0.3, 0.4, 0.005);
                world.playSound(loc, Sound.BLOCK_FIRE_AMBIENT, 0.45f, 1.65f);

                player.sendActionBar(Component.text(
                        "🕯 Полум'я ліхтаря синіє — у цій жилі скупчився рудниковий газ! Не ставте відкриті смолоскипи!",
                        NamedTextColor.AQUA
                ));
            } else {
                // Subtle warm oil lantern glow
                Location lanternGlow = loc.clone().add(0.0, 1.0, 0.0);
                world.spawnParticle(Particle.FLAME, lanternGlow, 2, 0.2, 0.15, 0.2, 0.002);
            }
        }
    }

    private boolean hasOilLanternEquipped(Player player) {
        PlayerInventory inventory = player.getInventory();
        if (isCustomItem(inventory.getItemInMainHand(), ITEM_OIL_LANTERN)
                || isCustomItem(inventory.getItemInOffHand(), ITEM_OIL_LANTERN)) {
            return true;
        }
        for (int slot = 0; slot <= 8; slot++) {
            if (isCustomItem(inventory.getItem(slot), ITEM_OIL_LANTERN)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Deterministically checks whether a chunk contains an unvented Firedamp Gas Pocket (~15% of deep chunks).
     */
    public boolean isUnventedFiredampChunk(Chunk chunk) {
        if (chunk == null || chunk.getWorld().getEnvironment() != World.Environment.NORMAL) {
            return false;
        }
        String key = getChunkKey(chunk);
        if (this.ventedChunks.contains(key)) {
            return false;
        }
        long chunkX = chunk.getX();
        long chunkZ = chunk.getZ();
        long hash = chunkX * 341873128712L + chunkZ * 132897987541L;
        hash ^= (hash >>> 32);
        hash *= 0x9E3779B97F4A7C15L;
        hash ^= (hash >>> 29);
        int bucket = (int) Math.floorMod(hash, 100L);
        return bucket < 15;
    }

    private String getChunkKey(Chunk chunk) {
        return chunk.getWorld().getUID() + ":" + chunk.getX() + ":" + chunk.getZ();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onOpenFlamePlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        Block placed = event.getBlockPlaced();
        Material type = placed.getType();

        // Provide feedback when placing a Mine Support Beam or wooden fence underground
        if (placed.getY() <= CAVE_IN_MAX_Y && isSupportStructureBlock(type)) {
            if (isCustomItem(event.getItemInHand(), ITEM_MINE_SUPPORT_BEAM)) {
                placed.getWorld().playSound(placed.getLocation(), Sound.BLOCK_WOOD_PLACE, 1.0f, 0.75f);
                placed.getWorld().playSound(placed.getLocation(), Sound.BLOCK_ANVIL_USE, 0.35f, 1.6f);
                player.sendActionBar(Component.text(
                        "🪵 Шахтна підпорка встановлена! Склепіння укріплено в радіусі 6 блоків.",
                        NamedTextColor.GREEN
                ));
            }
            this.playerTremors.remove(player.getUniqueId());
            return;
        }

        // Check for bare open-flame placement inside an unvented Firedamp Gas pocket (Y <= -10)
        if (placed.getY() <= FIREDAMP_MAX_Y
                && OPEN_FLAME_BLOCKS.contains(type)
                && isUnventedFiredampChunk(placed.getChunk())) {
            // Replace the torch/campfire with a brief flash-fire and vent the pocket
            Bukkit.getScheduler().runTask(this.plugin, () -> {
                if (OPEN_FLAME_BLOCKS.contains(placed.getType())) {
                    placed.setType(Material.FIRE, false);
                }
            });
            triggerFiredampFlashFire(player, placed.getLocation().add(0.5, 0.5, 0.5));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlintAndSteelOrLanternInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (item == null || item.getType().isAir()) {
            return;
        }

        // Allow players sneaking and right-clicking with the Oil Lantern to inspect air and ceiling safety
        if (player.isSneaking()
                && (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)
                && isCustomItem(item, ITEM_OIL_LANTERN)) {
            inspectUndergroundConditions(player);
            return;
        }

        // Check for Flint & Steel or Fire Charge ignition inside an unvented Firedamp Gas pocket
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK
                && (item.getType() == Material.FLINT_AND_STEEL || item.getType() == Material.FIRE_CHARGE)) {
            Block clicked = event.getClickedBlock();
            if (clicked != null) {
                Block target = clicked.getRelative(event.getBlockFace());
                if (target.getY() <= FIREDAMP_MAX_Y && isUnventedFiredampChunk(target.getChunk())) {
                    triggerFiredampFlashFire(player, target.getLocation().add(0.5, 0.5, 0.5));
                }
            }
        }
    }

    private void inspectUndergroundConditions(Player player) {
        Location loc = player.getLocation();
        int y = loc.getBlockY();
        player.getWorld().playSound(loc, Sound.BLOCK_LANTERN_HIT, 0.8f, 1.3f);

        if (y >= LANTERN_UNDERGROUND_MAX_Y) {
            player.sendActionBar(Component.text(
                    "🕯 Ви на поверхні (Y=" + y + "). Шахтарський ліхтар працює у штатному режимі.",
                    NamedTextColor.YELLOW
            ));
            return;
        }

        boolean gasPresent = y <= FIREDAMP_MAX_Y && isUnventedFiredampChunk(loc.getChunk());
        boolean supported = isTunnelSupported(loc.getBlock());

        Component gasStatus = gasPresent
                ? Component.text("ГАЗ: Метан виявлено! ", NamedTextColor.AQUA, TextDecoration.BOLD)
                : Component.text("Повітря: Чисте ", NamedTextColor.GREEN);

        Component roofStatus = supported
                ? Component.text("| Склепіння: Укріплене підпорками", NamedTextColor.GREEN)
                : Component.text("| Склепіння: Неукріплене (ризик обвалу)", NamedTextColor.GOLD);

        player.sendActionBar(Component.text("🕯 ", NamedTextColor.GOLD).append(gasStatus).append(roofStatus));
    }

    /**
     * Triggers a Firedamp Flash-Fire at the specified location, briefly igniting nearby air blocks,
     * dealing 6.0 fire damage, playing whoosh/explosion effects, and venting the chunk's gas pocket.
     */
    private void triggerFiredampFlashFire(Player triggerPlayer, Location origin) {
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        // Vent the gas pocket so this chunk is permanently safe afterward
        Chunk chunk = origin.getChunk();
        this.ventedChunks.add(getChunkKey(chunk));

        // Audio and visual flash-fire effects
        world.playSound(origin, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.85f);
        world.playSound(origin, Sound.ITEM_FIRECHARGE_USE, 1.5f, 0.65f);
        world.playSound(origin, Sound.ENTITY_BLAZE_SHOOT, 1.3f, 0.55f);

        world.spawnParticle(Particle.EXPLOSION, origin, 4, 1.2, 0.8, 1.2, 0.05);
        world.spawnParticle(Particle.FLAME, origin, 85, 2.2, 1.4, 2.2, 0.08);
        world.spawnParticle(Particle.SOUL_FIRE_FLAME, origin, 50, 2.0, 1.2, 2.0, 0.06);
        world.spawnParticle(Particle.LARGE_SMOKE, origin, 45, 2.0, 1.2, 2.0, 0.04);
        world.spawnParticle(Particle.LAVA, origin, 18, 1.5, 1.0, 1.5, 0.02);

        // Briefly ignite surrounding air pockets and extinguish them after 45 ticks
        List<Block> flashFireBlocks = new ArrayList<>();
        Block centerBlock = origin.getBlock();
        ThreadLocalRandom random = ThreadLocalRandom.current();

        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx * dx + dy * dy + dz * dz > 6) {
                        continue;
                    }
                    Block candidate = centerBlock.getRelative(dx, dy, dz);
                    if (candidate.getType().isAir() && random.nextDouble() < 0.55) {
                        candidate.setType(Material.FIRE, false);
                        flashFireBlocks.add(candidate);
                    }
                }
            }
        }

        Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            for (Block fireBlock : flashFireBlocks) {
                if (fireBlock.getType() == Material.FIRE) {
                    fireBlock.setType(Material.AIR, false);
                }
            }
        }, 45L);

        // Damage nearby players in the flash-fire radius (6.0 fire damage)
        for (Entity entity : world.getNearbyEntities(origin, 4.5, 3.5, 4.5)) {
            if (entity instanceof Player nearbyPlayer) {
                if (nearbyPlayer.getGameMode() == GameMode.CREATIVE || nearbyPlayer.getGameMode() == GameMode.SPECTATOR) {
                    continue;
                }
                if (!NestoriumKeys.isOwner(nearbyPlayer)) {
                    nearbyPlayer.setFireTicks(Math.max(nearbyPlayer.getFireTicks(), 80));
                    nearbyPlayer.damage(6.0);
                }
                nearbyPlayer.sendActionBar(Component.text(
                        "💥 Спалах рудникового газу! Відкритий вогонь підірвав метан, жила вигоріла!",
                        NamedTextColor.RED
                ));
            }
        }

        if (triggerPlayer != null && triggerPlayer.isOnline()) {
            triggerPlayer.sendMessage(Component.text(
                    "💥 [Шахта] Відкритий вогонь спричинив спалах рудникового газу! Наступного разу використовуйте Шахтарський Олійний Ліхтар.",
                    NamedTextColor.RED
            ));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onUndergroundMineBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        Block broken = event.getBlock();
        World world = broken.getWorld();
        if (world.getEnvironment() != World.Environment.NORMAL) {
            return;
        }
        if (broken.getY() > CAVE_IN_MAX_Y) {
            return;
        }

        Material brokenType = broken.getType();
        boolean isOre = ORE_MATERIALS.contains(brokenType);
        boolean isStone = UNDERGROUND_ROCK_MATERIALS.contains(brokenType);
        if (!isOre && !isStone) {
            return;
        }

        // Verify there is a solid rock ceiling 1..4 blocks above the broken block
        Block ceilingBlock = findSolidCeilingBlock(broken);
        if (ceilingBlock == null) {
            return;
        }

        // Check if the tunnel is supported within a 6-block radius
        if (isTunnelSupported(broken)) {
            return;
        }

        double tremorChance = isOre ? ORE_TREMOR_CHANCE : STONE_TREMOR_CHANCE;
        if (ThreadLocalRandom.current().nextDouble() >= tremorChance) {
            return;
        }

        UUID playerId = player.getUniqueId();
        long now = System.currentTimeMillis();
        TremorRecord previousTremor = this.playerTremors.get(playerId);

        if (previousTremor == null || !previousTremor.isRecentAndNearby(broken.getLocation(), now)) {
            // First tremor: warning audio, dust particles, and ActionBar prompt
            this.playerTremors.put(playerId, new TremorRecord(broken.getLocation(), now));
            triggerCeilingTremorWarning(player, broken, ceilingBlock);
        } else {
            // Second tremor while still unsupported: localized Mine Cave-In!
            this.playerTremors.remove(playerId);
            triggerLocalizedCaveIn(player, broken, ceilingBlock);
        }
    }

    private Block findSolidCeilingBlock(Block brokenBlock) {
        for (int dy = 1; dy <= 4; dy++) {
            Block above = brokenBlock.getRelative(BlockFace.UP, dy);
            Material mat = above.getType();
            if (UNDERGROUND_ROCK_MATERIALS.contains(mat) || ORE_MATERIALS.contains(mat) || mat == Material.GRAVEL) {
                return above;
            }
        }
        return null;
    }

    /**
     * Scans within a 6-block radius for any placed wooden fence, wall, or stripped wood/log pillar.
     */
    public boolean isTunnelSupported(Block center) {
        for (int dx = -SUPPORT_SCAN_RADIUS; dx <= SUPPORT_SCAN_RADIUS; dx++) {
            for (int dy = -3; dy <= 4; dy++) {
                for (int dz = -SUPPORT_SCAN_RADIUS; dz <= SUPPORT_SCAN_RADIUS; dz++) {
                    Block check = center.getRelative(dx, dy, dz);
                    if (isSupportStructureBlock(check.getType())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isSupportStructureBlock(Material material) {
        if (material == null || material.isAir()) {
            return false;
        }
        return Tag.FENCES.isTagged(material)
                || Tag.FENCE_GATES.isTagged(material)
                || Tag.WALLS.isTagged(material)
                || STRIPPED_PILLAR_MATERIALS.contains(material);
    }

    private void triggerCeilingTremorWarning(Player player, Block brokenBlock, Block ceilingBlock) {
        World world = brokenBlock.getWorld();
        Location dustOrigin = ceilingBlock.getLocation().add(0.5, -0.1, 0.5);
        BlockData gravelData = Material.GRAVEL.createBlockData();

        world.playSound(dustOrigin, Sound.BLOCK_DEEPSLATE_BREAK, 1.3f, 0.55f);
        world.playSound(dustOrigin, Sound.ENTITY_IRON_GOLEM_DAMAGE, 0.85f, 0.5f);
        world.playSound(dustOrigin, Sound.BLOCK_GRAVEL_FALL, 1.1f, 0.7f);

        world.spawnParticle(Particle.FALLING_DUST, dustOrigin, 35, 1.2, 0.4, 1.2, 0.02, gravelData);
        world.spawnParticle(Particle.BLOCK, dustOrigin, 25, 0.9, 0.3, 0.9, 0.08, gravelData);
        world.spawnParticle(Particle.SMOKE, dustOrigin, 15, 1.0, 0.3, 1.0, 0.01);

        player.sendActionBar(Component.text(
                "⚠ Склепіння шахти тріщить! Укріпіть тунель дерев'яними підпорками (парканами)!",
                NamedTextColor.GOLD
        ));
    }

    private void triggerLocalizedCaveIn(Player player, Block brokenBlock, Block ceilingBlock) {
        World world = brokenBlock.getWorld();
        Location centerLoc = brokenBlock.getLocation().add(0.5, 0.5, 0.5);
        ThreadLocalRandom random = ThreadLocalRandom.current();

        // Rumbling cave-in audio
        world.playSound(centerLoc, Sound.ENTITY_GENERIC_EXPLODE, 0.85f, 0.5f);
        world.playSound(centerLoc, Sound.BLOCK_DEEPSLATE_BREAK, 1.6f, 0.5f);
        world.playSound(centerLoc, Sound.ENTITY_IRON_GOLEM_DAMAGE, 1.2f, 0.45f);
        world.playSound(centerLoc, Sound.BLOCK_STONE_FALL, 1.5f, 0.6f);

        // Heavy dust clouds
        BlockData gravelData = Material.GRAVEL.createBlockData();
        BlockData deepslateData = Material.COBBLED_DEEPSLATE.createBlockData();
        world.spawnParticle(Particle.FALLING_DUST, centerLoc.clone().add(0, 1.5, 0), 65, 1.6, 0.8, 1.6, 0.04, gravelData);
        world.spawnParticle(Particle.BLOCK, centerLoc.clone().add(0, 1.2, 0), 55, 1.4, 0.7, 1.4, 0.12, deepslateData);
        world.spawnParticle(Particle.LARGE_SMOKE, centerLoc.clone().add(0, 1.0, 0), 30, 1.3, 0.6, 1.3, 0.02);

        boolean deepDeepslate = brokenBlock.getY() < 0;
        int rockCount = random.nextInt(3, 6); // 3 to 5 FallingBlocks

        for (int i = 0; i < rockCount; i++) {
            double offsetX = (i == 0) ? 0.0 : random.nextDouble(-1.25, 1.25);
            double offsetZ = (i == 0) ? 0.0 : random.nextDouble(-1.25, 1.25);
            int offsetY = random.nextInt(1, 4); // 1..3 blocks above the broken block

            Location spawnLoc = findSafeFallingSpawnLocation(brokenBlock, offsetX, offsetY, offsetZ);
            Material fallMaterial = selectCaveInMaterial(deepDeepslate, random);
            BlockData fallData = fallMaterial.createBlockData();

            FallingBlock fallingRock = world.spawn(spawnLoc, FallingBlock.class, fb -> {
                fb.setBlockData(fallData);
                fb.setDropItem(false);
                fb.setHurtEntities(true);
                fb.setDamagePerBlock(2.5f);
                fb.setMaxDamage(10);
                fb.setVelocity(new Vector(
                        random.nextDouble(-0.06, 0.06),
                        -0.18,
                        random.nextDouble(-0.06, 0.06)
                ));
            });
            fallingRock.setCancelDrop(false);
        }

        player.sendActionBar(Component.text(
                "🪨 ОБВАЛ СКЛЕПІННЯ! Неукріплений тунель обвалився — встановіть шахтні підпорки!",
                NamedTextColor.RED
        ));
    }

    private Location findSafeFallingSpawnLocation(Block brokenBlock, double offsetX, int preferredYOffset, double offsetZ) {
        Location base = brokenBlock.getLocation().add(0.5 + offsetX, 0.2, 0.5 + offsetZ);
        for (int dy = preferredYOffset; dy >= 0; dy--) {
            Location candidate = base.clone().add(0.0, dy, 0.0);
            if (candidate.getBlock().isPassable() || dy == 0) {
                return candidate;
            }
        }
        return brokenBlock.getLocation().add(0.5, 0.5, 0.5);
    }

    private Material selectCaveInMaterial(boolean deepDeepslate, ThreadLocalRandom random) {
        int roll = random.nextInt(100);
        if (roll < 35) {
            return Material.GRAVEL;
        }
        return deepDeepslate ? Material.COBBLED_DEEPSLATE : Material.COBBLESTONE;
    }

    private record TremorRecord(Location location, long timestampMs) {
        boolean isRecentAndNearby(Location other, long nowMs) {
            if (other == null || this.location.getWorld() == null || !this.location.getWorld().equals(other.getWorld())) {
                return false;
            }
            if (nowMs - this.timestampMs > TREMOR_EXPIRY_MS) {
                return false;
            }
            return this.location.distanceSquared(other) <= 144.0; // Within 12 blocks
        }
    }
}
