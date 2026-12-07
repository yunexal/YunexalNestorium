package com.yunexal.nestorium.combat;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Campfire;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Менеджер середньовічного арсеналу YunexalNestorium: гнітовий аркебуз з 5 видами куль,
 * алебарда, шипастий ціп, кавалерійський спис, клевець, шипований щит і луската кіраса.
 */
public class MedievalArsenalManager implements Listener {

    public static final String ID_ARQUEBUS_MUSKET = "arquebus_musket";
    public static final String ID_MUSKET_BALL = "musket_ball";
    public static final String ID_MUSKET_BUCKSHOT = "musket_buckshot";
    public static final String ID_MUSKET_AP = "musket_armor_piercing";
    public static final String ID_MUSKET_INCENDIARY = "musket_incendiary";
    public static final String ID_MUSKET_HOLLOW_POINT = "musket_hollow_point";
    public static final String ID_STEEL_HALBERD = "steel_halberd";
    public static final String ID_SPIKED_FLAIL = "spiked_flail";
    public static final String ID_CAVALRY_LANCE = "cavalry_lance";
    public static final String ID_WARHAMMER = "warhammer";
    public static final String ID_SPIKED_SHIELD = "spiked_shield";
    public static final String ID_SCALE_CUIRASS = "scale_cuirass";

    private static final double LANCE_CHARGE_MIN_VEL_SQ = 0.05;
    private static final double SPIKED_SHIELD_THORNS = 3.5;

    private enum MusketAmmoType {
        LEAD_BALL(
                ID_MUSKET_BALL, "Свинцева куля", "Свинцева Мушкетна Куля + Порох",
                Material.IRON_NUGGET, NamedTextColor.GRAY,
                65.0, 17.5, 0.45, 20, 1, 0.0, 0.45, 4000L,
                Color.fromRGB(255, 220, 140), Particle.CRIT, Sound.ENTITY_GENERIC_EXPLODE, 1.85f
        ),
        BUCKSHOT(
                ID_MUSKET_BUCKSHOT, "Картеч (7 дробин)", "Мушкетна Картеч (Дробовий Набій)",
                Material.FLINT, NamedTextColor.YELLOW,
                24.0, 4.0, 0.15, 16, 7, 0.082, 0.78, 3800L,
                Color.fromRGB(255, 190, 95), Particle.SMOKE, Sound.ENTITY_GENERIC_EXPLODE, 1.45f
        ),
        ARMOR_PIERCING(
                ID_MUSKET_AP, "Бронебійна куля", "Гартована Бронебійна Куля",
                Material.COPPER_INGOT, NamedTextColor.AQUA,
                75.0, 16.0, 0.85, 14, 1, 0.0, 0.35, 4300L,
                Color.fromRGB(160, 235, 255), Particle.ELECTRIC_SPARK, Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1.6f
        ),
        INCENDIARY(
                ID_MUSKET_INCENDIARY, "Запалювальна куля", "Запалювальна Сірчана Куля",
                Material.FIRE_CHARGE, NamedTextColor.GOLD,
                55.0, 15.0, 0.30, 10, 1, 0.0, 0.38, 4000L,
                Color.fromRGB(255, 110, 30), Particle.FLAME, Sound.ENTITY_BLAZE_SHOOT, 0.9f
        ),
        HOLLOW_POINT(
                ID_MUSKET_HOLLOW_POINT, "Експансивна куля", "Надрізана Експансивна Куля",
                Material.GOLD_NUGGET, NamedTextColor.RED,
                50.0, 21.5, 0.12, 32, 1, 0.0, 0.55, 4000L,
                Color.fromRGB(255, 95, 95), Particle.CRIT, Sound.ENTITY_GENERIC_EXPLODE, 1.95f
        );

        final String id;
        final String shortName;
        final String itemName;
        final Material material;
        final NamedTextColor color;
        final double range;
        final double damage;
        final double heavyPlateBypass;
        final int bleedingSeconds;
        final int pellets;
        final double spread;
        final double knockback;
        final long reloadMs;
        final Color flashColor;
        final Particle traceParticle;
        final Sound fireSound;
        final float firePitch;

        MusketAmmoType(String id, String shortName, String itemName, Material material, NamedTextColor color,
                       double range, double damage, double heavyPlateBypass, int bleedingSeconds,
                       int pellets, double spread, double knockback, long reloadMs,
                       Color flashColor, Particle traceParticle, Sound fireSound, float firePitch) {
            this.id = id;
            this.shortName = shortName;
            this.itemName = itemName;
            this.material = material;
            this.color = color;
            this.range = range;
            this.damage = damage;
            this.heavyPlateBypass = heavyPlateBypass;
            this.bleedingSeconds = bleedingSeconds;
            this.pellets = pellets;
            this.spread = spread;
            this.knockback = knockback;
            this.reloadMs = reloadMs;
            this.flashColor = flashColor;
            this.traceParticle = traceParticle;
            this.fireSound = fireSound;
            this.firePitch = firePitch;
        }

        static MusketAmmoType fromId(String id) {
            if (id == null) return null;
            for (MusketAmmoType t : values()) {
                if (t.id.equals(id)) return t;
            }
            return null;
        }

        static MusketAmmoType fromIdOrDefault(String id) {
            MusketAmmoType found = fromId(id);
            return found != null ? found : LEAD_BALL;
        }

        MusketAmmoType next() {
            MusketAmmoType[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

    private static final EquipmentSlot[] ARMOR_SLOTS = {
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };
    private static final Map<Material, Double> HEAVY_PLATE_POINTS = Map.ofEntries(
            Map.entry(Material.IRON_HELMET, 2.0), Map.entry(Material.IRON_CHESTPLATE, 6.0),
            Map.entry(Material.IRON_LEGGINGS, 5.0), Map.entry(Material.IRON_BOOTS, 2.0),
            Map.entry(Material.DIAMOND_HELMET, 3.0), Map.entry(Material.DIAMOND_CHESTPLATE, 8.0),
            Map.entry(Material.DIAMOND_LEGGINGS, 6.0), Map.entry(Material.DIAMOND_BOOTS, 3.0),
            Map.entry(Material.NETHERITE_HELMET, 3.0), Map.entry(Material.NETHERITE_CHESTPLATE, 8.0),
            Map.entry(Material.NETHERITE_LEGGINGS, 6.0), Map.entry(Material.NETHERITE_BOOTS, 3.0)
    );
    private static final Map<String, String> ITEM_ALIASES = Map.ofEntries(
            Map.entry("arquebus", ID_ARQUEBUS_MUSKET),
            Map.entry("musket", ID_ARQUEBUS_MUSKET),
            Map.entry("musket_ammo", ID_MUSKET_BALL),
            Map.entry("lead_ball", ID_MUSKET_BALL),
            Map.entry("buckshot", ID_MUSKET_BUCKSHOT),
            Map.entry("shot", ID_MUSKET_BUCKSHOT),
            Map.entry("ap_ball", ID_MUSKET_AP),
            Map.entry("armor_piercing", ID_MUSKET_AP),
            Map.entry("steel_ball", ID_MUSKET_AP),
            Map.entry("incendiary_ball", ID_MUSKET_INCENDIARY),
            Map.entry("fire_ball", ID_MUSKET_INCENDIARY),
            Map.entry("hollow_point", ID_MUSKET_HOLLOW_POINT),
            Map.entry("hunting_ball", ID_MUSKET_HOLLOW_POINT),
            Map.entry("halberd", ID_STEEL_HALBERD),
            Map.entry("flail", ID_SPIKED_FLAIL),
            Map.entry("morningstar", ID_SPIKED_FLAIL),
            Map.entry("lance", ID_CAVALRY_LANCE),
            Map.entry("mace", ID_WARHAMMER),
            Map.entry("cleaver_hammer", ID_WARHAMMER),
            Map.entry("cuirass", ID_SCALE_CUIRASS)
    );

    private record AttrSpec(Attribute attr, String key, double amount, EquipmentSlotGroup slot) {}
    private record ItemSpec(Material mat, String name, NamedTextColor color, boolean hideAttrs,
                            List<Component> lore, AttrSpec... attrs) {}

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final Map<String, ItemSpec> itemSpecs = new LinkedHashMap<>();
    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Map<UUID, Long> interactDebounce = new HashMap<>();
    private final Map<UUID, Long> shieldThornsCooldown = new HashMap<>();
    private final Map<UUID, MusketAmmoType> activeMusketShots = new HashMap<>();
    private final Set<UUID> confirmedMusketHits = new HashSet<>();
    private final Set<UUID> activeThornsRetaliation = new HashSet<>();
    private final Set<UUID> activeLanceThrusts = new HashSet<>();
    private final Set<UUID> bleedingMobs = new HashSet<>();
    private final BlockData bloodBlockData = Material.REDSTONE_BLOCK.createBlockData();

    private BukkitTask periodicTask;
    private int periodicCounter = 0;

    public MedievalArsenalManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
        initItemSpecs();
    }

    /** Реєструє рецепти арсеналу та запускає фонову задачу заряджання й кровотечі. */
    public void start() {
        registerRecipes();
        this.periodicTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickPeriodicTasks, 5L, 5L);
    }

    /** Зупиняє фонову задачу, знімає рецепти та очищає службові структури. */
    public void shutdown() {
        if (periodicTask != null) {
            periodicTask.cancel();
            periodicTask = null;
        }
        registeredRecipes.forEach(Bukkit::removeRecipe);
        registeredRecipes.clear();
        interactDebounce.clear();
        shieldThornsCooldown.clear();
        activeMusketShots.clear();
        confirmedMusketHits.clear();
        activeThornsRetaliation.clear();
        activeLanceThrusts.clear();
        bleedingMobs.clear();
    }

    public List<String> getItemIds() {
        return List.copyOf(itemSpecs.keySet());
    }

    /** Створює кастомний предмет арсеналу за ідентифікатором або псевдонімом. */
    public ItemStack createItem(String id, int amount) {
        if (id == null) return null;
        String canonical = ITEM_ALIASES.getOrDefault(id.toLowerCase(Locale.ROOT), id.toLowerCase(Locale.ROOT));
        ItemSpec spec = itemSpecs.get(canonical);
        if (spec == null) return null;

        ItemStack stack = new ItemStack(spec.mat(), Math.max(1, Math.min(64, amount)));
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(spec.name(), spec.color())
                    .decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.BOLD, true));
            meta.lore(spec.lore());
            if (spec.hideAttrs()) meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            for (AttrSpec a : spec.attrs()) {
                meta.addAttributeModifier(a.attr(), new AttributeModifier(
                        new NamespacedKey(plugin, a.key()), a.amount(), AttributeModifier.Operation.ADD_NUMBER, a.slot()));
            }
            PersistentDataContainer pdc = meta.getPersistentDataContainer();
            pdc.set(keys.itemId, PersistentDataType.STRING, canonical);
            if (ID_ARQUEBUS_MUSKET.equals(canonical)) {
                pdc.set(keys.musketLoaded, PersistentDataType.INTEGER, 0);
                pdc.set(keys.musketReloadAt, PersistentDataType.LONG, 0L);
                pdc.set(keys.musketAmmo, PersistentDataType.STRING, ID_MUSKET_BALL);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public boolean isCustomItem(ItemStack item, String expectedId) {
        return expectedId != null && expectedId.equals(getCustomItemId(item));
    }

    public String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    // =========================================================================
    // КАТАЛОГ ПРЕДМЕТІВ ТА КРАФТИ
    // =========================================================================

    private void initItemSpecs() {
        itemSpecs.put(ID_ARQUEBUS_MUSKET, new ItemSpec(Material.IRON_HOE, "Гнітовий Аркебуз (Мушкет)", NamedTextColor.GOLD, true,
                buildMusketLore(false, false, MusketAmmoType.LEAD_BALL),
                mainAttr(Attribute.ATTACK_DAMAGE, "musket_melee", 1.0),
                mainAttr(Attribute.ATTACK_SPEED, "musket_speed", -2.6)));
        itemSpecs.put(ID_MUSKET_BALL, new ItemSpec(MusketAmmoType.LEAD_BALL.material, MusketAmmoType.LEAD_BALL.itemName, NamedTextColor.GRAY, true,
                List.of(lore("Паперовий набій із димним порохом та свинцевою кулею.", NamedTextColor.GRAY),
                        lore("▸ 17.5 шкоди | Дальність 65м | Обхід лат 45% | Кровотеча 20с", NamedTextColor.AQUA),
                        lore("▸ Shift+ЛКМ з аркебузом або тримайте в лівій руці для вибору", NamedTextColor.YELLOW))));
        itemSpecs.put(ID_MUSKET_BUCKSHOT, new ItemSpec(MusketAmmoType.BUCKSHOT.material, MusketAmmoType.BUCKSHOT.itemName, NamedTextColor.YELLOW, true,
                List.of(lore("Паперовий набій зі свинцево-кременевим дробом для ближнього бою.", NamedTextColor.GRAY),
                        lore("▸ 7 дробин віялом (до 28 шкоди упритул) | Дальність 24м", NamedTextColor.GOLD),
                        lore("▸ Сильне відкидання по натовпу, але слабше проти важких лат (15%)", NamedTextColor.RED),
                        lore("▸ Shift+ЛКМ з аркебузом або тримайте в лівій руці для вибору", NamedTextColor.YELLOW))));
        itemSpecs.put(ID_MUSKET_AP, new ItemSpec(MusketAmmoType.ARMOR_PIERCING.material, MusketAmmoType.ARMOR_PIERCING.itemName, NamedTextColor.AQUA, true,
                List.of(lore("Посилений пороховий заряд із важкою сталево-латунною кулею.", NamedTextColor.GRAY),
                        lore("▸ 16.0 шкоди | Дальність 75м | Ігнорує 85% важких лат (+3 зносу)", NamedTextColor.AQUA),
                        lore("▸ Пробиває 55% шкоди крізь щит (стан 1.5с) і прошиває 1 легку ціль", NamedTextColor.GOLD),
                        lore("▸ Shift+ЛКМ з аркебузом або тримайте в лівій руці для вибору", NamedTextColor.YELLOW))));
        itemSpecs.put(ID_MUSKET_INCENDIARY, new ItemSpec(MusketAmmoType.INCENDIARY.material, MusketAmmoType.INCENDIARY.itemName, NamedTextColor.GOLD, true,
                List.of(lore("Набій із сіркою, смолою та пороховою оболонкою.", NamedTextColor.GRAY),
                        lore("▸ 15.0 шкоди | Дальність 55м | Підпалює ціль на 6с", NamedTextColor.GOLD),
                        lore("▸ Запалює дерево, багаття/сигнальні вогнища та детонує ТНТ!", NamedTextColor.RED),
                        lore("▸ Shift+ЛКМ з аркебузом або тримайте в лівій руці для вибору", NamedTextColor.YELLOW))));
        itemSpecs.put(ID_MUSKET_HOLLOW_POINT, new ItemSpec(MusketAmmoType.HOLLOW_POINT.material, MusketAmmoType.HOLLOW_POINT.itemName, NamedTextColor.RED, true,
                List.of(lore("М'яка надрізана куля, що плющиться всередині тіла.", NamedTextColor.GRAY),
                        lore("▸ 21.5 шкоди по легкій/безбронній цілі | Дальність 50м", NamedTextColor.RED),
                        lore("▸ 32с важкої кровотечі та контузія (Уповільнення II на 2.5с)", NamedTextColor.GOLD),
                        lore("▸ Плющиться об залізні/алмазні лати (лише 12% обходу)", NamedTextColor.GRAY))));
        itemSpecs.put(ID_STEEL_HALBERD, new ItemSpec(Material.IRON_AXE, "Кована Алебарда", NamedTextColor.AQUA, false,
                List.of(lore("Довга древкова зброя зі сталевим гаком для стягування вершників.", NamedTextColor.GRAY),
                        lore("▸ Дальність +1.1 блока | Вибиває вершників із коня чи човна", NamedTextColor.AQUA)),
                mainAttr(Attribute.ATTACK_DAMAGE, "halberd_dmg", 7.5),
                mainAttr(Attribute.ATTACK_SPEED, "halberd_spd", -3.1),
                mainAttr(Attribute.ENTITY_INTERACTION_RANGE, "halberd_reach", 1.1)));
        itemSpecs.put(ID_SPIKED_FLAIL, new ItemSpec(Material.IRON_SWORD, "Шипастий Ціп (Моргенштерн)", NamedTextColor.RED, false,
                List.of(lore("Шипаста куля на ланцюзі, що обходить блок щитом.", NamedTextColor.GRAY),
                        lore("▸ Пробиває 50% шкоди крізь щит та викликає кровотечу", NamedTextColor.RED)),
                mainAttr(Attribute.ATTACK_DAMAGE, "flail_dmg", 6.0),
                mainAttr(Attribute.ATTACK_SPEED, "flail_spd", -2.6)));
        itemSpecs.put(ID_CAVALRY_LANCE, new ItemSpec(Material.TRIDENT, "Кавалерійський Спис", NamedTextColor.YELLOW, false,
                List.of(lore("Довгий бойовий спис кінноти (не кидається, ПКМ — випад).", NamedTextColor.GRAY),
                        lore("▸ Дальність +1.4 | На коні: +110% шкоди та відкидання (3с)", NamedTextColor.GOLD)),
                mainAttr(Attribute.ATTACK_DAMAGE, "lance_dmg", 7.0),
                mainAttr(Attribute.ATTACK_SPEED, "lance_spd", -2.9),
                mainAttr(Attribute.ENTITY_INTERACTION_RANGE, "lance_reach", 1.4)));
        itemSpecs.put(ID_WARHAMMER, new ItemSpec(Material.MACE, "Бойовий Молот (Клевець)", NamedTextColor.DARK_AQUA, false,
                List.of(lore("Важкий бронебійний клевець проти лицарських лат і щитів.", NamedTextColor.GRAY),
                        lore("▸ +55% по залізних/алмазних латах, +2 зносу, контузія 2.5с", NamedTextColor.GOLD),
                        lore("▸ Вимикає підняті щити супротивників", NamedTextColor.RED)),
                mainAttr(Attribute.ATTACK_DAMAGE, "warhammer_dmg", 7.0),
                mainAttr(Attribute.ATTACK_SPEED, "warhammer_spd", -3.1)));
        itemSpecs.put(ID_SPIKED_SHIELD, new ItemSpec(Material.SHIELD, "Щит із Сталевими Шипами", NamedTextColor.WHITE, true,
                List.of(lore("Окутий залізними шипами дубовий щит для ближнього бою.", NamedTextColor.GRAY),
                        lore("▸ Блок удару повертає 3.5 ❤ шкоди, відштовхує й ранить", NamedTextColor.RED))));
        itemSpecs.put(ID_SCALE_CUIRASS, new ItemSpec(Material.IRON_CHESTPLATE, "Кована Луската Кіраса", NamedTextColor.GREEN, false,
                List.of(lore("Середній панцир із лусок на шкіряній та кольчужній основі.", NamedTextColor.GRAY),
                        lore("▸ -25% шкоди від стріл/куль, -15% від мечів (не важкі лати)", NamedTextColor.GREEN)),
                new AttrSpec(Attribute.ARMOR, "cuirass_armor", 5.0, EquipmentSlotGroup.CHEST),
                new AttrSpec(Attribute.ARMOR_TOUGHNESS, "cuirass_toughness", 1.5, EquipmentSlotGroup.CHEST)));
    }

    private List<Component> buildMusketLore(boolean loaded, boolean reloading, MusketAmmoType ammo) {
        MusketAmmoType effective = ammo != null ? ammo : MusketAmmoType.LEAD_BALL;
        Component state = loaded
                ? lore("▸ Стан: Заряджений [" + effective.shortName + "] (ПКМ — вогонь)", NamedTextColor.GREEN)
                : (reloading
                ? lore("▸ Стан: Заряджається [" + effective.shortName + "]...", NamedTextColor.YELLOW)
                : lore("▸ Стан: Розряджений | Набій: " + effective.shortName, NamedTextColor.RED));
        return List.of(
                lore("Дульнозарядна гнітова рушниця під 5 видів куль.", NamedTextColor.GRAY),
                state,
                lore("▸ ПКМ — зарядити / постріл | Shift+ЛКМ — змінити тип набою", NamedTextColor.GOLD),
                lore("▸ Куля в лівій руці має пріоритет при заряджанні", NamedTextColor.YELLOW)
        );
    }

    private void registerRecipes() {
        registerShaped("recipe_" + ID_ARQUEBUS_MUSKET, createItem(ID_ARQUEBUS_MUSKET, 1),
                new String[]{"BII", " FL", "  L"},
                Map.of('B', Material.IRON_BLOCK, 'I', Material.IRON_INGOT, 'F', Material.FLINT_AND_STEEL, 'L', Material.DARK_OAK_LOG));

        registerShapelessAmmoRecipe(ID_MUSKET_BALL, 4, recipe -> recipe
                .addIngredient(4, Material.IRON_NUGGET)
                .addIngredient(Material.GUNPOWDER)
                .addIngredient(Material.PAPER));
        registerShapelessAmmoRecipe(ID_MUSKET_BUCKSHOT, 4, recipe -> recipe
                .addIngredient(2, Material.IRON_NUGGET)
                .addIngredient(2, Material.FLINT)
                .addIngredient(Material.GUNPOWDER)
                .addIngredient(Material.PAPER));
        registerShapelessAmmoRecipe(ID_MUSKET_AP, 4, recipe -> recipe
                .addIngredient(Material.IRON_INGOT)
                .addIngredient(2, Material.IRON_NUGGET)
                .addIngredient(2, Material.GUNPOWDER)
                .addIngredient(Material.PAPER));
        registerShapelessAmmoRecipe(ID_MUSKET_INCENDIARY, 4, recipe -> recipe
                .addIngredient(2, Material.IRON_NUGGET)
                .addIngredient(Material.COAL)
                .addIngredient(Material.TORCH)
                .addIngredient(Material.GUNPOWDER)
                .addIngredient(Material.PAPER));
        registerShapelessAmmoRecipe(ID_MUSKET_HOLLOW_POINT, 4, recipe -> recipe
                .addIngredient(3, Material.IRON_NUGGET)
                .addIngredient(Material.GOLD_NUGGET)
                .addIngredient(Material.GUNPOWDER)
                .addIngredient(Material.PAPER));

        registerShaped("recipe_" + ID_STEEL_HALBERD, createItem(ID_STEEL_HALBERD, 1),
                new String[]{"IB ", "IS ", " S "}, Map.of('I', Material.IRON_INGOT, 'B', Material.IRON_BLOCK, 'S', Material.STICK));
        registerShaped("recipe_" + ID_SPIKED_FLAIL, createItem(ID_SPIKED_FLAIL, 1),
                new String[]{"NBN", " C ", " S "}, Map.of('N', Material.IRON_NUGGET, 'B', Material.IRON_BLOCK, 'C', Material.CHAIN, 'S', Material.STICK));
        registerShaped("recipe_" + ID_CAVALRY_LANCE, createItem(ID_CAVALRY_LANCE, 1),
                new String[]{"  I", "IS ", "SL "}, Map.of('I', Material.IRON_INGOT, 'S', Material.STICK, 'L', Material.LEATHER));
        registerShaped("recipe_" + ID_WARHAMMER, createItem(ID_WARHAMMER, 1),
                new String[]{"BIB", " S ", " S "}, Map.of('B', Material.IRON_BLOCK, 'I', Material.IRON_INGOT, 'S', Material.STICK));
        registerShaped("recipe_" + ID_SPIKED_SHIELD, createItem(ID_SPIKED_SHIELD, 1),
                new String[]{"NIN", "ISI", "NIN"}, Map.of('N', Material.IRON_NUGGET, 'I', Material.IRON_INGOT, 'S', Material.SHIELD));
        registerShaped("recipe_" + ID_SCALE_CUIRASS, createItem(ID_SCALE_CUIRASS, 1),
                new String[]{"LCL", "ICI", "III"}, Map.of('L', Material.LEATHER, 'C', Material.CHAIN, 'I', Material.IRON_INGOT));
    }

    private void registerShapelessAmmoRecipe(String id, int amount, java.util.function.Consumer<ShapelessRecipe> customizer) {
        NamespacedKey key = new NamespacedKey(plugin, "recipe_" + id);
        Bukkit.removeRecipe(key);
        ShapelessRecipe recipe = new ShapelessRecipe(key, createItem(id, amount));
        customizer.accept(recipe);
        Bukkit.addRecipe(recipe);
        registeredRecipes.add(key);
    }

    private void registerShaped(String keyName, ItemStack result, String[] shape, Map<Character, Material> ingredients) {
        NamespacedKey key = new NamespacedKey(plugin, keyName);
        Bukkit.removeRecipe(key);
        ShapedRecipe recipe = new ShapedRecipe(key, result);
        recipe.shape(shape);
        ingredients.forEach(recipe::setIngredient);
        Bukkit.addRecipe(recipe);
        registeredRecipes.add(key);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        Recipe recipe = event.getRecipe();
        NamespacedKey recipeKey = (recipe instanceof Keyed keyed) ? keyed.getKey() : null;
        boolean isOurRecipe = recipeKey != null && registeredRecipes.contains(recipeKey);
        for (ItemStack item : inv.getMatrix()) {
            String id = getCustomItemId(item);
            if (id == null || !itemSpecs.containsKey(id)) continue;
            if (!isOurRecipe || (ID_SPIKED_SHIELD.equals(id) && ("recipe_" + ID_SPIKED_SHIELD).equals(recipeKey.getKey()))) {
                inv.setResult(null);
                return;
            }
        }
    }

    // =========================================================================
    // ПЕРІОДИЧНА ЗАДАЧА: ЗАРЯДЖАННЯ АРКЕБУЗА ТА КРОВОТЕЧА МОБІВ
    // =========================================================================

    private void tickPeriodicTasks() {
        long now = System.currentTimeMillis();
        periodicCounter++;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isOnline()) continue;
            PlayerInventory inv = player.getInventory();
            ItemStack main = inv.getItemInMainHand(), off = inv.getItemInOffHand();
            for (int slot = 0; slot < inv.getSize(); slot++) {
                ItemStack stack = inv.getItem(slot);
                if (!isCustomItem(stack, ID_ARQUEBUS_MUSKET) || !stack.hasItemMeta()) continue;
                ItemMeta meta = stack.getItemMeta();
                PersistentDataContainer pdc = meta.getPersistentDataContainer();
                int loaded = pdc.getOrDefault(keys.musketLoaded, PersistentDataType.INTEGER, 0);
                long reloadAt = pdc.getOrDefault(keys.musketReloadAt, PersistentDataType.LONG, 0L);
                if (loaded != 0 || reloadAt <= 0L) continue;

                MusketAmmoType ammo = MusketAmmoType.fromIdOrDefault(pdc.get(keys.musketAmmo, PersistentDataType.STRING));
                boolean inMain = stack.equals(main), inOff = stack.equals(off);
                if (now >= reloadAt) {
                    pdc.set(keys.musketLoaded, PersistentDataType.INTEGER, 1);
                    pdc.set(keys.musketReloadAt, PersistentDataType.LONG, now);
                    meta.lore(buildMusketLore(true, false, ammo));
                    stack.setItemMeta(meta);
                    inv.setItem(slot, stack);
                    if (inMain || inOff) {
                        playFx(player.getLocation(), Sound.ITEM_CROSSBOW_LOADING_END, 1.0f, 1.15f,
                                Sound.BLOCK_DISPENSER_DISPENSE, 0.8f, 1.4f, null, 0, 0, 0);
                        player.sendActionBar(Component.text("Аркебуз заряджено [" + ammo.shortName + "]! (ПКМ — вогонь)",
                                NamedTextColor.GREEN).decoration(TextDecoration.BOLD, true));
                    }
                } else if (inMain) {
                    long rem = reloadAt - now;
                    int filled = (int) Math.min(8, Math.max(0, Math.round(((ammo.reloadMs - rem) / (double) ammo.reloadMs) * 8)));
                    bar(player, String.format(Locale.ROOT,
                            "Заряджання [%s] (%.1fс) [%s%s]",
                            ammo.shortName, rem / 1000.0, "█".repeat(filled), "░".repeat(8 - filled)), NamedTextColor.YELLOW);
                    if (rem <= 2100L && rem > 1850L) {
                        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_PISTON_EXTEND, 0.65f, 1.55f);
                    }
                }
            }
        }
        if (periodicCounter % 8 == 0 && !bleedingMobs.isEmpty()) tickBleedingMobs(periodicCounter % 16 == 0);
    }

    private void tickBleedingMobs(boolean dealDamage) {
        Iterator<UUID> it = bleedingMobs.iterator();
        while (it.hasNext()) {
            if (!(Bukkit.getEntity(it.next()) instanceof LivingEntity living) || living.isDead() || !living.isValid()) {
                it.remove();
                continue;
            }
            PersistentDataContainer pdc = living.getPersistentDataContainer();
            int next = Math.max(0, pdc.getOrDefault(keys.bleedingTicks, PersistentDataType.INTEGER, 0) - 2);
            if (next == 0) {
                pdc.remove(keys.bleedingTicks);
                it.remove();
            } else {
                pdc.set(keys.bleedingTicks, PersistentDataType.INTEGER, next);
            }
            living.getWorld().spawnParticle(Particle.BLOCK, living.getLocation().add(0, living.getHeight() * 0.5, 0),
                    10, 0.22, 0.28, 0.22, 0.02, bloodBlockData);
            if (dealDamage && !living.isDead()) {
                if (living.getHealth() > 1.2) {
                    living.setHealth(living.getHealth() - 1.0);
                    living.playHurtAnimation(0.0f);
                } else {
                    living.damage(1.5);
                }
            }
        }
    }

    // =========================================================================
    // ВЗАЄМОДІЯ З АРКЕБУЗОМ ТА СПИСОМ (ПКМ + SHIFT+ЛКМ + БАЛІСТИКА)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        Player player = event.getPlayer();
        ItemStack item = event.getItem();

        if ((action == Action.LEFT_CLICK_AIR || action == Action.LEFT_CLICK_BLOCK)
                && player.isSneaking()
                && event.getHand() == EquipmentSlot.HAND
                && isCustomItem(item, ID_ARQUEBUS_MUSKET)) {
            cycleMusketAmmo(player, player.getInventory().getItemInMainHand());
            event.setCancelled(true);
            return;
        }

        if (action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) {
            if (dispatchRightClickWeapon(player, item, event.getHand())) {
                event.setCancelled(true);
                return;
            }
            if (MusketAmmoType.fromId(getCustomItemId(item)) != null) {
                event.setUseItemInHand(Event.Result.DENY);
                if (event.getHand() == EquipmentSlot.HAND && !isInteractiveBlock(event.getClickedBlock())) {
                    bar(player, "Покладіть набій у лівій руці або виберіть Shift+ЛКМ з аркебузом!", NamedTextColor.YELLOW);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (dispatchRightClickWeapon(player, player.getInventory().getItem(event.getHand()), event.getHand())) {
            event.setCancelled(true);
        }
    }

    private boolean dispatchRightClickWeapon(Player player, ItemStack item, EquipmentSlot hand) {
        String customId = getCustomItemId(item);
        if (ID_ARQUEBUS_MUSKET.equals(customId)) {
            if (hand == EquipmentSlot.HAND) handleMusketRightClick(player, player.getInventory().getItemInMainHand());
            return true;
        }
        if (ID_CAVALRY_LANCE.equals(customId)) {
            if (hand == EquipmentSlot.HAND) handleLanceShortThrust(player);
            return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof Trident trident && isCustomItem(trident.getItemStack(), ID_CAVALRY_LANCE)) {
            event.setCancelled(true);
        }
    }

    private void cycleMusketAmmo(Player player, ItemStack musket) {
        if (!isCustomItem(musket, ID_ARQUEBUS_MUSKET) || !musket.hasItemMeta() || isDebounceActive(player.getUniqueId(), 160L)) {
            return;
        }
        ItemMeta meta = musket.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        int loaded = pdc.getOrDefault(keys.musketLoaded, PersistentDataType.INTEGER, 0);
        long reloadAt = pdc.getOrDefault(keys.musketReloadAt, PersistentDataType.LONG, 0L);
        MusketAmmoType current = MusketAmmoType.fromIdOrDefault(pdc.get(keys.musketAmmo, PersistentDataType.STRING));
        if (loaded == 1) {
            bar(player, "Аркебуз уже заряджено [" + current.shortName + "] — спочатку вистріліть!", NamedTextColor.YELLOW);
            return;
        }
        if (reloadAt > System.currentTimeMillis()) {
            bar(player, "Дочекайтеся завершення заряджання!", NamedTextColor.YELLOW);
            return;
        }

        MusketAmmoType next = current.next();
        pdc.set(keys.musketAmmo, PersistentDataType.STRING, next.id);
        meta.lore(buildMusketLore(false, false, next));
        musket.setItemMeta(meta);
        player.getInventory().setItemInMainHand(musket);
        player.getWorld().playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.45f);

        if (player.getGameMode() == GameMode.CREATIVE) {
            bar(player, "Набій: " + next.shortName + " (Креатив)", next.color);
        } else {
            int count = countMusketAmmo(player.getInventory(), next);
            bar(player, "Набій: " + next.shortName + " (у сумці: " + count + " шт.)",
                    count > 0 ? next.color : NamedTextColor.RED);
        }
    }

    private void handleMusketRightClick(Player player, ItemStack musket) {
        if (!isCustomItem(musket, ID_ARQUEBUS_MUSKET) || !musket.hasItemMeta() || isDebounceActive(player.getUniqueId(), 220L)) {
            return;
        }
        if (isPlayerShackled(player)) {
            bar(player, "Ви не можете стріляти з аркебуза у кайданах!", NamedTextColor.RED);
            return;
        }
        ItemMeta meta = musket.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        int loaded = pdc.getOrDefault(keys.musketLoaded, PersistentDataType.INTEGER, 0);
        long reloadAt = pdc.getOrDefault(keys.musketReloadAt, PersistentDataType.LONG, 0L);
        long now = System.currentTimeMillis();
        MusketAmmoType preferred = MusketAmmoType.fromIdOrDefault(pdc.get(keys.musketAmmo, PersistentDataType.STRING));

        if (loaded == 1 && now >= reloadAt || (loaded == 0 && reloadAt > 0L && now >= reloadAt)) {
            fireMusket(player, musket);
            return;
        }
        if (loaded == 0 && reloadAt > 0L) {
            bar(player, String.format(Locale.ROOT,
                    "Заряджання [%s] (%.1fс)...", preferred.shortName, (reloadAt - now) / 1000.0), NamedTextColor.YELLOW);
            return;
        }

        MusketAmmoType chosen = resolveAndConsumeAmmoForReload(player, preferred);
        if (chosen == null) {
            player.getWorld().playSound(player.getLocation(), Sound.BLOCK_DISPENSER_FAIL, 0.85f, 1.25f);
            bar(player, "Немає жодного мушкетного набою для заряджання!", NamedTextColor.RED);
            return;
        }

        pdc.set(keys.musketAmmo, PersistentDataType.STRING, chosen.id);
        pdc.set(keys.musketLoaded, PersistentDataType.INTEGER, 0);
        pdc.set(keys.musketReloadAt, PersistentDataType.LONG, now + chosen.reloadMs);
        meta.lore(buildMusketLore(false, true, chosen));
        musket.setItemMeta(meta);
        player.getInventory().setItemInMainHand(musket);

        Location loc = player.getLocation();
        playFx(loc, Sound.ITEM_FLINTANDSTEEL_USE, 1.0f, 0.9f, Sound.BLOCK_SAND_PLACE, 0.9f, 1.2f, null, 0, 0, 0);
        player.getWorld().playSound(loc, Sound.ITEM_CROSSBOW_LOADING_START, 0.95f, 0.85f);
        bar(player, String.format(Locale.ROOT, "Заряджання [%s] (%.1fс)...", chosen.shortName, chosen.reloadMs / 1000.0), NamedTextColor.YELLOW);
    }

    private static final class PelletAccumulator {
        int pelletsHit;
        double scaledBaseDamage;
        double desiredPostArmor;
        Location firstHitLoc;
        Vector shotDir;
        boolean secondaryPierce;

        PelletAccumulator(Location firstHitLoc, Vector shotDir, boolean secondaryPierce) {
            this.firstHitLoc = firstHitLoc;
            this.shotDir = shotDir;
            this.secondaryPierce = secondaryPierce;
        }
    }

    private void fireMusket(Player shooter, ItemStack musket) {
        ItemMeta meta = musket.getItemMeta();
        if (meta == null) return;
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        MusketAmmoType ammo = MusketAmmoType.fromIdOrDefault(pdc.get(keys.musketAmmo, PersistentDataType.STRING));

        pdc.set(keys.musketLoaded, PersistentDataType.INTEGER, 0);
        pdc.set(keys.musketReloadAt, PersistentDataType.LONG, 0L);
        meta.lore(buildMusketLore(false, false, ammo));
        musket.setItemMeta(meta);
        shooter.getInventory().setItemInMainHand(musket);
        if (shooter.getGameMode() != GameMode.CREATIVE) shooter.damageItemStack(EquipmentSlot.HAND, 1);

        Location eyeLoc = shooter.getEyeLocation();
        Vector baseDir = eyeLoc.getDirection().normalize();
        World world = shooter.getWorld();
        Location muzzle = eyeLoc.clone().add(baseDir.clone().multiply(1.05));

        playFx(muzzle, ammo.fireSound, 1.35f, ammo.firePitch,
                Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1.55f, 0.85f, Particle.CAMPFIRE_COSY_SMOKE, 18, 0.25, 0.025);
        world.spawnParticle(Particle.WHITE_SMOKE, muzzle, 16, 0.28, 0.24, 0.28, 0.03);
        world.spawnParticle(Particle.FLAME, muzzle, ammo == MusketAmmoType.INCENDIARY ? 18 : 10, 0.14, 0.14, 0.14, 0.04);
        spawnMuzzleFlash(world, muzzle, ammo.flashColor);

        Vector recoil = baseDir.clone().multiply(ammo == MusketAmmoType.BUCKSHOT ? -0.34 : -0.28);
        recoil.setY(Math.max(0.06, recoil.getY() * 0.45 + 0.08));
        shooter.setVelocity(shooter.getVelocity().add(recoil));

        Map<LivingEntity, PelletAccumulator> accumulated = new LinkedHashMap<>();
        int pelletCount = Math.max(1, ammo.pellets);

        for (int i = 0; i < pelletCount; i++) {
            Vector shotDir = ammo.spread > 0.0 ? randomSpreadDirection(baseDir, ammo.spread) : baseDir.clone();
            RayTraceResult hit = world.rayTrace(
                    eyeLoc, shotDir, ammo.range, FluidCollisionMode.NEVER, true, ammo == MusketAmmoType.BUCKSHOT ? 0.24 : 0.28,
                    e -> isValidMusketTarget(e, shooter, null),
                    block -> !isMusketPenetrableBlock(block));

            double traveled = hit != null ? hit.getHitPosition().distance(eyeLoc.toVector()) : ammo.range;
            traceMusketBulletPath(world, eyeLoc, shotDir, traveled, ammo, i == 0 || (i % 2 == 0));
            if (hit == null) continue;

            Location hitLoc = hit.getHitPosition().toLocation(world);
            if (hit.getHitEntity() instanceof LivingEntity target) {
                double falloff = 1.0;
                if (ammo == MusketAmmoType.BUCKSHOT && traveled > 8.0) {
                    double frac = Math.min(1.0, (traveled - 8.0) / Math.max(1.0, ammo.range - 8.0));
                    falloff = 1.0 - (0.55 * frac);
                }
                recordPelletHit(accumulated, target, ammo, hitLoc, shotDir, falloff, false);

                if (ammo == MusketAmmoType.ARMOR_PIERCING
                        && computeHeavyPlateArmorShare(target) < 0.50
                        && traveled + 1.1 < ammo.range) {
                    Location pierceStart = hitLoc.clone().add(shotDir.clone().multiply(0.9));
                    RayTraceResult secondHit = world.rayTrace(
                            pierceStart, shotDir, ammo.range - traveled - 0.9, FluidCollisionMode.NEVER, true, 0.26,
                            e -> isValidMusketTarget(e, shooter, target),
                            block -> !isMusketPenetrableBlock(block));
                    if (secondHit != null) {
                        double secondDist = secondHit.getHitPosition().distance(pierceStart.toVector());
                        traceMusketBulletPath(world, pierceStart, shotDir, secondDist, ammo, true);
                        if (secondHit.getHitEntity() instanceof LivingEntity secondTarget) {
                            recordPelletHit(accumulated, secondTarget, ammo,
                                    secondHit.getHitPosition().toLocation(world), shotDir, 0.60, true);
                        }
                    }
                }
            } else if (hit.getHitBlock() != null) {
                handleMusketBlockImpact(world, hit.getHitBlock(), hit.getHitBlockFace(), hitLoc, ammo, i == 0);
            }
        }

        if (!accumulated.isEmpty()) {
            applyAccumulatedMusketImpacts(shooter, ammo, accumulated);
        }
    }

    private void recordPelletHit(Map<LivingEntity, PelletAccumulator> map, LivingEntity target, MusketAmmoType ammo,
                                 Location hitLoc, Vector dir, double multiplier, boolean secondaryPierce) {
        double rawPellet = ammo.damage * multiplier;
        double armor = getAttributeValue(target, Attribute.ARMOR);
        double toughness = getAttributeValue(target, Attribute.ARMOR_TOUGHNESS);
        double heavyShare = computeHeavyPlateArmorShare(target);

        double desiredPost = rawPellet;
        if (armor > 0.0) {
            double vanillaPost = computeVanillaPostArmor(rawPellet, armor, toughness);
            double bypass = (heavyShare > 0.0 && ammo.heavyPlateBypass > 0.0)
                    ? ammo.heavyPlateBypass * heavyShare : 0.0;
            desiredPost = vanillaPost + bypass * Math.max(0.0, rawPellet - vanillaPost);
            if (ammo == MusketAmmoType.HOLLOW_POINT && heavyShare >= 0.45) {
                desiredPost *= 0.80;
            }
        }

        PelletAccumulator acc = map.computeIfAbsent(target,
                k -> new PelletAccumulator(hitLoc, dir, secondaryPierce));
        acc.pelletsHit++;
        acc.scaledBaseDamage += rawPellet;
        acc.desiredPostArmor += desiredPost;
    }

    private void applyAccumulatedMusketImpacts(Player shooter, MusketAmmoType ammo, Map<LivingEntity, PelletAccumulator> hits) {
        int confirmedCount = 0;
        int totalPellets = 0;
        boolean piercedShield = false;
        boolean piercedHeavy = false;
        boolean overPenetrated = false;

        for (Map.Entry<LivingEntity, PelletAccumulator> entry : hits.entrySet()) {
            LivingEntity target = entry.getKey();
            PelletAccumulator acc = entry.getValue();
            if (target.isDead() || !target.isValid()) continue;

            double armor = getAttributeValue(target, Attribute.ARMOR);
            double toughness = getAttributeValue(target, Attribute.ARMOR_TOUGHNESS);
            double heavyShare = computeHeavyPlateArmorShare(target);

            double damageToDeal = acc.scaledBaseDamage;
            if (armor > 0.0 && acc.desiredPostArmor > computeVanillaPostArmor(acc.scaledBaseDamage, armor, toughness)) {
                damageToDeal = solveRawDamageForPostArmor(acc.desiredPostArmor, armor, toughness, acc.scaledBaseDamage);
            } else if (ammo == MusketAmmoType.HOLLOW_POINT && heavyShare >= 0.45) {
                damageToDeal *= 0.80;
            }

            UUID targetId = target.getUniqueId();
            activeMusketShots.put(targetId, ammo);
            confirmedMusketHits.remove(targetId);
            if (target.getNoDamageTicks() > 0) target.setNoDamageTicks(0);
            try {
                target.damage(damageToDeal, directDamage(DamageType.ARROW, shooter, shooter.getEyeLocation()));
            } finally {
                activeMusketShots.remove(targetId);
            }
            if (!confirmedMusketHits.remove(targetId)) continue;

            confirmedCount++;
            totalPellets += acc.pelletsHit;
            if (acc.secondaryPierce) overPenetrated = true;

            World w = target.getWorld();
            w.spawnParticle(Particle.BLOCK, acc.firstHitLoc, 18, 0.25, 0.25, 0.25, 0.06, bloodBlockData);
            w.playSound(acc.firstHitLoc, Sound.ENTITY_PLAYER_HURT_SWEET_BERRY_BUSH, 1.1f, 0.8f);

            if (heavyShare > 0.0) {
                piercedHeavy = true;
                playFx(acc.firstHitLoc, Sound.BLOCK_ANVIL_HIT, 0.9f, 1.55f, null, 0, 0, Particle.ELECTRIC_SPARK, 14, 0.25, 0.12);
                if (ammo == MusketAmmoType.ARMOR_PIERCING) {
                    crushHeavyPlateDurability(target, 3);
                }
            }

            int bleedSec = ammo.bleedingSeconds;
            if (ammo == MusketAmmoType.HOLLOW_POINT && heavyShare <= 0.25) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 1, false, true, true));
                w.spawnParticle(Particle.BLOCK, target.getLocation().add(0, 1.0, 0), 22, 0.3, 0.35, 0.3, 0.08, bloodBlockData);
            } else if (ammo == MusketAmmoType.INCENDIARY) {
                target.setFireTicks(Math.max(target.getFireTicks(), 120));
                w.spawnParticle(Particle.FLAME, acc.firstHitLoc, 18, 0.25, 0.3, 0.25, 0.05);
                w.spawnParticle(Particle.LAVA, acc.firstHitLoc, 6, 0.18, 0.2, 0.18, 0.02);
                w.playSound(acc.firstHitLoc, Sound.ITEM_FIRECHARGE_USE, 0.9f, 1.1f);
            }

            if (ammo == MusketAmmoType.ARMOR_PIERCING && target instanceof Player def && def.getCooldown(Material.SHIELD) == 30) {
                piercedShield = true;
            }
            if (bleedSec > 0) addBleeding(target, bleedSec);
            applyHorizontalPush(target, acc.shotDir, ammo.knockback * (ammo == MusketAmmoType.BUCKSHOT ? Math.min(1.5, 0.4 + 0.18 * acc.pelletsHit) : 1.0), 0.16);
        }

        if (confirmedCount > 0) {
            StringBuilder msg = new StringBuilder("Влучання [").append(ammo.shortName).append("]!");
            if (ammo == MusketAmmoType.BUCKSHOT) {
                msg.append(" (").append(totalPellets).append(" дробин по ").append(confirmedCount).append(" ціл.)");
            } else if (overPenetrated) {
                msg.append(" (наскрізне пробиття!)");
            } else if (piercedShield) {
                msg.append(" (пробито щит + лати!)");
            } else if (piercedHeavy) {
                msg.append(" (пробито ").append((int) Math.round(ammo.heavyPlateBypass * 100)).append("% лат!)");
            }
            bar(shooter, msg.toString(), ammo.color);
        }
    }

    private void handleMusketBlockImpact(World world, Block block, BlockFace face, Location hitLoc, MusketAmmoType ammo, boolean playAudio) {
        world.spawnParticle(Particle.BLOCK, hitLoc, ammo == MusketAmmoType.BUCKSHOT ? 7 : 14, 0.15, 0.15, 0.15, 0.08, block.getBlockData());
        if (playAudio) {
            playFx(hitLoc, Sound.BLOCK_STONE_HIT, 1.1f, 0.7f, null, 0, 0, Particle.SMOKE, 8, 0.1, 0.02);
        }
        if (ammo == MusketAmmoType.INCENDIARY) {
            world.spawnParticle(Particle.FLAME, hitLoc, 14, 0.2, 0.2, 0.2, 0.04);
            world.playSound(hitLoc, Sound.ITEM_FIRECHARGE_USE, 0.85f, 1.15f);
            if (block.getBlockData() instanceof Campfire campfire && !campfire.isLit()) {
                campfire.setLit(true);
                block.setBlockData(campfire);
            } else if (block.getType() == Material.TNT) {
                block.setType(Material.AIR);
                world.spawn(block.getLocation().add(0.5, 0.5, 0.5), TNTPrimed.class, tnt -> tnt.setFuseTicks(30));
            } else if (face != null && block.getType().isBurnable()) {
                Block fireSpot = block.getRelative(face);
                if (fireSpot.getType().isAir()) fireSpot.setType(Material.FIRE);
            }
        }
    }

    private void traceMusketBulletPath(World world, Location startLoc, Vector dir, double distance, MusketAmmoType ammo, boolean spawnParticles) {
        Set<Block> touched = new HashSet<>();
        for (double d = 1.0; d <= distance; d += 0.5) {
            Location pt = startLoc.clone().add(dir.clone().multiply(d));
            if (spawnParticles && ((int) (d * 2)) % 3 == 0) {
                world.spawnParticle(Particle.SMOKE, pt, 1, 0.02, 0.02, 0.02, 0.0);
                world.spawnParticle(ammo.traceParticle, pt, 1, 0.02, 0.02, 0.02, 0.0);
            }
            Block block = pt.getBlock();
            if (!touched.add(block)) continue;
            if (isGlassBlock(block.getType())) {
                BlockData data = block.getBlockData();
                block.setType(Material.AIR);
                Location bLoc = block.getLocation().add(0.5, 0.5, 0.5);
                world.playSound(bLoc, Sound.BLOCK_GLASS_BREAK, 1.0f, 1.15f);
                world.spawnParticle(Particle.BLOCK, bLoc, 16, 0.25, 0.25, 0.25, 0.08, data);
            } else if (Tag.LEAVES.isTagged(block.getType())) {
                world.spawnParticle(Particle.BLOCK, block.getLocation().add(0.5, 0.5, 0.5),
                        6, 0.2, 0.2, 0.2, 0.04, block.getBlockData());
            }
        }
    }

    private void handleLanceShortThrust(Player player) {
        if (isDebounceActive(player.getUniqueId(), 200L)) return;
        if (isPlayerShackled(player)) {
            bar(player, "Ви не можете колоти списом у кайданах!", NamedTextColor.RED);
            return;
        }
        if (player.hasCooldown(Material.TRIDENT)) {
            bar(player, String.format(Locale.ROOT,
                    "Спис відновлюється після удару (%.1fс)...", player.getCooldown(Material.TRIDENT) / 20.0), NamedTextColor.YELLOW);
            return;
        }

        Location eye = player.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        World world = player.getWorld();
        world.playSound(eye, Sound.ITEM_TRIDENT_THROW, 0.9f, 0.75f);
        player.swingMainHand();
        for (double d = 1.2; d <= 4.3; d += 0.65) {
            world.spawnParticle(Particle.CRIT, eye.clone().add(dir.clone().multiply(d)), 2, 0.06, 0.06, 0.06, 0.01);
        }

        RayTraceResult hit = world.rayTrace(eye, dir, 4.5, FluidCollisionMode.NEVER, true, 0.35,
                e -> e instanceof LivingEntity le && !le.isDead() && !le.equals(player) && !le.equals(player.getVehicle()),
                block -> !block.isPassable());
        boolean mountedCharge = (player.getVehicle() instanceof AbstractHorse horse)
                && horse.getVelocity().lengthSquared() > LANCE_CHARGE_MIN_VEL_SQ;
        player.setCooldown(Material.TRIDENT, mountedCharge ? 60 : 40);

        if (hit != null && hit.getHitEntity() instanceof LivingEntity target) {
            activeLanceThrusts.add(player.getUniqueId());
            try {
                target.damage(mountedCharge ? 8.0 * 2.10 : 7.0, directDamage(DamageType.PLAYER_ATTACK, player, null));
            } finally {
                activeLanceThrusts.remove(player.getUniqueId());
            }
            applyHorizontalPush(target, dir, mountedCharge ? 1.55 : 0.75, mountedCharge ? 0.42 : 0.22);
            if (mountedCharge) {
                playFx(target.getLocation().add(0, 1.0, 0), Sound.ENTITY_IRON_GOLEM_ATTACK, 1.2f, 0.9f,
                        null, 0, 0, Particle.SWEEP_ATTACK, 3, 0.2, 0);
                bar(player, "Нищівний кавалерійський випад списом! (+110% шкоди, відкат 3с)", NamedTextColor.GOLD);
            } else {
                world.playSound(target.getLocation(), Sound.ITEM_TRIDENT_HIT, 1.0f, 0.95f);
            }
        }
    }

    // =========================================================================
    // БЛИЖНІЙ БІЙ, КЛЕВЕЦЬ, ШИПОВАНИЙ ЩИТ ТА ЛУСКАТА КІРАСА
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (event.getCause() == DamageCause.THORNS || activeThornsRetaliation.contains(target.getUniqueId())) return;

        MusketAmmoType musketAmmo = activeMusketShots.get(target.getUniqueId());
        boolean isMusketShot = (musketAmmo != null);
        if (musketAmmo == MusketAmmoType.ARMOR_PIERCING
                && target instanceof Player defender
                && defender.isBlocking()
                && event.isApplicable(DamageModifier.BLOCKING)
                && event.getDamage(DamageModifier.BLOCKING) < 0.0) {
            event.setDamage(DamageModifier.BLOCKING, -Math.max(0.0, event.getDamage()) * 0.45);
            EquipmentSlot raisedHand = defender.getHandRaised();
            defender.setCooldown(Material.SHIELD, 30);
            defender.clearActiveItem();
            if (defender.getGameMode() != GameMode.CREATIVE && raisedHand != null) defender.damageItemStack(raisedHand, 3);
            defender.getWorld().playSound(defender.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.15f, 1.25f);
            bar(defender, "Бронебійна куля прошила ваш щит!", NamedTextColor.RED);
        }

        boolean isMeleeHit = !isMusketShot && (event.getDamager() instanceof LivingEntity)
                && (event.getCause() == DamageCause.ENTITY_ATTACK || event.getCause() == DamageCause.ENTITY_SWEEP_ATTACK);
        boolean blockedWithSpikedShield = isMeleeHit && (target instanceof Player def)
                && def.isBlocking() && isBlockingWithSpikedShield(def)
                && event.isApplicable(DamageModifier.BLOCKING) && event.getDamage(DamageModifier.BLOCKING) < 0.0;

        if (isMeleeHit && event.getDamager() instanceof LivingEntity attacker) {
            String weaponId = getCustomItemId(getMainHandItem(attacker));
            if (weaponId != null) {
                switch (weaponId) {
                    case ID_STEEL_HALBERD -> handleHalberdDismount(attacker, target);
                    case ID_SPIKED_FLAIL -> handleSpikedFlailHit(event, attacker, target);
                    case ID_CAVALRY_LANCE -> handleCavalryLanceCharge(event, attacker, target);
                    case ID_WARHAMMER -> handleWarhammerSmash(event, attacker, target);
                    default -> { }
                }
            }
        }
        applyScaleCuirassMitigation(event, target, isMusketShot, isMeleeHit);
        if (blockedWithSpikedShield && target instanceof Player defender && event.getDamager() instanceof LivingEntity attacker) {
            handleSpikedShieldRetaliation(defender, attacker);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMusketDamageMonitor(EntityDamageByEntityEvent event) {
        UUID targetId = event.getEntity().getUniqueId();
        if (activeMusketShots.containsKey(targetId) && !event.isCancelled() && event.getFinalDamage() > 0.25) {
            confirmedMusketHits.add(targetId);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent event) {
        if (!(event.getVehicle() instanceof Boat boat) || boat.getPassengers().isEmpty()) return;
        if (!(event.getAttacker() instanceof Player attacker)
                || !isCustomItem(attacker.getInventory().getItemInMainHand(), ID_STEEL_HALBERD)) return;
        List<Entity> passengers = new ArrayList<>(boat.getPassengers());
        boat.eject();
        for (Entity p : passengers) {
            if (p instanceof LivingEntity rider && !rider.equals(attacker)) applyDismountKnockAndSound(attacker, rider);
        }
    }

    private void handleHalberdDismount(LivingEntity attacker, LivingEntity target) {
        Entity vehicle = target.getVehicle();
        if ((vehicle instanceof AbstractHorse || vehicle instanceof Boat) && !vehicle.equals(attacker)) {
            vehicle.eject();
            if (target.isInsideVehicle()) target.leaveVehicle();
            applyDismountKnockAndSound(attacker, target);
            return;
        }
        if (target instanceof AbstractHorse mount && !mount.getPassengers().isEmpty() && !mount.getPassengers().contains(attacker)) {
            List<Entity> riders = new ArrayList<>(mount.getPassengers());
            mount.eject();
            for (Entity p : riders) {
                if (p instanceof LivingEntity rider) applyDismountKnockAndSound(attacker, rider);
            }
        }
    }

    private void applyDismountKnockAndSound(LivingEntity attacker, LivingEntity rider) {
        Vector pull = rider.getLocation().toVector().subtract(attacker.getLocation().toVector()).setY(0);
        if (pull.lengthSquared() < 0.001) pull = attacker.getLocation().getDirection().setY(0);
        final Vector dismountVel = (pull.lengthSquared() > 0.001 ? pull.normalize().multiply(0.65) : new Vector()).setY(-0.35);
        rider.setVelocity(dismountVel);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (rider.isValid() && !rider.isDead()) rider.setVelocity(dismountVel);
        });

        playFx(rider.getLocation().add(0, 1.0, 0), Sound.ENTITY_HORSE_ARMOR, 1.15f, 0.75f,
                Sound.ENTITY_IRON_GOLEM_HURT, 0.9f, 1.35f, Particle.CRIT, 18, 0.35, 0.12);
        rider.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 35, 0, false, true, true));
        bar(rider, "🪝 Алебарда стягнула вас із сідла!", NamedTextColor.RED);
        bar(attacker, "🪝 Гак алебарди вибив вершника!", NamedTextColor.AQUA);
    }

    private void handleSpikedFlailHit(EntityDamageByEntityEvent event, LivingEntity attacker, LivingEntity target) {
        boolean blocked = (target instanceof Player def && def.isBlocking())
                && event.isApplicable(DamageModifier.BLOCKING) && event.getDamage(DamageModifier.BLOCKING) < 0.0;
        if (blocked) {
            event.setDamage(DamageModifier.BLOCKING, -Math.max(0.0, event.getDamage()) * 0.50);
            addBleeding(target, 14);
            Location loc = target.getLocation().add(0, 1.1, 0);
            playFx(loc, Sound.BLOCK_CHAIN_BREAK, 1.35f, 0.75f, Sound.BLOCK_ANVIL_HIT, 0.95f, 0.85f, Particle.CRIT, 16, 0.3, 0.1);
            target.getWorld().spawnParticle(Particle.BLOCK, loc, 12, 0.25, 0.25, 0.25, 0.05, bloodBlockData);
            bar(attacker, "⛓ Ціп обігнув щит цілі! (50% шкоди + кровотеча)", NamedTextColor.GOLD);
            bar(target, "⛓ Шипастий ціп перекинувся через ваш щит!", NamedTextColor.RED);
            return;
        }
        if ((!(attacker instanceof Player p) || p.getAttackCooldown() >= 0.80f) && ThreadLocalRandom.current().nextDouble() < 0.35) {
            addBleeding(target, 10);
        }
    }

    private void handleCavalryLanceCharge(EntityDamageByEntityEvent event, LivingEntity attacker, LivingEntity target) {
        if (!(attacker instanceof Player lancer) || activeLanceThrusts.contains(lancer.getUniqueId())) return;
        if (!(lancer.getVehicle() instanceof AbstractHorse horse) || target.equals(horse)) return;
        if (horse.getVelocity().lengthSquared() <= LANCE_CHARGE_MIN_VEL_SQ
                || lancer.hasCooldown(Material.TRIDENT) || lancer.getAttackCooldown() < 0.70f) return;

        event.setDamage(event.getDamage() * 2.10);
        lancer.setCooldown(Material.TRIDENT, 60);
        Vector dir = lancer.getLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 0.001) dir = target.getLocation().toVector().subtract(lancer.getLocation().toVector()).setY(0);
        applyHorizontalPush(target, dir, 1.65, 0.45);

        Location loc = target.getLocation().add(0, 1.0, 0);
        playFx(loc, Sound.ENTITY_IRON_GOLEM_ATTACK, 1.25f, 0.95f, Sound.ITEM_TRIDENT_HIT, 1.1f, 0.85f, Particle.CRIT, 24, 0.4, 0.14);
        target.getWorld().spawnParticle(Particle.SWEEP_ATTACK, loc, 4, 0.3, 0.25, 0.3, 0.0);
        bar(lancer, "🐎 Таранний удар списом! (+110% шкоди, відкат 3с)", NamedTextColor.GOLD);
    }

    private void handleWarhammerSmash(EntityDamageByEntityEvent event, LivingEntity attacker, LivingEntity target) {
        // Нейтралізація ванільного бонусу висоти падіння / Wind Burst булави
        if (attacker.getFallDistance() > 1.5f) {
            event.setDamage(Math.min(event.getDamage(), (attacker instanceof Player p && p.getAttackCooldown() < 0.85f) ? 6.5 : 10.5));
        }

        boolean shieldBlocked = false;
        if (target instanceof Player defender && defender.isBlocking()) {
            shieldBlocked = event.isApplicable(DamageModifier.BLOCKING) && event.getDamage(DamageModifier.BLOCKING) < 0.0;
            EquipmentSlot raisedHand = defender.getHandRaised();
            defender.setCooldown(Material.SHIELD, 100);
            defender.clearActiveItem();
            if (defender.getGameMode() != GameMode.CREATIVE && raisedHand != null) defender.damageItemStack(raisedHand, 2);
            defender.getWorld().playSound(defender.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.25f, 0.85f);
            bar(defender, "🔨 Клевець розтрощив ваш блок щитом!", NamedTextColor.RED);
            bar(attacker, "🔨 Молот збив щит ворога!", NamedTextColor.GOLD);
        }
        if (shieldBlocked || countHeavyPlateArmorPieces(target) == 0) return;

        event.setDamage(event.getDamage() * 1.55);
        crushHeavyPlateDurability(target, 2);
        target.addPotionEffect(new PotionEffect(PotionEffectType.NAUSEA, 50, 0, false, true, true));
        target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 0, false, true, true));

        Location loc = target.getLocation().add(0, 1.1, 0);
        playFx(loc, Sound.BLOCK_ANVIL_LAND, 0.9f, 1.15f, Sound.ENTITY_IRON_GOLEM_HURT, 1.0f, 0.7f, Particle.CRIT, 20, 0.3, 0.12);
        target.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, loc, 16, 0.3, 0.35, 0.3, 0.1);
        bar(attacker, "🔨 Клевець зім'яв важкі лати! (+55% шкоди та оглушення 2.5с)", NamedTextColor.GOLD);
        bar(target, "💫 Важкий молот прогнув ваші лати — контузія 2.5с!", NamedTextColor.RED);
    }

    private void applyScaleCuirassMitigation(EntityDamageByEntityEvent event, LivingEntity target, boolean isMusketShot, boolean isMeleeHit) {
        EntityEquipment eq = target.getEquipment();
        if (eq == null || !isCustomItem(eq.getChestplate(), ID_SCALE_CUIRASS)) return;
        if (isMusketShot || event.getDamager() instanceof Projectile || event.getCause() == DamageCause.PROJECTILE) {
            event.setDamage(event.getDamage() * 0.75);
            playFx(target.getLocation().add(0, 1.1, 0), Sound.BLOCK_CHAIN_HIT, 0.85f, 1.45f, null, 0, 0, Particle.CRIT, 7, 0.25, 0.08);
            return;
        }
        if (isMeleeHit && event.getDamager() instanceof LivingEntity attacker) {
            ItemStack weapon = getMainHandItem(attacker);
            if (weapon != null && Tag.ITEMS_SWORDS.isTagged(weapon.getType()) && !isCustomItem(weapon, ID_SPIKED_FLAIL)) {
                event.setDamage(event.getDamage() * 0.85);
                playFx(target.getLocation().add(0, 1.1, 0), Sound.BLOCK_CHAIN_HIT, 0.75f, 1.25f, null, 0, 0, Particle.CRIT, 5, 0.2, 0.06);
            }
        }
    }

    private void handleSpikedShieldRetaliation(Player defender, LivingEntity attacker) {
        if (attacker.equals(defender) || attacker.isDead()) return;
        long now = System.currentTimeMillis();
        Long last = shieldThornsCooldown.get(attacker.getUniqueId());
        if (last != null && (now - last) < 150L) return;
        shieldThornsCooldown.put(attacker.getUniqueId(), now);

        activeThornsRetaliation.add(attacker.getUniqueId());
        try {
            attacker.damage(SPIKED_SHIELD_THORNS, directDamage(DamageType.THORNS, defender, defender.getLocation()));
        } finally {
            activeThornsRetaliation.remove(attacker.getUniqueId());
        }

        applyHorizontalPush(attacker, attacker.getLocation().toVector().subtract(defender.getLocation().toVector()), 0.55, 0.24);
        addBleeding(attacker, 12);
        Location loc = attacker.getLocation().add(0, 1.0, 0);
        playFx(loc, Sound.ITEM_SHIELD_BLOCK, 1.05f, 1.35f,
                Sound.ENTITY_PLAYER_HURT_SWEET_BERRY_BUSH, 1.0f, 0.75f, Particle.CRIT, 14, 0.25, 0.1);
        attacker.getWorld().spawnParticle(Particle.BLOCK, loc, 10, 0.2, 0.25, 0.2, 0.04, bloodBlockData);
        bar(defender, "🛡 Шипи щита пронизали нападника! (3.5 ❤ + кровотеча)", NamedTextColor.GOLD);
        bar(attacker, "🩸 Ви напоролися на сталеві шипи щита!", NamedTextColor.RED);
    }

    // =========================================================================
    // ДОПОМІЖНІ МЕТОДИ БРОНІ, КРОВОТЕЧІ, БАЛІСТИКИ ТА ЕФЕКТІВ
    // =========================================================================

    private void addBleeding(LivingEntity target, int secondsToAdd) {
        if (target == null || target.isDead()) return;
        if (target instanceof Player p && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) return;
        PersistentDataContainer pdc = target.getPersistentDataContainer();
        int updated = Math.min(60, Math.max(0, pdc.getOrDefault(keys.bleedingTicks, PersistentDataType.INTEGER, 0)) + secondsToAdd);
        pdc.set(keys.bleedingTicks, PersistentDataType.INTEGER, updated);
        if (target instanceof Player player) {
            player.sendActionBar(Component.text("🩸 Глибока кровотеча (" + updated + " с) — перев'яжіть рану бинтом!",
                    NamedTextColor.RED).decoration(TextDecoration.BOLD, true));
        } else {
            bleedingMobs.add(target.getUniqueId());
        }
    }

    private boolean isHeavyPlateArmorPiece(ItemStack item) {
        return item != null && !item.getType().isAir()
                && !isCustomItem(item, ID_SCALE_CUIRASS)
                && HEAVY_PLATE_POINTS.containsKey(item.getType());
    }

    private int countHeavyPlateArmorPieces(LivingEntity target) {
        EntityEquipment eq = target.getEquipment();
        if (eq == null) return 0;
        int count = 0;
        for (ItemStack armor : eq.getArmorContents()) {
            if (isHeavyPlateArmorPiece(armor)) count++;
        }
        return count;
    }

    private double computeHeavyPlateArmorShare(LivingEntity target) {
        EntityEquipment eq = target.getEquipment();
        if (eq == null) return 0.0;
        double heavyPoints = 0.0;
        for (ItemStack armor : eq.getArmorContents()) {
            if (isHeavyPlateArmorPiece(armor)) heavyPoints += HEAVY_PLATE_POINTS.getOrDefault(armor.getType(), 0.0);
        }
        return heavyPoints <= 0.0 ? 0.0 : Math.min(1.0, heavyPoints / Math.max(1.0, getAttributeValue(target, Attribute.ARMOR)));
    }

    private void crushHeavyPlateDurability(LivingEntity target, int extraDamage) {
        EntityEquipment eq = target.getEquipment();
        if (eq == null || (target instanceof Player p && p.getGameMode() == GameMode.CREATIVE)) return;
        for (EquipmentSlot slot : ARMOR_SLOTS) {
            ItemStack piece = eq.getItem(slot);
            if (!isHeavyPlateArmorPiece(piece)) continue;
            if (target instanceof Player player) {
                player.damageItemStack(slot, extraDamage);
            } else if (piece.getItemMeta() instanceof Damageable dmg) {
                int nextDmg = dmg.getDamage() + extraDamage;
                if (nextDmg >= piece.getType().getMaxDurability()) {
                    eq.setItem(slot, null);
                    target.getWorld().playSound(target.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.0f, 0.9f);
                } else {
                    dmg.setDamage(nextDmg);
                    piece.setItemMeta(dmg);
                    eq.setItem(slot, piece);
                }
            }
        }
    }

    private boolean isBlockingWithSpikedShield(Player defender) {
        if (isCustomItem(defender.getActiveItem(), ID_SPIKED_SHIELD)) return true;
        EquipmentSlot raised = defender.getHandRaised();
        return raised != null && isCustomItem(defender.getInventory().getItem(raised), ID_SPIKED_SHIELD);
    }

    private MusketAmmoType resolveAndConsumeAmmoForReload(Player player, MusketAmmoType preferred) {
        PlayerInventory inv = player.getInventory();
        ItemStack offhand = inv.getItemInOffHand();
        MusketAmmoType offType = MusketAmmoType.fromId(getCustomItemId(offhand));
        boolean creative = player.getGameMode() == GameMode.CREATIVE;

        if (offType != null) {
            if (!creative) offhand.setAmount(offhand.getAmount() - 1);
            return offType;
        }
        if (creative) return preferred;
        if (consumeOneAmmo(inv, preferred)) return preferred;
        for (MusketAmmoType fallback : MusketAmmoType.values()) {
            if (fallback != preferred && consumeOneAmmo(inv, fallback)) return fallback;
        }
        return null;
    }

    private boolean consumeOneAmmo(PlayerInventory inv, MusketAmmoType ammo) {
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (isCustomItem(item, ammo.id)) {
                item.setAmount(item.getAmount() - 1);
                return true;
            }
        }
        return false;
    }

    private int countMusketAmmo(PlayerInventory inv, MusketAmmoType ammo) {
        int total = 0;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (isCustomItem(item, ammo.id)) total += item.getAmount();
        }
        return total;
    }

    private boolean isValidMusketTarget(Entity entity, Player shooter, LivingEntity exclude) {
        if (!(entity instanceof LivingEntity le) || le.isDead() || le.equals(shooter)
                || le.equals(shooter.getVehicle()) || (exclude != null && le.equals(exclude))) {
            return false;
        }
        return !(le instanceof Player p && (p.getGameMode() == GameMode.SPECTATOR || p.getGameMode() == GameMode.CREATIVE));
    }

    private boolean isInteractiveBlock(Block block) {
        return block != null && block.getType().isInteractable();
    }

    private Vector randomSpreadDirection(Vector baseDir, double maxSpreadRad) {
        ThreadLocalRandom rng = ThreadLocalRandom.current();
        double ox = (rng.nextDouble() - 0.5) * 2.0 * maxSpreadRad;
        double oy = (rng.nextDouble() - 0.5) * 2.0 * maxSpreadRad;
        double oz = (rng.nextDouble() - 0.5) * 2.0 * maxSpreadRad;
        return baseDir.clone().add(new Vector(ox, oy, oz)).normalize();
    }

    private void spawnMuzzleFlash(World world, Location loc, Color color) {
        try {
            if (Particle.FLASH.getDataType() == Color.class) {
                world.spawnParticle(Particle.FLASH, loc, 1, 0, 0, 0, 0, color);
            } else {
                world.spawnParticle(Particle.FLASH, loc, 1, 0, 0, 0, 0);
            }
        } catch (IllegalArgumentException ignored) {
            world.spawnParticle(Particle.LAVA, loc, 4, 0.08, 0.08, 0.08, 0.02);
        }
    }

    private boolean isMusketPenetrableBlock(Block block) {
        if (block == null || block.isPassable()) return true;
        Material type = block.getType();
        return Tag.LEAVES.isTagged(type) || isGlassBlock(type);
    }

    private boolean isGlassBlock(Material type) {
        String name = type.name();
        return type == Material.GLASS || type == Material.TINTED_GLASS || type == Material.GLASS_PANE
                || name.endsWith("_STAINED_GLASS") || name.endsWith("_STAINED_GLASS_PANE");
    }

    private void applyHorizontalPush(LivingEntity target, Vector dir, double horizontal, double vertical) {
        Vector flat = dir.clone().setY(0);
        if (flat.lengthSquared() > 0.001) {
            target.setVelocity(target.getVelocity().add(flat.normalize().multiply(horizontal).setY(vertical)));
        }
    }

    private DamageSource directDamage(DamageType type, Entity source, Location loc) {
        DamageSource.Builder builder = DamageSource.builder(type).withCausingEntity(source).withDirectEntity(source);
        if (loc != null) builder.withDamageLocation(loc);
        return builder.build();
    }

    private void playFx(Location loc, Sound s1, float v1, float p1, Sound s2, float v2, float p2,
                        Particle part, int count, double spread, double speed) {
        World world = loc.getWorld();
        if (world == null) return;
        if (s1 != null) world.playSound(loc, s1, v1, p1);
        if (s2 != null) world.playSound(loc, s2, v2, p2);
        if (part != null && count > 0) world.spawnParticle(part, loc, count, spread, spread, spread, speed);
    }

    private void bar(Entity entity, String msg, NamedTextColor color) {
        if (entity instanceof Player p) p.sendActionBar(Component.text(msg, color));
    }

    private ItemStack getMainHandItem(LivingEntity entity) {
        EntityEquipment eq = entity.getEquipment();
        return eq != null ? eq.getItemInMainHand() : null;
    }

    private double getAttributeValue(LivingEntity entity, Attribute attribute) {
        AttributeInstance instance = entity.getAttribute(attribute);
        return instance != null ? instance.getValue() : 0.0;
    }

    private double computeVanillaPostArmor(double damage, double armor, double toughness) {
        double effective = Math.max(armor / 5.0, armor - (4.0 * damage) / (toughness + 8.0));
        return damage * (1.0 - Math.min(20.0, Math.max(0.0, effective)) / 25.0);
    }

    private double solveRawDamageForPostArmor(double desiredPost, double armor, double toughness, double minRaw) {
        double lo = minRaw, hi = Math.max(minRaw * 4.0, desiredPost * 6.0);
        for (int i = 0; i < 18; i++) {
            double mid = (lo + hi) * 0.5;
            if (computeVanillaPostArmor(mid, armor, toughness) < desiredPost) lo = mid;
            else hi = mid;
        }
        return (lo + hi) * 0.5;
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

    private static AttrSpec mainAttr(Attribute attr, String key, double amount) {
        return new AttrSpec(attr, key, amount, EquipmentSlotGroup.MAINHAND);
    }

    private Component lore(String text, NamedTextColor color) {
        return Component.text(text, color).decoration(TextDecoration.ITALIC, false);
    }
}
