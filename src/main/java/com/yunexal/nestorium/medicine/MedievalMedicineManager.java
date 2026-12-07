package com.yunexal.nestorium.medicine;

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
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Менеджер середньовічної польової хірургії, травництва, зупинки артеріальних
 * кровотеч, лікування переломів та екстреного припікання ран розжареним клинком.
 */
public class MedievalMedicineManager implements Listener {

    public static final String ID_LINEN_BANDAGE = "linen_bandage";
    public static final String ID_HERB_POULTICE = "herbal_poultice";
    public static final String ID_WOODEN_SPLINT = "wooden_splint";
    public static final String ID_CHIRURGEON_SALVE = "chirurgeon_salve";

    public static final int DEFAULT_BLEEDING_SECONDS = 60;
    public static final int DEFAULT_FRACTURE_SECONDS = 120;
    public static final double HEAVY_HIT_DAMAGE_THRESHOLD = 5.5;
    public static final double BLEEDING_CHANCE = 0.30;
    public static final double FRACTURE_FALL_DAMAGE_THRESHOLD = 7.5;
    public static final int CAUTERIZE_MIN_METAL_TEMP = 300;

    private static final int AMBIENT_METAL_TEMP = 20;
    private static final int MAX_FORGE_TEMP = 850;
    private static final double COOLING_RATE_PER_SECOND = (MAX_FORGE_TEMP - AMBIENT_METAL_TEMP) / 90.0;

    private static final Set<DamageCause> BLEEDING_CAUSES = Set.of(
            DamageCause.ENTITY_ATTACK,
            DamageCause.ENTITY_SWEEP_ATTACK,
            DamageCause.PROJECTILE,
            DamageCause.BLOCK_EXPLOSION,
            DamageCause.ENTITY_EXPLOSION
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Map<UUID, Long> interactionCooldowns = new HashMap<>();
    private final BlockData bloodParticleData = Material.REDSTONE_BLOCK.createBlockData();

    private BukkitTask medicineTask;
    private boolean bleedDamageToggle = false;

    public MedievalMedicineManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
    }

    /**
     * Реєструє рецепти середньовічної медицини та запускає періодичну задачу кровотеч і переломів.
     */
    public void start() {
        registerRecipes();
        startPeriodicTask();
    }

    /**
     * Зупиняє періодичну задачу та прибирає рецепти під час вимкнення плагіна.
     */
    public void shutdown() {
        if (medicineTask != null) {
            medicineTask.cancel();
            medicineTask = null;
        }
        for (NamespacedKey key : registeredRecipes) {
            Bukkit.removeRecipe(key);
        }
        registeredRecipes.clear();
        interactionCooldowns.clear();
    }

    // =========================================================================
    // КАСТОМНІ МЕДИЧНІ ПРЕДМЕТИ ТА КРАФТИ
    // =========================================================================

    public List<String> getItemIds() {
        return List.of(
                ID_LINEN_BANDAGE,
                ID_HERB_POULTICE,
                ID_WOODEN_SPLINT,
                ID_CHIRURGEON_SALVE
        );
    }

    /**
     * Створює кастомний медичний предмет за його ідентифікатором.
     */
    public ItemStack createItem(String id, int amount) {
        if (id == null) {
            return null;
        }
        int safeAmount = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_LINEN_BANDAGE, "bandage" -> createLinenBandage(safeAmount);
            case ID_HERB_POULTICE, "poultice" -> createHerbalPoultice(safeAmount);
            case ID_WOODEN_SPLINT, "splint" -> createWoodenSplint(safeAmount);
            case ID_CHIRURGEON_SALVE, "salve" -> createChirurgeonSalve(safeAmount);
            default -> null;
        };
    }

    public ItemStack createLinenBandage(int amount) {
        ItemStack stack = new ItemStack(Material.PAPER, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Лляний Перев'язувальний Бинт", NamedTextColor.WHITE)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("Щільні смуги вивареного льону та вовни", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("для тугого тампонування глибоких січених ран.", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.empty());
            lore.add(Component.text("▸ Зупиняє артеріальну кровотечу", NamedTextColor.RED)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ Відновлює 3.0 ❤ здоров'я", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ ПКМ — перев'язати себе або пораненого союзника", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_LINEN_BANDAGE);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public ItemStack createHerbalPoultice(int amount) {
        ItemStack stack = new ItemStack(Material.GREEN_DYE, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Цілющий Трав'яний Компрес", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("Розтерте зілля кульбаби, папороті й меду,", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("загорнуте у пергамент для витягування трутизни.", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.empty());
            lore.add(Component.text("▸ Зупиняє кровотечу та очищує рану", NamedTextColor.RED)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ Знімає Отруєння, Висушування та Нудоту", NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ Надає Регенерацію I на 12 секунд", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ ПКМ — накласти собі або союзнику", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_HERB_POULTICE);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public ItemStack createWoodenSplint(int amount) {
        ItemStack stack = new ItemStack(Material.STICK, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Дерев'яна Хірургічна Шина", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("Міцні дерев'яні лубки зі шкіряними ременями", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("для надійної фіксації зламаної кінцівки.", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.empty());
            lore.add(Component.text("▸ Миттєво вправляє перелом ноги", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ Знімає кульгавість (Сповільнення I)", NamedTextColor.GREEN)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ ПКМ — накласти шину собі або товаришу", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_WOODEN_SPLINT);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public ItemStack createChirurgeonSalve(int amount) {
        ItemStack stack = new ItemStack(Material.GLISTERING_MELON_SLICE, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Бальзам Польового Хірурга", NamedTextColor.LIGHT_PURPLE)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            List<Component> lore = new ArrayList<>();
            lore.add(Component.text("Густий еліксир цехових цирульників із меду,", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("сяючих ягід та рідкісних алхімічних витяжок.", NamedTextColor.GRAY)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.empty());
            lore.add(Component.text("▸ Миттєво зупиняє кровотечу та тамує біль", NamedTextColor.RED)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ Знімає Отруєння, Висушування та Нудоту", NamedTextColor.AQUA)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ Надає Регенерацію II (12 с) та +4.0 ❤", NamedTextColor.LIGHT_PURPLE)
                    .decoration(TextDecoration.ITALIC, false));
            lore.add(Component.text("▸ ПКМ — обробити рани собі або союзнику", NamedTextColor.YELLOW)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_CHIRURGEON_SALVE);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void registerRecipes() {
        // 1. Лляний Перев'язувальний Бинт (2 шт): 2 PAPER + 2 STRING + 1 WHITE_WOOL
        NamespacedKey bandageKey = new NamespacedKey(plugin, ID_LINEN_BANDAGE);
        Bukkit.removeRecipe(bandageKey);
        ShapedRecipe bandageRecipe = new ShapedRecipe(bandageKey, createLinenBandage(2));
        bandageRecipe.shape("SPS", " W ", " P ");
        bandageRecipe.setIngredient('P', Material.PAPER);
        bandageRecipe.setIngredient('S', Material.STRING);
        bandageRecipe.setIngredient('W', Material.WHITE_WOOL);
        Bukkit.addRecipe(bandageRecipe);
        registeredRecipes.add(bandageKey);

        // 2. Цілющий Трав'яний Компрес (2 шт): PAPER + (HONEY_BOTTLE / SWEET_BERRIES) + (KELP / DANDELION / FERN)
        NamespacedKey poulticeKey = new NamespacedKey(plugin, ID_HERB_POULTICE);
        Bukkit.removeRecipe(poulticeKey);
        ShapelessRecipe poulticeRecipe = new ShapelessRecipe(poulticeKey, createHerbalPoultice(2));
        poulticeRecipe.addIngredient(Material.PAPER);
        poulticeRecipe.addIngredient(new RecipeChoice.MaterialChoice(
                Material.HONEY_BOTTLE,
                Material.SWEET_BERRIES
        ));
        poulticeRecipe.addIngredient(new RecipeChoice.MaterialChoice(
                Material.KELP,
                Material.DANDELION,
                Material.FERN
        ));
        Bukkit.addRecipe(poulticeRecipe);
        registeredRecipes.add(poulticeKey);

        // 3. Дерев'яна Хірургічна Шина (1 шт): 4 STICK + 2 STRING + 1 LEATHER
        NamespacedKey splintKey = new NamespacedKey(plugin, ID_WOODEN_SPLINT);
        Bukkit.removeRecipe(splintKey);
        ShapedRecipe splintRecipe = new ShapedRecipe(splintKey, createWoodenSplint(1));
        splintRecipe.shape("STS", " L ", "STS");
        splintRecipe.setIngredient('S', Material.STICK);
        splintRecipe.setIngredient('T', Material.STRING);
        splintRecipe.setIngredient('L', Material.LEATHER);
        Bukkit.addRecipe(splintRecipe);
        registeredRecipes.add(splintKey);

        // 4. Бальзам Польового Хірурга (1 шт): HONEY_BOTTLE + GLOW_BERRIES + (GOLDEN_CARROT / GHAST_TEAR / FERMENTED_SPIDER_EYE)
        NamespacedKey salveKey = new NamespacedKey(plugin, ID_CHIRURGEON_SALVE);
        Bukkit.removeRecipe(salveKey);
        ShapelessRecipe salveRecipe = new ShapelessRecipe(salveKey, createChirurgeonSalve(1));
        salveRecipe.addIngredient(Material.HONEY_BOTTLE);
        salveRecipe.addIngredient(Material.GLOW_BERRIES);
        salveRecipe.addIngredient(new RecipeChoice.MaterialChoice(
                Material.GOLDEN_CARROT,
                Material.GHAST_TEAR,
                Material.FERMENTED_SPIDER_EYE
        ));
        Bukkit.addRecipe(salveRecipe);
        registeredRecipes.add(salveKey);
    }

    public boolean isCustomItem(ItemStack item, String expectedId) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return false;
        }
        String found = item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
        return expectedId.equals(found);
    }

    public String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    // =========================================================================
    // ОТРИМАННЯ ТРАВМ: АРТЕРІАЛЬНА КРОВОТЕЧА ТА ПЕРЕЛОМ НОГИ
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        double finalDamage = event.getFinalDamage();
        DamageCause cause = event.getCause();

        // 1. Сильне падіння (>= 7.5 фінальної шкоди) -> Перелом Ноги (120 секунд)
        if (cause == DamageCause.FALL && finalDamage >= FRACTURE_FALL_DAMAGE_THRESHOLD) {
            if (player.getHealth() - finalDamage <= 0.0) {
                return;
            }
            inflictFracture(player, DEFAULT_FRACTURE_SECONDS);
            return;
        }

        // 2. Важкі бойові поранення (>= 5.5 фінальної шкоди) -> 30% шанс Артеріальної Кровотечі (60 секунд)
        if (BLEEDING_CAUSES.contains(cause) && finalDamage >= HEAVY_HIT_DAMAGE_THRESHOLD) {
            if (player.getHealth() - finalDamage <= 0.0) {
                return;
            }
            if (ThreadLocalRandom.current().nextDouble() < BLEEDING_CHANCE) {
                inflictBleeding(player, DEFAULT_BLEEDING_SECONDS);
            }
        }
    }

    public void inflictBleeding(Player player, int seconds) {
        int current = getBleedingSeconds(player);
        int updated = Math.max(current, seconds);
        setBleedingSeconds(player, updated);

        Location loc = player.getLocation().add(0, 1.0, 0);
        World world = player.getWorld();
        world.playSound(loc, Sound.ENTITY_PLAYER_HURT_SWEET_BERRY_BUSH, 1.0f, 0.75f);
        world.playSound(loc, Sound.BLOCK_HONEY_BLOCK_BREAK, 0.9f, 0.65f);
        world.spawnParticle(Particle.BLOCK, loc, 24, 0.3, 0.35, 0.3, 0.05, bloodParticleData);

        if (current <= 0) {
            player.sendMessage(Component.text("🩸 [Хірургія] ", NamedTextColor.DARK_RED)
                    .append(Component.text("Важкий удар розсік артерію! У вас почалася ", NamedTextColor.RED))
                    .append(Component.text("Артеріальна Кровотеча (" + updated + " с)", NamedTextColor.DARK_RED)
                            .decoration(TextDecoration.BOLD, true))
                    .append(Component.text("! Негайно використайте ", NamedTextColor.RED))
                    .append(Component.text("Лляний Бинт", NamedTextColor.WHITE))
                    .append(Component.text(" або припечіть рану розжареним клинком (", NamedTextColor.RED))
                    .append(Component.text("Shift + ПКМ", NamedTextColor.GOLD))
                    .append(Component.text(")!", NamedTextColor.RED)));
        }

        player.sendActionBar(Component.text(
                "🩸 Кровотеча (ще " + updated + " с) — перев'яжіть рану бинтом або припечіть розжареним клинком!",
                NamedTextColor.RED).decoration(TextDecoration.BOLD, true));
    }

    public void inflictFracture(Player player, int seconds) {
        int current = getFractureSeconds(player);
        int updated = Math.max(current, seconds);
        setFractureSeconds(player, updated);

        player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 0, false, false, true));

        Location loc = player.getLocation().add(0, 0.5, 0);
        World world = player.getWorld();
        world.playSound(loc, Sound.ENTITY_SKELETON_HURT, 1.1f, 0.6f);
        world.playSound(loc, Sound.ENTITY_ITEM_BREAK, 0.85f, 0.55f);
        world.spawnParticle(Particle.CRIT, loc, 18, 0.25, 0.2, 0.25, 0.08);

        if (current <= 0) {
            player.sendMessage(Component.text("🦴 [Хірургія] ", NamedTextColor.GOLD)
                    .append(Component.text("Гучний хрускіт кістки! Ви отримали ", NamedTextColor.YELLOW))
                    .append(Component.text("Перелом Ноги (" + updated + " с)", NamedTextColor.RED)
                            .decoration(TextDecoration.BOLD, true))
                    .append(Component.text(". Накладіть ", NamedTextColor.YELLOW))
                    .append(Component.text("Дерев'яну Хірургічну Шину", NamedTextColor.GOLD))
                    .append(Component.text(", щоб відновити рухливість!", NamedTextColor.YELLOW)));
        }

        player.sendActionBar(Component.text(
                "🦴 Перелом ноги (ще " + updated + " с) — накладіть Дерев'яну Хірургічну Шину!",
                NamedTextColor.GOLD).decoration(TextDecoration.BOLD, true));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerDeath(PlayerDeathEvent event) {
        clearAfflictions(event.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerRespawn(PlayerRespawnEvent event) {
        clearAfflictions(event.getPlayer());
    }

    // =========================================================================
    // ПЕРІОДИЧНА ЗАДАЧА: КРОВОТЕЧА ТА ПЕРЕЛОМИ (КОЖНІ 40 ТІКІВ / 2 СЕКУНДИ)
    // =========================================================================

    private void startPeriodicTask() {
        this.medicineTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            bleedDamageToggle = !bleedDamageToggle;
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (!player.isOnline() || player.isDead()) {
                    continue;
                }
                if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
                    continue;
                }
                processPlayerAfflictions(player, bleedDamageToggle);
            }
        }, 40L, 40L);
    }

    private void processPlayerAfflictions(Player player, boolean dealBleedDamageThisTick) {
        int bleedingSec = getBleedingSeconds(player);
        int fractureSec = getFractureSeconds(player);

        // 1. Обробка Артеріальної Кровотечі
        if (bleedingSec > 0) {
            int nextBleed = Math.max(0, bleedingSec - 2);
            setBleedingSeconds(player, nextBleed);

            Location dropletLoc = player.getLocation().add(0, 0.9, 0);
            player.getWorld().spawnParticle(
                    Particle.BLOCK,
                    dropletLoc,
                    14,
                    0.22,
                    0.30,
                    0.22,
                    0.02,
                    bloodParticleData
            );

            // Втрата 1.0 HP (0.5 серця) кожні 4 секунди
            if (dealBleedDamageThisTick) {
                double currentHealth = player.getHealth();
                if (currentHealth > 1.0) {
                    player.setHealth(Math.max(0.5, currentHealth - 1.0));
                    player.playHurtAnimation(0.0f);
                    player.getWorld().playSound(dropletLoc, Sound.ENTITY_PLAYER_HURT_SWEET_BERRY_BUSH, 0.55f, 0.8f);
                } else {
                    player.damage(1.5);
                }
            }

            if (nextBleed > 0) {
                player.sendActionBar(Component.text(
                        "🩸 Кровотеча (ще " + nextBleed + " с) — перев'яжіть рану бинтом або припечіть розжареним клинком!",
                        NamedTextColor.RED).decoration(TextDecoration.BOLD, true));
            } else {
                player.sendMessage(Component.text("🩸 [Хірургія] ", NamedTextColor.GREEN)
                        .append(Component.text("Кровотеча поступово вщухла сама собою, проте ви втратили багато крові.", NamedTextColor.GRAY)));
            }
        }

        // 2. Обробка Перелому Ноги
        if (fractureSec > 0) {
            int nextFracture = Math.max(0, fractureSec - 2);
            setFractureSeconds(player, nextFracture);

            if (nextFracture > 0) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 70, 0, false, false, true));
                if (bleedingSec <= 0) {
                    player.sendActionBar(Component.text(
                            "🦴 Перелом ноги (ще " + nextFracture + " с) — накладіть Дерев'яну Хірургічну Шину!",
                            NamedTextColor.GOLD));
                }
            } else {
                player.removePotionEffect(PotionEffectType.SLOWNESS);
                player.sendMessage(Component.text("🦴 [Хірургія] ", NamedTextColor.GREEN)
                        .append(Component.text("Кістка зрослася, і ви знову можете вільно бігати!", NamedTextColor.YELLOW)));
            }
        }
    }

    // =========================================================================
    // ПОЛЬОВА ХІРУРГІЯ, ПЕРЕВ'ЯЗКА СОЮЗНИКІВ ТА ПРИПІКАННЯ РАН КЛИНКОМ
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (!(event.getRightClicked() instanceof Player target)) {
            return;
        }

        Player medic = event.getPlayer();
        ItemStack handItem = medic.getInventory().getItemInMainHand();
        String customId = getCustomItemId(handItem);
        if (customId == null) {
            return;
        }

        if (checkAndSetCooldown(medic)) {
            event.setCancelled(true);
            return;
        }

        boolean applied = switch (customId) {
            case ID_LINEN_BANDAGE -> applyBandage(medic, target, handItem);
            case ID_HERB_POULTICE -> applyHerbalPoultice(medic, target, handItem);
            case ID_CHIRURGEON_SALVE -> applyChirurgeonSalve(medic, target, handItem);
            case ID_WOODEN_SPLINT -> applyWoodenSplint(medic, target, handItem);
            default -> false;
        };

        if (applied) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        Player player = event.getPlayer();
        ItemStack mainHand = player.getInventory().getItemInMainHand();
        String customId = getCustomItemId(mainHand);

        // 1. Використання кастомних медикаментів на себе
        if (customId != null) {
            if (checkAndSetCooldown(player)) {
                event.setCancelled(true);
                return;
            }
            boolean used = switch (customId) {
                case ID_LINEN_BANDAGE -> applyBandage(player, player, mainHand);
                case ID_HERB_POULTICE -> applyHerbalPoultice(player, player, mainHand);
                case ID_CHIRURGEON_SALVE -> applyChirurgeonSalve(player, player, mainHand);
                case ID_WOODEN_SPLINT -> applyWoodenSplint(player, player, mainHand);
                default -> false;
            };
            if (used) {
                event.setCancelled(true);
            }
            return;
        }

        // 2. Екстрене припікання рани (Shift + ПКМ) розжареним клинком (>=300°C), смолоскипом або кресалом
        if (player.isSneaking() && getBleedingSeconds(player) > 0) {
            ItemStack offHand = player.getInventory().getItemInOffHand();
            ItemStack cauterizeTool = null;
            if (canCauterizeWound(mainHand)) {
                cauterizeTool = mainHand;
            } else if (canCauterizeWound(offHand)) {
                cauterizeTool = offHand;
            }

            if (cauterizeTool != null) {
                if (checkAndSetCooldown(player)) {
                    event.setCancelled(true);
                    return;
                }
                event.setCancelled(true);
                performEmergencyCauterization(player, cauterizeTool);
            }
        }
    }

    private boolean applyBandage(Player medic, Player target, ItemStack bandageItem) {
        int bleeding = getBleedingSeconds(target);
        double maxHealth = target.getMaxHealth();
        boolean needsHeal = target.getHealth() < maxHealth;

        if (bleeding <= 0 && !needsHeal) {
            medic.sendActionBar(Component.text("✓ Пацієнт не має кровотечі та повністю здоровий!", NamedTextColor.YELLOW));
            return true;
        }

        setBleedingSeconds(target, 0);
        double healAmount = NestoriumKeys.isOwner(medic) ? 4.5 : 3.0;
        healPlayer(target, healAmount);
        consumeOneItem(medic, bandageItem);

        Location loc = target.getLocation().add(0, 1.1, 0);
        World world = target.getWorld();
        world.playSound(loc, Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.2f, 1.05f);
        world.playSound(loc, Sound.ITEM_BUNDLE_INSERT, 0.9f, 1.1f);
        world.spawnParticle(Particle.HEART, loc, 4, 0.3, 0.3, 0.3, 0.02);

        if (medic.equals(target)) {
            playerMessageBandagedSelf(medic, bleeding > 0, healAmount);
        } else {
            medic.sendMessage(Component.text("🩹 [Хірургія] ", NamedTextColor.GREEN)
                    .append(Component.text("Ви туго перев'язали рани гравця ", NamedTextColor.WHITE))
                    .append(Component.text(target.getName(), NamedTextColor.YELLOW))
                    .append(Component.text(" лляним бинтом (+" + healAmount + " HP)!", NamedTextColor.GREEN)));
            target.sendMessage(Component.text("🩹 [Хірургія] ", NamedTextColor.GREEN)
                    .append(Component.text("Гравець ", NamedTextColor.WHITE))
                    .append(Component.text(medic.getName(), NamedTextColor.YELLOW))
                    .append(Component.text(" перев'язав ваші рани бинтом та зупинив кровотечу!", NamedTextColor.GREEN)));
            target.sendActionBar(Component.text("🩹 Вашу рану перев'язано бинтом (+" + healAmount + " HP)!", NamedTextColor.GREEN)
                    .decoration(TextDecoration.BOLD, true));
        }
        return true;
    }

    private void playerMessageBandagedSelf(Player player, boolean wasBleeding, double healAmount) {
        if (wasBleeding) {
            player.sendMessage(Component.text("🩹 [Хірургія] ", NamedTextColor.GREEN)
                    .append(Component.text("Ви туго перетягнули рану лляним бинтом, зупинили кровотечу та відновили ", NamedTextColor.WHITE))
                    .append(Component.text("+" + healAmount + " HP", NamedTextColor.GREEN).decoration(TextDecoration.BOLD, true))
                    .append(Component.text("!", NamedTextColor.WHITE)));
        }
        player.sendActionBar(Component.text("🩹 Рану перев'язано бинтом! Кровотечу зупинено (+" + healAmount + " HP).", NamedTextColor.GREEN)
                .decoration(TextDecoration.BOLD, true));
    }

    private boolean applyHerbalPoultice(Player medic, Player target, ItemStack poulticeItem) {
        setBleedingSeconds(target, 0);
        target.removePotionEffect(PotionEffectType.POISON);
        target.removePotionEffect(PotionEffectType.WITHER);
        target.removePotionEffect(PotionEffectType.NAUSEA);
        target.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 240, 0, false, true, true));

        consumeOneItem(medic, poulticeItem);

        Location loc = target.getLocation().add(0, 1.1, 0);
        World world = target.getWorld();
        world.playSound(loc, Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 1.2f);
        world.playSound(loc, Sound.BLOCK_COMPOSTER_FILL_SUCCESS, 1.0f, 1.15f);
        world.spawnParticle(Particle.HAPPY_VILLAGER, loc, 16, 0.35, 0.4, 0.35, 0.05);
        world.spawnParticle(Particle.HEART, loc, 3, 0.25, 0.25, 0.25, 0.02);

        if (medic.equals(target)) {
            medic.sendMessage(Component.text("🌿 [Травництво] ", NamedTextColor.GREEN)
                    .append(Component.text("Ви приклали цілющий трав'яний компрес: кровотечу й отруту нейтралізовано, діє Регенерація I (12 с)!", NamedTextColor.WHITE)));
            medic.sendActionBar(Component.text("🌿 Трав'яний компрес очистив рану та надав Регенерацію I!", NamedTextColor.GREEN)
                    .decoration(TextDecoration.BOLD, true));
        } else {
            medic.sendMessage(Component.text("🌿 [Травництво] ", NamedTextColor.GREEN)
                    .append(Component.text("Ви наклали цілющий компрес на рани гравця ", NamedTextColor.WHITE))
                    .append(Component.text(target.getName(), NamedTextColor.YELLOW))
                    .append(Component.text("!", NamedTextColor.GREEN)));
            target.sendMessage(Component.text("🌿 [Травництво] ", NamedTextColor.GREEN)
                    .append(Component.text("Гравець ", NamedTextColor.WHITE))
                    .append(Component.text(medic.getName(), NamedTextColor.YELLOW))
                    .append(Component.text(" наклав вам трав'яний компрес! Отруту знято, діє Регенерація I.", NamedTextColor.GREEN)));
            target.sendActionBar(Component.text("🌿 Вам наклали цілющий компрес (Регенерація I)!", NamedTextColor.GREEN)
                    .decoration(TextDecoration.BOLD, true));
        }
        return true;
    }

    private boolean applyChirurgeonSalve(Player medic, Player target, ItemStack salveItem) {
        setBleedingSeconds(target, 0);
        target.removePotionEffect(PotionEffectType.POISON);
        target.removePotionEffect(PotionEffectType.WITHER);
        target.removePotionEffect(PotionEffectType.NAUSEA);
        target.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 240, 1, false, true, true));
        healPlayer(target, 4.0);

        // Бальзам також полегшує стан при переломі, скорочуючи час зрощення вдвічі
        int fracture = getFractureSeconds(target);
        if (fracture > 0) {
            setFractureSeconds(target, fracture / 2);
        }

        consumeOneItem(medic, salveItem);

        Location loc = target.getLocation().add(0, 1.1, 0);
        World world = target.getWorld();
        world.playSound(loc, Sound.ITEM_HONEY_BOTTLE_DRINK, 1.0f, 1.2f);
        world.playSound(loc, Sound.BLOCK_BREWING_STAND_BREW, 0.85f, 1.35f);
        world.spawnParticle(Particle.HEART, loc, 7, 0.35, 0.35, 0.35, 0.03);
        world.spawnParticle(Particle.HAPPY_VILLAGER, loc, 20, 0.4, 0.4, 0.4, 0.05);

        if (medic.equals(target)) {
            medic.sendMessage(Component.text("✨ [Хірургія] ", NamedTextColor.LIGHT_PURPLE)
                    .append(Component.text("Бальзам Польового Хірурга миттєво стягнув краї рани, вивів трутизну та надав ", NamedTextColor.WHITE))
                    .append(Component.text("Регенерацію II (12 с)", NamedTextColor.LIGHT_PURPLE).decoration(TextDecoration.BOLD, true))
                    .append(Component.text("!", NamedTextColor.WHITE)));
            medic.sendActionBar(Component.text("✨ Бальзам хірурга зцілив рани та надав Регенерацію II!", NamedTextColor.LIGHT_PURPLE)
                    .decoration(TextDecoration.BOLD, true));
        } else {
            medic.sendMessage(Component.text("✨ [Хірургія] ", NamedTextColor.LIGHT_PURPLE)
                    .append(Component.text("Ви обробили рани гравця ", NamedTextColor.WHITE))
                    .append(Component.text(target.getName(), NamedTextColor.YELLOW))
                    .append(Component.text(" Бальзамом Польового Хірурга!", NamedTextColor.LIGHT_PURPLE)));
            target.sendMessage(Component.text("✨ [Хірургія] ", NamedTextColor.LIGHT_PURPLE)
                    .append(Component.text("Гравець ", NamedTextColor.WHITE))
                    .append(Component.text(medic.getName(), NamedTextColor.YELLOW))
                    .append(Component.text(" обробив ваші рани Бальзамом Польового Хірурга (Регенерація II)!", NamedTextColor.LIGHT_PURPLE)));
            target.sendActionBar(Component.text("✨ Ваші рани зцілено Бальзамом Польового Хірурга!", NamedTextColor.LIGHT_PURPLE)
                    .decoration(TextDecoration.BOLD, true));
        }
        return true;
    }

    private boolean applyWoodenSplint(Player medic, Player target, ItemStack splintItem) {
        int fracture = getFractureSeconds(target);
        if (fracture <= 0 && !target.hasPotionEffect(PotionEffectType.SLOWNESS)) {
            medic.sendActionBar(Component.text("✓ Кістки цілі — накладання шини не потрібне!", NamedTextColor.YELLOW));
            return true;
        }

        setFractureSeconds(target, 0);
        target.removePotionEffect(PotionEffectType.SLOWNESS);
        consumeOneItem(medic, splintItem);

        Location loc = target.getLocation().add(0, 0.6, 0);
        World world = target.getWorld();
        world.playSound(loc, Sound.BLOCK_WOOD_PLACE, 1.0f, 1.15f);
        world.playSound(loc, Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.1f, 0.9f);
        world.playSound(loc, Sound.ITEM_BUNDLE_INSERT, 1.0f, 0.95f);
        world.spawnParticle(Particle.HAPPY_VILLAGER, loc.add(0, 0.4, 0), 12, 0.3, 0.3, 0.3, 0.04);

        if (medic.equals(target)) {
            medic.sendMessage(Component.text("🦴 [Хірургія] ", NamedTextColor.GOLD)
                    .append(Component.text("Ви міцно зафіксували зламану ногу дерев'яною шиною. Кульгавість знято!", NamedTextColor.GREEN)));
            medic.sendActionBar(Component.text("🦴 Дерев'яну шину накладено — перелом зафіксовано!", NamedTextColor.GREEN)
                    .decoration(TextDecoration.BOLD, true));
        } else {
            medic.sendMessage(Component.text("🦴 [Хірургія] ", NamedTextColor.GOLD)
                    .append(Component.text("Ви наклали дерев'яну шину на зламану ногу гравця ", NamedTextColor.WHITE))
                    .append(Component.text(target.getName(), NamedTextColor.YELLOW))
                    .append(Component.text("!", NamedTextColor.GREEN)));
            target.sendMessage(Component.text("🦴 [Хірургія] ", NamedTextColor.GOLD)
                    .append(Component.text("Гравець ", NamedTextColor.WHITE))
                    .append(Component.text(medic.getName(), NamedTextColor.YELLOW))
                    .append(Component.text(" наклав вам хірургічну шину та вправив перелом!", NamedTextColor.GREEN)));
            target.sendActionBar(Component.text("🦴 Вам наклали дерев'яну шину — перелом вилікувано!", NamedTextColor.GREEN)
                    .decoration(TextDecoration.BOLD, true));
        }
        return true;
    }

    // =========================================================================
    // ЕКСТРЕНЕ ПРИПІКАННЯ РАНИ (SHIFT + ПКМ РОЗЖАРЕНИМ КЛИНКОМ / ВОГНЕМ)
    // =========================================================================

    private boolean canCauterizeWound(ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return false;
        }
        Material type = item.getType();
        if (type == Material.TORCH || type == Material.SOUL_TORCH || type == Material.FLINT_AND_STEEL) {
            return true;
        }
        return getEffectiveMetalTemperature(item) >= CAUTERIZE_MIN_METAL_TEMP;
    }

    private int getEffectiveMetalTemperature(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return AMBIENT_METAL_TEMP;
        }
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        Integer storedTemp = pdc.get(keys.metalTemp, PersistentDataType.INTEGER);
        if (storedTemp == null || storedTemp <= AMBIENT_METAL_TEMP) {
            return AMBIENT_METAL_TEMP;
        }
        Long heatedAt = pdc.get(keys.metalHeatedAt, PersistentDataType.LONG);
        if (heatedAt == null) {
            return storedTemp;
        }
        double elapsedSec = Math.max(0L, System.currentTimeMillis() - heatedAt) / 1000.0;
        int current = (int) Math.round(storedTemp - (elapsedSec * COOLING_RATE_PER_SECOND));
        return Math.max(AMBIENT_METAL_TEMP, current);
    }

    private void performEmergencyCauterization(Player player, ItemStack tool) {
        setBleedingSeconds(player, 0);

        // Знос кресала або витрата смолоскипа під час припікання
        Material type = tool.getType();
        if (type == Material.TORCH || type == Material.SOUL_TORCH) {
            consumeOneItem(player, tool);
        } else if (type == Material.FLINT_AND_STEEL && player.getGameMode() != GameMode.CREATIVE) {
            ItemMeta meta = tool.getItemMeta();
            if (meta instanceof Damageable damageable) {
                int nextDmg = damageable.getDamage() + 1;
                if (nextDmg >= type.getMaxDurability()) {
                    tool.setAmount(0);
                    player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 0.9f, 1.0f);
                } else {
                    damageable.setDamage(nextDmg);
                    tool.setItemMeta(meta);
                }
            }
        }

        // Завдаємо 2.0 миттєвого больового шоку від опіку
        double healthBefore = player.getHealth();
        if (healthBefore > 2.5) {
            player.setHealth(healthBefore - 2.0);
            player.playHurtAnimation(0.0f);
        } else {
            player.damage(2.0);
        }
        player.setFireTicks(Math.max(player.getFireTicks(), 20));

        Location loc = player.getLocation().add(0, 1.0, 0);
        World world = player.getWorld();
        world.playSound(loc, Sound.BLOCK_FIRE_EXTINGUISH, 1.3f, 0.9f);
        world.playSound(loc, Sound.ENTITY_GENERIC_BURN, 1.0f, 0.85f);
        world.spawnParticle(Particle.LARGE_SMOKE, loc, 22, 0.28, 0.32, 0.28, 0.03);
        world.spawnParticle(Particle.FLAME, loc, 10, 0.2, 0.2, 0.2, 0.02);

        String message = "🔥 Ви припекли рану розжареним металом та зупинили кровотечу!";
        player.sendMessage(Component.text(message, NamedTextColor.GOLD).decoration(TextDecoration.BOLD, true));
        player.sendActionBar(Component.text(message, NamedTextColor.GOLD).decoration(TextDecoration.BOLD, true));
    }

    // =========================================================================
    // ДОПОМІЖНІ МЕТОДИ РОБОТИ З PDC ТА ІНВЕНТАРЕМ
    // =========================================================================

    public int getBleedingSeconds(Player player) {
        if (player == null) {
            return 0;
        }
        return Math.max(0, player.getPersistentDataContainer().getOrDefault(keys.bleedingTicks, PersistentDataType.INTEGER, 0));
    }

    public void setBleedingSeconds(Player player, int seconds) {
        if (player == null) {
            return;
        }
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        if (seconds <= 0) {
            pdc.remove(keys.bleedingTicks);
        } else {
            pdc.set(keys.bleedingTicks, PersistentDataType.INTEGER, seconds);
        }
    }

    public int getFractureSeconds(Player player) {
        if (player == null) {
            return 0;
        }
        return Math.max(0, player.getPersistentDataContainer().getOrDefault(keys.fractureTicks, PersistentDataType.INTEGER, 0));
    }

    public void setFractureSeconds(Player player, int seconds) {
        if (player == null) {
            return;
        }
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        if (seconds <= 0) {
            pdc.remove(keys.fractureTicks);
        } else {
            pdc.set(keys.fractureTicks, PersistentDataType.INTEGER, seconds);
        }
    }

    public void clearAfflictions(Player player) {
        if (player == null) {
            return;
        }
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        pdc.remove(keys.bleedingTicks);
        pdc.remove(keys.fractureTicks);
    }

    private void healPlayer(Player player, double amount) {
        if (player == null || player.isDead()) {
            return;
        }
        double maxHealth = player.getMaxHealth();
        player.setHealth(Math.min(maxHealth, player.getHealth() + amount));
    }

    private void consumeOneItem(Player player, ItemStack stack) {
        if (player.getGameMode() == GameMode.CREATIVE || stack == null) {
            return;
        }
        stack.setAmount(stack.getAmount() - 1);
    }

    private boolean checkAndSetCooldown(Player player) {
        long now = System.currentTimeMillis();
        long last = interactionCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - last < 250L) {
            return true;
        }
        interactionCooldowns.put(player.getUniqueId(), now);
        return false;
    }
}
