package com.yunexal.nestorium.provisions;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Lightable;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockCookEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.FurnaceRecipe;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.SmokingRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public final class ProvisionAndBreweryManager implements Listener {

    public static final String ID_MINERAL_SALT = "mineral_salt";
    public static final String ID_SALTED_MEAT = "salted_meat";
    public static final String ID_CURED_FISH = "cured_fish";
    public static final String ID_HARDTACK_BISCUIT = "hardtack_biscuit";
    public static final String ID_AGED_BARLEY_ALE = "aged_barley_ale";
    public static final String ID_ROYAL_MEAD = "royal_mead";
    public static final String ID_CELLAR_BERRY_WINE = "cellar_berry_wine";
    public static final String ID_NESTOR_RESERVE = "nestor_reserve";

    private static final long BASE_SHELF_LIFE_MS = 30L * 60L * 1000L; // 30 minutes base shelf life
    private static final long CELLAR_CHECK_INTERVAL_TICKS = 1200L; // 60 seconds
    private static final long CELLAR_CHECK_INTERVAL_MS = 60_000L;
    private static final long CELLAR_TIME_COMPENSATION_MS = (CELLAR_CHECK_INTERVAL_MS * 7L) / 8L; // 8x slower spoilage
    private static final long FERMENTATION_DURATION_MS = 60_000L; // 60 seconds standard barrel aging
    private static final long OWNER_FERMENTATION_DURATION_MS = 30_000L; // 30 seconds for Nestor_Churin

    private static final Set<Material> PERISHABLE_FOODS = EnumSet.of(
            Material.BEEF, Material.COOKED_BEEF,
            Material.PORKCHOP, Material.COOKED_PORKCHOP,
            Material.MUTTON, Material.COOKED_MUTTON,
            Material.CHICKEN, Material.COOKED_CHICKEN,
            Material.RABBIT, Material.COOKED_RABBIT,
            Material.COD, Material.COOKED_COD,
            Material.SALMON, Material.COOKED_SALMON,
            Material.TROPICAL_FISH,
            Material.MUSHROOM_STEW, Material.RABBIT_STEW,
            Material.BEETROOT_SOUP, Material.SUSPICIOUS_STEW,
            Material.BAKED_POTATO, Material.BREAD, Material.PUMPKIN_PIE
    );

    private static final Set<Material> COLD_CELLAR_WALL_BLOCKS = EnumSet.of(
            Material.STONE_BRICKS, Material.MOSSY_STONE_BRICKS, Material.CRACKED_STONE_BRICKS,
            Material.CHISELED_STONE_BRICKS, Material.DEEPSLATE_BRICKS, Material.CRACKED_DEEPSLATE_BRICKS,
            Material.DEEPSLATE_TILES, Material.CRACKED_DEEPSLATE_TILES, Material.COBBLED_DEEPSLATE,
            Material.POLISHED_DEEPSLATE, Material.DEEPSLATE, Material.TUFF_BRICKS,
            Material.PACKED_ICE, Material.BLUE_ICE, Material.ICE, Material.SNOW_BLOCK
    );

    private static final Set<Material> SHOVEL_MATERIALS = EnumSet.of(
            Material.WOODEN_SHOVEL, Material.STONE_SHOVEL, Material.IRON_SHOVEL,
            Material.GOLDEN_SHOVEL, Material.DIAMOND_SHOVEL, Material.NETHERITE_SHOVEL
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;

    private final NamespacedKey barrelStartKey;
    private final NamespacedKey barrelDrinkKey;
    private final NamespacedKey barrelPotencyKey;
    private final NamespacedKey barrelOwnerSealedKey;

    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Set<Location> trackedCellars = ConcurrentHashMap.newKeySet();
    private final Map<Location, FermentingBarrelState> activeBarrels = new ConcurrentHashMap<>();

    private BukkitTask cellarTask;
    private BukkitTask breweryTask;

    public ProvisionAndBreweryManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.barrelStartKey = new NamespacedKey(plugin, "barrel_ferment_start");
        this.barrelDrinkKey = new NamespacedKey(plugin, "barrel_ferment_drink");
        this.barrelPotencyKey = new NamespacedKey(plugin, "barrel_ferment_potency");
        this.barrelOwnerSealedKey = new NamespacedKey(plugin, "barrel_owner_sealed");
    }

    public void start() {
        registerRecipes();
        this.cellarTask = Bukkit.getScheduler().runTaskTimer(
                plugin,
                this::tickColdCellarsAndSpoilage,
                CELLAR_CHECK_INTERVAL_TICKS,
                CELLAR_CHECK_INTERVAL_TICKS
        );
        this.breweryTask = Bukkit.getScheduler().runTaskTimer(
                plugin,
                this::tickFermentingBarrelsAndCauldrons,
                100L,
                100L
        );
    }

    public void shutdown() {
        if (cellarTask != null) {
            cellarTask.cancel();
            cellarTask = null;
        }
        if (breweryTask != null) {
            breweryTask.cancel();
            breweryTask = null;
        }
        for (NamespacedKey key : registeredRecipes) {
            Bukkit.removeRecipe(key);
        }
        registeredRecipes.clear();
        trackedCellars.clear();
        activeBarrels.clear();
    }

    public List<String> getItemIds() {
        return List.of(
                ID_MINERAL_SALT,
                ID_SALTED_MEAT,
                ID_CURED_FISH,
                ID_HARDTACK_BISCUIT,
                ID_AGED_BARLEY_ALE,
                ID_ROYAL_MEAD,
                ID_CELLAR_BERRY_WINE,
                ID_NESTOR_RESERVE
        );
    }

    public ItemStack createItem(String id) {
        return createItem(id, 1);
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) {
            return null;
        }
        int safeAmount = Math.max(1, Math.min(64, amount));
        long now = System.currentTimeMillis();

        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_MINERAL_SALT -> buildMineralSalt(safeAmount);
            case ID_SALTED_MEAT -> buildSaltedMeat(safeAmount, now, false);
            case ID_CURED_FISH -> buildCuredFish(safeAmount, now, false);
            case ID_HARDTACK_BISCUIT -> buildHardtackBiscuit(safeAmount, now);
            case ID_AGED_BARLEY_ALE -> buildDrink(
                    ID_AGED_BARLEY_ALE,
                    safeAmount,
                    "Витриманий Ячмінний Ель",
                    TextColor.color(0xE6A12E),
                    Color.fromRGB(224, 152, 36),
                    1,
                    false,
                    List.of(
                            line("Густий бурштиновий ель подвійного бродіння.", NamedTextColor.GRAY),
                            line("Ефекти: Квапливість I, Стійкість I та легкий хміль.", NamedTextColor.GOLD),
                            line("Витримано в дубовій бочці.", NamedTextColor.DARK_GRAY)
                    )
            );
            case ID_ROYAL_MEAD -> buildDrink(
                    ID_ROYAL_MEAD,
                    safeAmount,
                    "Стародавня Медовуха",
                    TextColor.color(0xF5C542),
                    Color.fromRGB(245, 194, 54),
                    1,
                    false,
                    List.of(
                            line("Запашний напій із дикого меду та лугових трав.", NamedTextColor.GRAY),
                            line("Ефекти: Регенерація I, Поглинання I та зігрівання.", NamedTextColor.YELLOW),
                            line("Традиційний рецепт княжих погребів.", NamedTextColor.DARK_GRAY)
                    )
            );
            case ID_CELLAR_BERRY_WINE -> buildDrink(
                    ID_CELLAR_BERRY_WINE,
                    safeAmount,
                    "Терпке Погребове Вино",
                    TextColor.color(0xB82547),
                    Color.fromRGB(145, 22, 52),
                    1,
                    false,
                    List.of(
                            line("Темно-рубінове вино з лісових ягід холодного льоху.", NamedTextColor.GRAY),
                            line("Ефекти: Сила I та високе насичення.", NamedTextColor.RED),
                            line("Витримано при температурі +4°C.", NamedTextColor.DARK_GRAY)
                    )
            );
            case ID_NESTOR_RESERVE -> buildDrink(
                    ID_NESTOR_RESERVE,
                    safeAmount,
                    "Особливий Резерв Нестора",
                    TextColor.color(0xC96BFF),
                    Color.fromRGB(138, 43, 226),
                    3,
                    true,
                    List.of(
                            line("Легендарний купаж із особистих льохів майстра.", NamedTextColor.LIGHT_PURPLE),
                            line("Ефекти: Регенерація II, Стійкість I, Квапливість II, Ситість.", NamedTextColor.GOLD),
                            line("Вищий сорт • Запечатано: " + NestoriumKeys.OWNER_NAME, NamedTextColor.AQUA)
                    )
            );
            default -> null;
        };
    }

    private ItemStack buildMineralSalt(int amount) {
        ItemStack item = new ItemStack(Material.SUGAR, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Кристалічна Сіль", NamedTextColor.WHITE)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    line("Чисті кристали солі, випарені з джерельної ропи.", NamedTextColor.GRAY),
                    line("Використовується для засолювання м'яса, риби та сухарів.", NamedTextColor.AQUA),
                    line("Подовжує термін зберігання провізії у 5 разів.", NamedTextColor.DARK_AQUA)
            ));
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_MINERAL_SALT);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildSaltedMeat(int amount, long timestamp, boolean masterCrafted) {
        ItemStack item = new ItemStack(Material.COOKED_BEEF, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Просолена Солонина", TextColor.color(0xE07A5F))
                    .decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            lore.add(line("Щільно натерта кристалічною сіллю яловичина.", NamedTextColor.GRAY));
            lore.add(line("Консервація: Засолено (Термін зберігання ×5)", NamedTextColor.AQUA));
            lore.add(line("Поживність: Відновлює підвищений запас сил", NamedTextColor.GOLD));
            if (masterCrafted) {
                lore.add(line("Провізія Майстра: " + NestoriumKeys.OWNER_NAME, NamedTextColor.LIGHT_PURPLE));
            }
            meta.lore(lore);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(keys.itemId, PersistentDataType.STRING, ID_SALTED_MEAT);
            pdc.set(keys.foodTimestamp, PersistentDataType.LONG, timestamp);
            pdc.set(keys.foodPreserved, PersistentDataType.INTEGER, 5);
            if (masterCrafted) {
                pdc.set(keys.masterStamp, PersistentDataType.STRING, NestoriumKeys.OWNER_NAME);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildCuredFish(int amount, long timestamp, boolean masterCrafted) {
        ItemStack item = new ItemStack(Material.COOKED_COD, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("В'ялена Риба з Сіллю", TextColor.color(0x81B29A))
                    .decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            lore.add(line("Просолена та пров'ялена на вітрі річкова риба.", NamedTextColor.GRAY));
            lore.add(line("Консервація: Засолено (Термін зберігання ×5)", NamedTextColor.AQUA));
            lore.add(line("Поживність: Легка похідна їжа моряків і купців", NamedTextColor.GREEN));
            if (masterCrafted) {
                lore.add(line("Провізія Майстра: " + NestoriumKeys.OWNER_NAME, NamedTextColor.LIGHT_PURPLE));
            }
            meta.lore(lore);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(keys.itemId, PersistentDataType.STRING, ID_CURED_FISH);
            pdc.set(keys.foodTimestamp, PersistentDataType.LONG, timestamp);
            pdc.set(keys.foodPreserved, PersistentDataType.INTEGER, 5);
            if (masterCrafted) {
                pdc.set(keys.masterStamp, PersistentDataType.STRING, NestoriumKeys.OWNER_NAME);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildHardtackBiscuit(int amount, long timestamp) {
        ItemStack item = new ItemStack(Material.BREAD, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Похідні Сухарі", TextColor.color(0xD4A373))
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(
                    line("Двічі випечений житній хліб із сіллю.", NamedTextColor.GRAY),
                    line("Консервація: Не псується (Ідеально для дальніх походів)", NamedTextColor.YELLOW),
                    line("Стійкий до вологи та спеки.", NamedTextColor.DARK_GRAY)
            ));
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(keys.itemId, PersistentDataType.STRING, ID_HARDTACK_BISCUIT);
            pdc.set(keys.foodTimestamp, PersistentDataType.LONG, timestamp);
            pdc.set(keys.foodPreserved, PersistentDataType.INTEGER, 99);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack buildDrink(
            String id,
            int amount,
            String displayName,
            TextColor nameColor,
            Color potionColor,
            int potency,
            boolean ownerSealed,
            List<Component> lore
    ) {
        ItemStack item = new ItemStack(Material.POTION, Math.min(16, amount));
        ItemMeta rawMeta = item.getItemMeta();
        if (rawMeta instanceof PotionMeta meta) {
            meta.displayName(Component.text(displayName, nameColor).decoration(TextDecoration.ITALIC, false));
            meta.setColor(potionColor);
            meta.lore(lore);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(keys.itemId, PersistentDataType.STRING, id);
            pdc.set(keys.drinkType, PersistentDataType.STRING, id);
            pdc.set(keys.drinkPotency, PersistentDataType.INTEGER, potency);
            if (ownerSealed) {
                pdc.set(keys.masterStamp, PersistentDataType.STRING, NestoriumKeys.OWNER_NAME);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    private void registerRecipes() {
        NamespacedKey smeltKelpSalt = new NamespacedKey(plugin, "smelt_kelp_mineral_salt");
        FurnaceRecipe kelpRecipe = new FurnaceRecipe(
                smeltKelpSalt,
                createItem(ID_MINERAL_SALT, 1),
                Material.KELP,
                0.25f,
                160
        );
        Bukkit.addRecipe(kelpRecipe);
        registeredRecipes.add(smeltKelpSalt);

        NamespacedKey smokeKelpSalt = new NamespacedKey(plugin, "smoke_kelp_mineral_salt");
        SmokingRecipe smokeSaltRecipe = new SmokingRecipe(
                smokeKelpSalt,
                createItem(ID_MINERAL_SALT, 1),
                Material.WATER_BUCKET,
                0.35f,
                140
        );
        Bukkit.addRecipe(smokeSaltRecipe);
        registeredRecipes.add(smokeKelpSalt);

        NamespacedKey saltedMeatKey = new NamespacedKey(plugin, "craft_salted_meat");
        ShapelessRecipe saltedMeatRecipe = new ShapelessRecipe(saltedMeatKey, createItem(ID_SALTED_MEAT, 1));
        saltedMeatRecipe.addIngredient(new RecipeChoice.MaterialChoice(
                Material.COOKED_BEEF, Material.BEEF, Material.PORKCHOP, Material.COOKED_PORKCHOP, Material.COOKED_MUTTON
        ));
        saltedMeatRecipe.addIngredient(Material.SUGAR);
        Bukkit.addRecipe(saltedMeatRecipe);
        registeredRecipes.add(saltedMeatKey);

        NamespacedKey curedFishKey = new NamespacedKey(plugin, "craft_cured_fish");
        ShapelessRecipe curedFishRecipe = new ShapelessRecipe(curedFishKey, createItem(ID_CURED_FISH, 1));
        curedFishRecipe.addIngredient(new RecipeChoice.MaterialChoice(
                Material.COOKED_COD, Material.COD, Material.COOKED_SALMON, Material.SALMON
        ));
        curedFishRecipe.addIngredient(Material.SUGAR);
        Bukkit.addRecipe(curedFishRecipe);
        registeredRecipes.add(curedFishKey);

        NamespacedKey hardtackKey = new NamespacedKey(plugin, "craft_hardtack_biscuit");
        ShapelessRecipe hardtackRecipe = new ShapelessRecipe(hardtackKey, createItem(ID_HARDTACK_BISCUIT, 2));
        hardtackRecipe.addIngredient(Material.BREAD);
        hardtackRecipe.addIngredient(Material.SUGAR);
        Bukkit.addRecipe(hardtackRecipe);
        registeredRecipes.add(hardtackKey);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareSaltedCraft(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        ItemStack result = inv.getResult();
        if (result == null || !result.hasItemMeta()) {
            return;
        }
        String resultId = result.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
        if (resultId == null) {
            return;
        }
        if (!resultId.equals(ID_SALTED_MEAT) && !resultId.equals(ID_CURED_FISH) && !resultId.equals(ID_HARDTACK_BISCUIT)) {
            return;
        }

        boolean hasValidMineralSalt = false;
        for (ItemStack matrixItem : inv.getMatrix()) {
            if (matrixItem == null || matrixItem.getType() != Material.SUGAR) {
                continue;
            }
            if (isCustomItem(matrixItem, ID_MINERAL_SALT)) {
                hasValidMineralSalt = true;
            } else {
                inv.setResult(null);
                return;
            }
        }

        if (!hasValidMineralSalt) {
            inv.setResult(null);
            return;
        }

        boolean isOwner = event.getViewers().stream()
                .filter(Player.class::isInstance)
                .map(Player.class::cast)
                .anyMatch(NestoriumKeys::isOwner);

        long now = System.currentTimeMillis();
        if (resultId.equals(ID_SALTED_MEAT)) {
            inv.setResult(buildSaltedMeat(1, now, isOwner));
        } else if (resultId.equals(ID_CURED_FISH)) {
            inv.setResult(buildCuredFish(1, now, isOwner));
        } else {
            inv.setResult(buildHardtackBiscuit(2, now));
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBoilingCauldronAndBarrelInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked == null) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack handItem = player.getInventory().getItemInMainHand();

        if (clicked.getType() == Material.WATER_CAULDRON) {
            if (isBoilingCauldron(clicked) && (handItem.getType().isAir() || SHOVEL_MATERIALS.contains(handItem.getType()))) {
                event.setCancelled(true);
                extractSaltFromBoilingCauldron(player, clicked, SHOVEL_MATERIALS.contains(handItem.getType()));
            }
            return;
        }

        if (clicked.getType() == Material.BARREL && player.isSneaking()) {
            if (handItem.getType() == Material.TRIPWIRE_HOOK) {
                event.setCancelled(true);
                handleBarrelSealWithHook(player, clicked);
            } else if (handItem.getType().isAir() && activeBarrels.containsKey(clicked.getLocation())) {
                event.setCancelled(true);
                showFermentationStatus(player, clicked.getLocation());
            }
        }
    }

    private boolean isBoilingCauldron(Block cauldron) {
        if (cauldron.getType() != Material.WATER_CAULDRON) {
            return false;
        }
        Block below = cauldron.getRelative(BlockFace.DOWN);
        Material belowType = below.getType();
        if (belowType == Material.FIRE || belowType == Material.SOUL_FIRE
                || belowType == Material.MAGMA_BLOCK || belowType == Material.LAVA) {
            return true;
        }
        if (belowType == Material.CAMPFIRE || belowType == Material.SOUL_CAMPFIRE) {
            BlockData data = below.getBlockData();
            return data instanceof Lightable lightable && lightable.isLit();
        }
        return false;
    }

    private void extractSaltFromBoilingCauldron(Player player, Block cauldron, boolean usedShovel) {
        BlockData data = cauldron.getBlockData();
        if (!(data instanceof Levelled levelled)) {
            return;
        }
        int currentLevel = levelled.getLevel();
        if (currentLevel > 1) {
            levelled.setLevel(currentLevel - 1);
            cauldron.setBlockData(levelled);
        } else {
            cauldron.setType(Material.CAULDRON);
        }

        int saltCount = usedShovel ? 2 : 1;
        if (NestoriumKeys.isOwner(player)) {
            saltCount += 1;
        }
        ItemStack salt = createItem(ID_MINERAL_SALT, saltCount);
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(salt);
        Location dropLoc = cauldron.getLocation().add(0.5, 1.0, 0.5);
        for (ItemStack leftover : leftovers.values()) {
            cauldron.getWorld().dropItemNaturally(dropLoc, leftover);
        }

        World world = cauldron.getWorld();
        world.playSound(dropLoc, Sound.BLOCK_FIRE_EXTINGUISH, 0.6f, 1.4f);
        world.playSound(dropLoc, Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT, 0.9f, 1.1f);
        world.spawnParticle(Particle.BUBBLE_POP, dropLoc, 16, 0.25, 0.15, 0.25, 0.03);
        world.spawnParticle(Particle.CLOUD, dropLoc, 10, 0.2, 0.2, 0.2, 0.02);

        player.sendActionBar(Component.text(
                "Ви випарували киплячу ропу та зібрали Кристалічну Сіль (×" + saltCount + ")!",
                NamedTextColor.AQUA
        ));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSmokerAndFurnaceSmelt(FurnaceSmeltEvent event) {
        ItemStack result = event.getResult();
        if (result == null || !PERISHABLE_FOODS.contains(result.getType())) {
            return;
        }
        Block block = event.getBlock();
        long now = System.currentTimeMillis();
        if (block.getType() == Material.SMOKER) {
            applySmokedPreservation(result, now);
        } else {
            ensureFreshnessStamp(result, now);
        }
        event.setResult(result);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCampfireCook(BlockCookEvent event) {
        ItemStack result = event.getResult();
        if (result == null || !PERISHABLE_FOODS.contains(result.getType())) {
            return;
        }
        long now = System.currentTimeMillis();
        if (event.getBlock().getType() == Material.SMOKER) {
            applySmokedPreservation(result, now);
        } else {
            ensureFreshnessStamp(result, now);
        }
        event.setResult(result);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFoodPickup(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        ItemStack stack = event.getItem().getItemStack();
        if (PERISHABLE_FOODS.contains(stack.getType())) {
            if (ensureFreshnessStamp(stack, System.currentTimeMillis())) {
                event.getItem().setItemStack(stack);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onContainerOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        Inventory inv = event.getInventory();
        long now = System.currentTimeMillis();
        for (ItemStack item : inv.getContents()) {
            if (item != null && PERISHABLE_FOODS.contains(item.getType())) {
                ensureFreshnessStamp(item, now);
            }
        }

        InventoryHolder holder = inv.getHolder();
        if (holder instanceof Container container) {
            Block block = container.getBlock();
            if (isColdCellar(block)) {
                trackedCellars.add(block.getLocation());
                player.sendActionBar(Component.text(
                        "❄ Холодний льох (+4°C) — провізія зберігається в 8 разів довше",
                        NamedTextColor.AQUA
                ));
                block.getWorld().spawnParticle(
                        Particle.SNOWFLAKE,
                        block.getLocation().add(0.5, 0.85, 0.5),
                        6, 0.25, 0.15, 0.25, 0.01
                );
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBarrelCloseInCellar(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        Inventory inv = event.getInventory();
        if (!(inv.getHolder() instanceof Barrel barrel)) {
            return;
        }
        Block block = barrel.getBlock();
        if (isColdCellar(block)) {
            trackedCellars.add(block.getLocation());
        }
        if (activeBarrels.containsKey(block.getLocation())) {
            return;
        }
        // Automatically start fermentation if closed in a dark cellar with valid ingredients
        boolean darkOrCellar = block.getLightLevel() <= 7 || isColdCellar(block);
        if (!darkOrCellar) {
            return;
        }
        BrewRecipeMatch match = detectBarrelRecipe(inv);
        if (match != null) {
            startBarrelFermentation(player, barrel, match, false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onContainerBreak(BlockBreakEvent event) {
        Location loc = event.getBlock().getLocation();
        trackedCellars.remove(loc);
        activeBarrels.remove(loc);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onItemConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (!item.hasItemMeta()) {
            return;
        }
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();

        String drinkType = pdc.get(keys.drinkType, PersistentDataType.STRING);
        if (drinkType != null) {
            int potency = pdc.getOrDefault(keys.drinkPotency, PersistentDataType.INTEGER, 1);
            applyDrinkEffects(player, drinkType, potency);
            return;
        }

        String customId = pdc.get(keys.itemId, PersistentDataType.STRING);
        if (ID_HARDTACK_BISCUIT.equals(customId)) {
            player.setSaturation(Math.min(20.0f, player.getSaturation() + 6.0f));
            player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 25, 0, true, false, true));
            player.sendActionBar(Component.text("Похідні сухарі добре тамують голод у дорозі.", NamedTextColor.YELLOW));
            return;
        }

        if (isFoodSpoiled(item, System.currentTimeMillis())) {
            player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 20 * 15, 0));
            player.addPotionEffect(new PotionEffect(PotionEffectType.HUNGER, 20 * 25, 1));
            player.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 20 * 8, 0));
            player.playSound(player.getLocation(), Sound.ENTITY_GENERIC_EAT, 1.0f, 0.6f);
            player.sendMessage(Component.text(
                    "⚠ Ця провізія зіпсувалася! Ви отримали харчове отруєння. Зберігайте їжу з сіллю або в холодному льосі.",
                    NamedTextColor.RED
            ));
            return;
        }

        if (ID_SALTED_MEAT.equals(customId)) {
            player.setSaturation(Math.min(20.0f, player.getSaturation() + 8.0f));
            player.setFoodLevel(Math.min(20, player.getFoodLevel() + 3));
            if (pdc.has(keys.masterStamp, PersistentDataType.STRING)) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 12, 0, true, false, true));
            }
            player.sendActionBar(Component.text("Просолена солонина відновлює ваші сили!", NamedTextColor.GOLD));
        } else if (ID_CURED_FISH.equals(customId)) {
            player.setSaturation(Math.min(20.0f, player.getSaturation() + 6.5f));
            player.setFoodLevel(Math.min(20, player.getFoodLevel() + 2));
            player.sendActionBar(Component.text("В'ялена риба з сіллю чудово смакує!", NamedTextColor.AQUA));
        }
    }

    private void applyDrinkEffects(Player player, String drinkType, int potency) {
        int bonusDuration = Math.max(1, potency) * 20 * 45;
        World world = player.getWorld();
        world.playSound(player.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 0.9f);
        world.spawnParticle(Particle.HAPPY_VILLAGER, player.getLocation().add(0, 1.4, 0), 8, 0.3, 0.3, 0.3, 0.02);

        switch (drinkType) {
            case ID_AGED_BARLEY_ALE -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 20 * 120 + bonusDuration, 0));
                player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 90 + bonusDuration, 0));
                player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 20 * 6, 0));
                player.setSaturation(Math.min(20.0f, player.getSaturation() + 4.0f));
                player.sendActionBar(Component.text(
                        "🍺 Витриманий Ячмінний Ель розливає приємне тепло та додає снаги до праці!",
                        NamedTextColor.GOLD
                ));
            }
            case ID_ROYAL_MEAD -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 45 + (bonusDuration / 2), 0));
                player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 20 * 150 + bonusDuration, 0));
                player.setFreezeTicks(0);
                player.setSaturation(Math.min(20.0f, player.getSaturation() + 6.0f));
                player.sendActionBar(Component.text(
                        "🍯 Стародавня Медовуха зігріває кров та відновлює витривалість!",
                        NamedTextColor.YELLOW
                ));
            }
            case ID_CELLAR_BERRY_WINE -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 20 * 110 + bonusDuration, 0));
                player.setFoodLevel(Math.min(20, player.getFoodLevel() + 4));
                player.setSaturation(Math.min(20.0f, player.getSaturation() + 8.0f));
                player.sendActionBar(Component.text(
                        "🍷 Терпке Погребове Вино наповнює м'язи силою!",
                        NamedTextColor.RED
                ));
            }
            case ID_NESTOR_RESERVE -> {
                player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 20 * 90 + bonusDuration, 1));
                player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 20 * 180 + bonusDuration, 0));
                player.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 20 * 180 + bonusDuration, 1));
                player.addPotionEffect(new PotionEffect(PotionEffectType.SATURATION, 20 * 10, 0));
                player.setFreezeTicks(0);
                player.sendActionBar(Component.text(
                        "👑 Особливий Резерв Нестора дарує благородну міць та незламність!",
                        NamedTextColor.LIGHT_PURPLE
                ));
            }
            default -> {
            }
        }
    }

    public boolean isColdCellar(Block containerBlock) {
        if (containerBlock == null) {
            return false;
        }
        Material type = containerBlock.getType();
        if (type != Material.BARREL && type != Material.CHEST && type != Material.TRAPPED_CHEST) {
            return false;
        }
        if (containerBlock.getY() <= 58 && containerBlock.getLightFromSky() <= 4) {
            return true;
        }
        if (containerBlock.getLightFromSky() > 7) {
            return false;
        }
        int coldWallCount = 0;
        int iceBonus = 0;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -1; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    Block nearby = containerBlock.getRelative(dx, dy, dz);
                    Material mat = nearby.getType();
                    if (COLD_CELLAR_WALL_BLOCKS.contains(mat)) {
                        coldWallCount++;
                        if (mat == Material.PACKED_ICE || mat == Material.BLUE_ICE || mat == Material.ICE) {
                            iceBonus += 3;
                        }
                    }
                }
            }
        }
        return (coldWallCount + iceBonus) >= 12;
    }

    public boolean isDeepDeepslateCellar(Block containerBlock) {
        if (!isColdCellar(containerBlock)) {
            return false;
        }
        if (containerBlock.getY() <= 16) {
            return true;
        }
        int deepslateOrIce = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    Material mat = containerBlock.getRelative(dx, dy, dz).getType();
                    if (mat.name().contains("DEEPSLATE") || mat == Material.BLUE_ICE || mat == Material.PACKED_ICE) {
                        deepslateOrIce++;
                    }
                }
            }
        }
        return deepslateOrIce >= 6;
    }

    private void handleBarrelSealWithHook(Player player, Block block) {
        BlockState state = block.getState();
        if (!(state instanceof Barrel barrel)) {
            return;
        }
        Location loc = block.getLocation();
        if (activeBarrels.containsKey(loc)) {
            showFermentationStatus(player, loc);
            return;
        }
        BrewRecipeMatch match = detectBarrelRecipe(barrel.getInventory());
        if (match == null) {
            player.sendActionBar(Component.text(
                    "У бочці немає сусла! Покладіть інгредієнти (пшеницю/мед/ягоди + цукор + пляшки води).",
                    NamedTextColor.RED
            ));
            return;
        }
        startBarrelFermentation(player, barrel, match, true);
    }

    private void startBarrelFermentation(Player player, Barrel barrel, BrewRecipeMatch match, boolean sealedWithHook) {
        Block block = barrel.getBlock();
        Location loc = block.getLocation();
        long now = System.currentTimeMillis();
        boolean ownerSealed = NestoriumKeys.isOwner(player);
        boolean coldCellar = isColdCellar(block);
        boolean deepCellar = isDeepDeepslateCellar(block);
        int potency = 1 + (coldCellar ? 1 : 0) + (sealedWithHook ? 1 : 0) + (ownerSealed ? 1 : 0);

        PersistentDataContainer pdc = barrel.getPersistentDataContainer();
        pdc.set(barrelStartKey, PersistentDataType.LONG, now);
        pdc.set(barrelDrinkKey, PersistentDataType.STRING, match.drinkId());
        pdc.set(barrelPotencyKey, PersistentDataType.INTEGER, potency);
        pdc.set(barrelOwnerSealedKey, PersistentDataType.BYTE, (byte) ((ownerSealed || deepCellar) ? 1 : 0));
        barrel.update();

        long requiredMs = ownerSealed ? OWNER_FERMENTATION_DURATION_MS : FERMENTATION_DURATION_MS;
        activeBarrels.put(loc, new FermentingBarrelState(
                loc,
                match.drinkId(),
                now,
                requiredMs,
                potency,
                ownerSealed || deepCellar
        ));

        World world = block.getWorld();
        Location center = loc.clone().add(0.5, 0.7, 0.5);
        world.playSound(center, Sound.BLOCK_BARREL_CLOSE, 1.0f, 0.8f);
        world.playSound(center, Sound.BLOCK_BREWING_STAND_BREW, 0.8f, 0.9f);
        world.spawnParticle(Particle.BUBBLE_POP, center, 15, 0.3, 0.25, 0.3, 0.02);
        world.spawnParticle(Particle.WAX_ON, center, 10, 0.3, 0.25, 0.3, 0.01);

        String message = ownerSealed
                ? "👑 Майстер Нестор запечатав дубову бочку! Готується Особливий Резерв."
                : "🛢 Дубову бочку запечатано для бродіння (" + match.displayName() + ")!";
        player.sendActionBar(Component.text(message, NamedTextColor.GOLD));
    }

    private void showFermentationStatus(Player player, Location loc) {
        FermentingBarrelState state = activeBarrels.get(loc);
        if (state == null) {
            return;
        }
        long elapsed = System.currentTimeMillis() - state.startedAtMs();
        int percent = (int) Math.min(100L, (elapsed * 100L) / Math.max(1L, state.durationMs()));
        player.sendActionBar(Component.text(
                "🛢 Бочкове бродіння триває: " + percent + "% витримки",
                NamedTextColor.GOLD
        ));
    }

    private BrewRecipeMatch detectBarrelRecipe(Inventory inv) {
        int wheat = 0;
        int sugar = 0;
        int honeyBottles = 0;
        int berries = 0;
        int waterBottles = 0;

        for (ItemStack item : inv.getContents()) {
            if (item == null || item.getType().isAir()) {
                continue;
            }
            Material type = item.getType();
            if (type == Material.WHEAT) {
                wheat += item.getAmount();
            } else if (type == Material.SUGAR && !isCustomItem(item, ID_MINERAL_SALT)) {
                sugar += item.getAmount();
            } else if (type == Material.HONEY_BOTTLE) {
                honeyBottles += item.getAmount();
            } else if (type == Material.SWEET_BERRIES || type == Material.GLOW_BERRIES) {
                berries += item.getAmount();
            } else if (type == Material.POTION && !hasDrinkType(item)) {
                waterBottles += item.getAmount();
            }
        }

        if (honeyBottles >= 2 && wheat >= 2) {
            return new BrewRecipeMatch(ID_ROYAL_MEAD, "Стародавня Медовуха");
        }
        if (berries >= 4 && sugar >= 1 && waterBottles >= 1) {
            return new BrewRecipeMatch(ID_CELLAR_BERRY_WINE, "Терпке Погребове Вино");
        }
        if (wheat >= 3 && sugar >= 1 && waterBottles >= 1) {
            return new BrewRecipeMatch(ID_AGED_BARLEY_ALE, "Витриманий Ячмінний Ель");
        }
        return null;
    }

    private void tickFermentingBarrelsAndCauldrons() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<Location, FermentingBarrelState>> it = activeBarrels.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Location, FermentingBarrelState> entry = it.next();
            Location loc = entry.getKey();
            FermentingBarrelState state = entry.getValue();
            World world = loc.getWorld();
            if (world == null || !world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
                continue;
            }
            Block block = loc.getBlock();
            if (!(block.getState() instanceof Barrel barrel)) {
                it.remove();
                continue;
            }
            Location fxLoc = loc.clone().add(0.5, 0.85, 0.5);
            if (now - state.startedAtMs() < state.durationMs()) {
                world.playSound(fxLoc, Sound.BLOCK_BREWING_STAND_BREW, 0.35f, 0.75f + ThreadLocalRandom.current().nextFloat() * 0.2f);
                world.spawnParticle(Particle.BUBBLE_POP, fxLoc, 8, 0.25, 0.2, 0.25, 0.01);
                continue;
            }
            completeBarrelFermentation(barrel, state);
            it.remove();
        }
    }

    private void completeBarrelFermentation(Barrel barrel, FermentingBarrelState state) {
        Inventory inv = barrel.getInventory();
        BrewRecipeMatch match = detectBarrelRecipe(inv);
        if (match == null) {
            clearBarrelFermentationKeys(barrel);
            return;
        }

        int bottlesProduced = switch (match.drinkId()) {
            case ID_ROYAL_MEAD -> consumeForMead(inv);
            case ID_CELLAR_BERRY_WINE -> consumeForWine(inv);
            case ID_AGED_BARLEY_ALE -> consumeForAle(inv);
            default -> 0;
        };

        if (bottlesProduced > 0) {
            for (int i = 0; i < bottlesProduced; i++) {
                boolean upgradeToReserve = state.reserveEligible() && i == 0;
                String targetId = upgradeToReserve ? ID_NESTOR_RESERVE : match.drinkId();
                ItemStack bottle = createItem(targetId, 1);
                if (bottle != null && bottle.hasItemMeta()) {
                    ItemMeta meta = bottle.getItemMeta();
                    meta.getPersistentDataContainer().set(keys.drinkPotency, PersistentDataType.INTEGER, state.potency());
                    bottle.setItemMeta(meta);
                    inv.addItem(bottle);
                }
            }
            Location fxLoc = barrel.getLocation().add(0.5, 0.9, 0.5);
            World world = barrel.getWorld();
            world.playSound(fxLoc, Sound.ITEM_BOTTLE_FILL, 1.0f, 0.9f);
            world.playSound(fxLoc, Sound.BLOCK_BREWING_STAND_BREW, 0.9f, 1.2f);
            world.spawnParticle(Particle.WAX_OFF, fxLoc, 18, 0.3, 0.3, 0.3, 0.03);
        }

        clearBarrelFermentationKeys(barrel);
    }

    private int consumeForAle(Inventory inv) {
        int batches = Math.min(3, Math.min(countItem(inv, Material.WHEAT, false) / 3,
                Math.min(countItem(inv, Material.SUGAR, true), countWaterBottles(inv))));
        if (batches <= 0) {
            return 0;
        }
        removeItems(inv, Material.WHEAT, batches * 3, false);
        removeItems(inv, Material.SUGAR, batches, true);
        removeWaterBottles(inv, batches);
        return batches;
    }

    private int consumeForMead(Inventory inv) {
        int batches = Math.min(3, Math.min(countItem(inv, Material.HONEY_BOTTLE, false) / 2,
                countItem(inv, Material.WHEAT, false) / 2));
        if (batches <= 0) {
            return 0;
        }
        removeItems(inv, Material.HONEY_BOTTLE, batches * 2, false);
        removeItems(inv, Material.WHEAT, batches * 2, false);
        return batches * 2;
    }

    private int consumeForWine(Inventory inv) {
        int totalBerries = countItem(inv, Material.SWEET_BERRIES, false) + countItem(inv, Material.GLOW_BERRIES, false);
        int batches = Math.min(3, Math.min(totalBerries / 4,
                Math.min(countItem(inv, Material.SUGAR, true), countWaterBottles(inv))));
        if (batches <= 0) {
            return 0;
        }
        int remainingBerries = batches * 4;
        int removedSweet = removeItems(inv, Material.SWEET_BERRIES, remainingBerries, false);
        if (removedSweet < remainingBerries) {
            removeItems(inv, Material.GLOW_BERRIES, remainingBerries - removedSweet, false);
        }
        removeItems(inv, Material.SUGAR, batches, true);
        removeWaterBottles(inv, batches);
        return batches;
    }

    private void clearBarrelFermentationKeys(Barrel barrel) {
        PersistentDataContainer pdc = barrel.getPersistentDataContainer();
        pdc.remove(barrelStartKey);
        pdc.remove(barrelDrinkKey);
        pdc.remove(barrelPotencyKey);
        pdc.remove(barrelOwnerSealedKey);
        barrel.update();
    }

    private void tickColdCellarsAndSpoilage() {
        Iterator<Location> it = trackedCellars.iterator();
        while (it.hasNext()) {
            Location loc = it.next();
            World world = loc.getWorld();
            if (world == null || !world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) {
                continue;
            }
            Block block = loc.getBlock();
            if (!isColdCellar(block) || !(block.getState() instanceof Container container)) {
                it.remove();
                continue;
            }
            Inventory inv = container.getInventory();
            for (ItemStack item : inv.getContents()) {
                if (item == null || !PERISHABLE_FOODS.contains(item.getType())) {
                    continue;
                }
                advanceCellarTimestamp(item, CELLAR_TIME_COMPENSATION_MS);
            }
        }
    }

    private void advanceCellarTimestamp(ItemStack item, long shiftForwardMs) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        int preservedLevel = pdc.getOrDefault(keys.foodPreserved, PersistentDataType.INTEGER, 0);
        if (preservedLevel >= 99) {
            return;
        }
        long now = System.currentTimeMillis();
        long timestamp = pdc.getOrDefault(keys.foodTimestamp, PersistentDataType.LONG, now);
        long adjusted = Math.min(now, timestamp + shiftForwardMs);
        pdc.set(keys.foodTimestamp, PersistentDataType.LONG, adjusted);
        item.setItemMeta(meta);
    }

    private void applySmokedPreservation(ItemStack item, long now) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(keys.foodTimestamp, PersistentDataType.LONG, now);
        pdc.set(keys.foodPreserved, PersistentDataType.INTEGER, 2);
        List<Component> lore = meta.hasLore() && meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.add(line("🔥 Копчене на диму (Термін зберігання ×3)", NamedTextColor.GOLD));
        meta.lore(lore);
        item.setItemMeta(meta);
    }

    private boolean ensureFreshnessStamp(ItemStack item, long now) {
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return false;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (pdc.has(keys.foodTimestamp, PersistentDataType.LONG)) {
            return false;
        }
        pdc.set(keys.foodTimestamp, PersistentDataType.LONG, now);
        if (!pdc.has(keys.foodPreserved, PersistentDataType.INTEGER)) {
            pdc.set(keys.foodPreserved, PersistentDataType.INTEGER, 0);
        }
        item.setItemMeta(meta);
        return true;
    }

    private boolean isFoodSpoiled(ItemStack item, long now) {
        if (!item.hasItemMeta()) {
            return false;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        int preserved = pdc.getOrDefault(keys.foodPreserved, PersistentDataType.INTEGER, 0);
        if (preserved >= 99) {
            return false;
        }
        Long createdAt = pdc.get(keys.foodTimestamp, PersistentDataType.LONG);
        if (createdAt == null) {
            return false;
        }
        int multiplier = switch (preserved) {
            case 2 -> 3;
            case 5 -> 5;
            default -> 1;
        };
        long maxShelfLife = BASE_SHELF_LIFE_MS * multiplier;
        return (now - createdAt) > maxShelfLife;
    }

    private boolean isCustomItem(ItemStack item, String expectedId) {
        if (item == null || !item.hasItemMeta()) {
            return false;
        }
        String id = item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
        return expectedId.equals(id);
    }

    private boolean hasDrinkType(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(keys.drinkType, PersistentDataType.STRING);
    }

    private int countItem(Inventory inv, Material mat, boolean excludeMineralSalt) {
        int total = 0;
        for (ItemStack item : inv.getContents()) {
            if (item == null || item.getType() != mat) {
                continue;
            }
            if (excludeMineralSalt && isCustomItem(item, ID_MINERAL_SALT)) {
                continue;
            }
            total += item.getAmount();
        }
        return total;
    }

    private int countWaterBottles(Inventory inv) {
        int total = 0;
        for (ItemStack item : inv.getContents()) {
            if (item != null && item.getType() == Material.POTION && !hasDrinkType(item)) {
                total += item.getAmount();
            }
        }
        return total;
    }

    private int removeItems(Inventory inv, Material mat, int amountToRemove, boolean excludeMineralSalt) {
        int removed = 0;
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length && removed < amountToRemove; i++) {
            ItemStack item = contents[i];
            if (item == null || item.getType() != mat) {
                continue;
            }
            if (excludeMineralSalt && isCustomItem(item, ID_MINERAL_SALT)) {
                continue;
            }
            int take = Math.min(item.getAmount(), amountToRemove - removed);
            item.setAmount(item.getAmount() - take);
            removed += take;
            if (item.getAmount() <= 0) {
                inv.setItem(i, null);
            }
        }
        return removed;
    }

    private void removeWaterBottles(Inventory inv, int amountToRemove) {
        int removed = 0;
        ItemStack[] contents = inv.getContents();
        for (int i = 0; i < contents.length && removed < amountToRemove; i++) {
            ItemStack item = contents[i];
            if (item != null && item.getType() == Material.POTION && !hasDrinkType(item)) {
                inv.setItem(i, null);
                removed++;
            }
        }
    }

    private static Component line(String text, TextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }

    public int getTrackedColdCellarCount() {
        return trackedCellars.size();
    }

    public int getActiveFermentingBarrelsCount() {
        return activeBarrels.size();
    }

    private record BrewRecipeMatch(String drinkId, String displayName) {
    }

    private record FermentingBarrelState(
            Location location,
            String drinkId,
            long startedAtMs,
            long durationMs,
            int potency,
            boolean reserveEligible
    ) {
    }
}
