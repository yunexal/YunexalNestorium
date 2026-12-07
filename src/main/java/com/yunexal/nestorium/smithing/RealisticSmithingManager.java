package com.yunexal.nestorium.smithing;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Lightable;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Менеджер реалістичного середньовічного ковальства, догляду за клинками
 * та фізики важких латних обладунків для світу YunexalNestorium.
 */
public class RealisticSmithingManager implements Listener, CommandExecutor, TabCompleter {

    public static final String ID_BLACKSMITH_HAMMER = "blacksmith_hammer";
    public static final String ID_SMITHING_TONGS = "smithing_tongs";
    public static final String ID_WHETSTONE = "whetstone";
    public static final String ID_BULAT_BLANK = "bulat_blank";
    public static final String ID_BULAT_SWORD = "damascus_bulat_sword";
    public static final String ID_HEAVY_POMMEL = "heavy_pommel";
    public static final String ID_OILED_BOWSTRING = "oiled_bowstring";

    public static final int AMBIENT_TEMP = 20;
    public static final int MAX_FORGE_TEMP = 850;
    public static final int MIN_ANVIL_FORGE_TEMP = 500;
    public static final int BURN_THRESHOLD_TEMP = 400;
    public static final int QUENCH_MIN_TEMP = 200;
    public static final double COOLING_SECONDS = 90.0;
    public static final double COOLING_RATE_PER_SECOND = (MAX_FORGE_TEMP - AMBIENT_TEMP) / COOLING_SECONDS;

    private static final String LORE_MARKER_PREFIX = "§8[§6Ковальня§8] ";

    private static final Set<Material> HEAVY_ARMOR_MATERIALS = Set.of(
            Material.IRON_HELMET, Material.IRON_CHESTPLATE, Material.IRON_LEGGINGS, Material.IRON_BOOTS,
            Material.CHAINMAIL_HELMET, Material.CHAINMAIL_CHESTPLATE, Material.CHAINMAIL_LEGGINGS, Material.CHAINMAIL_BOOTS,
            Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE, Material.DIAMOND_LEGGINGS, Material.DIAMOND_BOOTS,
            Material.NETHERITE_HELMET, Material.NETHERITE_CHESTPLATE, Material.NETHERITE_LEGGINGS, Material.NETHERITE_BOOTS
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Map<UUID, Long> sinkWarningCooldowns = new HashMap<>();
    private final Map<UUID, Long> anvilStrikeCooldowns = new HashMap<>();

    private BukkitTask thermalAndArmorTask;

    public RealisticSmithingManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
    }

    /**
     * Запускає реєстрацію крафтів ковальського інструменту та фонові задачі.
     */
    public void start() {
        registerRecipes();
        startRepeatingTasks();
    }

    /**
     * Зупиняє фонові задачі та прибирає рецепти під час вимкнення плагіна.
     */
    public void shutdown() {
        if (thermalAndArmorTask != null) {
            thermalAndArmorTask.cancel();
            thermalAndArmorTask = null;
        }
        for (NamespacedKey key : registeredRecipes) {
            Bukkit.removeRecipe(key);
        }
        registeredRecipes.clear();
        sinkWarningCooldowns.clear();
        anvilStrikeCooldowns.clear();
    }

    // =========================================================================
    // КАСТОМНІ КОВАЛЬСЬКІ ІНСТРУМЕНТИ ТА РЕЦЕПТИ
    // =========================================================================

    public List<String> getItemIds() {
        return List.of(
                ID_BLACKSMITH_HAMMER,
                ID_SMITHING_TONGS,
                ID_WHETSTONE,
                ID_BULAT_BLANK,
                ID_BULAT_SWORD,
                ID_HEAVY_POMMEL,
                ID_OILED_BOWSTRING
        );
    }

    /**
     * Створює кастомний ковальський предмет за його ідентифікатором.
     */
    public ItemStack createItem(String id, int amount) {
        if (id == null) {
            return null;
        }
        int safeAmount = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_BLACKSMITH_HAMMER, "hammer" -> createBlacksmithHammer(safeAmount);
            case ID_SMITHING_TONGS, "tongs" -> createSmithingTongs(safeAmount);
            case ID_WHETSTONE, "sharpening_stone" -> createWhetstone(safeAmount);
            case ID_BULAT_BLANK, "damascus_blank" -> createBulatBlank(safeAmount);
            case ID_BULAT_SWORD, "bulat_sword" -> createBulatSword(safeAmount);
            case ID_HEAVY_POMMEL, "pommel" -> createHeavyPommel(safeAmount);
            case ID_OILED_BOWSTRING, "bowstring" -> createOiledBowstring(safeAmount);
            default -> null;
        };
    }

    public ItemStack createBlacksmithHammer(int amount) {
        ItemStack stack = new ItemStack(Material.IRON_AXE, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Ковальський Молот", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("Важкий ручний молот із загартованим обухом", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("для кування розжареної криці на ковадлі.", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.empty());
            lore.add(Component.text("▸ Тримайте розжарений метал (≥500°C) у лівій руці", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ ПКМ молотом по ковадлу (5-6 ударів)", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_BLACKSMITH_HAMMER);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public ItemStack createSmithingTongs(int amount) {
        ItemStack stack = new ItemStack(Material.SHEARS, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Ковальські Кліщі", NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("Довгі залізні кліщі для безпечного утримання", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("розжарених заготовок та клинків (>400°C).", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.empty());
            lore.add(Component.text("▸ Тримайте у лівій або правій руці, щоб", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("  уникнути термічних опіків під час кування.", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_SMITHING_TONGS);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public ItemStack createWhetstone(int amount) {
        ItemStack stack = new ItemStack(Material.FLINT, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Точильний Камінь (Оселок)", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("Дрібнозернистий пісковик із кременем для", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("правки та гостріння затупленого леза в поході.", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.empty());
            lore.add(Component.text("▸ Візьміть у ліву руку, а зброю — у праву (ПКМ)", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ Відновлює гостроту до 100% (115% для криці)", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_WHETSTONE);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void registerRecipes() {
        // 1. Ковальський Молот: 3 IRON_INGOT, 1 IRON_BLOCK, 2 STICK
        NamespacedKey hammerKey = new NamespacedKey(plugin, ID_BLACKSMITH_HAMMER);
        Bukkit.removeRecipe(hammerKey);
        ShapedRecipe hammerRecipe = new ShapedRecipe(hammerKey, createBlacksmithHammer(1));
        hammerRecipe.shape("IBI", " SI", " S ");
        hammerRecipe.setIngredient('I', Material.IRON_INGOT);
        hammerRecipe.setIngredient('B', Material.IRON_BLOCK);
        hammerRecipe.setIngredient('S', Material.STICK);
        Bukkit.addRecipe(hammerRecipe);
        registeredRecipes.add(hammerKey);

        // 2. Ковальські Кліщі: 3 IRON_INGOT, 1 IRON_NUGGET
        NamespacedKey tongsKey = new NamespacedKey(plugin, ID_SMITHING_TONGS);
        Bukkit.removeRecipe(tongsKey);
        ShapedRecipe tongsRecipe = new ShapedRecipe(tongsKey, createSmithingTongs(1));
        tongsRecipe.shape("I I", " N ", " I ");
        tongsRecipe.setIngredient('I', Material.IRON_INGOT);
        tongsRecipe.setIngredient('N', Material.IRON_NUGGET);
        Bukkit.addRecipe(tongsRecipe);
        registeredRecipes.add(tongsKey);

        // 3. Точильний Камінь (Оселок): SMOOTH_STONE, FLINT, SANDSTONE
        NamespacedKey whetstoneKey = new NamespacedKey(plugin, ID_WHETSTONE);
        Bukkit.removeRecipe(whetstoneKey);
        ShapedRecipe whetstoneRecipe = new ShapedRecipe(whetstoneKey, createWhetstone(2));
        whetstoneRecipe.shape(" F ", " S ", " D ");
        whetstoneRecipe.setIngredient('F', Material.FLINT);
        whetstoneRecipe.setIngredient('S', Material.SMOOTH_STONE);
        whetstoneRecipe.setIngredient('D', Material.SANDSTONE);
        Bukkit.addRecipe(whetstoneRecipe);
        registeredRecipes.add(whetstoneKey);

        NamespacedKey bulatBlankKey = new NamespacedKey(plugin, "recipe_bulat_blank");
        ShapedRecipe bulatBlankRecipe = new ShapedRecipe(bulatBlankKey, createBulatBlank(1));
        bulatBlankRecipe.shape(" D ", "DID", " C ");
        bulatBlankRecipe.setIngredient('D', Material.DIAMOND);
        bulatBlankRecipe.setIngredient('I', Material.IRON_BLOCK);
        bulatBlankRecipe.setIngredient('C', Material.CHARCOAL);
        Bukkit.removeRecipe(bulatBlankKey);
        Bukkit.addRecipe(bulatBlankRecipe);
        registeredRecipes.add(bulatBlankKey);

        NamespacedKey heavyPommelKey = new NamespacedKey(plugin, "recipe_heavy_pommel");
        ShapedRecipe heavyPommelRecipe = new ShapedRecipe(heavyPommelKey, createHeavyPommel(1));
        heavyPommelRecipe.shape(" I ", "IBI", " N ");
        heavyPommelRecipe.setIngredient('I', Material.IRON_INGOT);
        heavyPommelRecipe.setIngredient('B', Material.IRON_BLOCK);
        heavyPommelRecipe.setIngredient('N', Material.IRON_NUGGET);
        Bukkit.removeRecipe(heavyPommelKey);
        Bukkit.addRecipe(heavyPommelRecipe);
        registeredRecipes.add(heavyPommelKey);

        NamespacedKey oiledBowstringKey = new NamespacedKey(plugin, "recipe_oiled_bowstring");
        ShapedRecipe oiledBowstringRecipe = new ShapedRecipe(oiledBowstringKey, createOiledBowstring(1));
        oiledBowstringRecipe.shape(" S ", "SHS", " S ");
        oiledBowstringRecipe.setIngredient('S', Material.STRING);
        oiledBowstringRecipe.setIngredient('H', Material.HONEYCOMB);
        Bukkit.removeRecipe(oiledBowstringKey);
        Bukkit.addRecipe(oiledBowstringRecipe);
        registeredRecipes.add(oiledBowstringKey);
    }

    public ItemStack createBulatBlank(int amount) {
        ItemStack item = new ItemStack(Material.IRON_INGOT, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Заготовка Булатного Клинка", NamedTextColor.GOLD)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.setCustomModelData(6201);
            meta.setMaxStackSize(1);
            meta.lore(List.of(
                    Component.text("Сира багатошарова сталь із вуглецевими візерунками", NamedTextColor.GRAY),
                    Component.text("1. Розжарте у печі або горні до 500–850°C", NamedTextColor.YELLOW),
                    Component.text("2. Прокуйте молотом мінімум 5 разів на ковадлі", NamedTextColor.YELLOW),
                    Component.text("3. Загартуйте у казані з водою для отримання Булату", NamedTextColor.AQUA)
            ));
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_BULAT_BLANK);
            item.setItemMeta(meta);
        }
        return item;
    }

    public ItemStack createBulatSword(int amount) {
        ItemStack item = new ItemStack(Material.DIAMOND_SWORD, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Булатний Меч", NamedTextColor.AQUA)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.setCustomModelData(6202);
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(keys.itemId, PersistentDataType.STRING, ID_BULAT_SWORD);
            pdc.set(keys.forgeQuality, PersistentDataType.INTEGER, 3);
            pdc.set(keys.quenched, PersistentDataType.INTEGER, 1);
            pdc.set(keys.bladeSharpness, PersistentDataType.INTEGER, 115);
            pdc.set(keys.weaponUpgrade, PersistentDataType.STRING, "bulat_forged");
            item.setItemMeta(meta);
        }
        refreshSmithingLore(item);
        syncUpgradeLoreLines(item);
        return item;
    }

    public ItemStack createHeavyPommel(int amount) {
        ItemStack item = new ItemStack(Material.IRON_INGOT, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Важке Навершя", NamedTextColor.GRAY)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.setCustomModelData(6203);
            meta.setMaxStackSize(16);
            meta.lore(List.of(
                    Component.text("Масивна кована противага для клинкової зброї", NamedTextColor.GRAY),
                    Component.text("Поєднайте на ковадлі зі зброєю: +1.5 шкоди,", NamedTextColor.YELLOW),
                    Component.text("оглушення ворога та збиття ворожого щита", NamedTextColor.YELLOW)
            ));
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_HEAVY_POMMEL);
            item.setItemMeta(meta);
        }
        return item;
    }

    public ItemStack createOiledBowstring(int amount) {
        ItemStack item = new ItemStack(Material.STRING, Math.max(1, amount));
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Промаслена Тятива", NamedTextColor.GOLD)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.setCustomModelData(6204);
            meta.setMaxStackSize(16);
            meta.lore(List.of(
                    Component.text("Вощена тятива, що не намокає під зливою", NamedTextColor.GRAY),
                    Component.text("Поєднайте на ковадлі з луком або арбалетом:", NamedTextColor.YELLOW),
                    Component.text("+22% швидкості стріли та стабільний натяг у дощ", NamedTextColor.AQUA)
            ));
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_OILED_BOWSTRING);
            item.setItemMeta(meta);
        }
        return item;
    }

    public boolean isCustomItem(ItemStack item, String expectedId) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        String found = item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
        return expectedId.equals(found);
    }

    // =========================================================================
    // ФОНОВІ ЗАДАЧІ: ОХОЛОДЖЕННЯ МЕТАЛУ ТА ТЕРМІЧНІ ОПІКИ БЕЗ КЛІЩІВ
    // =========================================================================

    private void startRepeatingTasks() {
        // Кожні 2 секунди (40 тіків) перевіряємо розжарені предмети в руках гравців
        this.thermalAndArmorTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (!player.isOnline() || player.isDead()) {
                    continue;
                }
                processPlayerThermalState(player);
                if (isPlayerSinkingInHeavyArmor(player)) {
                    applyHeavyArmorSinking(player);
                }
            }
        }, 40L, 40L);
    }

    private void processPlayerThermalState(Player player) {
        PlayerInventory inv = player.getInventory();
        ItemStack mainHand = inv.getItemInMainHand();
        ItemStack offHand = inv.getItemInOffHand();

        int mainTemp = updateAndGetTemperature(mainHand);
        int offTemp = updateAndGetTemperature(offHand);
        int maxHeldTemp = Math.max(mainTemp, offTemp);

        // Також оновлюємо температуру предметів на панелі швидкого доступу, щоб лор остигав коректно
        for (int slot = 0; slot < 9; slot++) {
            ItemStack item = inv.getItem(slot);
            if (item != null && !item.equals(mainHand)) {
                updateAndGetTemperature(item);
            }
        }

        if (maxHeldTemp <= AMBIENT_TEMP) {
            return;
        }

        boolean hasTongs = isCustomItem(offHand, ID_SMITHING_TONGS) || isCustomItem(mainHand, ID_SMITHING_TONGS);
        ItemStack chest = inv.getChestplate();
        boolean hasLeatherProtection = chest != null && chest.getType() == Material.LEATHER_CHESTPLATE;

        if (maxHeldTemp > BURN_THRESHOLD_TEMP && !hasTongs && !hasLeatherProtection
                && player.getGameMode() != GameMode.CREATIVE && player.getGameMode() != GameMode.SPECTATOR) {
            player.damage(1.5);
            player.setFireTicks(Math.max(player.getFireTicks(), 25));
            player.getWorld().playSound(player.getLocation(), Sound.BLOCK_FIRE_EXTINGUISH, 0.8f, 1.5f);
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_GENERIC_BURN, 0.9f, 1.1f);
            player.getWorld().spawnParticle(Particle.SMOKE, player.getLocation().add(0, 1.1, 0), 8, 0.25, 0.2, 0.25, 0.01);
            player.sendActionBar(Component.text("🔥 ОПІК РУК (" + maxHeldTemp + "°C)! Візьміть Ковальські Кліщі у другу руку або одягніть шкіряну куртку!", NamedTextColor.RED)
                    .decoration(TextDecoration.BOLD, true));
        } else if (maxHeldTemp >= MIN_ANVIL_FORGE_TEMP) {
            player.sendActionBar(Component.text("🔥 Розжарена сталь: " + maxHeldTemp + "°C ", NamedTextColor.GOLD)
                    .append(Component.text("[Готова до кування на ковадлі]", NamedTextColor.YELLOW)));
        } else if (maxHeldTemp >= QUENCH_MIN_TEMP) {
            player.sendActionBar(Component.text("♨ Гаряча сталь: " + maxHeldTemp + "°C ", NamedTextColor.YELLOW)
                    .append(Component.text("[Охолоджується — можна загартувати у воді]", NamedTextColor.AQUA)));
        }
    }

    /**
     * Обчислює поточну температуру предмета з урахуванням природного охолодження (~90 сек з 850°C до 20°C).
     */
    public int getEffectiveTemperature(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return AMBIENT_TEMP;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        Integer storedTemp = pdc.get(keys.metalTemp, PersistentDataType.INTEGER);
        Long heatedAt = pdc.get(keys.metalHeatedAt, PersistentDataType.LONG);
        if (storedTemp == null || storedTemp <= AMBIENT_TEMP || heatedAt == null) {
            return AMBIENT_TEMP;
        }
        double elapsedSec = Math.max(0L, System.currentTimeMillis() - heatedAt) / 1000.0;
        int current = (int) Math.round(storedTemp - (elapsedSec * COOLING_RATE_PER_SECOND));
        return Math.max(AMBIENT_TEMP, current);
    }

    private int updateAndGetTemperature(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return AMBIENT_TEMP;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        if (!pdc.has(keys.metalTemp, PersistentDataType.INTEGER)) {
            return AMBIENT_TEMP;
        }
        int effective = getEffectiveTemperature(item);
        if (effective <= AMBIENT_TEMP) {
            ItemMeta meta = item.getItemMeta();
            meta.getPersistentDataContainer().remove(keys.metalTemp);
            meta.getPersistentDataContainer().remove(keys.metalHeatedAt);
            item.setItemMeta(meta);
            refreshSmithingLore(item);
            return AMBIENT_TEMP;
        }
        refreshSmithingLore(item);
        return effective;
    }

    private void setMetalTemperature(ItemStack item, int temperature) {
        if (item == null || item.getType().isAir()) {
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (temperature <= AMBIENT_TEMP) {
            pdc.remove(keys.metalTemp);
            pdc.remove(keys.metalHeatedAt);
        } else {
            pdc.set(keys.metalTemp, PersistentDataType.INTEGER, temperature);
            pdc.set(keys.metalHeatedAt, PersistentDataType.LONG, System.currentTimeMillis());
        }
        item.setItemMeta(meta);
        refreshSmithingLore(item);
        syncUpgradeLoreLines(item);
    }

    // =========================================================================
    // ВЗАЄМОДІЯ: НАГРІВАННЯ, КУВАННЯ НА КОВАДЛІ, ЗАГАРТУВАННЯ ТА ГОСТРІННЯ
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        ItemStack mainHand = player.getInventory().getItemInMainHand();
        ItemStack offHand = player.getInventory().getItemInOffHand();

        // 1. Використання Точильного Каменю (Оселка) у руках (ПКМ у повітрі або по блоку)
        if (event.getHand() == EquipmentSlot.HAND
                && (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)) {
            if (isCustomItem(offHand, ID_WHETSTONE) && isWeaponOrBlade(mainHand)) {
                event.setCancelled(true);
                handleSharpening(player, mainHand, offHand, player.getLocation().add(0, 1.1, 0));
                return;
            }
            if (isCustomItem(mainHand, ID_WHETSTONE) && isWeaponOrBlade(offHand)) {
                event.setCancelled(true);
                handleSharpening(player, offHand, mainHand, player.getLocation().add(0, 1.1, 0));
                return;
            }
        }

        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        Material blockType = block.getType();

        // 2. Нагрівання металу в горні, печі, вогнищі або казані з лавою
        if (isValidHeatSource(block)) {
            ItemStack targetToHeat = null;
            if (isForgeableMetalItem(mainHand)) {
                targetToHeat = mainHand;
            } else if (isCustomItem(mainHand, ID_SMITHING_TONGS) && isForgeableMetalItem(offHand)) {
                targetToHeat = offHand;
            }

            if (targetToHeat != null) {
                event.setCancelled(true);
                heatMetalItem(player, targetToHeat, block);
                return;
            }
        }

        // 3. Кування на ковадлі: розжарений предмет у лівій руці + Ковальський Молот у правій руці
        if (blockType == Material.ANVIL || blockType == Material.CHIPPED_ANVIL || blockType == Material.DAMAGED_ANVIL) {
            if (isCustomItem(mainHand, ID_BLACKSMITH_HAMMER)) {
                event.setCancelled(true);
                handleAnvilHammering(player, offHand, mainHand, block);
                return;
            }
        }

        // 4. Загартування у казані з водою (WATER_CAULDRON)
        if (blockType == Material.WATER_CAULDRON) {
            ItemStack hotTarget = null;
            if (getEffectiveTemperature(mainHand) >= QUENCH_MIN_TEMP) {
                hotTarget = mainHand;
            } else if (getEffectiveTemperature(offHand) >= QUENCH_MIN_TEMP) {
                hotTarget = offHand;
            }

            if (hotTarget != null) {
                event.setCancelled(true);
                handleWaterQuenching(player, hotTarget, block);
                return;
            }
        }

        // 5. Гостріння зброї на точилі (GRINDSTONE)
        if (blockType == Material.GRINDSTONE) {
            if (isWeaponOrBlade(mainHand)) {
                event.setCancelled(true);
                handleSharpening(player, mainHand, null, block.getLocation().add(0.5, 0.8, 0.5));
            } else if (isWeaponOrBlade(offHand)) {
                event.setCancelled(true);
                handleSharpening(player, offHand, null, block.getLocation().add(0.5, 0.8, 0.5));
            }
        }
    }

    private boolean isValidHeatSource(Block block) {
        Material type = block.getType();
        if (type == Material.LAVA_CAULDRON) {
            return true;
        }
        if (type == Material.BLAST_FURNACE || type == Material.FURNACE
                || type == Material.CAMPFIRE || type == Material.SOUL_CAMPFIRE) {
            BlockData data = block.getBlockData();
            if (data instanceof Lightable lightable) {
                return lightable.isLit();
            }
        }
        return false;
    }

    private void heatMetalItem(Player player, ItemStack item, Block heatBlock) {
        setMetalTemperature(item, MAX_FORGE_TEMP);

        Location effectLoc = heatBlock.getLocation().add(0.5, 0.8, 0.5);
        World world = heatBlock.getWorld();
        world.playSound(effectLoc, Sound.ITEM_FIRECHARGE_USE, 1.0f, 0.9f);
        world.playSound(effectLoc, Sound.BLOCK_BLASTFURNACE_FIRE_CRACKLE, 1.2f, 0.8f);
        world.spawnParticle(Particle.FLAME, effectLoc, 22, 0.25, 0.25, 0.25, 0.03);
        world.spawnParticle(Particle.LAVA, effectLoc, 8, 0.2, 0.2, 0.2, 0.01);

        player.sendActionBar(Component.text("🔥 Сталь розжарено до " + MAX_FORGE_TEMP + "°C! Перекладіть у ліву руку та куйте молотом на ковадлі!", NamedTextColor.GOLD)
                .decoration(TextDecoration.BOLD, true));
    }

    private void handleAnvilHammering(Player player, ItemStack offHandItem, ItemStack hammer, Block anvilBlock) {
        long now = System.currentTimeMillis();
        long lastStrike = anvilStrikeCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - lastStrike < 350L) {
            return;
        }
        anvilStrikeCooldowns.put(player.getUniqueId(), now);

        if (offHandItem == null || offHandItem.getType().isAir() || !isForgeableMetalItem(offHandItem)) {
            player.sendActionBar(Component.text("⚒ Візьміть залізну, діамантову або незеритову зброю/обладунок у ліву руку (F)!", NamedTextColor.RED));
            return;
        }

        int currentTemp = getEffectiveTemperature(offHandItem);
        if (currentTemp < MIN_ANVIL_FORGE_TEMP) {
            anvilBlock.getWorld().playSound(anvilBlock.getLocation(), Sound.BLOCK_ANVIL_PLACE, 0.7f, 1.7f);
            player.sendActionBar(Component.text("❄ Метал занадто холодний (" + currentTemp + "°C < 500°C)! Розігрійте його в горні, печі або на вогнищі!", NamedTextColor.AQUA));
            return;
        }

        ItemMeta meta = offHandItem.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        int hits = pdc.getOrDefault(keys.forgeHits, PersistentDataType.INTEGER, 0);
        int nextHits = Math.min(6, hits + 1);
        pdc.set(keys.forgeHits, PersistentDataType.INTEGER, nextHits);
        // Повторне кування знімає попереднє загартування до занурення у воду
        pdc.set(keys.quenched, PersistentDataType.INTEGER, 0);

        int currentQuality = pdc.getOrDefault(keys.forgeQuality, PersistentDataType.INTEGER, 0);
        int newTemp = Math.max(AMBIENT_TEMP, currentTemp - 42);

        Location sparkLoc = anvilBlock.getLocation().add(0.5, 1.05, 0.5);
        World world = anvilBlock.getWorld();
        float pitch = 0.85f + (nextHits * 0.08f);
        world.playSound(sparkLoc, Sound.BLOCK_ANVIL_USE, 1.0f, pitch);
        world.playSound(sparkLoc, Sound.BLOCK_ANVIL_LAND, 0.55f, pitch + 0.25f);
        world.spawnParticle(Particle.LAVA, sparkLoc, 14, 0.25, 0.15, 0.25, 0.02);
        world.spawnParticle(Particle.CRIT, sparkLoc, 24, 0.3, 0.2, 0.3, 0.15);
        world.spawnParticle(Particle.ELECTRIC_SPARK, sparkLoc, 16, 0.25, 0.2, 0.25, 0.08);

        if (nextHits >= 5) {
            int assignedQuality;
            if (NestoriumKeys.isOwner(player)) {
                assignedQuality = 3; // Королівська Сталь для Майстра Нестора
            } else if (nextHits == 6 && currentTemp >= 620) {
                assignedQuality = ThreadLocalRandom.current().nextDouble() < 0.65 ? 3 : 2;
            } else if (nextHits == 6 || currentTemp >= 600) {
                assignedQuality = 2;
            } else {
                assignedQuality = 1;
            }
            int finalQuality = Math.max(currentQuality, assignedQuality);
            pdc.set(keys.forgeQuality, PersistentDataType.INTEGER, finalQuality);

            if (isWeaponOrBlade(offHandItem)) {
                int sharp = pdc.getOrDefault(keys.bladeSharpness, PersistentDataType.INTEGER, 100);
                pdc.set(keys.bladeSharpness, PersistentDataType.INTEGER, Math.max(100, sharp));
            }

            if (NestoriumKeys.isOwner(player)) {
                pdc.set(keys.masterStamp, PersistentDataType.STRING, NestoriumKeys.OWNER_NAME);
            }

            offHandItem.setItemMeta(meta);
            setMetalTemperature(offHandItem, newTemp);

            String qualityTitle = getQualityDisplayName(finalQuality);
            player.sendMessage(Component.text("⚒ [Ковальня] ", NamedTextColor.GOLD)
                    .append(Component.text("Кування завершено (Удар " + nextHits + "/6)! Якість: ", NamedTextColor.YELLOW))
                    .append(Component.text(qualityTitle, NamedTextColor.GREEN).decoration(TextDecoration.BOLD, true))
                    .append(Component.text(". Негайно загартуйте виріб у казані з водою!", NamedTextColor.AQUA)));
            if (NestoriumKeys.isOwner(player)) {
                player.sendMessage(Component.text("👑 На клинок викарбувано ", NamedTextColor.GOLD)
                        .append(Component.text("«Іменне Клеймо Майстра Нестора»", NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, true))
                        .append(Component.text("!", NamedTextColor.GOLD)));
            }
        } else {
            offHandItem.setItemMeta(meta);
            setMetalTemperature(offHandItem, newTemp);
        }

        String progressBar = buildProgressBar(nextHits, 6);
        player.sendActionBar(Component.text("⚒ Кування: " + progressBar + " Удар " + nextHits + "/6 ", NamedTextColor.GOLD)
                .append(Component.text("(" + newTemp + "°C)", NamedTextColor.RED)));
    }

    private void handleWaterQuenching(Player player, ItemStack hotItem, Block cauldronBlock) {
        int tempBefore = getEffectiveTemperature(hotItem);
        ItemMeta meta = hotItem.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        int quality = pdc.getOrDefault(keys.forgeQuality, PersistentDataType.INTEGER, 0);
        int hits = pdc.getOrDefault(keys.forgeHits, PersistentDataType.INTEGER, 0);

        String currentItemId = pdc.get(keys.itemId, PersistentDataType.STRING);
        if (ID_BULAT_BLANK.equals(currentItemId)) {
            if (hits >= 5) {
                ItemStack swordTemplate = createBulatSword(1);
                hotItem.setType(Material.DIAMOND_SWORD);
                hotItem.setAmount(1);
                ItemMeta swordMeta = swordTemplate.getItemMeta();
                if (swordMeta != null) {
                    PersistentDataContainer swordPdc = swordMeta.getPersistentDataContainer();
                    swordPdc.set(keys.forgeHits, PersistentDataType.INTEGER, hits);
                    swordPdc.set(keys.forgeQuality, PersistentDataType.INTEGER, Math.max(3, quality));
                    if (pdc.has(keys.masterStamp, PersistentDataType.STRING)) {
                        String stamp = pdc.get(keys.masterStamp, PersistentDataType.STRING);
                        if (stamp != null) {
                            swordPdc.set(keys.masterStamp, PersistentDataType.STRING, stamp);
                        }
                    }
                    hotItem.setItemMeta(swordMeta);
                }
                setMetalTemperature(hotItem, AMBIENT_TEMP);
                syncUpgradeLoreLines(hotItem);
                return;
            }
            pdc.set(keys.quenched, PersistentDataType.INTEGER, 0);
            hotItem.setItemMeta(meta);
            setMetalTemperature(hotItem, AMBIENT_TEMP);
            return;
        }
        if (quality > 0 || hits > 0) {
            pdc.set(keys.quenched, PersistentDataType.INTEGER, 1);
            if (quality == 0) {
                pdc.set(keys.forgeQuality, PersistentDataType.INTEGER, 1);
            }
        }
        hotItem.setItemMeta(meta);
        setMetalTemperature(hotItem, AMBIENT_TEMP);
        syncUpgradeLoreLines(hotItem);

        Location steamLoc = cauldronBlock.getLocation().add(0.5, 1.0, 0.5);
        World world = cauldronBlock.getWorld();
        world.playSound(steamLoc, Sound.BLOCK_FIRE_EXTINGUISH, 1.4f, 0.8f);
        world.playSound(steamLoc, Sound.BLOCK_LAVA_EXTINGUISH, 1.1f, 1.1f);
        world.spawnParticle(Particle.CLOUD, steamLoc, 45, 0.35, 0.45, 0.35, 0.05);
        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, steamLoc, 20, 0.3, 0.4, 0.3, 0.02);

        // Зменшуємо рівень води в казані на 1
        BlockData data = cauldronBlock.getBlockData();
        if (data instanceof Levelled levelled) {
            int nextLevel = levelled.getLevel() - 1;
            if (nextLevel <= 0) {
                cauldronBlock.setType(Material.CAULDRON);
            } else {
                levelled.setLevel(nextLevel);
                cauldronBlock.setBlockData(levelled);
            }
        }

        if (quality > 0 || hits > 0) {
            player.sendMessage(Component.text("💧 [Ковальня] ", NamedTextColor.AQUA)
                    .append(Component.text("Загартування у воді завершено (з " + tempBefore + "°C до 20°C)! ", NamedTextColor.WHITE))
                    .append(Component.text("«Загартована криця» (-45% втрати міцності)!", NamedTextColor.GREEN).decoration(TextDecoration.BOLD, true)));
            player.sendActionBar(Component.text("💧 Загартована криця! Бонуси кування закріплено, знос зменшено на 45%!", NamedTextColor.AQUA)
                    .decoration(TextDecoration.BOLD, true));
        } else {
            player.sendActionBar(Component.text("💧 Розжарений метал безпечно охолоджено у воді до 20°C.", NamedTextColor.AQUA));
        }
    }

    private void handleSharpening(Player player, ItemStack weapon, ItemStack whetstoneStack, Location sparkLoc) {
        if (!isWeaponOrBlade(weapon)) {
            return;
        }
        if (getEffectiveTemperature(weapon) >= 250) {
            player.sendActionBar(Component.text("⚠ Спочатку охолодіть та загартуйте розжарений клинок у воді перед гострінням!", NamedTextColor.RED));
            return;
        }

        ItemMeta meta = weapon.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        boolean isQuenched = pdc.getOrDefault(keys.quenched, PersistentDataType.INTEGER, 0) == 1;
        boolean hasMasterStamp = pdc.has(keys.masterStamp, PersistentDataType.STRING);
        int targetSharpness = (isQuenched || hasMasterStamp) ? 115 : 100;
        int currentSharpness = getBladeSharpness(weapon);

        pdc.set(keys.bladeSharpness, PersistentDataType.INTEGER, targetSharpness);
        pdc.set(keys.honedHits, PersistentDataType.INTEGER, 40);
        weapon.setItemMeta(meta);
        refreshSmithingLore(weapon);
        syncUpgradeLoreLines(weapon);

        World world = sparkLoc.getWorld();
        if (world != null) {
            world.playSound(sparkLoc, Sound.BLOCK_GRINDSTONE_USE, 1.0f, 1.25f);
            world.spawnParticle(Particle.CRIT, sparkLoc, 22, 0.25, 0.2, 0.25, 0.12);
            world.spawnParticle(Particle.ELECTRIC_SPARK, sparkLoc, 14, 0.2, 0.2, 0.2, 0.06);
        }

        // Якщо використовувався Оселок і лезо було сильно затуплене (<50%), є малий шанс сточити камінь
        if (whetstoneStack != null && currentSharpness < 50 && ThreadLocalRandom.current().nextDouble() < 0.25) {
            whetstoneStack.setAmount(whetstoneStack.getAmount() - 1);
        }

        String edgeDesc = targetSharpness > 100 ? "Бритвена гострота криці (115%)" : "Бездоганне лезо (100%)";
        player.sendActionBar(Component.text("✨ Клинок нагострено: " + edgeDesc + " (+15% до шкоди)!", NamedTextColor.GREEN)
                .decoration(TextDecoration.BOLD, true));
    }

    // =========================================================================
    // БОЙОВА МЕХАНІКА: ГОСТРОТА ЛЕЗА, ЯКІСТЬ КУВАННЯ, КЛЕЙМО ТА РИКОШЕТ СТРІЛ
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        // 1. Захист важких лат від стріл (-35% шкоди зі звуком рикошету)
        if (event.getEntity() instanceof Player victim && event.getDamager() instanceof AbstractArrow) {
            int heavyPieces = calculateHeavyArmorPieces(victim);
            if (heavyPieces >= 4) {
                event.setDamage(event.getDamage() * 0.65);
                victim.getWorld().playSound(victim.getLocation(), Sound.ITEM_SHIELD_BLOCK, 0.9f, 1.65f);
                victim.getWorld().playSound(victim.getLocation(), Sound.BLOCK_ANVIL_PLACE, 0.5f, 1.9f);
                victim.getWorld().spawnParticle(Particle.CRIT, victim.getLocation().add(0, 1.1, 0), 12, 0.3, 0.3, 0.3, 0.1);
                victim.sendActionBar(Component.text("🛡 Стріла зрикошетила від повних важких лат (-35% шкоди)!", NamedTextColor.AQUA));
            } else if (heavyPieces == 3) {
                event.setDamage(event.getDamage() * 0.80);
                victim.getWorld().playSound(victim.getLocation(), Sound.BLOCK_ANVIL_PLACE, 0.4f, 1.85f);
            }
        }

        // 2. Атака зброєю гравця: температура, якість кування, гострота та клеймо Нестора
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        ItemStack weapon = attacker.getInventory().getItemInMainHand();
        if (weapon.getType().isAir() || !isWeaponOrBlade(weapon)) {
            return;
        }

        ItemMeta meta = weapon.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        int temp = getEffectiveTemperature(weapon);
        int quality = pdc.getOrDefault(keys.forgeQuality, PersistentDataType.INTEGER, 0);
        int quenched = pdc.getOrDefault(keys.quenched, PersistentDataType.INTEGER, 0);
        boolean hasMasterStamp = pdc.has(keys.masterStamp, PersistentDataType.STRING);
        int sharpness = getBladeSharpness(weapon);

        double damageMultiplier = 1.0;

        // Якщо гравець б'є розжареним незагартованим клинком — м'яка криця гнеться і втрачає якість!
        if (temp >= 250 && quenched == 0) {
            int degradedQuality = Math.max(0, quality - 1);
            pdc.set(keys.forgeQuality, PersistentDataType.INTEGER, degradedQuality);
            pdc.set(keys.forgeHits, PersistentDataType.INTEGER, 0);
            int bentSharpness = Math.max(10, sharpness - 25);
            pdc.set(keys.bladeSharpness, PersistentDataType.INTEGER, bentSharpness);
            weapon.setItemMeta(meta);
            refreshSmithingLore(weapon);

            damageMultiplier *= 0.72;
            attacker.getWorld().playSound(attacker.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.9f, 0.6f);
            attacker.sendMessage(Component.text("⚠ [Ковальня] ", NamedTextColor.RED)
                    .append(Component.text("М'який розжарений клинок (" + temp + "°C) зігнувся від удару без загартування у воді! Якість кування втрачено.", NamedTextColor.YELLOW)));
        } else {
            // Бонус від якості кування (+10% / +18% / +25%)
            damageMultiplier += getQualityBonusMultiplier(quality);
        }

        // Модифікатор гостроти клинка (>85% -> +15%, <30% -> -25%)
        if (sharpness > 85) {
            damageMultiplier *= 1.15;
        } else if (sharpness < 30) {
            damageMultiplier *= 0.75;
            attacker.getWorld().playSound(attacker.getLocation(), Sound.BLOCK_NETHERITE_BLOCK_HIT, 0.9f, 0.55f);
            attacker.sendActionBar(Component.text("⚠ Лезо затупилося (" + sharpness + "%)! Шкода зменшена на 25% — нагостріть на точилі або оселком!", NamedTextColor.RED));
        }

        // Бонус Іменного Клейма Майстра Нестора: пробиття броні та незламна кромка
        if (hasMasterStamp) {
            damageMultiplier *= 1.12;
        }

        event.setDamage(event.getDamage() * damageMultiplier);

        if (event.getDamager() instanceof Player upgradeAttacker) {
            ItemStack mainWeapon = upgradeAttacker.getInventory().getItemInMainHand();
            ItemMeta weaponMeta = mainWeapon.hasItemMeta() ? mainWeapon.getItemMeta() : null;
            if (weaponMeta != null) {
                PersistentDataContainer weaponPdc = weaponMeta.getPersistentDataContainer();
                String weaponUpgrade = weaponPdc.get(keys.weaponUpgrade, PersistentDataType.STRING);
                String customId = weaponPdc.get(keys.itemId, PersistentDataType.STRING);
                int honedLeft = weaponPdc.getOrDefault(keys.honedHits, PersistentDataType.INTEGER, 0);
                double flatBonus = 0.0;
                boolean metaChanged = false;

                if (honedLeft > 0) {
                    flatBonus += 1.5;
                    int nextHoned = honedLeft - 1;
                    if (nextHoned > 0) {
                        weaponPdc.set(keys.honedHits, PersistentDataType.INTEGER, nextHoned);
                    } else {
                        weaponPdc.remove(keys.honedHits);
                        upgradeAttacker.sendActionBar(Component.text("Брускова гострота стерлась — заточіть клинок знову!", NamedTextColor.GRAY));
                    }
                    metaChanged = true;
                }
                if (ID_HEAVY_POMMEL.equals(weaponUpgrade)) {
                    flatBonus += 1.5;
                    if (event.getEntity() instanceof org.bukkit.entity.LivingEntity victim) {
                        victim.addPotionEffect(new org.bukkit.potion.PotionEffect(
                                org.bukkit.potion.PotionEffectType.SLOWNESS, 30, 1, false, false, true));
                        if (victim instanceof Player victimPlayer && victimPlayer.isBlocking()) {
                            victimPlayer.setCooldown(Material.SHIELD, 60);
                            victim.getWorld().playSound(victim.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.0f, 0.85f);
                        }
                    }
                }
                if (ID_BULAT_SWORD.equals(customId)) {
                    flatBonus += 2.0;
                }
                if (flatBonus > 0.0) {
                    event.setDamage(event.getDamage() + flatBonus);
                }
                if (metaChanged) {
                    mainWeapon.setItemMeta(weaponMeta);
                    syncUpgradeLoreLines(mainWeapon);
                }
            }
        }

        // Поступове затуплення клинка від ударів
        int dullLoss = 0;
        if (hasMasterStamp) {
            // Іменне клеймо тримає стабільність леза не нижче 92%
            if (sharpness > 92 && ThreadLocalRandom.current().nextInt(5) == 0) {
                dullLoss = 1;
            }
        } else if (quenched == 1) {
            // Загартована криця тупиться у 3 рази повільніше
            if (ThreadLocalRandom.current().nextInt(3) == 0) {
                dullLoss = 1;
            }
        } else {
            dullLoss = ThreadLocalRandom.current().nextBoolean() ? 1 : 2;
        }

        if (dullLoss > 0) {
            int nextSharpness = Math.max(0, sharpness - dullLoss);
            ItemMeta updatedMeta = weapon.getItemMeta();
            if (updatedMeta != null) {
                updatedMeta.getPersistentDataContainer().set(keys.bladeSharpness, PersistentDataType.INTEGER, nextSharpness);
                weapon.setItemMeta(updatedMeta);
                if (nextSharpness % 5 == 0 || nextSharpness == 85 || nextSharpness == 29) {
                    refreshSmithingLore(weapon);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerItemDamage(PlayerItemDamageEvent event) {
        ItemStack item = event.getItem();
        if (item.getType().isAir() || !item.hasItemMeta()) {
            return;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        int quality = pdc.getOrDefault(keys.forgeQuality, PersistentDataType.INTEGER, 0);
        int quenched = pdc.getOrDefault(keys.quenched, PersistentDataType.INTEGER, 0);
        boolean hasMasterStamp = pdc.has(keys.masterStamp, PersistentDataType.STRING);

        double durabilitySaveChance = getQualityBonusMultiplier(quality);
        if (quenched == 1) {
            durabilitySaveChance += 0.45; // Загартована криця зменшує втрату міцності на 45%
        }
        if (hasMasterStamp) {
            durabilitySaveChance += 0.25; // Додаткова стабільність від клейма Нестора
        }

        if (durabilitySaveChance > 0.0 && ThreadLocalRandom.current().nextDouble() < Math.min(0.90, durabilitySaveChance)) {
            event.setCancelled(true);
        }
    }

    // =========================================================================
    // ФІЗИКА ВАЖКИХ ЛАТНИХ ОБЛАДУНКІВ У ГЛИБОКІЙ ВОДІ
    // =========================================================================

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (isPlayerSinkingInHeavyArmor(player)) {
            applyHeavyArmorSinking(player);
        }
    }

    public int calculateHeavyArmorPieces(Player player) {
        if (player == null) {
            return 0;
        }
        int count = 0;
        for (ItemStack armor : player.getInventory().getArmorContents()) {
            if (isHeavyArmorPiece(armor)) {
                count++;
            }
        }
        return count;
    }

    public double calculateArmorWeightKg(Player player) {
        if (player == null) {
            return 0.0;
        }
        double weight = 0.0;
        for (ItemStack armor : player.getInventory().getArmorContents()) {
            if (armor == null || armor.getType().isAir()) {
                continue;
            }
            String name = armor.getType().name();
            double materialFactor = 1.0;
            if (name.startsWith("NETHERITE_")) {
                materialFactor = 1.35;
            } else if (name.startsWith("IRON_")) {
                materialFactor = 1.15;
            } else if (name.startsWith("DIAMOND_")) {
                materialFactor = 1.05;
            } else if (name.startsWith("CHAINMAIL_")) {
                materialFactor = 0.85;
            } else {
                continue;
            }

            if (name.endsWith("_CHESTPLATE")) {
                weight += 14.0 * materialFactor;
            } else if (name.endsWith("_LEGGINGS")) {
                weight += 9.5 * materialFactor;
            } else if (name.endsWith("_HELMET")) {
                weight += 4.5 * materialFactor;
            } else if (name.endsWith("_BOOTS")) {
                weight += 4.0 * materialFactor;
            }
        }
        return Math.round(weight * 10.0) / 10.0;
    }

    public boolean isHeavyArmorPiece(ItemStack item) {
        return item != null && HEAVY_ARMOR_MATERIALS.contains(item.getType());
    }

    private boolean isPlayerSinkingInHeavyArmor(Player player) {
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR || player.isFlying()) {
            return false;
        }
        if (player.isInsideVehicle() || isHoldingBoat(player)) {
            return false;
        }
        if (calculateHeavyArmorPieces(player) < 3) {
            return false;
        }
        Location loc = player.getLocation();
        Block feetBlock = loc.getBlock();
        Block chestBlock = loc.clone().add(0, 1.0, 0).getBlock();
        Block eyeBlock = player.getEyeLocation().getBlock();
        return isWaterBlock(feetBlock) && (isWaterBlock(chestBlock) || isWaterBlock(eyeBlock));
    }

    private void applyHeavyArmorSinking(Player player) {
        Vector vel = player.getVelocity();
        if (vel.getY() > -0.09) {
            vel.setY(-0.09);
            player.setVelocity(vel);
        }
        long now = System.currentTimeMillis();
        long lastWarn = sinkWarningCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - lastWarn >= 2500L) {
            sinkWarningCooldowns.put(player.getUniqueId(), now);
            double kg = calculateArmorWeightKg(player);
            player.getWorld().spawnParticle(Particle.BUBBLE, player.getLocation().add(0, 1.0, 0), 8, 0.25, 0.25, 0.25, 0.02);
            player.sendActionBar(Component.text("⚓ Важкі лати (" + kg + " кг) тягнуть вас на дно! Шукайте міст, брід або зніміть кірасу!", NamedTextColor.RED));
        }
    }

    private boolean isWaterBlock(Block block) {
        if (block == null) {
            return false;
        }
        Material type = block.getType();
        return type == Material.WATER || type == Material.BUBBLE_COLUMN;
    }

    private boolean isHoldingBoat(Player player) {
        Material main = player.getInventory().getItemInMainHand().getType();
        Material off = player.getInventory().getItemInOffHand().getType();
        return main.name().endsWith("_BOAT") || main.name().endsWith("_RAFT")
                || off.name().endsWith("_BOAT") || off.name().endsWith("_RAFT");
    }

    // =========================================================================
    // ДОПОМІЖНІ МЕТОДИ ПЕРЕВІРКИ ПРЕДМЕТІВ ТА ОНОВЛЕННЯ ЛОРУ
    // =========================================================================

    public boolean isForgeableMetalItem(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        if (isCustomItem(item, ID_BULAT_BLANK) || isCustomItem(item, ID_BULAT_SWORD)) {
            return true;
        }
        if (isCustomItem(item, ID_BLACKSMITH_HAMMER)
                || isCustomItem(item, ID_SMITHING_TONGS)
                || isCustomItem(item, ID_WHETSTONE)
                || isCustomItem(item, ID_HEAVY_POMMEL)
                || isCustomItem(item, ID_OILED_BOWSTRING)) {
            return false;
        }
        String name = item.getType().name();
        boolean isMetalTier = name.startsWith("IRON_")
                || name.startsWith("DIAMOND_")
                || name.startsWith("NETHERITE_")
                || name.startsWith("CHAINMAIL_")
                || name.startsWith("GOLDEN_")
                || item.getType() == Material.MACE
                || item.getType() == Material.TRIDENT;
        if (!isMetalTier) {
            return false;
        }
        return name.endsWith("_SWORD")
                || name.endsWith("_AXE")
                || name.endsWith("_PICKAXE")
                || name.endsWith("_SHOVEL")
                || name.endsWith("_HOE")
                || name.endsWith("_HELMET")
                || name.endsWith("_CHESTPLATE")
                || name.endsWith("_LEGGINGS")
                || name.endsWith("_BOOTS")
                || item.getType() == Material.MACE
                || item.getType() == Material.TRIDENT;
    }

    public boolean isWeaponOrBlade(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        if (isCustomItem(item, ID_BULAT_SWORD)) {
            return true;
        }
        if (isCustomItem(item, ID_BLACKSMITH_HAMMER)
                || isCustomItem(item, ID_SMITHING_TONGS)
                || isCustomItem(item, ID_WHETSTONE)
                || isCustomItem(item, ID_BULAT_BLANK)
                || isCustomItem(item, ID_HEAVY_POMMEL)
                || isCustomItem(item, ID_OILED_BOWSTRING)) {
            return false;
        }
        String name = item.getType().name();
        return name.endsWith("_SWORD") || name.endsWith("_AXE") || item.getType() == Material.TRIDENT || item.getType() == Material.MACE;
    }

    public int getBladeSharpness(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return 100;
        }
        return item.getItemMeta().getPersistentDataContainer()
                .getOrDefault(keys.bladeSharpness, PersistentDataType.INTEGER, 100);
    }

    public double getQualityBonusMultiplier(int quality) {
        return switch (quality) {
            case 1 -> 0.10;
            case 2 -> 0.18;
            case 3 -> 0.25;
            default -> 0.0;
        };
    }

    public String getQualityDisplayName(int quality) {
        return switch (quality) {
            case 1 -> "Добротна ковка (+10% шкоди/міцності)";
            case 2 -> "Майстерна ковка (+18% шкоди/міцності)";
            case 3 -> "Королівська Сталь (+25% шкоди/міцності)";
            default -> "Звичайна сталь (Не ковано)";
        };
    }

    private String buildProgressBar(int current, int max) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 1; i <= max; i++) {
            sb.append(i <= current ? "█" : "░");
        }
        sb.append("]");
        return sb.toString();
    }

    /**
     * Оновлює інформаційні рядки лору предмета (температура, якість кування, загартування, гострота, клеймо Нестора).
     */
    public void refreshSmithingLore(ItemStack item) {
        if (item == null || item.getType().isAir() || !isForgeableMetalItem(item)) {
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        int temp = getEffectiveTemperature(item);
        int hits = pdc.getOrDefault(keys.forgeHits, PersistentDataType.INTEGER, 0);
        int quality = pdc.getOrDefault(keys.forgeQuality, PersistentDataType.INTEGER, 0);
        int quenched = pdc.getOrDefault(keys.quenched, PersistentDataType.INTEGER, 0);
        Integer sharpness = pdc.get(keys.bladeSharpness, PersistentDataType.INTEGER);
        String stamp = pdc.get(keys.masterStamp, PersistentDataType.STRING);

        List<String> legacyLore = meta.hasLore() && meta.getLore() != null
                ? new ArrayList<>(meta.getLore())
                : new ArrayList<>();
        legacyLore.removeIf(line -> line != null && line.startsWith(LORE_MARKER_PREFIX));

        if (temp > AMBIENT_TEMP) {
            String color = temp >= MIN_ANVIL_FORGE_TEMP ? "§c§l" : "§e";
            legacyLore.add(LORE_MARKER_PREFIX + "§7Температура металу: " + color + temp + "°C");
        }
        if (hits > 0 && quality == 0) {
            legacyLore.add(LORE_MARKER_PREFIX + "§7Кування на ковадлі: §e" + hits + "/6 ударів");
        }
        if (quality > 0) {
            String qColor = quality == 3 ? "§6§l" : (quality == 2 ? "§b" : "§a");
            legacyLore.add(LORE_MARKER_PREFIX + "§7Якість: " + qColor + getQualityDisplayName(quality));
        }
        if (quenched == 1) {
            legacyLore.add(LORE_MARKER_PREFIX + "§b💧 Загартована криця §7(-45% зносу)");
        } else if (quality > 0) {
            legacyLore.add(LORE_MARKER_PREFIX + "§e⚠ Не загартовано у воді (вразливе до ударів)");
        }
        if (isWeaponOrBlade(item) && sharpness != null) {
            String sColor = sharpness > 85 ? "§a" : (sharpness < 30 ? "§c" : "§e");
            legacyLore.add(LORE_MARKER_PREFIX + "§7Гострота клинка: " + sColor + sharpness + "%");
        }
        if (stamp != null && !stamp.isBlank()) {
            legacyLore.add(LORE_MARKER_PREFIX + "§6👑 Іменне Клеймо Майстра Нестора (" + stamp + ")");
        }

        meta.setLore(legacyLore);
        item.setItemMeta(meta);
    }

    // =========================================================================
    // КОМАНДА /forge [info|guide|stamp]
    // =========================================================================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Ця команда доступна лише гравцям у світі.", NamedTextColor.RED));
            return true;
        }

        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "info";
        switch (sub) {
            case "guide", "help" -> sendSmithingGuide(player);
            case "stamp" -> handleMasterStampCommand(player);
            default -> sendItemForgeInfo(player);
        }
        return true;
    }

    private void sendItemForgeInfo(Player player) {
        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.getType().isAir() || !isForgeableMetalItem(item)) {
            ItemStack off = player.getInventory().getItemInOffHand();
            if (!off.getType().isAir() && isForgeableMetalItem(off)) {
                item = off;
            }
        }

        player.sendMessage(Component.text("════════════════════════════════════════════", NamedTextColor.DARK_GRAY));
        player.sendMessage(Component.text(" ⚒ Ковальська Палата Nestorium — Діагностика", NamedTextColor.GOLD)
                .decoration(TextDecoration.BOLD, true));

        if (!item.getType().isAir() && isForgeableMetalItem(item)) {
            PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
            int temp = getEffectiveTemperature(item);
            int hits = pdc.getOrDefault(keys.forgeHits, PersistentDataType.INTEGER, 0);
            int quality = pdc.getOrDefault(keys.forgeQuality, PersistentDataType.INTEGER, 0);
            boolean quenched = pdc.getOrDefault(keys.quenched, PersistentDataType.INTEGER, 0) == 1;
            int sharpness = getBladeSharpness(item);
            String stamp = pdc.get(keys.masterStamp, PersistentDataType.STRING);

            int maxDur = item.getType().getMaxDurability();
            int curDamage = (item.getItemMeta() instanceof Damageable dmg) ? dmg.getDamage() : 0;
            int remDur = Math.max(0, maxDur - curDamage);

            player.sendMessage(Component.text(" • Виріб: ", NamedTextColor.GRAY)
                    .append(Component.text(item.getType().name(), NamedTextColor.YELLOW))
                    .append(Component.text(" (Міцність: " + remDur + "/" + maxDur + ")", NamedTextColor.DARK_GRAY)));
            player.sendMessage(Component.text(" • Температура металу: ", NamedTextColor.GRAY)
                    .append(Component.text(temp + "°C", temp >= MIN_ANVIL_FORGE_TEMP ? NamedTextColor.RED : NamedTextColor.AQUA)));
            player.sendMessage(Component.text(" • Удари молотом на ковадлі: ", NamedTextColor.GRAY)
                    .append(Component.text(hits + "/6 " + buildProgressBar(hits, 6), NamedTextColor.GOLD)));
            player.sendMessage(Component.text(" • Якість кування: ", NamedTextColor.GRAY)
                    .append(Component.text(getQualityDisplayName(quality), quality > 0 ? NamedTextColor.GREEN : NamedTextColor.WHITE)));
            player.sendMessage(Component.text(" • Загартування у воді: ", NamedTextColor.GRAY)
                    .append(Component.text(quenched ? "Загартована криця (-45% зносу)" : "Не загартовано",
                            quenched ? NamedTextColor.AQUA : NamedTextColor.YELLOW)));
            if (isWeaponOrBlade(item)) {
                player.sendMessage(Component.text(" • Гострота клинка: ", NamedTextColor.GRAY)
                        .append(Component.text(sharpness + "%", sharpness > 85 ? NamedTextColor.GREEN : (sharpness < 30 ? NamedTextColor.RED : NamedTextColor.YELLOW))));
            }
            if (stamp != null) {
                player.sendMessage(Component.text(" • Клеймо: ", NamedTextColor.GRAY)
                        .append(Component.text("👑 Іменне Клеймо Майстра Нестора (" + stamp + ")", NamedTextColor.GOLD)));
            }
        } else {
            player.sendMessage(Component.text(" • У руках немає металевої зброї або обладунку для огляду.", NamedTextColor.YELLOW));
        }

        int heavyPieces = calculateHeavyArmorPieces(player);
        double weightKg = calculateArmorWeightKg(player);
        player.sendMessage(Component.text(" • Важкі лати на вас: ", NamedTextColor.GRAY)
                .append(Component.text(heavyPieces + "/4 частин (" + weightKg + " кг)", heavyPieces >= 3 ? NamedTextColor.GOLD : NamedTextColor.GREEN)));
        if (heavyPieces >= 4) {
            player.sendMessage(Component.text("   🛡 Повні лати: -35% шкоди від ворожих стріл, але тягнуть на дно у глибокій воді.", NamedTextColor.AQUA));
        } else if (heavyPieces == 3) {
            player.sendMessage(Component.text("   ⚓ Вага лат (3+ частини) тягне на дно у глибоких річках.", NamedTextColor.YELLOW));
        }
        player.sendMessage(Component.text(" 💡 Порада: введіть /forge guide для повного довідника коваля.", NamedTextColor.GRAY));
        player.sendMessage(Component.text("════════════════════════════════════════════", NamedTextColor.DARK_GRAY));
    }

    private void sendSmithingGuide(Player player) {
        player.sendMessage(Component.text("════════════════════════════════════════════", NamedTextColor.DARK_GRAY));
        player.sendMessage(Component.text(" 📜 Трактат Майстра-Коваля Nestorium", NamedTextColor.GOLD)
                .decoration(TextDecoration.BOLD, true));
        player.sendMessage(Component.text(" 1. Інструменти коваля (Верстак):", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("    • Ковальський Молот: 3 залізні злитки, 1 залізний блок, 2 палиці.", NamedTextColor.GRAY));
        player.sendMessage(Component.text("    • Ковальські Кліщі: 3 залізні злитки та 1 залізний самородок.", NamedTextColor.GRAY));
        player.sendMessage(Component.text("    • Точильний Камінь (Оселок): кремінь + гладкий камінь + пісковик.", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 2. Нагрівання та техніка безпеки (850°C):", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("    • ПКМ зброєю/обладунком по запаленій плавильні, печі, вогнищу чи лаві.", NamedTextColor.GRAY));
        player.sendMessage(Component.text("    • Метал >400°C обпікає руки! Тримайте Ковальські Кліщі або шкіряну куртку.", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 3. Кування на ковадлі та Загартування:", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("    • Розжарений метал (≥500°C) у ліву руку, Молот — у праву (5-6 ударів по ковадлу).", NamedTextColor.GRAY));
        player.sendMessage(Component.text("    • Занурте викований гарячий виріб у казан з водою для «Загартованої криці».", NamedTextColor.GRAY));
        player.sendMessage(Component.text(" 4. Догляд за лезом та Важкі лати:", NamedTextColor.YELLOW));
        player.sendMessage(Component.text("    • Гостріть клинки на точилі (Grindstone) або Оселком до 100%-115%.", NamedTextColor.GRAY));
        player.sendMessage(Component.text("    • Лицарі у 3+ частинах важких лат тонуть у глибокій воді, але відбивають стріли.", NamedTextColor.GRAY));
        player.sendMessage(Component.text("════════════════════════════════════════════", NamedTextColor.DARK_GRAY));
    }

    private void handleMasterStampCommand(Player player) {
        if (!NestoriumKeys.isOwner(player)) {
            player.sendMessage(Component.text("👑 Лише Верховний Майстер ", NamedTextColor.RED)
                    .append(Component.text(NestoriumKeys.OWNER_NAME, NamedTextColor.GOLD))
                    .append(Component.text(" володіє іменною печаткою для клеймування королівської криці!", NamedTextColor.RED)));
            return;
        }

        ItemStack item = player.getInventory().getItemInMainHand();
        if (item.getType().isAir() || !isForgeableMetalItem(item)) {
            player.sendMessage(Component.text("⚒ Візьміть у праву руку металеву зброю, інструмент або обладунок для клеймування!", NamedTextColor.YELLOW));
            return;
        }

        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(keys.masterStamp, PersistentDataType.STRING, NestoriumKeys.OWNER_NAME);
        pdc.set(keys.forgeQuality, PersistentDataType.INTEGER, 3);
        pdc.set(keys.forgeHits, PersistentDataType.INTEGER, 6);
        pdc.set(keys.quenched, PersistentDataType.INTEGER, 1);
        if (isWeaponOrBlade(item)) {
            pdc.set(keys.bladeSharpness, PersistentDataType.INTEGER, 115);
        }
        item.setItemMeta(meta);
        refreshSmithingLore(item);
        syncUpgradeLoreLines(item);

        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_ANVIL_USE, 1.2f, 1.15f);
        player.getWorld().playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.2f);
        player.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, player.getLocation().add(0, 1.2, 0), 30, 0.35, 0.35, 0.35, 0.15);

        player.sendMessage(Component.text("👑 [Ковальня] ", NamedTextColor.GOLD)
                .append(Component.text("Ви наклали ", NamedTextColor.YELLOW))
                .append(Component.text("«Іменне Клеймо Майстра Нестора»", NamedTextColor.GOLD).decoration(TextDecoration.BOLD, true))
                .append(Component.text("! Виріб загартовано до рівня Королівської Сталі (+25% потужності, 115% гостроти та бронебійність).", NamedTextColor.GREEN)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            List<String> options = new ArrayList<>(List.of("info", "guide"));
            if (sender instanceof Player player && NestoriumKeys.isOwner(player)) {
                options.add("stamp");
            } else {
                options.add("stamp");
            }
            return options.stream().filter(opt -> opt.startsWith(prefix)).toList();
        }
        return Collections.emptyList();
    }

    @org.bukkit.event.EventHandler
    public void onPrepareAnvil(org.bukkit.event.inventory.PrepareAnvilEvent event) {
        org.bukkit.inventory.AnvilInventory inv = event.getInventory();
        ItemStack first = inv.getFirstItem();
        ItemStack second = inv.getSecondItem();
        if (first == null || first.getType().isAir() || second == null || second.getType().isAir()) {
            return;
        }

        if (isCustomItem(second, ID_HEAVY_POMMEL) && isWeaponOrBlade(first)) {
            ItemStack result = first.clone();
            ItemMeta meta = result.getItemMeta();
            if (meta == null) {
                return;
            }
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            if (ID_HEAVY_POMMEL.equals(pdc.get(keys.weaponUpgrade, PersistentDataType.STRING))) {
                return;
            }
            pdc.set(keys.weaponUpgrade, PersistentDataType.STRING, ID_HEAVY_POMMEL);
            result.setItemMeta(meta);
            syncUpgradeLoreLines(result);
            event.setResult(result);
            event.getView().setRepairCost(2);
            event.getView().setRepairItemCountCost(1);
            return;
        }

        if (isCustomItem(second, ID_OILED_BOWSTRING)
                && (first.getType() == Material.BOW || first.getType() == Material.CROSSBOW)) {
            ItemStack result = first.clone();
            ItemMeta meta = result.getItemMeta();
            if (meta == null) {
                return;
            }
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            if (ID_OILED_BOWSTRING.equals(pdc.get(keys.weaponUpgrade, PersistentDataType.STRING))) {
                return;
            }
            pdc.set(keys.weaponUpgrade, PersistentDataType.STRING, ID_OILED_BOWSTRING);
            result.setItemMeta(meta);
            syncUpgradeLoreLines(result);
            event.setResult(result);
            event.getView().setRepairCost(2);
            event.getView().setRepairItemCountCost(1);
        }
    }

    @org.bukkit.event.EventHandler
    public void onProjectileLaunch(org.bukkit.event.entity.ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof org.bukkit.entity.AbstractArrow arrow)) {
            return;
        }
        if (!(arrow.getShooter() instanceof Player shooter)) {
            return;
        }
        ItemStack bow = shooter.getInventory().getItemInMainHand();
        if (bow.getType() != Material.BOW && bow.getType() != Material.CROSSBOW) {
            bow = shooter.getInventory().getItemInOffHand();
        }
        if ((bow.getType() != Material.BOW && bow.getType() != Material.CROSSBOW) || !bow.hasItemMeta()) {
            return;
        }
        String upgrade = bow.getItemMeta().getPersistentDataContainer().get(keys.weaponUpgrade, PersistentDataType.STRING);
        if (ID_OILED_BOWSTRING.equals(upgrade)) {
            double mult = shooter.getWorld().hasStorm() ? 1.28 : 1.22;
            arrow.setVelocity(arrow.getVelocity().multiply(mult));
            shooter.getWorld().playSound(shooter.getLocation(), Sound.ENTITY_ARROW_SHOOT, 0.8f, 1.35f);
        }
    }

    public void syncUpgradeLoreLines(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return;
        }
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        String upgrade = pdc.get(keys.weaponUpgrade, PersistentDataType.STRING);
        String customId = pdc.get(keys.itemId, PersistentDataType.STRING);
        int honed = pdc.getOrDefault(keys.honedHits, PersistentDataType.INTEGER, 0);

        List<Component> current = meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        current.removeIf(comp -> {
            String plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(comp);
            return plain.startsWith("[Модифікація]")
                    || plain.startsWith("[Брусок]")
                    || plain.startsWith("[Булат]");
        });

        if (ID_BULAT_SWORD.equals(customId)) {
            current.add(Component.text("[Булат] Кований булатний клинок: +2.0 пробивної шкоди", NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false));
        }
        if (ID_HEAVY_POMMEL.equals(upgrade)) {
            current.add(Component.text("[Модифікація] Важке навершя (+1.5 шкоди, оглушення та пробій щита)", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
        } else if (ID_OILED_BOWSTRING.equals(upgrade)) {
            current.add(Component.text("[Модифікація] Промаслена тятива (+22% швидкості стріли у будь-яку погоду)", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
        }
        if (honed > 0) {
            current.add(Component.text("[Брусок] Свіжа заточка: +1.5 шкоди (" + honed + " уд.)", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(current);
        item.setItemMeta(meta);
    }
}
