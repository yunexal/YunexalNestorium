package com.yunexal.nestorium.siege;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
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
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Door;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class SiegeAndMintManager implements Listener {

    public static final String ID_BATTERING_RAM = "battering_ram";
    public static final String ID_BODKIN_BOLT = "bodkin_bolt";
    public static final String ID_PITCH_FIRE_ARROW = "pitch_fire_arrow";
    public static final String ID_NESTOR_MINT_DIE = "nestor_mint_die";
    public static final String ID_SILVER_DENARIUS = "silver_denarius";
    public static final String ID_GOLD_FLORIN = "gold_florin";

    private static final String PROJECTILE_BODKIN = "bodkin";
    private static final String PROJECTILE_PITCH_FIRE = "pitch_fire";
    private static final String ROYAL_TREASURY_SALT = "NESTORIUM-ROYAL-MINT-1256-CHURIN-SEAL";

    private static final long RAM_COOLDOWN_MS = 1750L; // 35 ticks
    private static final int RAM_COOLDOWN_TICKS = 35;
    private static final long MINT_COOLDOWN_MS = 600L;
    private static final long BREACH_EXPIRY_MS = 45_000L;

    private static final Set<Material> REINFORCED_MASONRY = Set.of(
            Material.STONE_BRICKS,
            Material.CRACKED_STONE_BRICKS,
            Material.MOSSY_STONE_BRICKS,
            Material.CHISELED_STONE_BRICKS,
            Material.COBBLESTONE,
            Material.MOSSY_COBBLESTONE,
            Material.DEEPSLATE_BRICKS,
            Material.CRACKED_DEEPSLATE_BRICKS,
            Material.DEEPSLATE_TILES,
            Material.BRICKS,
            Material.MUD_BRICKS
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Map<Location, BreachProgress> breachMap = new ConcurrentHashMap<>();
    private final Map<UUID, Long> ramCooldowns = new ConcurrentHashMap<>();
    private final Map<UUID, Long> mintCooldowns = new ConcurrentHashMap<>();
    private final Map<Location, Long> temporaryFireBlocks = new ConcurrentHashMap<>();
    private BukkitTask tickTask;

    private static final class BreachProgress {
        int hits;
        final int maxHits;
        long lastHitTimestamp;

        BreachProgress(int hits, int maxHits, long lastHitTimestamp) {
            this.hits = hits;
            this.maxHits = maxHits;
            this.lastHitTimestamp = lastHitTimestamp;
        }
    }

    public SiegeAndMintManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
    }

    public void start() {
        registerRecipes();
        this.tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickSiegeAndProjectiles, 10L, 10L);
    }

    public void shutdown() {
        if (this.tickTask != null) {
            this.tickTask.cancel();
            this.tickTask = null;
        }
        for (NamespacedKey recipeKey : registeredRecipes) {
            Bukkit.removeRecipe(recipeKey);
        }
        registeredRecipes.clear();
        breachMap.clear();
        ramCooldowns.clear();
        mintCooldowns.clear();

        for (Location loc : temporaryFireBlocks.keySet()) {
            if (loc.getWorld() != null && loc.getBlock().getType() == Material.FIRE) {
                loc.getBlock().setType(Material.AIR, false);
            }
        }
        temporaryFireBlocks.clear();
    }

    public List<String> getItemIds() {
        return List.of(
                ID_BATTERING_RAM,
                ID_BODKIN_BOLT,
                ID_PITCH_FIRE_ARROW,
                ID_NESTOR_MINT_DIE,
                ID_SILVER_DENARIUS,
                ID_GOLD_FLORIN
        );
    }

    public boolean hasItem(String id) {
        if (id == null) {
            return false;
        }
        return getItemIds().contains(id.toLowerCase(Locale.ROOT));
    }

    public ItemStack createItem(String id) {
        return createItem(id, 1);
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) {
            return null;
        }
        int safeAmount = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_BATTERING_RAM -> buildBatteringRam(1);
            case ID_BODKIN_BOLT -> buildBodkinBolt(safeAmount);
            case ID_PITCH_FIRE_ARROW -> buildPitchFireArrow(safeAmount);
            case ID_NESTOR_MINT_DIE -> buildNestorMintDie(1);
            case ID_SILVER_DENARIUS -> buildSilverDenarius(safeAmount, NestoriumKeys.OWNER_NAME);
            case ID_GOLD_FLORIN -> buildGoldFlorin(safeAmount, NestoriumKeys.OWNER_NAME);
            default -> null;
        };
    }

    private ItemStack buildBatteringRam(int amount) {
        ItemStack item = new ItemStack(Material.DARK_OAK_LOG, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Окований Облоговий Таран", NamedTextColor.RED)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Масивна дубова колода, окована залізними", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("обручами та підвішена на важких ланцюгах.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Вага: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Накладає Повільність I у руках", NamedTextColor.YELLOW))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Облога: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Вибиває залізні двері, брами та мури", NamedTextColor.GOLD))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Синергія: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Союзник поруч (2.5м) подвоює силу удару", NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("Протараньте ворота з розгону [ЛКМ/ПКМ]", NamedTextColor.GOLD)
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.setMaxStackSize(1);
        meta.addEnchant(Enchantment.UNBREAKING, 5, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_BATTERING_RAM);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildBodkinBolt(int amount) {
        ItemStack item = new ItemStack(Material.ARROW, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Бронебійний Сталевий Болт (Бодкін)", NamedTextColor.AQUA)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Вузький гранований наконечник із загартованої", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("сталі для пробиття кольчуги та латних обладунків.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Швидкість польоту: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("+25% (Наскрізне пробиття II)", NamedTextColor.AQUA))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• По броні: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("+45% шкоди по латах і кольчузі", NamedTextColor.RED))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Проти щитів: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Пробиває блок щита на 5 сек.", NamedTextColor.GOLD))
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_BODKIN_BOLT);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildPitchFireArrow(int amount) {
        ItemStack item = new ItemStack(Material.SPECTRAL_ARROW, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Смоляна Запальна Стріла", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Древко обмотане клоччям, просоченим", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("густою сосновою смолою та вогняною сіркою.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Влучання в ціль: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Підпалює ворога на 7 секунд", NamedTextColor.RED))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Влучання в поверхню: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Запалює смоляне полум'я", NamedTextColor.GOLD))
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_PITCH_FIRE_ARROW);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildNestorMintDie(int amount) {
        ItemStack item = new ItemStack(Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Королівський Монетний Чекан Нестора", NamedTextColor.LIGHT_PURPLE)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Державна матриця з алмазним гравіюванням", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("для карбування срібних денаріїв і золотих флоринів.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Використання: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Візьміть у ліву руку та вдарте молотом", NamedTextColor.YELLOW))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("  по ковадлу (ПКМ), маючи золотий чи залізний злиток.", NamedTextColor.YELLOW)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("👑 Монополія скарбниці: ", NamedTextColor.GOLD)
                        .append(Component.text(NestoriumKeys.OWNER_NAME, NamedTextColor.RED))
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.setMaxStackSize(1);
        meta.addEnchant(Enchantment.UNBREAKING, 10, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_NESTOR_MINT_DIE);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildSilverDenarius(int amount, String minterName) {
        ItemStack item = new ItemStack(Material.IRON_NUGGET, amount);
        ItemMeta meta = item.getItemMeta();
        String signature = generateCoinSignature(ID_SILVER_DENARIUS, minterName);
        meta.displayName(Component.text("Срібний Денарій Нестора", NamedTextColor.AQUA)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Дзвінка срібна монета з гербовим профілем", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("правителя та рельєфним кантом проти обрізання.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Карбувальник: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text(minterName, NamedTextColor.WHITE))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Клеймо скарбниці: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("#" + signature.substring(0, 10), NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(keys.itemId, PersistentDataType.STRING, ID_SILVER_DENARIUS);
        pdc.set(keys.coinSignature, PersistentDataType.STRING, signature);
        pdc.set(keys.masterStamp, PersistentDataType.STRING, minterName);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack buildGoldFlorin(int amount, String minterName) {
        ItemStack item = new ItemStack(Material.GOLD_NUGGET, amount);
        ItemMeta meta = item.getItemMeta();
        String signature = generateCoinSignature(ID_GOLD_FLORIN, minterName);
        meta.displayName(Component.text("Золотий Флорин Нестора", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Чистий золотий флорин вищої проби,", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("захищений королівською криптографічною печаткою.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Карбувальник: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text(minterName, NamedTextColor.YELLOW))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Клеймо скарбниці: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("#" + signature.substring(0, 10), NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(keys.itemId, PersistentDataType.STRING, ID_GOLD_FLORIN);
        pdc.set(keys.coinSignature, PersistentDataType.STRING, signature);
        pdc.set(keys.masterStamp, PersistentDataType.STRING, minterName);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isValidRoyalCoin(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return false;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        String id = pdc.get(keys.itemId, PersistentDataType.STRING);
        String sig = pdc.get(keys.coinSignature, PersistentDataType.STRING);
        if (id == null || sig == null) {
            return false;
        }
        return (ID_SILVER_DENARIUS.equals(id) || ID_GOLD_FLORIN.equals(id))
                && sig.equals(generateCoinSignature(id, NestoriumKeys.OWNER_NAME));
    }

    private String generateCoinSignature(String coinId, String minterName) {
        String payload = ROYAL_TREASURY_SALT + ":" + coinId + ":" + minterName.toLowerCase(Locale.ROOT);
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(payload.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().withUpperCase().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(payload.hashCode()).toUpperCase(Locale.ROOT);
        }
    }

    private void registerRecipes() {
        // 1. Battering Ram: 2 IRON_BLOCK + 3 DARK_OAK_LOG + 2 CHAIN + 2 LEATHER
        NamespacedKey ramKey = new NamespacedKey(plugin, "recipe_" + ID_BATTERING_RAM);
        ShapedRecipe ramRecipe = new ShapedRecipe(ramKey, createItem(ID_BATTERING_RAM, 1));
        ramRecipe.shape("CLC", "IDI", "DLD");
        ramRecipe.setIngredient('C', Material.CHAIN);
        ramRecipe.setIngredient('L', Material.LEATHER);
        ramRecipe.setIngredient('I', Material.IRON_BLOCK);
        ramRecipe.setIngredient('D', Material.DARK_OAK_LOG);
        registerRecipeSafe(ramKey, ramRecipe);

        // 2. Bodkin Bolt: IRON_INGOT + FLINT + FEATHER + IRON_NUGGET -> yields 4
        NamespacedKey bodkinKey = new NamespacedKey(plugin, "recipe_" + ID_BODKIN_BOLT);
        ShapelessRecipe bodkinRecipe = new ShapelessRecipe(bodkinKey, createItem(ID_BODKIN_BOLT, 4));
        bodkinRecipe.addIngredient(Material.IRON_INGOT);
        bodkinRecipe.addIngredient(Material.FLINT);
        bodkinRecipe.addIngredient(Material.FEATHER);
        bodkinRecipe.addIngredient(Material.IRON_NUGGET);
        registerRecipeSafe(bodkinKey, bodkinRecipe);

        // 3. Pitch Fire Arrow: 4 ARROW + COAL + MAGMA_CREAM -> yields 4
        NamespacedKey pitchArrowKey = new NamespacedKey(plugin, "recipe_" + ID_PITCH_FIRE_ARROW);
        ShapedRecipe pitchArrowRecipe = new ShapedRecipe(pitchArrowKey, createItem(ID_PITCH_FIRE_ARROW, 4));
        pitchArrowRecipe.shape(" A ", "ACA", "AMA");
        pitchArrowRecipe.setIngredient('A', Material.ARROW);
        pitchArrowRecipe.setIngredient('C', Material.COAL);
        pitchArrowRecipe.setIngredient('M', Material.MAGMA_CREAM);
        registerRecipeSafe(pitchArrowKey, pitchArrowRecipe);

        // 4. Nestor Mint Die: GOLD_BLOCK + IRON_BLOCK + DIAMOND + EMERALD
        NamespacedKey mintDieKey = new NamespacedKey(plugin, "recipe_" + ID_NESTOR_MINT_DIE);
        ShapedRecipe mintDieRecipe = new ShapedRecipe(mintDieKey, createItem(ID_NESTOR_MINT_DIE, 1));
        mintDieRecipe.shape(" D ", "G E", " I ");
        mintDieRecipe.setIngredient('D', Material.DIAMOND);
        mintDieRecipe.setIngredient('G', Material.GOLD_BLOCK);
        mintDieRecipe.setIngredient('E', Material.EMERALD);
        mintDieRecipe.setIngredient('I', Material.IRON_BLOCK);
        registerRecipeSafe(mintDieKey, mintDieRecipe);
    }

    private void registerRecipeSafe(NamespacedKey key, org.bukkit.inventory.Recipe recipe) {
        Bukkit.removeRecipe(key);
        if (Bukkit.addRecipe(recipe)) {
            registeredRecipes.add(key);
        }
    }

    private void tickSiegeAndProjectiles() {
        long now = System.currentTimeMillis();

        // Apply SLOWNESS I to players carrying the heavy battering ram in main hand
        for (Player player : Bukkit.getOnlinePlayers()) {
            ItemStack mainHand = player.getInventory().getItemInMainHand();
            if (ID_BATTERING_RAM.equals(getItemId(mainHand))) {
                player.addPotionEffect(new PotionEffect(
                        PotionEffectType.SLOWNESS,
                        30,
                        0,
                        false,
                        false,
                        true
                ));
            }
        }

        // Clean up expired structural breaches
        Iterator<Map.Entry<Location, BreachProgress>> breachIt = breachMap.entrySet().iterator();
        while (breachIt.hasNext()) {
            Map.Entry<Location, BreachProgress> entry = breachIt.next();
            if (now - entry.getValue().lastHitTimestamp > BREACH_EXPIRY_MS) {
                breachIt.remove();
            }
        }

        // Extinguish expired pitch-fire surfaces safely
        Iterator<Map.Entry<Location, Long>> fireIt = temporaryFireBlocks.entrySet().iterator();
        while (fireIt.hasNext()) {
            Map.Entry<Location, Long> entry = fireIt.next();
            if (now >= entry.getValue()) {
                Location loc = entry.getKey();
                if (loc.getWorld() != null && loc.getBlock().getType() == Material.FIRE) {
                    loc.getBlock().setType(Material.AIR, false);
                    loc.getWorld().spawnParticle(Particle.SMOKE, loc.clone().add(0.5, 0.2, 0.5), 6, 0.2, 0.1, 0.2, 0.01);
                }
                fireIt.remove();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBatteringRamBlockPlace(BlockPlaceEvent event) {
        if (ID_BATTERING_RAM.equals(getItemId(event.getItemInHand()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        Block clickedBlock = event.getClickedBlock();
        if (clickedBlock == null) {
            return;
        }

        Action action = event.getAction();
        ItemStack mainHand = player.getInventory().getItemInMainHand();
        ItemStack offHand = player.getInventory().getItemInOffHand();

        // 1. Check Nestor's Royal Coin Minting on Anvil
        if (action == Action.RIGHT_CLICK_BLOCK && isAnvil(clickedBlock.getType())) {
            if (ID_NESTOR_MINT_DIE.equals(getItemId(offHand)) && isMintingHammerOrTool(mainHand)) {
                event.setCancelled(true);
                handleCoinMinting(player, clickedBlock);
                return;
            }
        }

        // 2. Check Heavy Siege Battering Ram (Shift+Right-Click deploys 3D rolling ram via RollingRamManager)
        if ((action == Action.LEFT_CLICK_BLOCK || action == Action.RIGHT_CLICK_BLOCK)
                && ID_BATTERING_RAM.equals(getItemId(mainHand))) {
            if (event.useItemInHand() == org.bukkit.event.Event.Result.DENY
                    || (action == Action.RIGHT_CLICK_BLOCK && player.isSneaking())) {
                return;
            }
            event.setCancelled(true);
            handleBatteringRamImpact(player, clickedBlock, event.getBlockFace());
        }
    }

    private void handleBatteringRamImpact(Player player, Block rawBlock, BlockFace hitFace) {
        Block targetBlock = normalizeDoorOrGateBlock(rawBlock);
        int maxHits = getSiegeMaxHits(targetBlock.getType());
        if (maxHits <= 0) {
            if (player.getCooldown(Material.DARK_OAK_LOG) == 0) {
                player.sendActionBar(Component.text(
                        "Таран застосовується проти воріт, залізних дверей та кам'яних мурів!",
                        NamedTextColor.RED
                ));
            }
            return;
        }

        long now = System.currentTimeMillis();
        long nextAllowed = ramCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < nextAllowed || player.getCooldown(Material.DARK_OAK_LOG) > 0) {
            return;
        }
        ramCooldowns.put(player.getUniqueId(), now + RAM_COOLDOWN_MS);
        player.setCooldown(Material.DARK_OAK_LOG, RAM_COOLDOWN_TICKS);

        boolean hasHelper = hasNearbyRamHelper(player);
        int hitPower = hasHelper ? 2 : 1;

        Location keyLoc = targetBlock.getLocation();
        BreachProgress progress = breachMap.compute(keyLoc, (loc, existing) -> {
            if (existing == null || now - existing.lastHitTimestamp > BREACH_EXPIRY_MS) {
                return new BreachProgress(hitPower, maxHits, now);
            }
            existing.hits = Math.min(existing.maxHits, existing.hits + hitPower);
            existing.lastHitTimestamp = now;
            return existing;
        });

        World world = targetBlock.getWorld();
        Location effectCenter = targetBlock.getLocation().add(0.5, 0.5, 0.5);

        // Thunderous booming ram impact
        world.playSound(effectCenter, Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 1.7f, 0.65f);
        world.playSound(effectCenter, Sound.BLOCK_ANVIL_LAND, 0.85f, 0.55f);
        world.spawnParticle(
                Particle.BLOCK,
                effectCenter,
                38,
                0.35, 0.45, 0.35,
                0.15,
                targetBlock.getBlockData()
        );
        world.spawnParticle(Particle.CRIT, effectCenter, 18, 0.3, 0.3, 0.3, 0.12);
        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, effectCenter, 6, 0.25, 0.25, 0.25, 0.02);

        // Knock back defenders standing directly behind the door/wall
        knockbackDefendersBehindStructure(player, targetBlock, hitFace);

        String helperTag = hasHelper ? " (Спільний удар x2!)" : "";
        player.sendActionBar(Component.text("Пролом укріплення: ", NamedTextColor.GOLD)
                .append(Component.text("[" + progress.hits + "/" + progress.maxHits + "]", NamedTextColor.RED, TextDecoration.BOLD))
                .append(Component.text(helperTag, NamedTextColor.GREEN)));

        if (progress.hits >= progress.maxHits) {
            breachMap.remove(keyLoc);
            world.playSound(effectCenter, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 2.0f, 0.7f);
            world.playSound(effectCenter, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.15f);
            world.spawnParticle(
                    Particle.BLOCK,
                    effectCenter,
                    70,
                    0.45, 0.55, 0.45,
                    0.25,
                    targetBlock.getBlockData()
            );
            world.spawnParticle(Particle.EXPLOSION, effectCenter, 2, 0.2, 0.2, 0.2, 0.02);
            targetBlock.breakNaturally();

            player.sendMessage(Component.text("⚔ Таран розтрощив укріплення вщент!", NamedTextColor.GOLD));
        }
    }

    private boolean hasNearbyRamHelper(Player rammer) {
        Location loc = rammer.getLocation();
        for (Player other : rammer.getWorld().getPlayers()) {
            if (other.getUniqueId().equals(rammer.getUniqueId()) || other.isDead() || !other.isValid()) {
                continue;
            }
            if (other.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
                continue;
            }
            if (other.getLocation().distanceSquared(loc) <= 6.25) { // 2.5 blocks squared
                return true;
            }
        }
        return false;
    }

    private void knockbackDefendersBehindStructure(Player attacker, Block targetBlock, BlockFace hitFace) {
        Vector pushDir = attacker.getLocation().getDirection().setY(0).normalize();
        if (hitFace != null && hitFace.getModX() == 0 && hitFace.getModZ() == 0 && pushDir.lengthSquared() < 0.01) {
            pushDir = new Vector(0, 0.35, 0);
        }
        Location behindCenter = targetBlock.getLocation().add(0.5, 0.5, 0.5).add(pushDir.clone().multiply(1.3));
        for (Entity nearby : targetBlock.getWorld().getNearbyEntities(behindCenter, 2.2, 2.0, 2.2)) {
            if (nearby instanceof LivingEntity defender && !nearby.getUniqueId().equals(attacker.getUniqueId())) {
                Vector kb = pushDir.clone().multiply(1.15).setY(0.38);
                defender.setVelocity(defender.getVelocity().add(kb));
                defender.damage(2.0, attacker);
                if (defender instanceof Player defPlayer) {
                    defPlayer.sendActionBar(Component.text(
                            "Удар облогового тарана по воротах відкинув вас назад!",
                            NamedTextColor.RED
                    ));
                }
            }
        }
    }

    private Block normalizeDoorOrGateBlock(Block block) {
        if (block.getBlockData() instanceof Door && block.getBlockData() instanceof Bisected bisected) {
            if (bisected.getHalf() == Bisected.Half.TOP) {
                Block below = block.getRelative(BlockFace.DOWN);
                if (below.getBlockData() instanceof Door) {
                    return below;
                }
            }
        }
        return block;
    }

    private int getSiegeMaxHits(Material type) {
        if (type == Material.IRON_DOOR
                || Tag.DOORS.isTagged(type)
                || Tag.FENCE_GATES.isTagged(type)
                || Tag.TRAPDOORS.isTagged(type)
                || type == Material.IRON_BARS) {
            return 4;
        }
        if (Tag.WALLS.isTagged(type) || REINFORCED_MASONRY.contains(type)) {
            return 6;
        }
        return -1;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityShootBow(EntityShootBowEvent event) {
        ItemStack consumable = event.getConsumable();
        if (consumable == null) {
            return;
        }
        String customArrowId = getItemId(consumable);
        if (customArrowId == null) {
            return;
        }

        Entity proj = event.getProjectile();
        PersistentDataContainer pdc = proj.getPersistentDataContainer();

        if (ID_BODKIN_BOLT.equals(customArrowId)) {
            pdc.set(keys.projectileType, PersistentDataType.STRING, PROJECTILE_BODKIN);
            if (proj instanceof AbstractArrow arrow) {
                arrow.setPierceLevel((byte) 2);
                arrow.setVelocity(arrow.getVelocity().multiply(1.25));
                arrow.setCritical(true);
            }
            proj.getWorld().playSound(proj.getLocation(), Sound.ITEM_CROSSBOW_SHOOT, 1.3f, 1.35f);
            proj.getWorld().playSound(proj.getLocation(), Sound.BLOCK_GRINDSTONE_USE, 0.5f, 1.8f);
        } else if (ID_PITCH_FIRE_ARROW.equals(customArrowId)) {
            pdc.set(keys.projectileType, PersistentDataType.STRING, PROJECTILE_PITCH_FIRE);
            if (proj instanceof AbstractArrow arrow) {
                arrow.setFireTicks(1200);
                arrow.setVisualFire(true);
            }
            proj.getWorld().playSound(proj.getLocation(), Sound.ITEM_FIRECHARGE_USE, 1.1f, 1.15f);
            proj.getWorld().spawnParticle(Particle.FLAME, proj.getLocation(), 12, 0.15, 0.15, 0.15, 0.04);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBodkinAndPitchDamage(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Projectile projectile)) {
            return;
        }
        String projType = projectile.getPersistentDataContainer().get(keys.projectileType, PersistentDataType.STRING);
        if (projType == null || !(event.getEntity() instanceof LivingEntity target)) {
            return;
        }

        if (PROJECTILE_BODKIN.equals(projType)) {
            if (isWearingMetallicArmor(target)) {
                event.setDamage(event.getDamage() * 1.45);
                target.getWorld().playSound(target.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.1f, 0.75f);
                target.getWorld().playSound(target.getLocation(), Sound.BLOCK_ANVIL_PLACE, 0.65f, 1.65f);
                target.getWorld().spawnParticle(
                        Particle.ELECTRIC_SPARK,
                        target.getLocation().add(0, 1.1, 0),
                        24,
                        0.3, 0.4, 0.3,
                        0.12
                );
            }

            if (target instanceof Player targetPlayer) {
                boolean holdingShield = targetPlayer.getInventory().getItemInMainHand().getType() == Material.SHIELD
                        || targetPlayer.getInventory().getItemInOffHand().getType() == Material.SHIELD;
                if (targetPlayer.isBlocking() || holdingShield) {
                    targetPlayer.setCooldown(Material.SHIELD, 100);
                    targetPlayer.clearActiveItem();
                    targetPlayer.getWorld().playSound(targetPlayer.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.3f, 0.85f);
                    targetPlayer.sendActionBar(Component.text(
                            "Бронебійний бодкін пробив ваш щит наскрізь!",
                            NamedTextColor.RED
                    ));
                    if (projectile.getShooter() instanceof Player shooter) {
                        shooter.sendActionBar(Component.text(
                                "Бодкін розколов захист щита цілі!",
                                NamedTextColor.GOLD
                        ));
                    }
                }
            }
        } else if (PROJECTILE_PITCH_FIRE.equals(projType)) {
            target.setFireTicks(Math.max(target.getFireTicks(), 140));
            Location hitLoc = target.getLocation().add(0, 1.0, 0);
            target.getWorld().spawnParticle(Particle.FLAME, hitLoc, 28, 0.35, 0.45, 0.35, 0.06);
            target.getWorld().spawnParticle(Particle.LAVA, hitLoc, 10, 0.25, 0.3, 0.25, 0.04);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileHit(ProjectileHitEvent event) {
        Projectile projectile = event.getEntity();
        String projType = projectile.getPersistentDataContainer().get(keys.projectileType, PersistentDataType.STRING);
        if (!PROJECTILE_PITCH_FIRE.equals(projType)) {
            return;
        }

        Location hitLoc = projectile.getLocation();
        World world = hitLoc.getWorld();
        world.playSound(hitLoc, Sound.ITEM_FIRECHARGE_USE, 1.1f, 0.9f);
        world.playSound(hitLoc, Sound.BLOCK_FIRE_AMBIENT, 1.2f, 1.0f);
        world.spawnParticle(Particle.FLAME, hitLoc, 35, 0.4, 0.35, 0.4, 0.05);
        world.spawnParticle(Particle.LAVA, hitLoc, 12, 0.3, 0.25, 0.3, 0.04);
        world.spawnParticle(Particle.LARGE_SMOKE, hitLoc, 10, 0.3, 0.3, 0.3, 0.02);

        if (event.getHitEntity() instanceof LivingEntity directTarget) {
            directTarget.setFireTicks(Math.max(directTarget.getFireTicks(), 140));
        }

        Block hitBlock = event.getHitBlock();
        BlockFace hitFace = event.getHitBlockFace();
        if (hitBlock != null && hitFace != null) {
            Block adjacent = hitBlock.getRelative(hitFace);
            if (adjacent.getType().isAir()) {
                adjacent.setType(Material.FIRE, false);
                temporaryFireBlocks.put(adjacent.getLocation(), System.currentTimeMillis() + 6000L);
            } else if (hitBlock.getRelative(BlockFace.UP).getType().isAir()) {
                Block above = hitBlock.getRelative(BlockFace.UP);
                above.setType(Material.FIRE, false);
                temporaryFireBlocks.put(above.getLocation(), System.currentTimeMillis() + 6000L);
            }
            projectile.remove();
        }
    }

    private boolean isWearingMetallicArmor(LivingEntity entity) {
        if (entity.getEquipment() == null) {
            return false;
        }
        for (ItemStack armor : entity.getEquipment().getArmorContents()) {
            if (armor == null || armor.getType().isAir()) {
                continue;
            }
            String name = armor.getType().name();
            if (name.startsWith("IRON_")
                    || name.startsWith("DIAMOND_")
                    || name.startsWith("NETHERITE_")
                    || name.startsWith("CHAINMAIL_")) {
                return true;
            }
        }
        return false;
    }

    private void handleCoinMinting(Player player, Block anvilBlock) {
        Location anvilTop = anvilBlock.getLocation().add(0.5, 1.05, 0.5);
        World world = anvilBlock.getWorld();

        // Hardcoded Owner Check: ONLY Nestor_Churin may mint coins with the royal die
        if (!NestoriumKeys.isOwner(player)) {
            world.playSound(anvilTop, Sound.BLOCK_ANVIL_LAND, 1.0f, 0.5f);
            world.playSound(anvilTop, Sound.ENTITY_VILLAGER_NO, 1.0f, 0.85f);
            world.spawnParticle(Particle.SMOKE, anvilTop, 16, 0.25, 0.15, 0.25, 0.02);
            player.sendMessage(Component.text(
                    "Лише власник світу Нестор (Nestor_Churin) має право карбувати монету цим чеканом!",
                    NamedTextColor.RED
            ));
            return;
        }

        long now = System.currentTimeMillis();
        if (now < mintCooldowns.getOrDefault(player.getUniqueId(), 0L)) {
            return;
        }
        mintCooldowns.put(player.getUniqueId(), now + MINT_COOLDOWN_MS);

        boolean preferSilver = player.isSneaking();
        ItemStack mintedCoins = null;
        String coinLabel = null;

        if (!preferSilver && consumeOneMaterial(player, Material.GOLD_INGOT)) {
            mintedCoins = buildGoldFlorin(4, player.getName());
            coinLabel = "4x Золотий Флорин Нестора";
        } else if (consumeOneMaterial(player, Material.IRON_INGOT)) {
            mintedCoins = buildSilverDenarius(4, player.getName());
            coinLabel = "4x Срібний Денарій Нестора";
        } else if (preferSilver && consumeOneMaterial(player, Material.GOLD_INGOT)) {
            mintedCoins = buildGoldFlorin(4, player.getName());
            coinLabel = "4x Золотий Флорин Нестора";
        }

        if (mintedCoins == null) {
            world.playSound(anvilTop, Sound.BLOCK_METAL_PRESSURE_PLATE_CLICK_OFF, 1.0f, 0.8f);
            player.sendMessage(Component.text(
                    "Для карбування потрібен Золотий злиток (Флорини) або Залізний злиток (Денарії) в інвентарі!",
                    NamedTextColor.YELLOW
            ));
            return;
        }

        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(mintedCoins);
        for (ItemStack leftover : leftovers.values()) {
            world.dropItemNaturally(anvilTop, leftover);
        }

        world.playSound(anvilTop, Sound.BLOCK_ANVIL_USE, 1.15f, 1.35f);
        world.playSound(anvilTop, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.45f);
        world.playSound(anvilTop, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.4f, 1.25f);
        world.spawnParticle(Particle.WAX_ON, anvilTop, 22, 0.25, 0.15, 0.25, 0.08);
        world.spawnParticle(Particle.ELECTRIC_SPARK, anvilTop, 18, 0.2, 0.2, 0.2, 0.1);
        world.spawnParticle(Particle.CRIT, anvilTop, 12, 0.2, 0.15, 0.2, 0.06);

        player.sendActionBar(Component.text("Викарбувано: ", NamedTextColor.GOLD)
                .append(Component.text(coinLabel, NamedTextColor.YELLOW, TextDecoration.BOLD)));
    }

    private boolean consumeOneMaterial(Player player, Material material) {
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = contents[i];
            if (stack != null && stack.getType() == material && getItemId(stack) == null) {
                int newAmount = stack.getAmount() - 1;
                if (newAmount <= 0) {
                    player.getInventory().setItem(i, null);
                } else {
                    stack.setAmount(newAmount);
                }
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPrepareItemCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (item == null || !item.hasItemMeta()) {
                continue;
            }
            PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
            String id = pdc.get(keys.itemId, PersistentDataType.STRING);
            boolean hasCoinSig = pdc.has(keys.coinSignature, PersistentDataType.STRING);
            if (hasCoinSig || (id != null && hasItem(id))) {
                event.getInventory().setResult(new ItemStack(Material.AIR));
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPrepareSmithing(PrepareSmithingEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (item != null && ID_NESTOR_MINT_DIE.equals(getItemId(item))) {
                event.setResult(new ItemStack(Material.AIR));
                return;
            }
        }
    }

    private boolean isAnvil(Material type) {
        return type == Material.ANVIL
                || type == Material.CHIPPED_ANVIL
                || type == Material.DAMAGED_ANVIL;
    }

    private boolean isMintingHammerOrTool(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        String customId = getItemId(item);
        if ("blacksmith_hammer".equals(customId)) {
            return true;
        }
        String matName = item.getType().name();
        return matName.endsWith("_PICKAXE")
                || matName.endsWith("_AXE")
                || matName.endsWith("_SHOVEL")
                || item.getType() == Material.MACE;
    }

    private String getItemId(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }
}
