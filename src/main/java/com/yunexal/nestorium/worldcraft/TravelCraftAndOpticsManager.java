package com.yunexal.nestorium.worldcraft;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Lightable;
import org.bukkit.entity.Boss;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Recipe;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.ShapelessRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;

/**
 * Module 22: Field Spyglass Optics, Signal Flares, Hired Guardian Contracts,
 * Hard Water Impact Physics, Pullable 27-Slot Hand Carts, Ink Quills, Herbal Tea & Smoking Pipes.
 */
public class TravelCraftAndOpticsManager implements Listener {

    public static final String ID_GOLEM_CONTRACT = "golem_guard_contract";
    public static final String ID_SIGNAL_FLARE = "signal_flare";
    public static final String ID_HAND_CART = "hand_cart";
    public static final String ID_INK_QUILL = "ink_quill";
    public static final String ID_HERBAL_TEA = "herbal_tea";
    public static final String ID_SMOKING_PIPE = "smoking_pipe";

    private static final double SPYGLASS_RANGE = 96.0;
    private static final double FLARE_ALERT_RADIUS = 320.0;
    private static final float HARD_WATER_MIN_FALL = 12.0f;
    private static final long PIPE_COOLDOWN_MS = 25_000L;

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final BiFunction<String, Integer, ItemStack> itemFactory;
    private final BiConsumer<Player, Double> staminaRestorer;

    private final List<NamespacedKey> registeredRecipes = new ArrayList<>();
    private final Map<UUID, Float> trackedFallDistances = new HashMap<>();
    private final Map<UUID, UUID> pulledCarts = new HashMap<>();
    private final Map<UUID, Long> pipeCooldowns = new HashMap<>();
    private final Set<UUID> destroyedCartsGuard = new HashSet<>();

    private NamespacedKey golemContractRecipeKey;
    private BukkitTask opticsAndCartTask;

    public TravelCraftAndOpticsManager(JavaPlugin plugin, NestoriumKeys keys,
                                         BiFunction<String, Integer, ItemStack> itemFactory,
                                         BiConsumer<Player, Double> staminaRestorer) {
        this.plugin = plugin;
        this.keys = keys;
        this.itemFactory = itemFactory;
        this.staminaRestorer = staminaRestorer;
    }

    public void start() {
        registerRecipes();
        opticsAndCartTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickOpticsAndCarts, 2L, 2L);
    }

    public void shutdown() {
        if (opticsAndCartTask != null) {
            opticsAndCartTask.cancel();
            opticsAndCartTask = null;
        }
        for (NamespacedKey key : registeredRecipes) {
            Bukkit.removeRecipe(key);
        }
        registeredRecipes.clear();
        trackedFallDistances.clear();
        pulledCarts.clear();
        pipeCooldowns.clear();
        destroyedCartsGuard.clear();
    }

    public List<String> getItemIds() {
        return List.of(
                ID_GOLEM_CONTRACT, ID_SIGNAL_FLARE, ID_HAND_CART,
                ID_INK_QUILL, ID_HERBAL_TEA, ID_SMOKING_PIPE
        );
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) {
            return null;
        }
        int safe = Math.max(1, amount);
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_GOLEM_CONTRACT -> createCustomItem(Material.PAPER, ID_GOLEM_CONTRACT, "Грамота Найманого Вартового",
                    NamedTextColor.GOLD, 6210, 16,
                    List.of("Королівський контракт на найм Залізного Вартового", "ПКМ по землі — найняти охоронця застави"), safe);
            case ID_SIGNAL_FLARE -> createCustomItem(Material.FIREWORK_ROCKET, ID_SIGNAL_FLARE, "Сигнальна Ракета",
                    NamedTextColor.RED, 6211, 16,
                    List.of("Дальній димовий і світловий сигнал союзникам", "ПКМ — запуск яскравої ракети в небо (до 320м)"), safe);
            case ID_HAND_CART -> createCustomItem(Material.CHEST_MINECART, ID_HAND_CART, "Ручний Візок (Сани)",
                    NamedTextColor.GOLD, 6212, 1,
                    List.of("Вантажний візок на 27 слотів для караванів", "ПКМ по землі — поставити, ПКМ — тягнути, Shift+ПКМ — скриня"), safe);
            case ID_INK_QUILL -> createCustomItem(Material.FEATHER, ID_INK_QUILL, "Перо з Чорнилом",
                    NamedTextColor.AQUA, 6213, 16,
                    List.of("Заміна іменним біркам для підпису тварин і варти", "Впишіть ім'я на ковадлі та натисніть ПКМ по істоті"), safe);
            case ID_HERBAL_TEA -> createCustomItem(Material.MUSHROOM_STEW, ID_HERBAL_TEA, "Запашний Трав'яний Чай",
                    NamedTextColor.GREEN, 6214, 16,
                    List.of("Гарячий настій із лісових трав та ягід", "Відновлює +25 витривалості (+35 біля вогнища)"), safe);
            case ID_SMOKING_PIPE -> createCustomItem(Material.STICK, ID_SMOKING_PIPE, "Дерев'яна Люлька",
                    NamedTextColor.GOLD, 6215, 1,
                    List.of("Розкурюється біля багаття або кресалом у лівій руці", "Споживає суху ламінарію та знімає втому (+35 стаміни)"), safe);
            default -> null;
        };
    }

    private ItemStack createCustomItem(Material mat, String id, String name, NamedTextColor color,
                                       int cmd, int maxStack, List<String> loreLines, int amount) {
        ItemStack item = new ItemStack(mat, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false));
            meta.setCustomModelData(cmd);
            meta.setMaxStackSize(maxStack);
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
        ItemStack florinSample = itemFactory != null ? itemFactory.apply("gold_florin", 1) : null;
        Material florinMat = florinSample != null ? florinSample.getType() : Material.GOLD_INGOT;

        golemContractRecipeKey = new NamespacedKey(plugin, "recipe_golem_guard_contract");
        Bukkit.removeRecipe(golemContractRecipeKey);
        ShapedRecipe contractRecipe = new ShapedRecipe(golemContractRecipeKey, createItem(ID_GOLEM_CONTRACT, 1));
        contractRecipe.shape("IGI", "RPR", " I ");
        contractRecipe.setIngredient('I', Material.IRON_INGOT);
        contractRecipe.setIngredient('G', florinMat);
        contractRecipe.setIngredient('R', Material.PAPER);
        contractRecipe.setIngredient('P', Material.CARVED_PUMPKIN);
        Bukkit.addRecipe(contractRecipe);
        registeredRecipes.add(golemContractRecipeKey);

        NamespacedKey flareKey = new NamespacedKey(plugin, "recipe_signal_flare");
        Bukkit.removeRecipe(flareKey);
        ShapedRecipe flareRecipe = new ShapedRecipe(flareKey, createItem(ID_SIGNAL_FLARE, 2));
        flareRecipe.shape(" G ", "PRP", " S ");
        flareRecipe.setIngredient('G', Material.GUNPOWDER);
        flareRecipe.setIngredient('P', Material.PAPER);
        flareRecipe.setIngredient('R', Material.RED_DYE);
        flareRecipe.setIngredient('S', Material.STICK);
        Bukkit.addRecipe(flareRecipe);
        registeredRecipes.add(flareKey);

        NamespacedKey cartKey = new NamespacedKey(plugin, "recipe_hand_cart");
        Bukkit.removeRecipe(cartKey);
        ShapedRecipe cartRecipe = new ShapedRecipe(cartKey, createItem(ID_HAND_CART, 1));
        cartRecipe.shape("P P", "PCP", "S S");
        cartRecipe.setIngredient('P', new RecipeChoice.MaterialChoice(Tag.PLANKS));
        cartRecipe.setIngredient('C', Material.CHEST);
        cartRecipe.setIngredient('S', Material.STICK);
        Bukkit.addRecipe(cartRecipe);
        registeredRecipes.add(cartKey);

        NamespacedKey quillKey = new NamespacedKey(plugin, "recipe_ink_quill");
        Bukkit.removeRecipe(quillKey);
        ShapelessRecipe quillRecipe = new ShapelessRecipe(quillKey, createItem(ID_INK_QUILL, 1));
        quillRecipe.addIngredient(Material.FEATHER);
        quillRecipe.addIngredient(Material.INK_SAC);
        quillRecipe.addIngredient(Material.PAPER);
        Bukkit.addRecipe(quillRecipe);
        registeredRecipes.add(quillKey);

        NamespacedKey teaKey = new NamespacedKey(plugin, "recipe_herbal_tea");
        Bukkit.removeRecipe(teaKey);
        ShapelessRecipe teaRecipe = new ShapelessRecipe(teaKey, createItem(ID_HERBAL_TEA, 1));
        teaRecipe.addIngredient(Material.BOWL);
        teaRecipe.addIngredient(Material.DANDELION);
        teaRecipe.addIngredient(Material.SWEET_BERRIES);
        teaRecipe.addIngredient(Material.FERN);
        Bukkit.addRecipe(teaRecipe);
        registeredRecipes.add(teaKey);

        NamespacedKey pipeKey = new NamespacedKey(plugin, "recipe_smoking_pipe");
        Bukkit.removeRecipe(pipeKey);
        ShapedRecipe pipeRecipe = new ShapedRecipe(pipeKey, createItem(ID_SMOKING_PIPE, 1));
        pipeRecipe.shape("  B", " S ", "K  ");
        pipeRecipe.setIngredient('B', Material.BOWL);
        pipeRecipe.setIngredient('S', Material.STICK);
        pipeRecipe.setIngredient('K', Material.DRIED_KELP);
        Bukkit.addRecipe(pipeRecipe);
        registeredRecipes.add(pipeKey);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPrepareItemCraft(PrepareItemCraftEvent event) {
        Recipe recipe = event.getRecipe();
        if (!(recipe instanceof ShapedRecipe shaped) || !shaped.getKey().equals(golemContractRecipeKey)) {
            return;
        }
        ItemStack[] matrix = event.getInventory().getMatrix();
        if (matrix.length > 1) {
            ItemStack florinSlot = matrix[1];
            if (!isCustomItem(florinSlot, "gold_florin")) {
                event.getInventory().setResult(null);
                return;
            }
            event.getInventory().setResult(createItem(ID_GOLEM_CONTRACT, 1));
        }
    }

    // =========================================================================
    // ВЗАЄМОДІЇ: НАЙМ ВАРТОВОГО, СИГНАЛЬНА РАКЕТА, ВІЗОК, ЛЮЛЬКА, ПЕРО
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.RIGHT_CLICK_AIR) {
            return;
        }
        ItemStack main = player.getInventory().getItemInMainHand();
        Block clicked = event.getClickedBlock();

        if (isCustomItem(main, ID_SIGNAL_FLARE)) {
            event.setCancelled(true);
            launchSignalFlare(player, main);
            return;
        }

        if (isCustomItem(main, ID_SMOKING_PIPE)) {
            event.setCancelled(true);
            smokePipe(player);
            return;
        }

        if (action == Action.RIGHT_CLICK_BLOCK && clicked != null) {
            if (isCustomItem(main, ID_GOLEM_CONTRACT)) {
                event.setCancelled(true);
                hireIronGuardian(player, clicked, event.getBlockFace(), main);
                return;
            }
            if (isCustomItem(main, ID_HAND_CART)) {
                event.setCancelled(true);
                placeHandCart(player, clicked, event.getBlockFace(), main);
            }
        }
    }

    private void hireIronGuardian(Player player, Block clicked, BlockFace face, ItemStack contract) {
        Location spawnLoc = clicked.getRelative(face).getLocation().add(0.5, 0.05, 0.5);
        player.getWorld().spawn(spawnLoc, IronGolem.class, CreatureSpawnEvent.SpawnReason.CUSTOM, golem -> {
            golem.setPlayerCreated(true);
            golem.customName(Component.text("Вартовий Заставу (" + player.getName() + ")", NamedTextColor.GOLD));
            golem.setCustomNameVisible(true);
            golem.setRemoveWhenFarAway(false);
        });
        consumeIfNotCreative(player, contract);
        player.getWorld().playSound(spawnLoc, Sound.ENTITY_IRON_GOLEM_REPAIR, 1.0f, 1.0f);
        player.sendMessage(Component.text("Залізний Вартовий заступив на службу за контрактом!", NamedTextColor.GREEN));
    }

    private void launchSignalFlare(Player player, ItemStack flare) {
        consumeIfNotCreative(player, flare);
        Location origin = player.getEyeLocation().clone();
        World world = origin.getWorld();
        world.playSound(origin, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1.5f, 0.8f);

        new BukkitRunnable() {
            int ticks = 0;

            @Override
            public void run() {
                if (ticks >= 160 || world.getPlayers().isEmpty()) {
                    cancel();
                    return;
                }
                double height = Math.min(44.0, ticks * 0.65);
                Location tip = origin.clone().add(0, height, 0);
                Particle.DustOptions redDust = new Particle.DustOptions(Color.fromRGB(255, 55, 30), 2.4f);
                world.spawnParticle(Particle.DUST, tip, 10, 0.25, 0.45, 0.25, 0.0, redDust, true);
                world.spawnParticle(Particle.CAMPFIRE_SIGNAL_SMOKE, tip, 3, 0.15, 0.3, 0.15, 0.02, null, true);
                if (ticks == 20 || ticks == 60) {
                    world.spawnParticle(Particle.FLAME, tip, 24, 0.6, 0.6, 0.6, 0.05, null, true);
                    world.playSound(tip, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 2.0f, 1.1f);
                }
                ticks += 2;
            }
        }.runTaskTimer(plugin, 0L, 2L);

        for (Player other : world.getPlayers()) {
            if (other.equals(player)) {
                continue;
            }
            Location otherLoc = other.getLocation();
            double dist = otherLoc.distance(origin);
            if (dist <= FLARE_ALERT_RADIUS) {
                Vector toFlare = origin.toVector().subtract(otherLoc.toVector());
                float yaw = (float) Math.toDegrees(Math.atan2(-toFlare.getX(), toFlare.getZ()));
                String bearing = formatCardinalUa(yaw);
                other.sendMessage(Component.text("Сигнальна ракета! Напрямок: " + bearing + " (~" + Math.round(dist) + "м від вас)", NamedTextColor.RED));
                other.playSound(otherLoc, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE_FAR, 1.0f, 1.0f);
            }
        }
        player.sendActionBar(Component.text("Сигнальну ракету запущено в небо!", NamedTextColor.GOLD));
    }

    private void placeHandCart(Player player, Block clicked, BlockFace face, ItemStack item) {
        Location spawnLoc = clicked.getRelative(face).getLocation().add(0.5, 0.1, 0.5);
        spawnLoc.setYaw(player.getLocation().getYaw());
        String cartUuid = UUID.randomUUID().toString();

        ChestBoat cart = player.getWorld().spawn(spawnLoc, ChestBoat.class, CreatureSpawnEvent.SpawnReason.CUSTOM, entity -> {
            entity.getPersistentDataContainer().set(keys.handCartId, PersistentDataType.STRING, cartUuid);
            entity.customName(Component.text("Ручний Візок (" + player.getName() + ")", NamedTextColor.GOLD));
            entity.setCustomNameVisible(true);
            entity.setSilent(true);
        });
        consumeIfNotCreative(player, item);
        pulledCarts.put(player.getUniqueId(), cart.getUniqueId());
        player.getWorld().playSound(spawnLoc, Sound.BLOCK_WOOD_PLACE, 1.0f, 0.9f);
        player.sendMessage(Component.text("Ручний Візок поставлено! Він слідує за вами. ПКМ — відчепити/причепити, Shift+ПКМ — відкрити вантаж.", NamedTextColor.GREEN));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Player player = event.getPlayer();
        Entity target = event.getRightClicked();

        if (target instanceof ChestBoat cart && cart.getPersistentDataContainer().has(keys.handCartId, PersistentDataType.STRING)) {
            if (player.isSneaking()) {
                event.setCancelled(true);
                player.openInventory(cart.getInventory());
            } else {
                event.setCancelled(true);
                toggleCartPull(player, cart);
            }
            return;
        }

        ItemStack main = player.getInventory().getItemInMainHand();
        if (isCustomItem(main, ID_INK_QUILL)) {
            event.setCancelled(true);
            applyInkQuillRename(player, target, main);
        }
    }

    private void toggleCartPull(Player player, ChestBoat cart) {
        UUID current = pulledCarts.get(player.getUniqueId());
        if (cart.getUniqueId().equals(current)) {
            pulledCarts.remove(player.getUniqueId());
            player.sendActionBar(Component.text("Ви зупинили та відчепили візок.", NamedTextColor.YELLOW));
            player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.8f, 0.8f);
        } else {
            pulledCarts.put(player.getUniqueId(), cart.getUniqueId());
            player.sendActionBar(Component.text("Ви взялись за голоблі та тягнете візок за собою.", NamedTextColor.GREEN));
            player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.8f, 1.2f);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleEnter(VehicleEnterEvent event) {
        if (event.getVehicle().getPersistentDataContainer().has(keys.handCartId, PersistentDataType.STRING)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDestroy(VehicleDestroyEvent event) {
        Entity vehicle = event.getVehicle();
        if (!(vehicle instanceof ChestBoat cart) || !cart.getPersistentDataContainer().has(keys.handCartId, PersistentDataType.STRING)) {
            return;
        }
        event.setCancelled(true);
        if (!destroyedCartsGuard.add(cart.getUniqueId())) {
            return;
        }

        pulledCarts.values().removeIf(uuid -> uuid.equals(cart.getUniqueId()));
        Location loc = cart.getLocation();
        Inventory inv = cart.getInventory();
        for (ItemStack content : inv.getContents()) {
            if (content != null && !content.getType().isAir()) {
                cart.getWorld().dropItemNaturally(loc, content.clone());
            }
        }
        inv.clear();

        boolean isCreativeBreaker = event.getAttacker() instanceof Player p && p.getGameMode() == GameMode.CREATIVE;
        if (!isCreativeBreaker) {
            cart.getWorld().dropItemNaturally(loc, createItem(ID_HAND_CART, 1));
        }
        cart.remove();
        Bukkit.getScheduler().runTaskLater(plugin, () -> destroyedCartsGuard.remove(cart.getUniqueId()), 20L);
    }

    private void applyInkQuillRename(Player player, Entity target, ItemStack quill) {
        if (target instanceof Player || target instanceof Boss || !(target instanceof LivingEntity living)) {
            player.sendMessage(Component.text("Неможливо записати ім'я для цієї цілі!", NamedTextColor.RED));
            return;
        }
        ItemMeta meta = quill.getItemMeta();
        if (meta == null || !meta.hasDisplayName() || meta.displayName() == null) {
            player.sendMessage(Component.text("Спочатку впишіть нове ім'я на Перо з Чорнилом на ковадлі!", NamedTextColor.YELLOW));
            return;
        }
        String customName = PlainTextComponentSerializer.plainText().serialize(meta.displayName());
        if (customName.equalsIgnoreCase("Перо з Чорнилом") || customName.isBlank()) {
            player.sendMessage(Component.text("Спочатку впишіть нове ім'я на Перо з Чорнилом на ковадлі!", NamedTextColor.YELLOW));
            return;
        }
        living.customName(Component.text(customName, NamedTextColor.WHITE));
        living.setCustomNameVisible(true);
        if (living instanceof Mob mob) {
            mob.setRemoveWhenFarAway(false);
        }
        consumeIfNotCreative(player, quill);
        player.getWorld().playSound(target.getLocation(), Sound.UI_CARTOGRAPHY_TABLE_TAKE_RESULT, 1.0f, 1.1f);
        player.sendMessage(Component.text("Істоту перейменовано: " + customName, NamedTextColor.GREEN));
    }

    // =========================================================================
    // ЧАЙ, ЛЮЛЬКА ТА ПАДІННЯ У ВОДУ З ВЕЛИКОЇ ВИСОТИ
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        ItemStack item = event.getItem();
        if (!isCustomItem(item, ID_HERBAL_TEA)) {
            return;
        }
        boolean nearFire = isNearLitFireSource(player.getLocation(), 4);
        double restore = nearFire ? 35.0 : 25.0;
        if (staminaRestorer != null) {
            staminaRestorer.accept(player, restore);
        }
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        double warmth = pdc.getOrDefault(keys.warmth, PersistentDataType.DOUBLE, 50.0);
        pdc.set(keys.warmth, PersistentDataType.DOUBLE, Math.min(100.0, warmth + 18.0));
        player.removePotionEffect(PotionEffectType.HUNGER);
        player.sendMessage(Component.text("Трав'яний чай зігрів тіло та відновив +" + (int) restore + " витривалості.", NamedTextColor.GREEN));
    }

    private void smokePipe(Player player) {
        long now = System.currentTimeMillis();
        long last = pipeCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now - last < PIPE_COOLDOWN_MS) {
            long waitSec = (PIPE_COOLDOWN_MS - (now - last)) / 1000L + 1;
            player.sendActionBar(Component.text("Люлька ще гаряча, зачекайте " + waitSec + "с.", NamedTextColor.GRAY));
            return;
        }
        boolean hasIgnition = isNearLitFireSource(player.getLocation(), 4)
                || player.getInventory().getItemInOffHand().getType() == Material.FLINT_AND_STEEL;
        if (!hasIgnition) {
            player.sendActionBar(Component.text("Підійдіть до вогнища або візьміть кресало в ліву руку, щоб розкурити люльку!", NamedTextColor.YELLOW));
            return;
        }
        if (player.getGameMode() != GameMode.CREATIVE && !consumeOneMaterial(player.getInventory(), Material.DRIED_KELP)) {
            player.sendActionBar(Component.text("Потрібна сушена ламінарія для набивання люльки!", NamedTextColor.RED));
            return;
        }

        pipeCooldowns.put(player.getUniqueId(), now);
        if (staminaRestorer != null) {
            staminaRestorer.accept(player, 35.0);
        }
        player.removePotionEffect(PotionEffectType.DARKNESS);
        player.removePotionEffect(PotionEffectType.WEAKNESS);
        PersistentDataContainer pdc = player.getPersistentDataContainer();
        double warmth = pdc.getOrDefault(keys.warmth, PersistentDataType.DOUBLE, 50.0);
        pdc.set(keys.warmth, PersistentDataType.DOUBLE, Math.min(100.0, warmth + 10.0));

        Location smokeLoc = player.getEyeLocation().add(player.getLocation().getDirection().multiply(0.45));
        player.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, smokeLoc, 6, 0.12, 0.1, 0.12, 0.01);
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_CAMPFIRE_CRACKLE, 0.8f, 1.3f);
        player.sendActionBar(Component.text("Запашна люлька розслабила нерви та відновила +35 витривалості.", NamedTextColor.GOLD));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR || player.isGliding()) {
            trackedFallDistances.remove(player.getUniqueId());
            return;
        }
        Block feetBlock = player.getLocation().getBlock();
        boolean inWater = feetBlock.getType() == Material.WATER || player.isInWater();
        if (!inWater && !player.isOnGround() && player.getFallDistance() > 2.0f) {
            float prev = trackedFallDistances.getOrDefault(player.getUniqueId(), 0.0f);
            trackedFallDistances.put(player.getUniqueId(), Math.max(prev, player.getFallDistance()));
            return;
        }

        Float fallDist = trackedFallDistances.remove(player.getUniqueId());
        if (inWater && fallDist != null && fallDist > HARD_WATER_MIN_FALL) {
            double dmg = Math.min(26.0, (fallDist - HARD_WATER_MIN_FALL) * 1.15);
            player.damage(dmg);
            player.getWorld().playSound(player.getLocation(), Sound.ENTITY_PLAYER_SPLASH_HIGH_SPEED, 1.2f, 0.8f);
            player.getWorld().spawnParticle(Particle.SPLASH, player.getLocation().add(0, 0.4, 0), 25, 0.6, 0.3, 0.6, 0.15);
            if (fallDist > 18.0f) {
                PersistentDataContainer pdc = player.getPersistentDataContainer();
                int frac = pdc.getOrDefault(keys.fractureTicks, PersistentDataType.INTEGER, 0);
                pdc.set(keys.fractureTicks, PersistentDataType.INTEGER, Math.max(frac, 1800));
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 240, 1, false, true, true));
            }
            player.sendMessage(Component.text("Сильний удар об поверхню води з висоти " + Math.round(fallDist) + "м!", NamedTextColor.RED));
        }
    }

    // =========================================================================
    // ПЕРІОДИЧНЕ ОНОВЛЕННЯ: ОПТИКА ПІДЗОРНОЇ ТРУБИ ТА ФІЗИКА ВІЗКІВ
    // =========================================================================

    private void tickOpticsAndCarts() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isUsingSpyglass(player)) {
                sendOpticsHud(player);
            }
        }
        tickPulledCarts();
    }

    private boolean isUsingSpyglass(Player player) {
        if (!player.isHandRaised()) {
            return false;
        }
        Material main = player.getInventory().getItemInMainHand().getType();
        Material off = player.getInventory().getItemInOffHand().getType();
        return main == Material.SPYGLASS || off == Material.SPYGLASS;
    }

    private void sendOpticsHud(Player player) {
        Location eye = player.getEyeLocation();
        String cardinal = formatCardinalUa(eye.getYaw());
        RayTraceResult ray = player.getWorld().rayTrace(
                eye, eye.getDirection(), SPYGLASS_RANGE, FluidCollisionMode.NEVER, true, 0.6,
                entity -> entity != player && entity instanceof LivingEntity
        );

        if (ray == null) {
            player.sendActionBar(Component.text("Оптика [" + cardinal + "] | >96м (горизонт)", NamedTextColor.AQUA));
            return;
        }

        double dist = Math.round(eye.toVector().distance(ray.getHitPosition()));
        Entity hitEntity = ray.getHitEntity();
        if (hitEntity instanceof LivingEntity target) {
            AttributeInstance armorAttr = target.getAttribute(Attribute.ARMOR);
            double armor = armorAttr != null ? armorAttr.getValue() : 0.0;
            String armorLabel = armor >= 12.0 ? "Важкі лати" : (armor >= 4.0 ? "Середня броня" : "Без броні");
            String name = target instanceof Player ? target.getName() : target.getType().name().toLowerCase(Locale.ROOT);
            player.sendActionBar(Component.text(
                    "Оптика [" + cardinal + "] | " + (int) dist + "м | Ціль: " + name
                            + " | HP: " + (int) Math.ceil(target.getHealth()) + " | " + armorLabel,
                    NamedTextColor.GOLD
            ));
            return;
        }

        long dy = Math.round(ray.getHitPosition().getY() - eye.getY());
        String elev = dy >= 0 ? "+" + dy + "м" : dy + "м";
        player.sendActionBar(Component.text(
                "Оптика [" + cardinal + "] | Дистанція: " + (int) dist + "м (" + elev + ")",
                NamedTextColor.AQUA
        ));
    }

    private void tickPulledCarts() {
        Iterator<Map.Entry<UUID, UUID>> it = pulledCarts.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, UUID> entry = it.next();
            Player player = Bukkit.getPlayer(entry.getKey());
            Entity cartEnt = Bukkit.getEntity(entry.getValue());
            if (player == null || !player.isOnline() || player.isDead()
                    || !(cartEnt instanceof ChestBoat cart) || !cart.isValid()
                    || !cart.getWorld().equals(player.getWorld())) {
                it.remove();
                continue;
            }

            double dist = cart.getLocation().distance(player.getLocation());
            if (dist > 14.0) {
                it.remove();
                player.sendMessage(Component.text("Мотузка візка обірвалася (ви відійшли надто далеко)!", NamedTextColor.YELLOW));
                continue;
            }

            Vector backDir = player.getLocation().getDirection().setY(0);
            if (backDir.lengthSquared() < 0.01) {
                backDir = new Vector(0, 0, 1);
            } else {
                backDir.normalize();
            }
            Location desired = player.getLocation().clone().subtract(backDir.multiply(2.1));
            Vector delta = desired.toVector().subtract(cart.getLocation().toVector());
            Vector horiz = new Vector(delta.getX(), 0, delta.getZ());
            double hDist = horiz.length();
            if (hDist > 0.75) {
                Vector step = horiz.normalize().multiply(Math.min(0.42, hDist * 0.28));
                Block frontBlock = cart.getLocation().add(step.clone().normalize().multiply(0.9)).getBlock();
                double vy = cart.getVelocity().getY();
                if (!frontBlock.isPassable() && frontBlock.getRelative(BlockFace.UP).isPassable()) {
                    vy = 0.42;
                }
                cart.setVelocity(new Vector(step.getX(), vy, step.getZ()));
                cart.setRotation(player.getLocation().getYaw(), 0f);
            }

            if (countFilledSlots(cart.getInventory()) >= 14) {
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 10, 0, false, false, false));
            }
            spawnTowRopeParticles(player, cart);
        }
    }

    private void spawnTowRopeParticles(Player player, ChestBoat cart) {
        Location a = player.getLocation().add(0, 0.95, 0);
        Location b = cart.getLocation().add(0, 0.55, 0);
        Vector step = b.toVector().subtract(a.toVector()).multiply(0.25);
        Location p = a.clone();
        for (int i = 1; i <= 3; i++) {
            p.add(step);
            player.getWorld().spawnParticle(Particle.WAX_OFF, p, 1, 0, 0, 0, 0);
        }
    }

    private int countFilledSlots(Inventory inv) {
        int count = 0;
        for (ItemStack item : inv.getContents()) {
            if (item != null && !item.getType().isAir()) {
                count++;
            }
        }
        return count;
    }

    private boolean isNearLitFireSource(Location center, int radius) {
        Block origin = center.getBlock();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Block b = origin.getRelative(dx, dy, dz);
                    Material m = b.getType();
                    if (m == Material.FIRE || m == Material.SOUL_FIRE) {
                        return true;
                    }
                    if ((m == Material.CAMPFIRE || m == Material.SOUL_CAMPFIRE
                            || m == Material.FURNACE || m == Material.BLAST_FURNACE || m == Material.SMOKER)
                            && b.getBlockData() instanceof Lightable lightable && lightable.isLit()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private String formatCardinalUa(float rawYaw) {
        double yaw = ((rawYaw % 360.0) + 360.0) % 360.0;
        if (yaw >= 337.5 || yaw < 22.5) {
            return "Пд";
        } else if (yaw < 67.5) {
            return "Пд-Зх";
        } else if (yaw < 112.5) {
            return "Зх";
        } else if (yaw < 157.5) {
            return "Пн-Зх";
        } else if (yaw < 202.5) {
            return "Пн";
        } else if (yaw < 247.5) {
            return "Пн-Сх";
        } else if (yaw < 292.5) {
            return "Сх";
        } else {
            return "Пд-Сх";
        }
    }

    private boolean consumeOneMaterial(Inventory inv, Material mat) {
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item != null && item.getType() == mat) {
                item.setAmount(item.getAmount() - 1);
                return true;
            }
        }
        return false;
    }

    private void consumeIfNotCreative(Player player, ItemStack item) {
        if (player.getGameMode() != GameMode.CREATIVE && item != null) {
            item.setAmount(Math.max(0, item.getAmount() - 1));
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        trackedFallDistances.remove(id);
        pulledCarts.remove(id);
        pipeCooldowns.remove(id);
    }
}
