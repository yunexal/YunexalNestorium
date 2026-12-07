package com.yunexal.nestorium.artillery;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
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
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Siege Artillery & Ballistics Engine for YunexalNestorium.
 * Manages multi-block medieval bombard placement, the 5-stage black-powder loading & firing cycle,
 * elevation/azimuth aiming telemetry, and tick-by-tick ballistic projectiles (Iron Shot, Canister, Incendiary).
 */
public final class SiegeCannonManager implements Listener, CommandExecutor, TabCompleter {

    public static final String ID_CANNON_BARREL = "cannon_barrel";
    public static final String ID_FIELD_MORTAR = "field_mortar";
    public static final String ID_CULVERIN = "culverin";
    public static final String ID_RIBAULT = "ribault";
    public static final String ID_CANNON_RAMROD = "cannon_ramrod";
    public static final String ID_POWDER_CHARGE = "powder_charge";
    public static final String ID_CANNONBALL_IRON = "cannonball_iron";
    public static final String ID_CANNONBALL_CANISTER = "cannonball_canister";
    public static final String ID_CANNONBALL_INCENDIARY = "cannonball_incendiary";

    private static final List<String> ALL_ITEM_IDS = List.of(
            ID_CANNON_BARREL,
            ID_FIELD_MORTAR,
            ID_CULVERIN,
            ID_RIBAULT,
            ID_CANNON_RAMROD,
            ID_POWDER_CHARGE,
            ID_CANNONBALL_IRON,
            ID_CANNONBALL_CANISTER,
            ID_CANNONBALL_INCENDIARY
    );

    private static final double GRAVITY = 0.045;
    private static final double AIR_DRAG = 0.985;
    private static final int FUSE_DURATION_TICKS = 50; // 2.5 seconds
    private static final int CANISTER_PELLET_COUNT = 18;
    private static final double MISFIRE_CHANCE_STANDARD = 0.35;
    private static final double MISFIRE_CHANCE_OWNER = 0.10;
    private static final double GUNNER_AIM_RANGE_BLOCKS = 4.5;

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final Map<BlockKey, CannonInstance> cannonsByCore = new LinkedHashMap<>();
    private final Map<BlockKey, BlockKey> structureToCore = new HashMap<>();
    private final List<CannonProjectile> activeProjectiles = new ArrayList<>();
    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private BukkitTask simulationTask;
    private long tickCounter = 0L;

    public SiegeCannonManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.keys = Objects.requireNonNull(keys, "keys");
    }

    public void start() {
        registerRecipes();
        if (simulationTask != null) {
            simulationTask.cancel();
        }
        simulationTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickSimulation, 1L, 1L);
    }

    public void shutdown() {
        if (simulationTask != null) {
            simulationTask.cancel();
            simulationTask = null;
        }
        for (CannonProjectile projectile : activeProjectiles) {
            projectile.cleanupDisplay();
        }
        activeProjectiles.clear();

        for (CannonInstance cannon : cannonsByCore.values()) {
            cannon.removeHologram();
            cannon.clearCarriageAccents();
        }
        cannonsByCore.clear();
        structureToCore.clear();

        for (NamespacedKey recipeKey : registeredRecipes) {
            Bukkit.removeRecipe(recipeKey);
        }
        registeredRecipes.clear();
    }

    // =========================================================================
    // CUSTOM ITEMS & RECIPES
    // =========================================================================

    public List<String> getItemIds() {
        return ALL_ITEM_IDS;
    }

    public int getActiveCannonCount() {
        return cannonsByCore.size();
    }

    public int getActiveProjectileCount() {
        return activeProjectiles.size();
    }

    public ItemStack createItem(String rawId, int amount) {
        if (rawId == null) {
            return null;
        }
        String normalized = normalizeItemId(rawId);
        int clampedAmount = Math.max(1, Math.min(64, amount));

        return switch (normalized) {
            case ID_CANNON_BARREL -> buildCustomItem(
                    Material.DISPENSER,
                    clampedAmount,
                    ID_CANNON_BARREL,
                    Component.text("Облогова Бомбарда", NamedTextColor.GOLD)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false),
                    List.of(
                            Component.text("Важка кована гармата для прориву фортечних мурів.", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.empty(),
                            Component.text("Цикл стрільби (5 етапів):", NamedTextColor.YELLOW)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text(" 1. Прочистити ствол шомполом/губкою", NamedTextColor.WHITE)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text(" 2. Засипати 1–3 картузи пороху", NamedTextColor.WHITE)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text(" 3. Утрамбувати порох банником", NamedTextColor.WHITE)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text(" 4. Зарядити чавунне/картечне/запальне ядро", NamedTextColor.WHITE)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text(" 5. Shift+ПКМ — Режим Навідника (дуга + коло удару), ПКМ Кресалом — Залп!", NamedTextColor.WHITE)
                                    .decoration(TextDecoration.ITALIC, false)
                    )
            );
            case ID_FIELD_MORTAR -> buildCustomItem(
                    Material.CAULDRON,
                    clampedAmount,
                    ID_FIELD_MORTAR,
                    Component.text("Польова Мортира", NamedTextColor.RED)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false),
                    List.of(
                            Component.text("Короткоствольна гармата навісного вогню для обстрілу за мурами.", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.empty(),
                            Component.text("• Крута навісна траєкторія: кут піднесення +35°..+78°", NamedTextColor.YELLOW)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Перекидає чавунні та запальні бомби прямо через фортечні стіни", NamedTextColor.GOLD)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Посилений фугасний кратер при падінні з висоти (1.35x радіус)", NamedTextColor.RED)
                                    .decoration(TextDecoration.ITALIC, false)
                    )
            );
            case ID_CULVERIN -> buildCustomItem(
                    Material.DISPENSER,
                    clampedAmount,
                    ID_CULVERIN,
                    Component.text("Фортечна Кулеврина", NamedTextColor.AQUA)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false),
                    List.of(
                            Component.text("Довгоствольна бронзова гармата для далекобійної снайперської стрільби.", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.empty(),
                            Component.text("• Подовжений 2-блоковий мідно-бронзовий ствол (кут -12°..+30°)", NamedTextColor.AQUA)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Надвисока початкова швидкість (1.42x) та настильна траєкторія", NamedTextColor.GREEN)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Пробиває товсті перешкоди та ідеальна для контрбатарейної боротьби", NamedTextColor.YELLOW)
                                    .decoration(TextDecoration.ITALIC, false)
                    )
            );
            case ID_RIBAULT -> buildCustomItem(
                    Material.DROPPER,
                    clampedAmount,
                    ID_RIBAULT,
                    Component.text("Органна Пушка «Рибадекін»", NamedTextColor.LIGHT_PURPLE)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false),
                    List.of(
                            Component.text("Багатоствольна залпова система для знищення піхоти та кінноти.", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.empty(),
                            Component.text("• Має батарею стволів, що дають каскадний залп із 5 черг!", NamedTextColor.YELLOW)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• При заряджанні Картеччю випускає 60 шрапнельних куль за залп", NamedTextColor.RED)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• При заряджанні Ядром випускає віяло з 5 бронебійних снарядів", NamedTextColor.GOLD)
                                    .decoration(TextDecoration.ITALIC, false)
                    )
            );
            case ID_CANNON_RAMROD -> buildCustomItem(
                    Material.BLAZE_ROD,
                    clampedAmount,
                    ID_CANNON_RAMROD,
                    Component.text("Артилерійський Банник (Шомпол)", NamedTextColor.AQUA)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false),
                    List.of(
                            Component.text("Інструмент гармаша з вовняною щіткою та окованим торцем.", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• ПКМ по закопченому стволу: гасить іскри та чистить нагар", NamedTextColor.GREEN)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• ПКМ після засипання пороху: щільно утрамбовує заряд", NamedTextColor.YELLOW)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Shift+ПКМ: Режим Навідника (вільне наведення мишею / фіксація)", NamedTextColor.AQUA)
                                    .decoration(TextDecoration.ITALIC, false)
                    )
            );
            case ID_POWDER_CHARGE -> buildCustomItem(
                    Material.GUNPOWDER,
                    clampedAmount,
                    ID_POWDER_CHARGE,
                    Component.text("Картуз Чорного Пороху", NamedTextColor.RED)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false),
                    List.of(
                            Component.text("Відміряна порція зернистого пороху в паперовій гільзі.", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Заряджається від 1 до 3 картузів (швидкість 1.6 / 2.3 / 3.1)", NamedTextColor.YELLOW)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• УВАГА: Заряджання у неочищений ствол має 35% шанс вибуху!", NamedTextColor.DARK_RED)
                                    .decoration(TextDecoration.ITALIC, false)
                    )
            );
            case ID_CANNONBALL_IRON -> buildCustomItem(
                    Material.FIRE_CHARGE,
                    clampedAmount,
                    ID_CANNONBALL_IRON,
                    Component.text("Чавунне Облогове Ядро", NamedTextColor.DARK_GRAY)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false),
                    List.of(
                            Component.text("Суцільнолите важке ядро для руйнування кам'яних укріплень.", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Пробиває слабкі перешкоди (скло, дошки, частокіл, кругляк)", NamedTextColor.GOLD)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Створює потужний пролом при детонації в мурі", NamedTextColor.RED)
                                    .decoration(TextDecoration.ITALIC, false)
                    )
            );
            case ID_CANNONBALL_CANISTER -> buildCustomItem(
                    Material.CLAY_BALL,
                    clampedAmount,
                    ID_CANNONBALL_CANISTER,
                    Component.text("Картечний Заряд", NamedTextColor.GRAY)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false),
                    List.of(
                            Component.text("Бляшаний тубус, начинений 18 кованими кульками шрапнелі.", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Випускає 18 високошвидкісних куль у вузькому конусі", NamedTextColor.YELLOW)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Смертоносний проти піхоти без броні та відкидає важкі цілі", NamedTextColor.RED)
                                    .decoration(TextDecoration.ITALIC, false)
                    )
            );
            case ID_CANNONBALL_INCENDIARY -> buildCustomItem(
                    Material.MAGMA_CREAM,
                    clampedAmount,
                    ID_CANNONBALL_INCENDIARY,
                    Component.text("Запальне Смоляне Ядро", NamedTextColor.GOLD)
                            .decoration(TextDecoration.BOLD, true)
                            .decoration(TextDecoration.ITALIC, false),
                    List.of(
                            Component.text("Порожнисте ядро з киплячою смолою, сіркою та клоччям.", NamedTextColor.GRAY)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Розкидає розпечені вуглини та смоляне полум'я при влучанні", NamedTextColor.GOLD)
                                    .decoration(TextDecoration.ITALIC, false),
                            Component.text("• Підпалює дерев'яні споруди та сповільнює ворогів у вогні", NamedTextColor.RED)
                                    .decoration(TextDecoration.ITALIC, false)
                    )
            );
            default -> null;
        };
    }

    private String normalizeItemId(String rawId) {
        String lower = rawId.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "cannon", "bombard", "barrel", ID_CANNON_BARREL -> ID_CANNON_BARREL;
            case "mortar", "howitzer", ID_FIELD_MORTAR -> ID_FIELD_MORTAR;
            case "sniper_cannon", ID_CULVERIN -> ID_CULVERIN;
            case "organ", "organ_gun", "ribauldequin", ID_RIBAULT -> ID_RIBAULT;
            case "ramrod", "swab", ID_CANNON_RAMROD -> ID_CANNON_RAMROD;
            case "powder", "charge", ID_POWDER_CHARGE -> ID_POWDER_CHARGE;
            case "iron", "iron_ball", "solid_shot", ID_CANNONBALL_IRON -> ID_CANNONBALL_IRON;
            case "canister", "shrapnel", "grapeshot", ID_CANNONBALL_CANISTER -> ID_CANNONBALL_CANISTER;
            case "incendiary", "fireball", "pitch_ball", ID_CANNONBALL_INCENDIARY -> ID_CANNONBALL_INCENDIARY;
            default -> lower;
        };
    }

    private ItemStack buildCustomItem(Material material, int amount, String id, Component displayName, List<Component> lore) {
        ItemStack stack = new ItemStack(material, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(displayName);
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, id);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return null;
        }
        return meta.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    private void registerRecipes() {
        // 1. Облогова Бомбарда (cannon_barrel)
        NamespacedKey barrelKey = new NamespacedKey(plugin, "recipe_" + ID_CANNON_BARREL);
        Bukkit.removeRecipe(barrelKey);
        ShapedRecipe barrelRecipe = new ShapedRecipe(barrelKey, createItem(ID_CANNON_BARREL, 1));
        barrelRecipe.shape("IAI", "DBD", "L L");
        barrelRecipe.setIngredient('I', Material.IRON_BLOCK);
        barrelRecipe.setIngredient('A', Material.ANVIL);
        barrelRecipe.setIngredient('D', Material.DISPENSER);
        barrelRecipe.setIngredient('B', Material.BLAST_FURNACE);
        barrelRecipe.setIngredient('L', Material.DARK_OAK_LOG);
        Bukkit.addRecipe(barrelRecipe);
        registeredRecipes.add(barrelKey);

        // 2. Польова Мортира (field_mortar)
        NamespacedKey mortarKey = new NamespacedKey(plugin, "recipe_" + ID_FIELD_MORTAR);
        Bukkit.removeRecipe(mortarKey);
        ShapedRecipe mortarRecipe = new ShapedRecipe(mortarKey, createItem(ID_FIELD_MORTAR, 1));
        mortarRecipe.shape("JCJ", "IAI", "L L");
        mortarRecipe.setIngredient('J', Material.IRON_INGOT);
        mortarRecipe.setIngredient('C', Material.CAULDRON);
        mortarRecipe.setIngredient('I', Material.IRON_BLOCK);
        mortarRecipe.setIngredient('A', Material.ANVIL);
        mortarRecipe.setIngredient('L', Material.DARK_OAK_LOG);
        Bukkit.addRecipe(mortarRecipe);
        registeredRecipes.add(mortarKey);

        // 3. Фортечна Кулеврина (culverin)
        NamespacedKey culverinKey = new NamespacedKey(plugin, "recipe_" + ID_CULVERIN);
        Bukkit.removeRecipe(culverinKey);
        ShapedRecipe culverinRecipe = new ShapedRecipe(culverinKey, createItem(ID_CULVERIN, 1));
        culverinRecipe.shape("CCC", "JDJ", "OBO");
        culverinRecipe.setIngredient('C', Material.COPPER_BLOCK);
        culverinRecipe.setIngredient('J', Material.IRON_INGOT);
        culverinRecipe.setIngredient('D', Material.DISPENSER);
        culverinRecipe.setIngredient('O', Material.OAK_LOG);
        culverinRecipe.setIngredient('B', Material.BLAST_FURNACE);
        Bukkit.addRecipe(culverinRecipe);
        registeredRecipes.add(culverinKey);

        // 4. Органна Пушка «Рибадекін» (ribault)
        NamespacedKey ribaultKey = new NamespacedKey(plugin, "recipe_" + ID_RIBAULT);
        Bukkit.removeRecipe(ribaultKey);
        ShapedRecipe ribaultRecipe = new ShapedRecipe(ribaultKey, createItem(ID_RIBAULT, 1));
        ribaultRecipe.shape("DDD", "IFI", "LLL");
        ribaultRecipe.setIngredient('D', Material.DISPENSER);
        ribaultRecipe.setIngredient('I', Material.IRON_BLOCK);
        ribaultRecipe.setIngredient('F', Material.FLINT_AND_STEEL);
        ribaultRecipe.setIngredient('L', Material.DARK_OAK_LOG);
        Bukkit.addRecipe(ribaultRecipe);
        registeredRecipes.add(ribaultKey);

        // 5. Артилерійський Банник (cannon_ramrod)
        NamespacedKey ramrodKey = new NamespacedKey(plugin, "recipe_" + ID_CANNON_RAMROD);
        Bukkit.removeRecipe(ramrodKey);
        ShapedRecipe ramrodRecipe = new ShapedRecipe(ramrodKey, createItem(ID_CANNON_RAMROD, 1));
        ramrodRecipe.shape("  W", " S ", "N  ");
        ramrodRecipe.setIngredient('W', Material.WHITE_WOOL);
        ramrodRecipe.setIngredient('S', Material.STICK);
        ramrodRecipe.setIngredient('N', Material.IRON_NUGGET);
        Bukkit.addRecipe(ramrodRecipe);
        registeredRecipes.add(ramrodKey);

        // 6. Картуз Чорного Пороху (powder_charge)
        NamespacedKey powderKey = new NamespacedKey(plugin, "recipe_" + ID_POWDER_CHARGE);
        Bukkit.removeRecipe(powderKey);
        ShapelessRecipe powderRecipe = new ShapelessRecipe(powderKey, createItem(ID_POWDER_CHARGE, 2));
        powderRecipe.addIngredient(Material.PAPER);
        powderRecipe.addIngredient(Material.GUNPOWDER);
        powderRecipe.addIngredient(Material.GUNPOWDER);
        powderRecipe.addIngredient(Material.CHARCOAL);
        Bukkit.addRecipe(powderRecipe);
        registeredRecipes.add(powderKey);

        // 7. Чавунне Облогове Ядро (cannonball_iron)
        NamespacedKey ironBallKey = new NamespacedKey(plugin, "recipe_" + ID_CANNONBALL_IRON);
        Bukkit.removeRecipe(ironBallKey);
        ShapedRecipe ironBallRecipe = new ShapedRecipe(ironBallKey, createItem(ID_CANNONBALL_IRON, 2));
        ironBallRecipe.shape(" I ", "IBI", " I ");
        ironBallRecipe.setIngredient('I', Material.IRON_INGOT);
        ironBallRecipe.setIngredient('B', Material.IRON_BLOCK);
        Bukkit.addRecipe(ironBallRecipe);
        registeredRecipes.add(ironBallKey);

        // 8. Картечний Заряд (cannonball_canister)
        NamespacedKey canisterKey = new NamespacedKey(plugin, "recipe_" + ID_CANNONBALL_CANISTER);
        Bukkit.removeRecipe(canisterKey);
        ShapedRecipe canisterRecipe = new ShapedRecipe(canisterKey, createItem(ID_CANNONBALL_CANISTER, 2));
        canisterRecipe.shape("NNN", "NPN", "NNN");
        canisterRecipe.setIngredient('N', Material.IRON_NUGGET);
        canisterRecipe.setIngredient('P', Material.PAPER);
        Bukkit.addRecipe(canisterRecipe);
        registeredRecipes.add(canisterKey);

        // 9. Запальне Смоляне Ядро (cannonball_incendiary)
        NamespacedKey incendiaryKey = new NamespacedKey(plugin, "recipe_" + ID_CANNONBALL_INCENDIARY);
        Bukkit.removeRecipe(incendiaryKey);
        ShapedRecipe incendiaryRecipe = new ShapedRecipe(incendiaryKey, createItem(ID_CANNONBALL_INCENDIARY, 2));
        incendiaryRecipe.shape(" C ", "FMF", " C ");
        incendiaryRecipe.setIngredient('C', Material.COAL);
        incendiaryRecipe.setIngredient('F', Material.FIRE_CHARGE);
        incendiaryRecipe.setIngredient('M', Material.MAGMA_CREAM);
        Bukkit.addRecipe(incendiaryRecipe);
        registeredRecipes.add(incendiaryKey);
    }

    // =========================================================================
    // MULTI-BLOCK ARTILLERY PLACEMENT & DISASSEMBLY
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCannonPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        String itemId = getCustomItemId(item);
        CannonType cannonType = CannonType.fromItemId(itemId);
        if (cannonType == null) {
            return;
        }

        Player player = event.getPlayer();
        Block coreBlock = event.getBlockPlaced();
        BlockFace facing = normalizeHorizontalFace(player.getFacing());

        // Configure core block as a Dispenser facing the firing direction (supports PDC via TileState)
        coreBlock.setType(Material.DISPENSER, false);
        BlockData data = coreBlock.getBlockData();
        if (data instanceof Directional directional) {
            directional.setFacing(facing);
            coreBlock.setBlockData(directional, false);
        }

        UUID cannonUuid = UUID.randomUUID();
        BlockState state = coreBlock.getState();
        if (state instanceof TileState tileState) {
            PersistentDataContainer pdc = tileState.getPersistentDataContainer();
            pdc.set(keys.cannonId, PersistentDataType.STRING, cannonUuid.toString());
            pdc.set(keys.cannonType, PersistentDataType.STRING, cannonType.name());
            tileState.update(true, false);
        }

        BlockKey coreKey = BlockKey.of(coreBlock);
        CannonInstance instance = new CannonInstance(
                cannonUuid,
                cannonType,
                coreBlock.getWorld().getUID(),
                coreBlock.getLocation(),
                facing,
                facingToYaw(facing)
        );

        // Construct distinct carriage and barrel silhouette for this artillery type
        assembleCarriageAccents(instance, coreBlock, facing);
        cannonsByCore.put(coreKey, instance);
        instance.spawnOrUpdateHologram();

        World world = coreBlock.getWorld();
        Location center = coreBlock.getLocation().add(0.5, 0.5, 0.5);
        world.playSound(center, Sound.BLOCK_ANVIL_PLACE, 1.1f, 0.75f);
        world.playSound(center, Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 1.0f, 0.6f);
        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, center, 10, 0.25, 0.2, 0.25, 0.01);

        player.sendMessage(Component.text("[Артилерія] ", NamedTextColor.GOLD)
                .append(Component.text("Встановлено: ", NamedTextColor.YELLOW))
                .append(Component.text(cannonType.displayName, cannonType.color).decoration(TextDecoration.BOLD, true))
                .append(Component.text(" (Напрямок: " + facing.name() + ", кути: "
                        + String.format(Locale.US, "%+.0f°..%+.0f°", cannonType.minPitch, cannonType.maxPitch) + ").", NamedTextColor.GRAY)));
    }

    private void assembleCarriageAccents(CannonInstance cannon, Block coreBlock, BlockFace facing) {
        BlockFace breechDir = facing.getOppositeFace();
        BlockFace leftDir = rotateLeft(facing);
        BlockFace rightDir = rotateRight(facing);
        org.bukkit.Axis forwardAxis = facing.getModX() != 0 ? org.bukkit.Axis.X : org.bukkit.Axis.Z;

        switch (cannon.type) {
            case BOMBARD -> {
                // Heavy Dark Oak Stair breech + Dark Oak Trapdoor wheels + 1-block Polished Basalt barrel
                placeStairBreech(cannon, coreBlock.getRelative(breechDir), Material.DARK_OAK_STAIRS, facing);
                placeWheelTrapdoor(cannon, coreBlock.getRelative(leftDir), Material.DARK_OAK_TRAPDOOR, leftDir);
                placeWheelTrapdoor(cannon, coreBlock.getRelative(rightDir), Material.DARK_OAK_TRAPDOOR, rightDir);
                placeOrientedBarrelBlock(cannon, coreBlock.getRelative(facing), Material.POLISHED_BASALT, forwardAxis);
            }
            case MORTAR -> {
                // High-angle siege mortar: Cobbled Deepslate Stair base + Iron Trapdoor side trunnions + upward Cauldron/Hopper mouth
                placeStairBreech(cannon, coreBlock.getRelative(breechDir), Material.COBBLED_DEEPSLATE_STAIRS, facing);
                placeWheelTrapdoor(cannon, coreBlock.getRelative(leftDir), Material.IRON_TRAPDOOR, leftDir);
                placeWheelTrapdoor(cannon, coreBlock.getRelative(rightDir), Material.IRON_TRAPDOOR, rightDir);
                Block topMouth = coreBlock.getRelative(BlockFace.UP);
                if (topMouth.getType().isAir()) {
                    topMouth.setType(Material.CAULDRON, false);
                    registerAccentBlock(cannon, topMouth);
                }
            }
            case CULVERIN -> {
                // Long 2-block copper/bronze sniper barrel + Spruce Stair carriage + Spruce Trapdoor wheels
                placeStairBreech(cannon, coreBlock.getRelative(breechDir), Material.SPRUCE_STAIRS, facing);
                placeWheelTrapdoor(cannon, coreBlock.getRelative(leftDir), Material.SPRUCE_TRAPDOOR, leftDir);
                placeWheelTrapdoor(cannon, coreBlock.getRelative(rightDir), Material.SPRUCE_TRAPDOOR, rightDir);
                Block barrel1 = coreBlock.getRelative(facing);
                if (barrel1.getType().isAir()) {
                    barrel1.setType(Material.WAXED_COPPER_BLOCK, false);
                    registerAccentBlock(cannon, barrel1);
                }
                Block barrel2 = barrel1.getRelative(facing);
                if (barrel2.getType().isAir()) {
                    barrel2.setType(Material.LIGHTNING_ROD, false);
                    if (barrel2.getBlockData() instanceof Directional dirData) {
                        dirData.setFacing(facing);
                        barrel2.setBlockData(dirData, false);
                    }
                    registerAccentBlock(cannon, barrel2);
                }
            }
            case RIBAULT -> {
                // Multi-barrel organ gun: Dark Oak breech + wide Polished Basalt / Iron Bar volley rack
                placeStairBreech(cannon, coreBlock.getRelative(breechDir), Material.DARK_OAK_STAIRS, facing);
                placeWheelTrapdoor(cannon, coreBlock.getRelative(leftDir), Material.DARK_OAK_TRAPDOOR, leftDir);
                placeWheelTrapdoor(cannon, coreBlock.getRelative(rightDir), Material.DARK_OAK_TRAPDOOR, rightDir);
                Block centerMuzzle = coreBlock.getRelative(facing);
                placeOrientedBarrelBlock(cannon, centerMuzzle, Material.POLISHED_BASALT, forwardAxis);
                Block leftMuzzle = centerMuzzle.getRelative(leftDir);
                if (leftMuzzle.getType().isAir()) {
                    leftMuzzle.setType(Material.IRON_BARS, false);
                    registerAccentBlock(cannon, leftMuzzle);
                }
                Block rightMuzzle = centerMuzzle.getRelative(rightDir);
                if (rightMuzzle.getType().isAir()) {
                    rightMuzzle.setType(Material.IRON_BARS, false);
                    registerAccentBlock(cannon, rightMuzzle);
                }
            }
        }
    }

    private void placeStairBreech(CannonInstance cannon, Block breechBlock, Material stairMaterial, BlockFace facing) {
        if (breechBlock.getType().isAir() || breechBlock.isReplaceable()) {
            breechBlock.setType(stairMaterial, false);
            if (breechBlock.getBlockData() instanceof Stairs stairs) {
                stairs.setFacing(facing);
                breechBlock.setBlockData(stairs, false);
            }
            registerAccentBlock(cannon, breechBlock);
        }
    }

    private void placeOrientedBarrelBlock(CannonInstance cannon, Block muzzleBlock, Material material, org.bukkit.Axis axis) {
        if (muzzleBlock.getType().isAir()) {
            muzzleBlock.setType(material, false);
            if (muzzleBlock.getBlockData() instanceof org.bukkit.block.data.Orientable orientable) {
                orientable.setAxis(axis);
                muzzleBlock.setBlockData(orientable, false);
            }
            registerAccentBlock(cannon, muzzleBlock);
        }
    }

    private void placeWheelTrapdoor(CannonInstance cannon, Block wheelBlock, Material trapdoorMat, BlockFace outwardFace) {
        if (wheelBlock.getType().isAir() || wheelBlock.isReplaceable()) {
            wheelBlock.setType(trapdoorMat, false);
            if (wheelBlock.getBlockData() instanceof TrapDoor trapDoor) {
                trapDoor.setFacing(outwardFace);
                trapDoor.setOpen(true);
                wheelBlock.setBlockData(trapDoor, false);
            }
            registerAccentBlock(cannon, wheelBlock);
        }
    }

    private void registerAccentBlock(CannonInstance cannon, Block accentBlock) {
        BlockKey accentKey = BlockKey.of(accentBlock);
        cannon.accentBlocks.add(accentKey);
        structureToCore.put(accentKey, BlockKey.of(cannon.coreLocation.getBlock()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCannonBreak(BlockBreakEvent event) {
        Block broken = event.getBlock();
        CannonInstance cannon = findCannonAt(broken);
        if (cannon == null) {
            return;
        }

        event.setDropItems(false);
        event.setExpToDrop(0);
        dismantleCannon(cannon, true, event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispenseAttempt(BlockDispenseEvent event) {
        if (findCannonAt(event.getBlock()) != null) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(block -> findCannonAt(block) != null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(block -> findCannonAt(block) != null);
    }

    private void dismantleCannon(CannonInstance cannon, boolean dropItems, Player actor) {
        BlockKey coreKey = BlockKey.of(cannon.coreLocation.getBlock());
        cannonsByCore.remove(coreKey);
        for (BlockKey accent : cannon.accentBlocks) {
            structureToCore.remove(accent);
        }
        cannon.removeHologram();
        cannon.clearCarriageAccents();

        Block coreBlock = cannon.coreLocation.getBlock();
        if (coreBlock.getType() == Material.DISPENSER) {
            coreBlock.setType(Material.AIR, false);
        }

        World world = cannon.coreLocation.getWorld();
        if (world != null && dropItems) {
            Location dropLoc = cannon.coreLocation.clone().add(0.5, 0.5, 0.5);
            world.dropItemNaturally(dropLoc, createItem(cannon.type.itemId, 1));
            if (cannon.powderCharges > 0 && cannon.stage != CannonStage.FUSE_LIT) {
                world.dropItemNaturally(dropLoc, createItem(ID_POWDER_CHARGE, cannon.powderCharges));
            }
            if (cannon.loadedAmmo != null && cannon.stage == CannonStage.READY_TO_FIRE) {
                world.dropItemNaturally(dropLoc, createItem(cannon.loadedAmmo.itemId, 1));
            }
            world.playSound(dropLoc, Sound.BLOCK_ANVIL_DESTROY, 0.9f, 0.9f);
        }

        if (actor != null) {
            actor.sendMessage(Component.text("[Артилерія] ", NamedTextColor.GOLD)
                    .append(Component.text(cannon.type.displayName + " демонтовано.", NamedTextColor.GRAY)));
        }
    }

    private CannonInstance findCannonAt(Block block) {
        if (block == null) {
            return null;
        }
        BlockKey key = BlockKey.of(block);
        CannonInstance direct = cannonsByCore.get(key);
        if (direct != null) {
            return direct;
        }
        BlockKey coreKey = structureToCore.get(key);
        if (coreKey != null) {
            return cannonsByCore.get(coreKey);
        }
        // Recover from PDC if chunk reloaded
        if (block.getType() == Material.DISPENSER && block.getState() instanceof TileState tileState) {
            PersistentDataContainer pdc = tileState.getPersistentDataContainer();
            String savedUuid = pdc.get(keys.cannonId, PersistentDataType.STRING);
            if (savedUuid != null) {
                BlockFace facing = BlockFace.NORTH;
                if (block.getBlockData() instanceof Directional directional && isHorizontal(directional.getFacing())) {
                    facing = directional.getFacing();
                }
                UUID uuid;
                try {
                    uuid = UUID.fromString(savedUuid);
                } catch (IllegalArgumentException ex) {
                    uuid = UUID.randomUUID();
                }
                String savedTypeStr = pdc.get(keys.cannonType, PersistentDataType.STRING);
                CannonType recoveredType = CannonType.fromName(savedTypeStr);
                CannonInstance recovered = new CannonInstance(
                        uuid,
                        recoveredType,
                        block.getWorld().getUID(),
                        block.getLocation(),
                        facing,
                        facingToYaw(facing)
                );
                cannonsByCore.put(key, recovered);
                recovered.spawnOrUpdateHologram();
                return recovered;
            }
        }
        return null;
    }

    // =========================================================================
    // 5-STAGE FIRING CYCLE & AIMING INTERACTION
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        ItemStack heldItem = event.getItem();
        String heldCustomId = getCustomItemId(heldItem);
        Player player = event.getPlayer();

        // Prevent vanilla Fire Charge / Dispenser placement of custom ammo on random blocks
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK && heldCustomId != null) {
            if (ID_CANNONBALL_IRON.equals(heldCustomId)
                    || ID_CANNONBALL_CANISTER.equals(heldCustomId)
                    || ID_CANNONBALL_INCENDIARY.equals(heldCustomId)) {
                event.setCancelled(true);
            }
        }

        // Allow Shift + Right-Click in the air (or on non-interactive blocks near cannon) while aiming!
        if (player.isSneaking() && (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK)) {
            CannonInstance clickedCannon = event.getClickedBlock() != null ? findCannonAt(event.getClickedBlock()) : null;
            if (clickedCannon != null) {
                event.setCancelled(true);
                handleAimToggle(player, clickedCannon);
                return;
            }
            if (event.getAction() == Action.RIGHT_CLICK_AIR) {
                CannonInstance nearby = findNearestAimableCannon(player);
                if (nearby != null && canToggleAimInAir(player, nearby, heldItem)) {
                    event.setCancelled(true);
                    handleAimToggle(player, nearby);
                    return;
                }
            } else if (event.getClickedBlock() != null && !event.getClickedBlock().getType().isInteractable()) {
                CannonInstance nearby = findNearestAimableCannon(player);
                if (nearby != null && isHoldingArtillerySightItem(player)) {
                    event.setCancelled(true);
                    handleAimToggle(player, nearby);
                    return;
                }
            }
        }

        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) {
            return;
        }

        CannonInstance cannon = findCannonAt(event.getClickedBlock());
        if (cannon == null) {
            return;
        }

        // Always cancel opening Dispenser GUI or toggling carriage trapdoors
        event.setCancelled(true);

        // Sneak + Right-Click on cannon -> Toggle Gunner Aiming Mode (Режим Навідника: ВІЛЬНИЙ / ФІКСОВАНИЙ)
        if (player.isSneaking()) {
            handleAimToggle(player, cannon);
            return;
        }

        if (cannon.stage == CannonStage.FUSE_LIT) {
            player.sendActionBar(Component.text("⚠ Ґнот вже горить! Відійдіть від казенної частини!", NamedTextColor.RED));
            return;
        }

        // Check what tool/material the gunner is holding
        boolean isRamrod = ID_CANNON_RAMROD.equals(heldCustomId);
        boolean isWetSponge = heldItem != null && (heldItem.getType() == Material.WET_SPONGE || heldItem.getType() == Material.WATER_BUCKET);
        boolean isPowder = ID_POWDER_CHARGE.equals(heldCustomId)
                || (heldItem != null && heldItem.getType() == Material.GUNPOWDER && heldCustomId == null);
        AmmoType ammoItem = AmmoType.fromCustomId(heldCustomId);
        boolean isIgniter = heldItem != null && (heldItem.getType() == Material.FLINT_AND_STEEL || heldItem.getType() == Material.FIRE_CHARGE && heldCustomId == null);

        switch (cannon.stage) {
            case FOULED -> {
                if (isRamrod || isWetSponge) {
                    swabBarrel(player, cannon);
                } else if (isPowder) {
                    attemptFouledPowderLoad(player, cannon, heldItem);
                } else {
                    player.sendMessage(Component.text("[Артилерія] ", NamedTextColor.RED)
                            .append(Component.text("У стволі залишились розпечені іскри та сажа! Спочатку прочистіть ствол ", NamedTextColor.GRAY))
                            .append(Component.text("Артилерійським Банником", NamedTextColor.AQUA))
                            .append(Component.text(" або ", NamedTextColor.GRAY))
                            .append(Component.text("Мокрою губкою", NamedTextColor.AQUA))
                            .append(Component.text(".", NamedTextColor.GRAY)));
                }
            }
            case CLEAN -> {
                if (isPowder) {
                    loadPowderCharge(player, cannon, heldItem);
                } else if (isRamrod) {
                    handleAimToggle(player, cannon);
                } else {
                    player.sendMessage(Component.text("[Артилерія] ", NamedTextColor.GOLD)
                            .append(Component.text("Ствол чистий. Зарядіть ", NamedTextColor.GRAY))
                            .append(Component.text("Картуз Чорного Пороху (1–3 шт.)", NamedTextColor.RED))
                            .append(Component.text(" або натисніть Shift+ПКМ для Режиму Навідника.", NamedTextColor.GRAY)));
                }
            }
            case POWDER_LOADED -> {
                if (isPowder) {
                    if (cannon.powderCharges < 3) {
                        loadPowderCharge(player, cannon, heldItem);
                    } else {
                        player.sendActionBar(Component.text("Камора повна (3/3 картузи)! Тепер утрамбуйте порох Банником.", NamedTextColor.YELLOW));
                    }
                } else if (isRamrod) {
                    ramPowderCharge(player, cannon);
                } else {
                    player.sendMessage(Component.text("[Артилерія] ", NamedTextColor.GOLD)
                            .append(Component.text("Порох засипано (" + cannon.powderCharges + "/3). Додайте ще пороху або утрамбуйте заряд ", NamedTextColor.GRAY))
                            .append(Component.text("Артилерійським Банником", NamedTextColor.AQUA))
                            .append(Component.text(".", NamedTextColor.GRAY)));
                }
            }
            case RAMMED -> {
                if (ammoItem != null) {
                    loadProjectile(player, cannon, heldItem, ammoItem);
                } else if (isRamrod) {
                    handleAimToggle(player, cannon);
                } else {
                    player.sendMessage(Component.text("[Артилерія] ", NamedTextColor.GOLD)
                            .append(Component.text("Порох утрамбовано! Зарядіть ", NamedTextColor.GRAY))
                            .append(Component.text("Чавунне Ядро", NamedTextColor.WHITE))
                            .append(Component.text(", ", NamedTextColor.GRAY))
                            .append(Component.text("Картеч", NamedTextColor.GRAY))
                            .append(Component.text(" або ", NamedTextColor.GRAY))
                            .append(Component.text("Запальне Ядро", NamedTextColor.GOLD))
                            .append(Component.text(".", NamedTextColor.GRAY)));
                }
            }
            case READY_TO_FIRE -> {
                if (isIgniter) {
                    igniteCannonFuse(player, cannon, heldItem);
                } else if (isRamrod) {
                    handleAimToggle(player, cannon);
                } else {
                    player.sendMessage(Component.text("[Артилерія] ", NamedTextColor.GOLD)
                            .append(Component.text("Бомбарда заряджена (" + cannon.loadedAmmo.displayName + ")! ", NamedTextColor.GREEN))
                            .append(Component.text("Shift+ПКМ — Режим Навідника (мишею), ПКМ Кресалом — ПІДПАЛИТИ ҐНОТ!", NamedTextColor.YELLOW)));
                }
            }
            default -> {
            }
        }
    }

    private void swabBarrel(Player player, CannonInstance cannon) {
        cannon.stage = CannonStage.CLEAN;
        cannon.powderCharges = 0;
        cannon.loadedAmmo = null;
        cannon.spawnOrUpdateHologram();

        Location loc = cannon.getMuzzleLocation();
        World world = loc.getWorld();
        if (world != null) {
            world.playSound(loc, Sound.BLOCK_FIRE_EXTINGUISH, 1.0f, 1.15f);
            world.playSound(loc, Sound.ITEM_BUCKET_FILL, 0.8f, 1.2f);
            world.spawnParticle(Particle.CLOUD, loc, 18, 0.25, 0.25, 0.25, 0.04);
            world.spawnParticle(Particle.SMOKE, loc, 12, 0.2, 0.2, 0.2, 0.02);
        }

        player.sendActionBar(Component.text("✔ Ствол прочищено від нагару та іскор! Готовий до заряджання пороху.", NamedTextColor.GREEN));
    }

    private void attemptFouledPowderLoad(Player player, CannonInstance cannon, ItemStack powderStack) {
        consumeOne(player, powderStack);
        double misfireProbability = NestoriumKeys.isOwner(player) ? MISFIRE_CHANCE_OWNER : MISFIRE_CHANCE_STANDARD;

        if (ThreadLocalRandom.current().nextDouble() < misfireProbability) {
            // Immediate hot-ember misfire at the breech!
            Location breechLoc = cannon.getBreechLocation();
            World world = breechLoc.getWorld();
            if (world != null) {
                world.playSound(breechLoc, Sound.ENTITY_GENERIC_EXPLODE, 1.4f, 1.35f);
                world.playSound(breechLoc, Sound.BLOCK_FIRE_EXTINGUISH, 1.2f, 0.7f);
                world.spawnParticle(Particle.EXPLOSION, breechLoc, 2, 0.2, 0.2, 0.2, 0.0);
                world.spawnParticle(Particle.FLAME, breechLoc, 35, 0.35, 0.35, 0.35, 0.08);
                world.spawnParticle(Particle.LARGE_SMOKE, breechLoc, 25, 0.4, 0.4, 0.4, 0.05);
            }

            Vector knockback = player.getLocation().toVector().subtract(breechLoc.toVector()).normalize().multiply(0.95).setY(0.38);
            player.setVelocity(knockback);
            player.setFireTicks(Math.max(player.getFireTicks(), 60));
            player.damage(5.0);

            cannon.stage = CannonStage.FOULED;
            cannon.powderCharges = 0;
            cannon.loadedAmmo = null;
            cannon.spawnOrUpdateHologram();

            player.sendMessage(Component.text("[Артилерія] ✖ ОСІЧКА-ВИБУХ! ", NamedTextColor.DARK_RED)
                    .append(Component.text("Тліючі вуглини в неочищеному стволі миттєво підірвали пороховий картуз у ваших руках!", NamedTextColor.RED)));
        } else {
            // Lucky survival: powder goes in, but warns the gunner
            cannon.stage = CannonStage.POWDER_LOADED;
            cannon.powderCharges = 1;
            cannon.spawnOrUpdateHologram();

            Location loc = cannon.coreLocation.clone().add(0.5, 0.5, 0.5);
            loc.getWorld().playSound(loc, Sound.BLOCK_SAND_PLACE, 1.0f, 0.8f);
            loc.getWorld().playSound(loc, Sound.BLOCK_CANDLE_EXTINGUISH, 1.0f, 0.6f);

            player.sendMessage(Component.text("[Артилерія] ⚠ Ризиковано! ", NamedTextColor.GOLD)
                    .append(Component.text("Ви засипали порох у гарячий ствол без чищення (1/3). Іскри ледве не спричинили вибух!", NamedTextColor.YELLOW)));
        }
    }

    private void loadPowderCharge(Player player, CannonInstance cannon, ItemStack powderStack) {
        consumeOne(player, powderStack);
        cannon.powderCharges = Math.min(3, cannon.powderCharges + 1);
        cannon.stage = CannonStage.POWDER_LOADED;
        cannon.spawnOrUpdateHologram();

        Location loc = cannon.coreLocation.clone().add(0.5, 0.5, 0.5);
        World world = loc.getWorld();
        if (world != null) {
            world.playSound(loc, Sound.BLOCK_SAND_PLACE, 1.0f, 0.9f + (0.15f * cannon.powderCharges));
            world.spawnParticle(Particle.SMOKE, cannon.getMuzzleLocation(), 6, 0.15, 0.15, 0.15, 0.01);
        }

        double speed = cannon.getMuzzleSpeed();
        double range = estimateBallisticRange(cannon.type, speed, cannon.pitchDegrees);
        player.sendActionBar(Component.text("Засипано пороховий заряд: ", NamedTextColor.YELLOW)
                .append(Component.text(cannon.powderCharges + "/3", NamedTextColor.RED))
                .append(Component.text(String.format(Locale.US, " (Швидкість: %.1f | Дальність: ~%.0f м)", speed, range), NamedTextColor.GRAY)));
    }

    private void ramPowderCharge(Player player, CannonInstance cannon) {
        cannon.stage = CannonStage.RAMMED;
        cannon.spawnOrUpdateHologram();

        Location loc = cannon.coreLocation.clone().add(0.5, 0.5, 0.5);
        World world = loc.getWorld();
        if (world != null) {
            world.playSound(loc, Sound.BLOCK_PISTON_CONTRACT, 1.0f, 0.75f);
            world.playSound(loc, Sound.BLOCK_ANVIL_STEP, 0.9f, 1.1f);
            world.spawnParticle(Particle.CRIT, cannon.getMuzzleLocation(), 10, 0.15, 0.15, 0.15, 0.03);
        }

        player.sendActionBar(Component.text("✔ Пороховий заряд (" + cannon.powderCharges + "/3) щільно утрамбовано! Тепер зарядіть ядро.", NamedTextColor.AQUA));
    }

    private void loadProjectile(Player player, CannonInstance cannon, ItemStack ammoStack, AmmoType ammoType) {
        consumeOne(player, ammoStack);
        cannon.loadedAmmo = ammoType;
        cannon.stage = CannonStage.READY_TO_FIRE;
        cannon.spawnOrUpdateHologram();

        Location loc = cannon.coreLocation.clone().add(0.5, 0.5, 0.5);
        World world = loc.getWorld();
        if (world != null) {
            world.playSound(loc, Sound.BLOCK_ANVIL_LAND, 0.65f, 0.65f);
            world.playSound(loc, Sound.ITEM_ARMOR_EQUIP_IRON, 1.0f, 0.8f);
            world.spawnParticle(Particle.SMOKE, cannon.getMuzzleLocation(), 8, 0.15, 0.15, 0.15, 0.02);
        }

        double range = estimateBallisticRange(cannon.type, cannon.getMuzzleSpeed(), cannon.pitchDegrees);
        player.sendActionBar(Component.text("✔ Заряджено: ", NamedTextColor.GREEN)
                .append(Component.text(ammoType.displayName, ammoType.color))
                .append(Component.text(String.format(Locale.US, " | Кут: %+.0f° | Орієнтовна дальність: ~%.0f м", cannon.pitchDegrees, range), NamedTextColor.YELLOW)));
    }

    private void handleAimToggle(Player player, CannonInstance cannon) {
        if (cannon.stage == CannonStage.FUSE_LIT) {
            player.sendActionBar(Component.text("⚠ Ґнот вже горить! Неможливо змінити приціл!", NamedTextColor.RED));
            return;
        }
        UUID playerId = player.getUniqueId();
        if (cannon.activeGunnerId == null || !cannon.activeGunnerId.equals(playerId)) {
            cannon.activeGunnerId = playerId;
            cannon.aimLocked = false;
            cannon.alignToPlayerLook(player);
        } else {
            cannon.aimLocked = !cannon.aimLocked;
            if (!cannon.aimLocked) {
                cannon.alignToPlayerLook(player);
            }
        }

        cannon.spawnOrUpdateHologram();

        Location loc = cannon.coreLocation.clone().add(0.5, 0.5, 0.5);
        World world = loc.getWorld();
        if (world != null) {
            world.playSound(loc, Sound.BLOCK_DISPENSER_DISPENSE, 0.9f, cannon.aimLocked ? 0.75f : 1.25f);
            world.playSound(loc, Sound.ITEM_SPYGLASS_USE, 1.0f, cannon.aimLocked ? 0.85f : 1.15f);
            world.playSound(loc, Sound.BLOCK_IRON_TRAPDOOR_OPEN, 0.65f, 1.05f);
            renderBallisticPreviewForGunner(cannon, world, player);
        }

        if (cannon.aimLocked) {
            player.sendMessage(Component.text("[Артилерія] 🔒 ", NamedTextColor.GOLD)
                    .append(Component.text("Приціл зафіксовано (Кути збережено для залпу: ", NamedTextColor.GREEN))
                    .append(Component.text(String.format(Locale.US, "%+.1f° / %.0f°", cannon.pitchDegrees, cannon.yawDegrees), NamedTextColor.WHITE))
                    .append(Component.text("). Shift+ПКМ по повітрю — розблокувати, ПКМ Кресалом — постріл!", NamedTextColor.YELLOW)));
        } else {
            player.sendMessage(Component.text("[Артилерія] 🎯 ", NamedTextColor.GOLD)
                    .append(Component.text("Вільне наведення мишею (Приціл рухається за поглядом). ", NamedTextColor.AQUA))
                    .append(Component.text("Наведіть коло влучання та натисніть Shift+ПКМ прямо по повітрю для фіксації!", NamedTextColor.GRAY)));
        }
    }

    private void igniteCannonFuse(Player player, CannonInstance cannon, ItemStack igniter) {
        // If aim is not locked, automatically align yaw/pitch to the gunner's current look vector before firing
        if (!cannon.aimLocked) {
            cannon.alignToPlayerLook(player);
            cannon.aimLocked = true;
        }
        cannon.activeGunnerId = player.getUniqueId();
        cannon.stage = CannonStage.FUSE_LIT;
        cannon.fuseTicksRemaining = FUSE_DURATION_TICKS;
        cannon.lastGunnerUuid = player.getUniqueId();
        cannon.spawnOrUpdateHologram();

        Location breech = cannon.getBreechLocation();
        World world = breech.getWorld();
        if (world != null) {
            world.playSound(breech, Sound.ITEM_FLINTANDSTEEL_USE, 1.2f, 1.0f);
            world.playSound(breech, Sound.ENTITY_TNT_PRIMED, 1.4f, 1.15f);
            world.spawnParticle(Particle.FLAME, breech, 15, 0.12, 0.12, 0.12, 0.03);
            world.spawnParticle(Particle.LAVA, breech, 6, 0.1, 0.1, 0.1, 0.0);
        }

        player.sendActionBar(Component.text("🔥 ҐНОТ ПІДПАЛЕНО! Постріл через 2.5 секунди — відійдіть від казенника!", NamedTextColor.RED));
    }

    // =========================================================================
    // SIMULATION LOOP: FUSES, LIVE AIMING, TRAJECTORY ARC & BALLISTICS
    // =========================================================================

    private void tickSimulation() {
        tickCounter++;

        // 1. Tick active cannons (fuses, live mouse aiming, ballistic trajectory preview & fouling smoke)
        for (CannonInstance cannon : cannonsByCore.values()) {
            World world = Bukkit.getWorld(cannon.worldId);
            if (world == null || !world.isChunkLoaded(cannon.coreLocation.getBlockX() >> 4, cannon.coreLocation.getBlockZ() >> 4)) {
                continue;
            }

            Player activeGunner = resolveActiveGunner(cannon, world);
            if (activeGunner != null && cannon.stage != CannonStage.FUSE_LIT) {
                if (!cannon.aimLocked) {
                    double prevPitch = cannon.pitchDegrees;
                    float prevYaw = cannon.yawDegrees;
                    cannon.alignToPlayerLook(activeGunner);
                    if (tickCounter % 6 == 0 && (Math.abs(prevPitch - cannon.pitchDegrees) > 1.0 || Math.abs(wrapDegrees(prevYaw - cannon.yawDegrees)) > 1.8f)) {
                        activeGunner.playSound(cannon.coreLocation.clone().add(0.5, 0.5, 0.5), Sound.BLOCK_DISPENSER_FAIL, 0.2f, 1.65f);
                    }
                    if (tickCounter % 4 == 0) {
                        cannon.spawnOrUpdateHologram();
                    }
                }

                // Every 2 ticks: simulate exact trajectory, draw dotted flight arc + 1.4m landing ring + live ActionBar
                if (tickCounter % 2 == 0) {
                    renderBallisticPreviewForGunner(cannon, world, activeGunner);
                }
            }

            if (cannon.stage == CannonStage.FUSE_LIT) {
                Location fuseSpot = cannon.coreLocation.clone().add(0.5, 1.05, 0.5);
                world.spawnParticle(Particle.SMOKE, fuseSpot, 4, 0.06, 0.08, 0.06, 0.015);
                world.spawnParticle(Particle.FLAME, fuseSpot, 2, 0.04, 0.04, 0.04, 0.01);
                if (cannon.fuseTicksRemaining % 5 == 0) {
                    world.playSound(fuseSpot, Sound.BLOCK_CANDLE_EXTINGUISH, 0.9f, 1.5f);
                    world.spawnParticle(Particle.LAVA, fuseSpot, 2, 0.05, 0.05, 0.05, 0.0);
                    cannon.spawnOrUpdateHologram();
                }

                cannon.fuseTicksRemaining--;
                if (cannon.fuseTicksRemaining <= 0) {
                    fireCannon(cannon, world);
                }
            } else if (cannon.stage == CannonStage.FOULED && tickCounter % 15 == 0) {
                Location muzzle = cannon.getMuzzleLocation();
                world.spawnParticle(Particle.SMOKE, muzzle, 3, 0.12, 0.12, 0.12, 0.01);
                if (tickCounter % 45 == 0) {
                    world.spawnParticle(Particle.FLAME, muzzle, 1, 0.08, 0.08, 0.08, 0.005);
                }
            }
        }

        // 2. Tick active ballistic projectiles
        if (!activeProjectiles.isEmpty()) {
            List<CannonProjectile> spawnedSubProjectiles = new ArrayList<>();
            Iterator<CannonProjectile> iterator = activeProjectiles.iterator();
            while (iterator.hasNext()) {
                CannonProjectile proj = iterator.next();
                if (!proj.tick(spawnedSubProjectiles)) {
                    proj.cleanupDisplay();
                    iterator.remove();
                }
            }
            if (!spawnedSubProjectiles.isEmpty()) {
                activeProjectiles.addAll(spawnedSubProjectiles);
            }
        }
    }

    private Player resolveActiveGunner(CannonInstance cannon, World world) {
        Location center = cannon.coreLocation.clone().add(0.5, 0.5, 0.5);
        double maxDistSq = GUNNER_AIM_RANGE_BLOCKS * GUNNER_AIM_RANGE_BLOCKS;

        if (cannon.activeGunnerId != null) {
            Player assigned = Bukkit.getPlayer(cannon.activeGunnerId);
            if (assigned != null && assigned.isOnline() && !assigned.isDead()
                    && assigned.getWorld().equals(world)
                    && assigned.getLocation().distanceSquared(center) <= maxDistSq) {
                return assigned;
            }
            if (assigned == null || !assigned.isOnline() || !assigned.getWorld().equals(world)
                    || assigned.getLocation().distanceSquared(center) > (GUNNER_AIM_RANGE_BLOCKS + 1.5) * (GUNNER_AIM_RANGE_BLOCKS + 1.5)) {
                cannon.activeGunnerId = null;
            }
        }

        // Automatically preview trajectory for any player within 4.5 blocks holding artillery items or flint & steel
        Player closestCandidate = null;
        double closestDistSq = maxDistSq;
        for (Player candidate : world.getPlayers()) {
            if (candidate.isDead()) {
                continue;
            }
            double distSq = candidate.getLocation().distanceSquared(center);
            if (distSq <= closestDistSq && isHoldingArtillerySightItem(candidate)) {
                closestDistSq = distSq;
                closestCandidate = candidate;
            }
        }
        if (closestCandidate != null) {
            cannon.activeGunnerId = closestCandidate.getUniqueId();
        }
        return closestCandidate;
    }

    private CannonInstance findNearestAimableCannon(Player player) {
        if (player == null || player.getWorld() == null) {
            return null;
        }
        UUID worldId = player.getWorld().getUID();
        UUID playerId = player.getUniqueId();
        Location playerLoc = player.getLocation();
        double maxDistSq = (GUNNER_AIM_RANGE_BLOCKS + 0.5) * (GUNNER_AIM_RANGE_BLOCKS + 0.5);

        CannonInstance ownedActive = null;
        double ownedDistSq = maxDistSq;
        CannonInstance closestAny = null;
        double closestAnyDistSq = maxDistSq;

        for (CannonInstance cannon : cannonsByCore.values()) {
            if (!cannon.worldId.equals(worldId) || cannon.stage == CannonStage.FUSE_LIT) {
                continue;
            }
            Location center = cannon.coreLocation.clone().add(0.5, 0.5, 0.5);
            double distSq = center.distanceSquared(playerLoc);
            if (distSq > maxDistSq) {
                continue;
            }
            if (playerId.equals(cannon.activeGunnerId) && distSq <= ownedDistSq) {
                ownedDistSq = distSq;
                ownedActive = cannon;
            }
            if (distSq <= closestAnyDistSq) {
                closestAnyDistSq = distSq;
                closestAny = cannon;
            }
        }
        return ownedActive != null ? ownedActive : closestAny;
    }

    private boolean canToggleAimInAir(Player player, CannonInstance cannon, ItemStack heldItem) {
        if (isHoldingArtillerySightItem(player)) {
            return true;
        }
        if (heldItem == null || heldItem.getType().isAir()) {
            return true;
        }
        return player.getUniqueId().equals(cannon.activeGunnerId) && !heldItem.getType().isEdible();
    }

    private boolean isHoldingArtillerySightItem(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        if (isArtilleryOrIgniter(main)) {
            return true;
        }
        ItemStack off = player.getInventory().getItemInOffHand();
        return isArtilleryOrIgniter(off);
    }

    private boolean isArtilleryOrIgniter(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        if (item.getType() == Material.FLINT_AND_STEEL) {
            return true;
        }
        String customId = getCustomItemId(item);
        return ID_CANNON_RAMROD.equals(customId)
                || ID_POWDER_CHARGE.equals(customId)
                || ID_CANNONBALL_IRON.equals(customId)
                || ID_CANNONBALL_CANISTER.equals(customId)
                || ID_CANNONBALL_INCENDIARY.equals(customId);
    }

    private void renderBallisticPreviewForGunner(CannonInstance cannon, World world, Player gunner) {
        BallisticPrediction prediction = simulateBallisticTrajectory(cannon, world, gunner);

        // 1. Render dotted trajectory arc of particles visible to the gunner
        for (int i = 0; i < prediction.arcPoints.size(); i++) {
            Location pt = prediction.arcPoints.get(i);
            gunner.spawnParticle(Particle.CRIT, pt, 1, 0.0, 0.0, 0.0, 0.0);
            if (i % 2 == 0) {
                gunner.spawnParticle(Particle.END_ROD, pt, 1, 0.0, 0.0, 0.0, 0.0);
            }
        }

        // 2. Render glowing 1.4-meter target landing ring (12 points in a circle using FLAME / WAX_ON)
        Location hit = prediction.hitLocation;
        BlockFace face = prediction.hitFace;
        double radius = 1.4;
        int ringPoints = 12;

        for (int i = 0; i < ringPoints; i++) {
            double angle = (Math.PI * 2.0 * i) / ringPoints;
            double cos = Math.cos(angle) * radius;
            double sin = Math.sin(angle) * radius;

            Location ringPt;
            if (face != null && (face == BlockFace.NORTH || face == BlockFace.SOUTH)) {
                ringPt = hit.clone().add(cos, sin, face.getModZ() * 0.08);
            } else if (face != null && (face == BlockFace.EAST || face == BlockFace.WEST)) {
                ringPt = hit.clone().add(face.getModX() * 0.08, sin, cos);
            } else {
                ringPt = hit.clone().add(cos, 0.08, sin);
            }

            gunner.spawnParticle(Particle.FLAME, ringPt, 1, 0.0, 0.0, 0.0, 0.0);
            if (i % 2 == 0) {
                gunner.spawnParticle(Particle.WAX_ON, ringPt, 1, 0.0, 0.0, 0.0, 0.0);
            }
        }
        // Center bullseye marker
        gunner.spawnParticle(Particle.FLAME, hit.clone().add(0, 0.1, 0), 2, 0.05, 0.05, 0.05, 0.005);

        // 3. Rich live ActionBar readout to the gunner
        String modeLabel = cannon.aimLocked ? "ФІКС" : "ВІЛЬНИЙ";
        NamedTextColor modeColor = cannon.aimLocked ? NamedTextColor.GREEN : NamedTextColor.AQUA;

        Component actionBar = Component.text("🎯 Приціл [", NamedTextColor.GOLD)
                .append(Component.text(modeLabel, modeColor).decoration(TextDecoration.BOLD, true))
                .append(Component.text("]: ", NamedTextColor.GOLD))
                .append(Component.text(String.format(Locale.US, "Дистанція %.0fм", prediction.distanceMeters), NamedTextColor.YELLOW))
                .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                .append(Component.text(String.format(Locale.US, "Кут %+.1f°", cannon.pitchDegrees), NamedTextColor.AQUA))
                .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                .append(Component.text(String.format(Locale.US, "Точка удару: X:%d Y:%d Z:%d",
                        hit.getBlockX(), hit.getBlockY(), hit.getBlockZ()), NamedTextColor.WHITE))
                .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                .append(Component.text(cannon.aimLocked ? "[Shift+ПКМ повітр.] Навести" : "[Shift+ПКМ повітр.] Зафіксувати", NamedTextColor.GREEN))
                .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                .append(Component.text("[Кресало] Постріл", NamedTextColor.RED));

        gunner.sendActionBar(actionBar);
    }

    private BallisticPrediction simulateBallisticTrajectory(CannonInstance cannon, World world, Player gunner) {
        Location pos = cannon.getMuzzleLocation();
        Location start = pos.clone();
        double speed = cannon.getMuzzleSpeed();
        if (NestoriumKeys.isOwner(gunner)) {
            speed *= 1.08;
        }
        Vector vel = cannon.getAimVector().multiply(speed);
        List<Location> arcPoints = new ArrayList<>(48);
        Location hitLocation = pos.clone();
        BlockFace hitFace = BlockFace.UP;

        for (int step = 1; step <= 140; step++) {
            double stepLen = vel.length();
            if (stepLen < 0.02) {
                hitLocation = pos.clone();
                break;
            }

            if (world.isChunkLoaded(pos.getBlockX() >> 4, pos.getBlockZ() >> 4)) {
                RayTraceResult blockHit = world.rayTraceBlocks(
                        pos,
                        vel.clone().normalize(),
                        stepLen,
                        FluidCollisionMode.ALWAYS,
                        true
                );
                if (blockHit != null && blockHit.getHitBlock() != null) {
                    if (!(step <= 4 && findCannonAt(blockHit.getHitBlock()) != null)) {
                        hitLocation = blockHit.getHitPosition().toLocation(world);
                        if (blockHit.getHitBlockFace() != null) {
                            hitFace = blockHit.getHitBlockFace();
                        }
                        arcPoints.add(hitLocation.clone());
                        break;
                    }
                }
            }

            pos.add(vel);
            vel.multiply(AIR_DRAG);
            vel.setY(vel.getY() - cannon.type.gravity);

            if (step % 3 == 0) {
                arcPoints.add(pos.clone());
            }
            hitLocation = pos.clone();

            if (pos.getY() < world.getMinHeight()) {
                break;
            }
        }

        double distanceMeters = start.distance(hitLocation);
        return new BallisticPrediction(arcPoints, hitLocation, hitFace, distanceMeters);
    }

    private record BallisticPrediction(
            List<Location> arcPoints,
            Location hitLocation,
            BlockFace hitFace,
            double distanceMeters
    ) {
    }

    private void fireCannon(CannonInstance cannon, World world) {
        Location muzzle = cannon.getMuzzleLocation();
        Vector aimDir = cannon.getAimVector();
        double baseSpeed = cannon.getMuzzleSpeed();
        AmmoType ammo = cannon.loadedAmmo != null ? cannon.loadedAmmo : AmmoType.IRON;
        int charges = Math.max(1, cannon.powderCharges);
        UUID gunnerUuid = cannon.lastGunnerUuid;
        Player gunner = gunnerUuid != null ? Bukkit.getPlayer(gunnerUuid) : null;
        boolean ownerShot = NestoriumKeys.isOwner(gunner);

        final double muzzleSpeed = ownerShot ? baseSpeed * 1.08 : baseSpeed;
        final CannonType cannonType = cannon.type;

        // Breech recoil pushback & ear-ringing for anyone standing directly behind the breech
        applyBreechRecoilAndConcussion(cannon, world);

        if (cannonType == CannonType.RIBAULT) {
            // Cascading 5-barrel volley fired at 3-tick intervals in a horizontal fan
            double[] fanAnglesDeg = new double[]{-4.5, -2.25, 0.0, 2.25, 4.5};
            for (int barrelIdx = 0; barrelIdx < fanAnglesDeg.length; barrelIdx++) {
                final double yawRadOffset = Math.toRadians(fanAnglesDeg[barrelIdx]);
                final long delayTicks = barrelIdx * 3L;
                Runnable fireBarrelTask = () -> {
                    Vector barrelDir = rotateHorizontal(aimDir, yawRadOffset);
                    emitMuzzleBlast(world, muzzle, barrelDir, 0.72f);
                    if (ammo == AmmoType.CANISTER) {
                        // 5 barrels * 12 pellets = 60 shrapnel pellets across the firing arc
                        for (int p = 0; p < 12; p++) {
                            Vector spread = randomConeOffset(barrelDir, ownerShot ? 0.095 : 0.145);
                            double pelletSpeed = muzzleSpeed * (0.95 + ThreadLocalRandom.current().nextDouble() * 0.25);
                            activeProjectiles.add(new CannonProjectile(
                                    world,
                                    muzzle.clone(),
                                    spread.multiply(pelletSpeed),
                                    CannonType.RIBAULT,
                                    AmmoType.CANISTER,
                                    charges,
                                    gunnerUuid,
                                    false
                            ));
                        }
                    } else {
                        activeProjectiles.add(new CannonProjectile(
                                world,
                                muzzle.clone(),
                                barrelDir.clone().multiply(muzzleSpeed),
                                CannonType.RIBAULT,
                                ammo,
                                charges,
                                gunnerUuid,
                                false
                        ));
                    }
                };
                if (delayTicks == 0L) {
                    fireBarrelTask.run();
                } else {
                    Bukkit.getScheduler().runTaskLater(plugin, fireBarrelTask, delayTicks);
                }
            }
        } else {
            emitMuzzleBlast(world, muzzle, aimDir, 1.0f);
            if (ammo == AmmoType.CANISTER) {
                for (int i = 0; i < CANISTER_PELLET_COUNT; i++) {
                    Vector spread = randomConeOffset(aimDir, ownerShot ? 0.085 : 0.135);
                    double pelletSpeed = muzzleSpeed * (0.95 + ThreadLocalRandom.current().nextDouble() * 0.25);
                    activeProjectiles.add(new CannonProjectile(
                            world,
                            muzzle.clone(),
                            spread.multiply(pelletSpeed),
                            cannonType,
                            AmmoType.CANISTER,
                            charges,
                            gunnerUuid,
                            false
                    ));
                }
            } else {
                activeProjectiles.add(new CannonProjectile(
                        world,
                        muzzle.clone(),
                        aimDir.clone().multiply(muzzleSpeed),
                        cannonType,
                        ammo,
                        charges,
                        gunnerUuid,
                        false
                ));
            }
        }

        // Transition cannon state to FOULED
        cannon.stage = CannonStage.FOULED;
        cannon.powderCharges = 0;
        cannon.loadedAmmo = null;
        cannon.fuseTicksRemaining = 0;
        cannon.spawnOrUpdateHologram();
    }

    private void emitMuzzleBlast(World world, Location muzzle, Vector aimDir, float volumeScale) {
        world.playSound(muzzle, Sound.ENTITY_GENERIC_EXPLODE, 3.2f * volumeScale, 0.55f);
        world.playSound(muzzle, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 2.5f * volumeScale, 0.75f);
        if (volumeScale >= 0.9f) {
            world.playSound(muzzle, Sound.ENTITY_WARDEN_SONIC_BOOM, 1.4f, 0.6f);
        }
        world.spawnParticle(Particle.EXPLOSION, muzzle, 2, 0.25, 0.25, 0.25, 0.0);
        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, muzzle.clone().add(aimDir.clone().multiply(0.8)), (int) (45 * volumeScale), 0.45, 0.35, 0.45, 0.06);
        world.spawnParticle(Particle.LARGE_SMOKE, muzzle.clone().add(aimDir.clone().multiply(0.6)), (int) (35 * volumeScale), 0.35, 0.3, 0.35, 0.08);
        world.spawnParticle(Particle.FLAME, muzzle, (int) (40 * volumeScale), 0.25, 0.25, 0.25, 0.14);
        world.spawnParticle(Particle.LAVA, muzzle, (int) (16 * volumeScale), 0.2, 0.2, 0.2, 0.0);
    }

    private static Vector rotateHorizontal(Vector dir, double radians) {
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double nx = dir.getX() * cos - dir.getZ() * sin;
        double nz = dir.getX() * sin + dir.getZ() * cos;
        return new Vector(nx, dir.getY(), nz).normalize();
    }

    private void applyBreechRecoilAndConcussion(CannonInstance cannon, World world) {
        Location breechSpot = cannon.getBreechLocation();
        Vector backwardDir = cannon.getAimVector().setY(0).normalize().multiply(-1.0);

        for (Entity entity : world.getNearbyEntities(breechSpot, 2.6, 2.2, 2.6)) {
            if (!(entity instanceof LivingEntity living)) {
                continue;
            }
            Vector toEntity = living.getLocation().toVector().subtract(cannon.coreLocation.toVector().add(new Vector(0.5, 0.5, 0.5)));
            boolean directlyBehind = toEntity.normalize().dot(backwardDir) > 0.45 && toEntity.lengthSquared() < 5.0;

            if (directlyBehind) {
                Vector recoilPush = backwardDir.clone().multiply(1.35).setY(0.35);
                living.setVelocity(living.getVelocity().add(recoilPush));
                if (living instanceof Player player) {
                    if (!NestoriumKeys.isOwner(player)) {
                        living.damage(3.5);
                        player.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 100, 0, false, false, true));
                        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1, false, false, true));
                    }
                    player.sendActionBar(Component.text("💥 Віддача казенника відкинула вас назад! В ушах дзвенить від грому!", NamedTextColor.RED));
                } else {
                    living.damage(6.0);
                }
            } else if (living instanceof Player player && !NestoriumKeys.isOwner(player)) {
                // Mild ear-ringing for nearby crew
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 0, false, false, true));
            }
        }
    }

    // =========================================================================
    // BALLISTIC PROJECTILE & IMPACT PHYSICS
    // =========================================================================

    private final class CannonProjectile {
        private final World world;
        private Location position;
        private Vector velocity;
        private final CannonType cannonType;
        private final AmmoType ammoType;
        private final int powderCharges;
        private final UUID shooterUuid;
        private final boolean secondaryEmber;
        private int ticksLived = 0;
        private int remainingPenetration;
        private ItemDisplay visualDisplay;

        private CannonProjectile(
                World world,
                Location startPos,
                Vector initialVelocity,
                CannonType cannonType,
                AmmoType ammoType,
                int powderCharges,
                UUID shooterUuid,
                boolean secondaryEmber
        ) {
            this.world = world;
            this.position = startPos;
            this.velocity = initialVelocity;
            this.cannonType = cannonType != null ? cannonType : CannonType.BOMBARD;
            this.ammoType = ammoType;
            this.powderCharges = powderCharges;
            this.shooterUuid = shooterUuid;
            this.secondaryEmber = secondaryEmber;
            this.remainingPenetration = switch (ammoType) {
                case IRON -> (this.cannonType == CannonType.CULVERIN ? 4 : 2)
                        + powderCharges * (this.cannonType == CannonType.CULVERIN ? 3 : 2);
                case CANISTER -> 1;
                case INCENDIARY -> 1;
            };
            spawnVisualDisplay();
        }

        private void spawnVisualDisplay() {
            if (ammoType == AmmoType.CANISTER && !secondaryEmber) {
                // Canister shrapnel uses high-density particle tracers for performance with 18 pellets
                return;
            }
            try {
                this.visualDisplay = world.spawn(position, ItemDisplay.class, display -> {
                    Material displayMat = secondaryEmber
                            ? Material.MAGMA_BLOCK
                            : (ammoType == AmmoType.INCENDIARY ? Material.MAGMA_BLOCK : Material.POLISHED_BLACKSTONE);
                    display.setItemStack(new ItemStack(displayMat));
                    display.setBillboard(Display.Billboard.FIXED);
                    display.setTeleportDuration(1);
                    float scale = secondaryEmber ? 0.28f : 0.55f;
                    display.setTransformation(new Transformation(
                            new Vector3f(0f, 0f, 0f),
                            new AxisAngle4f(0f, 0f, 1f, 0f),
                            new Vector3f(scale, scale, scale),
                            new AxisAngle4f(0f, 0f, 1f, 0f)
                    ));
                    if (ammoType == AmmoType.INCENDIARY || secondaryEmber) {
                        display.setGlowing(true);
                        display.setGlowColorOverride(Color.ORANGE);
                    }
                });
            } catch (Exception ignored) {
                this.visualDisplay = null;
            }
        }

        private boolean tick(List<CannonProjectile> subProjectilesOut) {
            ticksLived++;
            int maxLifetime = secondaryEmber ? 65 : (ammoType == AmmoType.CANISTER ? 45 : 240);
            if (ticksLived > maxLifetime || position.getY() < world.getMinHeight() - 8) {
                return false;
            }
            if (!world.isChunkLoaded(position.getBlockX() >> 4, position.getBlockZ() >> 4)) {
                return false;
            }

            // Spawn in-flight ballistic trail particles
            spawnTrailParticles();

            double stepLength = velocity.length();
            if (stepLength < 0.02) {
                onImpact(position, null, null, subProjectilesOut);
                return false;
            }

            Vector dir = velocity.clone().normalize();

            // 1. Check entity collision along the segment
            RayTraceResult entityHit = world.rayTraceEntities(
                    position,
                    dir,
                    stepLength,
                    ammoType == AmmoType.CANISTER ? 0.35 : 0.45,
                    entity -> entity instanceof LivingEntity && !entity.isDead()
            );

            // 2. Check block collision along the segment
            RayTraceResult blockHit = world.rayTraceBlocks(
                    position,
                    dir,
                    stepLength,
                    FluidCollisionMode.NEVER,
                    true
            );

            if (entityHit != null && entityHit.getHitEntity() instanceof LivingEntity hitLiving) {
                double entityDist = entityHit.getHitPosition().distance(position.toVector());
                double blockDist = blockHit != null ? blockHit.getHitPosition().distance(position.toVector()) : Double.MAX_VALUE;
                if (entityDist <= blockDist) {
                    Location impactLoc = entityHit.getHitPosition().toLocation(world);
                    handleEntityHit(hitLiving, impactLoc, subProjectilesOut);
                    if (ammoType == AmmoType.IRON && remainingPenetration > 2) {
                        remainingPenetration -= 2;
                        velocity.multiply(0.75);
                    } else {
                        return false;
                    }
                }
            }

            if (blockHit != null && blockHit.getHitBlock() != null) {
                Block hitBlock = blockHit.getHitBlock();
                Location hitLoc = blockHit.getHitPosition().toLocation(world);

                // Ignore the firing cannon's own blocks during the first 4 ticks
                if (ticksLived <= 4 && findCannonAt(hitBlock) != null) {
                    advancePosition();
                    return true;
                }

                // Iron solid shot penetrates weaker blocks (glass, wood, fences, cobble)
                if (ammoType == AmmoType.IRON && !secondaryEmber && canPenetrateBlock(hitBlock)) {
                    penetrateWeakBlock(hitBlock, hitLoc);
                    if (remainingPenetration > 0 && velocity.lengthSquared() > 0.25) {
                        advancePosition();
                        return true;
                    }
                }

                onImpact(hitLoc, hitBlock, null, subProjectilesOut);
                return false;
            }

            advancePosition();
            return true;
        }

        private void advancePosition() {
            position.add(velocity);
            // Apply realistic gravity & air drag
            double drag = ammoType == AmmoType.CANISTER ? 0.965 : AIR_DRAG;
            double grav = secondaryEmber ? 0.055 : (ammoType == AmmoType.CANISTER ? 0.025 : cannonType.gravity);
            velocity.multiply(drag);
            velocity.setY(velocity.getY() - grav);

            if (visualDisplay != null && visualDisplay.isValid()) {
                visualDisplay.teleport(position);
            }
        }

        private void spawnTrailParticles() {
            if (secondaryEmber) {
                world.spawnParticle(Particle.FLAME, position, 2, 0.05, 0.05, 0.05, 0.01);
                world.spawnParticle(Particle.SMOKE, position, 1, 0.04, 0.04, 0.04, 0.01);
                return;
            }
            switch (ammoType) {
                case IRON -> {
                    world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, position, 2, 0.06, 0.06, 0.06, 0.008);
                    world.spawnParticle(Particle.CRIT, position, 2, 0.05, 0.05, 0.05, 0.01);
                }
                case CANISTER -> {
                    world.spawnParticle(Particle.CRIT, position, 1, 0.02, 0.02, 0.02, 0.0);
                    if (ticksLived % 2 == 0) {
                        world.spawnParticle(Particle.SMOKE, position, 1, 0.02, 0.02, 0.02, 0.005);
                    }
                }
                case INCENDIARY -> {
                    world.spawnParticle(Particle.FLAME, position, 5, 0.12, 0.12, 0.12, 0.02);
                    world.spawnParticle(Particle.LARGE_SMOKE, position, 3, 0.1, 0.1, 0.1, 0.01);
                    world.spawnParticle(Particle.LAVA, position, 1, 0.05, 0.05, 0.05, 0.0);
                }
            }
        }

        private boolean canPenetrateBlock(Block block) {
            if (remainingPenetration <= 0 || findCannonAt(block) != null) {
                return false;
            }
            Material type = block.getType();
            String name = type.name();
            if (type == Material.BEDROCK || type == Material.OBSIDIAN || type == Material.CRYING_OBSIDIAN
                    || type == Material.REINFORCED_DEEPSLATE || type == Material.BARRIER) {
                return false;
            }
            return name.contains("GLASS")
                    || name.contains("PLANKS")
                    || name.contains("FENCE")
                    || name.contains("DOOR")
                    || name.contains("TRAPDOOR")
                    || name.contains("LOG")
                    || name.contains("WOOD")
                    || name.contains("LEAVES")
                    || name.contains("COBBLESTONE")
                    || name.contains("SANDSTONE")
                    || name.contains("WALL") && !name.contains("OBSIDIAN");
        }

        private void penetrateWeakBlock(Block block, Location hitLoc) {
            BlockData oldData = block.getBlockData();
            String name = block.getType().name();
            int cost = (name.contains("COBBLESTONE") || name.contains("WALL") || name.contains("LOG")) ? 2 : 1;
            remainingPenetration -= cost;

            world.spawnParticle(Particle.BLOCK, hitLoc, 28, 0.3, 0.3, 0.3, 0.15, oldData);
            world.playSound(hitLoc, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 0.9f, 0.8f);
            block.breakNaturally();

            velocity.multiply(cost == 2 ? 0.65 : 0.82);
        }

        private void handleEntityHit(LivingEntity target, Location impactLoc, List<CannonProjectile> subProjectilesOut) {
            Player shooter = shooterUuid != null ? Bukkit.getPlayer(shooterUuid) : null;

            if (ammoType == AmmoType.CANISTER) {
                // Canister shreds unarmored targets and knocks back heavy targets
                double armorPoints = getArmorPoints(target);
                double damage = armorPoints <= 4.0 ? 11.5 : (armorPoints <= 12.0 ? 7.5 : 4.5);
                target.setNoDamageTicks(0);
                if (shooter != null) {
                    target.damage(damage, shooter);
                } else {
                    target.damage(damage);
                }

                Vector kb = velocity.clone().normalize().multiply(armorPoints > 10.0 ? 1.15 : 0.75).setY(0.25);
                target.setVelocity(target.getVelocity().add(kb));
                world.spawnParticle(Particle.CRIT, impactLoc, 10, 0.15, 0.15, 0.15, 0.1);
                world.playSound(impactLoc, Sound.ENTITY_ARROW_HIT_PLAYER, 0.8f, 0.7f);
            } else {
                onImpact(impactLoc, null, target, subProjectilesOut);
            }
        }

        private void onImpact(Location impactLoc, Block hitBlock, LivingEntity directTarget, List<CannonProjectile> subProjectilesOut) {
            Player shooter = shooterUuid != null ? Bukkit.getPlayer(shooterUuid) : null;

            if (secondaryEmber) {
                ignitePitchSpot(impactLoc, 1);
                world.playSound(impactLoc, Sound.ITEM_FIRECHARGE_USE, 0.7f, 1.2f);
                world.spawnParticle(Particle.LAVA, impactLoc, 8, 0.25, 0.2, 0.25, 0.0);
                return;
            }

            switch (ammoType) {
                case IRON -> handleIronSiegeImpact(impactLoc, shooter, directTarget);
                case CANISTER -> {
                    if (hitBlock != null) {
                        world.spawnParticle(Particle.BLOCK, impactLoc, 10, 0.15, 0.15, 0.15, 0.08, hitBlock.getBlockData());
                        world.playSound(impactLoc, Sound.BLOCK_ANVIL_PLACE, 0.35f, 1.8f);
                        if (hitBlock.getType().name().contains("GLASS")) {
                            hitBlock.breakNaturally();
                        }
                    }
                }
                case INCENDIARY -> handleIncendiaryImpact(impactLoc, shooter, subProjectilesOut);
            }
        }

        private void handleIronSiegeImpact(Location impactLoc, Player shooter, LivingEntity directTarget) {
            world.playSound(impactLoc, Sound.ENTITY_GENERIC_EXPLODE, 2.6f, 0.7f);
            world.playSound(impactLoc, Sound.BLOCK_ANVIL_LAND, 1.5f, 0.55f);
            world.spawnParticle(Particle.EXPLOSION_EMITTER, impactLoc, 1, 0.0, 0.0, 0.0, 0.0);
            world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, impactLoc, 35, 0.8, 0.6, 0.8, 0.05);

            if (directTarget != null) {
                double baseDirect = cannonType == CannonType.CULVERIN ? 28.0 : 22.0;
                double directDamage = baseDirect + (powderCharges * 6.0);
                if (shooter != null) {
                    directTarget.damage(directDamage, shooter);
                } else {
                    directTarget.damage(directDamage);
                }
            }

            // Realistic siege breach in stone/brick walls (Mortar gains 1.35x crater multiplier)
            int baseRadius = 1 + (powderCharges >= 3 ? 2 : 1);
            int radius = Math.max(1, (int) Math.round(baseRadius * cannonType.blastRadiusMultiplier));
            Block centerBlock = impactLoc.getBlock();
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -radius; dy <= radius; dy++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        double distSq = dx * dx + dy * dy + dz * dz;
                        if (distSq > (radius + 0.35) * (radius + 0.35)) {
                            continue;
                        }
                        Block b = centerBlock.getRelative(dx, dy, dz);
                        if (b.getType().isAir() || findCannonAt(b) != null) {
                            continue;
                        }
                        Material mat = b.getType();
                        if (mat == Material.BEDROCK || mat == Material.OBSIDIAN || mat == Material.CRYING_OBSIDIAN
                                || mat == Material.REINFORCED_DEEPSLATE || mat == Material.BARRIER
                                || mat.getBlastResistance() >= 100.0f) {
                            continue;
                        }

                        // Outer ring cracks masonry; inner core breaches completely
                        if (distSq > (radius - 0.5) * (radius - 0.5)) {
                            if (mat == Material.STONE_BRICKS) {
                                b.setType(Material.CRACKED_STONE_BRICKS);
                            } else if (mat == Material.DEEPSLATE_BRICKS) {
                                b.setType(Material.CRACKED_DEEPSLATE_BRICKS);
                            } else if (mat == Material.DEEPSLATE_TILES) {
                                b.setType(Material.CRACKED_DEEPSLATE_TILES);
                            } else if (mat == Material.STONE) {
                                b.setType(Material.COBBLESTONE);
                            }
                        } else {
                            world.spawnParticle(Particle.BLOCK, b.getLocation().add(0.5, 0.5, 0.5), 10, 0.25, 0.25, 0.25, 0.1, b.getBlockData());
                            if (ThreadLocalRandom.current().nextDouble() < 0.45) {
                                b.breakNaturally();
                            } else {
                                b.setType(Material.AIR);
                            }
                        }
                    }
                }
            }

            // Kinetic shockwave to nearby entities
            double blastRadius = (3.5 + powderCharges) * cannonType.blastRadiusMultiplier;
            for (Entity entity : world.getNearbyEntities(impactLoc, blastRadius, blastRadius, blastRadius)) {
                if (entity instanceof LivingEntity living && !living.equals(directTarget)) {
                    double dist = Math.max(0.5, living.getLocation().distance(impactLoc));
                    double falloff = Math.max(0.15, 1.0 - (dist / (blastRadius + 1.0)));
                    double dmg = (14.0 + powderCharges * 4.0) * cannonType.blastRadiusMultiplier * falloff;
                    if (shooter != null) {
                        living.damage(dmg, shooter);
                    } else {
                        living.damage(dmg);
                    }
                    Vector knock = living.getLocation().toVector().subtract(impactLoc.toVector()).normalize().multiply(1.1 * falloff).setY(0.35);
                    living.setVelocity(living.getVelocity().add(knock));
                }
            }
        }

        private void handleIncendiaryImpact(Location impactLoc, Player shooter, List<CannonProjectile> subProjectilesOut) {
            world.playSound(impactLoc, Sound.ENTITY_GENERIC_EXPLODE, 1.8f, 0.9f);
            world.playSound(impactLoc, Sound.ITEM_FIRECHARGE_USE, 2.0f, 0.65f);
            world.playSound(impactLoc, Sound.BLOCK_LAVA_POP, 2.0f, 0.8f);

            world.spawnParticle(Particle.FLAME, impactLoc, 75, 0.8, 0.5, 0.8, 0.12);
            world.spawnParticle(Particle.LAVA, impactLoc, 35, 0.6, 0.4, 0.6, 0.0);
            world.spawnParticle(Particle.LARGE_SMOKE, impactLoc, 40, 0.9, 0.6, 0.9, 0.06);

            // Ignite fiery pitch zone
            ignitePitchSpot(impactLoc, 2 + (powderCharges >= 2 ? 1 : 0));

            // Burn & coat nearby targets in sticky burning tar
            for (Entity entity : world.getNearbyEntities(impactLoc, 4.5, 3.5, 4.5)) {
                if (entity instanceof LivingEntity living) {
                    if (shooter != null) {
                        living.damage(8.0 + powderCharges * 2.5, shooter);
                    } else {
                        living.damage(8.0 + powderCharges * 2.5);
                    }
                    living.setFireTicks(Math.max(living.getFireTicks(), 160 + powderCharges * 40));
                    living.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 1, false, true, true));
                }
            }

            // Scatter 7 flying molten embers around the impact zone
            int emberCount = 6 + powderCharges;
            for (int i = 0; i < emberCount; i++) {
                double angle = (Math.PI * 2.0 * i) / emberCount + ThreadLocalRandom.current().nextDouble(-0.3, 0.3);
                double horizSpeed = 0.22 + ThreadLocalRandom.current().nextDouble(0.28);
                double vertSpeed = 0.28 + ThreadLocalRandom.current().nextDouble(0.22);
                Vector emberVel = new Vector(Math.cos(angle) * horizSpeed, vertSpeed, Math.sin(angle) * horizSpeed);
                subProjectilesOut.add(new CannonProjectile(
                        world,
                        impactLoc.clone().add(0, 0.35, 0),
                        emberVel,
                        cannonType,
                        AmmoType.INCENDIARY,
                        1,
                        shooterUuid,
                        true
                ));
            }
        }

        private void ignitePitchSpot(Location center, int radius) {
            Block base = center.getBlock();
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (dx * dx + dz * dz > radius * radius + 1) {
                            continue;
                        }
                        Block block = base.getRelative(dx, dy, dz);
                        Block below = block.getRelative(BlockFace.DOWN);
                        if (block.getType().isAir() && below.getType().isSolid() && findCannonAt(below) == null) {
                            if (radius == 1 || ThreadLocalRandom.current().nextDouble() < 0.55) {
                                block.setType(Material.FIRE, false);
                            }
                        }
                    }
                }
            }
        }

        private void cleanupDisplay() {
            if (visualDisplay != null && visualDisplay.isValid()) {
                visualDisplay.remove();
            }
            visualDisplay = null;
        }
    }

    // =========================================================================
    // COMMAND EXECUTOR & TAB COMPLETER (/cannon)
    // =========================================================================

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "give" -> {
                if (!sender.hasPermission("nestorium.admin") && !(sender instanceof Player p && NestoriumKeys.isOwner(p))) {
                    sender.sendMessage(Component.text("У вас немає прав на видачу артилерійського спорядження.", NamedTextColor.RED));
                    return true;
                }
                if (args.length < 2) {
                    sender.sendMessage(Component.text("Використання: /cannon give [гравець] <предмет> [кількість]", NamedTextColor.RED));
                    return true;
                }

                Player target;
                String itemArg;
                int amount = 1;

                Player maybePlayer = Bukkit.getPlayerExact(args[1]);
                if (maybePlayer != null && args.length >= 3) {
                    target = maybePlayer;
                    itemArg = args[2];
                    if (args.length >= 4) {
                        amount = parsePositiveInt(args[3], 1);
                    }
                } else if (sender instanceof Player playerSender) {
                    target = playerSender;
                    itemArg = args[1];
                    if (args.length >= 3) {
                        amount = parsePositiveInt(args[2], 1);
                    }
                } else {
                    sender.sendMessage(Component.text("Вкажіть онлайн-гравця: /cannon give <гравець> <предмет> [кількість]", NamedTextColor.RED));
                    return true;
                }

                if ("kit".equalsIgnoreCase(itemArg) || "all".equalsIgnoreCase(itemArg)) {
                    giveArtilleryKit(target);
                    sender.sendMessage(Component.text("[Артилерія] ", NamedTextColor.GOLD)
                            .append(Component.text("Повний боєкомплект бомбардира видано гравцю " + target.getName() + "!", NamedTextColor.GREEN)));
                    return true;
                }

                ItemStack stack = createItem(itemArg, amount);
                if (stack == null) {
                    sender.sendMessage(Component.text("Невідомий предмет: " + itemArg + ". Доступні: " + String.join(", ", ALL_ITEM_IDS) + ", kit", NamedTextColor.RED));
                    return true;
                }
                target.getInventory().addItem(stack);
                sender.sendMessage(Component.text("[Артилерія] ", NamedTextColor.GOLD)
                        .append(Component.text("Видано ", NamedTextColor.GRAY))
                        .append(stack.displayName())
                        .append(Component.text(" x" + stack.getAmount() + " гравцю " + target.getName() + ".", NamedTextColor.GRAY)));
                return true;
            }
            case "status", "inspect" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(Component.text("Ця команда доступна лише для гравців.", NamedTextColor.RED));
                    return true;
                }
                CannonInstance nearest = findNearestCannon(player.getLocation(), 10.0);
                if (nearest == null) {
                    player.sendMessage(Component.text("[Артилерія] Поблизу (10 м) не знайдено жодної встановленої бомбарди.", NamedTextColor.RED));
                    return true;
                }
                BallisticPrediction pred = simulateBallisticTrajectory(nearest, player.getWorld(), player);
                Location hit = pred.hitLocation;
                player.sendMessage(Component.text("=== Статус: " + nearest.type.displayName + " ===", nearest.type.color));
                player.sendMessage(Component.text(" • Стан ствола: ", NamedTextColor.GRAY).append(nearest.stage.badge));
                player.sendMessage(Component.text(" • Режим прицілу: ", NamedTextColor.GRAY)
                        .append(nearest.aimLocked
                                ? Component.text("🔒 ЗАФІКСОВАНИЙ (Кути збережено)", NamedTextColor.GREEN)
                                : Component.text("🎯 ВІЛЬНИЙ (Рухається за поглядом миші)", NamedTextColor.AQUA)));
                player.sendMessage(Component.text(" • Заряд пороху: ", NamedTextColor.GRAY)
                        .append(Component.text(String.format(Locale.US, "%d/3 картузів (Швидкість: %.2f)", nearest.powderCharges, nearest.getMuzzleSpeed()), NamedTextColor.YELLOW)));
                player.sendMessage(Component.text(" • Снаряд у каморі: ", NamedTextColor.GRAY)
                        .append(nearest.loadedAmmo != null ? Component.text(nearest.loadedAmmo.displayName, nearest.loadedAmmo.color) : Component.text("Немає", NamedTextColor.DARK_GRAY)));
                player.sendMessage(Component.text(String.format(Locale.US, " • Наведення: Кут %+.1f° (Діапазон %+.0f°..%+.0f°) | Дистанція: %.0fм | Удар: X:%d Y:%d Z:%d",
                        nearest.pitchDegrees, nearest.type.minPitch, nearest.type.maxPitch, pred.distanceMeters, hit.getBlockX(), hit.getBlockY(), hit.getBlockZ()), NamedTextColor.AQUA));
                return true;
            }
            case "list" -> {
                sender.sendMessage(Component.text("[Артилерія] Активні гармати (" + cannonsByCore.size() + "):", NamedTextColor.GOLD));
                int index = 1;
                for (CannonInstance c : cannonsByCore.values()) {
                    Location l = c.coreLocation;
                    sender.sendMessage(Component.text(String.format(Locale.US, " %d) [%s] [%d, %d, %d] (%s) — ",
                                    index++, c.type.displayName, l.getBlockX(), l.getBlockY(), l.getBlockZ(), c.facing.name()), NamedTextColor.GRAY)
                            .append(c.stage.badge));
                }
                return true;
            }
            case "prime" -> {
                if (!(sender instanceof Player player)) {
                    return true;
                }
                if (!player.hasPermission("nestorium.admin") && !NestoriumKeys.isOwner(player)) {
                    player.sendMessage(Component.text("Тільки Командор артилерії може миттєво заряджати батарею!", NamedTextColor.RED));
                    return true;
                }
                CannonInstance nearest = findNearestCannon(player.getLocation(), 10.0);
                if (nearest == null) {
                    player.sendMessage(Component.text("[Артилерія] Поблизу (10 м) немає бомбарди.", NamedTextColor.RED));
                    return true;
                }
                AmmoType ammo = args.length >= 2 ? AmmoType.fromCustomId(normalizeItemId(args[1])) : AmmoType.IRON;
                if (ammo == null) {
                    ammo = AmmoType.IRON;
                }
                nearest.stage = CannonStage.READY_TO_FIRE;
                nearest.powderCharges = 3;
                nearest.loadedAmmo = ammo;
                nearest.spawnOrUpdateHologram();
                player.sendMessage(Component.text("[Артилерія] Бомбарду миттєво приведено у повну бойову готовність (3/3 пороху, " + ammo.displayName + ")!", NamedTextColor.GREEN));
                return true;
            }
            default -> {
                sendHelp(sender);
                return true;
            }
        }
    }

    public void giveArtilleryKit(Player target) {
        target.getInventory().addItem(
                createItem(ID_CANNON_BARREL, 1),
                createItem(ID_FIELD_MORTAR, 1),
                createItem(ID_CULVERIN, 1),
                createItem(ID_RIBAULT, 1),
                createItem(ID_CANNON_RAMROD, 1),
                createItem(ID_POWDER_CHARGE, 24),
                createItem(ID_CANNONBALL_IRON, 12),
                createItem(ID_CANNONBALL_CANISTER, 12),
                createItem(ID_CANNONBALL_INCENDIARY, 12),
                new ItemStack(Material.FLINT_AND_STEEL, 1)
        );
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(Component.text("=== Артилерійський Корпус YunexalNestorium ===", NamedTextColor.GOLD));
        sender.sendMessage(Component.text(" /cannon give [гравець] <предмет|kit> [кількість]", NamedTextColor.YELLOW)
                .append(Component.text(" — видати бомбарду та боєприпаси", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text(" /cannon status", NamedTextColor.YELLOW)
                .append(Component.text(" — телеметрія та балістика найближчої гармати", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text(" /cannon list", NamedTextColor.YELLOW)
                .append(Component.text(" — список розгорнутих бомбард", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text(" /cannon prime [iron|canister|incendiary]", NamedTextColor.YELLOW)
                .append(Component.text(" — швидке заряджання (Адмін/Власник)", NamedTextColor.GRAY)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filterPrefix(List.of("give", "status", "list", "prime"), args[0]);
        }
        if (args.length == 2 && "give".equalsIgnoreCase(args[0])) {
            List<String> suggestions = new ArrayList<>(ALL_ITEM_IDS);
            suggestions.add("kit");
            for (Player online : Bukkit.getOnlinePlayers()) {
                suggestions.add(online.getName());
            }
            return filterPrefix(suggestions, args[1]);
        }
        if (args.length == 3 && "give".equalsIgnoreCase(args[0])) {
            List<String> suggestions = new ArrayList<>(ALL_ITEM_IDS);
            suggestions.add("kit");
            return filterPrefix(suggestions, args[2]);
        }
        if (args.length == 2 && "prime".equalsIgnoreCase(args[0])) {
            return filterPrefix(List.of("iron", "canister", "incendiary"), args[1]);
        }
        return Collections.emptyList();
    }

    // =========================================================================
    // STATE MODELS & BALLISTIC MATH HELPERS
    // =========================================================================

    public enum CannonType {
        BOMBARD(ID_CANNON_BARREL, "Облогова Бомбарда", NamedTextColor.GOLD, -15.0, 45.0, 10.0, 1.00, GRAVITY, 1.00),
        MORTAR(ID_FIELD_MORTAR, "Польова Мортира", NamedTextColor.RED, 35.0, 78.0, 55.0, 0.86, 0.052, 1.35),
        CULVERIN(ID_CULVERIN, "Фортечна Кулеврина", NamedTextColor.AQUA, -12.0, 30.0, 6.0, 1.42, 0.030, 0.90),
        RIBAULT(ID_RIBAULT, "Органна Пушка «Рибадекін»", NamedTextColor.LIGHT_PURPLE, -10.0, 25.0, 5.0, 1.05, GRAVITY, 0.75);

        public final String itemId;
        public final String displayName;
        public final NamedTextColor color;
        public final double minPitch;
        public final double maxPitch;
        public final double defaultPitch;
        public final double speedMultiplier;
        public final double gravity;
        public final double blastRadiusMultiplier;

        CannonType(
                String itemId,
                String displayName,
                NamedTextColor color,
                double minPitch,
                double maxPitch,
                double defaultPitch,
                double speedMultiplier,
                double gravity,
                double blastRadiusMultiplier
        ) {
            this.itemId = itemId;
            this.displayName = displayName;
            this.color = color;
            this.minPitch = minPitch;
            this.maxPitch = maxPitch;
            this.defaultPitch = defaultPitch;
            this.speedMultiplier = speedMultiplier;
            this.gravity = gravity;
            this.blastRadiusMultiplier = blastRadiusMultiplier;
        }

        public static CannonType fromItemId(String id) {
            if (id == null) {
                return null;
            }
            for (CannonType type : values()) {
                if (type.itemId.equalsIgnoreCase(id)) {
                    return type;
                }
            }
            return null;
        }

        public static CannonType fromName(String raw) {
            if (raw == null || raw.isBlank()) {
                return BOMBARD;
            }
            for (CannonType type : values()) {
                if (type.name().equalsIgnoreCase(raw) || type.itemId.equalsIgnoreCase(raw)) {
                    return type;
                }
            }
            return BOMBARD;
        }
    }

    public enum CannonStage {
        FOULED(Component.text("ЗАКОПЧЕНИЙ (Потрібне чищення!)", NamedTextColor.RED)),
        CLEAN(Component.text("ЧИСТИЙ (Засипте порох 1–3)", NamedTextColor.AQUA)),
        POWDER_LOADED(Component.text("ПОРОХ У КАМОРІ (Утрамбуйте банником)", NamedTextColor.YELLOW)),
        RAMMED(Component.text("УТРАМБОВАНО (Зарядіть ядро)", NamedTextColor.GOLD)),
        READY_TO_FIRE(Component.text("ГОТОВА ДО ПОСТРІЛУ", NamedTextColor.GREEN)),
        FUSE_LIT(Component.text("🔥 ҐНОТ ГОРИТЬ!", NamedTextColor.DARK_RED));

        private final Component badge;

        CannonStage(Component badge) {
            this.badge = badge;
        }
    }

    public enum AmmoType {
        IRON(ID_CANNONBALL_IRON, "Чавунне Ядро", NamedTextColor.WHITE),
        CANISTER(ID_CANNONBALL_CANISTER, "Картеч (18 куль)", NamedTextColor.GRAY),
        INCENDIARY(ID_CANNONBALL_INCENDIARY, "Запальне Ядро", NamedTextColor.GOLD);

        private final String itemId;
        private final String displayName;
        private final NamedTextColor color;

        AmmoType(String itemId, String displayName, NamedTextColor color) {
            this.itemId = itemId;
            this.displayName = displayName;
            this.color = color;
        }

        public static AmmoType fromCustomId(String id) {
            if (id == null) {
                return null;
            }
            for (AmmoType type : values()) {
                if (type.itemId.equalsIgnoreCase(id)) {
                    return type;
                }
            }
            return null;
        }
    }

    public final class CannonInstance {
        private final UUID cannonId;
        private final CannonType type;
        private final UUID worldId;
        private final Location coreLocation;
        private final BlockFace facing;
        private final List<BlockKey> accentBlocks = new ArrayList<>();

        private CannonStage stage = CannonStage.CLEAN;
        private int powderCharges = 0;
        private AmmoType loadedAmmo = null;
        private double pitchDegrees;
        private double yawOffsetDeg = 0.0;  // Horizontal traverse offset (-65°..+65°)
        private float yawDegrees;
        private UUID activeGunnerId = null;
        private boolean aimLocked = false;
        private int fuseTicksRemaining = 0;
        private UUID lastGunnerUuid;
        private UUID hologramEntityId;

        private CannonInstance(UUID cannonId, CannonType type, UUID worldId, Location coreLocation, BlockFace facing, float yawDegrees) {
            this.cannonId = cannonId;
            this.type = type != null ? type : CannonType.BOMBARD;
            this.worldId = worldId;
            this.coreLocation = coreLocation.toBlockLocation();
            this.facing = facing;
            this.yawDegrees = yawDegrees;
            this.pitchDegrees = this.type.defaultPitch;
        }

        public void alignToPlayerLook(Player gunner) {
            if (gunner == null) {
                return;
            }
            float playerYaw = normalizeYaw(gunner.getLocation().getYaw());
            float baseYaw = facingToYaw(facing);
            double deltaYaw = wrapDegrees(playerYaw - baseYaw);
            this.yawOffsetDeg = Math.max(-65.0, Math.min(65.0, deltaYaw));
            this.yawDegrees = normalizeYaw(baseYaw + (float) this.yawOffsetDeg);

            // Invert Minecraft pitch so looking up elevates the cannon barrel within this artillery piece's elevation window.
            double desiredElevation = -gunner.getLocation().getPitch();
            this.pitchDegrees = Math.max(type.minPitch, Math.min(type.maxPitch, desiredElevation));
        }

        public double getMuzzleSpeed() {
            double base = switch (powderCharges) {
                case 1 -> 1.6;
                case 2 -> 2.3;
                case 3 -> 3.1;
                default -> 1.6;
            };
            return base * type.speedMultiplier;
        }

        public Vector getAimVector() {
            double pitchRad = Math.toRadians(pitchDegrees);
            double yawRad = Math.toRadians(yawDegrees);
            double xz = Math.cos(pitchRad);
            double x = -xz * Math.sin(yawRad);
            double y = Math.sin(pitchRad);
            double z = xz * Math.cos(yawRad);
            return new Vector(x, y, z).normalize();
        }

        public Location getMuzzleLocation() {
            return switch (type) {
                case MORTAR -> coreLocation.clone().add(0.5, 1.55, 0.5)
                        .add(new Vector(facing.getModX(), 0, facing.getModZ()).multiply(0.45));
                case CULVERIN -> coreLocation.clone().add(0.5, 0.55, 0.5)
                        .add(new Vector(facing.getModX(), 0, facing.getModZ()).multiply(2.15));
                default -> coreLocation.clone().add(0.5, 0.55, 0.5)
                        .add(new Vector(facing.getModX(), 0, facing.getModZ()).multiply(1.45));
            };
        }

        public Location getBreechLocation() {
            Vector backward = new Vector(-facing.getModX(), 0, -facing.getModZ()).multiply(1.15);
            return coreLocation.clone().add(0.5, 0.55, 0.5).add(backward);
        }

        private void spawnOrUpdateHologram() {
            World world = coreLocation.getWorld();
            if (world == null) {
                return;
            }
            TextDisplay display = null;
            if (hologramEntityId != null && Bukkit.getEntity(hologramEntityId) instanceof TextDisplay existing && existing.isValid()) {
                display = existing;
            }
            Location holoLoc = coreLocation.clone().add(0.5, type == CannonType.MORTAR ? 1.85 : 1.45, 0.5);
            if (display == null) {
                try {
                    display = world.spawn(holoLoc, TextDisplay.class, td -> {
                        td.setBillboard(Display.Billboard.CENTER);
                        td.setSeeThrough(false);
                        td.setShadowed(true);
                        td.setBackgroundColor(Color.fromARGB(140, 20, 20, 20));
                    });
                    hologramEntityId = display.getUniqueId();
                } catch (Exception ignored) {
                    return;
                }
            }

            double range = estimateBallisticRange(type, getMuzzleSpeed(), pitchDegrees);
            Component statusLine = switch (stage) {
                case FOULED -> Component.text("⚠ Ствол закопчений (Прочистіть банником)", NamedTextColor.RED);
                case CLEAN -> Component.text("◯ Чистий ствол (Засипте 1–3 пороху)", NamedTextColor.AQUA);
                case POWDER_LOADED -> Component.text("▣ Порох: " + powderCharges + "/3 (Утрамбуйте банником)", NamedTextColor.YELLOW);
                case RAMMED -> Component.text("▣ Порох утрамбовано (" + powderCharges + "/3) — Зарядіть ядро", NamedTextColor.GOLD);
                case READY_TO_FIRE -> Component.text("✔ Заряджено: " + (loadedAmmo != null ? loadedAmmo.displayName : "Ядро") + " (" + powderCharges + "/3)", NamedTextColor.GREEN);
                case FUSE_LIT -> Component.text(String.format(Locale.US, "🔥 ПОСТРІЛ ЧЕРЕЗ %.1f с!", fuseTicksRemaining / 20.0), NamedTextColor.DARK_RED)
                        .decoration(TextDecoration.BOLD, true);
            };

            Component sightBadge = aimLocked
                    ? Component.text(" [🔒 ФІКС]", NamedTextColor.GREEN)
                    : Component.text(" [🎯 МИША]", NamedTextColor.AQUA);

            Component fullText = Component.text("⚔ " + type.displayName + " ⚔", type.color)
                    .append(sightBadge)
                    .append(Component.newline())
                    .append(statusLine)
                    .append(Component.text(String.format(Locale.US, "\n⌖ Кут: %+.1f° (%+.0f°) | Дальність: ~%.0f м",
                            pitchDegrees, yawOffsetDeg, range), NamedTextColor.GRAY));
            display.text(fullText);
        }

        private void removeHologram() {
            if (hologramEntityId != null) {
                Entity entity = Bukkit.getEntity(hologramEntityId);
                if (entity != null) {
                    entity.remove();
                }
                hologramEntityId = null;
            }
        }

        private void clearCarriageAccents() {
            World world = coreLocation.getWorld();
            if (world == null) {
                return;
            }
            for (BlockKey key : accentBlocks) {
                Block b = world.getBlockAt(key.x, key.y, key.z);
                Material mat = b.getType();
                if (mat == Material.DARK_OAK_STAIRS
                        || mat == Material.COBBLED_DEEPSLATE_STAIRS
                        || mat == Material.SPRUCE_STAIRS
                        || mat == Material.DARK_OAK_TRAPDOOR
                        || mat == Material.IRON_TRAPDOOR
                        || mat == Material.SPRUCE_TRAPDOOR
                        || mat == Material.POLISHED_BASALT
                        || mat == Material.CAULDRON
                        || mat == Material.WAXED_COPPER_BLOCK
                        || mat == Material.LIGHTNING_ROD
                        || mat == Material.IRON_BARS) {
                    b.setType(Material.AIR, false);
                }
            }
            accentBlocks.clear();
        }
    }

    private record BlockKey(UUID worldId, int x, int y, int z) {
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }

    private CannonInstance findNearestCannon(Location origin, double maxDistance) {
        if (origin == null || origin.getWorld() == null) {
            return null;
        }
        double maxDistSq = maxDistance * maxDistance;
        return cannonsByCore.values().stream()
                .filter(c -> c.worldId.equals(origin.getWorld().getUID()))
                .filter(c -> c.coreLocation.distanceSquared(origin) <= maxDistSq)
                .min(Comparator.comparingDouble(c -> c.coreLocation.distanceSquared(origin)))
                .orElse(null);
    }

    /**
     * Simulates the exact tick-by-tick gravity and drag equations on a flat horizon
     * to compute an accurate ballistic distance readout for the gunner's ActionBar.
     */
    private static double estimateBallisticRange(CannonType type, double muzzleSpeed, double pitchDegrees) {
        double gravity = type != null ? type.gravity : GRAVITY;
        double pitchRad = Math.toRadians(pitchDegrees);
        double vx = Math.cos(pitchRad) * muzzleSpeed;
        double vy = Math.sin(pitchRad) * muzzleSpeed;
        double x = 0.0;
        double y = type == CannonType.MORTAR ? 1.6 : 1.2;
        for (int tick = 0; tick < 240; tick++) {
            x += vx;
            y += vy;
            vx *= AIR_DRAG;
            vy = (vy * AIR_DRAG) - gravity;
            if (y <= 0.0 && tick > 1) {
                break;
            }
        }
        return x;
    }

    private static Vector randomConeOffset(Vector baseDir, double spreadRadians) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        Vector randomVec = new Vector(
                rng.nextGaussian() * spreadRadians,
                rng.nextGaussian() * spreadRadians * 0.75,
                rng.nextGaussian() * spreadRadians
        );
        return baseDir.clone().add(randomVec).normalize();
    }

    private static double getArmorPoints(LivingEntity entity) {
        AttributeInstance attr = entity.getAttribute(Attribute.ARMOR);
        return attr != null ? attr.getValue() : 0.0;
    }

    private static void consumeOne(Player player, ItemStack stack) {
        if (stack == null || player.getGameMode() == org.bukkit.GameMode.CREATIVE) {
            return;
        }
        stack.setAmount(stack.getAmount() - 1);
    }

    private static boolean isHorizontal(BlockFace face) {
        return face == BlockFace.NORTH || face == BlockFace.SOUTH || face == BlockFace.EAST || face == BlockFace.WEST;
    }

    private static BlockFace normalizeHorizontalFace(BlockFace face) {
        if (isHorizontal(face)) {
            return face;
        }
        return BlockFace.NORTH;
    }

    private static BlockFace rotateLeft(BlockFace face) {
        return switch (face) {
            case NORTH -> BlockFace.WEST;
            case WEST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.EAST;
            case EAST -> BlockFace.NORTH;
            default -> BlockFace.WEST;
        };
    }

    private static BlockFace rotateRight(BlockFace face) {
        return switch (face) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            case WEST -> BlockFace.NORTH;
            default -> BlockFace.EAST;
        };
    }

    private static float facingToYaw(BlockFace face) {
        return switch (face) {
            case SOUTH -> 0.0f;
            case WEST -> 90.0f;
            case NORTH -> 180.0f;
            case EAST -> -90.0f;
            default -> 0.0f;
        };
    }

    private static float normalizeYaw(float yaw) {
        float y = yaw % 360.0f;
        if (y >= 180.0f) {
            y -= 360.0f;
        }
        if (y < -180.0f) {
            y += 360.0f;
        }
        return y;
    }

    private static float wrapDegrees(float degrees) {
        return normalizeYaw(degrees);
    }

    private static int parsePositiveInt(String raw, int fallback) {
        try {
            return Math.max(1, Integer.parseInt(raw));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static List<String> filterPrefix(Collection<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String opt : options) {
            if (opt.toLowerCase(Locale.ROOT).startsWith(lower)) {
                result.add(opt);
            }
        }
        return result;
    }
}
