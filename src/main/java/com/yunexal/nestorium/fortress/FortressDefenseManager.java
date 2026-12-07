package com.yunexal.nestorium.fortress;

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
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.FaceAttachable;
import org.bukkit.block.data.MultipleFacing;
import org.bukkit.block.data.Powerable;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.entity.Raider;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Manages medieval fortress defense contraptions:
 * <ul>
 *     <li><b>Boiling Pitch Cauldrons (Казан з Киплячою Смолою)</b>: Wall-mounted cauldrons filled with boiling pitch
 *     that pour a cascading torrent of burning tar down the exterior wall when triggered by a lever or shift-interaction.</li>
 *     <li><b>Castle Portcullis / Gatehouse (Підйомна Замкова Герса)</b>: Smoothly animated vertical gates constructed
 *     from iron bars or heavy timber fences under chains/lintels, raised and lowered step-by-step via levers.</li>
 *     <li><b>Defensive Moat Spikes (Загострені Оборонні Кілки)</b>: Impaling trench obstacles that devastate sprinting
 *     infantry, undead hordes, and cavalry mounts while allowing sneaking defenders to pass unharmed.</li>
 * </ul>
 */
public class FortressDefenseManager implements Listener {

    public static final String ITEM_PITCH_BUCKET = "pitch_bucket";
    public static final String ITEM_MOAT_SPIKES = "moat_spikes";

    private static final int PITCH_POUR_DURATION_TICKS = 120; // 6 seconds
    private static final int PITCH_MAX_DROP_BLOCKS = 12;
    private static final double PITCH_INITIAL_DAMAGE = 6.0;
    private static final double PITCH_DOT_DAMAGE_PER_SEC = 2.5;
    private static final int PITCH_FIRE_TICKS = 160;
    private static final int PORTCULLIS_STEP_TICKS = 12;

    private static final BlockFace[] HORIZONTAL_FACES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private static final Set<Material> PORTCULLIS_MATERIALS = EnumSet.of(
            Material.IRON_BARS,
            Material.OAK_FENCE,
            Material.SPRUCE_FENCE,
            Material.DARK_OAK_FENCE,
            Material.MANGROVE_FENCE,
            Material.CRIMSON_FENCE,
            Material.WARPED_FENCE
    );

    private static final Set<Material> LINTEL_MATERIALS = EnumSet.of(
            Material.CHAIN,
            Material.IRON_BLOCK,
            Material.STONE_BRICKS,
            Material.MOSSY_STONE_BRICKS,
            Material.CRACKED_STONE_BRICKS,
            Material.CHISELED_STONE_BRICKS,
            Material.DEEPSLATE_BRICKS,
            Material.CRACKED_DEEPSLATE_BRICKS,
            Material.POLISHED_DEEPSLATE,
            Material.COBBLESTONE,
            Material.MOSSY_COBBLESTONE
    );

    private final JavaPlugin plugin;
    private final NestoriumKeys keys;

    private final NamespacedKey pitchBucketRecipeKey;
    private final NamespacedKey moatSpikesRecipeKey;

    private final Map<BlockKey, PitchCauldronState> pitchCauldrons = new HashMap<>();
    private final Map<BlockKey, ActivePitchPour> activePitchPours = new HashMap<>();
    private final Map<BlockKey, Long> temporaryFireBlocks = new HashMap<>();

    private final Map<String, PortcullisGate> knownPortcullises = new HashMap<>();
    private final Map<String, BukkitTask> activePortcullisTasks = new HashMap<>();

    private final Set<BlockKey> customMoatSpikeBlocks = new HashSet<>();
    private final Map<UUID, Long> spikeDamageCooldowns = new HashMap<>();

    private BukkitTask defenseTickTask;
    private int tickCounter = 0;

    public FortressDefenseManager(JavaPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
        this.pitchBucketRecipeKey = new NamespacedKey(plugin, "recipe_pitch_bucket");
        this.moatSpikesRecipeKey = new NamespacedKey(plugin, "recipe_moat_spikes");
    }

    public void start() {
        registerRecipes();
        if (defenseTickTask != null) {
            defenseTickTask.cancel();
        }
        defenseTickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tickFortressDefenses, 5L, 5L);
    }

    public void shutdown() {
        if (defenseTickTask != null) {
            defenseTickTask.cancel();
            defenseTickTask = null;
        }
        for (BukkitTask task : activePortcullisTasks.values()) {
            if (task != null) {
                task.cancel();
            }
        }
        activePortcullisTasks.clear();

        // Extinguish any temporary pitch fire blocks
        for (BlockKey fireKey : new ArrayList<>(temporaryFireBlocks.keySet())) {
            Block block = fireKey.toBlock();
            if (block != null && block.getType() == Material.FIRE) {
                block.setType(Material.AIR, false);
            }
        }
        temporaryFireBlocks.clear();
        activePitchPours.clear();

        Bukkit.removeRecipe(pitchBucketRecipeKey);
        Bukkit.removeRecipe(moatSpikesRecipeKey);
    }

    private void registerRecipes() {
        Bukkit.removeRecipe(pitchBucketRecipeKey);
        Bukkit.removeRecipe(moatSpikesRecipeKey);

        ItemStack pitchBucket = createItem(ITEM_PITCH_BUCKET, 1);
        if (pitchBucket != null) {
            ShapedRecipe pitchRecipe = new ShapedRecipe(pitchBucketRecipeKey, pitchBucket);
            pitchRecipe.shape("CM", "LC");
            pitchRecipe.setIngredient('C', Material.COAL_BLOCK);
            pitchRecipe.setIngredient('M', Material.MAGMA_CREAM);
            pitchRecipe.setIngredient('L', Material.LAVA_BUCKET);
            Bukkit.addRecipe(pitchRecipe);
        }

        ItemStack moatSpikes = createItem(ITEM_MOAT_SPIKES, 4);
        if (moatSpikes != null) {
            ShapedRecipe spikesRecipe = new ShapedRecipe(moatSpikesRecipeKey, moatSpikes);
            spikesRecipe.shape(" I ", "IDI", "O O");
            spikesRecipe.setIngredient('I', Material.IRON_INGOT);
            spikesRecipe.setIngredient('D', Material.POINTED_DRIPSTONE);
            spikesRecipe.setIngredient('O', Material.OAK_LOG);
            Bukkit.addRecipe(spikesRecipe);
        }
    }

    public ItemStack createItem(String id, int amount) {
        if (id == null) {
            return null;
        }
        int safeAmount = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case ITEM_PITCH_BUCKET -> createPitchBucket(safeAmount);
            case ITEM_MOAT_SPIKES -> createMoatSpikes(safeAmount);
            default -> null;
        };
    }

    public Set<String> getCustomItemIds() {
        return Set.of(ITEM_PITCH_BUCKET, ITEM_MOAT_SPIKES);
    }

    private ItemStack createPitchBucket(int amount) {
        ItemStack item = new ItemStack(Material.LAVA_BUCKET, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Відро Киплячої Смоли", NamedTextColor.GOLD)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            List<Component> lore = List.of(
                    Component.text("Густа кам'яновугільна смола з магмою,", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("розігріта до пекельної температури.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.empty(),
                    Component.text("▸ ПКМ по Казану на мурі: ", NamedTextColor.DARK_GRAY)
                            .append(Component.text("Зарядити Казан Смолою (3 заряди)", NamedTextColor.YELLOW))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("▸ Важіль або Shift+ПКМ по Казану: ", NamedTextColor.DARK_GRAY)
                            .append(Component.text("Вилити потік смоли на 12 блоків униз", NamedTextColor.RED))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("▸ Ефект: ", NamedTextColor.DARK_GRAY)
                            .append(Component.text("6.0 + 2.5/с опіків, Сповільнення III та Полум'я", NamedTextColor.GOLD))
                            .decoration(TextDecoration.ITALIC, false)
            );
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ITEM_PITCH_BUCKET);
            item.setItemMeta(meta);
        }
        return item;
    }

    private ItemStack createMoatSpikes(int amount) {
        ItemStack item = new ItemStack(Material.POINTED_DRIPSTONE, amount);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text("Загострені Оборонні Кілки", NamedTextColor.RED)
                    .decoration(TextDecoration.ITALIC, false)
                    .decoration(TextDecoration.BOLD, true));
            List<Component> lore = List.of(
                    Component.text("Важкі дубові палі, окуті сталлю", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("для встановлення у замкових ровах.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false),
                    Component.empty(),
                    Component.text("▸ Проти піхоти на бігу, зомбі та кінноти: ", NamedTextColor.DARK_GRAY)
                            .append(Component.text("+60% пробивної шкоди + Кровотеча", NamedTextColor.RED))
                            .decoration(TextDecoration.ITALIC, false),
                    Component.text("▸ Крадіжка (Shift): ", NamedTextColor.DARK_GRAY)
                            .append(Component.text("Обережний прохід без додаткової шкоди", NamedTextColor.GREEN))
                            .decoration(TextDecoration.ITALIC, false)
            );
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            meta.getPersistentDataContainer().set(keys.itemId, PersistentDataType.STRING, ITEM_MOAT_SPIKES);
            item.setItemMeta(meta);
        }
        return item;
    }

    public boolean isCustomItem(ItemStack stack, String expectedId) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return false;
        }
        String found = meta.getPersistentDataContainer().get(keys.itemId, PersistentDataType.STRING);
        return expectedId.equals(found);
    }

    // =========================================================================
    // REPEATING TICK TASK: BOILING PITCH CAULDRONS, POURS & MOAT SPIKES
    // =========================================================================

    private void tickFortressDefenses() {
        tickCounter += 5;

        // 1. Ambient smoke & lava bubbles on primed Boiling Pitch Cauldrons
        Iterator<Map.Entry<BlockKey, PitchCauldronState>> cauldronIt = pitchCauldrons.entrySet().iterator();
        while (cauldronIt.hasNext()) {
            Map.Entry<BlockKey, PitchCauldronState> entry = cauldronIt.next();
            Block block = entry.getKey().toBlock();
            if (block == null || !isCauldronMaterial(block.getType())) {
                cauldronIt.remove();
                continue;
            }
            PitchCauldronState state = entry.getValue();
            if (state.charges <= 0) {
                cauldronIt.remove();
                continue;
            }
            if (tickCounter % 10 == 0) {
                World world = block.getWorld();
                Location center = block.getLocation().add(0.5, 0.95, 0.5);
                world.spawnParticle(Particle.LARGE_SMOKE, center, 2, 0.18, 0.08, 0.18, 0.01);
                world.spawnParticle(Particle.SMOKE, center, 4, 0.22, 0.1, 0.22, 0.015);
                if (ThreadLocalRandom.current().nextInt(3) == 0) {
                    world.spawnParticle(Particle.LAVA, center, 1, 0.1, 0.05, 0.1, 0.0);
                    world.playSound(center, Sound.BLOCK_LAVA_POP, 0.35f, 0.65f);
                }
            }
        }

        // 2. Active Boiling Pitch Pours cascading down castle walls
        Iterator<Map.Entry<BlockKey, ActivePitchPour>> pourIt = activePitchPours.entrySet().iterator();
        while (pourIt.hasNext()) {
            Map.Entry<BlockKey, ActivePitchPour> entry = pourIt.next();
            ActivePitchPour pour = entry.getValue();
            pour.remainingTicks -= 5;
            if (pour.remainingTicks <= 0) {
                pourIt.remove();
                continue;
            }
            tickSinglePitchPour(pour);
        }

        // 3. Clean up expired temporary fire blocks at the foot of castle walls
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<BlockKey, Long>> fireIt = temporaryFireBlocks.entrySet().iterator();
        while (fireIt.hasNext()) {
            Map.Entry<BlockKey, Long> entry = fireIt.next();
            if (now >= entry.getValue()) {
                Block block = entry.getKey().toBlock();
                if (block != null && block.getType() == Material.FIRE) {
                    block.setType(Material.AIR, false);
                    block.getWorld().spawnParticle(
                            Particle.LARGE_SMOKE,
                            block.getLocation().add(0.5, 0.3, 0.5),
                            6, 0.25, 0.2, 0.25, 0.02
                    );
                }
                fireIt.remove();
            }
        }

        // 4. Check non-player entities (zombies, raiders, cavalry mounts) moving across moat spikes
        if (tickCounter % 10 == 0) {
            tickMoatSpikesForEntities();
        }
    }

    private void tickSinglePitchPour(ActivePitchPour pour) {
        Block cauldronBlock = pour.cauldronKey.toBlock();
        if (cauldronBlock == null) {
            return;
        }
        World world = cauldronBlock.getWorld();
        Block startBlock = cauldronBlock.getRelative(pour.pourFace);

        BlockData coalBlockData = Material.COAL_BLOCK.createBlockData();
        List<Location> streamCenters = new ArrayList<>();
        Block footBlock = null;

        for (int drop = 0; drop < PITCH_MAX_DROP_BLOCKS; drop++) {
            Block current = startBlock.getRelative(0, -drop, 0);
            if (!current.isPassable() && current.getType() != Material.FIRE) {
                footBlock = current.getRelative(BlockFace.UP);
                break;
            }
            Location loc = current.getLocation().add(0.5, 0.5, 0.5);
            streamCenters.add(loc);

            // Cascading black tar & burning pitch visuals
            world.spawnParticle(Particle.LARGE_SMOKE, loc, 4, 0.25, 0.35, 0.25, 0.02);
            world.spawnParticle(Particle.FLAME, loc, 3, 0.22, 0.35, 0.22, 0.02);
            world.spawnParticle(Particle.BLOCK, loc, 6, 0.25, 0.35, 0.25, 0.08, coalBlockData);
            if (drop % 2 == 0) {
                world.spawnParticle(Particle.LAVA, loc, 1, 0.15, 0.2, 0.15, 0.0);
            }
            footBlock = current;
        }

        if (tickCounter % 15 == 0) {
            world.playSound(startBlock.getLocation(), Sound.BLOCK_LAVA_EXTINGUISH, 0.85f, 0.55f);
            world.playSound(startBlock.getLocation(), Sound.BLOCK_FIRE_AMBIENT, 1.1f, 0.7f);
        }

        // Ignite temporary fire blocks at the foot of the castle wall
        if (footBlock != null) {
            igniteTemporaryFootFires(footBlock);
        }

        // Apply scalding fire & tar damage to entities caught in the stream
        Set<UUID> hitThisTick = new HashSet<>();
        boolean applyDotThisTick = (pour.remainingTicks % 20 == 0);

        for (Location streamLoc : streamCenters) {
            Collection<LivingEntity> nearby = world.getNearbyLivingEntities(streamLoc, 1.35, 1.0, 1.35);
            for (LivingEntity entity : nearby) {
                if (entity.isDead() || !hitThisTick.add(entity.getUniqueId())) {
                    continue;
                }
                if (entity instanceof Player player && NestoriumKeys.isOwner(player) && player.getGameMode() == GameMode.CREATIVE) {
                    continue;
                }

                boolean firstContact = pour.initiallyScorchedEntities.add(entity.getUniqueId());
                if (firstContact) {
                    entity.damage(PITCH_INITIAL_DAMAGE);
                    world.playSound(entity.getLocation(), Sound.ENTITY_GENERIC_BURN, 1.2f, 0.65f);
                    if (entity instanceof Player victim) {
                        victim.sendActionBar(Component.text("🔥 Вас облито Киплячою Смолою з муру! (-6.0 HP, Сповільнення III)", NamedTextColor.RED));
                    }
                } else if (applyDotThisTick) {
                    entity.damage(PITCH_DOT_DAMAGE_PER_SEC);
                    world.playSound(entity.getLocation(), Sound.ENTITY_GENERIC_BURN, 0.9f, 0.75f);
                }

                entity.setFireTicks(Math.max(entity.getFireTicks(), PITCH_FIRE_TICKS));
                entity.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 90, 2, false, true, true));

                world.spawnParticle(Particle.LAVA, entity.getLocation().add(0.0, 1.0, 0.0), 4, 0.3, 0.4, 0.3, 0.0);
                world.spawnParticle(Particle.LARGE_SMOKE, entity.getLocation().add(0.0, 1.0, 0.0), 6, 0.3, 0.5, 0.3, 0.02);
            }
        }
    }

    private void igniteTemporaryFootFires(Block centerFoot) {
        long expireAt = System.currentTimeMillis() + 5500L;
        Block[] candidates = {
                centerFoot,
                centerFoot.getRelative(BlockFace.NORTH),
                centerFoot.getRelative(BlockFace.SOUTH),
                centerFoot.getRelative(BlockFace.EAST),
                centerFoot.getRelative(BlockFace.WEST)
        };
        for (int i = 0; i < candidates.length; i++) {
            Block target = candidates[i];
            if (i > 0 && ThreadLocalRandom.current().nextInt(3) != 0) {
                continue;
            }
            if (target.getType().isAir() && target.getRelative(BlockFace.DOWN).getType().isSolid()) {
                target.setType(Material.FIRE, false);
                temporaryFireBlocks.put(BlockKey.of(target), expireAt);
            }
        }
    }

    // =========================================================================
    // BOILING PITCH CAULDRON & LEVER / GATEHOUSE INTERACTIONS
    // =========================================================================

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        Player player = event.getPlayer();
        ItemStack handItem = player.getInventory().getItem(event.getHand());
        if (isCustomItem(handItem, ITEM_PITCH_BUCKET)) {
            // Prevent pouring raw vanilla lava from the custom pitch bucket; must be loaded into a Cauldron
            event.setCancelled(true);
            Block clicked = event.getBlockClicked();
            if (isCauldronMaterial(clicked.getType())) {
                primePitchCauldron(player, event.getHand(), handItem, clicked);
            } else {
                player.sendActionBar(Component.text("⚗ Залийте Киплячу Смолу у Казан на оборонному мурі!", NamedTextColor.GOLD));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Block clicked = event.getClickedBlock();
        if (clicked == null) {
            return;
        }
        Player player = event.getPlayer();
        ItemStack handItem = player.getInventory().getItemInMainHand();

        // 1. Filling a Cauldron with a Pitch Bucket
        if (isCauldronMaterial(clicked.getType()) && isCustomItem(handItem, ITEM_PITCH_BUCKET)) {
            event.setCancelled(true);
            primePitchCauldron(player, EquipmentSlot.HAND, handItem, clicked);
            return;
        }

        // 2. Shift + Right-Click Cauldron with empty hand or stick to pour Boiling Pitch
        if (isCauldronMaterial(clicked.getType()) && player.isSneaking()
                && (handItem.getType().isAir() || handItem.getType() == Material.STICK)) {
            BlockKey cauldronKey = BlockKey.of(clicked);
            if (pitchCauldrons.containsKey(cauldronKey)) {
                event.setCancelled(true);
                BlockFace preferredFace = player.getFacing();
                triggerPitchCauldronPour(clicked, player, preferredFace);
                return;
            }
        }

        // 3. Toggling a Lever -> Check nearby Boiling Pitch Cauldrons AND Portcullis Gatehouse
        if (clicked.getType() == Material.LEVER) {
            handleLeverToggle(player, clicked);
        }
    }

    private void primePitchCauldron(Player player, EquipmentSlot hand, ItemStack pitchBucket, Block cauldronBlock) {
        cauldronBlock.setType(Material.LAVA_CAULDRON, true);
        BlockKey key = BlockKey.of(cauldronBlock);
        int maxCharges = NestoriumKeys.isOwner(player) ? 99 : 3;
        pitchCauldrons.put(key, new PitchCauldronState(maxCharges, player.getUniqueId()));

        if (player.getGameMode() != GameMode.CREATIVE && !NestoriumKeys.isOwner(player)) {
            if (pitchBucket.getAmount() > 1) {
                pitchBucket.setAmount(pitchBucket.getAmount() - 1);
                player.getInventory().addItem(new ItemStack(Material.BUCKET));
            } else {
                player.getInventory().setItem(hand, new ItemStack(Material.BUCKET));
            }
        }

        Location loc = cauldronBlock.getLocation().add(0.5, 0.9, 0.5);
        World world = cauldronBlock.getWorld();
        world.playSound(loc, Sound.ITEM_BUCKET_EMPTY_LAVA, 1.1f, 0.7f);
        world.playSound(loc, Sound.BLOCK_LAVA_POP, 1.0f, 0.6f);
        world.spawnParticle(Particle.LARGE_SMOKE, loc, 16, 0.25, 0.2, 0.25, 0.03);
        world.spawnParticle(Particle.LAVA, loc, 8, 0.2, 0.15, 0.2, 0.0);

        player.sendActionBar(Component.text("🔥 Казан з Киплячою Смолою заряджено! (Натисніть важіль або Shift+ПКМ)", NamedTextColor.GOLD));
    }

    private boolean triggerPitchCauldronPour(Block cauldronBlock, Player actor, BlockFace fallbackFace) {
        BlockKey key = BlockKey.of(cauldronBlock);
        PitchCauldronState state = pitchCauldrons.get(key);
        if (state == null || state.charges <= 0) {
            return false;
        }
        if (activePitchPours.containsKey(key)) {
            if (actor != null) {
                actor.sendActionBar(Component.text("⏳ Кипляча смола вже ллється з цього казана!", NamedTextColor.YELLOW));
            }
            return true;
        }

        BlockFace pourFace = findBestExteriorWallFace(cauldronBlock, fallbackFace);
        if (pourFace == null) {
            if (actor != null) {
                actor.sendActionBar(Component.text("⚠ Немає вільного краю муру поруч із казаном для зливу смоли!", NamedTextColor.RED));
            }
            return false;
        }

        if (actor == null || !NestoriumKeys.isOwner(actor)) {
            state.charges--;
        }
        if (state.charges <= 0) {
            pitchCauldrons.remove(key);
            cauldronBlock.setType(Material.CAULDRON, true);
        }

        ActivePitchPour pour = new ActivePitchPour(key, pourFace, PITCH_POUR_DURATION_TICKS);
        activePitchPours.put(key, pour);
        tickSinglePitchPour(pour);

        Location loc = cauldronBlock.getLocation().add(0.5, 0.8, 0.5);
        World world = cauldronBlock.getWorld();
        world.playSound(loc, Sound.ITEM_BUCKET_EMPTY_LAVA, 1.4f, 0.55f);
        world.playSound(loc, Sound.ENTITY_BLAZE_SHOOT, 1.1f, 0.6f);
        world.playSound(loc, Sound.BLOCK_IRON_TRAPDOOR_OPEN, 1.0f, 0.7f);

        if (actor != null) {
            actor.sendActionBar(Component.text("🔥 Потік Киплячої Смоли скинуто з муру! (Залишилось зарядів: "
                    + Math.max(0, state.charges) + ")", NamedTextColor.GOLD));
        }
        return true;
    }

    private BlockFace findBestExteriorWallFace(Block cauldronBlock, BlockFace fallbackFace) {
        BlockFace bestFace = null;
        int deepestDrop = 0;

        for (BlockFace face : HORIZONTAL_FACES) {
            Block adjacent = cauldronBlock.getRelative(face);
            if (!adjacent.isPassable() && adjacent.getType() != Material.FIRE) {
                continue;
            }
            int drop = 0;
            for (int d = 0; d < PITCH_MAX_DROP_BLOCKS; d++) {
                Block check = adjacent.getRelative(0, -d, 0);
                if (check.isPassable() || check.getType() == Material.FIRE) {
                    drop++;
                } else {
                    break;
                }
            }
            if (drop > deepestDrop || (drop == deepestDrop && face == fallbackFace && drop > 0)) {
                deepestDrop = drop;
                bestFace = face;
            }
        }
        return bestFace;
    }

    private boolean isCauldronMaterial(Material type) {
        return type == Material.CAULDRON
                || type == Material.LAVA_CAULDRON
                || type == Material.WATER_CAULDRON
                || type == Material.POWDER_SNOW_CAULDRON;
    }

    // =========================================================================
    // WORKING CASTLE PORTCULLIS / GATEHOUSE (ПІДЙОМНА ЗАМКОВА ГЕРСА)
    // =========================================================================

    private void handleLeverToggle(Player player, Block leverBlock) {
        BlockData data = leverBlock.getBlockData();
        if (!(data instanceof Powerable powerable)) {
            return;
        }
        // In PlayerInteractEvent BEFORE vanilla toggle completes, isPowered() is the OLD state,
        // so the NEW state after flipping the lever is !powerable.isPowered().
        boolean newPoweredState = !powerable.isPowered();
        Block attachedBlock = getAttachedBlock(leverBlock);

        // 1. Check for Boiling Pitch Cauldrons within 1 block of the lever or its attached block
        List<Block> cauldronOrigins = attachedBlock != null
                ? List.of(leverBlock, attachedBlock)
                : List.of(leverBlock);

        Set<BlockKey> triggeredCauldrons = new HashSet<>();
        for (Block origin : cauldronOrigins) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        Block candidate = origin.getRelative(dx, dy, dz);
                        BlockKey cKey = BlockKey.of(candidate);
                        if (pitchCauldrons.containsKey(cKey) && triggeredCauldrons.add(cKey)) {
                            triggerPitchCauldronPour(candidate, player, player.getFacing());
                        }
                    }
                }
            }
        }

        // 2. Scan within 2 blocks of the lever's attached block (or lever itself) for a Portcullis Gatehouse
        Block searchCenter = attachedBlock != null ? attachedBlock : leverBlock;
        PortcullisGate gate = findOrDetectPortcullis(searchCenter, leverBlock);
        if (gate != null) {
            animatePortcullis(gate, newPoweredState, player);
        }
    }

    private Block getAttachedBlock(Block leverBlock) {
        BlockData data = leverBlock.getBlockData();
        if (data instanceof FaceAttachable attachable && data instanceof Directional directional) {
            return switch (attachable.getAttachedFace()) {
                case FLOOR -> leverBlock.getRelative(BlockFace.DOWN);
                case CEILING -> leverBlock.getRelative(BlockFace.UP);
                case WALL -> leverBlock.getRelative(directional.getFacing().getOppositeFace());
            };
        }
        return leverBlock;
    }

    private PortcullisGate findOrDetectPortcullis(Block center, Block leverBlock) {
        // First check if any known portcullis is within 3 blocks of this lever/attached block
        for (PortcullisGate existing : knownPortcullises.values()) {
            if (existing.isNear(center, 3) || existing.isNear(leverBlock, 3)) {
                return existing;
            }
        }

        // Scan within 2 blocks of the attached block for a vertical gate grid of IRON_BARS or fences
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = -2; dy <= 2; dy++) {
                for (int dz = -2; dz <= 2; dz++) {
                    Block candidate = center.getRelative(dx, dy, dz);
                    if (PORTCULLIS_MATERIALS.contains(candidate.getType())) {
                        PortcullisGate detected = detectPortcullisFromSeed(candidate);
                        if (detected != null) {
                            knownPortcullises.put(detected.id, detected);
                            return detected;
                        }
                    }
                }
            }
        }
        return null;
    }

    private PortcullisGate detectPortcullisFromSeed(Block seed) {
        Material gateMaterial = seed.getType();
        World world = seed.getWorld();

        // Try both X-axis and Z-axis horizontal spans
        PortcullisGate xGate = tryDetectGateAlongAxis(world, seed, gateMaterial, true);
        PortcullisGate zGate = tryDetectGateAlongAxis(world, seed, gateMaterial, false);

        if (xGate != null && zGate != null) {
            return (xGate.width * xGate.fullHeight >= zGate.width * zGate.fullHeight) ? xGate : zGate;
        }
        return xGate != null ? xGate : zGate;
    }

    private PortcullisGate tryDetectGateAlongAxis(World world, Block seed, Material gateMaterial, boolean alongX) {
        int seedX = seed.getX();
        int seedY = seed.getY();
        int seedZ = seed.getZ();

        // Find top Y of contiguous gate bars in this column
        int topY = seedY;
        while (topY - seedY < 6 && isSameGateCategory(world.getBlockAt(seedX, topY + 1, seedZ).getType(), gateMaterial)) {
            topY++;
        }

        // Find bottom Y of contiguous gate bars in this column
        int bottomBarY = seedY;
        while (topY - (bottomBarY - 1) < 6 && isSameGateCategory(world.getBlockAt(seedX, bottomBarY - 1, seedZ).getType(), gateMaterial)) {
            bottomBarY--;
        }

        // Expand horizontally along the chosen axis at topY
        int minCoord = alongX ? seedX : seedZ;
        int maxCoord = minCoord;

        while ((maxCoord - (minCoord - 1) + 1) <= 7) {
            Block next = alongX
                    ? world.getBlockAt(minCoord - 1, topY, seedZ)
                    : world.getBlockAt(seedX, topY, minCoord - 1);
            if (isSameGateCategory(next.getType(), gateMaterial)) {
                minCoord--;
            } else {
                break;
            }
        }

        while (((maxCoord + 1) - minCoord + 1) <= 7) {
            Block next = alongX
                    ? world.getBlockAt(maxCoord + 1, topY, seedZ)
                    : world.getBlockAt(seedX, topY, maxCoord + 1);
            if (isSameGateCategory(next.getType(), gateMaterial)) {
                maxCoord++;
            } else {
                break;
            }
        }

        int width = maxCoord - minCoord + 1;
        if (width < 2 || width > 7) {
            return null;
        }

        // Verify lintel/chains at topY + 1 across the gate span
        boolean hasValidLintel = false;
        for (int c = minCoord; c <= maxCoord; c++) {
            Block above = alongX
                    ? world.getBlockAt(c, topY + 1, seedZ)
                    : world.getBlockAt(seedX, topY + 1, c);
            if (LINTEL_MATERIALS.contains(above.getType())) {
                hasValidLintel = true;
                break;
            }
        }
        if (!hasValidLintel) {
            return null;
        }

        // If the gate was already partially raised, check if there is a 1..3 block air gap below bottomBarY before solid floor
        int floorY = bottomBarY;
        int airRowsBelow = 0;
        while (airRowsBelow < 3 && (topY - (floorY - 1) + 1) <= 6) {
            boolean allAirAcrossRow = true;
            for (int c = minCoord; c <= maxCoord; c++) {
                Block below = alongX
                        ? world.getBlockAt(c, floorY - 1, seedZ)
                        : world.getBlockAt(seedX, floorY - 1, c);
                if (!below.getType().isAir()) {
                    allAirAcrossRow = false;
                    break;
                }
            }
            if (allAirAcrossRow) {
                floorY--;
                airRowsBelow++;
            } else {
                break;
            }
        }

        int fullHeight = topY - floorY + 1;
        int currentBarHeight = topY - bottomBarY + 1;
        if (fullHeight < 2 || fullHeight > 6) {
            return null;
        }

        // Verify all columns in [minCoord..maxCoord] and [bottomBarY..topY] contain matching gate material
        for (int y = bottomBarY; y <= topY; y++) {
            for (int c = minCoord; c <= maxCoord; c++) {
                Block b = alongX ? world.getBlockAt(c, y, seedZ) : world.getBlockAt(seedX, y, c);
                if (!isSameGateCategory(b.getType(), gateMaterial)) {
                    return null;
                }
            }
        }

        // Target raised opening at the bottom: 2 to 3 blocks (leaving at least 1 top row under the chains)
        int maxWalkthroughRows = Math.min(3, Math.max(1, fullHeight - 1));
        int currentBottomY = bottomBarY;

        String id = world.getUID() + ":" + (alongX ? "X" : "Z") + ":" + minCoord + ":" + maxCoord + ":" + floorY + ":" + topY + ":" + (alongX ? seedZ : seedX);
        return new PortcullisGate(
                id,
                world.getUID(),
                gateMaterial,
                alongX,
                minCoord,
                maxCoord,
                alongX ? seedZ : seedX,
                floorY,
                topY,
                currentBottomY,
                width,
                fullHeight,
                maxWalkthroughRows
        );
    }

    private boolean isSameGateCategory(Material candidate, Material reference) {
        if (candidate == reference) {
            return true;
        }
        return PORTCULLIS_MATERIALS.contains(candidate) && PORTCULLIS_MATERIALS.contains(reference);
    }

    private void animatePortcullis(PortcullisGate gate, boolean raiseGate, Player actor) {
        BukkitTask existingTask = activePortcullisTasks.remove(gate.id);
        if (existingTask != null) {
            existingTask.cancel();
        }

        int targetBottomY = raiseGate
                ? Math.min(gate.topY, gate.floorY + gate.maxOpenRows)
                : gate.floorY;

        if (actor != null) {
            if (raiseGate) {
                actor.sendActionBar(Component.text("⛓ Підйомна Замкова Герса піднімається на ланцюгах...", NamedTextColor.GREEN));
            } else {
                actor.sendActionBar(Component.text("⛓ Підйомна Замкова Герса опускається, блокуючи браму!", NamedTextColor.GOLD));
            }
        }

        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            @Override
            public void run() {
                World world = Bukkit.getWorld(gate.worldUid);
                if (world == null) {
                    cancelSelf();
                    return;
                }

                if (raiseGate) {
                    if (gate.currentBottomY >= targetBottomY) {
                        playPortcullisLockSound(world, gate, true);
                        cancelSelf();
                        return;
                    }
                    // Pull the current bottom row upward into empty air
                    setPortcullisRow(world, gate, gate.currentBottomY, Material.AIR);
                    gate.currentBottomY++;
                    refreshPortcullisConnections(world, gate);
                    playPortcullisStepEffects(world, gate, gate.currentBottomY, true);

                    if (gate.currentBottomY >= targetBottomY) {
                        playPortcullisLockSound(world, gate, true);
                        cancelSelf();
                    }
                } else {
                    if (gate.currentBottomY <= targetBottomY) {
                        playPortcullisLockSound(world, gate, false);
                        cancelSelf();
                        return;
                    }
                    // Drop one row of IRON_BARS / fences downward
                    gate.currentBottomY--;
                    setPortcullisRow(world, gate, gate.currentBottomY, gate.gateMaterial);
                    refreshPortcullisConnections(world, gate);
                    playPortcullisStepEffects(world, gate, gate.currentBottomY, false);

                    if (gate.currentBottomY <= targetBottomY) {
                        playPortcullisLockSound(world, gate, false);
                        cancelSelf();
                    }
                }
            }

            private void cancelSelf() {
                BukkitTask removed = activePortcullisTasks.remove(gate.id);
                if (removed != null) {
                    removed.cancel();
                }
            }
        }, 2L, PORTCULLIS_STEP_TICKS);

        activePortcullisTasks.put(gate.id, task);
    }

    private void setPortcullisRow(World world, PortcullisGate gate, int y, Material material) {
        for (int c = gate.minCoord; c <= gate.maxCoord; c++) {
            Block block = gate.getBlockAt(world, c, y);
            if (material == Material.AIR) {
                if (PORTCULLIS_MATERIALS.contains(block.getType())) {
                    block.setType(Material.AIR, true);
                }
            } else {
                if (block.getType().isAir() || block.getType() == Material.FIRE || PORTCULLIS_MATERIALS.contains(block.getType())) {
                    block.setType(material, true);
                    applyHorizontalFenceConnections(block);
                }
            }
        }
    }

    private void refreshPortcullisConnections(World world, PortcullisGate gate) {
        for (int y = gate.currentBottomY; y <= gate.topY; y++) {
            for (int c = gate.minCoord; c <= gate.maxCoord; c++) {
                Block block = gate.getBlockAt(world, c, y);
                if (PORTCULLIS_MATERIALS.contains(block.getType())) {
                    applyHorizontalFenceConnections(block);
                }
            }
        }
    }

    private void applyHorizontalFenceConnections(Block block) {
        BlockData data = block.getBlockData();
        if (!(data instanceof MultipleFacing facing)) {
            return;
        }
        for (BlockFace face : HORIZONTAL_FACES) {
            if (!facing.getAllowedFaces().contains(face)) {
                continue;
            }
            Block neighbor = block.getRelative(face);
            boolean connect = neighbor.getType().isSolid() || PORTCULLIS_MATERIALS.contains(neighbor.getType());
            facing.setFace(face, connect);
        }
        block.setBlockData(facing, true);
    }

    private void playPortcullisStepEffects(World world, PortcullisGate gate, int rowY, boolean rising) {
        Location center = gate.getCenterLocation(world, rowY);
        world.playSound(center, Sound.BLOCK_CHAIN_PLACE, 1.35f, rising ? 0.85f : 0.65f);
        world.playSound(center, Sound.BLOCK_ANVIL_STEP, 1.15f, rising ? 0.75f : 0.55f);
        world.playSound(center, Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 1.0f, rising ? 0.9f : 0.6f);

        BlockData particleData = gate.gateMaterial.createBlockData();
        for (int c = gate.minCoord; c <= gate.maxCoord; c++) {
            Location barLoc = gate.getBlockAt(world, c, rowY).getLocation().add(0.5, 0.5, 0.5);
            world.spawnParticle(Particle.BLOCK, barLoc, 5, 0.2, 0.15, 0.2, 0.04, particleData);
            world.spawnParticle(Particle.CRIT, barLoc, 2, 0.15, 0.1, 0.15, 0.02);
        }
    }

    private void playPortcullisLockSound(World world, PortcullisGate gate, boolean raised) {
        Location center = gate.getCenterLocation(world, gate.currentBottomY);
        world.playSound(center, Sound.BLOCK_IRON_TRAPDOOR_CLOSE, 1.4f, raised ? 0.8f : 0.5f);
        world.playSound(center, Sound.BLOCK_ANVIL_LAND, 0.45f, raised ? 1.2f : 0.6f);
    }

    // =========================================================================
    // DEFENSIVE MOAT SPIKES (ЗАГОСТРЕНІ ОБОРОННІ КІЛКИ В РОВАХ)
    // =========================================================================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMoatSpikePlace(BlockPlaceEvent event) {
        if (isCustomItem(event.getItemInHand(), ITEM_MOAT_SPIKES)) {
            Block placed = event.getBlockPlaced();
            customMoatSpikeBlocks.add(BlockKey.of(placed));
            event.getPlayer().sendActionBar(Component.text(
                    "⚔ Загострені Оборонні Кілки встановлено! (+60% шкоди по бігунах, зомбі та кінноті)",
                    NamedTextColor.RED
            ));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFortressBlockBreak(BlockBreakEvent event) {
        BlockKey key = BlockKey.of(event.getBlock());
        customMoatSpikeBlocks.remove(key);
        pitchCauldrons.remove(key);
        activePitchPours.remove(key);
        temporaryFireBlocks.remove(key);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntitySpikeDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof LivingEntity living)) {
            return;
        }
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause != EntityDamageEvent.DamageCause.FALL && cause != EntityDamageEvent.DamageCause.CONTACT) {
            return;
        }

        Block spikeBlock = findSpikeBlockAtOrBelow(living.getLocation());
        if (spikeBlock == null) {
            return;
        }

        // Sneaking players stepping carefully avoid extra impale damage (and contact spikes)
        if (living instanceof Player player && player.isSneaking() && cause == EntityDamageEvent.DamageCause.CONTACT) {
            event.setCancelled(true);
            return;
        }
        if (living instanceof Player player && player.isSneaking()) {
            return;
        }

        if (isVulnerableToMoatSpikes(living) || cause == EntityDamageEvent.DamageCause.FALL) {
            double amplified = event.getDamage() * 1.60;
            event.setDamage(Math.max(4.0, amplified));
            applyMoatSpikeImpaleEffects(living, spikeBlock, false);
        }
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerMoveAcrossMoatSpikes(PlayerMoveEvent event) {
        Location from = event.getFrom();
        Location to = event.getTo();
        if (from.getBlockX() == to.getBlockX()
                && from.getBlockY() == to.getBlockY()
                && from.getBlockZ() == to.getBlockZ()) {
            return;
        }

        Player player = event.getPlayer();
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return;
        }

        // Sneaking defenders can carefully traverse moat spikes without extra spike damage
        if (player.isSneaking()) {
            return;
        }

        Entity vehicle = player.getVehicle();
        if (vehicle instanceof LivingEntity mount) {
            Block mountSpike = findSpikeBlockAtOrBelow(mount.getLocation());
            if (mountSpike != null && isSpikeBlockInTrenchOrCustom(mountSpike)) {
                triggerProximitySpikeImpale(mount, mountSpike);
                triggerProximitySpikeImpale(player, mountSpike);
                return;
            }
        }

        if (player.isSprinting() || player.getFallDistance() > 1.2f) {
            Block spike = findSpikeBlockAtOrBelow(to);
            if (spike != null && isSpikeBlockInTrenchOrCustom(spike)) {
                triggerProximitySpikeImpale(player, spike);
            }
        }
    }

    private void tickMoatSpikesForEntities() {
        for (World world : Bukkit.getWorlds()) {
            for (LivingEntity entity : world.getLivingEntities()) {
                if (entity instanceof Player || entity.isDead()) {
                    continue;
                }
                if (!isVulnerableToMoatSpikes(entity)) {
                    continue;
                }
                Block spike = findSpikeBlockAtOrBelow(entity.getLocation());
                if (spike != null && isSpikeBlockInTrenchOrCustom(spike)) {
                    triggerProximitySpikeImpale(entity, spike);
                }
            }
        }
    }

    private void triggerProximitySpikeImpale(LivingEntity entity, Block spikeBlock) {
        long now = System.currentTimeMillis();
        Long lastHit = spikeDamageCooldowns.get(entity.getUniqueId());
        if (lastHit != null && (now - lastHit) < 950L) {
            return;
        }
        spikeDamageCooldowns.put(entity.getUniqueId(), now);

        double baseDamage = (entity instanceof AbstractHorse) ? 4.5 : 3.5;
        double impaleDamage = baseDamage * 1.60; // +60% impale amplification
        entity.damage(impaleDamage);
        applyMoatSpikeImpaleEffects(entity, spikeBlock, true);
    }

    private void applyMoatSpikeImpaleEffects(LivingEntity entity, Block spikeBlock, boolean sendFeedback) {
        entity.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 90, 1, false, true, true));

        // Add bleeding ticks into entity PDC
        PersistentDataContainer pdc = entity.getPersistentDataContainer();
        int currentBleed = pdc.getOrDefault(keys.bleedingTicks, PersistentDataType.INTEGER, 0);
        pdc.set(keys.bleedingTicks, PersistentDataType.INTEGER, Math.min(200, currentBleed + 80));

        Location loc = entity.getLocation().add(0.0, 0.6, 0.0);
        World world = entity.getWorld();
        world.playSound(loc, Sound.ENTITY_PLAYER_HURT_SWEET_BERRY_BUSH, 1.2f, 0.65f);
        world.playSound(loc, Sound.BLOCK_DRIPSTONE_BLOCK_FALL, 1.1f, 0.7f);
        world.spawnParticle(
                Particle.BLOCK,
                loc,
                14, 0.25, 0.3, 0.25, 0.08,
                Material.REDSTONE_BLOCK.createBlockData()
        );

        if (sendFeedback && entity instanceof Player player) {
            player.sendActionBar(Component.text(
                    "🩸 Ви напоролися на Загострені Кілки в рову! (+60% пробиття, Сповільнення II — натисніть Shift)",
                    NamedTextColor.RED
            ));
        }
    }

    private boolean isVulnerableToMoatSpikes(LivingEntity entity) {
        if (entity instanceof Player player) {
            return !player.isSneaking() && (player.isSprinting() || player.isInsideVehicle() || player.getFallDistance() > 1.2f);
        }
        return entity instanceof Zombie
                || entity instanceof Raider
                || entity instanceof AbstractHorse
                || entity instanceof Monster
                || !entity.getPassengers().isEmpty();
    }

    private Block findSpikeBlockAtOrBelow(Location loc) {
        Block feet = loc.getBlock();
        if (isSpikeMaterial(feet.getType())) {
            return feet;
        }
        Block below = feet.getRelative(BlockFace.DOWN);
        if (isSpikeMaterial(below.getType())) {
            return below;
        }
        return null;
    }

    private boolean isSpikeMaterial(Material type) {
        return type == Material.POINTED_DRIPSTONE || type == Material.IRON_BARS;
    }

    private boolean isSpikeBlockInTrenchOrCustom(Block block) {
        if (customMoatSpikeBlocks.contains(BlockKey.of(block))) {
            return true;
        }
        if (block.getType() == Material.POINTED_DRIPSTONE) {
            return true;
        }
        if (block.getType() == Material.IRON_BARS) {
            // Ensure vertical portcullis gates are not treated as moat spikes:
            // Moat spikes have open sky/air above them and sit in a trench (adjacent higher walls or no bars above)
            Block above = block.getRelative(BlockFace.UP);
            if (!above.getType().isAir()) {
                return false;
            }
            int higherNeighbors = 0;
            for (BlockFace face : HORIZONTAL_FACES) {
                Block side = block.getRelative(face);
                Block sideUp = side.getRelative(BlockFace.UP);
                if (side.getType().isSolid() || sideUp.getType().isSolid()) {
                    higherNeighbors++;
                }
            }
            return higherNeighbors >= 1;
        }
        return false;
    }

    // =========================================================================
    // INTERNAL DATA RECORDS & STATE HOLDERS
    // =========================================================================

    private record BlockKey(UUID worldUid, int x, int y, int z) {
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }

        Block toBlock() {
            World world = Bukkit.getWorld(worldUid);
            return world != null ? world.getBlockAt(x, y, z) : null;
        }
    }

    private static final class PitchCauldronState {
        private int charges;
        private final UUID primedBy;

        private PitchCauldronState(int charges, UUID primedBy) {
            this.charges = charges;
            this.primedBy = primedBy;
        }
    }

    private static final class ActivePitchPour {
        private final BlockKey cauldronKey;
        private final BlockFace pourFace;
        private int remainingTicks;
        private final Set<UUID> initiallyScorchedEntities = new HashSet<>();

        private ActivePitchPour(BlockKey cauldronKey, BlockFace pourFace, int remainingTicks) {
            this.cauldronKey = cauldronKey;
            this.pourFace = pourFace;
            this.remainingTicks = remainingTicks;
        }
    }

    private static final class PortcullisGate {
        private final String id;
        private final UUID worldUid;
        private final Material gateMaterial;
        private final boolean alongX;
        private final int minCoord;
        private final int maxCoord;
        private final int fixedCoord;
        private final int floorY;
        private final int topY;
        private int currentBottomY;
        private final int width;
        private final int fullHeight;
        private final int maxOpenRows;

        private PortcullisGate(
                String id,
                UUID worldUid,
                Material gateMaterial,
                boolean alongX,
                int minCoord,
                int maxCoord,
                int fixedCoord,
                int floorY,
                int topY,
                int currentBottomY,
                int width,
                int fullHeight,
                int maxOpenRows
        ) {
            this.id = id;
            this.worldUid = worldUid;
            this.gateMaterial = gateMaterial;
            this.alongX = alongX;
            this.minCoord = minCoord;
            this.maxCoord = maxCoord;
            this.fixedCoord = fixedCoord;
            this.floorY = floorY;
            this.topY = topY;
            this.currentBottomY = currentBottomY;
            this.width = width;
            this.fullHeight = fullHeight;
            this.maxOpenRows = maxOpenRows;
        }

        private Block getBlockAt(World world, int spanCoord, int y) {
            return alongX
                    ? world.getBlockAt(spanCoord, y, fixedCoord)
                    : world.getBlockAt(fixedCoord, y, spanCoord);
        }

        private Location getCenterLocation(World world, int y) {
            double mid = (minCoord + maxCoord) / 2.0 + 0.5;
            return alongX
                    ? new Location(world, mid, y + 0.5, fixedCoord + 0.5)
                    : new Location(world, fixedCoord + 0.5, y + 0.5, mid);
        }

        private boolean isNear(Block block, int maxDistance) {
            if (!Objects.equals(block.getWorld().getUID(), worldUid)) {
                return false;
            }
            int bx = block.getX();
            int by = block.getY();
            int bz = block.getZ();

            if (by < floorY - maxDistance || by > topY + maxDistance) {
                return false;
            }
            if (alongX) {
                return bx >= minCoord - maxDistance
                        && bx <= maxCoord + maxDistance
                        && Math.abs(bz - fixedCoord) <= maxDistance;
            } else {
                return bz >= minCoord - maxDistance
                        && bz <= maxCoord + maxDistance
                        && Math.abs(bx - fixedCoord) <= maxDistance;
            }
        }
    }
}
