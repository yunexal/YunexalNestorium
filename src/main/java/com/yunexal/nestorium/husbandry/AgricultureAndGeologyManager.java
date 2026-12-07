package com.yunexal.nestorium.husbandry;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Lightable;
import org.bukkit.entity.Animals;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Breedable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.PolarBear;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntFunction;

/**
 * Module 19 (Phase 4): Seasons, Soil Exhaustion, Livestock Care, Carcass Skinning & Tanning,
 * Geological Prospecting, Charcoal Pits, Salt Evaporation, Interior Hearth Warmth & Snowshoes.
 */
public final class AgricultureAndGeologyManager implements Listener {

    public static final String ID_COMPOST = "organic_compost";
    public static final String ID_HUNTING_KNIFE = "hunting_knife";
    public static final String ID_RAW_HIDE = "raw_hide";
    public static final String ID_PROSPECTING_PICK = "prospecting_pick";
    public static final String ID_SNOWSHOES = "snowshoes";

    public enum Season {
        SPRING("Весна", NamedTextColor.GREEN),
        SUMMER("Літо", NamedTextColor.YELLOW),
        AUTUMN("Осінь", NamedTextColor.GOLD),
        WINTER("Зима", NamedTextColor.AQUA);

        public final String displayName;
        public final NamedTextColor color;

        Season(String displayName, NamedTextColor color) {
            this.displayName = displayName;
            this.color = color;
        }
    }

    private record SoilState(Material lastCrop, int fertility) {}

    private static final class CarcassData {
        final UUID id;
        final EntityType type;
        final Location location;
        final UUID standUuid;
        final long expiresAt;
        boolean skinned;

        CarcassData(UUID id, EntityType type, Location location, UUID standUuid, long expiresAt) {
            this.id = id;
            this.type = type;
            this.location = location;
            this.standUuid = standUuid;
            this.expiresAt = expiresAt;
        }
    }

    private static final class TanningBatch {
        long readyAt;
        boolean hasTannin;
        boolean hasHide;
    }

    private static final class CharcoalPit {
        final Location center;
        final List<Location> logBlocks;
        final long readyAt;

        CharcoalPit(Location center, List<Location> logBlocks, long readyAt) {
            this.center = center;
            this.logBlocks = logBlocks;
            this.readyAt = readyAt;
        }
    }

    private record BlockKey(UUID worldId, int x, int y, int z) {
        static BlockKey of(Location loc) {
            return new BlockKey(loc.getWorld().getUID(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
        }
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    private static final Set<Material> TRACKED_CROPS = EnumSet.of(
            Material.WHEAT, Material.CARROTS, Material.POTATOES, Material.BEETROOTS,
            Material.MELON_STEM, Material.PUMPKIN_STEM, Material.SWEET_BERRY_BUSH,
            Material.SUGAR_CANE, Material.TORCHFLOWER_CROP, Material.PITCHER_CROP
    );

    private static final Set<EntityType> CARCASS_ANIMALS = EnumSet.of(
            EntityType.COW, EntityType.MOOSHROOM, EntityType.PIG, EntityType.SHEEP,
            EntityType.HORSE, EntityType.DONKEY, EntityType.MULE, EntityType.GOAT,
            EntityType.POLAR_BEAR, EntityType.WOLF
    );

    private static final Set<Material> PROSPECTABLE_STONE = EnumSet.of(
            Material.STONE, Material.DEEPSLATE, Material.ANDESITE, Material.GRANITE,
            Material.DIORITE, Material.SANDSTONE, Material.RED_SANDSTONE, Material.CALCITE, Material.TUFF
    );

    private static final Set<Material> NATURAL_ORES = EnumSet.of(
            Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE,
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE
    );

    private static final Set<Material> HEAT_BLOCKS = EnumSet.of(
            Material.CAMPFIRE, Material.SOUL_CAMPFIRE, Material.FURNACE,
            Material.BLAST_FURNACE, Material.SMOKER, Material.LAVA
    );

    private static final Set<Material> PIT_INSULATORS = EnumSet.of(
            Material.DIRT, Material.COARSE_DIRT, Material.GRASS_BLOCK, Material.PODZOL,
            Material.MYCELIUM, Material.MUD, Material.PACKED_MUD, Material.CLAY,
            Material.COBBLESTONE, Material.STONE, Material.DEEPSLATE, Material.BRICKS,
            Material.MUD_BRICKS, Material.STONE_BRICKS
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final IntFunction<ItemStack> saltFactory;

    private final Map<BlockKey, SoilState> soilPlots = new HashMap<>();
    private final Map<UUID, CarcassData> activeCarcasses = new HashMap<>();
    private final Map<BlockKey, TanningBatch> tanningCauldrons = new HashMap<>();
    private final List<CharcoalPit> activeCharcoalPits = new ArrayList<>();
    private final Map<BlockKey, Long> fireBurnExpiry = new HashMap<>();
    private final Map<UUID, Long> woundedPreyUntil = new HashMap<>();
    private final Map<UUID, Long> prospectCooldowns = new HashMap<>();
    private final Map<UUID, Integer> lastAnnouncedSeasonDay = new HashMap<>();

    private BukkitTask mainTickTask;
    private BukkitTask worldEnvTask;
    private BukkitTask predatorTask;

    public AgricultureAndGeologyManager(JavaPlugin plugin, NestoriumKeys keys, IntFunction<ItemStack> saltFactory) {
        this.plugin = plugin;
        this.keys = keys;
        this.saltFactory = saltFactory;
    }

    public void start() {
        registerRecipes();

        // Fast 20L tick: injured prey blood trail, snowshoes/hearth check, charcoal pits, salt boilers
        this.mainTickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickMain, 20L, 20L);
        // 100L tick: livestock chill, carcass cleanup, torch/campfire burnout, winter surface frost
        this.worldEnvTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickEnvironment, 80L, 100L);
        // 600L (30s) tick: predator packs stalking unlit pens
        this.predatorTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickPredators, 400L, 600L);
    }

    public void shutdown() {
        if (mainTickTask != null) mainTickTask.cancel();
        if (worldEnvTask != null) worldEnvTask.cancel();
        if (predatorTask != null) predatorTask.cancel();
        for (CarcassData carcass : activeCarcasses.values()) {
            Entity stand = Bukkit.getEntity(carcass.standUuid);
            if (stand != null) stand.remove();
        }
        activeCarcasses.clear();
        activeCharcoalPits.clear();
    }

    public List<String> getItemIds() {
        return List.of(ID_COMPOST, ID_HUNTING_KNIFE, ID_RAW_HIDE, ID_PROSPECTING_PICK, ID_SNOWSHOES);
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) return null;
        int qty = Math.max(1, amount);
        return switch (id) {
            case ID_COMPOST -> buildItem(Material.BROWN_DYE, qty, ID_COMPOST,
                    Component.text("Органічний Компост", NamedTextColor.DARK_GREEN, TextDecoration.BOLD),
                    List.of(
                            Component.text("Живить землю замість кісткового борошна", NamedTextColor.GRAY),
                            Component.text("ПКМ по врожаю/саджанцю: прискорення росту", NamedTextColor.YELLOW),
                            Component.text("Відновлює +35% родючості виснаженого ґрунту", NamedTextColor.GREEN)
                    ));
            case ID_HUNTING_KNIFE -> buildTool(Material.IRON_SWORD, qty, ID_HUNTING_KNIFE, 4101,
                    Component.text("Мисливський Ніж", NamedTextColor.GOLD, TextDecoration.BOLD),
                    List.of(
                            Component.text("ПКМ по туші здобичі: зняти Сиру Шкуру та м'ясо", NamedTextColor.GRAY),
                            Component.text("Без ножа з великої звірини майже не видобути шкур", NamedTextColor.DARK_RED)
                    ));
            case ID_RAW_HIDE -> buildItem(Material.RABBIT_HIDE, qty, ID_RAW_HIDE,
                    Component.text("Сира Шкура", NamedTextColor.YELLOW),
                    List.of(
                            Component.text("Необхідно вимочити в чані з корою (колодою)", NamedTextColor.GRAY),
                            Component.text("ПКМ колодою в чан з водою -> ПКМ Сирою Шкурою", NamedTextColor.GOLD)
                    ));
            case ID_PROSPECTING_PICK -> buildTool(Material.IRON_PICKAXE, qty, ID_PROSPECTING_PICK, 4102,
                    Component.text("Геологічний Молоток", NamedTextColor.AQUA, TextDecoration.BOLD),
                    List.of(
                            Component.text("ПКМ по кам'яній породі: розвідка рудних жил (8 бл.)", NamedTextColor.GRAY),
                            Component.text("Показує мінеральний потенціал чанку та близькі поклади", NamedTextColor.YELLOW)
                    ));
            case ID_SNOWSHOES -> buildItem(Material.LEATHER_BOOTS, qty, ID_SNOWSHOES,
                    Component.text("Плетені Снігоступи", NamedTextColor.WHITE, TextDecoration.BOLD),
                    List.of(
                            Component.text("Запобігають в'язненню у глибокому зимовому снігу", NamedTextColor.GRAY),
                            Component.text("Дозволяють ступати по крихкому снігу", NamedTextColor.AQUA)
                    ));
            default -> null;
        };
    }

    private ItemStack buildItem(Material mat, int amount, String id, Component name, List<Component> lore) {
        ItemStack stack = new ItemStack(mat, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(name.decoration(TextDecoration.ITALIC, false));
            meta.lore(lore.stream().map(c -> c.decoration(TextDecoration.ITALIC, false)).toList());
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, id);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ItemStack buildTool(Material mat, int amount, String id, int cmd, Component name, List<Component> lore) {
        ItemStack stack = buildItem(mat, amount, id, name, lore);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setCustomModelData(cmd);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public String getItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    private void registerRecipes() {
        registerCompostRecipe();
        registerHuntingKnifeRecipe();
        registerProspectingPickRecipe();
        registerSnowshoesRecipe();
    }

    private void registerCompostRecipe() {
        NamespacedKey key = new NamespacedKey(plugin, "nestorium_organic_compost");
        Bukkit.removeRecipe(key);
        ShapelessRecipe r = new ShapelessRecipe(key, createItem(ID_COMPOST, 2));
        r.addIngredient(Material.BONE_MEAL);
        r.addIngredient(Material.ROTTEN_FLESH);
        r.addIngredient(Material.DIRT);
        r.addIngredient(Material.WHEAT_SEEDS);
        Bukkit.addRecipe(r);
    }

    private void registerHuntingKnifeRecipe() {
        NamespacedKey key = new NamespacedKey(plugin, "nestorium_hunting_knife");
        Bukkit.removeRecipe(key);
        ShapedRecipe r = new ShapedRecipe(key, createItem(ID_HUNTING_KNIFE, 1));
        r.shape(" I ", " F ", " S ");
        r.setIngredient('I', Material.IRON_INGOT);
        r.setIngredient('F', Material.FLINT);
        r.setIngredient('S', Material.STICK);
        Bukkit.addRecipe(r);
    }

    private void registerProspectingPickRecipe() {
        NamespacedKey key = new NamespacedKey(plugin, "nestorium_prospecting_pick");
        Bukkit.removeRecipe(key);
        ShapedRecipe r = new ShapedRecipe(key, createItem(ID_PROSPECTING_PICK, 1));
        r.shape("II ", " S ", " S ");
        r.setIngredient('I', Material.IRON_INGOT);
        r.setIngredient('S', Material.STICK);
        Bukkit.addRecipe(r);
    }

    private void registerSnowshoesRecipe() {
        NamespacedKey key = new NamespacedKey(plugin, "nestorium_snowshoes");
        Bukkit.removeRecipe(key);
        ShapedRecipe r = new ShapedRecipe(key, createItem(ID_SNOWSHOES, 1));
        r.shape("S S", "LSL", "T T");
        r.setIngredient('S', Material.STICK);
        r.setIngredient('L', Material.LEATHER);
        r.setIngredient('T', Material.STRING);
        Bukkit.addRecipe(r);
    }

    // ==================== SEASONS ====================

    public Season getCurrentSeason(World world) {
        if (world == null) return Season.SPRING;
        long days = Math.max(0L, world.getFullTime() / 24000L);
        int idx = (int) ((days / 7L) % 4L);
        return Season.values()[idx];
    }

    public int getDayInSeason(World world) {
        if (world == null) return 1;
        long days = Math.max(0L, world.getFullTime() / 24000L);
        return (int) (days % 7L) + 1;
    }

    // ==================== A11: CROPS, BONEMEAL CUT, SOIL & LIVESTOCK ====================

    @EventHandler(priority = EventPriority.LOW)
    public void onPlayerBonemealOrToolInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;

        Player player = event.getPlayer();
        Block block = event.getClickedBlock();
        ItemStack hand = event.getItem();

        // Cancel vanilla bone meal fertilization (note: wheat_flour also uses BONE_MEAL material)
        if (hand != null && hand.getType() == Material.BONE_MEAL) {
            event.setCancelled(true);
            if (getItemId(hand) == null) {
                player.sendActionBar(Component.text(
                        "Звичайне кісткове борошно не діє — створіть Органічний Компост",
                        NamedTextColor.RED));
            }
            return;
        }

        String customId = getItemId(hand);
        if (ID_COMPOST.equals(customId)) {
            handleCompostUse(event, player, block, hand);
            return;
        }

        if (ID_PROSPECTING_PICK.equals(customId)) {
            handleProspectingClick(event, player, block, hand);
            return;
        }

        if (ID_HUNTING_KNIFE.equals(customId) && trySkinNearestCarcass(player, block.getLocation().add(0.5, 0.5, 0.5), hand)) {
            event.setCancelled(true);
            return;
        }

        // Charcoal Pit ignition with Flint & Steel on covered log
        if (hand != null && hand.getType() == Material.FLINT_AND_STEEL && Tag.LOGS.isTagged(block.getType())) {
            if (tryIgniteCharcoalPit(player, block)) {
                event.setCancelled(true);
                consumeDurability(player, hand);
                return;
            }
        }

        // Cauldron tanning: Water Cauldron + Logs -> Tannin; Water Cauldron (tannin) + raw_hide -> soaking
        if (block.getType() == Material.WATER_CAULDRON || block.getType() == Material.CAULDRON) {
            if (handleCauldronInteraction(event, player, block, hand)) {
                event.setCancelled(true);
                return;
            }
        }

        // Campfire maintenance fuel extension
        if ((block.getType() == Material.CAMPFIRE || block.getType() == Material.SOUL_CAMPFIRE)
                && hand != null && isCampfireFuel(hand.getType())) {
            if (block.getBlockData() instanceof Lightable lightable && lightable.isLit()) {
                fireBurnExpiry.put(BlockKey.of(block), System.currentTimeMillis() + 900_000L);
                hand.setAmount(hand.getAmount() - 1);
                block.getWorld().playSound(block.getLocation(), Sound.ITEM_FIRECHARGE_USE, 0.45f, 1.3f);
                block.getWorld().spawnParticle(Particle.FLAME, block.getLocation().add(0.5, 0.5, 0.5), 8, 0.2, 0.15, 0.2, 0.02);
                player.sendActionBar(Component.text("Багаття підживлено (+15 хв горіння)", NamedTextColor.GOLD));
                event.setCancelled(true);
            }
        }
    }

    private boolean isCampfireFuel(Material m) {
        return Tag.LOGS.isTagged(m) || Tag.PLANKS.isTagged(m)
                || m == Material.COAL || m == Material.CHARCOAL || m == Material.STICK;
    }

    private void handleCompostUse(PlayerInteractEvent event, Player player, Block block, ItemStack compost) {
        boolean isCrop = block.getBlockData() instanceof Ageable;
        boolean isSapling = Tag.SAPLINGS.isTagged(block.getType());
        if (!isCrop && !isSapling) return;

        event.setCancelled(true);
        if (getCurrentSeason(block.getWorld()) == Season.WINTER && !isCropProtected(block)) {
            player.sendActionBar(Component.text("Зимовий мороз скував землю — потрібна теплиця або вогнище поруч", NamedTextColor.AQUA));
            return;
        }

        if (isCrop && block.getBlockData() instanceof Ageable ageable) {
            if (ageable.getAge() >= ageable.getMaximumAge()) {
                player.sendActionBar(Component.text("Ця культура вже повністю дозріла", NamedTextColor.YELLOW));
                return;
            }
            int nextAge = Math.min(ageable.getMaximumAge(), ageable.getAge() + 1 + ThreadLocalRandom.current().nextInt(2));
            ageable.setAge(nextAge);
            block.setBlockData(ageable);
        } else if (isSapling) {
            block.applyBoneMeal(BlockFace.UP);
        }

        BlockKey plotKey = soilPlotKey(block);
        SoilState prev = soilPlots.getOrDefault(plotKey, new SoilState(block.getType(), 100));
        soilPlots.put(plotKey, new SoilState(prev.lastCrop(), Math.min(100, prev.fertility() + 35)));

        compost.setAmount(compost.getAmount() - 1);
        block.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, block.getLocation().add(0.5, 0.6, 0.5), 14, 0.35, 0.25, 0.35);
        block.getWorld().playSound(block.getLocation(), Sound.ITEM_BONE_MEAL_USE, 0.8f, 1.0f);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCropGrow(BlockGrowEvent event) {
        Block block = event.getBlock();
        Material cropMat = block.getType();
        if (!TRACKED_CROPS.contains(cropMat) && !TRACKED_CROPS.contains(event.getNewState().getType())) {
            return;
        }

        Season season = getCurrentSeason(block.getWorld());
        if (season == Season.WINTER && !isCropProtected(block)) {
            event.setCancelled(true);
            return;
        }

        // Soil exhaustion slows growth on depleted plots
        SoilState soil = soilPlots.get(soilPlotKey(block));
        if (soil != null && soil.fertility() < 35 && ThreadLocalRandom.current().nextDouble() < 0.65) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCropOrOreBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Material type = block.getType();

        // Update soil rotation / exhaustion on ripe crop harvest
        if (TRACKED_CROPS.contains(type) && block.getBlockData() instanceof Ageable ageable
                && ageable.getAge() >= ageable.getMaximumAge()) {
            BlockKey plotKey = soilPlotKey(block);
            if (soilPlots.size() > 8192) {
                soilPlots.clear();
            }
            SoilState prev = soilPlots.get(plotKey);
            int fertility = prev == null ? 100 : prev.fertility();
            if (prev == null || prev.lastCrop() == type) {
                fertility = Math.max(0, fertility - 6);
            } else {
                // Crop rotation rewards switching crop types!
                fertility = Math.min(100, fertility + 15);
                event.getPlayer().sendActionBar(Component.text("Сівозміна! Земля відпочила (Родючість " + fertility + "%)", NamedTextColor.GREEN));
            }
            soilPlots.put(plotKey, new SoilState(type, fertility));

            if (fertility < 25 && ThreadLocalRandom.current().nextDouble() < 0.5) {
                event.getPlayer().sendActionBar(Component.text("Виснажений ґрунт (" + fertility + "%): змініть культуру або внесіть Компост", NamedTextColor.GOLD));
            }
            return;
        }

        // A13: Regional ore yield variation
        if (NATURAL_ORES.contains(type)) {
            ItemStack tool = event.getPlayer().getInventory().getItemInMainHand();
            if (tool.containsEnchantment(org.bukkit.enchantments.Enchantment.SILK_TOUCH)) {
                return;
            }
            handleRegionalOreYield(event, block, type);
        }
    }

    private boolean isCropProtected(Block block) {
        World world = block.getWorld();
        int bx = block.getX();
        int by = block.getY();
        int bz = block.getZ();

        // Greenhouse glass roof check within 8 blocks above
        for (int dy = 1; dy <= 8; dy++) {
            Material above = world.getBlockAt(bx, Math.min(world.getMaxHeight() - 1, by + dy), bz).getType();
            if (above.name().contains("GLASS")) {
                return true;
            }
        }

        // Active heat source within 6 blocks
        for (int dx = -6; dx <= 6; dx += 2) {
            for (int dy = -2; dy <= 3; dy++) {
                for (int dz = -6; dz <= 6; dz += 2) {
                    Block b = world.getBlockAt(bx + dx, by + dy, bz + dz);
                    if (HEAT_BLOCKS.contains(b.getType())) {
                        if (b.getBlockData() instanceof Lightable lightable) {
                            if (lightable.isLit()) return true;
                        } else {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private BlockKey soilPlotKey(Block block) {
        return new BlockKey(block.getWorld().getUID(), block.getX() >> 2, block.getY() >> 1, block.getZ() >> 2);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLivestockBreed(EntityBreedEvent event) {
        if (event.getEntity() instanceof Breedable baby) {
            // Double baby maturation time (~40 minutes instead of 20)
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (baby.isValid() && !baby.isAdult()) {
                    baby.setAge(-48000);
                }
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLivestockHayFeed(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Entity clicked = event.getRightClicked();
        if (clicked instanceof ArmorStand stand) {
            if (trySkinCarcassStand(event.getPlayer(), stand, event.getPlayer().getInventory().getItemInMainHand())) {
                event.setCancelled(true);
            }
            return;
        }
        if (!(clicked instanceof Animals animal)) return;

        ItemStack hand = event.getPlayer().getInventory().getItemInMainHand();
        if (hand.getType() != Material.HAY_BLOCK) return;

        event.setCancelled(true);
        hand.setAmount(hand.getAmount() - 1);
        double maxHp = animal.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH) != null
                ? animal.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue() : 10.0;
        animal.setHealth(Math.min(maxHp, animal.getHealth() + 6.0));
        if (!animal.isAdult()) {
            animal.setAge(Math.min(-100, animal.getAge() + 6000));
        }
        animal.getWorld().spawnParticle(Particle.HEART, animal.getLocation().add(0, 1.0, 0), 5, 0.3, 0.3, 0.3);
        animal.getWorld().playSound(animal.getLocation(), Sound.ENTITY_HORSE_EAT, 0.8f, 1.0f);
        event.getPlayer().sendActionBar(Component.text("Худоба нагодована сіном", NamedTextColor.GREEN));
    }

    // ==================== A12: CARCASS SKINNING, TANNING & BLOOD TRAIL ====================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (result != null && result.getType() == Material.LEATHER) {
            boolean fromRabbitHide = false;
            for (ItemStack ing : event.getInventory().getMatrix()) {
                if (ing != null && ing.getType() == Material.RABBIT_HIDE) {
                    fromRabbitHide = true;
                    break;
                }
            }
            if (fromRabbitHide) {
                event.getInventory().setResult(null);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAnimalDamaged(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Animals animal)) return;
        if (CARCASS_ANIMALS.contains(animal.getType())) {
            woundedPreyUntil.put(animal.getUniqueId(), System.currentTimeMillis() + 45_000L);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onAnimalDeath(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        EntityType type = entity.getType();
        if (!CARCASS_ANIMALS.contains(type)) return;

        // Strip instant meat & leather drops; require carcass skinning instead
        event.getDrops().removeIf(item -> {
            Material m = item.getType();
            return m == Material.LEATHER || m == Material.BEEF || m == Material.PORKCHOP
                    || m == Material.MUTTON || m == Material.RABBIT_HIDE;
        });

        spawnCarcass(entity.getLocation(), type);
    }

    private void spawnCarcass(Location loc, EntityType type) {
        if (loc.getWorld() == null) return;
        UUID cid = UUID.randomUUID();
        Location standLoc = loc.clone();
        standLoc.setY(Math.floor(loc.getY()) + 0.05);

        ArmorStand stand = (ArmorStand) loc.getWorld().spawnEntity(standLoc, EntityType.ARMOR_STAND);
        stand.setVisible(false);
        stand.setSmall(true);
        stand.setGravity(false);
        stand.setInvulnerable(true);
        stand.setSilent(true);
        stand.setCanPickupItems(false);
        stand.getPersistentDataContainer().set(keys.carcassId, PersistentDataType.STRING, cid.toString());
        stand.customName(Component.text("Туша: " + formatAnimalName(type) + " ", NamedTextColor.RED)
                .append(Component.text("(ПКМ Ножем)", NamedTextColor.GRAY)));
        stand.setCustomNameVisible(true);

        activeCarcasses.put(cid, new CarcassData(cid, type, standLoc, stand.getUniqueId(),
                System.currentTimeMillis() + 180_000L));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCarcassArmorStandClick(PlayerInteractAtEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!(event.getRightClicked() instanceof ArmorStand stand)) return;
        if (trySkinCarcassStand(event.getPlayer(), stand, event.getPlayer().getInventory().getItemInMainHand())) {
            event.setCancelled(true);
        }
    }

    private boolean trySkinCarcassStand(Player player, ArmorStand stand, ItemStack hand) {
        String idStr = stand.getPersistentDataContainer().get(keys.carcassId, PersistentDataType.STRING);
        if (idStr == null) return false;
        try {
            CarcassData carcass = activeCarcasses.get(UUID.fromString(idStr));
            if (carcass == null || carcass.skinned) {
                stand.remove();
                return true;
            }
            skinCarcass(player, carcass, stand, hand);
        } catch (IllegalArgumentException ignored) {
            stand.remove();
        }
        return true;
    }

    private boolean trySkinNearestCarcass(Player player, Location clickLoc, ItemStack hand) {
        for (CarcassData carcass : new ArrayList<>(activeCarcasses.values())) {
            if (!carcass.skinned && carcass.location.getWorld() == clickLoc.getWorld()
                    && carcass.location.distanceSquared(clickLoc) <= 4.5) {
                Entity stand = Bukkit.getEntity(carcass.standUuid);
                skinCarcass(player, carcass, stand, hand);
                return true;
            }
        }
        return false;
    }

    private void skinCarcass(Player player, CarcassData carcass, Entity stand, ItemStack hand) {
        boolean hasKnife = ID_HUNTING_KNIFE.equals(getItemId(hand));
        if (!hasKnife) {
            player.sendActionBar(Component.text(
                    "Потрібен Мисливський Ніж, щоб зняти шкуру та розібрати тушу",
                    NamedTextColor.RED));
            return;
        }

        carcass.skinned = true;
        activeCarcasses.remove(carcass.id);
        if (stand != null) stand.remove();

        World w = carcass.location.getWorld();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        Material meat = switch (carcass.type) {
            case PIG -> Material.PORKCHOP;
            case SHEEP, GOAT -> Material.MUTTON;
            default -> Material.BEEF;
        };
        int meatCount = (carcass.type == EntityType.COW || carcass.type == EntityType.POLAR_BEAR)
                ? rnd.nextInt(2, 5) : rnd.nextInt(1, 4);
        int hideCount = (carcass.type == EntityType.COW || carcass.type == EntityType.HORSE
                || carcass.type == EntityType.POLAR_BEAR) ? 2 : 1;

        w.dropItemNaturally(carcass.location, new ItemStack(meat, meatCount));
        w.dropItemNaturally(carcass.location, createItem(ID_RAW_HIDE, hideCount));
        w.dropItemNaturally(carcass.location, new ItemStack(Material.BONE, rnd.nextInt(1, 3)));

        consumeDurability(player, hand);
        w.playSound(carcass.location, Sound.ENTITY_SHEEP_SHEAR, 0.9f, 0.8f);
        w.spawnParticle(Particle.BLOCK, carcass.location.clone().add(0, 0.3, 0), 18, 0.25, 0.15, 0.25,
                Material.REDSTONE_BLOCK.createBlockData());
        player.sendActionBar(Component.text("Тушу розібрано: +" + hideCount + " Сира Шкура, +" + meatCount + " м'яса",
                NamedTextColor.GOLD));
    }

    private boolean handleCauldronInteraction(PlayerInteractEvent event, Player player, Block cauldron, ItemStack hand) {
        BlockKey key = BlockKey.of(cauldron);
        String handId = getItemId(hand);

        // Finished leather retrieval
        TanningBatch existing = tanningCauldrons.get(key);
        if (existing != null && existing.hasHide) {
            long now = System.currentTimeMillis();
            if (now >= existing.readyAt) {
                tanningCauldrons.remove(key);
                consumeCauldronWaterLevel(cauldron);
                cauldron.getWorld().dropItemNaturally(cauldron.getLocation().add(0.5, 1.0, 0.5),
                        new ItemStack(Material.LEATHER, 1));
                cauldron.getWorld().playSound(cauldron.getLocation(), Sound.ITEM_BUCKET_EMPTY, 0.8f, 1.1f);
                player.sendActionBar(Component.text("Дублення завершено: отримано 1x Вичинена Шкіра!", NamedTextColor.GREEN));
                return true;
            } else {
                long rem = Math.max(1L, (existing.readyAt - now) / 1000L);
                player.sendActionBar(Component.text("Шкура ще дубиться в таніні... (" + rem + "с)", NamedTextColor.YELLOW));
                return true;
            }
        }

        if (cauldron.getType() != Material.WATER_CAULDRON || hand == null) return false;

        // Step 1: Soak tree bark/log into water cauldron to prepare tannin
        if (Tag.LOGS.isTagged(hand.getType())) {
            TanningBatch batch = tanningCauldrons.computeIfAbsent(key, k -> {
                TanningBatch b = new TanningBatch();
                return b;
            });
            if (batch.hasTannin) {
                player.sendActionBar(Component.text("У чані вже є відвар кори — покладіть Сиру Шкуру", NamedTextColor.YELLOW));
                return true;
            }
            batch.hasTannin = true;
            hand.setAmount(hand.getAmount() - 1);
            cauldron.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, cauldron.getLocation().add(0.5, 0.9, 0.5), 10, 0.2, 0.15, 0.2, 0.01);
            cauldron.getWorld().playSound(cauldron.getLocation(), Sound.BLOCK_BREWING_STAND_BREW, 0.8f, 0.9f);
            player.sendActionBar(Component.text("Кора замочена в чані! Тепер ПКМ Сирою Шкурою", NamedTextColor.GOLD));
            return true;
        }

        // Step 2: Insert raw_hide into tannin cauldron
        if (ID_RAW_HIDE.equals(handId)) {
            if (existing == null || !existing.hasTannin) {
                player.sendActionBar(Component.text("Спершу додайте у воду кору (ПКМ будь-якою колодою)", NamedTextColor.RED));
                return true;
            }
            existing.hasHide = true;
            existing.readyAt = System.currentTimeMillis() + 15_000L;
            hand.setAmount(hand.getAmount() - 1);
            cauldron.getWorld().playSound(cauldron.getLocation(), Sound.ENTITY_GENERIC_SPLASH, 0.7f, 1.0f);
            player.sendActionBar(Component.text("Шкуру занурено в дубильний чан (15 сек)...", NamedTextColor.GOLD));
            return true;
        }
        return false;
    }

    private void consumeCauldronWaterLevel(Block cauldron) {
        if (cauldron.getBlockData() instanceof Levelled lvl) {
            if (lvl.getLevel() <= 1) {
                cauldron.setType(Material.CAULDRON);
            } else {
                lvl.setLevel(lvl.getLevel() - 1);
                cauldron.setBlockData(lvl);
            }
        }
    }

    // ==================== A13: PROSPECTING, REGIONAL ORES, CHARCOAL PIT & SALT ====================

    private void handleProspectingClick(PlayerInteractEvent event, Player player, Block block, ItemStack pick) {
        if (!PROSPECTABLE_STONE.contains(block.getType())) return;
        event.setCancelled(true);

        long now = System.currentTimeMillis();
        long cd = prospectCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < cd) return;
        prospectCooldowns.put(player.getUniqueId(), now + 2200L);

        consumeDurability(player, pick);
        block.getWorld().playSound(block.getLocation(), Sound.BLOCK_ANVIL_HIT, 0.4f, 1.6f);

        // Scan 8-block radius for actual ores
        Map<Material, Integer> found = new HashMap<>();
        World w = block.getWorld();
        int bx = block.getX();
        int by = block.getY();
        int bz = block.getZ();
        for (int dx = -8; dx <= 8; dx++) {
            for (int dy = -6; dy <= 6; dy++) {
                for (int dz = -8; dz <= 8; dz++) {
                    Material m = w.getBlockAt(bx + dx, by + dy, bz + dz).getType();
                    if (NATURAL_ORES.contains(m) || m == Material.CALCITE) {
                        found.merge(m, 1, Integer::sum);
                    }
                }
            }
        }

        String chunkVein = evaluateChunkMineralSignature(block.getChunk(), block.getBiome());
        if (found.isEmpty()) {
            player.sendMessage(Component.text("[Георозвідка] ", NamedTextColor.AQUA)
                    .append(Component.text("У радіусі 8 бл. руд не виявлено. Порода чанку: " + chunkVein, NamedTextColor.GRAY)));
        } else {
            Material topMat = null;
            int topCount = 0;
            for (Map.Entry<Material, Integer> e : found.entrySet()) {
                if (e.getValue() > topCount) {
                    topCount = e.getValue();
                    topMat = e.getKey();
                }
            }
            String density = topCount >= 8 ? "Дуже багата жила" : topCount >= 3 ? "Помірний пласт" : "Слабкі сліди";
            player.sendMessage(Component.text("[Георозвідка] ", NamedTextColor.AQUA)
                    .append(Component.text(density + ": " + formatOreName(topMat) + " (" + topCount + " бл.) | Чанк: " + chunkVein,
                            NamedTextColor.YELLOW)));
        }
    }

    private String evaluateChunkMineralSignature(Chunk chunk, Biome biome) {
        long hash = Math.abs(chunk.getX() * 73428767L ^ chunk.getZ() * 912931L);
        String biomeHint = biome.name();
        if (biomeHint.contains("PEAKS") || biomeHint.contains("HILLS") || biomeHint.contains("STONY") || biomeHint.contains("DRIPSTONE")) {
            return (hash % 2 == 0) ? "Гірський залізно-вугільний хребет" : "Високорудна кам'яна жила";
        }
        return switch ((int) (hash % 4)) {
            case 0 -> "Бідні осадові породи";
            case 1 -> "Соляно-вапнякові прошарки";
            case 2 -> "Вугільна лінза";
            default -> "Розсіяні залізисті вкраплення";
        };
    }

    private void handleRegionalOreYield(BlockBreakEvent event, Block block, Material oreType) {
        String biome = block.getBiome().name();
        boolean richRegion = biome.contains("PEAKS") || biome.contains("HILLS") || biome.contains("STONY")
                || biome.contains("DRIPSTONE") || block.getY() < 16;
        boolean sparsePlains = (biome.contains("PLAINS") || biome.contains("DESERT") || biome.contains("BEACH"))
                && block.getY() > 28;

        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        if (richRegion && rnd.nextDouble() < 0.42) {
            ItemStack bonus = switch (oreType) {
                case COAL_ORE, DEEPSLATE_COAL_ORE -> new ItemStack(Material.COAL, 1);
                case IRON_ORE, DEEPSLATE_IRON_ORE -> new ItemStack(Material.RAW_IRON, 1);
                case COPPER_ORE, DEEPSLATE_COPPER_ORE -> new ItemStack(Material.RAW_COPPER, 1);
                case GOLD_ORE, DEEPSLATE_GOLD_ORE -> new ItemStack(Material.RAW_GOLD, 1);
                default -> null;
            };
            if (bonus != null) {
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), bonus);
            }
        } else if (sparsePlains && rnd.nextDouble() < 0.35) {
            // Surface plains give sparser nuggets/gravel instead of full veins
            event.setDropItems(false);
            ItemStack sparseDrop = switch (oreType) {
                case IRON_ORE, DEEPSLATE_IRON_ORE -> new ItemStack(Material.IRON_NUGGET, 3);
                case GOLD_ORE, DEEPSLATE_GOLD_ORE -> new ItemStack(Material.GOLD_NUGGET, 3);
                case COAL_ORE, DEEPSLATE_COAL_ORE -> new ItemStack(Material.CHARCOAL, 1);
                default -> new ItemStack(Material.COBBLESTONE, 1);
            };
            block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), sparseDrop);
        }
    }

    private boolean tryIgniteCharcoalPit(Player player, Block originLog) {
        List<Location> cluster = collectConnectedLogs(originLog, 16);
        if (cluster.isEmpty()) return false;

        for (Location loc : cluster) {
            Block b = loc.getBlock();
            if (!isLogInsulated(b)) {
                return false;
            }
        }

        activeCharcoalPits.add(new CharcoalPit(originLog.getLocation(), cluster, System.currentTimeMillis() + 18_000L));
        originLog.getWorld().playSound(originLog.getLocation(), Sound.ITEM_FLINTANDSTEEL_USE, 1.0f, 0.8f);
        player.sendMessage(Component.text("[Вугільна Яма] ", NamedTextColor.GOLD)
                .append(Component.text("Запалено обпал " + cluster.size() + " колод (18 сек)!", NamedTextColor.YELLOW)));
        return true;
    }

    private List<Location> collectConnectedLogs(Block start, int maxLogs) {
        List<Location> result = new ArrayList<>();
        Set<BlockKey> visited = new HashSet<>();
        Deque<Block> queue = new ArrayDeque<>();
        queue.add(start);
        visited.add(BlockKey.of(start));
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN};

        while (!queue.isEmpty() && result.size() < maxLogs) {
            Block cur = queue.poll();
            result.add(cur.getLocation());
            for (BlockFace face : faces) {
                Block nb = cur.getRelative(face);
                if (Tag.LOGS.isTagged(nb.getType())) {
                    BlockKey key = BlockKey.of(nb);
                    if (visited.add(key)) {
                        queue.add(nb);
                    }
                }
            }
        }
        return result;
    }

    private boolean isLogInsulated(Block logBlock) {
        BlockFace[] faces = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP};
        int sealedSides = 0;
        for (BlockFace face : faces) {
            Material m = logBlock.getRelative(face).getType();
            if (Tag.LOGS.isTagged(m) || PIT_INSULATORS.contains(m)) {
                sealedSides++;
            }
        }
        return sealedSides >= 4;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCharcoalLogBurn(BlockBurnEvent event) {
        Location loc = event.getBlock().getLocation();
        for (CharcoalPit pit : activeCharcoalPits) {
            for (Location pitLog : pit.logBlocks) {
                if (pitLog.getWorld() == loc.getWorld() && pitLog.distanceSquared(loc) < 1.5) {
                    event.setCancelled(true);
                    return;
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFurnaceSaltSmelt(FurnaceSmeltEvent event) {
        if (event.getSource().getType() == Material.WATER_BUCKET) {
            event.setResult(createSalt(2));
        }
    }

    private ItemStack createSalt(int qty) {
        if (saltFactory != null) {
            ItemStack salt = saltFactory.apply(qty);
            if (salt != null) return salt;
        }
        return new ItemStack(Material.SUGAR, qty);
    }

    // ==================== A15: TORCH/CAMPFIRE BURNOUT ====================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTorchOrCampfirePlace(BlockPlaceEvent event) {
        Block block = event.getBlock();
        Material t = block.getType();
        if (t == Material.TORCH || t == Material.WALL_TORCH) {
            fireBurnExpiry.put(BlockKey.of(block), System.currentTimeMillis() + 1_500_000L);
        } else if (t == Material.CAMPFIRE || t == Material.SOUL_CAMPFIRE) {
            fireBurnExpiry.put(BlockKey.of(block), System.currentTimeMillis() + 900_000L);
        }
    }

    // ==================== PERIODIC TICKS ====================

    private void tickMain() {
        long now = System.currentTimeMillis();

        // 1. Injured prey crimson blood droplets
        Iterator<Map.Entry<UUID, Long>> preyIt = woundedPreyUntil.entrySet().iterator();
        while (preyIt.hasNext()) {
            Map.Entry<UUID, Long> entry = preyIt.next();
            if (now > entry.getValue()) {
                preyIt.remove();
                continue;
            }
            Entity entity = Bukkit.getEntity(entry.getKey());
            if (!(entity instanceof LivingEntity living) || living.isDead()) {
                preyIt.remove();
                continue;
            }
            living.getWorld().spawnParticle(Particle.BLOCK, living.getLocation().add(0, 0.2, 0), 4, 0.15, 0.05, 0.15,
                    Material.REDSTONE_BLOCK.createBlockData());
        }

        // 2. Charcoal Pits progress
        Iterator<CharcoalPit> pitIt = activeCharcoalPits.iterator();
        while (pitIt.hasNext()) {
            CharcoalPit pit = pitIt.next();
            if (pit.center.getWorld() == null) {
                pitIt.remove();
                continue;
            }
            pit.center.getWorld().spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE,
                    pit.center.clone().add(0.5, 1.8, 0.5), 3, 0.25, 0.25, 0.25, 0.02);
            if (now >= pit.readyAt) {
                int produced = 0;
                for (Location logLoc : pit.logBlocks) {
                    Block b = logLoc.getBlock();
                    if (Tag.LOGS.isTagged(b.getType())) {
                        b.setType(Material.AIR);
                        produced += 2;
                    }
                }
                if (produced > 0) {
                    pit.center.getWorld().dropItemNaturally(pit.center.clone().add(0.5, 0.5, 0.5),
                            new ItemStack(Material.CHARCOAL, produced));
                    pit.center.getWorld().playSound(pit.center, Sound.BLOCK_FIRE_EXTINGUISH, 0.9f, 0.9f);
                }
                pitIt.remove();
            }
        }

        // 3. Player ticks: snowshoes, hearth shelter warmth, season rollover HUD, salt evaporation above campfires
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead()) continue;
            World w = player.getWorld();
            Season season = getCurrentSeason(w);

            // Dawn season announcement
            long dayTotal = Math.max(0L, w.getFullTime() / 24000L);
            Integer prevDay = lastAnnouncedSeasonDay.put(player.getUniqueId(), (int) dayTotal);
            if (prevDay != null && prevDay != (int) dayTotal) {
                player.sendActionBar(Component.text("Пора року: ", NamedTextColor.GRAY)
                        .append(Component.text(season.displayName + " (День " + getDayInSeason(w) + "/7)", season.color)));
            }

            // A15: Snowshoes vs winter snow wading slowness
            Material feetMat = player.getLocation().getBlock().getType();
            Material underMat = player.getLocation().clone().subtract(0, 0.3, 0).getBlock().getType();
            boolean inSnow = feetMat == Material.SNOW || feetMat == Material.POWDER_SNOW
                    || underMat == Material.SNOW_BLOCK;
            ItemStack boots = player.getInventory().getBoots();
            boolean hasSnowshoes = ID_SNOWSHOES.equals(getItemId(boots));
            if (season == Season.WINTER && inSnow && !hasSnowshoes
                    && player.getGameMode() == org.bukkit.GameMode.SURVIVAL) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 35, 0, true, false, false));
            }

            // A15: Interior Hearth shelter bonus (updates warmth PDC gently when sheltered near fire)
            if (isPlayerShelteredNearHearth(player)) {
                Double curWarmth = player.getPersistentDataContainer().get(keys.warmth, PersistentDataType.DOUBLE);
                double next = Math.min(100.0, (curWarmth != null ? curWarmth : 60.0) + 1.5);
                player.getPersistentDataContainer().set(keys.warmth, PersistentDataType.DOUBLE, next);
            }
        }
    }

    private void tickEnvironment() {
        long now = System.currentTimeMillis();

        // Clean up expired carcasses
        Iterator<CarcassData> carcIt = activeCarcasses.values().iterator();
        while (carcIt.hasNext()) {
            CarcassData c = carcIt.next();
            if (now > c.expiresAt) {
                Entity stand = Bukkit.getEntity(c.standUuid);
                if (stand != null) stand.remove();
                carcIt.remove();
            }
        }

        // Salt evaporation over heated cauldrons near players & torch/campfire burnout
        Set<BlockKey> checkedCauldrons = new HashSet<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            World w = player.getWorld();
            Season season = getCurrentSeason(w);

            // Sample water surface frost in winter
            if (season == Season.WINTER) {
                ThreadLocalRandom rnd = ThreadLocalRandom.current();
                for (int i = 0; i < 4; i++) {
                    int rx = player.getLocation().getBlockX() + rnd.nextInt(-10, 11);
                    int rz = player.getLocation().getBlockZ() + rnd.nextInt(-10, 11);
                    Block top = w.getHighestBlockAt(rx, rz);
                    if (top.getType() == Material.WATER && top.getRelative(BlockFace.DOWN).getType().isSolid()) {
                        top.setType(Material.ICE);
                    }
                }
            }

            // Scan 8-block box around player for boiling salt cauldrons & exposed rain burnout
            Location pLoc = player.getLocation();
            int px = pLoc.getBlockX();
            int py = pLoc.getBlockY();
            int pz = pLoc.getBlockZ();
            for (int dx = -8; dx <= 8; dx++) {
                for (int dy = -4; dy <= 5; dy++) {
                    for (int dz = -8; dz <= 8; dz++) {
                        Block b = w.getBlockAt(px + dx, py + dy, pz + dz);
                        Material t = b.getType();
                        if (t == Material.WATER_CAULDRON) {
                            BlockKey k = BlockKey.of(b);
                            if (checkedCauldrons.add(k)) {
                                Block below = b.getRelative(BlockFace.DOWN);
                                if ((below.getType() == Material.CAMPFIRE || below.getType() == Material.SOUL_CAMPFIRE)
                                        && below.getBlockData() instanceof Lightable l && l.isLit()
                                        && !tanningCauldrons.containsKey(k)) {
                                    b.getWorld().spawnParticle(Particle.CLOUD, b.getLocation().add(0.5, 1.0, 0.5), 3, 0.15, 0.1, 0.15, 0.01);
                                    if (ThreadLocalRandom.current().nextDouble() < 0.45) {
                                        consumeCauldronWaterLevel(b);
                                        b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 1.05, 0.5), createSalt(1));
                                        b.getWorld().playSound(b.getLocation(), Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP, 0.7f, 1.3f);
                                    }
                                }
                            }
                        } else if ((t == Material.TORCH || t == Material.WALL_TORCH || t == Material.CAMPFIRE)
                                && w.hasStorm() && w.getHighestBlockYAt(b.getLocation()) <= b.getY()) {
                            // Rain washes out exposed flames
                            if (ThreadLocalRandom.current().nextDouble() < 0.25) {
                                extinguishFireBlock(b);
                            }
                        }
                    }
                }
            }

            // Winter outdoor livestock chill check
            if (season == Season.WINTER || w.hasStorm()) {
                for (Entity nearby : player.getNearbyEntities(24, 10, 24)) {
                    if (nearby instanceof Animals animal && w.getHighestBlockYAt(animal.getLocation()) <= animal.getLocation().getBlockY()) {
                        animal.getWorld().spawnParticle(Particle.SNOWFLAKE, animal.getLocation().add(0, 0.8, 0), 3, 0.3, 0.2, 0.3, 0.01);
                        animal.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 120, 0, true, false, false));
                    }
                }
            }
        }

        // Timed torch / campfire burnout cleanup
        Iterator<Map.Entry<BlockKey, Long>> burnIt = fireBurnExpiry.entrySet().iterator();
        while (burnIt.hasNext()) {
            Map.Entry<BlockKey, Long> entry = burnIt.next();
            if (now < entry.getValue()) continue;
            burnIt.remove();
            World w = Bukkit.getWorld(entry.getKey().worldId());
            if (w == null || !w.isChunkLoaded(entry.getKey().x() >> 4, entry.getKey().z() >> 4)) continue;
            Block b = w.getBlockAt(entry.getKey().x(), entry.getKey().y(), entry.getKey().z());
            extinguishFireBlock(b);
        }
    }

    private void extinguishFireBlock(Block b) {
        Material t = b.getType();
        if (t == Material.TORCH || t == Material.WALL_TORCH) {
            b.setType(Material.AIR);
            b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.3, 0.5), new ItemStack(Material.STICK, 1));
            b.getWorld().playSound(b.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.5f, 1.2f);
        } else if ((t == Material.CAMPFIRE || t == Material.SOUL_CAMPFIRE)
                && b.getBlockData() instanceof Lightable lightable && lightable.isLit()) {
            lightable.setLit(false);
            b.setBlockData(lightable);
            b.getWorld().playSound(b.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.7f, 1.0f);
        }
    }

    private void tickPredators() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            World w = player.getWorld();
            if (w.getEnvironment() != World.Environment.NORMAL) continue;
            boolean isNight = w.getTime() >= 13000L && w.getTime() <= 23000L;
            if (!isNight && getCurrentSeason(w) != Season.WINTER) continue;

            for (Entity nearby : player.getNearbyEntities(24, 10, 24)) {
                if (!(nearby instanceof Animals prey)) continue;
                if (prey.getLocation().getBlock().getLightFromBlocks() >= 6) continue;
                if (ThreadLocalRandom.current().nextDouble() >= 0.12) break;

                Location spawnLoc = prey.getLocation().clone().add(
                        ThreadLocalRandom.current().nextInt(-18, 19), 0, ThreadLocalRandom.current().nextInt(-18, 19));
                spawnLoc.setY(w.getHighestBlockYAt(spawnLoc) + 1);
                if (getCurrentSeason(w) == Season.WINTER && ThreadLocalRandom.current().nextBoolean()) {
                    PolarBear bear = (PolarBear) w.spawnEntity(spawnLoc, EntityType.POLAR_BEAR, CreatureSpawnEvent.SpawnReason.CUSTOM);
                    bear.customName(Component.text("Зимовий Дикий Ведмідь", NamedTextColor.RED));
                    bear.setTarget(prey);
                } else {
                    Wolf wolf = (Wolf) w.spawnEntity(spawnLoc, EntityType.WOLF, CreatureSpawnEvent.SpawnReason.CUSTOM);
                    wolf.setAngry(true);
                    wolf.setTarget(prey);
                }
                player.sendMessage(Component.text("[Загроза] ", NamedTextColor.DARK_RED)
                        .append(Component.text("Хижаки підкралися до неосвітленої худоби! Поставте смолоскипи або ліхтарі.", NamedTextColor.RED)));
                break;
            }
        }
    }

    private boolean isPlayerShelteredNearHearth(Player player) {
        Location loc = player.getLocation();
        World w = loc.getWorld();
        if (w == null) return false;
        if (w.getHighestBlockYAt(loc) <= loc.getBlockY()) return false; // needs solid roof

        int px = loc.getBlockX();
        int py = loc.getBlockY();
        int pz = loc.getBlockZ();
        for (int dx = -6; dx <= 6; dx += 2) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -6; dz <= 6; dz += 2) {
                    Block b = w.getBlockAt(px + dx, py + dy, pz + dz);
                    if (HEAT_BLOCKS.contains(b.getType())) {
                        if (b.getBlockData() instanceof Lightable l) {
                            if (l.isLit()) return true;
                        } else {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    private void consumeDurability(Player player, ItemStack tool) {
        if (tool == null || player.getGameMode() == org.bukkit.GameMode.CREATIVE) return;
        ItemMeta meta = tool.getItemMeta();
        if (meta instanceof Damageable dmg) {
            int next = dmg.getDamage() + 1;
            if (next >= tool.getType().getMaxDurability()) {
                tool.setAmount(0);
                player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.8f, 1.0f);
            } else {
                dmg.setDamage(next);
                tool.setItemMeta(meta);
            }
        }
    }

    private String formatAnimalName(EntityType type) {
        return switch (type) {
            case COW, MOOSHROOM -> "Корова";
            case PIG -> "Свиня";
            case SHEEP -> "Вівця";
            case HORSE, DONKEY, MULE -> "Кінь";
            case GOAT -> "Коза";
            case POLAR_BEAR -> "Ведмідь";
            case WOLF -> "Вовк";
            default -> "Звір";
        };
    }

    private String formatOreName(Material ore) {
        if (ore == null) return "Невідома порода";
        return switch (ore) {
            case COAL_ORE, DEEPSLATE_COAL_ORE -> "Вугілля";
            case IRON_ORE, DEEPSLATE_IRON_ORE -> "Залізна руда";
            case COPPER_ORE, DEEPSLATE_COPPER_ORE -> "Мідна руда";
            case GOLD_ORE, DEEPSLATE_GOLD_ORE -> "Золота руда";
            case CALCITE -> "Мінеральна жила / Кальцит";
            default -> ore.name();
        };
    }
}
