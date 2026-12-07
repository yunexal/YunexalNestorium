package com.yunexal.nestorium.survival;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Lightable;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Module 21: Primitive Stone-Age Crafting, Firecraft, Poison & Dairy Realism,
 * Underwater Air-Pocket Fix, and Realistic Biome Fishing / Traps.
 */
public class PrimitiveSurvivalAndFishingManager implements Listener {

    public static final String ID_FLINT_HATCHET = "flint_hatchet";
    public static final String ID_FLINT_PICKAXE = "flint_pickaxe";
    public static final String ID_FLINT_AXE = "flint_axe";
    public static final String ID_FLINT_SHOVEL = "flint_shovel";
    public static final String ID_FLINT_SWORD = "flint_sword";
    public static final String ID_FLINT_HOE = "flint_hoe";
    public static final String ID_UNLIT_TORCH = "unlit_torch";
    public static final String ID_FIRE_DRILL = "fire_drill";
    public static final String ID_SOUR_CHEESE = "sour_cheese";
    public static final String ID_HONEY_BANDAGE = "honey_bandage";
    public static final String ID_EARTHWORM = "earthworm";
    public static final String ID_FISH_TRAP = "fish_trap";

    private static final long MILK_SPOIL_MS = 20L * 60L * 1000L;
    private static final long FIRE_DRILL_DURATION_MS = 4000L;
    private static final long TRAP_INTERVAL_MS = 10L * 60L * 1000L;
    private static final long TRAP_BAIT_INTERVAL_MS = 3L * 60L * 1000L;

    private static final Set<Material> RAW_RISKY_FOODS = Set.of(
            Material.BEEF, Material.PORKCHOP, Material.CHICKEN, Material.MUTTON, Material.RABBIT,
            Material.COD, Material.SALMON, Material.TROPICAL_FISH, Material.PUFFERFISH,
            Material.ROTTEN_FLESH, Material.SPIDER_EYE, Material.POTATO, Material.POISONOUS_POTATO
    );

    private static final Set<PotionEffectType> NEGATIVE_EFFECTS = Set.of(
            PotionEffectType.POISON, PotionEffectType.WITHER, PotionEffectType.WEAKNESS,
            PotionEffectType.SLOWNESS, PotionEffectType.NAUSEA, PotionEffectType.BLINDNESS,
            PotionEffectType.HUNGER, PotionEffectType.MINING_FATIGUE, PotionEffectType.DARKNESS,
            PotionEffectType.BAD_OMEN, PotionEffectType.UNLUCK
    );

    private static final Set<Material> VANILLA_TREASURE_FISH = Set.of(
            Material.ENCHANTED_BOOK, Material.BOW, Material.FISHING_ROD,
            Material.NAME_TAG, Material.SADDLE, Material.NAUTILUS_SHELL
    );

    private static final BlockFace[] HORIZONTAL_FACES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Map<UUID, Long> punchCooldowns = new HashMap<>();
    private final Map<UUID, FireDrillSession> drillSessions = new HashMap<>();
    private final Map<UUID, Integer> airPocketAir = new HashMap<>();
    private final Map<UUID, Long> drownDamageTick = new HashMap<>();
    private final Map<String, FishTrapEntry> fishTraps = new HashMap<>();

    private File trapDataFile;
    private BukkitTask mainTickTask;
    private BukkitTask milkAndTrapTask;

    public PrimitiveSurvivalAndFishingManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
    }

    public void start() {
        registerRecipes();
        loadFishTraps();
        mainTickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickSurvivalSystems, 5L, 5L);
        milkAndTrapTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickMilkAndFishTraps, 100L, 100L);
    }

    public void shutdown() {
        if (mainTickTask != null) {
            mainTickTask.cancel();
            mainTickTask = null;
        }
        if (milkAndTrapTask != null) {
            milkAndTrapTask.cancel();
            milkAndTrapTask = null;
        }
        saveFishTraps();
        for (NamespacedKey key : registeredRecipes) {
            Bukkit.removeRecipe(key);
        }
        registeredRecipes.clear();
        drillSessions.clear();
        airPocketAir.clear();
        punchCooldowns.clear();
        drownDamageTick.clear();
    }

    public List<String> getItemIds() {
        return List.of(
                ID_FLINT_HATCHET, ID_FLINT_PICKAXE, ID_FLINT_AXE, ID_FLINT_SHOVEL,
                ID_FLINT_SWORD, ID_FLINT_HOE, ID_UNLIT_TORCH, ID_FIRE_DRILL,
                ID_SOUR_CHEESE, ID_HONEY_BANDAGE, ID_EARTHWORM, ID_FISH_TRAP
        );
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) {
            return null;
        }
        int safe = Math.max(1, amount);
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_FLINT_HATCHET -> createFlintTool(Material.STONE_AXE, ID_FLINT_HATCHET, "Кремінний Тесак", 6101,
                    List.of("Первісний інструмент для першої деревини", "Виготовляється з кременю, нитки та палиці"), safe);
            case ID_FLINT_PICKAXE -> createFlintTool(Material.STONE_PICKAXE, ID_FLINT_PICKAXE, "Кремінне Кайло", 6102,
                    List.of("Зв'язане жилкою гостре кайло кам'яної доби"), safe);
            case ID_FLINT_AXE -> createFlintTool(Material.STONE_AXE, ID_FLINT_AXE, "Кремінна Сокира", 6103,
                    List.of("Міцна кам'яна сокира мисливця"), safe);
            case ID_FLINT_SHOVEL -> createFlintTool(Material.STONE_SHOVEL, ID_FLINT_SHOVEL, "Кремінна Лопата", 6104,
                    List.of("Зручна лопата для землі та гравію"), safe);
            case ID_FLINT_SWORD -> createFlintTool(Material.STONE_SWORD, ID_FLINT_SWORD, "Кремінний Кинджал", 6105,
                    List.of("Грубий сколотий клинок для оборони"), safe);
            case ID_FLINT_HOE -> createFlintTool(Material.STONE_HOE, ID_FLINT_HOE, "Кремінна Мотика", 6106,
                    List.of("Первісна мотика для розпушування ґрунту"), safe);
            case ID_UNLIT_TORCH -> createSimpleCustomItem(Material.STICK, ID_UNLIT_TORCH, "Незапалений Смолоскип",
                    NamedTextColor.YELLOW, 6112,
                    List.of("Просмолена палиця без вогню", "Підпаліть від багаття, кресала або свердла"), safe);
            case ID_FIRE_DRILL -> createSimpleCustomItem(Material.STICK, ID_FIRE_DRILL, "Свердло для Вогню (Дві Палиці)",
                    NamedTextColor.GOLD, 6113,
                    List.of("Утримуйте ПКМ 4 сек по блоку для висікання іскри (65%)", "Може запалити смолоскип у лівій руці"), safe);
            case ID_SOUR_CHEESE -> createSimpleCustomItem(Material.BREAD, ID_SOUR_CHEESE, "Кислий Сир",
                    NamedTextColor.YELLOW, 6110,
                    List.of("Сир, що згорнувся зі старого молока", "Втамовує голод у далекій дорозі"), safe);
            case ID_HONEY_BANDAGE -> createSimpleCustomItem(Material.PAPER, ID_HONEY_BANDAGE, "Медова Пов'язка",
                    NamedTextColor.GOLD, 6111,
                    List.of("Антисептичний компрес із меду та тканини", "Зменшує кровотечу та загоює рани"), safe);
            case ID_EARTHWORM -> createSimpleCustomItem(Material.CLAY_BALL, ID_EARTHWORM, "Дощовий Черв'як",
                    NamedTextColor.RED, 6114,
                    List.of("Жива наживка для риболовлі", "Тримайте у лівій руці або покладіть у Вершу"), safe);
            case ID_FISH_TRAP -> createSimpleCustomItem(Material.BARREL, ID_FISH_TRAP, "Рибальська Верша",
                    NamedTextColor.AQUA, 6115,
                    List.of("Плетена пастка для пасивного лову риби", "Встановіть під водою (глибина ≥ 2) і покладіть черв'яка"), safe);
            default -> null;
        };
    }

    private ItemStack createFlintTool(Material mat, String id, String name, int cmd, List<String> loreLines, int amount) {
        return createSimpleCustomItem(mat, id, name, NamedTextColor.GRAY, cmd, loreLines, amount);
    }

    private ItemStack createSimpleCustomItem(Material mat, String id, String name, NamedTextColor color,
                                             int cmd, List<String> loreLines, int amount) {
        ItemStack item = new ItemStack(mat, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
            meta.setCustomModelData(cmd);
            List<Component> lore = new ArrayList<>();
            for (String line : loreLines) {
                lore.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, id);
            item.setItemMeta(meta);
        }
        return item;
    }

    public boolean isCustomItem(ItemStack item, String expectedId) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        String id = item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
        return expectedId.equals(id);
    }

    private void registerRecipes() {
        addShapedRecipe("recipe_flint_hatchet", createItem(ID_FLINT_HATCHET, 1),
                new String[]{"FS", " T"},
                Map.of('F', Material.FLINT, 'S', Material.STRING, 'T', Material.STICK));

        addShapedRecipe("recipe_flint_pickaxe", createItem(ID_FLINT_PICKAXE, 1),
                new String[]{"FSF", " T ", " T "},
                Map.of('F', Material.FLINT, 'S', Material.STRING, 'T', Material.STICK));

        addShapedRecipe("recipe_flint_axe", createItem(ID_FLINT_AXE, 1),
                new String[]{"FF ", "ST ", " T "},
                Map.of('F', Material.FLINT, 'S', Material.STRING, 'T', Material.STICK));

        addShapedRecipe("recipe_flint_shovel", createItem(ID_FLINT_SHOVEL, 1),
                new String[]{" F ", " S ", " T "},
                Map.of('F', Material.FLINT, 'S', Material.STRING, 'T', Material.STICK));

        addShapedRecipe("recipe_flint_sword", createItem(ID_FLINT_SWORD, 1),
                new String[]{" F ", "FSF", " T "},
                Map.of('F', Material.FLINT, 'S', Material.STRING, 'T', Material.STICK));

        addShapedRecipe("recipe_flint_hoe", createItem(ID_FLINT_HOE, 1),
                new String[]{"FS ", " T ", " T "},
                Map.of('F', Material.FLINT, 'S', Material.STRING, 'T', Material.STICK));

        addShapedRecipe("recipe_unlit_torch_coal", createItem(ID_UNLIT_TORCH, 4),
                new String[]{"C", "T"},
                Map.of('C', Material.COAL, 'T', Material.STICK));

        addShapedRecipe("recipe_unlit_torch_charcoal", createItem(ID_UNLIT_TORCH, 4),
                new String[]{"C", "T"},
                Map.of('C', Material.CHARCOAL, 'T', Material.STICK));

        addShapedRecipe("recipe_fire_drill", createItem(ID_FIRE_DRILL, 1),
                new String[]{"T", "T"},
                Map.of('T', Material.STICK));

        addShapedRecipe("recipe_honey_bandage", createItem(ID_HONEY_BANDAGE, 1),
                new String[]{"S S", "PBP", " S "},
                Map.of('S', Material.STRING, 'P', Material.PAPER, 'B', Material.HONEY_BOTTLE));

        addShapedRecipe("recipe_fish_trap", createItem(ID_FISH_TRAP, 1),
                new String[]{"TS ", "S S", " TS"},
                Map.of('T', Material.STICK, 'S', Material.STRING));
    }

    private void addShapedRecipe(String keyName, ItemStack result, String[] shape, Map<Character, Material> ingredients) {
        NamespacedKey key = new NamespacedKey(plugin, keyName);
        Bukkit.removeRecipe(key);
        ShapedRecipe recipe = new ShapedRecipe(key, result);
        recipe.shape(shape);
        for (Map.Entry<Character, Material> entry : ingredients.entrySet()) {
            recipe.setIngredient(entry.getKey(), entry.getValue());
        }
        Bukkit.addRecipe(recipe);
        registeredRecipes.add(key);
    }

    // =========================================================================
    // A2: ЗАБОРОНА РУЧНОЇ РУБКИ, СКОЛ КРЕМЕНЮ, ЧЕРВ'ЯКИ В ҐРУНТІ
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlock();
        Material type = block.getType();

        String trapKey = toBlockKey(block.getLocation());
        if (type == Material.BARREL && fishTraps.containsKey(trapKey)) {
            handleFishTrapBreak(event, block, trapKey);
            return;
        }

        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        ItemStack main = player.getInventory().getItemInMainHand();
        if (Tag.LOGS.isTagged(type) && !isChoppingAxe(main)) {
            event.setCancelled(true);
            warnNoAxe(player, true);
            return;
        }

        if (!event.isDropItems() || hasSilkTouch(main)) {
            return;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        if (Tag.LEAVES.isTagged(type) && main.getType() != Material.SHEARS && rng.nextDouble() < 0.22) {
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), new ItemStack(Material.STICK, 1));
        } else if (type == Material.GRAVEL && rng.nextDouble() < 0.28) {
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), new ItemStack(Material.FLINT, 1));
        } else if (isEarthwormSoil(type)) {
            String toolName = main.getType().name();
            double chance = (toolName.endsWith("_SHOVEL") || toolName.endsWith("_HOE")) ? 0.14 : 0.05;
            if (rng.nextDouble() < chance) {
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), createItem(ID_EARTHWORM, 1));
            }
        }
    }

    private boolean isChoppingAxe(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        return item.getType().name().endsWith("_AXE")
                || isCustomItem(item, ID_FLINT_HATCHET)
                || isCustomItem(item, ID_FLINT_AXE);
    }

    private boolean hasSilkTouch(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().hasEnchant(Enchantment.SILK_TOUCH);
    }

    private boolean isEarthwormSoil(Material mat) {
        return mat == Material.DIRT || mat == Material.GRASS_BLOCK || mat == Material.COARSE_DIRT
                || mat == Material.ROOTED_DIRT || mat == Material.PODZOL || mat == Material.MUD;
    }

    private void warnNoAxe(Player player, boolean bruise) {
        long now = System.currentTimeMillis();
        long last = punchCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - last >= 1500L) {
            punchCooldowns.put(player.getUniqueId(), now);
            player.sendActionBar(Component.text("Голіруч дерево не зрубати! Змайструйте Кремінний Тесак (Кремінь + Палиця + Нитка)", NamedTextColor.RED));
            player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 0.9f);
            if (bruise && player.getHealth() > 2.0) {
                player.setHealth(Math.max(1.0, player.getHealth() - 0.5));
            }
        }
    }

    // =========================================================================
    // A8: ПІДПАЛ СМОЛОСКИПІВ, СВЕРДЛО ДЛЯ ВОГНЮ, ПОЖЕЖА ТА ГАСІННЯ
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        Action action = event.getAction();
        Block clicked = event.getClickedBlock();
        ItemStack main = player.getInventory().getItemInMainHand();
        ItemStack off = player.getInventory().getItemInOffHand();

        if (action == Action.LEFT_CLICK_BLOCK && clicked != null
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE)
                && Tag.LOGS.isTagged(clicked.getType()) && !isChoppingAxe(main)) {
            warnNoAxe(player, false);
            return;
        }

        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.RIGHT_CLICK_AIR) {
            return;
        }

        if (isCustomItem(main, ID_HONEY_BANDAGE)) {
            event.setCancelled(true);
            applyHoneyBandage(player, player, main);
            return;
        }

        if (action == Action.RIGHT_CLICK_BLOCK && clicked != null && isCustomItem(main, ID_UNLIT_TORCH)) {
            if (isIgnitionSourceBlock(clicked)) {
                event.setCancelled(true);
                igniteOneUnlitTorch(player, true);
                return;
            }
            if (off.getType() == Material.FLINT_AND_STEEL) {
                event.setCancelled(true);
                igniteOneUnlitTorch(player, true);
                return;
            }
        }

        if (main.getType() == Material.FLINT_AND_STEEL && isCustomItem(off, ID_UNLIT_TORCH)) {
            event.setCancelled(true);
            igniteOneUnlitTorch(player, false);
            return;
        }

        if (action == Action.RIGHT_CLICK_BLOCK && clicked != null && isCustomItem(main, ID_FIRE_DRILL)) {
            event.setCancelled(true);
            handleFireDrillClick(player, clicked, event.getBlockFace());
        }
    }

    private boolean isIgnitionSourceBlock(Block block) {
        Material m = block.getType();
        if (m == Material.FIRE || m == Material.SOUL_FIRE || m == Material.LAVA || m == Material.TORCH || m == Material.SOUL_TORCH) {
            return true;
        }
        if (block.getBlockData() instanceof Lightable lightable) {
            return lightable.isLit();
        }
        return false;
    }

    private void igniteOneUnlitTorch(Player player, boolean unlitInMainHand) {
        PlayerInventory inv = player.getInventory();
        ItemStack source = unlitInMainHand ? inv.getItemInMainHand() : inv.getItemInOffHand();
        if (!isCustomItem(source, ID_UNLIT_TORCH)) {
            return;
        }
        decrementStack(source, 1);
        giveOrDrop(player, new ItemStack(Material.TORCH, 1));
        player.getWorld().playSound(player.getLocation(), Sound.ITEM_FIRECHARGE_USE, 0.8f, 1.3f);
        player.getWorld().spawnParticle(Particle.FLAME, player.getEyeLocation().add(player.getLocation().getDirection().multiply(0.6)), 6, 0.1, 0.1, 0.1, 0.01);
    }

    private void handleFireDrillClick(Player player, Block target, BlockFace face) {
        long now = System.currentTimeMillis();
        FireDrillSession session = drillSessions.get(player.getUniqueId());
        String blockKey = toBlockKey(target.getLocation());
        if (session == null || !session.blockKey.equals(blockKey) || now - session.lastClickMs > 1200L) {
            session = new FireDrillSession(blockKey, face, now, now);
            drillSessions.put(player.getUniqueId(), session);
            player.sendActionBar(Component.text("Розпалюєте вогонь паличками... утримуйте ПКМ 4 сек", NamedTextColor.GOLD));
            return;
        }

        session.lastClickMs = now;
        long elapsed = now - session.startMs;
        int pct = (int) Math.min(100, (elapsed * 100L) / FIRE_DRILL_DURATION_MS);
        Location fxLoc = target.getRelative(face).getLocation().add(0.5, 0.25, 0.5);
        player.getWorld().spawnParticle(Particle.SMOKE, fxLoc, 3, 0.1, 0.1, 0.1, 0.01);
        player.playSound(fxLoc, Sound.BLOCK_WOOD_STEP, 0.5f, 1.4f);

        if (elapsed < FIRE_DRILL_DURATION_MS) {
            player.sendActionBar(Component.text("Тертя деревини: " + pct + "%", NamedTextColor.YELLOW));
            return;
        }

        drillSessions.remove(player.getUniqueId());
        ItemStack main = player.getInventory().getItemInMainHand();
        ItemStack off = player.getInventory().getItemInOffHand();

        if (ThreadLocalRandom.current().nextDouble() < 0.65) {
            boolean didSomething = false;
            if (isCustomItem(off, ID_UNLIT_TORCH)) {
                igniteOneUnlitTorch(player, false);
                didSomething = true;
            } else if (target.getBlockData() instanceof Lightable lightable && !lightable.isLit()) {
                lightable.setLit(true);
                target.setBlockData(lightable);
                didSomething = true;
            } else {
                Block fireSpot = target.getRelative(face);
                if (fireSpot.getType().isAir()) {
                    fireSpot.setType(Material.FIRE);
                    didSomething = true;
                }
            }
            if (didSomething) {
                player.getWorld().playSound(fxLoc, Sound.ITEM_FLINTANDSTEEL_USE, 1.0f, 1.0f);
                player.getWorld().spawnParticle(Particle.FLAME, fxLoc, 14, 0.2, 0.2, 0.2, 0.03);
                player.sendActionBar(Component.text("Іскра зайнялася! Вогонь розведено.", NamedTextColor.GREEN));
            }
            if (ThreadLocalRandom.current().nextDouble() < 0.50) {
                decrementStack(main, 1);
            }
        } else {
            player.playSound(fxLoc, Sound.BLOCK_WOOD_BREAK, 0.7f, 1.6f);
            player.sendActionBar(Component.text("Паличка задимілась, але іскра згасла... Спробуйте ще.", NamedTextColor.RED));
            if (ThreadLocalRandom.current().nextDouble() < 0.35) {
                decrementStack(main, 1);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFireDamageSpread(BlockIgniteEvent event) {
        if (event.getCause() == BlockIgniteEvent.IgniteCause.LIGHTNING
                || event.getCause() == BlockIgniteEvent.IgniteCause.SPREAD) {
            accelerateWoodFire(event.getBlock());
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onWoodBurn(BlockBurnEvent event) {
        accelerateWoodFire(event.getBlock());
    }

    private void accelerateWoodFire(Block origin) {
        Boolean doFireTick = origin.getWorld().getGameRuleValue(GameRule.DO_FIRE_TICK);
        if (doFireTick != null && !doFireTick) {
            return;
        }
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        if (rng.nextDouble() > 0.35) {
            return;
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            Block cand = origin.getRelative(rng.nextInt(-2, 3), rng.nextInt(-1, 2), rng.nextInt(-2, 3));
            if (isWoodFireFuel(cand.getType())) {
                Block above = cand.getRelative(BlockFace.UP);
                if (above.getType().isAir()) {
                    above.setType(Material.FIRE);
                    return;
                }
            }
        }
    }

    private boolean isWoodFireFuel(Material mat) {
        return Tag.PLANKS.isTagged(mat) || Tag.WOODEN_STAIRS.isTagged(mat)
                || Tag.WOODEN_SLABS.isTagged(mat) || Tag.LOGS.isTagged(mat)
                || Tag.FENCES.isTagged(mat);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (event.getBucket() != Material.WATER_BUCKET) {
            return;
        }
        Block center = event.getBlock();
        int extinguished = 0;
        for (int dx = -3; dx <= 3; dx++) {
            for (int dy = -3; dy <= 3; dy++) {
                for (int dz = -3; dz <= 3; dz++) {
                    if (dx * dx + dy * dy + dz * dz > 10) {
                        continue;
                    }
                    Block b = center.getRelative(dx, dy, dz);
                    if (b.getType() == Material.FIRE || b.getType() == Material.SOUL_FIRE) {
                        b.setType(Material.AIR);
                        extinguished++;
                    } else if ((b.getType() == Material.CAMPFIRE || b.getType() == Material.SOUL_CAMPFIRE)
                            && b.getBlockData() instanceof Lightable lightable && lightable.isLit()) {
                        lightable.setLit(false);
                        b.setBlockData(lightable);
                        extinguished++;
                    }
                }
            }
        }
        if (extinguished > 0) {
            center.getWorld().playSound(center.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 1.0f, 1.0f);
            center.getWorld().spawnParticle(Particle.CLOUD, center.getLocation().add(0.5, 0.5, 0.5), 18, 1.5, 0.6, 1.5, 0.02);
            event.getPlayer().sendActionBar(Component.text("Ви загасили полум'я у радіусі 3 блоків (" + extinguished + " осередків)", NamedTextColor.AQUA));
        }
    }

    // =========================================================================
    // A6: МОЛОКО, МЕД, МЕДОВА ПОВ'ЯЗКА ТА РИЗИК СИРИХ ПРОДУКТІВ
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack main = player.getInventory().getItemInMainHand();
        Entity clicked = event.getRightClicked();

        if (isCustomItem(main, ID_HONEY_BANDAGE) && clicked instanceof Player target) {
            event.setCancelled(true);
            applyHoneyBandage(player, target, main);
            return;
        }

        if (main.getType() == Material.BUCKET) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> stampUnmarkedMilkBuckets(player), 1L);
        }
    }

    private void applyHoneyBandage(Player medic, Player target, ItemStack bandage) {
        double maxHp = target.getAttribute(Attribute.MAX_HEALTH) != null
                ? target.getAttribute(Attribute.MAX_HEALTH).getValue()
                : 20.0;
        target.setHealth(Math.min(maxHp, target.getHealth() + 4.0));
        target.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 80, 1, false, true, true));

        PersistentDataContainer pdc = target.getPersistentDataContainer();
        int bleed = pdc.getOrDefault(keys.bleedingTicks, PersistentDataType.INTEGER, 0);
        if (bleed > 0) {
            int nextBleed = Math.max(0, bleed - 600);
            if (nextBleed == 0) {
                pdc.remove(keys.bleedingTicks);
            } else {
                pdc.set(keys.bleedingTicks, PersistentDataType.INTEGER, nextBleed);
            }
        }

        decrementStack(bandage, 1);
        target.getWorld().playSound(target.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 1.3f);
        target.getWorld().spawnParticle(Particle.HEART, target.getLocation().add(0, 1.2, 0), 5, 0.3, 0.3, 0.3, 0.02);
        if (medic.equals(target)) {
            medic.sendMessage(Component.text("Ви наклали Медову Пов'язку: рана очищена та перев'язана.", NamedTextColor.GREEN));
        } else {
            medic.sendMessage(Component.text("Ви перев'язали " + target.getName() + " Медовою Пов'язкою.", NamedTextColor.GREEN));
            target.sendMessage(Component.text(medic.getName() + " наклав вам Медову Пов'язку.", NamedTextColor.GREEN));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        Material type = item.getType();

        if (isCustomItem(item, ID_SOUR_CHEESE)) {
            if (ThreadLocalRandom.current().nextDouble() < 0.15) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 100, 0, false, true, true));
            }
            return;
        }

        if (type == Material.MILK_BUCKET) {
            List<PotionEffect> preserved = new ArrayList<>();
            for (PotionEffect effect : player.getActivePotionEffects()) {
                if (NEGATIVE_EFFECTS.contains(effect.getType())) {
                    preserved.add(new PotionEffect(
                            effect.getType(), effect.getDuration(), effect.getAmplifier(),
                            effect.isAmbient(), effect.hasParticles(), effect.hasIcon()));
                }
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (PotionEffect eff : preserved) {
                    player.addPotionEffect(eff);
                }
                player.setFoodLevel(Math.min(20, player.getFoodLevel() + 2));
                player.sendMessage(Component.text("Молоко трохи втамувало голод, але хвороби та отруєння ним не лікуються!", NamedTextColor.YELLOW));
            }, 1L);
            return;
        }

        if (type == Material.HONEY_BOTTLE) {
            PotionEffect poison = player.getPotionEffect(PotionEffectType.POISON);
            if (poison != null) {
                PotionEffect copy = new PotionEffect(PotionEffectType.POISON, poison.getDuration(),
                        poison.getAmplifier(), poison.isAmbient(), poison.hasParticles(), poison.hasIcon());
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    player.addPotionEffect(copy);
                    player.sendMessage(Component.text("Сирий мед не нейтралізує отруту — застосовуйте лікувальні зілля або примочки!", NamedTextColor.YELLOW));
                }, 1L);
            }
            return;
        }

        if (RAW_RISKY_FOODS.contains(type)) {
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            boolean guaranteedBad = type == Material.ROTTEN_FLESH || type == Material.PUFFERFISH || type == Material.POISONOUS_POTATO;
            if (guaranteedBad || rng.nextDouble() < 0.85) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 160, 0, false, true, true));
                player.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 240, 1, false, true, true));
            }
            if (guaranteedBad || rng.nextDouble() < 0.65) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 120, 0, false, true, true));
                player.sendMessage(Component.text("Сирий продукт викликав важке отруєння! Приготуйте їжу на багатті або у печі.", NamedTextColor.RED));
            }
        }
    }

    // =========================================================================
    // A9: РЕАЛІСТИЧНА РИБОЛОВЛЯ ТА ПІДВОДНА ВЕРША
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerFish(PlayerFishEvent event) {
        Player player = event.getPlayer();
        PlayerFishEvent.State state = event.getState();

        if (state == PlayerFishEvent.State.FISHING) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (event.getHook().isValid() && !isValidFishingPool(event.getHook().getLocation())) {
                    event.getHook().remove();
                    player.sendActionBar(Component.text("Мілка калюжа! Потрібна водойма від 5×5 блоків і глибиною ≥ 2.", NamedTextColor.RED));
                }
            }, 25L);
            return;
        }

        if (state != PlayerFishEvent.State.CAUGHT_FISH) {
            return;
        }

        Location hookLoc = event.getHook().getLocation();
        if (!isValidFishingPool(hookLoc)) {
            event.setCancelled(true);
            event.getHook().remove();
            player.sendMessage(Component.text("Риба не водиться у тісних або мілких водоймах (мін. 5×5 та глибина ≥ 2).", NamedTextColor.RED));
            return;
        }

        ItemStack offhand = player.getInventory().getItemInOffHand();
        boolean isWorm = isCustomItem(offhand, ID_EARTHWORM);
        if (!isWorm && !isFallbackBait(offhand)) {
            event.setCancelled(true);
            event.getHook().remove();
            player.sendMessage(Component.text("Візьміть у ліву руку наживку (Дощового Черв'яка, хліб або сире м'ясо)!", NamedTextColor.YELLOW));
            return;
        }

        if (!isWorm || ThreadLocalRandom.current().nextDouble() < 0.70) {
            decrementStack(offhand, 1);
        }

        if (event.getCaught() instanceof Item caughtEntity) {
            ItemStack catchStack = caughtEntity.getItemStack();
            if (VANILLA_TREASURE_FISH.contains(catchStack.getType())) {
                caughtEntity.setItemStack(rollBiomeFishCatch(hookLoc, isWorm));
            } else if (catchStack.getType() == Material.ENCHANTED_BOOK || !catchStack.getEnchantments().isEmpty()) {
                caughtEntity.setItemStack(rollBiomeFishCatch(hookLoc, isWorm));
            }
        }
    }

    private boolean isFallbackBait(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        Material m = item.getType();
        return m == Material.BREAD || m == Material.BEEF || m == Material.PORKCHOP
                || m == Material.CHICKEN || m == Material.MUTTON || m == Material.ROTTEN_FLESH;
    }

    private ItemStack rollBiomeFishCatch(Location loc, boolean wormBait) {
        String biome = loc.getBlock().getBiome().getKey().getKey().toLowerCase(Locale.ROOT);
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        double snagRoll = rng.nextDouble();
        if (!wormBait && snagRoll < 0.14) {
            return new ItemStack(rng.nextBoolean() ? Material.STICK : Material.CLAY_BALL, 1);
        }
        if (biome.contains("ocean")) {
            double r = rng.nextDouble();
            if (r < 0.50) {
                return new ItemStack(Material.COD, 1);
            } else if (r < 0.80) {
                return new ItemStack(Material.SALMON, 1);
            } else if (r < 0.94) {
                return new ItemStack(Material.TROPICAL_FISH, 1);
            } else {
                return new ItemStack(Material.PUFFERFISH, 1);
            }
        }
        return new ItemStack(rng.nextDouble() < 0.55 ? Material.SALMON : Material.COD, 1);
    }

    private boolean isValidFishingPool(Location hookLoc) {
        Block center = hookLoc.getBlock();
        if (!isWaterLike(center) && isWaterLike(center.getRelative(BlockFace.DOWN))) {
            center = center.getRelative(BlockFace.DOWN);
        }
        if (!isWaterLike(center)) {
            return false;
        }
        if (!isWaterLike(center.getRelative(BlockFace.DOWN))) {
            return false;
        }

        int waterCols = 0;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                Block surf = center.getRelative(dx, 0, dz);
                Block sub = center.getRelative(dx, -1, dz);
                if (isWaterLike(surf) && isWaterLike(sub)) {
                    waterCols++;
                }
            }
        }
        return waterCols >= 18;
    }

    private boolean isWaterLike(Block block) {
        if (block == null) {
            return false;
        }
        Material m = block.getType();
        return m == Material.WATER || m == Material.BUBBLE_COLUMN || m == Material.KELP || m == Material.SEAGRASS;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFishTrapPlace(BlockPlaceEvent event) {
        ItemStack hand = event.getItemInHand();
        if (!isCustomItem(hand, ID_FISH_TRAP)) {
            return;
        }
        Block placed = event.getBlockPlaced();
        Material replaced = event.getBlockReplacedState().getType();
        int waterNeighbors = 0;
        for (BlockFace face : HORIZONTAL_FACES) {
            if (isWaterLike(placed.getRelative(face))) {
                waterNeighbors++;
            }
        }
        boolean hasDepth = replaced == Material.WATER || isWaterLike(placed.getRelative(BlockFace.UP))
                || isWaterLike(placed.getRelative(BlockFace.DOWN));
        if (waterNeighbors < 3 || !hasDepth) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(Component.text("Встановлюйте Рибальську Вершу безпосередньо у воді (≥ 3 боки води та глибина ≥ 2)!", NamedTextColor.RED));
            return;
        }

        String key = toBlockKey(placed.getLocation());
        fishTraps.put(key, new FishTrapEntry(placed.getWorld().getName(), placed.getX(), placed.getY(), placed.getZ(), System.currentTimeMillis()));
        saveFishTraps();
        event.getPlayer().sendMessage(Component.text("Рибальська Верша встановлена! Покладіть всередину Дощового Черв'яка для прискорення улову.", NamedTextColor.AQUA));
    }

    private void handleFishTrapBreak(BlockBreakEvent event, Block block, String key) {
        fishTraps.remove(key);
        saveFishTraps();
        event.setDropItems(false);
        Location dropLoc = block.getLocation().add(0.5, 0.5, 0.5);
        if (block.getState() instanceof Barrel barrel) {
            for (ItemStack content : barrel.getInventory().getContents()) {
                if (content != null && !content.getType().isAir()) {
                    block.getWorld().dropItemNaturally(dropLoc, content.clone());
                }
            }
            barrel.getInventory().clear();
        }
        if (event.getPlayer().getGameMode() != GameMode.CREATIVE) {
            block.getWorld().dropItemNaturally(dropLoc, createItem(ID_FISH_TRAP, 1));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        removeDestroyedTraps(event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        removeDestroyedTraps(event.blockList());
    }

    private void removeDestroyedTraps(List<Block> blocks) {
        boolean changed = false;
        Iterator<Block> it = blocks.iterator();
        while (it.hasNext()) {
            Block b = it.next();
            String key = toBlockKey(b.getLocation());
            if (b.getType() == Material.BARREL && fishTraps.containsKey(key)) {
                fishTraps.remove(key);
                changed = true;
            }
        }
        if (changed) {
            saveFishTraps();
        }
    }

    // =========================================================================
    // ПЕРІОДИЧНІ ЗАВДАННЯ (ПІДВОДНІ ПУЗИРІ ПОВІТРЯ, МОЛОКО, СВЕРДЛО, ВЕРШІ)
    // =========================================================================

    private void tickSurvivalSystems() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getGameMode() != GameMode.SURVIVAL && player.getGameMode() != GameMode.ADVENTURE) {
                airPocketAir.remove(player.getUniqueId());
                continue;
            }
            tickUnderwaterAirPocketFix(player, now);
            tickFireDrillTimeout(player, now);
        }
    }

    private void tickUnderwaterAirPocketFix(Player player, long now) {
        Block eyeBlock = player.getEyeLocation().getBlock();
        if (isAirPocketCheeseBlock(eyeBlock.getType()) && isSubmergedPocket(eyeBlock)) {
            if (player.hasPotionEffect(PotionEffectType.WATER_BREATHING) || player.hasPotionEffect(PotionEffectType.CONDUIT_POWER)) {
                return;
            }
            int currentAir = airPocketAir.getOrDefault(player.getUniqueId(), Math.min(player.getMaximumAir(), player.getRemainingAir()));
            int drain = isWearingTurtleHelmet(player) ? 3 : 8;
            int nextAir = Math.max(0, currentAir - drain);
            airPocketAir.put(player.getUniqueId(), nextAir);
            player.setRemainingAir(nextAir);

            if (nextAir <= 0) {
                long lastDmg = drownDamageTick.getOrDefault(player.getUniqueId(), 0L);
                if (now - lastDmg >= 1000L) {
                    drownDamageTick.put(player.getUniqueId(), now);
                    player.damage(2.0);
                    player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_HURT_DROWN, 0.8f, 1.0f);
                    player.sendActionBar(Component.text("Ви задихаєтесь під водою — двері та таблички більше не тримають повітря!", NamedTextColor.RED));
                }
            } else if (nextAir % 40 < drain) {
                player.sendActionBar(Component.text("Повітря закінчується (підводний блок не рятує від утоплення)!", NamedTextColor.YELLOW));
            }
        } else if (!isWaterLike(eyeBlock)) {
            airPocketAir.remove(player.getUniqueId());
        }
    }

    private boolean isAirPocketCheeseBlock(Material mat) {
        String name = mat.name();
        return Tag.DOORS.isTagged(mat) || Tag.TRAPDOORS.isTagged(mat)
                || Tag.FENCES.isTagged(mat) || Tag.FENCE_GATES.isTagged(mat)
                || Tag.ALL_SIGNS.isTagged(mat) || Tag.BANNERS.isTagged(mat)
                || mat == Material.SUGAR_CANE || name.endsWith("_PRESSURE_PLATE") || name.endsWith("_BUTTON");
    }

    private boolean isSubmergedPocket(Block eyeBlock) {
        int waterCount = 0;
        for (BlockFace face : HORIZONTAL_FACES) {
            if (isWaterLike(eyeBlock.getRelative(face))) {
                waterCount++;
            }
        }
        if (isWaterLike(eyeBlock.getRelative(BlockFace.UP))) {
            waterCount++;
        }
        return waterCount >= 3;
    }

    private boolean isWearingTurtleHelmet(Player player) {
        ItemStack helmet = player.getInventory().getHelmet();
        return helmet != null && helmet.getType() == Material.TURTLE_HELMET;
    }

    private void tickFireDrillTimeout(Player player, long now) {
        FireDrillSession session = drillSessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        if (now - session.lastClickMs > 1200L || !isCustomItem(player.getInventory().getItemInMainHand(), ID_FIRE_DRILL)) {
            drillSessions.remove(player.getUniqueId());
        }
    }

    private void tickMilkAndFishTraps() {
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            stampAndSpoilMilkBuckets(player, now);
        }
        tickFishTraps(now);
    }

    private void stampUnmarkedMilkBuckets(Player player) {
        stampAndSpoilMilkBuckets(player, System.currentTimeMillis());
    }

    private void stampAndSpoilMilkBuckets(Player player, long now) {
        PlayerInventory inv = player.getInventory();
        boolean spoiledAny = false;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType() != Material.MILK_BUCKET) {
                continue;
            }
            ItemMeta meta = item.getItemMeta();
            if (meta == null) {
                continue;
            }
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            Long stamped = pdc.get(keys.foodTimestamp, PersistentDataType.LONG);
            if (stamped == null) {
                pdc.set(keys.foodTimestamp, PersistentDataType.LONG, now);
                item.setItemMeta(meta);
                continue;
            }
            if (now - stamped >= MILK_SPOIL_MS) {
                inv.setItem(i, new ItemStack(Material.BUCKET, 1));
                giveOrDrop(player, createItem(ID_SOUR_CHEESE, 1));
                spoiledAny = true;
            }
        }
        if (spoiledAny) {
            player.sendMessage(Component.text("Свіже молоко прокисло та згорнулося у Кислий Сир!", NamedTextColor.YELLOW));
        }
    }

    private void tickFishTraps(long now) {
        boolean dirty = false;
        Iterator<Map.Entry<String, FishTrapEntry>> it = fishTraps.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, FishTrapEntry> mapEntry = it.next();
            FishTrapEntry entry = mapEntry.getValue();
            World world = Bukkit.getWorld(entry.worldName);
            if (world == null || !world.isChunkLoaded(entry.x >> 4, entry.z >> 4)) {
                continue;
            }
            Block block = world.getBlockAt(entry.x, entry.y, entry.z);
            if (block.getType() != Material.BARREL || !(block.getState() instanceof Barrel barrel)) {
                it.remove();
                dirty = true;
                continue;
            }

            int waterCount = 0;
            for (BlockFace face : HORIZONTAL_FACES) {
                if (isWaterLike(block.getRelative(face))) {
                    waterCount++;
                }
            }
            if (waterCount < 2) {
                continue;
            }

            Inventory inv = barrel.getInventory();
            boolean hasWorm = hasEarthwormInInventory(inv);
            long neededInterval = hasWorm ? TRAP_BAIT_INTERVAL_MS : TRAP_INTERVAL_MS;
            if (now - entry.lastCatchMs < neededInterval) {
                continue;
            }
            if (hasWorm) {
                consumeOneEarthwormFromInventory(inv);
            }

            entry.lastCatchMs = now;
            dirty = true;
            int fishCount = hasWorm ? 2 : 1;
            for (int c = 0; c < fishCount; c++) {
                ItemStack catchItem = rollBiomeFishCatch(block.getLocation(), hasWorm);
                inv.addItem(catchItem);
            }
        }
        if (dirty) {
            saveFishTraps();
        }
    }

    private boolean hasEarthwormInInventory(Inventory inv) {
        for (int i = 0; i < inv.getSize(); i++) {
            if (isCustomItem(inv.getItem(i), ID_EARTHWORM)) {
                return true;
            }
        }
        return false;
    }

    private boolean consumeOneEarthwormFromInventory(Inventory inv) {
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (isCustomItem(item, ID_EARTHWORM)) {
                decrementStack(item, 1);
                if (item.getAmount() <= 0) {
                    inv.setItem(i, null);
                }
                return true;
            }
        }
        return false;
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        drillSessions.remove(id);
        airPocketAir.remove(id);
        punchCooldowns.remove(id);
        drownDamageTick.remove(id);
    }

    private void loadFishTraps() {
        fishTraps.clear();
        trapDataFile = new File(plugin.getDataFolder(), "fish_traps.yml");
        if (!trapDataFile.exists()) {
            return;
        }
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(trapDataFile);
        ConfigurationSection sec = cfg.getConfigurationSection("traps");
        if (sec == null) {
            return;
        }
        for (String key : sec.getKeys(false)) {
            String world = sec.getString(key + ".world");
            int x = sec.getInt(key + ".x");
            int y = sec.getInt(key + ".y");
            int z = sec.getInt(key + ".z");
            long last = sec.getLong(key + ".lastCatchMs", System.currentTimeMillis());
            if (world != null) {
                fishTraps.put(key, new FishTrapEntry(world, x, y, z, last));
            }
        }
    }

    private void saveFishTraps() {
        if (trapDataFile == null) {
            trapDataFile = new File(plugin.getDataFolder(), "fish_traps.yml");
        }
        YamlConfiguration cfg = new YamlConfiguration();
        for (Map.Entry<String, FishTrapEntry> entry : fishTraps.entrySet()) {
            String path = "traps." + entry.getKey();
            FishTrapEntry v = entry.getValue();
            cfg.set(path + ".world", v.worldName);
            cfg.set(path + ".x", v.x);
            cfg.set(path + ".y", v.y);
            cfg.set(path + ".z", v.z);
            cfg.set(path + ".lastCatchMs", v.lastCatchMs);
        }
        try {
            if (trapDataFile.getParentFile() != null) {
                trapDataFile.getParentFile().mkdirs();
            }
            cfg.save(trapDataFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("Failed to save fish_traps.yml: " + ex.getMessage());
        }
    }

    private String toBlockKey(Location loc) {
        return loc.getWorld().getName() + "_" + loc.getBlockX() + "_" + loc.getBlockY() + "_" + loc.getBlockZ();
    }

    private void decrementStack(ItemStack item, int amount) {
        if (item == null) {
            return;
        }
        item.setAmount(Math.max(0, item.getAmount() - amount));
    }

    private void giveOrDrop(Player player, ItemStack stack) {
        Map<Integer, ItemStack> leftover = player.getInventory().addItem(stack);
        for (ItemStack rem : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rem);
        }
    }

    private static final class FireDrillSession {
        final String blockKey;
        final BlockFace face;
        final long startMs;
        long lastClickMs;

        FireDrillSession(String blockKey, BlockFace face, long startMs, long lastClickMs) {
            this.blockKey = blockKey;
            this.face = face;
            this.startMs = startMs;
            this.lastClickMs = lastClickMs;
        }
    }

    private static final class FishTrapEntry {
        final String worldName;
        final int x;
        final int y;
        final int z;
        long lastCatchMs;

        FishTrapEntry(String worldName, int x, int y, int z, long lastCatchMs) {
            this.worldName = worldName;
            this.x = x;
            this.y = y;
            this.z = z;
            this.lastCatchMs = lastCatchMs;
        }
    }
}
