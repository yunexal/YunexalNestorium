package com.yunexal.nestorium.economy;

import com.yunexal.nestorium.NestoriumKeys;
import com.yunexal.nestorium.NestoriumPlugin;
import com.yunexal.nestorium.realism.VanillaRealismOverhaulManager;
import com.yunexal.nestorium.siege.SiegeAndMintManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Imperial Economy, Royal War Banners &amp; Trade Caravans Manager (Module 16).
 * <ul>
 *     <li>Replaces banned Beacons &amp; Conduits with craftable placed Royal War Banners (mode-switchable tactical aura).</li>
 *     <li>Strips Diamond/Magic gear from Villager &amp; Wandering Trader trades and converts emeralds to Royal Silver Denarii &amp; Gold Florins.</li>
 *     <li>Prevents 1x1 villager trading prisons by requiring >= 6 walkable tiles + a nearby bed to open trades or restock.</li>
 *     <li>Spawns guarded Guild Trade Caravans accepting and rewarding minted coins.</li>
 * </ul>
 */
public class ImperialEconomyAndBannerManager implements Listener {

    public static final String ID_ROYAL_WAR_BANNER = "royal_war_banner";
    public static final String ID_BLACK_POWDER = "black_powder";

    private static final String CARAVAN_TRADER_TAG = "caravan_trader";
    private static final String CARAVAN_GUARD_TAG = "caravan_guard";
    private static final double BANNER_AURA_RADIUS = 20.0;
    private static final int MIN_VILLAGER_FLOOR_TILES = 6;
    private static final long CARAVAN_INTERVAL_MS = 13 * 60_000L;
    private static final long CARAVAN_LIFETIME_MS = 8 * 60_000L;

    private static final Set<Material> BLACKLISTED_TRADE_RESULTS = EnumSet.of(
            Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE, Material.DIAMOND_LEGGINGS, Material.DIAMOND_BOOTS,
            Material.DIAMOND_SWORD, Material.DIAMOND_PICKAXE, Material.DIAMOND_AXE, Material.DIAMOND_SHOVEL, Material.DIAMOND_HOE,
            Material.ENCHANTED_BOOK, Material.ENDER_PEARL, Material.EXPERIENCE_BOTTLE,
            Material.REDSTONE, Material.GLOWSTONE, Material.GLOWSTONE_DUST, Material.LAPIS_LAZULI,
            Material.TIPPED_ARROW, Material.OMINOUS_BOTTLE, Material.BELL,
            Material.PISTON, Material.STICKY_PISTON, Material.HOPPER, Material.OBSERVER, Material.BEACON,
            Material.COMPARATOR, Material.REPEATER, Material.CRAFTER,
            Material.TOTEM_OF_UNDYING, Material.ENCHANTED_GOLDEN_APPLE, Material.MACE, Material.WIND_CHARGE, Material.TRIDENT
    );

    public enum BannerMode {
        RESISTANCE("RESISTANCE", "Щит Фортеці (Стійкість I)", PotionEffectType.RESISTANCE, NamedTextColor.GOLD, Color.fromRGB(220, 175, 45)),
        STRENGTH("STRENGTH", "Бойовий Натиск (Сила I)", PotionEffectType.STRENGTH, NamedTextColor.RED, Color.fromRGB(200, 45, 45)),
        SPEED("SPEED", "Марш Кавалерії (Швидкість I)", PotionEffectType.SPEED, NamedTextColor.AQUA, Color.fromRGB(70, 195, 225));

        final String key;
        final String title;
        final PotionEffectType effect;
        final NamedTextColor color;
        final Color dustColor;

        BannerMode(String key, String title, PotionEffectType effect, NamedTextColor color, Color dustColor) {
            this.key = key;
            this.title = title;
            this.effect = effect;
            this.color = color;
            this.dustColor = dustColor;
        }

        BannerMode next() {
            BannerMode[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }

        static BannerMode fromKey(String key) {
            if (key == null) return RESISTANCE;
            for (BannerMode mode : values()) {
                if (mode.key.equalsIgnoreCase(key)) return mode;
            }
            return RESISTANCE;
        }
    }

    private static final class PlacedBanner {
        final String id;
        final UUID ownerUuid;
        final String ownerName;
        final UUID worldId;
        final String worldName;
        final int x, y, z;
        BannerMode mode;
        UUID displayUuid;

        PlacedBanner(String id, UUID ownerUuid, String ownerName, UUID worldId, String worldName,
                     int x, int y, int z, BannerMode mode) {
            this.id = id;
            this.ownerUuid = ownerUuid;
            this.ownerName = ownerName;
            this.worldId = worldId;
            this.worldName = worldName;
            this.x = x;
            this.y = y;
            this.z = z;
            this.mode = mode;
        }

        String blockKey() {
            return worldName + ":" + x + ":" + y + ":" + z;
        }
    }

    private static final class ActiveCaravan {
        final List<UUID> entities = new ArrayList<>();
        final long expiresAt;
        final Location center;

        ActiveCaravan(Location center, long expiresAt) {
            this.center = center.clone();
            this.expiresAt = expiresAt;
        }
    }

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final VanillaRealismOverhaulManager realismManager;
    private final SiegeAndMintManager mintManager;

    private final File bannersFile;
    private final Map<String, PlacedBanner> bannersById = new ConcurrentHashMap<>();
    private final Map<String, String> bannerIdByBlock = new ConcurrentHashMap<>();
    private final List<ActiveCaravan> activeCaravans = new ArrayList<>();

    private BukkitTask bannerAuraTask;
    private BukkitTask caravanTask;
    private long nextCaravanAt;

    public ImperialEconomyAndBannerManager(JavaPlugin plugin, NestoriumKeys keys,
                                           VanillaRealismOverhaulManager realismManager,
                                           SiegeAndMintManager mintManager) {
        this.plugin = plugin;
        this.keys = keys;
        this.realismManager = realismManager;
        this.mintManager = mintManager;
        this.bannersFile = new File(plugin.getDataFolder(), "banners.yml");
    }

    public void start() {
        registerRecipes();
        loadBanners();
        spawnMissingBannerDisplaysInLoadedChunks();
        this.nextCaravanAt = System.currentTimeMillis() + 5 * 60_000L;
        this.bannerAuraTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickBannerAuras, 40L, 40L);
        this.caravanTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickCaravans, 600L, 600L);
    }

    public void shutdown() {
        if (bannerAuraTask != null) {
            bannerAuraTask.cancel();
            bannerAuraTask = null;
        }
        if (caravanTask != null) {
            caravanTask.cancel();
            caravanTask = null;
        }
        saveBanners();
        for (ActiveCaravan caravan : activeCaravans) {
            despawnCaravan(caravan);
        }
        activeCaravans.clear();
    }

    public List<String> getItemIds() {
        return List.of(ID_ROYAL_WAR_BANNER, ID_BLACK_POWDER);
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) return null;
        int qty = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_ROYAL_WAR_BANNER -> buildRoyalWarBanner(qty, BannerMode.RESISTANCE);
            case ID_BLACK_POWDER -> new ItemStack(Material.GUNPOWDER, qty);
            default -> null;
        };
    }

    public ItemStack buildRoyalWarBanner(int amount, BannerMode mode) {
        ItemStack banner = new ItemStack(Material.RED_BANNER, Math.max(1, Math.min(64, amount)));
        ItemMeta raw = banner.getItemMeta();
        if (raw instanceof BannerMeta meta) {
            meta.displayName(Component.text("Королівський Бойовий Штандарт", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            meta.setPatterns(List.of(
                    new Pattern(DyeColor.YELLOW, PatternType.CROSS),
                    new Pattern(DyeColor.BLACK, PatternType.BORDER),
                    new Pattern(DyeColor.YELLOW, PatternType.RHOMBUS)
            ));
            meta.lore(List.of(
                    Component.text("Величне стяго замість вирізаних магічних Маяків.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("• Встановіть на землю — дає ауру у радіусі 20 блоків.", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false),
                    Component.text("• Shift + ПКМ по штандарту: перемикання роду військ.", NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false),
                    Component.text("• Активний лад: ", NamedTextColor.DARK_GRAY)
                            .append(Component.text(mode.title, mode.color)).decoration(TextDecoration.ITALIC, false)
            ));
            meta.addItemFlags(ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(keys.itemId, PersistentDataType.STRING, ID_ROYAL_WAR_BANNER);
            pdc.set(keys.bannerMode, PersistentDataType.STRING, mode.key);
            banner.setItemMeta(meta);
        }
        return banner;
    }

    private void registerRecipes() {
        NamespacedKey bannerKey = new NamespacedKey(plugin, ID_ROYAL_WAR_BANNER);
        Bukkit.removeRecipe(bannerKey);
        ShapedRecipe recipe = new ShapedRecipe(bannerKey, buildRoyalWarBanner(1, BannerMode.RESISTANCE));
        recipe.shape("GWG", "IWI", " S ");
        recipe.setIngredient('G', Material.GOLD_INGOT);
        recipe.setIngredient('W', Material.RED_WOOL);
        recipe.setIngredient('I', Material.IRON_INGOT);
        recipe.setIngredient('S', Material.STICK);
        Bukkit.addRecipe(recipe);
    }

    // =========================================================================
    // 1. ROYAL WAR BANNER PLACEMENT, MODES & TACTICAL AURA (A1 REPLACEMENT)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBannerPlace(BlockPlaceEvent event) {
        ItemStack hand = event.getItemInHand();
        String itemId = getCustomItemId(hand);
        if (!ID_ROYAL_WAR_BANNER.equals(itemId)) {
            return;
        }
        Block block = event.getBlockPlaced();
        if (!Tag.BANNERS.isTagged(block.getType())) {
            return;
        }
        BannerMode mode = BannerMode.fromKey(hand.getItemMeta() != null
                ? hand.getItemMeta().getPersistentDataContainer().get(keys.bannerMode, PersistentDataType.STRING)
                : null);

        Player player = event.getPlayer();
        World world = block.getWorld();
        String id = UUID.randomUUID().toString().substring(0, 8);
        PlacedBanner banner = new PlacedBanner(id, player.getUniqueId(), player.getName(),
                world.getUID(), world.getName(), block.getX(), block.getY(), block.getZ(), mode);

        bannersById.put(id, banner);
        bannerIdByBlock.put(banner.blockKey(), id);
        ensureBannerDisplayLoaded(banner);
        saveBanners();

        world.playSound(block.getLocation().add(0.5, 1.0, 0.5), Sound.ITEM_ARMOR_EQUIP_GOLD, 1.0f, 0.9f);
        player.sendMessage(Component.text("Штандарт піднято! Режим: " + mode.title + " (Shift+ПКМ для зміни).", NamedTextColor.GOLD));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBannerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || !Tag.BANNERS.isTagged(block.getType())) {
            return;
        }
        PlacedBanner banner = getBannerAt(block);
        if (banner == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (!player.isSneaking()) {
            player.sendActionBar(Component.text("Штандарт [" + banner.ownerName + "]: " + banner.mode.title
                    + " | Shift+ПКМ — змінити режим", banner.mode.color));
            return;
        }
        if (!player.getUniqueId().equals(banner.ownerUuid) && !NestoriumKeys.isOwner(player)) {
            player.sendActionBar(Component.text("Лише власник штандарту може змінювати бойовий наказ!", NamedTextColor.RED));
            return;
        }
        banner.mode = banner.mode.next();
        updateBannerDisplay(banner);
        saveBanners();
        block.getWorld().playSound(block.getLocation().add(0.5, 1.0, 0.5), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.9f, 1.25f);
        player.sendMessage(Component.text("Штандарт переключено на: " + banner.mode.title, banner.mode.color));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBannerBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        PlacedBanner banner = getBannerAt(block);
        if (banner == null) {
            return;
        }
        event.setDropItems(false);
        removeBanner(banner, event.getPlayer().getGameMode() != GameMode.CREATIVE);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBannerExplode(EntityExplodeEvent event) {
        handleBannerExplosion(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBannerBlockExplode(BlockExplodeEvent event) {
        handleBannerExplosion(event.blockList());
    }

    private void handleBannerExplosion(List<Block> blocks) {
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            PlacedBanner banner = getBannerAt(it.next());
            if (banner != null) {
                it.remove();
                World w = Bukkit.getWorld(banner.worldId);
                if (w != null) {
                    w.getBlockAt(banner.x, banner.y, banner.z).setType(Material.AIR, false);
                }
                removeBanner(banner, true);
            }
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        UUID worldId = chunk.getWorld().getUID();
        int cx = chunk.getX();
        int cz = chunk.getZ();
        for (PlacedBanner banner : bannersById.values()) {
            if (banner.worldId.equals(worldId) && (banner.x >> 4) == cx && (banner.z >> 4) == cz) {
                ensureBannerDisplayLoaded(banner);
            }
        }
    }

    private PlacedBanner getBannerAt(Block block) {
        if (block == null) return null;
        String id = bannerIdByBlock.get(block.getWorld().getName() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ());
        return id != null ? bannersById.get(id) : null;
    }

    private void removeBanner(PlacedBanner banner, boolean dropItem) {
        bannersById.remove(banner.id);
        bannerIdByBlock.remove(banner.blockKey());
        if (banner.displayUuid != null) {
            Entity disp = Bukkit.getEntity(banner.displayUuid);
            if (disp != null) disp.remove();
        }
        World world = Bukkit.getWorld(banner.worldId);
        if (dropItem && world != null) {
            world.dropItemNaturally(new Location(world, banner.x + 0.5, banner.y + 0.5, banner.z + 0.5),
                    buildRoyalWarBanner(1, banner.mode));
        }
        saveBanners();
    }

    private void ensureBannerDisplayLoaded(PlacedBanner banner) {
        World world = Bukkit.getWorld(banner.worldId);
        if (world == null || !world.isChunkLoaded(banner.x >> 4, banner.z >> 4)) return;
        if (!Tag.BANNERS.isTagged(world.getBlockAt(banner.x, banner.y, banner.z).getType())) return;
        if (banner.displayUuid != null && Bukkit.getEntity(banner.displayUuid) instanceof TextDisplay td && td.isValid()) {
            updateBannerDisplayText(td, banner);
            return;
        }
        Location loc = new Location(world, banner.x + 0.5, banner.y + 2.35, banner.z + 0.5);
        TextDisplay td = world.spawn(loc, TextDisplay.class, display -> {
            display.setBillboard(Display.Billboard.CENTER);
            display.setShadowed(true);
            display.setSeeThrough(false);
            display.setViewRange(0.45f);
            display.getPersistentDataContainer().set(keys.bannerId, PersistentDataType.STRING, banner.id);
            updateBannerDisplayText(display, banner);
        });
        banner.displayUuid = td.getUniqueId();
    }

    private void updateBannerDisplay(PlacedBanner banner) {
        if (banner.displayUuid != null && Bukkit.getEntity(banner.displayUuid) instanceof TextDisplay td && td.isValid()) {
            updateBannerDisplayText(td, banner);
        } else {
            ensureBannerDisplayLoaded(banner);
        }
    }

    private void updateBannerDisplayText(TextDisplay display, PlacedBanner banner) {
        display.text(Component.text("Штандарт [" + banner.ownerName + "]\n", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(banner.mode.title, banner.mode.color).decoration(TextDecoration.BOLD, false)));
    }

    private void spawnMissingBannerDisplaysInLoadedChunks() {
        for (PlacedBanner banner : bannersById.values()) {
            ensureBannerDisplayLoaded(banner);
        }
    }

    private void tickBannerAuras() {
        Iterator<PlacedBanner> it = bannersById.values().iterator();
        while (it.hasNext()) {
            PlacedBanner banner = it.next();
            World world = Bukkit.getWorld(banner.worldId);
            if (world == null || !world.isChunkLoaded(banner.x >> 4, banner.z >> 4)) continue;
            Block block = world.getBlockAt(banner.x, banner.y, banner.z);
            if (!Tag.BANNERS.isTagged(block.getType())) {
                it.remove();
                bannerIdByBlock.remove(banner.blockKey());
                if (banner.displayUuid != null) {
                    Entity e = Bukkit.getEntity(banner.displayUuid);
                    if (e != null) e.remove();
                }
                continue;
            }
            ensureBannerDisplayLoaded(banner);
            Location center = block.getLocation().add(0.5, 1.2, 0.5);
            world.spawnParticle(Particle.DUST, center, 8, 0.65, 0.45, 0.65,
                    new Particle.DustOptions(banner.mode.dustColor, 1.15f));

            double radiusSq = BANNER_AURA_RADIUS * BANNER_AURA_RADIUS;
            for (Player player : world.getPlayers()) {
                if ((player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE)
                        && player.getLocation().distanceSquared(center) <= radiusSq) {
                    player.addPotionEffect(new PotionEffect(banner.mode.effect, 100, 0, true, false, true));
                }
            }
        }
    }

    // =========================================================================
    // 2. VILLAGER COIN ECONOMY & ANTI-1x1 CAGES (A4)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVillagerAcquireTrade(VillagerAcquireTradeEvent event) {
        MerchantRecipe converted = convertMerchantRecipeToCoins(event.getRecipe());
        if (converted == null) {
            event.setCancelled(true);
        } else {
            event.setRecipe(converted);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVillagerCareerChange(VillagerCareerChangeEvent event) {
        Villager villager = event.getEntity();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (villager.isValid()) {
                convertAllMerchantRecipes(villager, true);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onVillagerCureTransform(EntityTransformEvent event) {
        if (event.getTransformReason() == EntityTransformEvent.TransformReason.CURED
                && event.getTransformedEntity() instanceof Villager cured) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (cured.isValid()) {
                    convertAllMerchantRecipes(cured, true);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVillagerReplenish(VillagerReplenishTradeEvent event) {
        if (event.getEntity() instanceof Villager villager && checkVillagerHousingFailure(villager) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMerchantInteract(PlayerInteractEntityEvent event) {
        Entity clicked = event.getRightClicked();
        if (clicked instanceof Villager villager) {
            String housingIssue = checkVillagerHousingFailure(villager);
            if (housingIssue != null) {
                event.setCancelled(true);
                event.getPlayer().playSound(villager.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.0f, 0.9f);
                event.getPlayer().sendActionBar(Component.text(housingIssue, NamedTextColor.RED));
                return;
            }
            convertAllMerchantRecipes(villager, true);
        } else if (clicked instanceof WanderingTrader trader) {
            if (!CARAVAN_TRADER_TAG.equals(trader.getPersistentDataContainer().get(keys.bannerId, PersistentDataType.STRING))) {
                convertAllMerchantRecipes(trader, false);
            }
        }
    }

    private void convertAllMerchantRecipes(Merchant merchant, boolean isVillager) {
        List<MerchantRecipe> rewritten = new ArrayList<>();
        for (MerchantRecipe original : merchant.getRecipes()) {
            MerchantRecipe clean = convertMerchantRecipeToCoins(original);
            if (clean != null) {
                rewritten.add(clean);
            }
        }
        if (isVillager && rewritten.isEmpty()) {
            MerchantRecipe barterCoal = new MerchantRecipe(mintManager.createItem(SiegeAndMintManager.ID_SILVER_DENARIUS, 2), 8);
            barterCoal.addIngredient(new ItemStack(Material.COAL, 12));
            barterCoal.setIgnoreDiscounts(true);
            rewritten.add(barterCoal);

            MerchantRecipe barterBread = new MerchantRecipe(new ItemStack(Material.BREAD, 4), 8);
            barterBread.addIngredient(mintManager.createItem(SiegeAndMintManager.ID_SILVER_DENARIUS, 3));
            barterBread.setIgnoreDiscounts(true);
            rewritten.add(barterBread);
        }
        merchant.setRecipes(rewritten);
    }

    private MerchantRecipe convertMerchantRecipeToCoins(MerchantRecipe original) {
        if (original == null) {
            return null;
        }
        ItemStack result = original.getResult().clone();
        Material resType = result.getType();
        if (BLACKLISTED_TRADE_RESULTS.contains(resType)
                || realismManager.isBannedRecipeResult(result)
                || resType.name().startsWith("NETHERITE_")) {
            return null;
        }
        if (realismManager.stripBannedEnchantments(result) && realismManager.isEmptyEnchantedBook(result)) {
            return null;
        }

        if (resType == Material.EMERALD) {
            int denarii = Math.max(1, Math.min(16, result.getAmount() * 2));
            result = mintManager.createItem(SiegeAndMintManager.ID_SILVER_DENARIUS, denarii);
        } else if (resType == Material.EMERALD_BLOCK) {
            int florins = Math.max(1, Math.min(8, result.getAmount() * 2));
            result = mintManager.createItem(SiegeAndMintManager.ID_GOLD_FLORIN, florins);
        }

        List<ItemStack> ingredients = new ArrayList<>();
        for (ItemStack raw : original.getIngredients()) {
            if (raw == null || raw.getType().isAir()) {
                continue;
            }
            if (raw.getType() == Material.EMERALD) {
                int amt = raw.getAmount();
                if (amt >= 10) {
                    int florins = Math.max(1, Math.min(16, (amt + 3) / 4));
                    ingredients.add(mintManager.createItem(SiegeAndMintManager.ID_GOLD_FLORIN, florins));
                } else {
                    int denarii = Math.max(2, Math.min(32, amt * 2));
                    ingredients.add(mintManager.createItem(SiegeAndMintManager.ID_SILVER_DENARIUS, denarii));
                }
            } else if (raw.getType() == Material.EMERALD_BLOCK) {
                int florins = Math.max(1, Math.min(16, raw.getAmount() * 3));
                ingredients.add(mintManager.createItem(SiegeAndMintManager.ID_GOLD_FLORIN, florins));
            } else {
                ingredients.add(raw.clone());
            }
        }
        if (ingredients.isEmpty()) {
            return null;
        }

        MerchantRecipe rebuilt = new MerchantRecipe(result, original.getMaxUses());
        rebuilt.setUses(original.getUses());
        rebuilt.setExperienceReward(original.hasExperienceReward());
        rebuilt.setVillagerExperience(original.getVillagerExperience());
        rebuilt.setPriceMultiplier(Math.max(0.05f, original.getPriceMultiplier()));
        rebuilt.setDemand(0);
        rebuilt.setSpecialPrice(0);
        rebuilt.setIgnoreDiscounts(true);
        rebuilt.setIngredients(ingredients.subList(0, Math.min(2, ingredients.size())));
        return rebuilt;
    }

    private String checkVillagerHousingFailure(Villager villager) {
        if (villager.isInsideVehicle()) {
            return "Торговець не може торгувати з вагонетки чи човна — випустіть його в дім!";
        }
        Block origin = villager.getLocation().getBlock();
        int walkableCount = countReachableWalkableTiles(origin);
        if (walkableCount < MIN_VILLAGER_FLOOR_TILES) {
            return "Торговець у тісній клітці (" + walkableCount + "/" + MIN_VILLAGER_FLOOR_TILES + " клітинок простору)!";
        }
        if (!hasNearbyBed(origin)) {
            return "Торговцю потрібне ліжко неподалік, щоб працювати й оновлювати крам!";
        }
        return null;
    }

    private int countReachableWalkableTiles(Block origin) {
        World world = origin.getWorld();
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();

        Queue<Block> queue = new ArrayDeque<>();
        Set<Long> visited = new HashSet<>();
        queue.add(origin);
        visited.add(packRel(0, 0, 0));

        int count = 0;
        while (!queue.isEmpty() && visited.size() < 48) {
            Block cur = queue.poll();
            if (!isWalkableSpace(cur)) {
                continue;
            }
            count++;
            if (count >= MIN_VILLAGER_FLOOR_TILES) {
                return count;
            }
            for (BlockFace face : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                for (int dy = -1; dy <= 1; dy++) {
                    Block next = world.getBlockAt(cur.getX() + face.getModX(), cur.getY() + dy, cur.getZ() + face.getModZ());
                    int rx = next.getX() - ox;
                    int ry = next.getY() - oy;
                    int rz = next.getZ() - oz;
                    if (Math.abs(rx) > 5 || Math.abs(ry) > 2 || Math.abs(rz) > 5) continue;
                    long key = packRel(rx, ry, rz);
                    if (visited.add(key) && isWalkableSpace(next)) {
                        queue.add(next);
                    }
                }
            }
        }
        return count;
    }

    private boolean isWalkableSpace(Block feet) {
        Block head = feet.getRelative(BlockFace.UP);
        Block floor = feet.getRelative(BlockFace.DOWN);
        Material floorType = floor.getType();
        return feet.isPassable() && head.isPassable()
                && !feet.isLiquid()
                && (floorType.isSolid() || Tag.STAIRS.isTagged(floorType) || Tag.SLABS.isTagged(floorType));
    }

    private boolean hasNearbyBed(Block origin) {
        World world = origin.getWorld();
        int ox = origin.getX();
        int oy = origin.getY();
        int oz = origin.getZ();
        int minY = Math.max(world.getMinHeight(), oy - 4);
        int maxY = Math.min(world.getMaxHeight() - 1, oy + 4);
        for (int dx = -10; dx <= 10; dx++) {
            for (int dz = -10; dz <= 10; dz++) {
                for (int y = minY; y <= maxY; y++) {
                    if (Tag.BEDS.isTagged(world.getBlockAt(ox + dx, y, oz + dz).getType())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private long packRel(int rx, int ry, int rz) {
        return (((long) (rx + 16)) << 16) | (((long) (ry + 16)) << 8) | (rz + 16);
    }

    // =========================================================================
    // 3. GUARDED TRAVELING GUILD CARAVANS (A4)
    // =========================================================================

    private void tickCaravans() {
        long now = System.currentTimeMillis();
        Iterator<ActiveCaravan> it = activeCaravans.iterator();
        while (it.hasNext()) {
            ActiveCaravan caravan = it.next();
            if (now >= caravan.expiresAt) {
                despawnCaravan(caravan);
                it.remove();
            }
        }
        if (now < nextCaravanAt || !activeCaravans.isEmpty()) {
            return;
        }
        nextCaravanAt = now + CARAVAN_INTERVAL_MS;
        List<Player> candidates = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getWorld().getEnvironment() == World.Environment.NORMAL
                    && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE)
                    && player.getWorld().getTime() < 12500L) {
                candidates.add(player);
            }
        }
        if (candidates.isEmpty()) {
            return;
        }
        Player target = candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
        Location spawnLoc = findCaravanSurfaceSpot(target.getLocation(), 38, 56);
        if (spawnLoc != null) {
            spawnTradeCaravan(spawnLoc);
        }
    }

    public boolean spawnCaravanNearPlayer(Player player) {
        Location spot = findCaravanSurfaceSpot(player.getLocation(), 8, 16);
        if (spot == null) {
            spot = player.getLocation();
        }
        spawnTradeCaravan(spot);
        return true;
    }

    private Location findCaravanSurfaceSpot(Location origin, int minDist, int maxDist) {
        World world = origin.getWorld();
        if (world == null) return null;
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        for (int attempt = 0; attempt < 18; attempt++) {
            double angle = rng.nextDouble(0.0, Math.PI * 2.0);
            double dist = rng.nextDouble(minDist, maxDist);
            int x = origin.getBlockX() + (int) Math.round(Math.cos(angle) * dist);
            int z = origin.getBlockZ() + (int) Math.round(Math.sin(angle) * dist);
            if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
            Block highest = world.getHighestBlockAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Material floor = highest.getType();
            if (!floor.isSolid() || floor == Material.WATER || floor == Material.LAVA || Tag.LEAVES.isTagged(floor)) {
                continue;
            }
            Block above1 = highest.getRelative(BlockFace.UP);
            Block above2 = above1.getRelative(BlockFace.UP);
            if (above1.isPassable() && above2.isPassable()) {
                return above1.getLocation().add(0.5, 0.0, 0.5);
            }
        }
        return null;
    }

    private void spawnTradeCaravan(Location center) {
        World world = center.getWorld();
        if (world == null) return;
        ActiveCaravan caravan = new ActiveCaravan(center, System.currentTimeMillis() + CARAVAN_LIFETIME_MS);

        WanderingTrader trader = world.spawn(center, WanderingTrader.class, wt -> {
            wt.customName(Component.text("Гільдійський Купець Каравану", NamedTextColor.GOLD, TextDecoration.BOLD));
            wt.setCustomNameVisible(true);
            wt.setDespawnDelay(10_000);
            wt.setPersistent(false);
            wt.getPersistentDataContainer().set(keys.bannerId, PersistentDataType.STRING, CARAVAN_TRADER_TAG);
            wt.setRecipes(buildCaravanRecipes());
        });
        caravan.entities.add(trader.getUniqueId());

        Mule packMule = world.spawn(center.clone().add(2.0, 0.0, 1.0), Mule.class, m -> {
            m.customName(Component.text("В'ючний Мул Каравану", NamedTextColor.YELLOW));
            m.setCustomNameVisible(true);
            m.setTamed(true);
            m.setCarryingChest(true);
            m.setPersistent(false);
            m.getPersistentDataContainer().set(keys.bannerId, PersistentDataType.STRING, CARAVAN_GUARD_TAG);
            m.setLeashHolder(trader);
        });
        caravan.entities.add(packMule.getUniqueId());

        for (double dx : new double[]{-2.5, 2.5}) {
            IronGolem guard = world.spawn(center.clone().add(dx, 0.0, -1.5), IronGolem.class, g -> {
                g.customName(Component.text("Охоронець Каравану", NamedTextColor.AQUA, TextDecoration.BOLD));
                g.setCustomNameVisible(true);
                g.setPlayerCreated(false);
                g.setPersistent(false);
                g.getPersistentDataContainer().set(keys.bannerId, PersistentDataType.STRING, CARAVAN_GUARD_TAG);
            });
            caravan.entities.add(guard.getUniqueId());
        }

        activeCaravans.add(caravan);
        world.playSound(center, Sound.ENTITY_WANDERING_TRADER_YES, 1.2f, 0.9f);
        double announceRadiusSq = 150.0 * 150.0;
        Component announcement = Component.text("Гільдійський караван з охороною розбив стоянку біля X: "
                + center.getBlockX() + ", Z: " + center.getBlockZ() + " (приймає денарії та флорини)!", NamedTextColor.GOLD);
        for (Player p : world.getPlayers()) {
            if (p.getLocation().distanceSquared(center) <= announceRadiusSq) {
                p.sendMessage(announcement);
            }
        }
    }

    private List<MerchantRecipe> buildCaravanRecipes() {
        List<MerchantRecipe> list = new ArrayList<>();

        addBuyCoinRecipe(list, new ItemStack(Material.WHEAT, 16), SiegeAndMintManager.ID_SILVER_DENARIUS, 3);
        addBuyCoinRecipe(list, new ItemStack(Material.COAL, 12), SiegeAndMintManager.ID_SILVER_DENARIUS, 3);
        addBuyCoinRecipe(list, new ItemStack(Material.IRON_INGOT, 6), SiegeAndMintManager.ID_SILVER_DENARIUS, 5);
        addBuyCoinRecipe(list, new ItemStack(Material.OAK_LOG, 24), SiegeAndMintManager.ID_SILVER_DENARIUS, 4);

        addSellCustomRecipe(list, "mineral_salt", 4, SiegeAndMintManager.ID_SILVER_DENARIUS, 4);
        addSellCustomRecipe(list, "oil_lantern", 1, SiegeAndMintManager.ID_SILVER_DENARIUS, 5);
        addSellCustomRecipe(list, "herbal_poultice", 2, SiegeAndMintManager.ID_SILVER_DENARIUS, 4);
        addSellCustomRecipe(list, "musket_ball", 8, SiegeAndMintManager.ID_SILVER_DENARIUS, 6);
        addSellCustomRecipe(list, "powder_charge", 2, SiegeAndMintManager.ID_SILVER_DENARIUS, 6);
        addSellCustomRecipe(list, "carrier_pigeon", 1, SiegeAndMintManager.ID_GOLD_FLORIN, 1);
        addSellCustomRecipe(list, "wax_scroll", 1, SiegeAndMintManager.ID_GOLD_FLORIN, 1);
        addSellCustomRecipe(list, "steel_horseshoes", 1, SiegeAndMintManager.ID_GOLD_FLORIN, 2);
        addSellCustomRecipe(list, ID_ROYAL_WAR_BANNER, 1, SiegeAndMintManager.ID_GOLD_FLORIN, 3);

        addSellVanillaRecipe(list, new ItemStack(Material.SADDLE, 1), SiegeAndMintManager.ID_GOLD_FLORIN, 1);
        addSellVanillaRecipe(list, new ItemStack(Material.LEAD, 2), SiegeAndMintManager.ID_SILVER_DENARIUS, 4);
        addSellVanillaRecipe(list, new ItemStack(Material.NAME_TAG, 1), SiegeAndMintManager.ID_SILVER_DENARIUS, 6);
        return list;
    }

    private void addBuyCoinRecipe(List<MerchantRecipe> list, ItemStack playerGives, String coinId, int coinQty) {
        MerchantRecipe recipe = new MerchantRecipe(mintManager.createItem(coinId, coinQty), 8);
        recipe.addIngredient(playerGives);
        recipe.setIgnoreDiscounts(true);
        list.add(recipe);
    }

    private void addSellCustomRecipe(List<MerchantRecipe> list, String itemId, int itemQty, String coinId, int coinCost) {
        ItemStack product = createAnyCustomItem(itemId, itemQty);
        if (product == null) return;
        addSellVanillaRecipe(list, product, coinId, coinCost);
    }

    private void addSellVanillaRecipe(List<MerchantRecipe> list, ItemStack product, String coinId, int coinCost) {
        MerchantRecipe recipe = new MerchantRecipe(product, 6);
        recipe.addIngredient(mintManager.createItem(coinId, coinCost));
        recipe.setIgnoreDiscounts(true);
        list.add(recipe);
    }

    private ItemStack createAnyCustomItem(String id, int amount) {
        if (ID_ROYAL_WAR_BANNER.equals(id) || ID_BLACK_POWDER.equals(id)) {
            return createItem(id, amount);
        }
        if (plugin instanceof NestoriumPlugin np) {
            return np.createCustomItem(id, amount);
        }
        return null;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCaravanGuardDeath(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        String tag = entity.getPersistentDataContainer().get(keys.bannerId, PersistentDataType.STRING);
        if (CARAVAN_GUARD_TAG.equals(tag) || CARAVAN_TRADER_TAG.equals(tag)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    private void despawnCaravan(ActiveCaravan caravan) {
        for (UUID uuid : caravan.entities) {
            Entity e = Bukkit.getEntity(uuid);
            if (e != null && e.isValid()) {
                e.remove();
            }
        }
    }

    // =========================================================================
    // 4. YAML PERSISTENCE & UTILITIES
    // =========================================================================

    private void loadBanners() {
        bannersById.clear();
        bannerIdByBlock.clear();
        if (!bannersFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(bannersFile);
        ConfigurationSection sec = cfg.getConfigurationSection("banners");
        if (sec == null) return;
        for (String id : sec.getKeys(false)) {
            ConfigurationSection n = sec.getConfigurationSection(id);
            if (n == null) continue;
            try {
                UUID ownerUuid = UUID.fromString(n.getString("ownerUuid", ""));
                String ownerName = n.getString("ownerName", "Unknown");
                UUID worldId = UUID.fromString(n.getString("worldId", ""));
                String worldName = n.getString("worldName", "world");
                int x = n.getInt("x");
                int y = n.getInt("y");
                int z = n.getInt("z");
                BannerMode mode = BannerMode.fromKey(n.getString("mode"));
                PlacedBanner b = new PlacedBanner(id, ownerUuid, ownerName, worldId, worldName, x, y, z, mode);
                String disp = n.getString("displayUuid", "");
                if (!disp.isEmpty()) b.displayUuid = UUID.fromString(disp);
                bannersById.put(id, b);
                bannerIdByBlock.put(b.blockKey(), id);
            } catch (Exception ignored) {
            }
        }
    }

    private void saveBanners() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (PlacedBanner b : bannersById.values()) {
            String p = "banners." + b.id + ".";
            cfg.set(p + "ownerUuid", b.ownerUuid.toString());
            cfg.set(p + "ownerName", b.ownerName);
            cfg.set(p + "worldId", b.worldId.toString());
            cfg.set(p + "worldName", b.worldName);
            cfg.set(p + "x", b.x);
            cfg.set(p + "y", b.y);
            cfg.set(p + "z", b.z);
            cfg.set(p + "mode", b.mode.key);
            cfg.set(p + "displayUuid", b.displayUuid != null ? b.displayUuid.toString() : "");
        }
        try {
            cfg.save(bannersFile);
        } catch (IOException e) {
            plugin.getLogger().warning("[Economy] Failed to save banners.yml: " + e.getMessage());
        }
    }

    private String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        return meta == null ? null : meta.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }
}
