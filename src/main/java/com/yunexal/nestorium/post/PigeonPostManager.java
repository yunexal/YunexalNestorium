package com.yunexal.nestorium.post;

import com.yunexal.nestorium.NestoriumKeys;
import com.yunexal.nestorium.security.SecurityAndOwnerManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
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
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityTameEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.NotNull;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * Реалістична голубина пошта: витратні поштові голуби, голуб'ятні (клітки),
 * прив'язка голуба до клітки, перевірка чистого неба (без урахування листя)
 * та фізичний видимий політ птаха через світ.
 */
public final class PigeonPostManager implements Listener, CommandExecutor, TabCompleter {

    public static final String ID_CARRIER_PIGEON = SecurityAndOwnerManager.ITEM_CARRIER_PIGEON;
    public static final String ID_PIGEON_CAGE = "pigeon_cage";
    private static final String FLIGHT_PARROT_TAG = "__flight_pigeon__";

    private static final int CAGE_SLOTS = 27;
    private static final double FLIGHT_BLOCKS_PER_SEC = 8.0;
    private static final int MIN_FLIGHT_TICKS = 160;  // 8s мінімум — спокійний видимий обліт і посадка
    private static final int MAX_FLIGHT_TICKS = 2400; // 120s максимум для далеких маршрутів

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final SecurityAndOwnerManager securityManager;
    private final File storageFile;

    private final Map<String, PigeonCage> cagesById = new LinkedHashMap<>();
    private final Map<BlockPos, String> cageIdByBlock = new HashMap<>();
    private final Map<UUID, String> primaryCageByOwner = new HashMap<>();
    private final Map<String, UUID> ownerUuidByNameLower = new HashMap<>();
    private final Map<String, UUID> openCageViewer = new HashMap<>();

    private final List<ActiveFlight> activeFlights = new ArrayList<>();
    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Map<UUID, Long> interactDebounce = new HashMap<>();

    private BukkitTask flightTask;

    private record BlockPos(UUID worldId, int x, int y, int z) {
        static BlockPos of(Block block) {
            return new BlockPos(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    private static final class PigeonCage {
        final String id;
        final UUID ownerUuid;
        final String ownerName;
        final UUID worldId;
        final String worldName;
        final int x;
        final int y;
        final int z;
        final List<ItemStack> mailbox = new ArrayList<>(Collections.nCopies(CAGE_SLOTS, null));
        final List<UUID> displayUuids = new ArrayList<>();

        PigeonCage(String id, UUID ownerUuid, String ownerName, UUID worldId, String worldName, int x, int y, int z) {
            this.id = id;
            this.ownerUuid = ownerUuid;
            this.ownerName = ownerName;
            this.worldId = worldId;
            this.worldName = worldName;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        Location baseLocation() {
            World world = Bukkit.getWorld(worldId);
            if (world == null) world = Bukkit.getWorld(worldName);
            return world == null ? null : new Location(world, x, y, z);
        }

        int mailCount() {
            int count = 0;
            for (ItemStack item : mailbox) {
                if (item != null && !item.getType().isAir()) count++;
            }
            return count;
        }
    }

    private static final class CageInventoryHolder implements InventoryHolder {
        final String cageId;
        Inventory inventory;

        CageInventoryHolder(String cageId) {
            this.cageId = cageId;
        }

        @Override
        public @NotNull Inventory getInventory() {
            return inventory;
        }
    }

    private static final class ActiveFlight {
        final UUID flightId = UUID.randomUUID();
        final String senderName;
        final UUID recipientUuid;
        final String recipientName;
        final String destinationCageId;
        final boolean ownerSeal;
        final String message;
        final String coordsText;
        final Location startLoc;
        final Location destLoc;
        final int totalTicks;
        int elapsedTicks = 0;
        boolean delivered = false;
        int lingerTicks = 50;
        UUID parrotUuid;
        boolean parrotKilled = false;
        Location lastKnownPos;

        ActiveFlight(String senderName, UUID recipientUuid, String recipientName, String destinationCageId,
                     boolean ownerSeal, String message, String coordsText, Location startLoc, Location destLoc, int totalTicks) {
            this.senderName = senderName;
            this.recipientUuid = recipientUuid;
            this.recipientName = recipientName;
            this.destinationCageId = destinationCageId;
            this.ownerSeal = ownerSeal;
            this.message = message;
            this.coordsText = coordsText;
            this.startLoc = startLoc.clone();
            this.destLoc = destLoc.clone();
            this.totalTicks = totalTicks;
            this.lastKnownPos = startLoc.clone();
        }
    }

    public PigeonPostManager(JavaPlugin plugin, NestoriumKeys keys, SecurityAndOwnerManager securityManager) {
        this.plugin = plugin;
        this.keys = keys;
        this.securityManager = securityManager;
        this.storageFile = new File(plugin.getDataFolder(), "pigeon_cages.yml");
    }

    public void start() {
        registerRecipes();
        loadCages();
        spawnMissingDisplaysInLoadedChunks();
        this.flightTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickActiveFlights, 1L, 1L);
    }

    public void shutdown() {
        if (flightTask != null) {
            flightTask.cancel();
            flightTask = null;
        }
        // Доставимо активні листи миттєво перед вимкненням сервера, щоб пошта не зникла
        for (ActiveFlight flight : activeFlights) {
            despawnParrot(flight.parrotUuid);
            if (!flight.delivered) {
                deliverPayload(flight);
            }
        }
        activeFlights.clear();
        for (PigeonCage cage : cagesById.values()) {
            removeDisplays(cage);
        }
        openCageViewer.clear();
        interactDebounce.clear();
        saveCages();
        registeredRecipes.forEach(Bukkit::removeRecipe);
        registeredRecipes.clear();
    }

    public List<String> getItemIds() {
        return List.of(ID_CARRIER_PIGEON, ID_PIGEON_CAGE);
    }

    // =========================================================================
    // ПРЕДМЕТИ ТА КРАФТИ
    // =========================================================================

    public ItemStack createItem(String id, int amount) {
        if (id == null) return null;
        int qty = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_CARRIER_PIGEON, "pigeon" -> createCarrierPigeon(qty);
            case ID_PIGEON_CAGE, "dovecote", "cage" -> createPigeonCage(qty);
            default -> null;
        };
    }

    public ItemStack createCarrierPigeon(int amount) {
        ItemStack item = new ItemStack(Material.FEATHER, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Поштовий Голуб", NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            meta.lore(buildPigeonLore(null, null));
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_CARRIER_PIGEON);
            item.setItemMeta(meta);
        }
        return item;
    }

    public ItemStack createPigeonCage(int amount) {
        ItemStack item = new ItemStack(Material.IRON_BARS, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Клітка Поштового Голуба", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            meta.lore(List.of(
                    lore("Домашня голуб'ятня, куди прилітають ваші листи навіть у офлайні.", NamedTextColor.GRAY),
                    lore("▸ Встановіть просто неба (допускається крона дерев / листя)", NamedTextColor.AQUA),
                    lore("▸ ПКМ по клітці — відкрити поштову скриньку", NamedTextColor.YELLOW),
                    lore("▸ Shift + ПКМ з «Поштовим Голубом» — прив'язати голуба до клітки", NamedTextColor.GREEN)
            ));
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_PIGEON_CAGE);
            item.setItemMeta(meta);
        }
        return item;
    }

    private List<Component> buildPigeonLore(String boundOwnerName, String boundWorldAndCoords) {
        List<Component> lines = new ArrayList<>();
        lines.add(lore("Живий навчений птах — фізично летить у небо та витрачається!", NamedTextColor.GRAY));
        if (boundOwnerName != null && !boundOwnerName.isBlank()) {
            lines.add(lore("▸ Прив'язаний до клітки: " + boundOwnerName, NamedTextColor.GREEN));
            if (boundWorldAndCoords != null) {
                lines.add(lore("  (" + boundWorldAndCoords + ")", NamedTextColor.DARK_GRAY));
            }
            lines.add(lore("▸ Використайте: /pigeon home <текст> або /pigeon <гравець> <текст>", NamedTextColor.YELLOW));
        } else {
            lines.add(lore("▸ Використайте: /pigeon <гравець> <текст> (під чистим небом)", NamedTextColor.YELLOW));
            lines.add(lore("▸ Shift + ПКМ по клітці — прив'язати голуба до голуб'ятні", NamedTextColor.AQUA));
        }
        lines.add(lore("▸ Для польоту потрібен Папір або Сувій з сургучем", NamedTextColor.GOLD));
        return lines;
    }

    private void registerRecipes() {
        NamespacedKey pigeonKey = new NamespacedKey(plugin, "recipe_carrier_pigeon");
        Bukkit.removeRecipe(pigeonKey);
        ShapelessRecipe pigeonRecipe = new ShapelessRecipe(pigeonKey, createCarrierPigeon(1));
        pigeonRecipe.addIngredient(Material.FEATHER);
        pigeonRecipe.addIngredient(Material.WHEAT_SEEDS);
        pigeonRecipe.addIngredient(Material.STRING);
        Bukkit.addRecipe(pigeonRecipe);
        registeredRecipes.add(pigeonKey);

        NamespacedKey cageKey = new NamespacedKey(plugin, "recipe_pigeon_cage");
        Bukkit.removeRecipe(cageKey);
        ShapedRecipe cageRecipe = new ShapedRecipe(cageKey, createPigeonCage(1));
        cageRecipe.shape("IHI", "IWI", "PBP");
        cageRecipe.setIngredient('I', Material.IRON_BARS);
        cageRecipe.setIngredient('H', Material.HAY_BLOCK);
        cageRecipe.setIngredient('W', Material.WHEAT_SEEDS);
        cageRecipe.setIngredient('P', Material.OAK_PLANKS);
        cageRecipe.setIngredient('B', Material.BARREL);
        Bukkit.addRecipe(cageRecipe);
        registeredRecipes.add(cageKey);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        Recipe recipe = event.getRecipe();
        NamespacedKey key = (recipe instanceof Keyed k) ? k.getKey() : null;
        if (key != null && registeredRecipes.contains(key)) return;
        for (ItemStack item : event.getInventory().getMatrix()) {
            String id = getCustomItemId(item);
            if (ID_CARRIER_PIGEON.equals(id) || ID_PIGEON_CAGE.equals(id)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    // =========================================================================
    // ВСТАНОВЛЕННЯ, РУЙНУВАННЯ, ЗАХИСТ ТА ІНТЕРФЕЙС КЛІТКИ
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCagePlace(BlockPlaceEvent event) {
        ItemStack handItem = event.getItemInHand();
        if (!ID_PIGEON_CAGE.equals(getCustomItemId(handItem))) return;

        Player player = event.getPlayer();
        Block block = event.getBlockPlaced();
        block.setType(Material.BARREL, false);
        if (block.getBlockData() instanceof Directional dir) {
            dir.setFacing(BlockFace.UP);
            block.setBlockData(dir, false);
        }

        String cageId = UUID.randomUUID().toString().substring(0, 8);
        BlockState state = block.getState();
        if (state instanceof TileState tile) {
            tile.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_PIGEON_CAGE);
            tile.getPersistentDataContainer().set(keys.pigeonCageId, PersistentDataType.STRING, cageId);
            tile.update(true, false);
        }

        PigeonCage cage = new PigeonCage(
                cageId, player.getUniqueId(), player.getName(),
                block.getWorld().getUID(), block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ()
        );
        cagesById.put(cage.id, cage);
        cageIdByBlock.put(BlockPos.of(block), cage.id);
        primaryCageByOwner.put(player.getUniqueId(), cage.id);
        ownerUuidByNameLower.put(player.getName().toLowerCase(Locale.ROOT), player.getUniqueId());
        spawnCageDisplays(cage);
        saveCages();

        block.getWorld().playSound(block.getLocation().add(0.5, 0.8, 0.5), Sound.BLOCK_WOOD_PLACE, 1.0f, 1.1f);
        block.getWorld().playSound(block.getLocation().add(0.5, 0.8, 0.5), Sound.ENTITY_PARROT_AMBIENT, 0.8f, 1.25f);

        Block roof = findSkyObstruction(block.getLocation().add(0.5, 1.0, 0.5));
        if (roof != null) {
            player.sendMessage(Component.text("Увага: над голуб'ятнею перекрите небо (", NamedTextColor.GOLD)
                    .append(Component.text(roof.getType().name() + " на Y=" + roof.getY(), NamedTextColor.YELLOW))
                    .append(Component.text(")! Перенесіть клітку просто неба (листя дерев не заважає).", NamedTextColor.GOLD)));
        } else {
            player.sendMessage(Component.text("Голуб'ятня встановлена та прив'язана до вас! Тепер ви можете приймати листи навіть у офлайні.", NamedTextColor.GREEN));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCageInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        PigeonCage cage = findCageAt(event.getClickedBlock());
        if (cage == null) return;

        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) return;

        Player player = event.getPlayer();
        if (isDebounceActive(player.getUniqueId(), 180L)) return;

        ItemStack held = player.getInventory().getItemInMainHand();
        if (player.isSneaking() && ID_CARRIER_PIGEON.equals(getCustomItemId(held))) {
            bindPigeonToCage(player, held, cage);
            return;
        }
        openCageMailbox(player, cage);
    }

    private void bindPigeonToCage(Player player, ItemStack pigeonStack, PigeonCage cage) {
        ItemMeta meta = pigeonStack.getItemMeta();
        if (meta == null) return;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(keys.pigeonCageId, PersistentDataType.STRING, cage.id);
        pdc.set(keys.pigeonHomeOwner, PersistentDataType.STRING, cage.ownerName + "|" + cage.ownerUuid);
        String coordsLabel = cage.worldName + " " + cage.x + ", " + cage.y + ", " + cage.z;
        meta.lore(buildPigeonLore(cage.ownerName, coordsLabel));
        pigeonStack.setItemMeta(meta);
        player.getInventory().setItemInMainHand(pigeonStack);

        player.playSound(player.getLocation(), Sound.ENTITY_PARROT_AMBIENT, 0.9f, 1.35f);
        player.sendMessage(Component.text("Поштового голуба прив'язано до голуб'ятні гравця ", NamedTextColor.GREEN)
                .append(Component.text(cage.ownerName, NamedTextColor.AQUA))
                .append(Component.text("! У поході запустіть через /pigeon home <текст>.", NamedTextColor.GRAY)));
    }

    private void openCageMailbox(Player player, PigeonCage cage) {
        UUID existingViewer = openCageViewer.get(cage.id);
        if (existingViewer != null && !existingViewer.equals(player.getUniqueId())) {
            Player viewer = Bukkit.getPlayer(existingViewer);
            if (viewer != null && viewer.isOnline() && viewer.getOpenInventory().getTopInventory().getHolder() instanceof CageInventoryHolder) {
                player.sendActionBar(Component.text("Хтось інший зараз оглядає цю голуб'ятню!", NamedTextColor.RED));
                return;
            }
        }
        CageInventoryHolder holder = new CageInventoryHolder(cage.id);
        Inventory inv = Bukkit.createInventory(holder, CAGE_SLOTS,
                Component.text("Голуб'ятня [" + cage.ownerName + "]", NamedTextColor.DARK_AQUA, TextDecoration.BOLD));
        holder.inventory = inv;
        for (int i = 0; i < CAGE_SLOTS; i++) {
            ItemStack item = cage.mailbox.get(i);
            inv.setItem(i, item == null ? null : item.clone());
        }
        openCageViewer.put(cage.id, player.getUniqueId());
        player.openInventory(inv);
        player.playSound(player.getLocation(), Sound.BLOCK_BARREL_OPEN, 0.8f, 1.2f);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMailboxClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof CageInventoryHolder)) return;
        // Дозволяємо вільно забирати листи; при кліку в порожні слоти голуб'ятні блокуємо сторонні блоки/обладнання
        Inventory clicked = event.getClickedInventory();
        if (clicked != null && clicked.getHolder() instanceof CageInventoryHolder) {
            ItemStack cursor = event.getCursor();
            if (cursor != null && !cursor.getType().isAir() && !isPigeonMailboxAllowed(cursor)) {
                event.setCancelled(true);
                if (event.getWhoClicked() instanceof Player p) {
                    p.sendActionBar(Component.text("У голуб'ятні зберігаються лише листи, сувої та голуби!", NamedTextColor.RED));
                }
            }
        } else if (event.isShiftClick()) {
            ItemStack current = event.getCurrentItem();
            if (current != null && !current.getType().isAir() && !isPigeonMailboxAllowed(current)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMailboxDrag(InventoryDragEvent event) {
        if (!(event.getInventory().getHolder() instanceof CageInventoryHolder)) return;
        ItemStack oldCursor = event.getOldCursor();
        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < CAGE_SLOTS && oldCursor != null && !oldCursor.getType().isAir() && !isPigeonMailboxAllowed(oldCursor)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onMailboxClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof CageInventoryHolder holder)) return;
        PigeonCage cage = cagesById.get(holder.cageId);
        openCageViewer.remove(holder.cageId);
        if (cage == null) return;

        Inventory inv = event.getInventory();
        for (int i = 0; i < CAGE_SLOTS; i++) {
            ItemStack item = inv.getItem(i);
            cage.mailbox.set(i, (item == null || item.getType().isAir()) ? null : item.clone());
        }
        updateCageHologram(cage);
        saveCages();
        if (event.getPlayer() instanceof Player player) {
            player.playSound(player.getLocation(), Sound.BLOCK_BARREL_CLOSE, 0.8f, 1.2f);
        }
    }

    private boolean isPigeonMailboxAllowed(ItemStack item) {
        if (item == null || item.getType().isAir()) return true;
        String id = getCustomItemId(item);
        return ID_CARRIER_PIGEON.equals(id)
                || SecurityAndOwnerManager.ITEM_WAX_SCROLL.equals(id)
                || item.getType() == Material.PAPER;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCageBreak(BlockBreakEvent event) {
        PigeonCage cage = findCageAt(event.getBlock());
        if (cage == null) return;
        event.setDropItems(false);
        boolean dropCageItem = event.getPlayer().getGameMode() != GameMode.CREATIVE;
        destroyCageAndDrop(cage, event.getBlock().getLocation().add(0.5, 0.5, 0.5), dropCageItem);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCageExplode(EntityExplodeEvent event) {
        handleExplosionBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        handleExplosionBlocks(event.blockList());
    }

    private void handleExplosionBlocks(List<Block> blocks) {
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block b = it.next();
            PigeonCage cage = findCageAt(b);
            if (cage != null) {
                it.remove();
                b.setType(Material.AIR);
                destroyCageAndDrop(cage, b.getLocation().add(0.5, 0.5, 0.5), true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (isCageInventory(event.getSource()) || isCageInventory(event.getDestination())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block b : event.getBlocks()) {
            if (findCageAt(b) != null) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block b : event.getBlocks()) {
            if (findCageAt(b) != null) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        UUID worldId = chunk.getWorld().getUID();
        int cx = chunk.getX(), cz = chunk.getZ();
        for (PigeonCage cage : cagesById.values()) {
            if (cage.worldId.equals(worldId) && (cage.x >> 4) == cx && (cage.z >> 4) == cz) {
                ensureCageDisplaysLoaded(cage);
            }
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        ownerUuidByNameLower.put(player.getName().toLowerCase(Locale.ROOT), player.getUniqueId());
        String cageId = primaryCageByOwner.get(player.getUniqueId());
        PigeonCage cage = cageId != null ? cagesById.get(cageId) : null;
        if (cage != null && cage.mailCount() > 0) {
            player.sendMessage(Component.text("У вашій голуб'ятні (" + cage.x + ", " + cage.y + ", " + cage.z
                    + ") чекають листи: " + cage.mailCount() + " шт.!", NamedTextColor.AQUA));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFlightPigeonDamage(EntityDamageEvent event) {
        if (!isFlightPigeon(event.getEntity())) return;
        event.setCancelled(true);
        if (event instanceof EntityDamageByEntityEvent edbe
                && edbe.getDamager() instanceof AbstractArrow arrow
                && arrow.getShooter() instanceof Player hunter
                && hunter.getGameMode() != GameMode.CREATIVE) {
            ActiveFlight flight = findActiveFlightByParrot(event.getEntity().getUniqueId());
            if (flight != null && !flight.parrotKilled && !flight.delivered) {
                interceptFlightPigeon(flight, hunter, event.getEntity().getLocation());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlightPigeonProjectileHit(ProjectileHitEvent event) {
        if (!(event.getEntity() instanceof AbstractArrow arrow)) return;
        if (!(arrow.getShooter() instanceof Player hunter) || hunter.getGameMode() == GameMode.CREATIVE) return;
        Entity hit = event.getHitEntity();
        if (hit == null || !isFlightPigeon(hit)) return;
        ActiveFlight flight = findActiveFlightByParrot(hit.getUniqueId());
        if (flight != null && !flight.parrotKilled && !flight.delivered) {
            interceptFlightPigeon(flight, hunter, hit.getLocation());
            arrow.remove();
        }
    }

    public boolean interceptNearestPigeon(Player hunter, double radius) {
        if (hunter == null || hunter.getWorld() == null) return false;
        double maxSq = radius * radius;
        ActiveFlight best = null;
        double bestDistSq = Double.MAX_VALUE;
        Location bestLoc = null;
        Location hunterLoc = hunter.getLocation();

        for (ActiveFlight flight : new ArrayList<>(activeFlights)) {
            if (flight.parrotKilled || flight.delivered) continue;
            Location pos = flight.lastKnownPos;
            if (flight.parrotUuid != null && Bukkit.getEntity(flight.parrotUuid) instanceof Entity e && e.isValid()) {
                pos = e.getLocation();
            }
            if (pos == null || pos.getWorld() == null || !pos.getWorld().equals(hunterLoc.getWorld())) continue;
            double dSq = pos.distanceSquared(hunterLoc);
            if (dSq <= maxSq && dSq < bestDistSq) {
                bestDistSq = dSq;
                best = flight;
                bestLoc = pos.clone();
            }
        }
        if (best == null) return false;
        interceptFlightPigeon(best, hunter, bestLoc);
        return true;
    }

    private ActiveFlight findActiveFlightByParrot(UUID parrotUuid) {
        for (ActiveFlight flight : activeFlights) {
            if (parrotUuid.equals(flight.parrotUuid)) return flight;
        }
        return null;
    }

    private void interceptFlightPigeon(ActiveFlight flight, Player hunter, Location dropLoc) {
        if (flight.parrotKilled || flight.delivered) return;
        flight.parrotKilled = true;
        flight.delivered = true;
        flight.lingerTicks = 0;
        UUID oldParrotId = flight.parrotUuid;
        flight.parrotUuid = null;
        despawnParrot(oldParrotId);
        activeFlights.remove(flight);

        Location targetDrop = (dropLoc != null && dropLoc.getWorld() != null) ? dropLoc : hunter.getLocation();
        World w = targetDrop.getWorld();

        ItemStack intercepted = new ItemStack(Material.PAPER, 1);
        ItemMeta meta = intercepted.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Перехоплене Послання", NamedTextColor.RED, TextDecoration.BOLD)
                    .decoration(TextDecoration.ITALIC, false));
            List<Component> lores = new ArrayList<>();
            lores.add(lore("Відправник: " + flight.senderName, NamedTextColor.GRAY));
            lores.add(lore("Отримувач: " + flight.recipientName, NamedTextColor.GRAY));
            if (flight.ownerSeal) {
                lores.add(lore("Сургучна печатка Короля (зламана)", NamedTextColor.GOLD));
            }
            if (flight.coordsText != null) {
                lores.add(lore("Координати відправника: " + flight.coordsText, NamedTextColor.YELLOW));
            }
            lores.add(lore("Текст: \"" + flight.message + "\"", NamedTextColor.WHITE));
            meta.lore(lores);
            intercepted.setItemMeta(meta);
        }

        if (w != null) {
            w.dropItemNaturally(targetDrop, intercepted);
            w.playSound(targetDrop, Sound.ENTITY_PARROT_HURT, 1.0f, 1.1f);
            w.spawnParticle(Particle.CRIT, targetDrop, 16, 0.35, 0.35, 0.35, 0.08);
        }

        hunter.sendMessage(Component.text("[Перехоплення!] ", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text("Збито поштового голуба від " + flight.senderName
                        + " до " + flight.recipientName + "! Папір упав на землю.", NamedTextColor.YELLOW)));
        Player senderPlayer = Bukkit.getPlayerExact(flight.senderName);
        if (senderPlayer != null && senderPlayer.isOnline()) {
            senderPlayer.sendMessage(Component.text("Ваш поштовий голуб не долетів до цілі — його перехопили в небі!",
                    NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFlightPigeonDeath(EntityDeathEvent event) {
        if (!isFlightPigeon(event.getEntity())) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
        UUID deadId = event.getEntity().getUniqueId();
        for (ActiveFlight flight : activeFlights) {
            if (deadId.equals(flight.parrotUuid)) {
                flight.parrotKilled = true;
                flight.parrotUuid = null;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFlightPigeonDrop(EntityDropItemEvent event) {
        if (isFlightPigeon(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFlightPigeonInteract(PlayerInteractEntityEvent event) {
        if (isFlightPigeon(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFlightPigeonTame(EntityTameEvent event) {
        if (isFlightPigeon(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    private boolean isFlightPigeon(Entity entity) {
        if (!(entity instanceof Parrot)) return false;
        return FLIGHT_PARROT_TAG.equals(
                entity.getPersistentDataContainer().get(keys.pigeonCageId, PersistentDataType.STRING));
    }

    // =========================================================================
    // КОМАНДА /pigeon ТА ФІЗИЧНИЙ ПОЛІТ ГОЛУБА ДО КЛІТКИ
    // =========================================================================

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Команда доступна лише гравцям.");
            return true;
        }
        handlePigeonCommand(player, args);
        return true;
    }

    private void handlePigeonCommand(Player sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Component.text("Використання: /pigeon <гравець|home> <текст> (можна додати #gps)", NamedTextColor.YELLOW));
            return;
        }
        if (isPlayerShackled(sender)) {
            sender.sendMessage(Component.text("Ви закуті в кайдани і не можете відправляти голубів!", NamedTextColor.RED));
            return;
        }

        // 1. Чисте небо над відправником (не враховуючи листя дерев, ліани тощо)
        Block skyBlocker = findSkyObstruction(sender.getEyeLocation().add(0, 0.6, 0));
        if (skyBlocker != null) {
            sender.sendMessage(Component.text("Над вами немає чистого неба (перекриває "
                    + skyBlocker.getType().name() + " на Y=" + skyBlocker.getY()
                    + ")! Вийдіть на відкрите місце (листя дерев не заважає).", NamedTextColor.RED));
            return;
        }

        // 2. Вибір та перевірка адресата/клітки
        boolean sendHome = "home".equalsIgnoreCase(args[0]) || "*".equals(args[0]);
        ItemStack preferredPigeon = findCandidatePigeon(sender, sendHome ? null : args[0]);
        if (sender.getGameMode() != GameMode.CREATIVE && preferredPigeon == null) {
            sender.sendMessage(Component.text("У вас немає «Поштового Голуба»! Скрафтіть або візьміть із голуб'ятні.", NamedTextColor.RED));
            return;
        }

        PigeonCage destinationCage = resolveDestinationCage(sender, args[0], sendHome, preferredPigeon);
        Player onlineTarget = sendHome ? null : Bukkit.getPlayerExact(args[0]);
        if (onlineTarget == null && !sendHome) onlineTarget = Bukkit.getPlayer(args[0]);

        String recipientName;
        UUID recipientUuid;
        Location destLoc;

        if (destinationCage != null) {
            Location cageBase = destinationCage.baseLocation();
            if (cageBase == null || findCageAt(cageBase.getBlock()) == null) {
                sender.sendMessage(Component.text("Голуб'ятню адресата зруйновано або вона в недоступному світі!", NamedTextColor.RED));
                return;
            }
            Block cageRoof = findSkyObstruction(cageBase.clone().add(0.5, 1.0, 0.5));
            if (cageRoof != null) {
                sender.sendMessage(Component.text("Голуб'ятня гравця " + destinationCage.ownerName
                        + " перекрита дахом (" + cageRoof.getType().name() + ") — голуб не може туди сісти!", NamedTextColor.RED));
                return;
            }
            recipientName = destinationCage.ownerName;
            recipientUuid = destinationCage.ownerUuid;
            destLoc = cageBase.clone().add(0.5, 1.35, 0.5);
        } else {
            if (sendHome) {
                sender.sendMessage(Component.text("Тримайте прив'язаного до клітки голуба (Shift+ПКМ по клітці) або вкажіть нік гравця!", NamedTextColor.RED));
                return;
            }
            if (onlineTarget == null || !onlineTarget.isOnline()) {
                sender.sendMessage(Component.text("Гравець «" + args[0] + "» офлайн і не має встановленої голуб'ятні!", NamedTextColor.RED));
                return;
            }
            recipientName = onlineTarget.getName();
            recipientUuid = onlineTarget.getUniqueId();
            destLoc = onlineTarget.getLocation().add(0, 1.8, 0);
        }

        // 3. Перевірка та списання витратних матеріалів (Голуб + Папір/Сувій)
        boolean creative = sender.getGameMode() == GameMode.CREATIVE;
        if (!creative) {
            if (!hasPaperOrScroll(sender.getInventory())) {
                sender.sendMessage(Component.text("Для листа потрібен Папір або «Сувій з сургучем» (і 1x Поштовий Голуб)!", NamedTextColor.RED));
                return;
            }
            if (!consumeSelectedPigeonAndPaper(sender, preferredPigeon)) {
                sender.sendMessage(Component.text("Не вдалося спорядити голуба — перевірте наявність голуба й паперу!", NamedTextColor.RED));
                return;
            }
        }

        // 4. Формування тексту та запуск фізичного видимого польоту
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
            if (i > 1) sb.append(' ');
            sb.append(args[i]);
        }
        String rawMsg = sb.toString();
        boolean includeCoords = rawMsg.contains("#gps") || rawMsg.contains("[coords]");
        String cleanMsg = rawMsg.replace("#gps", "").replace("[coords]", "").trim();
        if (cleanMsg.isEmpty()) cleanMsg = "Послання без тексту.";

        Location sLoc = sender.getLocation();
        String coordsText = includeCoords
                ? sLoc.getBlockX() + ", " + sLoc.getBlockY() + ", " + sLoc.getBlockZ() + " (" + sLoc.getWorld().getName() + ")"
                : null;

        Location launchLoc = sender.getEyeLocation().add(0, 0.55, 0);
        double distance = launchLoc.getWorld().equals(destLoc.getWorld()) ? launchLoc.distance(destLoc) : 600.0;
        int totalTicks = (int) Math.max(MIN_FLIGHT_TICKS, Math.min(MAX_FLIGHT_TICKS, Math.round((distance / FLIGHT_BLOCKS_PER_SEC) * 20.0)));
        boolean isOwner = NestoriumKeys.isOwner(sender);

        ActiveFlight flight = new ActiveFlight(
                sender.getName(), recipientUuid, recipientName,
                destinationCage != null ? destinationCage.id : null,
                isOwner, cleanMsg, coordsText, launchLoc, destLoc, totalTicks
        );
        spawnOrSyncParrot(flight, launchLoc, destLoc.toVector().subtract(launchLoc.toVector()));
        activeFlights.add(flight);

        World sw = launchLoc.getWorld();
        sw.playSound(launchLoc, Sound.ENTITY_PARROT_FLY, 1.3f, 1.1f);
        sw.playSound(launchLoc, Sound.ITEM_BOOK_PAGE_TURN, 1.0f, 1.0f);
        sw.spawnParticle(Particle.CLOUD, launchLoc, 16, 0.25, 0.25, 0.25, 0.04);

        sender.sendMessage(Component.text("Поштовий голуб злетів у небо до ", NamedTextColor.AQUA)
                .append(Component.text(recipientName, NamedTextColor.YELLOW))
                .append(Component.text(destinationCage != null
                        ? " (прямує до голуб'ятні, ~" + Math.round(totalTicks / 20.0) + " с)."
                        : " (клітка не встановлена — летить до отримувача, ~" + Math.round(totalTicks / 20.0) + " с).", NamedTextColor.GRAY)));
    }

    private PigeonCage resolveDestinationCage(Player sender, String targetArg, boolean sendHome, ItemStack pigeon) {
        if (pigeon != null && pigeon.hasItemMeta()) {
            String boundCageId = pigeon.getItemMeta().getPersistentDataContainer().get(keys.pigeonCageId, PersistentDataType.STRING);
            if (boundCageId != null) {
                PigeonCage boundCage = cagesById.get(boundCageId);
                if (boundCage != null && (sendHome || boundCage.ownerName.equalsIgnoreCase(targetArg))) {
                    return boundCage;
                }
            }
        }
        if (sendHome) {
            String ownCageId = primaryCageByOwner.get(sender.getUniqueId());
            return ownCageId != null ? cagesById.get(ownCageId) : null;
        }
        Player online = Bukkit.getPlayerExact(targetArg);
        if (online == null) online = Bukkit.getPlayer(targetArg);
        UUID targetUuid = online != null ? online.getUniqueId() : ownerUuidByNameLower.get(targetArg.toLowerCase(Locale.ROOT));
        if (targetUuid == null) {
            for (PigeonCage c : cagesById.values()) {
                if (c.ownerName.equalsIgnoreCase(targetArg)) {
                    targetUuid = c.ownerUuid;
                    break;
                }
            }
        }
        if (targetUuid == null) return null;
        String cageId = primaryCageByOwner.get(targetUuid);
        return cageId != null ? cagesById.get(cageId) : null;
    }

    private void tickActiveFlights() {
        Iterator<ActiveFlight> it = activeFlights.iterator();
        while (it.hasNext()) {
            ActiveFlight flight = it.next();
            if (!flight.delivered) {
                flight.elapsedTicks += 1;
                double t = Math.min(1.0, flight.elapsedTicks / (double) flight.totalTicks);

                // Оновлюємо ціль, якщо летить напряму до живого онлайн-гравця без клітки
                if (flight.destinationCageId == null) {
                    Player recipient = Bukkit.getPlayer(flight.recipientUuid);
                    if (recipient != null && recipient.isOnline() && recipient.getWorld().equals(flight.destLoc.getWorld())) {
                        Location live = recipient.getLocation().add(0, 1.85, 0);
                        flight.destLoc.setX(live.getX());
                        flight.destLoc.setY(live.getY());
                        flight.destLoc.setZ(live.getZ());
                    }
                }

                Location pos = computeFlightPosition(flight.startLoc, flight.destLoc, t);
                Vector tangent = pos.toVector().subtract(flight.lastKnownPos.toVector());
                flight.lastKnownPos = pos.clone();

                if (flight.startLoc.getWorld().equals(flight.destLoc.getWorld())) {
                    syncFlightParrot(flight, pos, tangent, flight.elapsedTicks);
                }

                if (t >= 1.0) {
                    flight.delivered = true;
                    deliverPayload(flight);
                }
            } else {
                flight.lingerTicks -= 1;
                if (flight.lingerTicks <= 0) {
                    despawnParrot(flight.parrotUuid);
                    it.remove();
                }
            }
        }
    }

    private Location computeFlightPosition(Location start, Location end, double t) {
        double smoothT = t * t * (3.0 - 2.0 * t);
        if (!start.getWorld().equals(end.getWorld())) {
            return t < 0.5 ? start.clone().add(0, t * 24.0, 0) : end.clone().add(0, (1.0 - t) * 24.0, 0);
        }
        double dx = end.getX() - start.getX();
        double dz = end.getZ() - start.getZ();
        double horizDist = Math.hypot(dx, dz);

        double x = start.getX() + dx * smoothT;
        double z = start.getZ() + dz * smoothT;
        // На дуже малій дистанції птах описує плавне коло в небі замість стрибка вгору-вниз на місці
        if (horizDist < 18.0) {
            double orbitScale = (1.0 - Math.min(1.0, horizDist / 18.0)) * Math.sin(t * Math.PI);
            double orbitRadius = 5.5 * orbitScale;
            double angle = t * Math.PI * 2.0;
            x += Math.cos(angle) * orbitRadius;
            z += Math.sin(angle) * orbitRadius;
        }

        double linearY = start.getY() + (end.getY() - start.getY()) * smoothT;
        double cruiseLift = 5.0 + Math.min(11.0, horizDist * 0.055);
        double yArc = Math.sin(t * Math.PI) * cruiseLift;
        double wingBob = (t > 0.10 && t < 0.90) ? Math.sin(t * 22.0) * 0.25 : 0.0;

        Location pt = new Location(start.getWorld(), x, linearY + yArc + wingBob, z);
        if (pt.getWorld().isChunkLoaded(pt.getBlockX() >> 4, pt.getBlockZ() >> 4)) {
            int groundY = pt.getWorld().getHighestBlockYAt(pt.getBlockX(), pt.getBlockZ(), HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (t > 0.12 && t < 0.88 && pt.getY() < groundY + 5.0) {
                pt.setY(groundY + 5.0);
            }
        }
        return pt;
    }

    private void syncFlightParrot(ActiveFlight flight, Location pos, Vector dir, int tickCount) {
        World w = pos.getWorld();
        if (w == null) return;
        boolean chunkLoaded = w.isChunkLoaded(pos.getBlockX() >> 4, pos.getBlockZ() >> 4);
        if (!chunkLoaded) {
            despawnParrot(flight.parrotUuid);
            flight.parrotUuid = null;
            return;
        }
        Location oriented = pos.clone();
        if (dir.lengthSquared() > 0.00005) {
            oriented.setDirection(dir.normalize());
        }
        Parrot parrot = spawnOrSyncParrot(flight, oriented, dir);
        if (parrot != null) {
            parrot.teleport(oriented);
        }
        if (tickCount % 6 == 0) {
            w.spawnParticle(Particle.CLOUD, pos, 1, 0.05, 0.05, 0.05, 0.004);
            w.spawnParticle(Particle.WHITE_ASH, pos, 2, 0.10, 0.08, 0.10, 0.008);
        }
        if (tickCount % 22 == 0) {
            w.playSound(pos, Sound.ENTITY_PARROT_FLY, 0.65f, 1.0f);
        }
    }

    private Parrot spawnOrSyncParrot(ActiveFlight flight, Location loc, Vector dir) {
        if (flight.parrotKilled) return null;
        if (flight.parrotUuid != null && Bukkit.getEntity(flight.parrotUuid) instanceof Parrot existing && existing.isValid()) {
            return existing;
        }
        World w = loc.getWorld();
        if (w == null || !w.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) return null;
        Location spawnLoc = loc.clone();
        if (dir != null && dir.lengthSquared() > 0.0001) spawnLoc.setDirection(dir.normalize());

        Parrot parrot = w.spawn(spawnLoc, Parrot.class, p -> {
            p.setVariant(flight.ownerSeal ? Parrot.Variant.BLUE : Parrot.Variant.GRAY);
            p.setAdult();
            p.setAI(false);
            p.setGravity(false);
            p.setInvulnerable(false);
            p.setSilent(true);
            p.setCollidable(false);
            p.setPersistent(false);
            p.getPersistentDataContainer().set(keys.pigeonCageId, PersistentDataType.STRING, FLIGHT_PARROT_TAG);
            p.customName(Component.text(flight.ownerSeal ? "Королівський голуб" : "Поштовий голуб",
                    flight.ownerSeal ? NamedTextColor.GOLD : NamedTextColor.AQUA));
            p.setCustomNameVisible(true);
        });
        flight.parrotUuid = parrot.getUniqueId();
        return parrot;
    }

    private void despawnParrot(UUID parrotUuid) {
        if (parrotUuid != null && Bukkit.getEntity(parrotUuid) instanceof Entity e) {
            e.remove();
        }
    }

    private void deliverPayload(ActiveFlight flight) {
        ItemStack letter = securityManager.createSealedScrollLetter(
                flight.senderName, flight.recipientName, flight.message, flight.coordsText, flight.ownerSeal);

        PigeonCage cage = flight.destinationCageId != null ? cagesById.get(flight.destinationCageId) : null;
        boolean putInCage = cage != null && insertIntoCageMailbox(cage, letter);

        Player recipient = Bukkit.getPlayer(flight.recipientUuid);
        if (!putInCage && recipient != null && recipient.isOnline()) {
            Map<Integer, ItemStack> left = recipient.getInventory().addItem(letter);
            for (ItemStack drop : left.values()) {
                recipient.getWorld().dropItemNaturally(recipient.getLocation(), drop);
            }
            notifyRecipient(recipient, flight, false, null);
        } else if (putInCage) {
            saveCages();
            updateCageHologram(cage);
            Location cLoc = cage.baseLocation();
            if (cLoc != null && cLoc.getWorld().isChunkLoaded(cage.x >> 4, cage.z >> 4)) {
                cLoc.getWorld().playSound(cLoc.clone().add(0.5, 1.3, 0.5), Sound.ENTITY_PARROT_FLY, 1.2f, 1.0f);
                cLoc.getWorld().spawnParticle(Particle.CLOUD, cLoc.clone().add(0.5, 1.4, 0.5), 14, 0.25, 0.25, 0.25, 0.03);
            }
            if (recipient != null && recipient.isOnline()) {
                notifyRecipient(recipient, flight, true, cage);
            }
        }
    }

    private void notifyRecipient(Player recipient, ActiveFlight flight, boolean inCage, PigeonCage cage) {
        Location rLoc = recipient.getLocation();
        recipient.playSound(rLoc, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
        if (inCage && cage != null) {
            recipient.sendMessage(Component.text(
                    (flight.ownerSeal ? "Прибув Королівський Голуб із Сургучним Указом від " : "Прилетів поштовий голуб від ")
                            + flight.senderName + "! Лист покладено у вашу голуб'ятню ("
                            + cage.x + ", " + cage.y + ", " + cage.z + ").",
                    flight.ownerSeal ? NamedTextColor.RED : NamedTextColor.AQUA));
        } else {
            recipient.sendMessage(Component.text(
                    (flight.ownerSeal ? "Прибув Королівський Голуб із Сургучним Указом від " : "До вас прилетів поштовий голуб від ")
                            + flight.senderName + "!",
                    flight.ownerSeal ? NamedTextColor.RED : NamedTextColor.AQUA));
        }
    }

    private boolean insertIntoCageMailbox(PigeonCage cage, ItemStack letter) {
        for (int i = 0; i < CAGE_SLOTS; i++) {
            if (cage.mailbox.get(i) == null) {
                cage.mailbox.set(i, letter.clone());
                // Оновимо відкритий інвентар, якщо власник зараз дивиться в клітку
                UUID viewerId = openCageViewer.get(cage.id);
                if (viewerId != null) {
                    Player viewer = Bukkit.getPlayer(viewerId);
                    if (viewer != null && viewer.getOpenInventory().getTopInventory().getHolder() instanceof CageInventoryHolder) {
                        viewer.getOpenInventory().getTopInventory().setItem(i, letter.clone());
                    }
                }
                return true;
            }
        }
        return false;
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            Set<String> candidates = new LinkedHashSet<>();
            candidates.add("home");
            for (Player p : Bukkit.getOnlinePlayers()) candidates.add(p.getName());
            for (PigeonCage c : cagesById.values()) candidates.add(c.ownerName);
            List<String> out = new ArrayList<>();
            for (String s : candidates) {
                if (s.toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(s);
            }
            return out;
        }
        if (args.length == 2) return List.of("<повідомлення>", "#gps");
        return Collections.emptyList();
    }

    // =========================================================================
    // ПЕРЕВІРКА НЕБА (ЛИСТЯ І ТД ПРОЗОРІ ДЛЯ ПТАХА) ТА ВИТРАТА ПРЕДМЕТІВ
    // =========================================================================

    private Block findSkyObstruction(Location origin) {
        World world = origin.getWorld();
        if (world == null || world.getEnvironment() != World.Environment.NORMAL) {
            return origin.getBlock();
        }
        int x = origin.getBlockX();
        int z = origin.getBlockZ();
        int startY = Math.max(world.getMinHeight(), origin.getBlockY());
        int maxY = world.getMaxHeight() - 1;
        for (int y = startY; y <= maxY; y++) {
            Block b = world.getBlockAt(x, y, z);
            if (!isSkyTransparentForPigeon(b)) {
                return b;
            }
        }
        return null;
    }

    private boolean isSkyTransparentForPigeon(Block block) {
        Material type = block.getType();
        if (block.isEmpty() || block.isPassable()) return true;
        if (Tag.LEAVES.isTagged(type) || Tag.SAPLINGS.isTagged(type) || Tag.FLOWERS.isTagged(type)) return true;
        return type == Material.VINE || type == Material.WEEPING_VINES || type == Material.WEEPING_VINES_PLANT
                || type == Material.TWISTING_VINES || type == Material.TWISTING_VINES_PLANT
                || type == Material.GLOW_LICHEN || type == Material.HANGING_ROOTS
                || type == Material.SPORE_BLOSSOM || type == Material.MOSS_CARPET
                || type == Material.COBWEB || type == Material.SNOW;
    }

    private ItemStack findCandidatePigeon(Player player, String targetName) {
        PlayerInventory inv = player.getInventory();
        ItemStack main = inv.getItemInMainHand();
        if (ID_CARRIER_PIGEON.equals(getCustomItemId(main))) return main;
        ItemStack off = inv.getItemInOffHand();
        if (ID_CARRIER_PIGEON.equals(getCustomItemId(off))) return off;

        ItemStack anyPigeon = null;
        for (ItemStack item : inv.getContents()) {
            if (!ID_CARRIER_PIGEON.equals(getCustomItemId(item))) continue;
            if (anyPigeon == null) anyPigeon = item;
            if (targetName != null && item.hasItemMeta()) {
                String homeInfo = item.getItemMeta().getPersistentDataContainer().get(keys.pigeonHomeOwner, PersistentDataType.STRING);
                if (homeInfo != null && homeInfo.toLowerCase(Locale.ROOT).startsWith(targetName.toLowerCase(Locale.ROOT) + "|")) {
                    return item;
                }
            }
        }
        return anyPigeon;
    }

    private boolean hasPaperOrScroll(PlayerInventory inv) {
        for (ItemStack item : inv.getContents()) {
            if (item == null || item.getType().isAir()) continue;
            String id = getCustomItemId(item);
            if (SecurityAndOwnerManager.ITEM_WAX_SCROLL.equals(id) || (id == null && item.getType() == Material.PAPER)) {
                return true;
            }
        }
        return false;
    }

    private boolean consumeSelectedPigeonAndPaper(Player player, ItemStack preferredPigeon) {
        if (preferredPigeon == null || preferredPigeon.getAmount() <= 0) return false;
        PlayerInventory inv = player.getInventory();

        // Спочатку пріоритет сувою з сургучем, інакше звичайний папір
        ItemStack paperSlotItem = null;
        for (ItemStack item : inv.getContents()) {
            if (item == null || item.getType().isAir()) continue;
            if (SecurityAndOwnerManager.ITEM_WAX_SCROLL.equals(getCustomItemId(item))) {
                paperSlotItem = item;
                break;
            }
        }
        if (paperSlotItem == null) {
            for (ItemStack item : inv.getContents()) {
                if (item != null && !item.getType().isAir() && getCustomItemId(item) == null && item.getType() == Material.PAPER) {
                    paperSlotItem = item;
                    break;
                }
            }
        }
        if (paperSlotItem == null) return false;

        preferredPigeon.setAmount(preferredPigeon.getAmount() - 1);
        paperSlotItem.setAmount(paperSlotItem.getAmount() - 1);
        return true;
    }

    // =========================================================================
    // 3D ВІЗУАЛ КЛІТКИ (BLOCKDISPLAY + TEXTDISPLAY) ТА YAML ПЕРСИСТЕНТНІСТЬ
    // =========================================================================

    private void spawnCageDisplays(PigeonCage cage) {
        Location base = cage.baseLocation();
        if (base == null) return;
        World world = base.getWorld();
        if (!world.isChunkLoaded(cage.x >> 4, cage.z >> 4)) return;

        removeDisplays(cage);
        cleanOrphanedDisplays(world, base, cage.id);

        BlockData barsData = Material.IRON_BARS.createBlockData();
        BlockData hayData = Material.HAY_BLOCK.createBlockData();
        BlockData roofData = Material.DARK_OAK_SLAB.createBlockData();
        BlockData perchData = Material.OAK_FENCE.createBlockData();

        cage.displayUuids.add(spawnPart(world, base.clone().add(0.09, 1.0, 0.09), barsData, 0.82f, 0.72f, 0.82f, cage.id).getUniqueId());
        cage.displayUuids.add(spawnPart(world, base.clone().add(0.19, 1.01, 0.19), hayData, 0.62f, 0.14f, 0.62f, cage.id).getUniqueId());
        cage.displayUuids.add(spawnPart(world, base.clone().add(0.04, 1.72, 0.04), roofData, 0.92f, 0.28f, 0.92f, cage.id).getUniqueId());
        cage.displayUuids.add(spawnPart(world, base.clone().add(0.38, 1.12, -0.18), perchData, 0.24f, 0.14f, 0.36f, cage.id).getUniqueId());

        TextDisplay text = world.spawn(base.clone().add(0.5, 2.28, 0.5), TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.setShadowed(true);
            td.setPersistent(false);
            td.getPersistentDataContainer().set(keys.pigeonCageId, PersistentDataType.STRING, cage.id);
            td.text(buildCageHologramText(cage));
        });
        cage.displayUuids.add(text.getUniqueId());
    }

    private BlockDisplay spawnPart(World world, Location loc, BlockData data, float sx, float sy, float sz, String cageId) {
        return world.spawn(loc, BlockDisplay.class, bd -> {
            bd.setBlock(data);
            bd.setPersistent(false);
            bd.setTransformation(new Transformation(
                    new Vector3f(0f, 0f, 0f),
                    new AxisAngle4f(0f, 0f, 0f, 1f),
                    new Vector3f(sx, sy, sz),
                    new AxisAngle4f(0f, 0f, 0f, 1f)
            ));
            bd.getPersistentDataContainer().set(keys.pigeonCageId, PersistentDataType.STRING, cageId);
        });
    }

    private void updateCageHologram(PigeonCage cage) {
        Component msg = buildCageHologramText(cage);
        for (UUID id : cage.displayUuids) {
            if (Bukkit.getEntity(id) instanceof TextDisplay td && td.isValid()) {
                td.text(msg);
            }
        }
    }

    private Component buildCageHologramText(PigeonCage cage) {
        int mail = cage.mailCount();
        Component status = mail > 0
                ? Component.text("Листів у клітці: " + mail + " (ПКМ)", NamedTextColor.GREEN)
                : Component.text("ПКМ — скринька | Shift+ПКМ — прив'язати голуба", NamedTextColor.GRAY);
        return Component.text("Голуб'ятня [" + cage.ownerName + "]", NamedTextColor.AQUA, TextDecoration.BOLD)
                .appendNewline()
                .append(status);
    }

    private void ensureCageDisplaysLoaded(PigeonCage cage) {
        boolean anyAlive = false;
        for (UUID id : cage.displayUuids) {
            if (Bukkit.getEntity(id) != null) {
                anyAlive = true;
                break;
            }
        }
        if (!anyAlive) spawnCageDisplays(cage);
    }

    private void removeDisplays(PigeonCage cage) {
        for (UUID id : cage.displayUuids) {
            if (Bukkit.getEntity(id) instanceof Entity e) e.remove();
        }
        cage.displayUuids.clear();
    }

    private void cleanOrphanedDisplays(World world, Location center, String cageId) {
        for (Entity e : world.getNearbyEntities(center.clone().add(0.5, 1.5, 0.5), 2.0, 2.5, 2.0)) {
            if (e instanceof Display) {
                String tag = e.getPersistentDataContainer().get(keys.pigeonCageId, PersistentDataType.STRING);
                if (cageId.equals(tag)) e.remove();
            }
        }
    }

    private void spawnMissingDisplaysInLoadedChunks() {
        for (PigeonCage cage : cagesById.values()) {
            Location loc = cage.baseLocation();
            if (loc != null && loc.getWorld().isChunkLoaded(cage.x >> 4, cage.z >> 4)) {
                spawnCageDisplays(cage);
            }
        }
    }

    private void destroyCageAndDrop(PigeonCage cage, Location dropLoc, boolean dropCageItem) {
        removeDisplays(cage);
        cagesById.remove(cage.id);
        cageIdByBlock.remove(new BlockPos(cage.worldId, cage.x, cage.y, cage.z));

        String currentPrimary = primaryCageByOwner.get(cage.ownerUuid);
        if (cage.id.equals(currentPrimary)) {
            primaryCageByOwner.remove(cage.ownerUuid);
            for (PigeonCage other : cagesById.values()) {
                if (other.ownerUuid.equals(cage.ownerUuid)) {
                    primaryCageByOwner.put(cage.ownerUuid, other.id);
                    break;
                }
            }
        }

        World w = dropLoc.getWorld();
        if (w != null) {
            if (dropCageItem) {
                w.dropItemNaturally(dropLoc, createPigeonCage(1));
            }
            for (ItemStack item : cage.mailbox) {
                if (item != null && !item.getType().isAir()) w.dropItemNaturally(dropLoc, item);
            }
        }
        saveCages();
    }

    private void loadCages() {
        cagesById.clear();
        cageIdByBlock.clear();
        primaryCageByOwner.clear();
        if (!storageFile.exists()) return;

        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(storageFile);
        ConfigurationSection sec = cfg.getConfigurationSection("cages");
        if (sec == null) return;

        for (String id : sec.getKeys(false)) {
            ConfigurationSection node = sec.getConfigurationSection(id);
            if (node == null) continue;
            try {
                UUID ownerUuid = UUID.fromString(node.getString("ownerUuid", ""));
                String ownerName = node.getString("ownerName", "Unknown");
                UUID worldId = UUID.fromString(node.getString("worldId", ""));
                String worldName = node.getString("worldName", "world");
                int x = node.getInt("x");
                int y = node.getInt("y");
                int z = node.getInt("z");

                PigeonCage cage = new PigeonCage(id, ownerUuid, ownerName, worldId, worldName, x, y, z);
                List<?> rawMail = node.getList("mailbox");
                if (rawMail != null) {
                    for (int i = 0; i < Math.min(CAGE_SLOTS, rawMail.size()); i++) {
                        if (rawMail.get(i) instanceof ItemStack stack) {
                            cage.mailbox.set(i, stack);
                        }
                    }
                }
                cagesById.put(id, cage);
                cageIdByBlock.put(new BlockPos(worldId, x, y, z), id);
                primaryCageByOwner.put(ownerUuid, id);
                ownerUuidByNameLower.put(ownerName.toLowerCase(Locale.ROOT), ownerUuid);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void saveCages() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (PigeonCage cage : cagesById.values()) {
            String p = "cages." + cage.id + ".";
            cfg.set(p + "ownerUuid", cage.ownerUuid.toString());
            cfg.set(p + "ownerName", cage.ownerName);
            cfg.set(p + "worldId", cage.worldId.toString());
            cfg.set(p + "worldName", cage.worldName);
            cfg.set(p + "x", cage.x);
            cfg.set(p + "y", cage.y);
            cfg.set(p + "z", cage.z);
            cfg.set(p + "mailbox", cage.mailbox);
        }
        try {
            File parent = storageFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            cfg.save(storageFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("[PigeonPost] Failed to save pigeon_cages.yml: " + ex.getMessage());
        }
    }

    private PigeonCage findCageAt(Block block) {
        if (block == null || block.getType() != Material.BARREL) return null;
        String id = cageIdByBlock.get(BlockPos.of(block));
        if (id != null) return cagesById.get(id);
        if (block.getState() instanceof TileState tile) {
            String tag = tile.getPersistentDataContainer().get(keys.pigeonCageId, PersistentDataType.STRING);
            if (tag != null) return cagesById.get(tag);
        }
        return null;
    }

    private boolean isCageInventory(Inventory inv) {
        Location loc = inv.getLocation();
        return loc != null && findCageAt(loc.getBlock()) != null;
    }

    private boolean isPlayerShackled(Player player) {
        Long until = player.getPersistentDataContainer().get(keys.shackledUntil, PersistentDataType.LONG);
        return until != null && until > System.currentTimeMillis();
    }

    private boolean isDebounceActive(UUID uuid, long windowMs) {
        long now = System.currentTimeMillis();
        if (now - interactDebounce.getOrDefault(uuid, 0L) < windowMs) return true;
        interactDebounce.put(uuid, now);
        return false;
    }

    private String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    private static Component lore(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }
}
