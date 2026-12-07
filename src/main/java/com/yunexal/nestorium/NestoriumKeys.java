package com.yunexal.nestorium;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

public final class NestoriumKeys {

    public static final String OWNER_NAME = "Nestor_Churin";

    public final NamespacedKey itemId;
    public final NamespacedKey metalTemp;
    public final NamespacedKey metalHeatedAt;
    public final NamespacedKey forgeHits;
    public final NamespacedKey forgeQuality;
    public final NamespacedKey quenched;
    public final NamespacedKey bladeSharpness;
    public final NamespacedKey masterStamp;
    public final NamespacedKey foodTimestamp;
    public final NamespacedKey foodPreserved;
    public final NamespacedKey drinkType;
    public final NamespacedKey drinkPotency;
    public final NamespacedKey horseshoeTier;
    public final NamespacedKey muleSaddlebag;
    public final NamespacedKey shackledBy;
    public final NamespacedKey shackledUntil;
    public final NamespacedKey cannonId;
    public final NamespacedKey cannonType;
    public final NamespacedKey ramId;
    public final NamespacedKey coinSignature;
    public final NamespacedKey projectileType;
    public final NamespacedKey bleedingTicks;
    public final NamespacedKey fractureTicks;
    public final NamespacedKey warmth;
    public final NamespacedKey sextantAnchor;
    public final NamespacedKey combatTagUntil;
    public final NamespacedKey musketLoaded;
    public final NamespacedKey musketReloadAt;
    public final NamespacedKey musketAmmo;
    public final NamespacedKey graveOwner;
    public final NamespacedKey pigeonCageId;
    public final NamespacedKey pigeonHomeOwner;
    public final NamespacedKey bannerMode;
    public final NamespacedKey bannerId;
    public final NamespacedKey villagerCoinReady;
    public final NamespacedKey thirst;
    public final NamespacedKey waterskinSips;
    public final NamespacedKey waterskinClean;
    public final NamespacedKey quiverContents;
    public final NamespacedKey armorDent;
    public final NamespacedKey structureId;
    public final NamespacedKey stashContents;
    public final NamespacedKey carcassId;
    public final NamespacedKey handCartId;
    public final NamespacedKey fishTrapId;
    public final NamespacedKey weaponUpgrade;
    public final NamespacedKey honedHits;

    public NestoriumKeys(Plugin plugin) {
        this.itemId = new NamespacedKey(plugin, "item_id");
        this.metalTemp = new NamespacedKey(plugin, "metal_temp");
        this.metalHeatedAt = new NamespacedKey(plugin, "metal_heated_at");
        this.forgeHits = new NamespacedKey(plugin, "forge_hits");
        this.forgeQuality = new NamespacedKey(plugin, "forge_quality");
        this.quenched = new NamespacedKey(plugin, "quenched");
        this.bladeSharpness = new NamespacedKey(plugin, "blade_sharpness");
        this.masterStamp = new NamespacedKey(plugin, "master_stamp");
        this.foodTimestamp = new NamespacedKey(plugin, "food_timestamp");
        this.foodPreserved = new NamespacedKey(plugin, "food_preserved");
        this.drinkType = new NamespacedKey(plugin, "drink_type");
        this.drinkPotency = new NamespacedKey(plugin, "drink_potency");
        this.horseshoeTier = new NamespacedKey(plugin, "horseshoe_tier");
        this.muleSaddlebag = new NamespacedKey(plugin, "mule_saddlebag");
        this.shackledBy = new NamespacedKey(plugin, "shackled_by");
        this.shackledUntil = new NamespacedKey(plugin, "shackled_until");
        this.cannonId = new NamespacedKey(plugin, "cannon_id");
        this.cannonType = new NamespacedKey(plugin, "cannon_type");
        this.ramId = new NamespacedKey(plugin, "ram_id");
        this.coinSignature = new NamespacedKey(plugin, "coin_signature");
        this.projectileType = new NamespacedKey(plugin, "projectile_type");
        this.bleedingTicks = new NamespacedKey(plugin, "bleeding_ticks");
        this.fractureTicks = new NamespacedKey(plugin, "fracture_ticks");
        this.warmth = new NamespacedKey(plugin, "warmth");
        this.sextantAnchor = new NamespacedKey(plugin, "sextant_anchor");
        this.combatTagUntil = new NamespacedKey(plugin, "combat_tag_until");
        this.musketLoaded = new NamespacedKey(plugin, "musket_loaded");
        this.musketReloadAt = new NamespacedKey(plugin, "musket_reload_at");
        this.musketAmmo = new NamespacedKey(plugin, "musket_ammo");
        this.graveOwner = new NamespacedKey(plugin, "grave_owner");
        this.pigeonCageId = new NamespacedKey(plugin, "pigeon_cage_id");
        this.pigeonHomeOwner = new NamespacedKey(plugin, "pigeon_home_owner");
        this.bannerMode = new NamespacedKey(plugin, "banner_mode");
        this.bannerId = new NamespacedKey(plugin, "banner_id");
        this.villagerCoinReady = new NamespacedKey(plugin, "villager_coin_ready");
        this.thirst = new NamespacedKey(plugin, "thirst");
        this.waterskinSips = new NamespacedKey(plugin, "waterskin_sips");
        this.waterskinClean = new NamespacedKey(plugin, "waterskin_clean");
        this.quiverContents = new NamespacedKey(plugin, "quiver_contents");
        this.armorDent = new NamespacedKey(plugin, "armor_dent");
        this.structureId = new NamespacedKey(plugin, "structure_id");
        this.stashContents = new NamespacedKey(plugin, "stash_contents");
        this.carcassId = new NamespacedKey(plugin, "carcass_id");
        this.handCartId = new NamespacedKey(plugin, "hand_cart_id");
        this.fishTrapId = new NamespacedKey(plugin, "fish_trap_id");
        this.weaponUpgrade = new NamespacedKey(plugin, "weapon_upgrade");
        this.honedHits = new NamespacedKey(plugin, "honed_hits");
    }

    public static boolean isOwner(Player player) {
        return player != null && OWNER_NAME.equalsIgnoreCase(player.getName());
    }
}
