package com.yunexal.nestorium;

import com.yunexal.nestorium.artillery.SiegeCannonManager;
import com.yunexal.nestorium.climate.ClimateAndNavigationManager;
import com.yunexal.nestorium.combat.MedievalArsenalManager;
import com.yunexal.nestorium.economy.ImperialEconomyAndBannerManager;
import com.yunexal.nestorium.fortress.FortressDefenseManager;
import com.yunexal.nestorium.guide.CraftGuideManager;
import com.yunexal.nestorium.husbandry.AgricultureAndGeologyManager;
import com.yunexal.nestorium.logistics.EquineAndForestryManager;
import com.yunexal.nestorium.medicine.MedievalMedicineManager;
import com.yunexal.nestorium.mining.RealisticMiningManager;
import com.yunexal.nestorium.post.PigeonPostManager;
import com.yunexal.nestorium.provisions.ProvisionAndBreweryManager;
import com.yunexal.nestorium.realism.VanillaRealismOverhaulManager;
import com.yunexal.nestorium.security.SecurityAndOwnerManager;
import com.yunexal.nestorium.siege.RollingRamManager;
import com.yunexal.nestorium.siege.SiegeAndMintManager;
import com.yunexal.nestorium.smithing.RealisticSmithingManager;
import com.yunexal.nestorium.survival.HardcorePhysiologyManager;
import com.yunexal.nestorium.survival.PrimitiveSurvivalAndFishingManager;
import com.yunexal.nestorium.warfare.SiegeWeaponsAndFleetManager;
import com.yunexal.nestorium.worldcraft.EngineeringPathsAndStealthManager;
import com.yunexal.nestorium.worldcraft.TravelCraftAndOpticsManager;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class NestoriumPlugin extends JavaPlugin {

    private NestoriumKeys keys;
    private SiegeCannonManager cannonManager;
    private RealisticSmithingManager smithingManager;
    private ProvisionAndBreweryManager provisionManager;
    private EquineAndForestryManager equineManager;
    private SecurityAndOwnerManager securityManager;
    private FortressDefenseManager fortressManager;
    private SiegeAndMintManager siegeAndMintManager;
    private RealisticMiningManager miningManager;
    private MedievalMedicineManager medicineManager;
    private RollingRamManager rollingRamManager;
    private MedievalArsenalManager arsenalManager;
    private VanillaRealismOverhaulManager realismManager;
    private ClimateAndNavigationManager climateManager;
    private PigeonPostManager pigeonPostManager;
    private ImperialEconomyAndBannerManager economyAndBannerManager;
    private HardcorePhysiologyManager physiologyManager;
    private SiegeWeaponsAndFleetManager warfareFleetManager;
    private AgricultureAndGeologyManager husbandryGeologyManager;
    private EngineeringPathsAndStealthManager engineeringManager;
    private PrimitiveSurvivalAndFishingManager primitiveSurvivalManager;
    private TravelCraftAndOpticsManager travelOpticsManager;
    private CraftGuideManager craftGuideManager;

    @Override
    public void onEnable() {
        if (!getDataFolder().exists()) {
            getDataFolder().mkdirs();
        }

        this.keys = new NestoriumKeys(this);
        this.cannonManager = new SiegeCannonManager(this, keys);
        this.smithingManager = new RealisticSmithingManager(this, keys);
        this.provisionManager = new ProvisionAndBreweryManager(this, keys);
        this.equineManager = new EquineAndForestryManager(this, keys);
        this.securityManager = new SecurityAndOwnerManager(this, keys);
        this.fortressManager = new FortressDefenseManager(this, keys);
        this.siegeAndMintManager = new SiegeAndMintManager(this, keys);
        this.miningManager = new RealisticMiningManager(this, keys);
        this.medicineManager = new MedievalMedicineManager(this, keys);
        this.rollingRamManager = new RollingRamManager(this, keys);
        this.arsenalManager = new MedievalArsenalManager(this, keys);
        this.realismManager = new VanillaRealismOverhaulManager(this, keys);
        this.climateManager = new ClimateAndNavigationManager(this, keys);
        this.pigeonPostManager = new PigeonPostManager(this, keys, securityManager);
        this.economyAndBannerManager = new ImperialEconomyAndBannerManager(this, keys, realismManager, siegeAndMintManager);
        this.physiologyManager = new HardcorePhysiologyManager(this, keys);
        this.warfareFleetManager = new SiegeWeaponsAndFleetManager(this, keys);
        this.husbandryGeologyManager = new AgricultureAndGeologyManager(this, keys,
                qty -> createCustomItem("mineral_salt", qty));
        this.engineeringManager = new EngineeringPathsAndStealthManager(
                this,
                keys,
                this::createCustomItem,
                (hunter, radius) -> pigeonPostManager.interceptNearestPigeon(hunter, radius),
                (p, amount) -> physiologyManager.restoreStamina(p, amount)
        );
        this.primitiveSurvivalManager = new PrimitiveSurvivalAndFishingManager(this, keys);
        this.travelOpticsManager = new TravelCraftAndOpticsManager(
                this,
                keys,
                this::createCustomItem,
                (p, amount) -> physiologyManager.restoreStamina(p, amount)
        );
        this.craftGuideManager = new CraftGuideManager(this, keys);

        PluginManager pm = Bukkit.getPluginManager();
        pm.registerEvents(cannonManager, this);
        pm.registerEvents(smithingManager, this);
        pm.registerEvents(provisionManager, this);
        pm.registerEvents(equineManager, this);
        pm.registerEvents(securityManager, this);
        pm.registerEvents(fortressManager, this);
        pm.registerEvents(siegeAndMintManager, this);
        pm.registerEvents(miningManager, this);
        pm.registerEvents(medicineManager, this);
        pm.registerEvents(rollingRamManager, this);
        pm.registerEvents(arsenalManager, this);
        pm.registerEvents(realismManager, this);
        pm.registerEvents(climateManager, this);
        pm.registerEvents(pigeonPostManager, this);
        pm.registerEvents(economyAndBannerManager, this);
        pm.registerEvents(physiologyManager, this);
        pm.registerEvents(warfareFleetManager, this);
        pm.registerEvents(husbandryGeologyManager, this);
        pm.registerEvents(engineeringManager, this);
        pm.registerEvents(primitiveSurvivalManager, this);
        pm.registerEvents(travelOpticsManager, this);
        pm.registerEvents(craftGuideManager, this);

        cannonManager.start();
        smithingManager.start();
        provisionManager.start();
        equineManager.start();
        securityManager.start();
        fortressManager.start();
        siegeAndMintManager.start();
        miningManager.start();
        medicineManager.start();
        rollingRamManager.start();
        arsenalManager.start();
        realismManager.start();
        climateManager.start();
        pigeonPostManager.start();
        economyAndBannerManager.start();
        physiologyManager.start();
        warfareFleetManager.start();
        husbandryGeologyManager.start();
        engineeringManager.start();
        primitiveSurvivalManager.start();
        travelOpticsManager.start();
        craftGuideManager.start();

        bindCommand("craftguide", craftGuideManager, craftGuideManager);
        bindCommand("cannon", cannonManager, cannonManager);
        bindCommand("forge", smithingManager, smithingManager);
        bindCommand("nestorium", securityManager, securityManager);
        bindCommand("inspect", securityManager, securityManager);
        bindCommand("pigeon", pigeonPostManager, pigeonPostManager);
        bindCommand("shackle", securityManager, securityManager);

        getLogger().info("[YunexalNestorium] All 22 Medieval Realism, Ballistics, Siege, Pigeon, Economy, Survival, Warfare, Husbandry, Engineering & Frontier Modules enabled for " + NestoriumKeys.OWNER_NAME + "!");
    }

    @Override
    public void onDisable() {
        if (travelOpticsManager != null) travelOpticsManager.shutdown();
        if (primitiveSurvivalManager != null) primitiveSurvivalManager.shutdown();
        if (engineeringManager != null) engineeringManager.shutdown();
        if (husbandryGeologyManager != null) husbandryGeologyManager.shutdown();
        if (warfareFleetManager != null) warfareFleetManager.shutdown();
        if (physiologyManager != null) physiologyManager.shutdown();
        if (cannonManager != null) cannonManager.shutdown();
        if (smithingManager != null) smithingManager.shutdown();
        if (provisionManager != null) provisionManager.shutdown();
        if (equineManager != null) equineManager.shutdown();
        if (economyAndBannerManager != null) economyAndBannerManager.shutdown();
        if (pigeonPostManager != null) pigeonPostManager.shutdown();
        if (securityManager != null) securityManager.shutdown();
        if (fortressManager != null) fortressManager.shutdown();
        if (siegeAndMintManager != null) siegeAndMintManager.shutdown();
        if (miningManager != null) miningManager.shutdown();
        if (medicineManager != null) medicineManager.shutdown();
        if (rollingRamManager != null) rollingRamManager.shutdown();
        if (arsenalManager != null) arsenalManager.shutdown();
        if (realismManager != null) realismManager.shutdown();
        if (climateManager != null) climateManager.shutdown();
    }

    private void bindCommand(String name, org.bukkit.command.CommandExecutor exec, org.bukkit.command.TabCompleter tab) {
        PluginCommand cmd = getCommand(name);
        if (cmd != null) {
            cmd.setExecutor(exec);
            cmd.setTabCompleter(tab);
        }
    }

    public ItemStack createCustomItem(String id, int amount) {
        if (id == null) return null;
        ItemStack item = cannonManager.createItem(id, amount);
        if (item != null) return item;
        item = smithingManager.createItem(id, amount);
        if (item != null) return item;
        item = provisionManager.createItem(id, amount);
        if (item != null) return item;
        item = equineManager.createItem(id, amount);
        if (item != null) return item;
        item = fortressManager.createItem(id, amount);
        if (item != null) return item;
        item = siegeAndMintManager.createItem(id, amount);
        if (item != null) return item;
        item = miningManager.createItem(id, amount);
        if (item != null) return item;
        item = medicineManager.createItem(id, amount);
        if (item != null) return item;
        item = arsenalManager.createItem(id, amount);
        if (item != null) return item;
        item = climateManager.createItem(id, amount);
        if (item != null) return item;
        item = pigeonPostManager.createItem(id, amount);
        if (item != null) return item;
        item = economyAndBannerManager.createItem(id, amount);
        if (item != null) return item;
        item = physiologyManager.createItem(id, amount);
        if (item != null) return item;
        item = warfareFleetManager.createItem(id, amount);
        if (item != null) return item;
        item = husbandryGeologyManager.createItem(id, amount);
        if (item != null) return item;
        item = engineeringManager.createItem(id, amount);
        if (item != null) return item;
        item = primitiveSurvivalManager.createItem(id, amount);
        if (item != null) return item;
        item = travelOpticsManager.createItem(id, amount);
        if (item != null) return item;
        if ("rolling_ram".equalsIgnoreCase(id)) {
            return rollingRamManager.createRamItem(amount);
        }

        int qty = Math.max(1, Math.min(64, amount));
        return switch (id.toLowerCase(Locale.ROOT)) {
            case "iron_shackles", "shackles" -> {
                ItemStack s = securityManager.createIronShackles();
                s.setAmount(qty);
                yield s;
            }
            case "shackle_key", "key" -> {
                ItemStack s = securityManager.createShackleKey();
                s.setAmount(qty);
                yield s;
            }
            case "wax_scroll", "scroll" -> {
                ItemStack s = securityManager.createWaxScroll();
                s.setAmount(qty);
                yield s;
            }
            default -> null;
        };
    }

    public List<String> getAllCustomItemIds() {
        List<String> all = new ArrayList<>();
        all.addAll(cannonManager.getItemIds());
        all.addAll(arsenalManager.getItemIds());
        all.addAll(climateManager.getItemIds());
        all.addAll(pigeonPostManager.getItemIds());
        all.addAll(economyAndBannerManager.getItemIds());
        all.addAll(physiologyManager.getItemIds());
        all.addAll(warfareFleetManager.getItemIds());
        all.addAll(husbandryGeologyManager.getItemIds());
        all.addAll(engineeringManager.getItemIds());
        all.addAll(primitiveSurvivalManager.getItemIds());
        all.addAll(travelOpticsManager.getItemIds());
        all.addAll(smithingManager.getItemIds());
        all.addAll(provisionManager.getItemIds());
        all.addAll(siegeAndMintManager.getItemIds());
        all.addAll(medicineManager.getItemIds());
        all.add(EquineAndForestryManager.ID_IRON_HORSESHOES);
        all.add(EquineAndForestryManager.ID_STEEL_HORSESHOES);
        all.add(EquineAndForestryManager.ID_PACK_SADDLEBAGS);
        all.add(EquineAndForestryManager.ID_LUMBER_AXE);
        all.add(FortressDefenseManager.ITEM_PITCH_BUCKET);
        all.add(FortressDefenseManager.ITEM_MOAT_SPIKES);
        all.add(RealisticMiningManager.ITEM_OIL_LANTERN);
        all.add(RealisticMiningManager.ITEM_MINE_SUPPORT_BEAM);
        all.add(SecurityAndOwnerManager.ITEM_IRON_SHACKLES);
        all.add(SecurityAndOwnerManager.ITEM_SHACKLE_KEY);
        all.add(SecurityAndOwnerManager.ITEM_WAX_SCROLL);
        return all;
    }

    public SiegeCannonManager getCannonManager() {
        return cannonManager;
    }

    public RealisticSmithingManager getSmithingManager() {
        return smithingManager;
    }

    public ProvisionAndBreweryManager getProvisionManager() {
        return provisionManager;
    }

    public EquineAndForestryManager getEquineManager() {
        return equineManager;
    }

    public SecurityAndOwnerManager getSecurityManager() {
        return securityManager;
    }

    public FortressDefenseManager getFortressManager() {
        return fortressManager;
    }

    public SiegeAndMintManager getSiegeAndMintManager() {
        return siegeAndMintManager;
    }

    public RealisticMiningManager getMiningManager() {
        return miningManager;
    }

    public MedievalMedicineManager getMedicineManager() {
        return medicineManager;
    }

    public RollingRamManager getRollingRamManager() {
        return rollingRamManager;
    }

    public MedievalArsenalManager getArsenalManager() {
        return arsenalManager;
    }

    public VanillaRealismOverhaulManager getRealismManager() {
        return realismManager;
    }

    public ClimateAndNavigationManager getClimateManager() {
        return climateManager;
    }

    public CraftGuideManager getCraftGuideManager() {
        return craftGuideManager;
    }

    public ImperialEconomyAndBannerManager getEconomyAndBannerManager() {
        return economyAndBannerManager;
    }

    public HardcorePhysiologyManager getPhysiologyManager() {
        return physiologyManager;
    }

    public SiegeWeaponsAndFleetManager getWarfareFleetManager() {
        return warfareFleetManager;
    }

    public AgricultureAndGeologyManager getHusbandryGeologyManager() {
        return husbandryGeologyManager;
    }

    public EngineeringPathsAndStealthManager getEngineeringManager() {
        return engineeringManager;
    }

    public PrimitiveSurvivalAndFishingManager getPrimitiveSurvivalManager() {
        return primitiveSurvivalManager;
    }

    public TravelCraftAndOpticsManager getTravelOpticsManager() {
        return travelOpticsManager;
    }
}
