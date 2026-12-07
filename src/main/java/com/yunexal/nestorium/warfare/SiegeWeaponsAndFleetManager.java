package com.yunexal.nestorium.warfare;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Ladder;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.inventory.*;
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

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Phase 3: Siege Engines, Medieval Arsenals, Quivers, Armor Dents &amp; Cog Fleet Manager (Module 18).
 * <ul>
 *     <li>Siege gear: 3D Trebuchet (Stone Boulder / Blazing Pitch Barrel), Siege Ladder, Grappling Hook, Pavise Shield, Sapper Powder Mine.</li>
 *     <li>Arsenal &amp; Ammo: Mandatory 9-slot Leather Quiver (soft-caps loose arrows at 8), Anti-Cavalry Pike, Zweihander Claymore, Armor Dents &amp; Anvil repair.</li>
 *     <li>Fleet &amp; Boats: Prohibits pocketing broken vanilla boats into hotbar, adds Sailing Royal Cog Ship with 3D sails, 27-slot cargo hold, swivel falconet, and dynamic wind.</li>
 * </ul>
 */
public class SiegeWeaponsAndFleetManager implements Listener {

    public static final String ID_TREBUCHET_KIT = "trebuchet_kit";
    public static final String ID_SIEGE_LADDER = "siege_ladder";
    public static final String ID_GRAPPLING_HOOK = "grappling_hook";
    public static final String ID_PAVISE_SHIELD = "pavise_shield";
    public static final String ID_SAPPER_MINE = "sapper_mine";
    public static final String ID_LEATHER_QUIVER = "leather_quiver";
    public static final String ID_CAVALRY_PIKE = "cavalry_pike";
    public static final String ID_ZWEIHANDER = "zweihander_claymore";
    public static final String ID_ROYAL_COG_SHIP = "royal_cog_ship";

    private static final double TREBUCHET_LAUNCH_SPEED = 1.95;
    private static final double WIND_CHANGE_INTERVAL_MS = 180_000.0;
    private static final int MAX_LOOSE_ARROWS = 8;

    private static final class QuiverHolder implements InventoryHolder {
        final UUID ownerUuid;
        final int itemSlot;
        Inventory inv;

        QuiverHolder(UUID ownerUuid, int itemSlot) {
            this.ownerUuid = ownerUuid;
            this.itemSlot = itemSlot;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private static final class CogHoldHolder implements InventoryHolder {
        final String shipId;
        Inventory inv;

        CogHoldHolder(String shipId) {
            this.shipId = shipId;
        }

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    private enum TrebuchetAmmo {
        NONE("Порожній", NamedTextColor.GRAY),
        STONE_BOULDER("Кам'яна Брила", NamedTextColor.YELLOW),
        PITCH_BARREL("Бочка Смоли", NamedTextColor.RED);

        final String title;
        final NamedTextColor color;

        TrebuchetAmmo(String title, NamedTextColor color) {
            this.title = title;
            this.color = color;
        }
    }

    private static final class ActiveTrebuchet {
        final String id;
        final UUID ownerUuid;
        final Location baseLoc;
        float yawDeg;
        TrebuchetAmmo loaded = TrebuchetAmmo.NONE;
        final List<UUID> partDisplays = new ArrayList<>();
        UUID labelUuid;

        ActiveTrebuchet(String id, UUID ownerUuid, Location baseLoc, float yawDeg) {
            this.id = id;
            this.ownerUuid = ownerUuid;
            this.baseLoc = baseLoc;
            this.yawDeg = yawDeg;
        }
    }

    private static final class FlyingBoulder {
        Location pos;
        final Vector vel;
        final TrebuchetAmmo ammo;
        final UUID displayUuid;
        final UUID shooterUuid;
        int ticks = 0;

        FlyingBoulder(Location pos, Vector vel, TrebuchetAmmo ammo, UUID displayUuid, UUID shooterUuid) {
            this.pos = pos;
            this.vel = vel;
            this.ammo = ammo;
            this.displayUuid = displayUuid;
            this.shooterUuid = shooterUuid;
        }
    }

    private static final class ActivePavise {
        final String id;
        final Location baseLoc;
        double hp = 80.0;
        UUID displayUuid;
        UUID labelUuid;

        ActivePavise(String id, Location baseLoc) {
            this.id = id;
            this.baseLoc = baseLoc;
        }
    }

    private static final class ActiveCogShip {
        final String id;
        final UUID boatUuid;
        final List<UUID> rigDisplays = new ArrayList<>();
        final ItemStack[] holdContents = new ItemStack[27];
        long lastShotAt = 0L;

        ActiveCogShip(String id, UUID boatUuid) {
            this.id = id;
            this.boatUuid = boatUuid;
        }
    }

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final File cogsFile;

    private final Map<String, ActiveTrebuchet> trebuchetsByBlock = new ConcurrentHashMap<>();
    private final List<FlyingBoulder> bouldersInFlight = new ArrayList<>();
    private final Map<String, ActivePavise> pavisesByBlock = new ConcurrentHashMap<>();
    private final Set<String> sapperMineBlocks = ConcurrentHashMap.newKeySet();
    private final Map<String, ActiveCogShip> cogShipsById = new ConcurrentHashMap<>();
    private final Map<UUID, String> cogIdByBoatUuid = new ConcurrentHashMap<>();
    private final Map<UUID, Long> grappleCooldowns = new ConcurrentHashMap<>();
    private final Map<String, Long> msgCooldowns = new ConcurrentHashMap<>();

    private double windAngleRad = 0.0;
    private double windStrength = 1.0;
    private long nextWindShiftAt = 0L;

    private BukkitTask warfareTickTask;
    private BukkitTask projectileTask;

    public SiegeWeaponsAndFleetManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
        this.cogsFile = new File(plugin.getDataFolder(), "cog_holds.yml");
    }

    public void start() {
        registerRecipes();
        loadCogHolds();
        shiftWind();
        this.warfareTickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickWarfareAndFleet, 10L, 10L);
        this.projectileTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickFlyingBoulders, 1L, 1L);
    }

    public void shutdown() {
        if (warfareTickTask != null) warfareTickTask.cancel();
        if (projectileTask != null) projectileTask.cancel();
        for (ActiveTrebuchet t : trebuchetsByBlock.values()) {
            removeTrebuchetEntities(t);
        }
        trebuchetsByBlock.clear();
        for (FlyingBoulder b : bouldersInFlight) {
            Entity e = Bukkit.getEntity(b.displayUuid);
            if (e != null) e.remove();
        }
        bouldersInFlight.clear();
        for (ActivePavise p : pavisesByBlock.values()) {
            removePaviseEntities(p);
        }
        pavisesByBlock.clear();
        for (ActiveCogShip ship : cogShipsById.values()) {
            for (UUID u : ship.rigDisplays) {
                Entity e = Bukkit.getEntity(u);
                if (e != null) e.remove();
            }
        }
        saveCogHolds();
    }

    public List<String> getItemIds() {
        return List.of(
                ID_TREBUCHET_KIT, ID_SIEGE_LADDER, ID_GRAPPLING_HOOK, ID_PAVISE_SHIELD,
                ID_SAPPER_MINE, ID_LEATHER_QUIVER, ID_CAVALRY_PIKE, ID_ZWEIHANDER, ID_ROYAL_COG_SHIP
        );
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) return null;
        int qty = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ID_TREBUCHET_KIT -> buildTaggedItem(Material.DARK_OAK_LOG, 1, ID_TREBUCHET_KIT,
                    "Складений Требушет", NamedTextColor.GOLD,
                    List.of("Важка облогова метально-каменекидна машина.",
                            "• Поставте на землю, зарядіть Каменем чи Смолою (ПКМ).",
                            "• Shift+ПКМ — навести, Вогнем або рукою — залп до 85 м!"));
            case ID_SIEGE_LADDER -> buildTaggedItem(Material.LADDER, qty, ID_SIEGE_LADDER,
                    "Штурмова Драбина (6м)", NamedTextColor.YELLOW,
                    List.of("ПКМ по основі фортечного муру — викидає драбину вгору на 6 блоків."));
            case ID_GRAPPLING_HOOK -> buildTaggedItem(Material.IRON_HOE, 1, ID_GRAPPLING_HOOK,
                    "Абордажний Гак-Кішка", NamedTextColor.AQUA,
                    List.of("Металевий гак на мотузці (дальність 18 м).",
                            "• ПКМ на край муру або щоглу корабля — швидке підтягування!"));
            case ID_PAVISE_SHIELD -> buildTaggedItem(Material.OAK_FENCE, qty, ID_PAVISE_SHIELD,
                    "Станковий Щит-Павеза", NamedTextColor.GOLD,
                    List.of("Переносне укриття 2м заввишки (міцність 80 HP).",
                            "• Встановіть перед стрільцями для захисту від стріл і куль."));
            case ID_SAPPER_MINE -> buildTaggedItem(Material.BARREL, qty, ID_SAPPER_MINE,
                    "Саперна Порохова Міна", NamedTextColor.RED,
                    List.of("Діжка з чорним порохом для підриву замкових воріт.",
                            "• Встановіть під ворота чи мур і підпаліть Кресалом (6с гніт)."));
            case ID_LEATHER_QUIVER -> buildTaggedItem(Material.LEATHER_HORSE_ARMOR, 1, ID_LEATHER_QUIVER,
                    "Шкіряний Колчан (9 слотів)", NamedTextColor.GOLD,
                    List.of("Обов'язкове спорядження лучника та арбалетника.",
                            "• ПКМ у руці — відкрити колчан (автоматично подає стріли при пострілі).",
                            "• Без колчана в кишені можна носити лише 8 розсипних стріл!"));
            case ID_CAVALRY_PIKE -> buildTaggedItem(Material.TRIDENT, 1, ID_CAVALRY_PIKE,
                    "Довга Піка Проти Кінноти", NamedTextColor.AQUA,
                    List.of("Довге ратище для зупинки ворожого кавалерійського наскоку.",
                            "• Затисніть Shift — збиває вершника з коня та наносить 14 HP пробою!"));
            case ID_ZWEIHANDER -> buildTaggedItem(Material.IRON_SWORD, 1, ID_ZWEIHANDER,
                    "Дворучний Цвайгандер", NamedTextColor.DARK_AQUA,
                    List.of("Велетенський дворучний меч (13 HP широким розмахом по 3 цілях).",
                            "• Штраф -45% при щиті в другій руці та -35% у вузьких коридорах."));
            case ID_ROYAL_COG_SHIP -> buildTaggedItem(Material.DARK_OAK_CHEST_BOAT, 1, ID_ROYAL_COG_SHIP,
                    "Королівський Парусник-Ког", NamedTextColor.GOLD,
                    List.of("Бойове та купецьке вітрильне судно з трюмом (27 слотів).",
                            "• Поставте на глибокій воді (від 2м): залежить від курсу вітру.",
                            "• Shift+ПКМ — відкрити трюм; ПКМ із Залізним злитком — вогонь з фальконету!"));
            default -> null;
        };
    }

    private ItemStack buildTaggedItem(Material mat, int amount, String id, String name, NamedTextColor color, List<String> loreLines) {
        ItemStack item = new ItemStack(mat, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(name, color).decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.BOLD, true));
            List<Component> lore = new ArrayList<>();
            for (String line : loreLines) {
                lore.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, id);
            item.setItemMeta(meta);
        }
        return item;
    }

    private void registerRecipes() {
        registerShaped(ID_TREBUCHET_KIT, new String[]{"LCL", "LIL", "W W"},
                Map.of('L', Material.DARK_OAK_LOG, 'C', Material.CHAIN, 'I', Material.IRON_BLOCK, 'W', Material.LEAD));
        registerShaped(ID_SIEGE_LADDER, new String[]{"S S", "LLL", "S S"},
                Map.of('S', Material.STICK, 'L', Material.LADDER));
        registerShaped(ID_GRAPPLING_HOOK, new String[]{" II", " CI", "L  "},
                Map.of('I', Material.IRON_INGOT, 'C', Material.CHAIN, 'L', Material.LEAD));
        registerShaped(ID_PAVISE_SHIELD, new String[]{"PIP", "PSP", " P "},
                Map.of('P', Material.OAK_PLANKS, 'I', Material.IRON_INGOT, 'S', Material.SHIELD));
        registerShaped(ID_SAPPER_MINE, new String[]{"GSG", "GBG", "GTG"},
                Map.of('G', Material.GUNPOWDER, 'S', Material.STRING, 'B', Material.BARREL, 'T', Material.TNT));
        registerShaped(ID_LEATHER_QUIVER, new String[]{"LSL", "LTL", " L "},
                Map.of('L', Material.LEATHER, 'S', Material.STRING, 'T', Material.TRIPWIRE_HOOK));
        registerShaped(ID_CAVALRY_PIKE, new String[]{"  F", " S ", "I  "},
                Map.of('F', Material.FLINT, 'S', Material.STICK, 'I', Material.IRON_INGOT));
        registerShaped(ID_ZWEIHANDER, new String[]{"  I", "II ", "SI "},
                Map.of('I', Material.IRON_INGOT, 'S', Material.STICK));
        registerShaped(ID_ROYAL_COG_SHIP, new String[]{"WCW", "LCL", "BBB"},
                Map.of('W', Material.WHITE_WOOL, 'C', Material.CHAIN, 'L', Material.DARK_OAK_LOG, 'B', Material.DARK_OAK_BOAT));
    }

    private void registerShaped(String id, String[] shape, Map<Character, Material> mats) {
        NamespacedKey key = new NamespacedKey(plugin, id);
        Bukkit.removeRecipe(key);
        ShapedRecipe recipe = new ShapedRecipe(key, createItem(id, 1));
        recipe.shape(shape);
        for (Map.Entry<Character, Material> entry : mats.entrySet()) {
            recipe.setIngredient(entry.getKey(), entry.getValue());
        }
        Bukkit.addRecipe(recipe);
    }

    // =========================================================================
    // 1. TREBUCHET, SIEGE LADDER, GRAPPLING HOOK, PAVISE & SAPPER MINE (A7)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlaceSiegeDevice(BlockPlaceEvent event) {
        ItemStack hand = event.getItemInHand();
        String id = getCustomItemId(hand);
        if (id == null) return;
        Block placed = event.getBlockPlaced();
        Player player = event.getPlayer();

        if (ID_TREBUCHET_KIT.equals(id)) {
            placed.setType(Material.DARK_OAK_LOG, false);
            String bKey = blockKey(placed);
            String tid = UUID.randomUUID().toString().substring(0, 8);
            ActiveTrebuchet treb = new ActiveTrebuchet(tid, player.getUniqueId(),
                    placed.getLocation().add(0.5, 0.0, 0.5), player.getLocation().getYaw());
            spawnTrebuchetModel(treb);
            trebuchetsByBlock.put(bKey, treb);
            player.sendMessage(Component.text("Требушет збудовано! ПКМ каменем або смолою — зарядити, Shift+ПКМ — навести, вогнем/рукою — залп!", NamedTextColor.GOLD));
        } else if (ID_PAVISE_SHIELD.equals(id)) {
            String bKey = blockKey(placed);
            ActivePavise pavise = new ActivePavise(UUID.randomUUID().toString().substring(0, 8), placed.getLocation());
            spawnPaviseModel(pavise, player.getLocation().getYaw());
            pavisesByBlock.put(bKey, pavise);
            player.sendActionBar(Component.text("Щит-Павеза розгорнутий (80 HP).", NamedTextColor.GOLD));
        } else if (ID_SAPPER_MINE.equals(id)) {
            sapperMineBlocks.add(blockKey(placed));
            player.sendActionBar(Component.text("Порохова міна закладена! Підпаліть Кресалом для штурму воріт.", NamedTextColor.RED));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreakSiegeDevice(BlockBreakEvent event) {
        Block block = event.getBlock();
        String bKey = blockKey(block);

        ActiveTrebuchet treb = trebuchetsByBlock.remove(bKey);
        if (treb != null) {
            event.setDropItems(false);
            removeTrebuchetEntities(treb);
            if (event.getPlayer().getGameMode() != GameMode.CREATIVE) {
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), createItem(ID_TREBUCHET_KIT, 1));
            }
            return;
        }

        ActivePavise pavise = pavisesByBlock.remove(bKey);
        if (pavise != null) {
            event.setDropItems(false);
            removePaviseEntities(pavise);
            if (event.getPlayer().getGameMode() != GameMode.CREATIVE) {
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), createItem(ID_PAVISE_SHIELD, 1));
            }
            return;
        }

        if (sapperMineBlocks.remove(bKey)) {
            event.setDropItems(false);
            if (event.getPlayer().getGameMode() != GameMode.CREATIVE) {
                block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), createItem(ID_SAPPER_MINE, 1));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSiegeInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        Action action = event.getAction();
        Block clicked = event.getClickedBlock();
        ItemStack hand = event.getItem();
        String itemId = getCustomItemId(hand);

        // 1. Grappling hook cast
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) && ID_GRAPPLING_HOOK.equals(itemId)) {
            event.setCancelled(true);
            handleGrapplingHook(player);
            return;
        }

        // 2. Open 9-slot Leather Quiver GUI
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK) && ID_LEATHER_QUIVER.equals(itemId)) {
            event.setCancelled(true);
            openQuiverGui(player, player.getInventory().getHeldItemSlot(), hand);
            return;
        }

        // 3. Deploy 6m Siege Ladder on castle wall face
        if (action == Action.RIGHT_CLICK_BLOCK && clicked != null && ID_SIEGE_LADDER.equals(itemId)) {
            BlockFace face = event.getBlockFace();
            if (face.getModY() == 0) {
                event.setCancelled(true);
                deploySiegeLadder(player, clicked, face, hand);
                return;
            }
        }

        // 4. Spawn Sailing Royal Cog Ship on water
        if ((action == Action.RIGHT_CLICK_BLOCK || action == Action.RIGHT_CLICK_AIR) && ID_ROYAL_COG_SHIP.equals(itemId)) {
            event.setCancelled(true);
            deployCogShip(player, hand);
            return;
        }

        // 5. Firing mounted Swivel Falconet while sailing a Cog Ship
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK)
                && player.getVehicle() instanceof Boat boat
                && cogIdByBoatUuid.containsKey(boat.getUniqueId())
                && hand != null && hand.getType() == Material.IRON_INGOT && itemId == null) {
            ActiveCogShip ship = cogShipsById.get(cogIdByBoatUuid.get(boat.getUniqueId()));
            if (ship != null) {
                event.setCancelled(true);
                fireCogFalconet(player, ship, boat);
                return;
            }
        }

        // 6. Auto-feed 1 arrow from Quiver before bow draw starts
        if ((action == Action.RIGHT_CLICK_AIR || action == Action.RIGHT_CLICK_BLOCK)
                && hand != null && (hand.getType() == Material.BOW || hand.getType() == Material.CROSSBOW)) {
            ensureLooseAmmoFromQuiver(player);
        }

        // 7. Block-bound Siege interactions (Trebuchet / Sapper Mine)
        if (action == Action.RIGHT_CLICK_BLOCK && clicked != null) {
            String bKey = blockKey(clicked);
            if (sapperMineBlocks.contains(bKey) && hand != null && hand.getType() == Material.FLINT_AND_STEEL) {
                event.setCancelled(true);
                igniteSapperMine(clicked);
                return;
            }

            ActiveTrebuchet treb = trebuchetsByBlock.get(bKey);
            if (treb != null) {
                event.setCancelled(true);
                handleTrebuchetInteract(player, treb, hand, itemId);
            }
        }
    }

    private void handleTrebuchetInteract(Player player, ActiveTrebuchet treb, ItemStack hand, String itemId) {
        if (player.isSneaking()) {
            treb.yawDeg = (treb.yawDeg + 15f) % 360f;
            updateTrebuchetModel(treb);
            player.getWorld().playSound(treb.baseLoc, Sound.BLOCK_WOODEN_TRAPDOOR_OPEN, 0.9f, 0.65f);
            Vector dir = yawVector(treb.yawDeg);
            for (int d = 2; d <= 12; d += 2) {
                treb.baseLoc.getWorld().spawnParticle(Particle.CRIT, treb.baseLoc.clone().add(dir.clone().multiply(d)).add(0, 1.5, 0), 3, 0.05, 0.05, 0.05, 0.01);
            }
            player.sendActionBar(Component.text("Наведення требушета: " + Math.round(treb.yawDeg) + "°", NamedTextColor.GOLD));
            return;
        }
        if (treb.loaded == TrebuchetAmmo.NONE) {
            if ("pitch_bucket".equals(itemId)) {
                treb.loaded = TrebuchetAmmo.PITCH_BARREL;
                consumeSingleHandItem(player, true);
                updateTrebuchetLabel(treb);
                treb.baseLoc.getWorld().playSound(treb.baseLoc, Sound.BLOCK_BARREL_CLOSE, 1.0f, 0.7f);
                player.sendActionBar(Component.text("Требушет заряджено: Бочка Смоли!", NamedTextColor.RED));
                return;
            }
            if (hand != null && (hand.getType() == Material.COBBLESTONE || hand.getType() == Material.STONE) && itemId == null) {
                treb.loaded = TrebuchetAmmo.STONE_BOULDER;
                consumeSingleHandItem(player, false);
                updateTrebuchetLabel(treb);
                treb.baseLoc.getWorld().playSound(treb.baseLoc, Sound.BLOCK_STONE_PLACE, 1.0f, 0.6f);
                player.sendActionBar(Component.text("Требушет заряджено: Кам'яна Брила!", NamedTextColor.YELLOW));
                return;
            }
            player.sendActionBar(Component.text("Потрібно зарядити: Кругляк/Камінь або Відро Смоли (ПКМ).", NamedTextColor.GRAY));
            return;
        }
        fireTrebuchet(player, treb);
    }

    private void fireTrebuchet(Player player, ActiveTrebuchet treb) {
        TrebuchetAmmo ammo = treb.loaded;
        treb.loaded = TrebuchetAmmo.NONE;
        updateTrebuchetLabel(treb);

        World world = treb.baseLoc.getWorld();
        if (world == null) return;
        world.playSound(treb.baseLoc, Sound.ENTITY_IRON_GOLEM_ATTACK, 1.4f, 0.5f);
        world.playSound(treb.baseLoc, Sound.ENTITY_ENDER_DRAGON_FLAP, 1.1f, 0.6f);

        Vector forward = yawVector(treb.yawDeg).normalize();
        Vector velocity = forward.clone().multiply(TREBUCHET_LAUNCH_SPEED).setY(0.95);
        Location spawnLoc = treb.baseLoc.clone().add(0, 4.2, 0).add(forward.clone().multiply(1.4));

        BlockDisplay boulderDisp = world.spawn(spawnLoc, BlockDisplay.class, bd -> {
            bd.setBlock((ammo == TrebuchetAmmo.PITCH_BARREL ? Material.COAL_BLOCK : Material.COBBLESTONE).createBlockData());
            bd.setTransformation(new Transformation(new Vector3f(-0.45f, -0.45f, -0.45f), new AxisAngle4f(), new Vector3f(0.9f, 0.9f, 0.9f), new AxisAngle4f()));
        });
        bouldersInFlight.add(new FlyingBoulder(spawnLoc, velocity, ammo, boulderDisp.getUniqueId(), player.getUniqueId()));
    }

    private void tickFlyingBoulders() {
        Iterator<FlyingBoulder> it = bouldersInFlight.iterator();
        while (it.hasNext()) {
            FlyingBoulder b = it.next();
            b.ticks++;
            Entity disp = Bukkit.getEntity(b.displayUuid);
            World world = b.pos.getWorld();
            if (world == null || disp == null || b.ticks > 160) {
                if (disp != null) disp.remove();
                it.remove();
                continue;
            }
            b.vel.add(new Vector(0.0, -0.055, 0.0));
            Location next = b.pos.clone().add(b.vel);
            disp.teleport(next);
            world.spawnParticle(b.ammo == TrebuchetAmmo.PITCH_BARREL ? Particle.FLAME : Particle.CAMPFIRE_COSY_SMOKE,
                    next, 4, 0.15, 0.15, 0.15, 0.01);

            Block hit = next.getBlock();
            if (hit.getType().isSolid() || next.getY() <= world.getMinHeight() + 1) {
                float power = b.ammo == TrebuchetAmmo.PITCH_BARREL ? 2.6f : 3.6f;
                Player shooter = Bukkit.getPlayer(b.shooterUuid);
                world.createExplosion(next, power, b.ammo == TrebuchetAmmo.PITCH_BARREL, true, shooter);
                world.spawnParticle(Particle.EXPLOSION_EMITTER, next, 1);
                if (b.ammo == TrebuchetAmmo.PITCH_BARREL) {
                    ignitePitchZone(next, 2);
                }
                disp.remove();
                it.remove();
            } else {
                b.pos = next;
            }
        }
    }

    private void handleGrapplingHook(Player player) {
        long now = System.currentTimeMillis();
        long readyAt = grappleCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < readyAt) {
            player.sendActionBar(Component.text("Гак перезаряджається (" + Math.ceil((readyAt - now) / 1000.0) + " с).", NamedTextColor.GRAY));
            return;
        }
        RayTraceResult trace = player.rayTraceBlocks(18.5, FluidCollisionMode.NEVER);
        if (trace == null || trace.getHitBlock() == null || !trace.getHitBlock().getType().isSolid()) {
            player.sendActionBar(Component.text("Наведіть гак на кам'яну стіну або парапет (до 18 м)!", NamedTextColor.RED));
            return;
        }
        grappleCooldowns.put(player.getUniqueId(), now + 10_000L);
        Vector hitPos = trace.getHitPosition();
        Location from = player.getEyeLocation();
        Vector pull = hitPos.clone().subtract(from.toVector());
        double dist = pull.length();
        Vector step = pull.clone().normalize();
        for (double d = 0.5; d < dist; d += 0.6) {
            player.getWorld().spawnParticle(Particle.CRIT, from.clone().add(step.clone().multiply(d)), 1, 0, 0, 0, 0);
        }
        Vector boost = step.multiply(Math.min(1.55, 0.8 + dist * 0.05)).setY(Math.max(0.55, step.getY() + 0.45));
        player.setVelocity(boost);
        player.getWorld().playSound(player.getLocation(), Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 1.2f, 0.7f);
    }

    private void deploySiegeLadder(Player player, Block wallBlock, BlockFace face, ItemStack hand) {
        Block start = wallBlock.getRelative(face);
        int placedCount = 0;
        for (int dy = 0; dy < 6; dy++) {
            Block target = start.getRelative(0, dy, 0);
            Block back = wallBlock.getRelative(0, dy, 0);
            if (!target.getType().isAir() || !back.getType().isSolid()) break;
            target.setType(Material.LADDER, false);
            if (target.getBlockData() instanceof Ladder ladder) {
                ladder.setFacing(face);
                target.setBlockData(ladder, false);
            }
            placedCount++;
        }
        if (placedCount == 0) {
            player.sendActionBar(Component.text("Неможливо приставити драбину тут!", NamedTextColor.RED));
            return;
        }
        consumeSingleHandItem(player, false);
        wallBlock.getWorld().playSound(start.getLocation(), Sound.BLOCK_LADDER_PLACE, 1.1f, 0.9f);
        player.sendActionBar(Component.text("Штурмову драбину викинуто вгору на " + placedCount + " блоків!", NamedTextColor.YELLOW));
    }

    private void igniteSapperMine(Block block) {
        String bKey = blockKey(block);
        sapperMineBlocks.remove(bKey);
        World world = block.getWorld();
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        world.playSound(center, Sound.ENTITY_TNT_PRIMED, 1.3f, 0.85f);

        new org.bukkit.scheduler.BukkitRunnable() {
            int ticks = 0;
            @Override
            public void run() {
                ticks += 10;
                if (block.getType() != Material.BARREL) {
                    cancel();
                    return;
                }
                world.spawnParticle(Particle.FLAME, center.clone().add(0, 0.6, 0), 6, 0.15, 0.1, 0.15, 0.02);
                world.spawnParticle(Particle.LARGE_SMOKE, center.clone().add(0, 0.7, 0), 4, 0.1, 0.1, 0.1, 0.01);
                if (ticks >= 120) {
                    block.setType(Material.AIR, false);
                    world.createExplosion(center, 4.6f, true, true);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 10L, 10L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileHitPavise(ProjectileHitEvent event) {
        Projectile proj = event.getEntity();
        Location loc = proj.getLocation();
        World w = loc.getWorld();
        if (w == null) return;
        for (ActivePavise pavise : new ArrayList<>(pavisesByBlock.values())) {
            if (!Objects.equals(pavise.baseLoc.getWorld(), w)) continue;
            if (pavise.baseLoc.clone().add(0.5, 1.0, 0.5).distanceSquared(loc) <= 2.3) {
                event.setCancelled(true);
                proj.remove();
                pavise.hp -= 12.0;
                w.playSound(loc, Sound.ITEM_SHIELD_BLOCK, 1.1f, 0.9f);
                if (pavise.hp <= 0.0) {
                    pavisesByBlock.remove(blockKey(pavise.baseLoc.getBlock()));
                    pavise.baseLoc.getBlock().setType(Material.AIR, false);
                    removePaviseEntities(pavise);
                    w.playSound(loc, Sound.ITEM_SHIELD_BREAK, 1.2f, 0.8f);
                } else {
                    updatePaviseLabel(pavise);
                }
                return;
            }
        }
    }

    // =========================================================================
    // 2. QUIVER, CAVALRY PIKE, ZWEIHANDER & ARMOR DENTS (A8)
    // =========================================================================

    private void openQuiverGui(Player player, int slot, ItemStack quiverItem) {
        QuiverHolder holder = new QuiverHolder(player.getUniqueId(), slot);
        Inventory inv = Bukkit.createInventory(holder, 9, Component.text("Шкіряний Колчан (Стріли/Болти)", NamedTextColor.GOLD));
        holder.inv = inv;
        ItemStack[] contents = deserializeItems(quiverItem.getItemMeta().getPersistentDataContainer()
                .get(keys.quiverContents, PersistentDataType.STRING), 9);
        inv.setContents(contents);
        player.openInventory(inv);
        player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.9f, 1.1f);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onQuiverClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder() instanceof QuiverHolder) {
            ItemStack clicked = event.getCurrentItem();
            if (clicked != null && !clicked.getType().isAir() && !isQuiverAmmo(clicked)) {
                if (event.getRawSlot() >= top.getSize()) {
                    event.setCancelled(true);
                    if (event.getWhoClicked() instanceof Player p) {
                        p.sendActionBar(Component.text("У колчан можна класти лише стріли та арбалетні болти!", NamedTextColor.RED));
                    }
                }
            }
            if (event.getCursor() != null && !event.getCursor().getType().isAir()
                    && event.getRawSlot() < top.getSize() && !isQuiverAmmo(event.getCursor())) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onCustomInventoryClose(InventoryCloseEvent event) {
        InventoryHolder h = event.getInventory().getHolder();
        if (h instanceof QuiverHolder qh && event.getPlayer() instanceof Player player) {
            ItemStack[] raw = event.getInventory().getContents();
            for (int i = 0; i < raw.length; i++) {
                if (raw[i] != null && !isQuiverAmmo(raw[i])) {
                    player.getWorld().dropItemNaturally(player.getLocation(), raw[i]);
                    raw[i] = null;
                }
            }
            ItemStack quiver = player.getInventory().getItem(qh.itemSlot);
            if (quiver != null && ID_LEATHER_QUIVER.equals(getCustomItemId(quiver))) {
                ItemMeta meta = quiver.getItemMeta();
                meta.getPersistentDataContainer().set(keys.quiverContents, PersistentDataType.STRING, serializeItems(raw));
                quiver.setItemMeta(meta);
                player.getInventory().setItem(qh.itemSlot, quiver);
                player.playSound(player.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.8f, 0.9f);
            }
        } else if (h instanceof CogHoldHolder ch) {
            ActiveCogShip ship = cogShipsById.get(ch.shipId);
            if (ship != null) {
                ItemStack[] items = event.getInventory().getContents();
                System.arraycopy(items, 0, ship.holdContents, 0, Math.min(27, items.length));
                saveCogHolds();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickupLooseArrowCap(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        ItemStack stack = event.getItem().getItemStack();
        if (!isQuiverAmmo(stack) || hasQuiverInInventory(player)) return;
        int looseCount = countLooseArrows(player);
        if (looseCount >= MAX_LOOSE_ARROWS) {
            event.setCancelled(true);
            if (acquireCooldown(player.getUniqueId(), "need_quiver", 2500L)) {
                player.sendActionBar(Component.text("Без Шкіряного Колчана не можна нести понад 8 стріл/болтів!", NamedTextColor.RED));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBowShootQuiver(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player) || player.getGameMode() == GameMode.CREATIVE) return;
        if (consumeArrowFromQuiver(player, event.getConsumable())) {
            event.setConsumeItem(false);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPikeThrow(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof Trident trident && trident.getShooter() instanceof Player p) {
            if (ID_CAVALRY_PIKE.equals(getCustomItemId(trident.getItemStack()))) {
                event.setCancelled(true);
                p.sendActionBar(Component.text("Піка занадто довга для метання — затисніть Shift проти кінноти!", NamedTextColor.YELLOW));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWeaponAndArmorCombat(EntityDamageByEntityEvent event) {
        // 1. Cavalry Pike & Zweihander attacker rules
        if (event.getDamager() instanceof Player attacker) {
            ItemStack weapon = attacker.getInventory().getItemInMainHand();
            String id = getCustomItemId(weapon);
            if (ID_CAVALRY_PIKE.equals(id) && event.getEntity() instanceof LivingEntity victim) {
                if (victim.isInsideVehicle() || victim instanceof Horse || victim instanceof Mule || victim instanceof Donkey) {
                    event.setDamage(Math.max(event.getDamage(), 14.0));
                    victim.getWorld().playSound(victim.getLocation(), Sound.ITEM_TRIDENT_HIT, 1.2f, 0.8f);
                    if (victim instanceof Player rider && rider.getVehicle() != null) {
                        Entity mount = rider.getVehicle();
                        mount.eject();
                        if (mount instanceof LivingEntity livingMount) {
                            livingMount.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 3, true, false, true));
                        }
                        rider.sendMessage(Component.text("Вас вибито із сідла антикавалерійською пікою!", NamedTextColor.RED));
                    }
                }
            } else if (ID_ZWEIHANDER.equals(id) && event.getEntity() instanceof LivingEntity primary) {
                double dmg = 13.0;
                ItemStack off = attacker.getInventory().getItemInOffHand();
                if (!off.getType().isAir()) {
                    dmg *= 0.55;
                    if (acquireCooldown(attacker.getUniqueId(), "zwei_offhand", 2000L)) {
                        attacker.sendActionBar(Component.text("Цвайгандер вимагає обох рук — щит/предмет ріже шкоду на 45%!", NamedTextColor.RED));
                    }
                }
                if (isCrampedCorridor(attacker.getLocation())) {
                    dmg *= 0.65;
                    if (acquireCooldown(attacker.getUniqueId(), "zwei_corridor", 2000L)) {
                        attacker.sendActionBar(Component.text("Тісний коридор заважає розмаху Цвайгандера (-35%)!", NamedTextColor.YELLOW));
                    }
                }
                event.setDamage(dmg);
                Vector look = attacker.getLocation().getDirection().setY(0).normalize();
                int hitOthers = 0;
                for (Entity nearby : attacker.getNearbyEntities(3.6, 2.2, 3.6)) {
                    if (!(nearby instanceof LivingEntity other) || nearby.equals(attacker) || nearby.equals(primary)) continue;
                    Vector toOther = other.getLocation().toVector().subtract(attacker.getLocation().toVector()).setY(0);
                    if (toOther.lengthSquared() > 0.01 && look.dot(toOther.normalize()) >= 0.35) {
                        other.damage(dmg * 0.75, attacker);
                        hitOthers++;
                        if (hitOthers >= 2) break;
                    }
                }
            }
        }

        // 2. Armor Dents & Bleed-through damage (defender wearing dented armor)
        if (event.getEntity() instanceof Player victim && event.getDamage() > 3.0) {
            int maxDent = 0;
            for (ItemStack armor : victim.getInventory().getArmorContents()) {
                maxDent = Math.max(maxDent, getArmorDent(armor));
            }
            if (maxDent >= 50) {
                double extraPct = (maxDent >= 80) ? 0.38 : 0.22;
                event.setDamage(event.getDamage() * (1.0 + extraPct));
            }

            boolean heavyBlunt = event.getDamage() >= 7.0
                    || event.getCause() == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                    || event.getCause() == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION;
            if (heavyBlunt) {
                ItemStack[] armor = victim.getInventory().getArmorContents();
                List<Integer> wornSlots = new ArrayList<>();
                for (int i = 0; i < armor.length; i++) {
                    if (armor[i] != null && !armor[i].getType().isAir()) wornSlots.add(i);
                }
                if (!wornSlots.isEmpty()) {
                    int idx = wornSlots.get(ThreadLocalRandom.current().nextInt(wornSlots.size()));
                    addArmorDent(armor[idx], ThreadLocalRandom.current().nextInt(12, 24));
                    victim.getInventory().setArmorContents(armor);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onAnvilRepairDent(PrepareAnvilEvent event) {
        AnvilInventory inv = event.getInventory();
        ItemStack first = inv.getFirstItem();
        ItemStack second = inv.getSecondItem();
        if (first != null && getArmorDent(first) > 0 && second != null && second.getType() == Material.IRON_INGOT) {
            ItemStack repaired = first.clone();
            clearArmorDent(repaired);
            event.setResult(repaired);
        }
    }

    // =========================================================================
    // 3. NO POCKET BOATS, WIND & SAILING COG SHIPS (A10)
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBoatDestroy(VehicleDestroyEvent event) {
        if (!(event.getVehicle() instanceof Boat boat)) return;
        String cogId = cogIdByBoatUuid.remove(boat.getUniqueId());
        if (cogId != null) {
            ActiveCogShip ship = cogShipsById.remove(cogId);
            if (ship != null) {
                for (UUID u : ship.rigDisplays) {
                    Entity e = Bukkit.getEntity(u);
                    if (e != null) e.remove();
                }
                Location dropLoc = boat.getLocation();
                for (ItemStack item : ship.holdContents) {
                    if (item != null && !item.getType().isAir()) {
                        boat.getWorld().dropItemNaturally(dropLoc, item);
                    }
                }
                if (!(event.getAttacker() instanceof Player p && p.getGameMode() == GameMode.CREATIVE)) {
                    boat.getWorld().dropItemNaturally(dropLoc, createItem(ID_ROYAL_COG_SHIP, 1));
                }
                saveCogHolds();
            }
            boat.remove();
            event.setCancelled(true);
            return;
        }

        // Plain vanilla boat broken by survival player -> turns into planks instead of pocket boat item!
        if (event.getAttacker() instanceof Player p && p.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        event.setCancelled(true);
        Location loc = boat.getLocation();
        boat.remove();
        loc.getWorld().dropItemNaturally(loc, new ItemStack(Material.OAK_PLANKS, 2));
        loc.getWorld().dropItemNaturally(loc, new ItemStack(Material.STICK, 2));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractWithCogShip(PlayerInteractEntityEvent event) {
        if (!(event.getRightClicked() instanceof Boat boat)) return;
        String cogId = cogIdByBoatUuid.get(boat.getUniqueId());
        if (cogId == null) {
            // Allow repairing plain wooden boats using planks
            Player p = event.getPlayer();
            ItemStack hand = p.getInventory().getItemInMainHand();
            if (Tag.PLANKS.isTagged(hand.getType()) && p.isSneaking()) {
                event.setCancelled(true);
                consumeSingleHandItem(p, false);
                p.playSound(boat.getLocation(), Sound.BLOCK_WOOD_PLACE, 1.0f, 1.0f);
                p.sendActionBar(Component.text("Обшивку човна підлатано дошками.", NamedTextColor.GREEN));
            }
            return;
        }
        Player player = event.getPlayer();
        if (player.isSneaking()) {
            event.setCancelled(true);
            ActiveCogShip ship = cogShipsById.get(cogId);
            if (ship == null) return;
            CogHoldHolder holder = new CogHoldHolder(cogId);
            Inventory inv = Bukkit.createInventory(holder, 27, Component.text("Трюм Парусника-Кога", NamedTextColor.GOLD));
            holder.inv = inv;
            inv.setContents(ship.holdContents);
            player.openInventory(inv);
            player.playSound(boat.getLocation(), Sound.BLOCK_CHEST_OPEN, 1.0f, 0.9f);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCogMoveWithWind(VehicleMoveEvent event) {
        if (!(event.getVehicle() instanceof Boat boat)) return;
        String cogId = cogIdByBoatUuid.get(boat.getUniqueId());
        if (cogId == null) return;
        ActiveCogShip ship = cogShipsById.get(cogId);
        if (ship == null) return;

        syncCogRigDisplays(ship, boat);

        if (boat.getPassengers().isEmpty()) return;
        Vector vel = boat.getVelocity();
        double speed = Math.hypot(vel.getX(), vel.getZ());
        if (speed < 0.03) return;

        Vector wind = new Vector(Math.cos(windAngleRad), 0, Math.sin(windAngleRad));
        Vector moveDir = new Vector(vel.getX(), 0, vel.getZ()).normalize();
        double dot = moveDir.dot(wind); // -1 upwind, +1 downwind
        double multiplier = 1.0 + (dot * 0.35 * windStrength);
        vel.setX(vel.getX() * Math.max(0.75, Math.min(1.42, multiplier)));
        vel.setZ(vel.getZ() * Math.max(0.75, Math.min(1.42, multiplier)));
        boat.setVelocity(vel);
    }

    private void deployCogShip(Player player, ItemStack hand) {
        RayTraceResult waterRay = player.rayTraceBlocks(6.0, FluidCollisionMode.ALWAYS);
        if (waterRay == null || waterRay.getHitBlock() == null || waterRay.getHitBlock().getType() != Material.WATER) {
            player.sendActionBar(Component.text("Корабель-Ког можна спускати лише на глибоку воду!", NamedTextColor.RED));
            return;
        }
        Block surface = waterRay.getHitBlock();
        if (surface.getRelative(BlockFace.DOWN).getType() != Material.WATER) {
            player.sendActionBar(Component.text("Тут надто мілко! Потрібна глибина щонайменше 2 блоки води.", NamedTextColor.RED));
            return;
        }
        Location spawnLoc = surface.getLocation().add(0.5, 0.55, 0.5);
        spawnLoc.setYaw(player.getLocation().getYaw());
        Entity spawned = player.getWorld().spawnEntity(spawnLoc, EntityType.DARK_OAK_BOAT);
        if (!(spawned instanceof Boat boat)) return;

        String shipId = UUID.randomUUID().toString().substring(0, 8);
        boat.customName(Component.text("Парусник-Ког [" + player.getName() + "]", NamedTextColor.GOLD, TextDecoration.BOLD));
        boat.setCustomNameVisible(true);
        boat.setMaxSpeed(0.45);
        boat.getPersistentDataContainer().set(keys.structureId, PersistentDataType.STRING, shipId);

        ActiveCogShip ship = new ActiveCogShip(shipId, boat.getUniqueId());
        spawnCogRigDisplays(ship, boat);
        cogShipsById.put(shipId, ship);
        cogIdByBoatUuid.put(boat.getUniqueId(), shipId);
        consumeSingleHandItem(player, false);
        player.getWorld().playSound(spawnLoc, Sound.ENTITY_BOAT_PADDLE_WATER, 1.2f, 0.8f);
        player.sendMessage(Component.text("Королівський Парусник-Ког спущено на воду! Shift+ПКМ — трюм, вітер підганяє вітрило.", NamedTextColor.GOLD));
    }

    private void fireCogFalconet(Player gunner, ActiveCogShip ship, Boat boat) {
        long now = System.currentTimeMillis();
        if (now - ship.lastShotAt < 3500L) {
            gunner.sendActionBar(Component.text("Фальконет перезаряджається...", NamedTextColor.GRAY));
            return;
        }
        ship.lastShotAt = now;
        consumeSingleHandItem(gunner, false);
        Location muzzle = gunner.getEyeLocation().add(gunner.getLocation().getDirection().multiply(1.2));
        Vector dir = gunner.getLocation().getDirection().normalize().multiply(2.1);
        Snowball shot = boat.getWorld().spawn(muzzle, Snowball.class, s -> {
            s.setShooter(gunner);
            s.setVelocity(dir);
            s.setCustomNameVisible(false);
        });
        shot.getPersistentDataContainer().set(keys.projectileType, PersistentDataType.STRING, "falconet_shot");
        boat.getWorld().playSound(muzzle, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 1.4f);
        boat.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, muzzle, 12, 0.2, 0.2, 0.2, 0.03);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFalconetImpact(ProjectileHitEvent event) {
        if (event.getEntity() instanceof Snowball ball
                && "falconet_shot".equals(ball.getPersistentDataContainer().get(keys.projectileType, PersistentDataType.STRING))) {
            Location hit = ball.getLocation();
            hit.getWorld().spawnParticle(Particle.EXPLOSION, hit, 1);
            hit.getWorld().playSound(hit, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 1.2f);
            if (event.getHitEntity() instanceof LivingEntity target) {
                target.damage(11.0, ball.getShooter() instanceof Entity e ? e : ball);
            }
        }
    }

    // =========================================================================
    // 4. PERIODIC WARFARE & ANTI-CAVALRY BRACE TICK
    // =========================================================================

    private void tickWarfareAndFleet() {
        long now = System.currentTimeMillis();
        if (now >= nextWindShiftAt) {
            shiftWind();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            // Anti-cavalry Pike passive brace check when sneaking
            if (player.isSneaking() && ID_CAVALRY_PIKE.equals(getCustomItemId(player.getInventory().getItemInMainHand()))) {
                Vector look = player.getLocation().getDirection().setY(0).normalize();
                for (Entity near : player.getNearbyEntities(3.8, 2.0, 3.8)) {
                    if (!(near instanceof LivingEntity target) || target.equals(player)) continue;
                    boolean cavalry = target instanceof Horse || target instanceof Mule || target instanceof Donkey
                            || (target instanceof Player p && p.isInsideVehicle());
                    if (!cavalry) continue;
                    Vector toTarget = target.getLocation().toVector().subtract(player.getLocation().toVector()).setY(0);
                    if (toTarget.lengthSquared() > 0.01 && look.dot(toTarget.normalize()) >= 0.45) {
                        if (acquireCooldown(player.getUniqueId(), "pike_brace_" + target.getUniqueId(), 1800L)) {
                            target.damage(12.0, player);
                            if (target.isInsideVehicle() && target.getVehicle() != null) {
                                target.getVehicle().eject();
                            } else if (!target.getPassengers().isEmpty()) {
                                target.eject();
                            }
                            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 3, true, false, true));
                            player.getWorld().playSound(player.getLocation(), Sound.ITEM_TRIDENT_HIT, 1.1f, 0.7f);
                        }
                    }
                }
            }

            // Show Wind Direction indicator while steering Cog Ship
            if (player.getVehicle() instanceof Boat boat && cogIdByBoatUuid.containsKey(boat.getUniqueId())) {
                if (acquireCooldown(player.getUniqueId(), "cog_wind_hud", 2500L)) {
                    player.sendActionBar(Component.text("Вітрило Кога | Курс вітру: " + formatWindCardinal()
                            + " | Shift+ПКМ — Трюм", NamedTextColor.AQUA));
                }
            }
        }
    }

    private void shiftWind() {
        nextWindShiftAt = System.currentTimeMillis() + (long) WIND_CHANGE_INTERVAL_MS;
        windAngleRad = ThreadLocalRandom.current().nextDouble(0.0, Math.PI * 2.0);
        windStrength = ThreadLocalRandom.current().nextDouble(0.75, 1.25);
    }

    private String formatWindCardinal() {
        double deg = (Math.toDegrees(windAngleRad) + 360.0) % 360.0;
        String[] dirs = {"Схід", "Пд-Схід", "Південь", "Пд-Захід", "Захід", "Пн-Захід", "Північ", "Пн-Схід"};
        return dirs[(int) Math.round(deg / 45.0) % 8];
    }

    // =========================================================================
    // 5. VISUAL MODELS & SERIALIZATION HELPERS
    // =========================================================================

    private void spawnTrebuchetModel(ActiveTrebuchet treb) {
        World w = treb.baseLoc.getWorld();
        if (w == null) return;
        float rad = (float) Math.toRadians(-treb.yawDeg);

        BlockDisplay frame = w.spawn(treb.baseLoc, BlockDisplay.class, bd -> {
            bd.setBlock(Material.DARK_OAK_PLANKS.createBlockData());
            bd.setTransformation(new Transformation(new Vector3f(-1.0f, 0.0f, -0.3f),
                    new AxisAngle4f(rad, 0, 1, 0), new Vector3f(2.0f, 1.8f, 0.6f), new AxisAngle4f()));
        });
        BlockDisplay arm = w.spawn(treb.baseLoc, BlockDisplay.class, bd -> {
            bd.setBlock(Material.SPRUCE_FENCE.createBlockData());
            bd.setTransformation(new Transformation(new Vector3f(-0.15f, 1.2f, -1.6f),
                    new AxisAngle4f(rad, 0, 1, 0), new Vector3f(0.3f, 0.3f, 3.6f), new AxisAngle4f()));
        });
        treb.partDisplays.add(frame.getUniqueId());
        treb.partDisplays.add(arm.getUniqueId());

        TextDisplay label = w.spawn(treb.baseLoc.clone().add(0, 3.1, 0), TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.setShadowed(true);
            td.setViewRange(0.4f);
        });
        treb.labelUuid = label.getUniqueId();
        updateTrebuchetLabel(treb);
    }

    private void updateTrebuchetModel(ActiveTrebuchet treb) {
        removeTrebuchetEntities(treb);
        spawnTrebuchetModel(treb);
    }

    private void updateTrebuchetLabel(ActiveTrebuchet treb) {
        if (treb.labelUuid != null && Bukkit.getEntity(treb.labelUuid) instanceof TextDisplay td && td.isValid()) {
            td.text(Component.text("Требушет [" + Math.round(treb.yawDeg) + "°]\n", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text(treb.loaded.title, treb.loaded.color).decoration(TextDecoration.BOLD, false)));
        }
    }

    private void removeTrebuchetEntities(ActiveTrebuchet treb) {
        for (UUID u : treb.partDisplays) {
            Entity e = Bukkit.getEntity(u);
            if (e != null) e.remove();
        }
        treb.partDisplays.clear();
        if (treb.labelUuid != null) {
            Entity e = Bukkit.getEntity(treb.labelUuid);
            if (e != null) e.remove();
            treb.labelUuid = null;
        }
    }

    private void spawnPaviseModel(ActivePavise pavise, float yaw) {
        World w = pavise.baseLoc.getWorld();
        if (w == null) return;
        float rad = (float) Math.toRadians(-yaw);
        BlockDisplay shield = w.spawn(pavise.baseLoc.clone().add(0.5, 0.0, 0.5), BlockDisplay.class, bd -> {
            bd.setBlock(Material.DARK_OAK_PLANKS.createBlockData());
            bd.setTransformation(new Transformation(new Vector3f(-0.6f, 0.0f, -0.1f),
                    new AxisAngle4f(rad, 0, 1, 0), new Vector3f(1.2f, 1.9f, 0.2f), new AxisAngle4f()));
        });
        pavise.displayUuid = shield.getUniqueId();
        TextDisplay label = w.spawn(pavise.baseLoc.clone().add(0.5, 2.2, 0.5), TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.setViewRange(0.25f);
        });
        pavise.labelUuid = label.getUniqueId();
        updatePaviseLabel(pavise);
    }

    private void updatePaviseLabel(ActivePavise pavise) {
        if (pavise.labelUuid != null && Bukkit.getEntity(pavise.labelUuid) instanceof TextDisplay td && td.isValid()) {
            td.text(Component.text("Павеза (" + (int) Math.ceil(pavise.hp) + " HP)", NamedTextColor.GOLD));
        }
    }

    private void removePaviseEntities(ActivePavise pavise) {
        if (pavise.displayUuid != null) {
            Entity e = Bukkit.getEntity(pavise.displayUuid);
            if (e != null) e.remove();
        }
        if (pavise.labelUuid != null) {
            Entity e = Bukkit.getEntity(pavise.labelUuid);
            if (e != null) e.remove();
        }
    }

    private void spawnCogRigDisplays(ActiveCogShip ship, Boat boat) {
        World w = boat.getWorld();
        Location loc = boat.getLocation();
        BlockDisplay mast = w.spawn(loc, BlockDisplay.class, bd -> {
            bd.setBlock(Material.OAK_FENCE.createBlockData());
            bd.setTransformation(new Transformation(new Vector3f(-0.15f, 0.3f, -0.15f),
                    new AxisAngle4f(), new Vector3f(0.3f, 4.2f, 0.3f), new AxisAngle4f()));
        });
        BlockDisplay sail = w.spawn(loc, BlockDisplay.class, bd -> {
            bd.setBlock(Material.WHITE_WOOL.createBlockData());
            bd.setTransformation(new Transformation(new Vector3f(-1.2f, 1.4f, 0.2f),
                    new AxisAngle4f(), new Vector3f(2.4f, 2.5f, 0.15f), new AxisAngle4f()));
        });
        ship.rigDisplays.add(mast.getUniqueId());
        ship.rigDisplays.add(sail.getUniqueId());
    }

    private void syncCogRigDisplays(ActiveCogShip ship, Boat boat) {
        Location loc = boat.getLocation();
        float yaw = loc.getYaw();
        for (UUID u : ship.rigDisplays) {
            Entity e = Bukkit.getEntity(u);
            if (e != null && e.isValid()) {
                Location target = loc.clone();
                target.setYaw(yaw);
                e.teleport(target);
            }
        }
    }

    private void ignitePitchZone(Location center, int radius) {
        World w = center.getWorld();
        if (w == null) return;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                Block ground = w.getHighestBlockAt(center.getBlockX() + dx, center.getBlockZ() + dz);
                Block above = ground.getRelative(BlockFace.UP);
                if (above.getType().isAir() && ground.getType().isSolid()) {
                    above.setType(Material.FIRE, false);
                }
            }
        }
    }

    private boolean isCrampedCorridor(Location loc) {
        Block eye = loc.getBlock().getRelative(BlockFace.UP);
        boolean tightX = eye.getRelative(BlockFace.EAST).getType().isSolid() && eye.getRelative(BlockFace.WEST).getType().isSolid();
        boolean tightZ = eye.getRelative(BlockFace.NORTH).getType().isSolid() && eye.getRelative(BlockFace.SOUTH).getType().isSolid();
        boolean lowCeiling = eye.getRelative(BlockFace.UP).getType().isSolid();
        return tightX || tightZ || lowCeiling;
    }

    private int getArmorDent(ItemStack armor) {
        if (armor == null || armor.getType().isAir() || !armor.hasItemMeta()) return 0;
        return armor.getItemMeta().getPersistentDataContainer().getOrDefault(keys.armorDent, PersistentDataType.INTEGER, 0);
    }

    private void addArmorDent(ItemStack armor, int delta) {
        if (armor == null || armor.getType().isAir()) return;
        ItemMeta meta = armor.getItemMeta();
        if (meta == null) return;
        int next = Math.min(100, meta.getPersistentDataContainer().getOrDefault(keys.armorDent, PersistentDataType.INTEGER, 0) + delta);
        meta.getPersistentDataContainer().set(keys.armorDent, PersistentDataType.INTEGER, next);
        List<Component> lore = meta.hasLore() && meta.lore() != null ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        lore.removeIf(c -> net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(c).contains("Вм'ятини латів:"));
        lore.add(Component.text("Вм'ятини латів: " + next + "% (ремонт злитком на ковадлі)", next >= 50 ? NamedTextColor.RED : NamedTextColor.YELLOW)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(lore);
        armor.setItemMeta(meta);
    }

    private void clearArmorDent(ItemStack armor) {
        if (armor == null || !armor.hasItemMeta()) return;
        ItemMeta meta = armor.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().remove(keys.armorDent);
        if (meta.hasLore() && meta.lore() != null) {
            List<Component> lore = new ArrayList<>(meta.lore());
            lore.removeIf(c -> net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(c).contains("Вм'ятини латів:"));
            meta.lore(lore);
        }
        armor.setItemMeta(meta);
    }

    private boolean isQuiverAmmo(ItemStack item) {
        if (item == null || item.getType().isAir()) return false;
        Material t = item.getType();
        return t == Material.ARROW || t == Material.SPECTRAL_ARROW;
    }

    private boolean hasQuiverInInventory(Player player) {
        for (ItemStack item : player.getInventory().getContents()) {
            if (ID_LEATHER_QUIVER.equals(getCustomItemId(item))) return true;
        }
        return false;
    }

    private int countLooseArrows(Player player) {
        int count = 0;
        for (ItemStack item : player.getInventory().getContents()) {
            if (isQuiverAmmo(item)) count += item.getAmount();
        }
        return count;
    }

    private void ensureLooseAmmoFromQuiver(Player player) {
        if (countLooseArrows(player) > 0) return;
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (!ID_LEATHER_QUIVER.equals(getCustomItemId(item))) continue;
            ItemStack[] q = deserializeItems(item.getItemMeta().getPersistentDataContainer()
                    .get(keys.quiverContents, PersistentDataType.STRING), 9);
            for (int qi = 0; qi < q.length; qi++) {
                if (q[qi] != null && isQuiverAmmo(q[qi]) && q[qi].getAmount() > 0) {
                    ItemStack one = q[qi].clone();
                    one.setAmount(1);
                    player.getInventory().addItem(one);
                    return;
                }
            }
        }
    }

    private boolean consumeArrowFromQuiver(Player player, ItemStack preferred) {
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            ItemStack quiver = player.getInventory().getItem(slot);
            if (!ID_LEATHER_QUIVER.equals(getCustomItemId(quiver))) continue;
            ItemMeta meta = quiver.getItemMeta();
            ItemStack[] q = deserializeItems(meta.getPersistentDataContainer().get(keys.quiverContents, PersistentDataType.STRING), 9);
            for (int qi = 0; qi < q.length; qi++) {
                if (q[qi] == null || !isQuiverAmmo(q[qi]) || q[qi].getAmount() <= 0) continue;
                if (preferred != null && preferred.isSimilar(q[qi])) {
                    decrementQuiverSlot(q, qi);
                    meta.getPersistentDataContainer().set(keys.quiverContents, PersistentDataType.STRING, serializeItems(q));
                    quiver.setItemMeta(meta);
                    return true;
                }
            }
            for (int qi = 0; qi < q.length; qi++) {
                if (q[qi] != null && isQuiverAmmo(q[qi]) && q[qi].getAmount() > 0) {
                    decrementQuiverSlot(q, qi);
                    meta.getPersistentDataContainer().set(keys.quiverContents, PersistentDataType.STRING, serializeItems(q));
                    quiver.setItemMeta(meta);
                    return true;
                }
            }
        }
        return false;
    }

    private void decrementQuiverSlot(ItemStack[] q, int idx) {
        if (q[idx].getAmount() <= 1) q[idx] = null;
        else q[idx].setAmount(q[idx].getAmount() - 1);
    }

    private String serializeItems(ItemStack[] items) {
        YamlConfiguration cfg = new YamlConfiguration();
        cfg.set("i", Arrays.asList(items));
        return cfg.saveToString();
    }

    private ItemStack[] deserializeItems(String raw, int size) {
        ItemStack[] arr = new ItemStack[size];
        if (raw == null || raw.isEmpty()) return arr;
        YamlConfiguration cfg = new YamlConfiguration();
        try {
            cfg.loadFromString(raw);
            List<?> list = cfg.getList("i");
            if (list != null) {
                for (int i = 0; i < Math.min(size, list.size()); i++) {
                    if (list.get(i) instanceof ItemStack stack) arr[i] = stack;
                }
            }
        } catch (InvalidConfigurationException ignored) {
        }
        return arr;
    }

    private void loadCogHolds() {
        if (!cogsFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(cogsFile);
        ConfigurationSection sec = cfg.getConfigurationSection("cogs");
        if (sec == null) return;
        for (String id : sec.getKeys(false)) {
            ConfigurationSection n = sec.getConfigurationSection(id);
            if (n == null) continue;
            try {
                UUID boatId = UUID.fromString(n.getString("boatUuid", ""));
                ActiveCogShip ship = new ActiveCogShip(id, boatId);
                ItemStack[] items = deserializeItems(n.getString("items", ""), 27);
                System.arraycopy(items, 0, ship.holdContents, 0, 27);
                cogShipsById.put(id, ship);
                cogIdByBoatUuid.put(boatId, id);
            } catch (Exception ignored) {
            }
        }
    }

    private void saveCogHolds() {
        YamlConfiguration cfg = new YamlConfiguration();
        for (ActiveCogShip ship : cogShipsById.values()) {
            cfg.set("cogs." + ship.id + ".boatUuid", ship.boatUuid.toString());
            cfg.set("cogs." + ship.id + ".items", serializeItems(ship.holdContents));
        }
        try {
            cfg.save(cogsFile);
        } catch (IOException e) {
            plugin.getLogger().warning("[SiegeFleet] Failed saving cog_holds.yml: " + e.getMessage());
        }
    }

    private Vector yawVector(float yawDeg) {
        double rad = Math.toRadians(yawDeg);
        return new Vector(-Math.sin(rad), 0.0, Math.cos(rad));
    }

    private String blockKey(Block block) {
        return block.getWorld().getName() + ":" + block.getX() + ":" + block.getY() + ":" + block.getZ();
    }

    private void consumeSingleHandItem(Player player, boolean returnBucket) {
        if (player.getGameMode() == GameMode.CREATIVE) return;
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (returnBucket) {
            player.getInventory().setItemInMainHand(new ItemStack(Material.BUCKET));
            return;
        }
        if (hand.getAmount() <= 1) player.getInventory().setItemInMainHand(null);
        else hand.setAmount(hand.getAmount() - 1);
    }

    private String getCustomItemId(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return null;
        ItemMeta meta = item.getItemMeta();
        return meta == null ? null : meta.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
    }

    private boolean acquireCooldown(UUID uuid, String channel, long ms) {
        long now = System.currentTimeMillis();
        String key = uuid + ":" + channel;
        Long prev = msgCooldowns.get(key);
        if (prev != null && now - prev < ms) return false;
        msgCooldowns.put(key, now);
        return true;
    }
}
