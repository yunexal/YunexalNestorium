package com.yunexal.nestorium.siege;

import com.yunexal.nestorium.NestoriumKeys;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Axis;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.TileState;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Orientable;
import org.bukkit.block.data.type.Door;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Physical 3D Wheeled Siege Battering Ram Engine ("Колісний Облоговий Таран").
 * Manages deployment, articulated BlockDisplay rendering, crew pushing momentum,
 * steering, 1-block slope climbing & downhill acceleration, structural breaching,
 * cliff rebounds, entity crushing, and YAML persistence across restarts.
 */
public class RollingRamManager implements Listener {

    public static final String ID_BATTERING_RAM = "battering_ram";
    private static final String STORAGE_FILE = "rams.yml";

    private static final int MAX_CREW = 3;
    private static final double PUSH_ZONE_OFFSET = 0.65;
    private static final double PUSH_ZONE_RADIUS = 3.0;
    private static final double STEER_RANGE = 4.6;
    private static final double ACCEL_PER_CREW = 0.016;
    private static final float MAX_TURN_DEG_PER_TICK = 4.5f;
    private static final float WHEEL_RADIUS = 0.34f;
    private static final double GRAVITY_PER_TICK = 0.06;

    private static final double MIN_SWEEP_SPEED = 0.10;
    private static final double EARTH_CARVE_SPEED = 0.16;
    private static final double STONE_BREACH_ENERGY = 0.34;
    private static final double ENTITY_CRUSH_SPEED = 0.12;

    private static final Set<Material> EARTH_BLOCKS = Set.of(
            Material.DIRT, Material.GRASS_BLOCK, Material.COARSE_DIRT, Material.PODZOL,
            Material.SAND, Material.RED_SAND, Material.GRAVEL, Material.CLAY,
            Material.MYCELIUM, Material.ROOTED_DIRT, Material.MUD, Material.SNOW_BLOCK
    );

    private static final Set<Material> MASONRY_BLOCKS = Set.of(
            Material.STONE_BRICKS, Material.CRACKED_STONE_BRICKS, Material.MOSSY_STONE_BRICKS,
            Material.CHISELED_STONE_BRICKS, Material.COBBLESTONE, Material.MOSSY_COBBLESTONE,
            Material.DEEPSLATE_BRICKS, Material.CRACKED_DEEPSLATE_BRICKS, Material.DEEPSLATE_TILES,
            Material.BRICKS, Material.MUD_BRICKS, Material.ANDESITE, Material.DIORITE,
            Material.GRANITE, Material.POLISHED_ANDESITE, Material.POLISHED_DIORITE,
            Material.POLISHED_GRANITE, Material.TUFF, Material.SANDSTONE, Material.RED_SANDSTONE,
            Material.NETHER_BRICKS, Material.BLACKSTONE, Material.POLISHED_BLACKSTONE_BRICKS,
            Material.STONE, Material.DEEPSLATE, Material.SMOOTH_STONE
    );

    private static final Set<Material> MONOLITH_BLOCKS = Set.of(
            Material.OBSIDIAN, Material.CRYING_OBSIDIAN, Material.BEDROCK,
            Material.REINFORCED_DEEPSLATE, Material.END_PORTAL_FRAME, Material.BARRIER,
            Material.ANCIENT_DEBRIS, Material.NETHERITE_BLOCK, Material.IRON_BLOCK,
            Material.COMMAND_BLOCK, Material.CHAIN_COMMAND_BLOCK, Material.REPEATING_COMMAND_BLOCK,
            Material.SPAWNER
    );

    private static final List<RamPartSpec> MODEL_PARTS = buildModelSpecs();

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;
    private final Map<UUID, ActiveRollingRam> activeRams = new HashMap<>();
    private final Map<UUID, UUID> interactionToRam = new HashMap<>();
    private final Set<UUID> liveEntityIds = new HashSet<>();
    private final Map<UUID, Long> recentDeployTicks = new HashMap<>();

    private BukkitTask simulationTask;
    private long tickCounter = 0L;

    public RollingRamManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.keys = Objects.requireNonNull(keys, "keys");
    }

    public void start() {
        loadRams();
        cleanupOrphanedEntitiesInLoadedWorlds();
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
        saveRams();
        for (ActiveRollingRam ram : activeRams.values()) {
            removeVisualEntities(ram);
        }
        activeRams.clear();
        interactionToRam.clear();
        liveEntityIds.clear();
        recentDeployTicks.clear();
    }

    public int getActiveRamCount() {
        return activeRams.size();
    }

    /** Creates a custom Battering Ram item tagged with {@code keys.itemId = "battering_ram"}. */
    public ItemStack createRamItem(int amount) {
        ItemStack item = new ItemStack(Material.DARK_OAK_LOG, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Окований Облоговий Таран", NamedTextColor.RED)
                .decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("Важка дубова колода з залізним наконечником", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("на колісному лафеті під дерев'яним навісом.", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.empty(),
                Component.text("• Ворота / двері: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("ПКМ/ЛКМ — ручний таран", NamedTextColor.GOLD)).decoration(TextDecoration.ITALIC, false),
                Component.text("• 3D Облогова машина: ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Shift + ПКМ по землі — розгорнути", NamedTextColor.GREEN)).decoration(TextDecoration.ITALIC, false),
                Component.text("• Екіпаж (1–3 бійці): ", NamedTextColor.DARK_GRAY)
                        .append(Component.text("Штовхайте ззаду, пробивайте мури й ліси!", NamedTextColor.YELLOW)).decoration(TextDecoration.ITALIC, false)
        ));
        meta.setMaxStackSize(1);
        meta.addEnchant(Enchantment.UNBREAKING, 5, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_ATTRIBUTES);
        meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ID_BATTERING_RAM);
        item.setItemMeta(meta);
        return item;
    }

    // =========================================================================
    // DEPLOYMENT, STEERING, BRAKING & DISMANTLING EVENTS
    // =========================================================================

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerDeployInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Player player = event.getPlayer();
        Block clicked = event.getClickedBlock();
        if (!player.isSneaking() || clicked == null) {
            return;
        }
        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (!isRamItem(mainHand) || isManualBreachTarget(clicked.getType())) {
            return;
        }
        // Side clicks on masonry walls are reserved for manual ramming; top clicks deploy on flat courtyards
        if (event.getBlockFace() != BlockFace.UP && isStoneMasonry(clicked.getType())) {
            return;
        }
        Location spawnBase = resolveGroundDeploymentSpot(clicked, event.getBlockFace());
        if (spawnBase == null) {
            return;
        }

        event.setCancelled(true);
        event.setUseInteractedBlock(Event.Result.DENY);
        event.setUseItemInHand(Event.Result.DENY);
        attemptDeployRam(player, mainHand, spawnBase);
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onRamBlockPlaceFallback(BlockPlaceEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        ItemStack item = event.getItemInHand();
        if (!isRamItem(item)) {
            return;
        }
        Player player = event.getPlayer();
        Block placed = event.getBlockPlaced();
        if (!player.isSneaking() && isManualBreachTarget(event.getBlockAgainst().getType())) {
            return;
        }
        Block ground = placed.getRelative(BlockFace.DOWN);
        if (!ground.getType().isSolid() || !placed.getRelative(BlockFace.UP).isPassable()) {
            return;
        }
        event.setCancelled(true);
        attemptDeployRam(player, item, placed.getLocation().add(0.5, 0.0, 0.5));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractionRightClick(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        ActiveRollingRam ram = findRamByInteraction(event.getRightClicked());
        if (ram == null) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        World world = player.getWorld();

        if (player.isSneaking()) {
            ram.forwardSpeed = 0.0;
            ram.verticalVelocity = 0.0;
            ram.brakeHoldTicks = 12;
            ram.driverUuid = null;
            Location center = ram.getCenterLocation(world);
            world.playSound(center, Sound.BLOCK_GRINDSTONE_USE, 0.9f, 0.7f);
            world.playSound(center, Sound.BLOCK_WOOD_HIT, 1.0f, 0.75f);
            world.spawnParticle(Particle.CLOUD, center.clone().add(0, 0.25, 0), 8, 0.45, 0.1, 0.45, 0.02);
            player.sendActionBar(Component.text("🛑 Гальма затиснуто — таран зупинено!", NamedTextColor.GOLD));
            updateHologram(ram);
            return;
        }

        if (player.getUniqueId().equals(ram.driverUuid)) {
            ram.driverUuid = null;
            player.playSound(player.getLocation(), Sound.BLOCK_WOODEN_TRAPDOOR_CLOSE, 0.8f, 1.1f);
            player.sendActionBar(Component.text("⚙ Ви відпустили кермо тарана.", NamedTextColor.GRAY));
        } else {
            Player prev = ram.driverUuid != null ? Bukkit.getPlayer(ram.driverUuid) : null;
            ram.driverUuid = player.getUniqueId();
            if (prev != null && prev.isOnline()) {
                prev.sendActionBar(Component.text(player.getName() + " перехопив кермо тарана!", NamedTextColor.YELLOW));
            }
            player.playSound(player.getLocation(), Sound.BLOCK_WOODEN_TRAPDOOR_OPEN, 0.9f, 0.95f);
            player.sendMessage(Component.text("⚒ ", NamedTextColor.GOLD)
                    .append(Component.text("Ви стали стерновим тарана! ", NamedTextColor.GREEN))
                    .append(Component.text("Дивіться за курсом і тисніть [W], щоб розганяти й повертати машину. [Shift+ПКМ] — гальмо.", NamedTextColor.GRAY)));
        }
        updateHologram(ram);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractionAttack(EntityDamageByEntityEvent event) {
        ActiveRollingRam ram = findRamByInteraction(event.getEntity());
        if (ram == null) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getDamager() instanceof Player player)) {
            return;
        }
        if (player.isSneaking() && isDismantleTool(player.getInventory().getItemInMainHand())) {
            dismantleRam(ram, player);
        } else {
            player.sendActionBar(Component.text(
                    "Керування: [ПКМ] кермо | [Shift+ПКМ] гальмо | [Shift+ЛКМ сокирою/киркою] розібрати",
                    NamedTextColor.YELLOW
            ));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity entity : event.getEntities()) {
            if (isOrphanedRamEntity(entity)) {
                entity.remove();
            }
        }
    }

    private void attemptDeployRam(Player player, ItemStack item, Location spawnBase) {
        Long lastTick = recentDeployTicks.get(player.getUniqueId());
        if (lastTick != null && lastTick == tickCounter) {
            return;
        }
        World world = spawnBase.getWorld();
        if (world == null || !hasDeploymentClearance(spawnBase)) {
            player.sendActionBar(Component.text("✖ Недостатньо вільного місця для розгортання колісного тарана!", NamedTextColor.RED));
            return;
        }
        for (ActiveRollingRam existing : activeRams.values()) {
            if (existing.worldId.equals(world.getUID())
                    && existing.distanceSquared(spawnBase.getX(), spawnBase.getY(), spawnBase.getZ()) < 4.84) {
                player.sendActionBar(Component.text("✖ Поруч уже стоїть інший облоговий таран!", NamedTextColor.RED));
                return;
            }
        }

        recentDeployTicks.put(player.getUniqueId(), tickCounter);
        if (player.getGameMode() != GameMode.CREATIVE) {
            ItemStack liveHand = player.getInventory().getItemInMainHand();
            int remaining = liveHand.getAmount() - 1;
            if (remaining <= 0) {
                player.getInventory().setItemInMainHand(null);
            } else {
                liveHand.setAmount(remaining);
                player.getInventory().setItemInMainHand(liveHand);
            }
        }

        ActiveRollingRam ram = new ActiveRollingRam(
                UUID.randomUUID(), world.getUID(), world.getName(),
                spawnBase.getX(), spawnBase.getY(), spawnBase.getZ(),
                normalizeYaw(player.getLocation().getYaw())
        );
        ram.driverUuid = player.getUniqueId();
        activeRams.put(ram.ramId, ram);
        ensureVisualsAlive(ram, world);
        updateVisuals(ram, world);
        updateHologram(ram);
        saveRams();

        world.playSound(spawnBase, Sound.BLOCK_WOOD_PLACE, 1.3f, 0.7f);
        world.playSound(spawnBase, Sound.BLOCK_ANVIL_PLACE, 0.9f, 0.85f);
        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, spawnBase.clone().add(0, 0.4, 0), 16, 0.6, 0.25, 0.6, 0.02);

        player.sendMessage(Component.text("⚒ Колісний Облоговий Таран розгорнуто! ", NamedTextColor.GOLD)
                .append(Component.text("Станьте ззаду й тисніть [W] (до 3 бійців екіпажу). ", NamedTextColor.YELLOW))
                .append(Component.text("[ПКМ — кермо | Shift+ПКМ — гальмо | Shift+ЛКМ сокирою — розібрати]", NamedTextColor.GRAY)));
    }

    private void dismantleRam(ActiveRollingRam ram, Player actor) {
        activeRams.remove(ram.ramId);
        removeVisualEntities(ram);
        saveRams();

        World world = Bukkit.getWorld(ram.worldId);
        if (world != null) {
            Location dropLoc = ram.getCenterLocation(world).add(0, 0.6, 0);
            world.playSound(dropLoc, Sound.BLOCK_WOOD_BREAK, 1.3f, 0.75f);
            world.playSound(dropLoc, Sound.BLOCK_ANVIL_LAND, 0.7f, 0.9f);
            world.spawnParticle(Particle.BLOCK, dropLoc, 28, 0.6, 0.5, 0.6, 0.08, Material.DARK_OAK_LOG.createBlockData());
            world.dropItemNaturally(dropLoc, createRamItem(1));
        }
        actor.sendMessage(Component.text("⚒ Колісний облоговий таран розібрано на деталі.", NamedTextColor.GRAY));
    }

    // =========================================================================
    // 1-TICK KINETIC PHYSICS, SLOPE CLIMBING & COLLISION LOOP
    // =========================================================================

    private void tickSimulation() {
        tickCounter++;
        if (activeRams.isEmpty()) {
            return;
        }
        for (ActiveRollingRam ram : new ArrayList<>(activeRams.values())) {
            tickRam(ram);
        }
    }

    private void tickRam(ActiveRollingRam ram) {
        World world = Bukkit.getWorld(ram.worldId);
        if (world == null || !isChunkLoaded(world, ram.x, ram.z)) {
            return;
        }
        ensureVisualsAlive(ram, world);
        if (ram.brakeHoldTicks > 0) ram.brakeHoldTicks--;
        if (ram.impactShakeTicks > 0) ram.impactShakeTicks--;
        if (ram.reboundTicks > 0) ram.reboundTicks--;

        List<Player> pushers = collectActivePushers(ram, world);
        int crewCount = Math.min(MAX_CREW, pushers.size());
        ram.lastCrewCount = crewCount;

        Player driver = resolveValidDriver(ram, world);
        updateSteeringAndMomentum(ram, world, pushers, crewCount, driver);

        double yawRad = Math.toRadians(ram.yaw);
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double prevY = ram.y;
        double nextX = ram.x + fx * ram.forwardSpeed;
        double nextZ = ram.z + fz * ram.forwardSpeed;

        if (!isChunkLoaded(world, nextX, nextZ)) {
            ram.forwardSpeed = 0.0;
            return;
        }

        if (ram.forwardSpeed > ENTITY_CRUSH_SPEED) {
            sweepEntitiesAhead(ram, world, fx, fz, pushers);
        }
        boolean blocked = ram.forwardSpeed > MIN_SWEEP_SPEED && sweepBlocksAhead(ram, world, fx, fz, crewCount, pushers);
        if (!blocked && Math.abs(ram.forwardSpeed) > 0.004) {
            advanceAndStepUp(ram, world, nextX, nextZ, fx, fz, crewCount);
        }

        applyGravityAndDownhillBoost(ram, world, fx, fz, prevY);
        if (world.getBlockAt((int) Math.floor(ram.x), (int) Math.floor(ram.y + 0.3), (int) Math.floor(ram.z)).isLiquid()) {
            ram.forwardSpeed *= 0.84;
        }

        ram.wheelAngle += (float) (ram.forwardSpeed / WHEEL_RADIUS);
        double absSpeed = Math.abs(ram.forwardSpeed);
        if (absSpeed > 0.04) {
            emitRollingEffects(ram, world, fx, fz, absSpeed);
        }

        updateVisuals(ram, world);
        if (tickCounter % 3 == 0) {
            updateHologram(ram);
            sendCrewActionBars(ram, pushers, driver);
        }
    }

    private void updateSteeringAndMomentum(ActiveRollingRam ram, World world, List<Player> pushers, int crewCount, Player driver) {
        if (driver != null && ram.brakeHoldTicks == 0) {
            float deltaYaw = wrapDegrees(driver.getLocation().getYaw() - ram.yaw);
            float turnStep = Math.max(-MAX_TURN_DEG_PER_TICK, Math.min(MAX_TURN_DEG_PER_TICK, deltaYaw));
            if (Math.abs(turnStep) > 0.2f) {
                ram.yaw = normalizeYaw(ram.yaw + turnStep);
                if (tickCounter % 8 == 0) {
                    world.playSound(ram.getCenterLocation(world), Sound.BLOCK_WOOD_STEP, 0.35f, 0.55f);
                }
            }
            Input input = driver.getCurrentInput();
            if (input != null && input.isBackward() && ram.forwardSpeed > 0.0) {
                ram.forwardSpeed *= 0.80;
            }
        }

        if (ram.brakeHoldTicks > 0) {
            ram.forwardSpeed *= 0.55;
        } else if (ram.reboundTicks > 0) {
            ram.forwardSpeed *= 0.72;
            if (ram.reboundTicks == 1) {
                ram.forwardSpeed = 0.0;
            }
        } else if (crewCount > 0) {
            double maxPushSpeed = switch (crewCount) {
                case 1 -> 0.36;
                case 2 -> 0.47;
                default -> 0.58;
            };
            if (ram.forwardSpeed < maxPushSpeed) {
                ram.forwardSpeed = Math.min(maxPushSpeed, ram.forwardSpeed + ACCEL_PER_CREW * crewCount);
            }
            int speedAmp = Math.min(2, crewCount - 1);
            for (Player pusher : pushers) {
                pusher.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 15, speedAmp, true, false, false));
            }
        }

        ram.forwardSpeed *= (crewCount > 0 && ram.brakeHoldTicks == 0) ? 0.985 : 0.93;
        if (Math.abs(ram.forwardSpeed) < 0.008 && crewCount == 0) {
            ram.forwardSpeed = 0.0;
        }
    }

    private void advanceAndStepUp(ActiveRollingRam ram, World world, double nextX, double nextZ, double fx, double fz, int crewCount) {
        double targetGroundY = probeSupportGroundY(world, nextX, ram.y, nextZ, fx, fz);
        if (Double.isNaN(targetGroundY)) {
            ram.forwardSpeed = 0.0;
            return;
        }
        double rise = targetGroundY - ram.y;
        if (rise > 1.08) {
            ram.forwardSpeed = 0.0;
        } else if (rise > 0.02) {
            if (Math.abs(ram.forwardSpeed) >= 0.06 || crewCount > 0) {
                ram.x = nextX;
                ram.z = nextZ;
                ram.y += (rise <= 0.55 ? rise : Math.min(rise, 0.36));
                ram.forwardSpeed *= 0.90;
            } else {
                ram.forwardSpeed = 0.0;
            }
        } else {
            ram.x = nextX;
            ram.z = nextZ;
        }
    }

    private void applyGravityAndDownhillBoost(ActiveRollingRam ram, World world, double fx, double fz, double prevY) {
        double supportY = probeSupportGroundY(world, ram.x, ram.y, ram.z, fx, fz);
        if (!Double.isNaN(supportY)) {
            if (ram.y > supportY + 0.02) {
                ram.verticalVelocity -= GRAVITY_PER_TICK;
                ram.y += ram.verticalVelocity;
                if (ram.y <= supportY) {
                    double landingSpeed = -ram.verticalVelocity;
                    ram.y = supportY;
                    ram.verticalVelocity = 0.0;
                    if (landingSpeed > 0.18) {
                        world.playSound(ram.getCenterLocation(world), Sound.BLOCK_WOOD_FALL, 0.9f, 0.7f);
                        world.spawnParticle(Particle.CLOUD, ram.getCenterLocation(world).add(0, 0.15, 0), 8, 0.5, 0.05, 0.5, 0.02);
                    }
                }
            } else if (ram.y < supportY) {
                ram.y = supportY;
                ram.verticalVelocity = 0.0;
            }
        }

        if (ram.y < prevY - 0.01 && ram.forwardSpeed >= 0.01) {
            ram.forwardSpeed = Math.min(0.68, ram.forwardSpeed + (prevY - ram.y) * 0.085);
        }
        double frontG = probeSingleColumnGroundY(world, ram.x + fx * 0.75, ram.y, ram.z + fz * 0.75);
        double rearG = probeSingleColumnGroundY(world, ram.x - fx * 0.75, ram.y, ram.z - fz * 0.75);
        if (!Double.isNaN(frontG) && !Double.isNaN(rearG)) {
            double slopeDelta = frontG - rearG;
            ram.slopePitchRad = (float) Math.max(-0.22, Math.min(0.22, Math.atan2(slopeDelta, 1.5) * 0.7));
            if (slopeDelta < -0.25 && ram.forwardSpeed >= 0.02 && ram.brakeHoldTicks == 0) {
                ram.forwardSpeed = Math.min(0.68, ram.forwardSpeed + 0.014);
            }
        } else {
            ram.slopePitchRad *= 0.8f;
        }
    }

    private List<Player> collectActivePushers(ActiveRollingRam ram, World world) {
        List<Player> result = new ArrayList<>();
        double yawRad = Math.toRadians(ram.yaw);
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double zoneX = ram.x - fx * PUSH_ZONE_OFFSET;
        double zoneZ = ram.z - fz * PUSH_ZONE_OFFSET;
        double maxDistSq = PUSH_ZONE_RADIUS * PUSH_ZONE_RADIUS;

        for (Player player : world.getPlayers()) {
            if (player.isDead() || !player.isValid() || player.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            Location pLoc = player.getLocation();
            if (Math.abs(pLoc.getY() - ram.y) > 2.2) {
                continue;
            }
            double zdx = pLoc.getX() - zoneX;
            double zdz = pLoc.getZ() - zoneZ;
            if (zdx * zdx + zdz * zdz > maxDistSq) {
                continue;
            }
            double aheadDot = (pLoc.getX() - ram.x) * fx + (pLoc.getZ() - ram.z) * fz;
            if (aheadDot > 0.90) {
                continue;
            }
            Vector look = pLoc.getDirection().setY(0);
            if (look.lengthSquared() < 1e-4) {
                continue;
            }
            look.normalize();
            boolean isDriver = player.getUniqueId().equals(ram.driverUuid);
            if (look.getX() * fx + look.getZ() * fz < Math.cos(Math.toRadians(70.0)) && !isDriver) {
                continue;
            }
            Input input = player.getCurrentInput();
            Vector vel = player.getVelocity();
            boolean pressingForward = (input != null && input.isForward())
                    || player.isSprinting()
                    || (vel.getX() * fx + vel.getZ() * fz > 0.04);
            if (pressingForward) {
                result.add(player);
            }
        }
        return result;
    }

    private Player resolveValidDriver(ActiveRollingRam ram, World world) {
        if (ram.driverUuid == null) {
            return null;
        }
        Player driver = Bukkit.getPlayer(ram.driverUuid);
        if (driver == null || !driver.isOnline() || driver.isDead() || !driver.getWorld().equals(world)
                || ram.distanceSquared(driver.getLocation().getX(), driver.getLocation().getY(), driver.getLocation().getZ()) > STEER_RANGE * STEER_RANGE) {
            ram.driverUuid = null;
            return null;
        }
        return driver;
    }

    // =========================================================================
    // PHYSICAL OBSTACLE BREACHING, ENTITY CRUSHING & CLIFF REBOUND
    // =========================================================================

    private boolean sweepBlocksAhead(ActiveRollingRam ram, World world, double fx, double fz, int crewCount, List<Player> pushers) {
        double rx = fz;
        double rz = -fx;
        double[] forwardSteps = {1.45, 1.45 + Math.min(0.65, Math.max(0.30, ram.forwardSpeed))};
        double[] lateralOffsets = {-0.55, 0.0, 0.55};
        int baseBlockY = (int) Math.floor(ram.y);

        Set<Long> visitedKeys = new HashSet<>();
        List<Block> sweepBlocks = new ArrayList<>(12);
        for (double step : forwardSteps) {
            double noseX = ram.x + fx * step;
            double noseZ = ram.z + fz * step;
            for (int dy = 0; dy <= 1; dy++) {
                int by = baseBlockY + dy;
                if (by < world.getMinHeight() || by >= world.getMaxHeight()) {
                    continue;
                }
                for (double lat : lateralOffsets) {
                    int bx = (int) Math.floor(noseX + rx * lat);
                    int bz = (int) Math.floor(noseZ + rz * lat);
                    if (visitedKeys.add(packBlockPos(bx, by, bz))) {
                        sweepBlocks.add(world.getBlockAt(bx, by, bz));
                    }
                }
            }
        }

        for (Block block : sweepBlocks) {
            Material type = block.getType();
            if (isTriviallyPassable(block, type)) {
                continue;
            }
            if (isProtectedCannon(block)) {
                triggerRebound(ram, world, block, -0.14, 5, 7, false, "🧱 Таран вперся в артилерійський станок!", pushers);
                return true;
            }
            if (block.getY() == baseBlockY && isWalkableSlopeCandidate(type)) {
                Block above = block.getRelative(BlockFace.UP);
                if (isTriviallyPassable(above, above.getType())) {
                    continue;
                }
            }
            if (isMonolithicCliff(block, fx, fz)) {
                triggerRebound(ram, world, block, -Math.max(0.14, Math.abs(ram.forwardSpeed) * 0.45), 6, 12,
                        true, "⛰ Інерція тарана розбилась об монолітну скелю!", pushers);
                return true;
            }
            if (isFragileBarrier(type)) {
                Block target = normalizeDoorBottom(block);
                Sound s1 = isGlassMaterial(target.getType()) ? Sound.BLOCK_GLASS_BREAK
                        : (target.getType() == Material.IRON_DOOR || target.getType() == Material.IRON_BARS
                        ? Sound.ENTITY_ZOMBIE_ATTACK_IRON_DOOR : Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR);
                breakObstacleBlock(ram, world, target, 0.92, 4, s1, 0.85f, null, 1.0f, false, null, pushers);
                continue;
            }
            if (Tag.LEAVES.isTagged(type)) {
                breakObstacleBlock(ram, world, block, 0.98, 0, Sound.BLOCK_AZALEA_LEAVES_BREAK, 0.9f, null, 1.0f, false, null, pushers);
                continue;
            }
            if (Tag.LOGS.isTagged(type)) {
                breakObstacleBlock(ram, world, block, 0.82, 6, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 0.65f,
                        Sound.BLOCK_WOOD_BREAK, 0.7f, false, "🌲 Таран проламав дерево!", pushers);
                continue;
            }
            if (EARTH_BLOCKS.contains(type)) {
                if (ram.forwardSpeed > EARTH_CARVE_SPEED) {
                    breakObstacleBlock(ram, world, block, 0.80, 4, Sound.BLOCK_GRAVEL_BREAK, 0.75f, null, 1.0f, false, null, pushers);
                    continue;
                }
                ram.forwardSpeed = 0.0;
                notifyCrew(ram, pushers, "⛰ Замала швидкість, щоб прорити земляний насип!", NamedTextColor.YELLOW, true);
                return true;
            }
            if (isStoneMasonry(type)) {
                double kineticEnergy = ram.forwardSpeed * (1.0 + 0.35 * Math.max(0, crewCount - 1));
                if (kineticEnergy > STONE_BREACH_ENERGY) {
                    breakObstacleBlock(ram, world, block, 0.45, 9, Sound.ENTITY_GENERIC_EXPLODE, 0.85f,
                            Sound.BLOCK_STONE_BREAK, 0.65f, true, "💥 Таран пробив кам'яну кладку!", pushers);
                    continue;
                }
                triggerRebound(ram, world, block, -0.14, 5, 7, false, "🧱 Недостатньо розгону для пробою каменю!", pushers);
                return true;
            }
            if (ram.forwardSpeed > 0.24 && type.getHardness() >= 0 && type.getHardness() <= 2.5f) {
                breakObstacleBlock(ram, world, block, 0.82, 4, Sound.BLOCK_WOOD_BREAK, 0.8f, null, 1.0f, false, null, pushers);
            } else {
                triggerRebound(ram, world, block, -0.14, 5, 7, false, "🧱 Перешкода зупинила хід тарана!", pushers);
                return true;
            }
        }
        return false;
    }

    private void breakObstacleBlock(ActiveRollingRam ram, World world, Block block, double speedMult, int shakeTicks,
                                    Sound primarySound, float primaryPitch, Sound secondarySound, float secondaryPitch,
                                    boolean heavyBreach, String chatBanner, List<Player> pushers) {
        Location center = block.getLocation().add(0.5, 0.5, 0.5);
        BlockData data = block.getBlockData();
        world.playSound(center, primarySound, heavyBreach ? 1.3f : 1.15f, primaryPitch);
        if (secondarySound != null) {
            world.playSound(center, secondarySound, 1.4f, secondaryPitch);
        }
        world.spawnParticle(Particle.BLOCK, center, heavyBreach ? 42 : 24, 0.35, 0.4, 0.35, 0.14, data);
        if (heavyBreach) {
            world.spawnParticle(Particle.EXPLOSION, center, 1, 0.1, 0.1, 0.1, 0.0);
            world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, center, 8, 0.3, 0.3, 0.3, 0.03);
        }
        block.breakNaturally();
        ram.forwardSpeed *= speedMult;
        ram.impactShakeTicks = Math.max(ram.impactShakeTicks, shakeTicks);
        if (chatBanner != null) {
            notifyCrew(ram, pushers, chatBanner, NamedTextColor.GOLD, false);
        }
    }

    private void triggerRebound(ActiveRollingRam ram, World world, Block block, double reboundSpeed, int reboundTicks,
                                int shakeTicks, boolean cliffStun, String msg, List<Player> pushers) {
        Location impact = block.getLocation().add(0.5, 0.5, 0.5);
        ram.forwardSpeed = reboundSpeed;
        ram.reboundTicks = reboundTicks;
        ram.impactShakeTicks = shakeTicks;

        world.playSound(impact, Sound.BLOCK_ANVIL_LAND, cliffStun ? 1.8f : 1.1f, cliffStun ? 0.45f : 0.55f);
        world.playSound(impact, cliffStun ? Sound.ENTITY_GENERIC_EXPLODE : Sound.ITEM_ARMOR_EQUIP_IRON, 0.95f, 0.65f);
        world.spawnParticle(Particle.ELECTRIC_SPARK, impact, cliffStun ? 40 : 16, 0.3, 0.35, 0.3, 0.15);
        world.spawnParticle(Particle.CRIT, impact, cliffStun ? 24 : 10, 0.28, 0.3, 0.28, 0.12);

        if (cliffStun) {
            world.spawnParticle(Particle.CLOUD, impact, 12, 0.35, 0.3, 0.35, 0.04);
            double yawRad = Math.toRadians(ram.yaw);
            Vector knock = new Vector(Math.sin(yawRad), 0.25, -Math.cos(yawRad)).multiply(0.52);
            for (Player nearby : world.getPlayers()) {
                if (!nearby.isDead() && nearby.getGameMode() != GameMode.SPECTATOR
                        && nearby.getLocation().distanceSquared(ram.getCenterLocation(world)) <= 14.0) {
                    nearby.setVelocity(nearby.getVelocity().add(knock));
                    nearby.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 24, 1, false, false, true));
                }
            }
            notifyCrew(ram, pushers, msg, NamedTextColor.RED, false);
        } else {
            notifyCrew(ram, pushers, msg, NamedTextColor.YELLOW, true);
        }
    }

    private void sweepEntitiesAhead(ActiveRollingRam ram, World world, double fx, double fz, List<Player> pushers) {
        Location nosePoint = new Location(world, ram.x + fx * 1.75, ram.y + 1.0, ram.z + fz * 1.75);
        long now = System.currentTimeMillis();
        ram.entityHitCooldowns.entrySet().removeIf(e -> now >= e.getValue());

        Set<UUID> crewIds = new HashSet<>();
        for (Player pusher : pushers) {
            crewIds.add(pusher.getUniqueId());
        }
        Player attacker = ram.driverUuid != null ? Bukkit.getPlayer(ram.driverUuid) : (pushers.isEmpty() ? null : pushers.get(0));

        for (Entity entity : world.getNearbyEntities(nosePoint, 1.35, 1.25, 1.35)) {
            if (!(entity instanceof LivingEntity target) || target.isDead()
                    || crewIds.contains(target.getUniqueId()) || target.getUniqueId().equals(ram.driverUuid)
                    || (target instanceof Player p && p.getGameMode() == GameMode.SPECTATOR)) {
                continue;
            }
            if (ram.entityHitCooldowns.containsKey(target.getUniqueId())) {
                continue;
            }
            ram.entityHitCooldowns.put(target.getUniqueId(), now + 450L);

            double crushDamage = ram.forwardSpeed * 28.0;
            Vector launch = new Vector(fx * (0.95 + ram.forwardSpeed * 2.1), 0.42 + ram.forwardSpeed * 0.45, fz * (0.95 + ram.forwardSpeed * 2.1));
            target.setVelocity(target.getVelocity().add(launch));
            if (attacker != null) {
                target.damage(crushDamage, attacker);
            } else {
                target.damage(crushDamage);
            }

            if (target instanceof Player defender && (defender.isBlocking()
                    || defender.getInventory().getItemInMainHand().getType() == Material.SHIELD
                    || defender.getInventory().getItemInOffHand().getType() == Material.SHIELD)) {
                defender.setCooldown(Material.SHIELD, 120);
                defender.clearActiveItem();
                world.playSound(defender.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.4f, 0.8f);
                defender.sendActionBar(Component.text("🛡 Удар важкого тарана розбив ваш щит!", NamedTextColor.RED));
            }
            world.playSound(target.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.2f, 0.7f);
            world.playSound(target.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.7f, 0.75f);
            world.spawnParticle(Particle.CRIT, target.getLocation().add(0, 1.0, 0), 20, 0.35, 0.4, 0.35, 0.14);
        }
    }

    // =========================================================================
    // 3D BLOCKDISPLAY + INTERACTION + TEXTDISPLAY RENDERING
    // =========================================================================

    private void ensureVisualsAlive(ActiveRollingRam ram, World world) {
        boolean allValid = ram.interactionId != null
                && Bukkit.getEntity(ram.interactionId) instanceof Interaction inter && inter.isValid()
                && ram.hologramId != null
                && Bukkit.getEntity(ram.hologramId) instanceof TextDisplay td && td.isValid()
                && ram.partEntityIds.size() == MODEL_PARTS.size();
        if (allValid) {
            for (UUID partId : ram.partEntityIds) {
                if (!(Bukkit.getEntity(partId) instanceof BlockDisplay bd && bd.isValid())) {
                    allValid = false;
                    break;
                }
            }
        }
        if (allValid) {
            return;
        }

        removeVisualEntities(ram);
        Location baseLoc = new Location(world, ram.x, ram.y, ram.z, 0f, 0f);
        String ramUuidStr = ram.ramId.toString();

        for (RamPartSpec spec : MODEL_PARTS) {
            BlockDisplay display = world.spawn(baseLoc, BlockDisplay.class, bd -> {
                BlockData data = spec.material.createBlockData();
                if (spec.axis != null && data instanceof Orientable orientable) {
                    orientable.setAxis(spec.axis);
                }
                bd.setBlock(data);
                bd.setBillboard(Display.Billboard.FIXED);
                bd.setTeleportDuration(1);
                bd.setInterpolationDuration(1);
                bd.setInterpolationDelay(0);
                bd.setViewRange(1.4f);
                bd.setPersistent(false);
                bd.getPersistentDataContainer().set(keys.ramId, PersistentDataType.STRING, ramUuidStr);
            });
            ram.partEntityIds.add(display.getUniqueId());
            liveEntityIds.add(display.getUniqueId());
        }

        Interaction interaction = world.spawn(baseLoc.clone().add(0, 0.1, 0), Interaction.class, inter -> {
            inter.setInteractionWidth(1.8f);
            inter.setInteractionHeight(2.0f);
            inter.setResponsive(true);
            inter.setPersistent(false);
            inter.getPersistentDataContainer().set(keys.ramId, PersistentDataType.STRING, ramUuidStr);
        });
        ram.interactionId = interaction.getUniqueId();
        interactionToRam.put(interaction.getUniqueId(), ram.ramId);
        liveEntityIds.add(interaction.getUniqueId());

        TextDisplay hologram = world.spawn(baseLoc.clone().add(0, 2.45, 0), TextDisplay.class, td -> {
            td.setBillboard(Display.Billboard.CENTER);
            td.setSeeThrough(false);
            td.setShadowed(true);
            td.setTeleportDuration(1);
            td.setBackgroundColor(Color.fromARGB(145, 18, 16, 14));
            td.setPersistent(false);
            td.getPersistentDataContainer().set(keys.ramId, PersistentDataType.STRING, ramUuidStr);
        });
        ram.hologramId = hologram.getUniqueId();
        liveEntityIds.add(hologram.getUniqueId());

        updateVisuals(ram, world);
        updateHologram(ram);
    }

    private void updateVisuals(ActiveRollingRam ram, World world) {
        Location baseLoc = new Location(world, ram.x, ram.y, ram.z, 0f, 0f);
        float speedRatio = (float) Math.min(1.0, Math.abs(ram.forwardSpeed) / 0.5);
        float wheelBobY = (float) (Math.abs(Math.sin(ram.wheelAngle * 2.0)) * 0.025 * speedRatio);
        float ramSwingZ = (float) (Math.sin(tickCounter * 0.35) * 0.06 * speedRatio);
        if (ram.impactShakeTicks > 0) {
            ramSwingZ += (ram.impactShakeTicks % 2 == 0 ? 0.12f : -0.10f);
        }

        Quaternionf qYaw = new Quaternionf()
                .rotateY((float) -Math.toRadians(ram.yaw))
                .rotateX(-ram.slopePitchRad);

        for (int i = 0; i < MODEL_PARTS.size() && i < ram.partEntityIds.size(); i++) {
            if (!(Bukkit.getEntity(ram.partEntityIds.get(i)) instanceof BlockDisplay display) || !display.isValid()) {
                continue;
            }
            display.teleport(baseLoc);
            RamPartSpec spec = MODEL_PARTS.get(i);
            Quaternionf qLocal = new Quaternionf();
            if (spec.role == PartRole.WHEEL) {
                qLocal.rotateX(ram.wheelAngle);
            } else if (spec.tiltZ != 0f) {
                qLocal.rotateZ(spec.tiltZ);
            }

            Quaternionf qTotal = new Quaternionf(qYaw).mul(qLocal);
            float lz = spec.cz + (spec.role == PartRole.RAM_BEAM ? ramSwingZ : 0f);
            Vector3f worldOffset = qYaw.transform(new Vector3f(spec.cx, spec.cy + wheelBobY, lz));
            Vector3f halfExtents = qTotal.transform(new Vector3f(spec.sx * 0.5f, spec.sy * 0.5f, spec.sz * 0.5f));

            display.setInterpolationDelay(0);
            display.setTransformation(new Transformation(
                    worldOffset.sub(halfExtents), qTotal, new Vector3f(spec.sx, spec.sy, spec.sz), new Quaternionf()
            ));
        }

        if (ram.interactionId != null && Bukkit.getEntity(ram.interactionId) instanceof Interaction inter && inter.isValid()) {
            inter.teleport(baseLoc.clone().add(0, 0.1, 0));
        }
        if (ram.hologramId != null && Bukkit.getEntity(ram.hologramId) instanceof TextDisplay td && td.isValid()) {
            td.teleport(baseLoc.clone().add(0, 2.45 + wheelBobY, 0));
        }
    }

    private void updateHologram(ActiveRollingRam ram) {
        if (ram.hologramId == null || !(Bukkit.getEntity(ram.hologramId) instanceof TextDisplay td) || !td.isValid()) {
            return;
        }
        double absSpeed = Math.abs(ram.forwardSpeed);
        int filled = (int) Math.round(Math.min(8.0, (absSpeed / 0.58) * 8.0));
        String speedBar = "█".repeat(filled) + "░".repeat(8 - filled);
        Player driver = ram.driverUuid != null ? Bukkit.getPlayer(ram.driverUuid) : null;
        NamedTextColor speedColor = absSpeed > 0.34 ? NamedTextColor.RED : (absSpeed > 0.15 ? NamedTextColor.YELLOW : NamedTextColor.GREEN);

        td.text(Component.text("⚒ Колісний Облоговий Таран", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.newline())
                .append(Component.text("Швидкість: ", NamedTextColor.GRAY))
                .append(Component.text("[" + speedBar + "] ", speedColor))
                .append(Component.text(String.format(Locale.US, "%.2f м/т", absSpeed), NamedTextColor.WHITE))
                .append(Component.text(" | Екіпаж: ", NamedTextColor.GRAY))
                .append(Component.text(ram.lastCrewCount + "/" + MAX_CREW, NamedTextColor.AQUA))
                .append(Component.newline())
                .append(Component.text("Стерновий: ", NamedTextColor.DARK_GRAY))
                .append(Component.text(driver != null ? driver.getName() : "Немає", driver != null ? NamedTextColor.GREEN : NamedTextColor.GRAY))
                .append(Component.text(" | [ПКМ] кермо [Shift+ПКМ] гальмо", NamedTextColor.DARK_GRAY)));
    }

    private void removeVisualEntities(ActiveRollingRam ram) {
        for (UUID partId : ram.partEntityIds) {
            liveEntityIds.remove(partId);
            Entity e = Bukkit.getEntity(partId);
            if (e != null) e.remove();
        }
        ram.partEntityIds.clear();

        if (ram.interactionId != null) {
            interactionToRam.remove(ram.interactionId);
            liveEntityIds.remove(ram.interactionId);
            Entity e = Bukkit.getEntity(ram.interactionId);
            if (e != null) e.remove();
            ram.interactionId = null;
        }
        if (ram.hologramId != null) {
            liveEntityIds.remove(ram.hologramId);
            Entity e = Bukkit.getEntity(ram.hologramId);
            if (e != null) e.remove();
            ram.hologramId = null;
        }
    }

    private void emitRollingEffects(ActiveRollingRam ram, World world, double fx, double fz, double absSpeed) {
        int soundCadence = Math.max(3, (int) Math.round(7.0 - absSpeed * 9.0));
        if (tickCounter % soundCadence == 0) {
            Location center = ram.getCenterLocation(world);
            world.playSound(center, Sound.BLOCK_WOOD_STEP, (float) Math.min(0.95, 0.4 + absSpeed), 0.65f);
            world.playSound(center, Sound.ENTITY_MINECART_RIDING, (float) Math.min(0.65, absSpeed * 1.15), 0.72f);
        }
        if (tickCounter % 2 == 0) {
            double rx = fz;
            double rz = -fx;
            double[][] wheels = {{0.76, -0.72}, {-0.76, -0.72}, {0.76, 0.72}, {-0.76, 0.72}};
            for (double[] w : wheels) {
                double wx = ram.x + rx * w[0] + fx * w[1];
                double wz = ram.z + rz * w[0] + fz * w[1];
                Block ground = world.getBlockAt((int) Math.floor(wx), (int) Math.floor(ram.y - 0.15), (int) Math.floor(wz));
                if (ground.getType().isSolid()) {
                    world.spawnParticle(Particle.BLOCK, wx, ram.y + 0.08, wz, 2, 0.08, 0.04, 0.08, 0.03, ground.getBlockData());
                }
            }
        }
    }

    // =========================================================================
    // PERSISTENCE (plugins/YunexalNestorium/rams.yml)
    // =========================================================================

    private void saveRams() {
        File file = new File(plugin.getDataFolder(), STORAGE_FILE);
        YamlConfiguration yaml = new YamlConfiguration();
        ConfigurationSection root = yaml.createSection("rams");
        for (ActiveRollingRam ram : activeRams.values()) {
            ConfigurationSection sec = root.createSection(ram.ramId.toString());
            sec.set("world-uuid", ram.worldId.toString());
            sec.set("world-name", ram.worldName);
            sec.set("x", ram.x);
            sec.set("y", ram.y);
            sec.set("z", ram.z);
            sec.set("yaw", (double) ram.yaw);
        }
        try {
            yaml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("[RollingRamManager] Не вдалося зберегти rams.yml: " + ex.getMessage());
        }
    }

    private void loadRams() {
        activeRams.clear();
        interactionToRam.clear();
        liveEntityIds.clear();

        File file = new File(plugin.getDataFolder(), STORAGE_FILE);
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = yaml.getConfigurationSection("rams");
        if (root == null) {
            return;
        }
        for (String key : root.getKeys(false)) {
            ConfigurationSection sec = root.getConfigurationSection(key);
            if (sec == null) {
                continue;
            }
            try {
                UUID ramId = UUID.fromString(key);
                String worldUuidStr = sec.getString("world-uuid");
                String worldName = sec.getString("world-name", "world");
                World world = worldUuidStr != null ? Bukkit.getWorld(UUID.fromString(worldUuidStr)) : null;
                if (world == null) {
                    world = Bukkit.getWorld(worldName);
                }
                if (world == null) {
                    continue;
                }
                ActiveRollingRam ram = new ActiveRollingRam(
                        ramId, world.getUID(), world.getName(),
                        sec.getDouble("x"), sec.getDouble("y"), sec.getDouble("z"),
                        normalizeYaw((float) sec.getDouble("yaw"))
                );
                activeRams.put(ramId, ram);
                if (isChunkLoaded(world, ram.x, ram.z)) {
                    ensureVisualsAlive(ram, world);
                }
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("[RollingRamManager] Пропущено пошкоджений запис тарана " + key);
            }
        }
    }

    private void cleanupOrphanedEntitiesInLoadedWorlds() {
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (isOrphanedRamEntity(entity)) {
                    entity.remove();
                }
            }
        }
    }

    private boolean isOrphanedRamEntity(Entity entity) {
        return (entity instanceof Display || entity instanceof Interaction)
                && entity.getPersistentDataContainer().has(keys.ramId, PersistentDataType.STRING)
                && !liveEntityIds.contains(entity.getUniqueId());
    }

    // =========================================================================
    // TERRAIN PROBING, CLASSIFICATION & HELPERS
    // =========================================================================

    private Location resolveGroundDeploymentSpot(Block clicked, BlockFace hitFace) {
        Block space = (hitFace == BlockFace.UP) ? clicked.getRelative(BlockFace.UP) : clicked.getRelative(hitFace);
        Block ground = space.getRelative(BlockFace.DOWN);
        if (!ground.getType().isSolid() || ground.isPassable()) {
            return null;
        }
        double topY = ground.getBoundingBox().getMaxY();
        return new Location(clicked.getWorld(), space.getX() + 0.5, topY > ground.getY() ? topY : ground.getY() + 1.0, space.getZ() + 0.5);
    }

    private boolean hasDeploymentClearance(Location base) {
        World world = base.getWorld();
        if (world == null) return false;
        int bx = base.getBlockX(), by = (int) Math.floor(base.getY() + 0.05), bz = base.getBlockZ();
        return world.getBlockAt(bx, by, bz).isPassable() && world.getBlockAt(bx, by + 1, bz).isPassable();
    }

    private double probeSupportGroundY(World world, double cx, double currentY, double cz, double fx, double fz) {
        double center = probeSingleColumnGroundY(world, cx, currentY, cz);
        double front = probeSingleColumnGroundY(world, cx + fx * 0.72, currentY, cz + fz * 0.72);
        if (Double.isNaN(center)) return front;
        if (Double.isNaN(front)) return center;
        return Math.max(center, front);
    }

    private double probeSingleColumnGroundY(World world, double px, double currentY, double pz) {
        int bx = (int) Math.floor(px), bz = (int) Math.floor(pz);
        int startY = (int) Math.floor(currentY + 1.05);
        int minY = Math.max(world.getMinHeight(), (int) Math.floor(currentY - 3.0));
        for (int y = startY; y >= minY; y--) {
            Block block = world.getBlockAt(bx, y, bz);
            if (block.isPassable() || block.isLiquid()) continue;
            double topY = block.getBoundingBox().getMaxY();
            if (topY <= y) topY = y + 1.0;
            if (topY <= currentY + 1.12) return topY;
        }
        return Double.NaN;
    }

    private boolean isTriviallyPassable(Block block, Material type) {
        return type.isAir() || block.isLiquid() || Tag.FLOWERS.isTagged(type) || Tag.REPLACEABLE.isTagged(type)
                || type == Material.SHORT_GRASS || type == Material.TALL_GRASS
                || type == Material.FERN || type == Material.LARGE_FERN
                || type == Material.SNOW || type == Material.VINE;
    }

    private boolean isWalkableSlopeCandidate(Material type) {
        return EARTH_BLOCKS.contains(type) || MASONRY_BLOCKS.contains(type)
                || Tag.SLABS.isTagged(type) || Tag.STAIRS.isTagged(type);
    }

    private boolean isFragileBarrier(Material type) {
        return Tag.DOORS.isTagged(type) || Tag.FENCE_GATES.isTagged(type)
                || Tag.FENCES.isTagged(type) || Tag.TRAPDOORS.isTagged(type)
                || Tag.PLANKS.isTagged(type) || Tag.WOODEN_SLABS.isTagged(type)
                || Tag.WOODEN_STAIRS.isTagged(type) || type == Material.SCAFFOLDING
                || type == Material.IRON_BARS || isGlassMaterial(type);
    }

    private boolean isGlassMaterial(Material type) {
        String n = type.name();
        return n.endsWith("_GLASS") || n.endsWith("_GLASS_PANE") || type == Material.GLASS || type == Material.GLASS_PANE;
    }

    private boolean isStoneMasonry(Material type) {
        return Tag.WALLS.isTagged(type) || Tag.STONE_BRICKS.isTagged(type) || MASONRY_BLOCKS.contains(type);
    }

    private boolean isMonolithicCliff(Block hitBlock, double fx, double fz) {
        Material type = hitBlock.getType();
        if (MONOLITH_BLOCKS.contains(type)) return true;
        if (!isHeavyRockOrMasonry(type)) return false;

        World world = hitBlock.getWorld();
        int y = hitBlock.getY();
        for (int depth = 1; depth <= 2; depth++) {
            Block behind = world.getBlockAt(
                    (int) Math.floor(hitBlock.getX() + 0.5 + fx * depth), y,
                    (int) Math.floor(hitBlock.getZ() + 0.5 + fz * depth)
            );
            if (!isHeavyRockOrMasonry(behind.getType())) return false;
        }
        return true;
    }

    private boolean isHeavyRockOrMasonry(Material type) {
        return MONOLITH_BLOCKS.contains(type) || MASONRY_BLOCKS.contains(type);
    }

    private boolean isProtectedCannon(Block block) {
        return block.getType() == Material.DISPENSER && block.getState() instanceof TileState tile
                && tile.getPersistentDataContainer().has(keys.cannonId, PersistentDataType.STRING);
    }

    private Block normalizeDoorBottom(Block block) {
        if (block.getBlockData() instanceof Door && block.getBlockData() instanceof Bisected bisected
                && bisected.getHalf() == Bisected.Half.TOP) {
            Block below = block.getRelative(BlockFace.DOWN);
            if (below.getBlockData() instanceof Door) return below;
        }
        return block;
    }

    private boolean isManualBreachTarget(Material type) {
        return type == Material.IRON_DOOR || Tag.DOORS.isTagged(type)
                || Tag.FENCE_GATES.isTagged(type) || Tag.TRAPDOORS.isTagged(type)
                || type == Material.IRON_BARS || Tag.WALLS.isTagged(type);
    }

    private boolean isDismantleTool(ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return false;
        String name = stack.getType().name();
        return name.endsWith("_AXE") || name.endsWith("_PICKAXE");
    }

    private boolean isRamItem(ItemStack item) {
        return item != null && item.hasItemMeta()
                && ID_BATTERING_RAM.equals(item.getItemMeta().getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING));
    }

    private ActiveRollingRam findRamByInteraction(Entity entity) {
        if (entity == null) return null;
        UUID ramId = interactionToRam.get(entity.getUniqueId());
        if (ramId == null) {
            String raw = entity.getPersistentDataContainer().get(keys.ramId, PersistentDataType.STRING);
            if (raw != null) {
                try { ramId = UUID.fromString(raw); } catch (IllegalArgumentException ignored) { return null; }
            }
        }
        return ramId != null ? activeRams.get(ramId) : null;
    }

    private void sendCrewActionBars(ActiveRollingRam ram, List<Player> pushers, Player driver) {
        double absSpeed = Math.abs(ram.forwardSpeed);
        if (absSpeed < 0.02 && pushers.isEmpty() && driver == null) return;
        long now = System.currentTimeMillis();
        if (now < ram.lastStatusActionBarAt + 350L) return;
        ram.lastStatusActionBarAt = now;

        Component msg = Component.text("⚒ Таран ", NamedTextColor.GOLD)
                .append(Component.text(String.format(Locale.US, "| Швидкість: %.2f м/т ", absSpeed),
                        absSpeed > 0.34 ? NamedTextColor.RED : NamedTextColor.YELLOW))
                .append(Component.text("| Екіпаж: " + ram.lastCrewCount + "/" + MAX_CREW, NamedTextColor.AQUA));
        Set<UUID> notified = new HashSet<>();
        for (Player p : pushers) {
            if (notified.add(p.getUniqueId())) p.sendActionBar(msg);
        }
        if (driver != null && notified.add(driver.getUniqueId())) driver.sendActionBar(msg);
    }

    private void notifyCrew(ActiveRollingRam ram, List<Player> pushers, String text, NamedTextColor color, boolean actionBar) {
        long now = System.currentTimeMillis();
        if (now - ram.lastMessageAt < 1150L) return;
        ram.lastMessageAt = now;
        Component msg = Component.text(text, color);
        Set<UUID> sent = new HashSet<>();
        for (Player p : pushers) {
            if (sent.add(p.getUniqueId())) {
                if (actionBar) p.sendActionBar(msg); else p.sendMessage(msg);
            }
        }
        if (ram.driverUuid != null && sent.add(ram.driverUuid)) {
            Player driver = Bukkit.getPlayer(ram.driverUuid);
            if (driver != null) {
                if (actionBar) driver.sendActionBar(msg); else driver.sendMessage(msg);
            }
        }
    }

    private static List<RamPartSpec> buildModelSpecs() {
        List<RamPartSpec> parts = new ArrayList<>();
        float[][] wheelCoords = {{0.76f, 0.72f}, {-0.76f, 0.72f}, {0.76f, -0.72f}, {-0.76f, -0.72f}};
        for (float[] wc : wheelCoords) {
            parts.add(new RamPartSpec(Material.POLISHED_BLACKSTONE, PartRole.WHEEL, wc[0], 0.34f, wc[1], 0.18f, 0.68f, 0.68f, 0f, null));
            parts.add(new RamPartSpec(Material.IRON_BLOCK, PartRole.WHEEL, wc[0] > 0 ? wc[0] + 0.02f : wc[0] - 0.02f, 0.34f, wc[1], 0.21f, 0.22f, 0.22f, 0f, null));
        }
        parts.add(new RamPartSpec(Material.DARK_OAK_LOG, PartRole.FRAME, 0f, 0.34f, 0.72f, 1.66f, 0.16f, 0.16f, 0f, Axis.X));
        parts.add(new RamPartSpec(Material.DARK_OAK_LOG, PartRole.FRAME, 0f, 0.34f, -0.72f, 1.66f, 0.16f, 0.16f, 0f, Axis.X));
        parts.add(new RamPartSpec(Material.SPRUCE_PLANKS, PartRole.FRAME, 0.62f, 0.48f, 0f, 0.18f, 0.20f, 2.05f, 0f, null));
        parts.add(new RamPartSpec(Material.SPRUCE_PLANKS, PartRole.FRAME, -0.62f, 0.48f, 0f, 0.18f, 0.20f, 2.05f, 0f, null));
        parts.add(new RamPartSpec(Material.DARK_OAK_LOG, PartRole.FRAME, 0f, 0.92f, -0.96f, 1.44f, 0.16f, 0.16f, 0f, Axis.X));
        parts.add(new RamPartSpec(Material.DARK_OAK_LOG, PartRole.FRAME, 0.46f, 1.18f, 0.68f, 0.16f, 1.38f, 0.16f, 0.30f, Axis.Y));
        parts.add(new RamPartSpec(Material.DARK_OAK_LOG, PartRole.FRAME, -0.46f, 1.18f, 0.68f, 0.16f, 1.38f, 0.16f, -0.30f, Axis.Y));
        parts.add(new RamPartSpec(Material.DARK_OAK_LOG, PartRole.FRAME, 0.46f, 1.18f, -0.68f, 0.16f, 1.38f, 0.16f, 0.30f, Axis.Y));
        parts.add(new RamPartSpec(Material.DARK_OAK_LOG, PartRole.FRAME, -0.46f, 1.18f, -0.68f, 0.16f, 1.38f, 0.16f, -0.30f, Axis.Y));
        parts.add(new RamPartSpec(Material.DARK_OAK_LOG, PartRole.FRAME, 0f, 1.88f, 0f, 0.22f, 0.22f, 2.34f, 0f, Axis.Z));
        parts.add(new RamPartSpec(Material.SPRUCE_PLANKS, PartRole.FRAME, 0.42f, 1.62f, 0f, 0.96f, 0.12f, 2.28f, -0.56f, null));
        parts.add(new RamPartSpec(Material.SPRUCE_PLANKS, PartRole.FRAME, -0.42f, 1.62f, 0f, 0.96f, 0.12f, 2.28f, 0.56f, null));
        parts.add(new RamPartSpec(Material.DARK_OAK_SLAB, PartRole.FRAME, 0f, 1.98f, 0f, 0.36f, 0.10f, 2.30f, 0f, null));
        parts.add(new RamPartSpec(Material.DARK_OAK_LOG, PartRole.RAM_BEAM, 0f, 1.04f, 0.12f, 0.42f, 0.42f, 2.30f, 0f, Axis.Z));
        parts.add(new RamPartSpec(Material.IRON_BLOCK, PartRole.RAM_BEAM, 0f, 1.04f, -0.45f, 0.46f, 0.46f, 0.14f, 0f, null));
        parts.add(new RamPartSpec(Material.IRON_BLOCK, PartRole.RAM_BEAM, 0f, 1.04f, 0.60f, 0.46f, 0.46f, 0.14f, 0f, null));
        parts.add(new RamPartSpec(Material.IRON_BLOCK, PartRole.RAM_BEAM, 0f, 1.04f, 1.38f, 0.50f, 0.48f, 0.38f, 0f, null));
        parts.add(new RamPartSpec(Material.IRON_BLOCK, PartRole.RAM_BEAM, 0f, 1.04f, 1.64f, 0.34f, 0.32f, 0.24f, 0f, null));
        parts.add(new RamPartSpec(Material.CHAIN, PartRole.RAM_BEAM, 0f, 1.50f, 0.60f, 0.22f, 0.62f, 0.22f, 0f, Axis.Y));
        parts.add(new RamPartSpec(Material.CHAIN, PartRole.RAM_BEAM, 0f, 1.50f, -0.45f, 0.22f, 0.62f, 0.22f, 0f, Axis.Y));
        return List.copyOf(parts);
    }

    private static boolean isChunkLoaded(World world, double x, double z) {
        return world.isChunkLoaded(((int) Math.floor(x)) >> 4, ((int) Math.floor(z)) >> 4);
    }

    private static long packBlockPos(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (long) (y & 0xFFF);
    }

    private static float normalizeYaw(float yaw) {
        float y = yaw % 360.0f;
        if (y >= 180.0f) y -= 360.0f;
        if (y < -180.0f) y += 360.0f;
        return y;
    }

    private static float wrapDegrees(float deg) {
        return normalizeYaw(deg);
    }

    private enum PartRole { WHEEL, FRAME, RAM_BEAM }

    private record RamPartSpec(Material material, PartRole role, float cx, float cy, float cz,
                               float sx, float sy, float sz, float tiltZ, Axis axis) {}

    public static final class ActiveRollingRam {
        private final UUID ramId;
        private final UUID worldId;
        private final String worldName;
        private double x, y, z;
        private float yaw;
        private double forwardSpeed = 0.0;
        private double verticalVelocity = 0.0;
        private float wheelAngle = 0.0f;
        private float slopePitchRad = 0.0f;
        private int brakeHoldTicks = 0;
        private int reboundTicks = 0;
        private int impactShakeTicks = 0;
        private int lastCrewCount = 0;
        private UUID driverUuid = null;
        private long lastMessageAt = 0L;
        private long lastStatusActionBarAt = 0L;
        private final List<UUID> partEntityIds = new ArrayList<>();
        private final Map<UUID, Long> entityHitCooldowns = new HashMap<>();
        private UUID interactionId;
        private UUID hologramId;

        private ActiveRollingRam(UUID ramId, UUID worldId, String worldName, double x, double y, double z, float yaw) {
            this.ramId = ramId;
            this.worldId = worldId;
            this.worldName = worldName;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
        }

        private Location getCenterLocation(World world) {
            return new Location(world, x, y, z, yaw, 0f);
        }

        private double distanceSquared(double ox, double oy, double oz) {
            double dx = x - ox, dy = y - oy, dz = z - oz;
            return dx * dx + dy * dy + dz * dz;
        }
    }
}
