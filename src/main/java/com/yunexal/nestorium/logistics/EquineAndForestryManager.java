package com.yunexal.nestorium.logistics;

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
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.Donkey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Horse;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mule;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

public final class EquineAndForestryManager implements Listener {

    public static final String ID_IRON_HORSESHOES = "iron_horseshoes";
    public static final String ID_STEEL_HORSESHOES = "steel_horseshoes";
    public static final String ID_PACK_SADDLEBAGS = "pack_saddlebags";
    public static final String ID_LUMBER_AXE = "lumber_axe";

    private static final int SADDLEBAG_SIZE = 27;
    private static final int MAX_TREE_LOGS = 45;
    private static final int MAX_CARAVAN_ANIMALS = 5;
    private static final long CHARGE_COOLDOWN_MS = 1400L;

    private static final Set<Material> ROAD_BLOCKS = EnumSet.of(
            Material.DIRT_PATH,
            Material.COBBLESTONE,
            Material.MOSSY_COBBLESTONE,
            Material.STONE_BRICKS,
            Material.MOSSY_STONE_BRICKS,
            Material.CRACKED_STONE_BRICKS,
            Material.GRAVEL,
            Material.ANDESITE,
            Material.POLISHED_ANDESITE,
            Material.COARSE_DIRT,
            Material.OAK_PLANKS,
            Material.SPRUCE_PLANKS,
            Material.MUD_BRICKS,
            Material.TUFF_BRICKS
    );

    private static final Set<Material> HARD_STONE_ROADS = EnumSet.of(
            Material.COBBLESTONE,
            Material.MOSSY_COBBLESTONE,
            Material.STONE_BRICKS,
            Material.MOSSY_STONE_BRICKS,
            Material.CRACKED_STONE_BRICKS,
            Material.ANDESITE,
            Material.POLISHED_ANDESITE,
            Material.TUFF_BRICKS
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Map<UUID, Inventory> activeSaddlebags = new HashMap<>();
    private final Map<UUID, Integer> hoofFatigueCounter = new HashMap<>();
    private final Map<UUID, Long> cavalryChargeCooldowns = new HashMap<>();
    private BukkitTask gaitAndCaravanTask;
    private long tickCounter = 0L;

    public EquineAndForestryManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
    }

    public void start() {
        registerRecipes();
        this.gaitAndCaravanTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickEquineAndCaravans, 10L, 10L);
    }

    public void shutdown() {
        if (this.gaitAndCaravanTask != null) {
            this.gaitAndCaravanTask.cancel();
            this.gaitAndCaravanTask = null;
        }
        for (Map.Entry<UUID, Inventory> entry : new ArrayList<>(activeSaddlebags.entrySet())) {
            Entity entity = Bukkit.getEntity(entry.getKey());
            if (entity instanceof AbstractHorse mount) {
                saveSaddlebagInventory(mount, entry.getValue());
            }
            for ( org.bukkit.entity.HumanEntity viewer : new ArrayList<>(entry.getValue().getViewers())) {
                viewer.closeInventory();
            }
        }
        activeSaddlebags.clear();
        hoofFatigueCounter.clear();
        cavalryChargeCooldowns.clear();
        for (NamespacedKey recipeKey : registeredRecipes) {
            Bukkit.removeRecipe(recipeKey);
        }
        registeredRecipes.clear();
    }

    // =========================================================================
    // 1. Custom Items & Recipes
    // =========================================================================

    public ItemStack createItem(String id, int amount) {
        if (id == null) {
            return null;
        }
        int safeAmount = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_IRON_HORSESHOES -> buildIronHorseshoes(safeAmount);
            case ID_STEEL_HORSESHOES -> buildSteelHorseshoes(safeAmount);
            case ID_PACK_SADDLEBAGS -> buildPackSaddlebags(safeAmount);
            case ID_LUMBER_AXE -> buildLumberAxe(safeAmount);
            default -> null;
        };
    }

    private ItemStack buildIronHorseshoes(int amount) {
        ItemStack stack = new ItemStack(Material.IRON_NUGGET, amount);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text("Ковані Залізні Підкови", NamedTextColor.AQUA)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Міцні залізні підкови з вухналями для верхових", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("коней, в'ючних мулів та віслюків.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Дороги та тракти: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Швидкість I", NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Захист копит: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("-40% шкоди від падіння та імунітет до каміння", NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Кінний таран: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("+55% шкоди з розгону", NamedTextColor.GOLD))
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("Застосування: [Shift + ПКМ] по прирученому коню/мулу", NamedTextColor.YELLOW)
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_IRON_HORSESHOES);
        stack.setItemMeta(meta);
        return stack;
    }

    private ItemStack buildSteelHorseshoes(int amount) {
        ItemStack stack = new ItemStack(Material.NETHERITE_SCRAP, amount);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text("Загартовані Сталеві Підкови", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Важкі бойові підкови з кованої сталі,", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("викувані для лицарських дестрієрів і караванів.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Дороги та тракти: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Швидкість II + Стрибучість I", NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Захист копит: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("-50% шкоди від падіння та сталева витривалість", NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Кінний таран: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("+75% нищівної шкоди з розгону", NamedTextColor.GOLD))
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("Застосування: [Shift + ПКМ] по прирученому коню/мулу", NamedTextColor.YELLOW)
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_STEEL_HORSESHOES);
        stack.setItemMeta(meta);
        return stack;
    }

    private ItemStack buildPackSaddlebags(int amount) {
        ItemStack stack = new ItemStack(Material.CHEST, amount);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text("Важкі В'ючні Сакви", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Парні шкіряні сакви з кованими пряжками", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("для далеких торгових та будівельних караванів.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Місткість: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("27 слотів вантажу", NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Караванний ланцюг: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Автоматичне слідування за вершником з повідцем", NamedTextColor.AQUA))
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("Застосування: [Shift + ПКМ] по коню, мулу або віслюку", NamedTextColor.YELLOW)
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_PACK_SADDLEBAGS);
        stack.setItemMeta(meta);
        return stack;
    }

    private ItemStack buildLumberAxe(int amount) {
        ItemStack stack = new ItemStack(Material.IRON_AXE, 1);
        stack.setAmount(Math.min(1, amount));
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(Component.text("Важка Лісорубська Сокира", NamedTextColor.GOLD)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("Масивна дворучна сокира з важким обухом", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("для повалення вікових дерев і розколювання колод.", NamedTextColor.GRAY)
                        .decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Валка лісу: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Рубає весь стовбур дерева (без Shift)", NamedTextColor.GREEN))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Теслярська плаха: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("8 дощок + 4 палиці з кожної колоди", NamedTextColor.AQUA))
                        .decoration(TextDecoration.ITALIC, false),
                Component.text("• Загартоване лезо: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("-50% зносу під час валки дерев", NamedTextColor.YELLOW))
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.addEnchant(Enchantment.EFFICIENCY, 3, true);
        meta.addEnchant(Enchantment.UNBREAKING, 3, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_LUMBER_AXE);
        stack.setItemMeta(meta);
        return stack;
    }

    private void registerRecipes() {
        // 1. Iron Horseshoes: 4 IRON_INGOT + 2 IRON_NUGGET
        NamespacedKey ironShoeKey = new NamespacedKey(plugin, "recipe_iron_horseshoes");
        ShapedRecipe ironShoeRecipe = new ShapedRecipe(ironShoeKey, createItem(ID_IRON_HORSESHOES, 1));
        ironShoeRecipe.shape("I I", "I I", "N N");
        ironShoeRecipe.setIngredient('I', Material.IRON_INGOT);
        ironShoeRecipe.setIngredient('N', Material.IRON_NUGGET);
        registerRecipeSafely(ironShoeKey, ironShoeRecipe);

        // 2. Steel Horseshoes: 4 IRON_BLOCK + 1 COAL_BLOCK + 2 IRON_NUGGET
        NamespacedKey steelShoeKey = new NamespacedKey(plugin, "recipe_steel_horseshoes");
        ShapedRecipe steelShoeRecipe = new ShapedRecipe(steelShoeKey, createItem(ID_STEEL_HORSESHOES, 1));
        steelShoeRecipe.shape("B B", "BCB", "N N");
        steelShoeRecipe.setIngredient('B', Material.IRON_BLOCK);
        steelShoeRecipe.setIngredient('C', Material.COAL_BLOCK);
        steelShoeRecipe.setIngredient('N', Material.IRON_NUGGET);
        registerRecipeSafely(steelShoeKey, steelShoeRecipe);

        // 3. Pack Saddlebags: 2 CHEST + 4 LEATHER + 2 TRIPWIRE_HOOK + 1 LEAD
        NamespacedKey saddlebagKey = new NamespacedKey(plugin, "recipe_pack_saddlebags");
        ShapedRecipe saddlebagRecipe = new ShapedRecipe(saddlebagKey, createItem(ID_PACK_SADDLEBAGS, 1));
        saddlebagRecipe.shape("HLH", "CTC", "LLL");
        saddlebagRecipe.setIngredient('H', Material.TRIPWIRE_HOOK);
        saddlebagRecipe.setIngredient('C', Material.CHEST);
        saddlebagRecipe.setIngredient('T', Material.LEAD);
        saddlebagRecipe.setIngredient('L', Material.LEATHER);
        registerRecipeSafely(saddlebagKey, saddlebagRecipe);

        // 4. Heavy Lumber Axe: 3 IRON_BLOCK + 2 STICK + 1 LEATHER
        NamespacedKey lumberAxeKey = new NamespacedKey(plugin, "recipe_lumber_axe");
        ShapedRecipe lumberAxeRecipe = new ShapedRecipe(lumberAxeKey, createItem(ID_LUMBER_AXE, 1));
        lumberAxeRecipe.shape("BB ", "BS ", " SL");
        lumberAxeRecipe.setIngredient('B', Material.IRON_BLOCK);
        lumberAxeRecipe.setIngredient('S', Material.STICK);
        lumberAxeRecipe.setIngredient('L', Material.LEATHER);
        registerRecipeSafely(lumberAxeKey, lumberAxeRecipe);
    }

    private void registerRecipeSafely(NamespacedKey key, ShapedRecipe recipe) {
        Bukkit.removeRecipe(key);
        if (Bukkit.addRecipe(recipe)) {
            registeredRecipes.add(key);
        }
    }

    private String getCustomItemId(ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return null;
        }
        return stack.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    // =========================================================================
    // 2. Shoeing Horses & Attaching/Opening Pack Saddlebags
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerInteractHorse(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (!(event.getRightClicked() instanceof AbstractHorse mount)) {
            return;
        }
        if (!(mount instanceof Horse || mount instanceof Donkey || mount instanceof Mule)) {
            return;
        }

        Player player = event.getPlayer();
        if (!player.isSneaking()) {
            return;
        }

        ItemStack hand = player.getInventory().getItemInMainHand();
        String customId = getCustomItemId(hand);

        // Case A: Applying Iron or Steel Horseshoes
        if (ID_IRON_HORSESHOES.equals(customId) || ID_STEEL_HORSESHOES.equals(customId)) {
            event.setCancelled(true);
            if (!mount.isTamed() || !mount.isAdult()) {
                player.sendActionBar(Component.text("Цього скакуна спершу треба приручити та виростити!", NamedTextColor.RED));
                return;
            }

            int targetTier = ID_STEEL_HORSESHOES.equals(customId) ? 2 : 1;
            int currentTier = getHorseshoeTier(mount);
            if (currentTier >= targetTier) {
                String tierLabel = currentTier == 2 ? "загартованими сталевими" : "кованими залізними";
                player.sendActionBar(Component.text("Скакун уже підкований " + tierLabel + " підковами!", NamedTextColor.YELLOW));
                return;
            }

            mount.getPersistentDataContainer().set(keys.horseshoeTier, PersistentDataType.INTEGER, targetTier);
            hoofFatigueCounter.remove(mount.getUniqueId());

            if (player.getGameMode() != GameMode.CREATIVE) {
                hand.setAmount(hand.getAmount() - 1);
            }

            World world = mount.getWorld();
            Location loc = mount.getLocation().add(0, 0.5, 0);
            world.playSound(loc, Sound.BLOCK_ANVIL_USE, 0.9f, targetTier == 2 ? 1.35f : 1.1f);
            world.playSound(loc, Sound.ENTITY_HORSE_ARMOR, 1.0f, 1.15f);
            world.spawnParticle(Particle.CRIT, loc, 18, 0.35, 0.25, 0.35, 0.08);
            if (targetTier == 2) {
                world.spawnParticle(Particle.ELECTRIC_SPARK, loc, 14, 0.35, 0.25, 0.35, 0.05);
            }

            Component badge = targetTier == 2
                    ? Component.text("Загартовані Сталеві Підкови (Рівень II)", NamedTextColor.GOLD)
                    : Component.text("Ковані Залізні Підкови (Рівень I)", NamedTextColor.AQUA);
            player.sendActionBar(Component.text("🔨 Скакуна підковано: ", NamedTextColor.GREEN).append(badge));
            return;
        }

        // Case B: Attaching Pack Saddlebags
        if (ID_PACK_SADDLEBAGS.equals(customId)) {
            event.setCancelled(true);
            if (!mount.isTamed() || !mount.isAdult()) {
                player.sendActionBar(Component.text("В'ючні сакви можна закріпити лише на дорослому прирученому скакуні!", NamedTextColor.RED));
                return;
            }
            if (!canAccessMount(player, mount)) {
                player.sendActionBar(Component.text("Ця в'ючна тварина належить іншому господарю!", NamedTextColor.RED));
                return;
            }

            if (hasSaddlebags(mount)) {
                openSaddlebagInventory(player, mount);
                return;
            }

            mount.getPersistentDataContainer().set(keys.muleSaddlebag, PersistentDataType.STRING, "");
            if (player.getGameMode() != GameMode.CREATIVE) {
                hand.setAmount(hand.getAmount() - 1);
            }

            Location loc = mount.getLocation().add(0, 0.9, 0);
            mount.getWorld().playSound(loc, Sound.ITEM_ARMOR_EQUIP_LEATHER, 1.0f, 0.9f);
            mount.getWorld().playSound(loc, Sound.BLOCK_CHEST_CLOSE, 0.8f, 1.2f);
            mount.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, loc, 10, 0.4, 0.3, 0.4, 0.02);

            player.sendActionBar(Component.text("🎒 Важкі в'ючні сакви закріплено! [Shift + ПКМ] — відкрити сакви", NamedTextColor.GOLD));
            return;
        }

        // Case C: Opening already attached Pack Saddlebags via Sneak + Right-Click
        if (hasSaddlebags(mount)) {
            event.setCancelled(true);
            if (!canAccessMount(player, mount)) {
                player.sendActionBar(Component.text("Ви не можете відкрити чужі в'ючні сакви!", NamedTextColor.RED));
                return;
            }
            openSaddlebagInventory(player, mount);
        }
    }

    private boolean canAccessMount(Player player, AbstractHorse mount) {
        if (NestoriumKeys.isOwner(player) || player.isOp()) {
            return true;
        }
        AnimalTamer owner = mount.getOwner();
        return owner == null || owner.getUniqueId().equals(player.getUniqueId());
    }

    private int getHorseshoeTier(AbstractHorse mount) {
        return mount.getPersistentDataContainer().getOrDefault(keys.horseshoeTier, PersistentDataType.INTEGER, 0);
    }

    private boolean hasSaddlebags(AbstractHorse mount) {
        return mount.getPersistentDataContainer().has(keys.muleSaddlebag, PersistentDataType.STRING);
    }

    // =========================================================================
    // 3. Road Speed, Hoof Fatigue, Fall Protection & Caravan Chaining
    // =========================================================================

    private void tickEquineAndCaravans() {
        tickCounter++;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isValid() || player.isDead()) {
                continue;
            }
            if (player.getVehicle() instanceof AbstractHorse mount && mount.isValid()) {
                processMountedGaitAndRoads(player, mount);
                processCaravanTrain(player, mount);
            } else if (holdingLead(player)) {
                processFootCaravanTrain(player);
            }
        }
    }

    private void processMountedGaitAndRoads(Player rider, AbstractHorse mount) {
        Block under = findSupportingBlock(mount.getLocation());
        Material groundType = under.getType();
        boolean onRoad = ROAD_BLOCKS.contains(groundType);
        boolean onHardStone = HARD_STONE_ROADS.contains(groundType);

        int shoeTier = getHorseshoeTier(mount);
        double speedSq = mount.getVelocity().setY(0).lengthSquared();
        boolean moving = speedSq > 0.008;

        if (shoeTier > 0) {
            hoofFatigueCounter.remove(mount.getUniqueId());
            if (onRoad) {
                int speedAmplifier = (shoeTier >= 2) ? 1 : 0;
                mount.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 35, speedAmplifier, true, false, false));
                if (shoeTier >= 2) {
                    mount.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 35, 0, true, false, false));
                }

                if (moving) {
                    World world = mount.getWorld();
                    Location hoofLoc = mount.getLocation().add(0, 0.1, 0);
                    float pitch = shoeTier == 2 ? 1.35f : 1.15f;
                    world.playSound(hoofLoc, Sound.ENTITY_HORSE_GALLOP, 0.55f, pitch);
                    world.playSound(hoofLoc, Sound.BLOCK_STONE_STEP, 0.65f, 1.55f);

                    if (onHardStone) {
                        world.spawnParticle(Particle.CRIT, hoofLoc, 3, 0.25, 0.05, 0.25, 0.03);
                    }
                    if (NestoriumKeys.isOwner(rider) && shoeTier == 2) {
                        world.spawnParticle(Particle.WAX_ON, hoofLoc, 2, 0.25, 0.08, 0.25, 0.01);
                    }
                }
            }
        } else if (onHardStone && speedSq > 0.035) {
            // Unshod horse galloping on hard stone roads accumulates hoof soreness
            int fatigue = hoofFatigueCounter.merge(mount.getUniqueId(), 1, Integer::sum);
            if (fatigue >= 6) {
                mount.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 0, true, false, false));
                if (fatigue % 4 == 0) {
                    mount.getWorld().playSound(mount.getLocation(), Sound.ENTITY_HORSE_BREATHE, 0.8f, 0.75f);
                    rider.sendActionBar(Component.text(
                            "⚠ Копита скакуна збиті об бруківку! Підкуйте коня залізними або сталевими підковами.",
                            NamedTextColor.RED
                    ));
                }
            }
        } else if (!onHardStone) {
            hoofFatigueCounter.computeIfPresent(mount.getUniqueId(), (k, v) -> v > 1 ? v - 1 : null);
        }
    }

    private Block findSupportingBlock(Location loc) {
        Block below = loc.clone().subtract(0, 0.2, 0).getBlock();
        if (below.getType().isAir()) {
            return below.getRelative(BlockFace.DOWN);
        }
        return below;
    }

    private boolean holdingLead(Player player) {
        return player.getInventory().getItemInMainHand().getType() == Material.LEAD
                || player.getInventory().getItemInOffHand().getType() == Material.LEAD;
    }

    private void processCaravanTrain(Player rider, AbstractHorse leaderMount) {
        boolean hasLeadInHand = holdingLead(rider);
        List<AbstractHorse> caravanPack = findCaravanAnimals(rider, leaderMount.getLocation(), leaderMount.getUniqueId(), hasLeadInHand);
        if (caravanPack.isEmpty()) {
            return;
        }

        Entity previous = leaderMount;
        for (AbstractHorse packAnimal : caravanPack) {
            pullCaravanFollower(previous, packAnimal);
            previous = packAnimal;
        }

        if (tickCounter % 4 == 0) {
            String shoeBadge = switch (getHorseshoeTier(leaderMount)) {
                case 2 -> " [Сталеві підкови]";
                case 1 -> " [Залізні підкови]";
                default -> "";
            };
            rider.sendActionBar(Component.text(
                    "🐎 Караван у русі: " + caravanPack.size() + " в'ючних тварин у зв'язці" + shoeBadge,
                    NamedTextColor.GOLD
            ));
        }
    }

    private void processFootCaravanTrain(Player leader) {
        List<AbstractHorse> caravanPack = findCaravanAnimals(leader, leader.getLocation(), null, true);
        if (caravanPack.isEmpty()) {
            return;
        }
        Entity previous = leader;
        for (AbstractHorse packAnimal : caravanPack) {
            pullCaravanFollower(previous, packAnimal);
            previous = packAnimal;
        }
    }

    private List<AbstractHorse> findCaravanAnimals(Player player, Location center, UUID excludeMountId, boolean holdingLead) {
        List<AbstractHorse> candidates = new ArrayList<>();
        for (Entity nearby : center.getWorld().getNearbyEntities(center, 18.0, 8.0, 18.0)) {
            if (!(nearby instanceof AbstractHorse horse) || !horse.isValid() || horse.isDead()) {
                continue;
            }
            if (excludeMountId != null && horse.getUniqueId().equals(excludeMountId)) {
                continue;
            }
            if (!horse.getPassengers().isEmpty()) {
                continue;
            }
            boolean leashedToPlayer = horse.isLeashed() && player.equals(horse.getLeashHolder());
            boolean packEquipped = hasSaddlebags(horse) && canAccessMount(player, horse);
            if (leashedToPlayer || (holdingLead && packEquipped)) {
                candidates.add(horse);
            }
        }
        candidates.sort(Comparator.comparingDouble(a -> a.getLocation().distanceSquared(center)));
        if (candidates.size() > MAX_CARAVAN_ANIMALS) {
            return candidates.subList(0, MAX_CARAVAN_ANIMALS);
        }
        return candidates;
    }

    private void pullCaravanFollower(Entity leader, AbstractHorse follower) {
        Location leaderLoc = leader.getLocation();
        Location followerLoc = follower.getLocation();
        if (!leaderLoc.getWorld().equals(followerLoc.getWorld())) {
            return;
        }

        double distance = leaderLoc.distance(followerLoc);
        if (distance <= 3.1 || distance > 22.0) {
            return;
        }

        Vector dirToLeader = leaderLoc.toVector().subtract(followerLoc.toVector());
        Vector horizontalDir = dirToLeader.clone().setY(0);
        if (horizontalDir.lengthSquared() < 0.001) {
            return;
        }
        horizontalDir.normalize();

        double pullStrength = Math.min(0.52, 0.14 + (distance - 3.1) * 0.055);
        Vector pullVelocity = horizontalDir.clone().multiply(pullStrength);

        // Smooth step-up over 1-block terrain obstacles or slopes
        double verticalDelta = leaderLoc.getY() - followerLoc.getY();
        Block frontBlock = followerLoc.clone().add(horizontalDir.clone().multiply(1.1)).getBlock();
        if ((verticalDelta > 0.45 || !frontBlock.isPassable()) && follower.isOnGround()) {
            pullVelocity.setY(0.36);
        } else {
            pullVelocity.setY(Math.max(-0.35, follower.getVelocity().getY()));
        }

        follower.setVelocity(pullVelocity);
        float yaw = (float) Math.toDegrees(Math.atan2(-horizontalDir.getX(), horizontalDir.getZ()));
        follower.setRotation(yaw, 0.0f);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHorseFallDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) {
            return;
        }
        if (event.getEntity() instanceof AbstractHorse mount) {
            int shoeTier = getHorseshoeTier(mount);
            if (shoeTier > 0) {
                double multiplier = (shoeTier >= 2) ? 0.50 : 0.60;
                event.setDamage(event.getDamage() * multiplier);
            }
        } else if (event.getEntity() instanceof Player rider && rider.getVehicle() instanceof AbstractHorse mount) {
            int shoeTier = getHorseshoeTier(mount);
            if (shoeTier > 0) {
                double multiplier = (shoeTier >= 2) ? 0.50 : 0.60;
                event.setDamage(event.getDamage() * multiplier);
            }
        }
    }

    // =========================================================================
    // 4. Cavalry Charge (Кінний Таран)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCavalryChargeAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (!(attacker.getVehicle() instanceof AbstractHorse mount)) {
            return;
        }
        if (!(event.getEntity() instanceof LivingEntity target) || target.equals(mount)) {
            return;
        }

        ItemStack weapon = attacker.getInventory().getItemInMainHand();
        if (!isCavalryWeapon(weapon.getType())) {
            return;
        }
        if (attacker.getAttackCooldown() < 0.85f) {
            return;
        }

        double mountSpeedSq = mount.getVelocity().setY(0).lengthSquared();
        double riderDirSpeed = mount.getVelocity().setY(0).length();
        if (mountSpeedSq <= 0.08 && !attacker.isSprinting()) {
            return;
        }
        if (mountSpeedSq <= 0.035) {
            return;
        }

        long now = System.currentTimeMillis();
        long lastCharge = cavalryChargeCooldowns.getOrDefault(attacker.getUniqueId(), 0L);
        if (now - lastCharge < CHARGE_COOLDOWN_MS) {
            return;
        }
        cavalryChargeCooldowns.put(attacker.getUniqueId(), now);

        int shoeTier = getHorseshoeTier(mount);
        double speedFactor = Math.min(1.0, (riderDirSpeed - 0.25) / 0.45);
        double bonusRatio = 0.45 + Math.max(0.0, speedFactor) * 0.15 + (shoeTier * 0.075);
        if (NestoriumKeys.isOwner(attacker)) {
            bonusRatio = 0.75;
        } else {
            bonusRatio = Math.max(0.45, Math.min(0.75, bonusRatio));
        }

        double baseDamage = event.getDamage();
        event.setDamage(baseDamage * (1.0 + bonusRatio));

        Vector chargeDir = attacker.getLocation().getDirection().setY(0);
        if (chargeDir.lengthSquared() < 0.001) {
            chargeDir = target.getLocation().toVector().subtract(mount.getLocation().toVector()).setY(0);
        }
        if (chargeDir.lengthSquared() > 0.001) {
            chargeDir.normalize().multiply(1.15 + (shoeTier * 0.2)).setY(0.38);
            target.setVelocity(target.getVelocity().add(chargeDir));
        }

        Location impactLoc = target.getLocation().add(0, target.getHeight() * 0.5, 0);
        World world = target.getWorld();
        world.playSound(impactLoc, Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR, 0.85f, 1.15f);
        world.playSound(impactLoc, Sound.ENTITY_HORSE_ANGRY, 0.75f, 1.05f);
        world.playSound(impactLoc, Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1.0f, 0.9f);
        world.spawnParticle(Particle.SWEEP_ATTACK, impactLoc, 3, 0.25, 0.2, 0.25, 0.0);
        world.spawnParticle(Particle.CRIT, impactLoc, 22, 0.4, 0.4, 0.4, 0.15);

        int bonusPercent = (int) Math.round(bonusRatio * 100.0);
        attacker.sendActionBar(Component.text(
                "⚔ Кінний таран з розгону! (+" + bonusPercent + "% шкоди)",
                NamedTextColor.GOLD
        ));
    }

    private boolean isCavalryWeapon(Material type) {
        if (type == null || type.isAir()) {
            return false;
        }
        return Tag.ITEMS_SWORDS.isTagged(type)
                || Tag.ITEMS_AXES.isTagged(type)
                || type == Material.TRIDENT
                || type == Material.MACE;
    }

    // =========================================================================
    // 5. Persistent Virtual Pack Saddlebag Serialization & Inventory Handling
    // =========================================================================

    private void openSaddlebagInventory(Player player, AbstractHorse mount) {
        UUID mountId = mount.getUniqueId();
        Inventory inv = activeSaddlebags.get(mountId);
        if (inv == null) {
            Component title = Component.text("В'ючні Сакви", NamedTextColor.DARK_GRAY)
                    .append(Component.text(" (" + getMountDisplayTitle(mount) + ")", NamedTextColor.GOLD));
            SaddlebagHolder holder = new SaddlebagHolder(mountId);
            inv = Bukkit.createInventory(holder, SADDLEBAG_SIZE, title);
            holder.setInventory(inv);
            loadSaddlebagInventory(mount, inv);
            activeSaddlebags.put(mountId, inv);
        }
        mount.getWorld().playSound(mount.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.9f, 1.0f);
        mount.getWorld().playSound(mount.getLocation(), Sound.BLOCK_CHEST_OPEN, 0.65f, 1.15f);
        player.openInventory(inv);
    }

    private String getMountDisplayTitle(AbstractHorse mount) {
        if (mount instanceof Mule) {
            return "Мул";
        }
        if (mount instanceof Donkey) {
            return "Віслюк";
        }
        return "Кінь";
    }

    private void saveSaddlebagInventory(AbstractHorse mount, Inventory inv) {
        ItemStack[] contents = inv.getContents();
        List<byte[]> serializedSlots = new ArrayList<>(SADDLEBAG_SIZE);
        int totalByteLength = Integer.BYTES;

        for (int i = 0; i < SADDLEBAG_SIZE; i++) {
            ItemStack item = (i < contents.length) ? contents[i] : null;
            if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
                serializedSlots.add(null);
                totalByteLength += Integer.BYTES;
            } else {
                byte[] bytes = item.serializeAsBytes();
                serializedSlots.add(bytes);
                totalByteLength += Integer.BYTES + bytes.length;
            }
        }

        ByteBuffer buffer = ByteBuffer.allocate(totalByteLength);
        buffer.putInt(SADDLEBAG_SIZE);
        for (byte[] slotBytes : serializedSlots) {
            if (slotBytes == null) {
                buffer.putInt(0);
            } else {
                buffer.putInt(slotBytes.length);
                buffer.put(slotBytes);
            }
        }

        String encoded = Base64.getEncoder().encodeToString(buffer.array());
        mount.getPersistentDataContainer().set(keys.muleSaddlebag, PersistentDataType.STRING, encoded);
    }

    private void loadSaddlebagInventory(AbstractHorse mount, Inventory inv) {
        inv.clear();
        String encoded = mount.getPersistentDataContainer().get(keys.muleSaddlebag, PersistentDataType.STRING);
        if (encoded == null || encoded.isBlank()) {
            return;
        }
        try {
            byte[] raw = Base64.getDecoder().decode(encoded);
            ByteBuffer buffer = ByteBuffer.wrap(raw);
            int slotCount = Math.min(SADDLEBAG_SIZE, buffer.getInt());
            for (int i = 0; i < slotCount && buffer.remaining() >= Integer.BYTES; i++) {
                int len = buffer.getInt();
                if (len > 0 && buffer.remaining() >= len) {
                    byte[] itemBytes = new byte[len];
                    buffer.get(itemBytes);
                    inv.setItem(i, ItemStack.deserializeBytes(itemBytes));
                }
            }
        } catch (Exception ex) {
            plugin.getLogger().warning("Не вдалося десеріалізувати в'ючні сакви тварини " + mount.getUniqueId() + ": " + ex.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSaddlebagClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof SaddlebagHolder holder)) {
            return;
        }
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        if (ID_PACK_SADDLEBAGS.equals(getCustomItemId(current)) || ID_PACK_SADDLEBAGS.equals(getCustomItemId(cursor))) {
            event.setCancelled(true);
            if (event.getWhoClicked() instanceof Player player) {
                player.sendActionBar(Component.text("Не можна вкладати в'ючні сакви всередину інших сакв!", NamedTextColor.RED));
            }
            return;
        }
        if (event.getHotbarButton() >= 0 && event.getWhoClicked() instanceof Player player) {
            ItemStack hotbarItem = player.getInventory().getItem(event.getHotbarButton());
            if (ID_PACK_SADDLEBAGS.equals(getCustomItemId(hotbarItem))) {
                event.setCancelled(true);
                return;
            }
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            Entity entity = Bukkit.getEntity(holder.getMountId());
            if (entity instanceof AbstractHorse mount && mount.isValid()) {
                saveSaddlebagInventory(mount, event.getInventory());
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSaddlebagDrag(InventoryDragEvent event) {
        if (!(event.getInventory().getHolder() instanceof SaddlebagHolder holder)) {
            return;
        }
        if (ID_PACK_SADDLEBAGS.equals(getCustomItemId(event.getOldCursor()))) {
            event.setCancelled(true);
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            Entity entity = Bukkit.getEntity(holder.getMountId());
            if (entity instanceof AbstractHorse mount && mount.isValid()) {
                saveSaddlebagInventory(mount, event.getInventory());
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSaddlebagClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof SaddlebagHolder holder)) {
            return;
        }
        Entity entity = Bukkit.getEntity(holder.getMountId());
        if (entity instanceof AbstractHorse mount) {
            saveSaddlebagInventory(mount, event.getInventory());
            mount.getWorld().playSound(mount.getLocation(), Sound.BLOCK_CHEST_CLOSE, 0.6f, 1.15f);
        }
        if (event.getInventory().getViewers().size() <= 1) {
            activeSaddlebags.remove(holder.getMountId());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPackHorseDeath(EntityDeathEvent event) {
        if (!(event.getEntity() instanceof AbstractHorse mount)) {
            return;
        }
        UUID mountId = mount.getUniqueId();
        hoofFatigueCounter.remove(mountId);

        if (hasSaddlebags(mount)) {
            Inventory inv = activeSaddlebags.remove(mountId);
            if (inv == null) {
                SaddlebagHolder holder = new SaddlebagHolder(mountId);
                inv = Bukkit.createInventory(holder, SADDLEBAG_SIZE, Component.text("В'ючні Сакви"));
                loadSaddlebagInventory(mount, inv);
            } else {
                for (org.bukkit.entity.HumanEntity viewer : new ArrayList<>(inv.getViewers())) {
                    viewer.closeInventory();
                }
            }
            for (ItemStack item : inv.getContents()) {
                if (item != null && !item.getType().isAir()) {
                    event.getDrops().add(item);
                }
            }
            event.getDrops().add(createItem(ID_PACK_SADDLEBAGS, 1));
            mount.getPersistentDataContainer().remove(keys.muleSaddlebag);
        }
    }

    private static final class SaddlebagHolder implements InventoryHolder {
        private final UUID mountId;
        private Inventory inventory;

        private SaddlebagHolder(UUID mountId) {
            this.mountId = mountId;
        }

        public UUID getMountId() {
            return mountId;
        }

        public void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    // =========================================================================
    // 6. Realistic Tree Felling & Log Hewing on a Chopping Block
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTreeFellingBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.isSneaking() || player.getGameMode() == GameMode.CREATIVE) {
            return;
        }

        Block origin = event.getBlock();
        if (!Tag.LOGS.isTagged(origin.getType())) {
            return;
        }

        ItemStack tool = player.getInventory().getItemInMainHand();
        if (tool.getType().isAir() || !Tag.ITEMS_AXES.isTagged(tool.getType())) {
            return;
        }

        TreeScanResult scan = detectTree(origin);
        if (!scan.isNaturalTree()) {
            return;
        }

        boolean isLumberAxe = ID_LUMBER_AXE.equals(getCustomItemId(tool));
        World world = origin.getWorld();
        Location soundLoc = origin.getLocation().add(0.5, 0.5, 0.5);
        BlockData logData = origin.getBlockData();

        int felledLogs = 0;
        for (Block logBlock : scan.logs()) {
            if (logBlock.equals(origin)) {
                continue;
            }
            if (Tag.LOGS.isTagged(logBlock.getType())) {
                world.spawnParticle(Particle.BLOCK, logBlock.getLocation().add(0.5, 0.5, 0.5), 6, 0.3, 0.3, 0.3, 0.05, logData);
                logBlock.breakNaturally(tool);
                felledLogs++;
            }
        }

        int felledLeaves = 0;
        for (Block leafBlock : scan.leaves()) {
            if (Tag.LEAVES.isTagged(leafBlock.getType())) {
                if (felledLeaves < 18) {
                    world.spawnParticle(
                            Particle.BLOCK,
                            leafBlock.getLocation().add(0.5, 0.5, 0.5),
                            4, 0.35, 0.35, 0.35, 0.02,
                            leafBlock.getBlockData()
                    );
                }
                leafBlock.breakNaturally();
                felledLeaves++;
            }
        }

        if (felledLogs > 0) {
            world.playSound(soundLoc, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 0.85f, 0.75f);
            world.playSound(soundLoc, Sound.BLOCK_WOOD_BREAK, 1.0f, 0.8f);

            int durabilityCost = isLumberAxe ? Math.max(1, felledLogs / 2) : felledLogs;
            applyAxeDurabilityDamage(player, tool, durabilityCost);

            int totalLogs = felledLogs + 1;
            player.sendActionBar(Component.text(
                    "🌲 Дерево повалено! (Зрубано колод: " + totalLogs + ")",
                    NamedTextColor.GREEN
            ));
        }
    }

    private TreeScanResult detectTree(Block startBlock) {
        Material rootType = startBlock.getType();
        int minY = startBlock.getY();

        Set<Block> visitedLogs = new HashSet<>();
        List<Block> orderedLogs = new ArrayList<>();
        Set<Block> attachedLeaves = new HashSet<>();
        int naturalLeafCount = 0;

        Queue<Block> queue = new ArrayDeque<>();
        queue.add(startBlock);
        visitedLogs.add(startBlock);

        while (!queue.isEmpty() && orderedLogs.size() < MAX_TREE_LOGS) {
            Block current = queue.poll();
            orderedLogs.add(current);

            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) {
                            continue;
                        }
                        Block neighbor = current.getRelative(dx, dy, dz);
                        if (neighbor.getY() < minY) {
                            continue;
                        }

                        Material neighborType = neighbor.getType();
                        if (neighborType == rootType && !visitedLogs.contains(neighbor)) {
                            if (visitedLogs.size() < MAX_TREE_LOGS) {
                                visitedLogs.add(neighbor);
                                queue.add(neighbor);
                            }
                        } else if (Tag.LEAVES.isTagged(neighborType)) {
                            if (neighbor.getBlockData() instanceof Leaves leavesData) {
                                if (!leavesData.isPersistent()) {
                                    naturalLeafCount++;
                                    if (attachedLeaves.size() < 65) {
                                        attachedLeaves.add(neighbor);
                                    }
                                }
                            } else {
                                naturalLeafCount++;
                                if (attachedLeaves.size() < 65) {
                                    attachedLeaves.add(neighbor);
                                }
                            }
                        }
                    }
                }
            }
        }

        boolean isTree = orderedLogs.size() > 1 && naturalLeafCount >= 3;
        return new TreeScanResult(orderedLogs, attachedLeaves, isTree);
    }

    private record TreeScanResult(List<Block> logs, Set<Block> leaves, boolean isNaturalTree) {
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChoppingBlockHew(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked == null || !Tag.LOGS.isTagged(clicked.getType())) {
            return;
        }

        Player player = event.getPlayer();
        Action action = event.getAction();
        boolean validAction = (action == Action.LEFT_CLICK_BLOCK)
                || (action == Action.RIGHT_CLICK_BLOCK && player.isSneaking());
        if (!validAction) {
            return;
        }

        ItemStack axe = player.getInventory().getItemInMainHand();
        if (axe.getType().isAir() || !Tag.ITEMS_AXES.isTagged(axe.getType())) {
            return;
        }

        Block baseBlock = clicked.getRelative(BlockFace.DOWN);
        if (!isChoppingBlockBase(baseBlock.getType())) {
            return;
        }

        Material plankMaterial = resolvePlanksForLog(clicked.getType());
        if (plankMaterial == null) {
            return;
        }

        event.setCancelled(true);

        boolean isLumberAxe = ID_LUMBER_AXE.equals(getCustomItemId(axe));
        int plankCount = isLumberAxe ? 8 : 6;
        int stickCount = isLumberAxe ? 4 : 2;
        if (NestoriumKeys.isOwner(player)) {
            plankCount += 2;
        }

        BlockData logBlockData = clicked.getBlockData();
        Location dropLoc = clicked.getLocation().add(0.5, 0.45, 0.5);
        World world = clicked.getWorld();

        clicked.setType(Material.AIR);

        world.dropItemNaturally(dropLoc, new ItemStack(plankMaterial, plankCount));
        world.dropItemNaturally(dropLoc, new ItemStack(Material.STICK, stickCount));

        world.playSound(dropLoc, Sound.ITEM_AXE_STRIP, 1.0f, 0.85f);
        world.playSound(dropLoc, Sound.BLOCK_WOOD_BREAK, 1.0f, 1.15f);
        world.spawnParticle(Particle.BLOCK, dropLoc, 28, 0.28, 0.22, 0.28, 0.12, logBlockData);
        world.spawnParticle(Particle.CRIT, dropLoc, 10, 0.25, 0.2, 0.25, 0.06);

        if (player.getGameMode() != GameMode.CREATIVE) {
            applyAxeDurabilityDamage(player, axe, 1);
        }

        player.sendActionBar(Component.text(
                "🪓 Колоду розколото на плахи: +" + plankCount + " дощок та +" + stickCount + " палиць!",
                NamedTextColor.GOLD
        ));
    }

    private boolean isChoppingBlockBase(Material type) {
        if (type == Material.STONECUTTER
                || type == Material.SMOOTH_STONE
                || type == Material.SMOOTH_STONE_SLAB
                || type == Material.POLISHED_ANDESITE) {
            return true;
        }
        return Tag.LOGS.isTagged(type) && type.name().startsWith("STRIPPED_");
    }

    private Material resolvePlanksForLog(Material logType) {
        String name = logType.name();
        if (name.contains("OAK") && !name.contains("DARK_OAK") && !name.contains("PALE_OAK")) {
            return Material.OAK_PLANKS;
        }
        if (name.contains("SPRUCE")) {
            return Material.SPRUCE_PLANKS;
        }
        if (name.contains("BIRCH")) {
            return Material.BIRCH_PLANKS;
        }
        if (name.contains("JUNGLE")) {
            return Material.JUNGLE_PLANKS;
        }
        if (name.contains("ACACIA")) {
            return Material.ACACIA_PLANKS;
        }
        if (name.contains("DARK_OAK")) {
            return Material.DARK_OAK_PLANKS;
        }
        if (name.contains("MANGROVE")) {
            return Material.MANGROVE_PLANKS;
        }
        if (name.contains("CHERRY")) {
            return Material.CHERRY_PLANKS;
        }
        if (name.contains("CRIMSON")) {
            return Material.CRIMSON_PLANKS;
        }
        if (name.contains("WARPED")) {
            return Material.WARPED_PLANKS;
        }
        if (name.contains("PALE_OAK")) {
            Material palePlanks = Material.matchMaterial("PALE_OAK_PLANKS");
            return palePlanks != null ? palePlanks : Material.OAK_PLANKS;
        }
        return Material.OAK_PLANKS;
    }

    private void applyAxeDurabilityDamage(Player player, ItemStack axe, int rawDamage) {
        if (rawDamage <= 0 || !(axe.getItemMeta() instanceof Damageable damageable)) {
            return;
        }
        int unbreakingLevel = axe.getEnchantmentLevel(Enchantment.UNBREAKING);
        int actualDamage = 0;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < rawDamage; i++) {
            if (unbreakingLevel <= 0 || random.nextInt(unbreakingLevel + 1) == 0) {
                actualDamage++;
            }
        }
        if (actualDamage <= 0) {
            return;
        }

        int maxDurability = axe.getType().getMaxDurability();
        int newDamage = damageable.getDamage() + actualDamage;
        if (newDamage >= maxDurability) {
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.0f, 1.0f);
            player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
        } else {
            damageable.setDamage(newDamage);
            axe.setItemMeta(damageable);
        }
    }
}
