package com.yunexal.nestorium.guide;

import com.yunexal.nestorium.NestoriumKeys;
import com.yunexal.nestorium.NestoriumPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CraftGuideManager implements Listener, CommandExecutor, TabCompleter {

    private static final int[] GRID_SLOTS = {10, 11, 12, 19, 20, 21, 28, 29, 30};

    private final NestoriumPlugin plugin;
    private final NestoriumKeys keys;
    private final NamespacedKey guideEntryKey;
    private final Map<String, GuideEntry> entries = new LinkedHashMap<>();

    public CraftGuideManager(NestoriumPlugin plugin, NestoriumKeys keys) {
        this.plugin = plugin;
        this.keys = keys;
        this.guideEntryKey = new NamespacedKey(plugin, "guide_entry_id");
    }

    public void start() {
        registerEntries();
        for (Player online : Bukkit.getOnlinePlayers()) {
            unlockVanillaRecipeBook(online);
        }
    }

    private void registerEntries() {
        entries.clear();

        // ==================== PAGE 1 ====================
        // === РЯД 1: ОБЛОГОВА АРТИЛЕРІЯ ТА БОМБАРДА (slots 10..15) ===
        addEntry(new GuideEntry(
                "cannon_barrel", 1, 10, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_BLOCK, Material.ANVIL, Material.IRON_BLOCK,
                        Material.DISPENSER, Material.BLAST_FURNACE, Material.DISPENSER,
                        Material.DARK_OAK_LOG, null, Material.DARK_OAK_LOG
                },
                List.of(
                        "Встановіть бомбарду на землю — з'явиться лафет і ствол.",
                        "Нове прицілювання: підійдіть із кресалом/шомполом —",
                        "видно живу балістичну дугу і коло влучання на цілі!",
                        "Shift+ПКМ фіксує або розблоковує вільне наведення мишею."
                )
        ));

        addEntry(new GuideEntry(
                "cannon_ramrod", 1, 11, StationType.WORKBENCH,
                new Material[]{
                        null, null, Material.WHITE_WOOL,
                        null, Material.STICK, null,
                        Material.IRON_NUGGET, null, null
                },
                List.of(
                        "Чистить ствол від розпеченого нагару після пострілу",
                        "та щільно утрамбовує пороховий заряд перед ядром."
                )
        ));

        addEntry(new GuideEntry(
                "powder_charge", 1, 12, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.PAPER, Material.GUNPOWDER, Material.GUNPOWDER,
                        Material.CHARCOAL, null, null,
                        null, null, null
                },
                List.of(
                        "Безформний крафт (дає 2 картузи чорного пороху).",
                        "Заряджайте від 1 до 3 картузів для вибору дальності."
                )
        ));

        addEntry(new GuideEntry(
                "cannonball_iron", 1, 13, StationType.WORKBENCH,
                new Material[]{
                        null, Material.IRON_INGOT, null,
                        Material.IRON_INGOT, Material.IRON_BLOCK, Material.IRON_INGOT,
                        null, Material.IRON_INGOT, null
                },
                List.of(
                        "Важке суцільнолите чавунне ядро (2 шт.).",
                        "Пробиває дерев'яні перешкоди і трощить кам'яні мури."
                )
        ));

        addEntry(new GuideEntry(
                "cannonball_canister", 1, 14, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_NUGGET, Material.IRON_NUGGET, Material.IRON_NUGGET,
                        Material.IRON_NUGGET, Material.PAPER, Material.IRON_NUGGET,
                        Material.IRON_NUGGET, Material.IRON_NUGGET, Material.IRON_NUGGET
                },
                List.of(
                        "Картечний тубус на 18 кованих куль шрапнелі (2 шт.).",
                        "Випускає смертоносну хмару картечі на середній дистанції."
                )
        ));

        addEntry(new GuideEntry(
                "cannonball_incendiary", 1, 15, StationType.WORKBENCH,
                new Material[]{
                        null, Material.COAL, null,
                        Material.FIRE_CHARGE, Material.MAGMA_CREAM, Material.FIRE_CHARGE,
                        null, Material.COAL, null
                },
                List.of(
                        "Запальне смоляне ядро (2 шт.).",
                        "При влучанні розкидає палаючу смолу та розпечені вуглини."
                )
        ));

        // === РЯД 2: КОВАЛЬСТВО, КОНІ, САКВИ ТА ЛІСОРУБСТВО (slots 19..26) ===
        addEntry(new GuideEntry(
                "blacksmith_hammer", 1, 19, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_INGOT, Material.IRON_BLOCK, Material.IRON_INGOT,
                        null, Material.STICK, Material.IRON_INGOT,
                        null, Material.STICK, null
                },
                List.of(
                        "1. Нагрійте зброю/броню ПКМ по палаючій печі/вогнищу (850°C).",
                        "2. Візьміть кліщі + гарячий клинок у ліву руку, молот — у праву.",
                        "3. Зробіть 5–6 ударів ПКМ по ковадлу та остудіть у казані з водою!"
                )
        ));

        addEntry(new GuideEntry(
                "smithing_tongs", 1, 20, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_INGOT, null, Material.IRON_INGOT,
                        null, Material.IRON_NUGGET, null,
                        null, Material.IRON_INGOT, null
                },
                List.of(
                        "Захищають руки від опіків під час перенесення та кування",
                        "розжареного металу (> 400°C)."
                )
        ));

        addEntry(new GuideEntry(
                "whetstone", 1, 21, StationType.WORKBENCH,
                new Material[]{
                        null, Material.FLINT, null,
                        Material.SMOOTH_STONE, Material.SANDSTONE, Material.SMOOTH_STONE,
                        null, Material.FLINT, null
                },
                List.of(
                        "Похідний точильний оселок (2 шт.).",
                        "Тримайте оселок у лівій руці та натисніть ПКМ мечем/сокирою",
                        "для відновлення гостроти леза до 100% (115% для загартованих)."
                )
        ));

        addEntry(new GuideEntry(
                "iron_horseshoes", 1, 23, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_INGOT, null, Material.IRON_INGOT,
                        Material.IRON_INGOT, null, Material.IRON_INGOT,
                        Material.IRON_NUGGET, null, Material.IRON_NUGGET
                },
                List.of(
                        "Shift + ПКМ по прирученому коню/мулу/віслюку.",
                        "Дає +Speed I на дорогах, цокіт копит та -40% шкоди падіння."
                )
        ));

        addEntry(new GuideEntry(
                "steel_horseshoes", 1, 24, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_BLOCK, Material.COAL_BLOCK, Material.IRON_BLOCK,
                        Material.IRON_BLOCK, null, Material.IRON_BLOCK,
                        Material.IRON_NUGGET, null, Material.IRON_NUGGET
                },
                List.of(
                        "Shift + ПКМ по прирученому коню/мулу/віслюку.",
                        "Дає +Speed II та +Jump I на дорогах і -50% шкоди падіння."
                )
        ));

        addEntry(new GuideEntry(
                "pack_saddlebags", 1, 25, StationType.WORKBENCH,
                new Material[]{
                        Material.TRIPWIRE_HOOK, Material.LEATHER, Material.TRIPWIRE_HOOK,
                        Material.CHEST, Material.LEAD, Material.CHEST,
                        Material.LEATHER, Material.LEATHER, Material.LEATHER
                },
                List.of(
                        "Shift + ПКМ по коню, мулу або віслюку — додає 27 слотів вантажу.",
                        "Вершник із повідцем у руці автоматично веде караван до 5 мулів!"
                )
        ));

        addEntry(new GuideEntry(
                "lumber_axe", 1, 26, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_BLOCK, Material.IRON_BLOCK, null,
                        Material.IRON_BLOCK, Material.STICK, null,
                        null, Material.STICK, Material.LEATHER
                },
                List.of(
                        "Зрубує все дерево цілком (якщо рубати без Shift) із -50% зносу.",
                        "Удар по колоді на каменерізі/гладкому камені коле її на 8 дощок + 4 палиці."
                )
        ));

        // === РЯД 3: СІЛЬ, ПРОВІЗІЯ ТА ПИВОВАРІННЯ В БОЧКАХ (slots 28..35) ===
        addEntry(new GuideEntry(
                "mineral_salt", 1, 28, StationType.BOILING_CAULDRON,
                new Material[]{
                        null, Material.WATER_BUCKET, null,
                        null, Material.CAULDRON, null,
                        null, Material.CAMPFIRE, null
                },
                List.of(
                        "Спосіб 1: Налийте воду в казан над розпаленим вогнищем/лавою",
                        "і натисніть ПКМ порожньою рукою або лопатою для випарювання солі.",
                        "Спосіб 2: Переплавте сушену ламінарію у печі або коптильні."
                )
        ));

        addEntry(new GuideEntry(
                "salted_meat", 1, 29, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.COOKED_BEEF, Material.SUGAR, null,
                        Material.COOKED_PORKCHOP, null, null,
                        null, null, null
                },
                List.of(
                        "Безформний крафт: будь-яке м'ясо + Кристалічна Сіль.",
                        "Зберігається у 5 разів довше (а в холодному льосі Y<=58 — у 40 разів!)."
                )
        ));

        addEntry(new GuideEntry(
                "cured_fish", 1, 30, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.COOKED_COD, Material.SUGAR, null,
                        Material.COOKED_SALMON, null, null,
                        null, null, null
                },
                List.of(
                        "Безформний крафт: тріска або лосось + Кристалічна Сіль.",
                        "Зберігається у 5 разів довше за звичайну рибу."
                )
        ));

        addEntry(new GuideEntry(
                "hardtack_biscuit", 1, 31, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.BREAD, Material.SUGAR, null,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Безформний крафт: Хліб + Кристалічна Сіль (дає 2 сухарі).",
                        "Ніколи не псується — ідеальний запас для далеких походів."
                )
        ));

        addEntry(new GuideEntry(
                "aged_barley_ale", 1, 32, StationType.CELLAR_BARREL,
                new Material[]{
                        Material.WHEAT, Material.WHEAT, Material.SUGAR,
                        Material.POTION, Material.POTION, Material.POTION,
                        null, Material.BARREL, Material.TRIPWIRE_HOOK
                },
                List.of(
                        "Покладіть у Бочку (BARREL): 2+ Пшениці, 1+ Цукор та пляшки води.",
                        "Запечатайте бочку Shift+ПКМ гаком (або закрийте у темному погребі).",
                        "Через 3 хвилини бродіння дозріває Витриманий Ячмінний Ель!"
                )
        ));

        addEntry(new GuideEntry(
                "royal_mead", 1, 33, StationType.CELLAR_BARREL,
                new Material[]{
                        Material.HONEY_BOTTLE, Material.HONEY_BOTTLE, Material.WHEAT,
                        Material.POTION, Material.POTION, null,
                        null, Material.BARREL, Material.TRIPWIRE_HOOK
                },
                List.of(
                        "Покладіть у Бочку: Пляшечки Меду + Пшеницю + пляшки води.",
                        "Запечатайте Shift+ПКМ гаком на 3 хвилини бродіння.",
                        "Дає Регенерацію I, Поглинання I та зігріває в поході."
                )
        ));

        addEntry(new GuideEntry(
                "cellar_berry_wine", 1, 34, StationType.CELLAR_BARREL,
                new Material[]{
                        Material.SWEET_BERRIES, Material.GLOW_BERRIES, Material.SUGAR,
                        Material.POTION, Material.POTION, null,
                        null, Material.BARREL, Material.TRIPWIRE_HOOK
                },
                List.of(
                        "Покладіть у Бочку: Солодкі/сяючі ягоди + Цукор + пляшки води.",
                        "Запечатайте Shift+ПКМ гаком на 3 хвилини бродіння.",
                        "Дає Силу I (Strength I) та високе насичення."
                )
        ));

        addEntry(new GuideEntry(
                "nestor_reserve", 1, 35, StationType.CELLAR_BARREL,
                new Material[]{
                        Material.HONEY_BOTTLE, Material.GLOW_BERRIES, Material.WHEAT,
                        Material.POTION, Material.BARREL, Material.TRIPWIRE_HOOK,
                        null, Material.DEEPSLATE_BRICKS, null
                },
                List.of(
                        "Ексклюзивний вінтаж: визріває у бочці, запечатаній особисто",
                        "Nestor_Churin або у глибокому сланцевому льосі.",
                        "Дає Регенерацію II, Опір I (Resistance I), Квапливість II."
                )
        ));

        // === РЯД 4: ПРАВОСУДДЯ ТА ГОЛУБИНА ПОШТА (slots 38..41) ===
        addEntry(new GuideEntry(
                "iron_shackles", 1, 38, StationType.WORKBENCH,
                new Material[]{
                        null, Material.IRON_INGOT, null,
                        Material.CHAIN, Material.TRIPWIRE_HOOK, Material.CHAIN,
                        null, Material.IRON_INGOT, null
                },
                List.of(
                        "ПКМ по гравцю (якщо він присів Shift, має < 4 сердець, або ти власник).",
                        "Заковує руки на 15 хв (блокує будівництво, скрині, бій) і дозволяє",
                        "вести в'язня за собою на повідку (LEAD) у темницю!"
                )
        ));

        addEntry(new GuideEntry(
                "shackle_key", 1, 39, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.TRIPWIRE_HOOK, Material.IRON_INGOT, Material.GOLD_NUGGET,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Безформний крафт: Гак + Залізний злиток + Золотий самородок.",
                        "ПКМ по закутому гравцю (або /shackle release) знімає кайдани."
                )
        ));

        addEntry(new GuideEntry(
                "wax_scroll", 1, 40, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.PAPER, Material.HONEYCOMB, Material.RED_DYE,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Безформний крафт: Папір + Медові стільники + Червоний барвник.",
                        "Використовується для відправки сургучних листів (/pigeon)."
                )
        ));

        addEntry(new GuideEntry(
                "carrier_pigeon", 1, 41, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.FEATHER, Material.WHEAT_SEEDS, Material.STRING,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Безформний крафт: Перо + Насіння пшениці + Нитка.",
                        "Витратний! Фізично летить у небі (крізь листя дерев, без даху над вами)",
                        "до Голуб'ятні гравця (/pigeon <гравець|home> <текст> + Папір/Сувій)."
                )
        ));

        addEntry(new GuideEntry(
                "pigeon_cage", 1, 42, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_BARS, Material.HAY_BLOCK, Material.IRON_BARS,
                        Material.IRON_BARS, Material.WHEAT_SEEDS, Material.IRON_BARS,
                        Material.OAK_PLANKS, Material.BARREL, Material.OAK_PLANKS
                },
                List.of(
                        "Клітка Поштового Голуба (Голуб'ятня): ставте просто неба (листя не заважає).",
                        "Приймає листи навіть у офлайні! ПКМ — відкрити поштову скриньку,",
                        "Shift+ПКМ з «Поштовим Голубом» — прив'язати птаха до цієї клітки."
                )
        ));

        // ==================== PAGE 2 (WAVE 2 MEDIEVAL HARDCORE) ====================
        // === РЯД 1: ФОРТЕЧНА ОБОРОНА, ТАРАН ТА АРБАЛЕТНІ БОЛТИ (slots 10..14) ===
        addEntry(new GuideEntry(
                "pitch_bucket", 2, 10, StationType.WORKBENCH,
                new Material[]{
                        null, Material.COAL_BLOCK, null,
                        Material.COAL_BLOCK, Material.LAVA_BUCKET, Material.MAGMA_CREAM,
                        null, null, null
                },
                List.of(
                        "Залийте Киплячу Смолу ПКМ у Казан на краю фортечного муру.",
                        "Натисніть важіль поруч із казаном (або Shift+ПКМ) — вниз по стіні",
                        "хлине потік палаючої смоли (12 блоків), спалюючи штурмовиків!"
                )
        ));

        addEntry(new GuideEntry(
                "moat_spikes", 2, 11, StationType.WORKBENCH,
                new Material[]{
                        null, Material.POINTED_DRIPSTONE, null,
                        Material.IRON_INGOT, Material.IRON_INGOT, Material.IRON_INGOT,
                        Material.OAK_LOG, null, Material.OAK_LOG
                },
                List.of(
                        "Загострені оборонні кілки для ровів та валів (4 шт.).",
                        "Завдають +60% пробивної шкоди, кровотечу та сповільнення",
                        "ворогам і кінноті (з Shift можна обережно пройти)."
                )
        ));

        addEntry(new GuideEntry(
                "battering_ram", 2, 12, StationType.WORKBENCH,
                new Material[]{
                        Material.CHAIN, Material.IRON_BLOCK, Material.CHAIN,
                        Material.DARK_OAK_LOG, Material.DARK_OAK_LOG, Material.DARK_OAK_LOG,
                        Material.LEATHER, Material.IRON_BLOCK, Material.LEATHER
                },
                List.of(
                        "Окований облоговий таран для штурму замків.",
                        "ПКМ/ЛКМ — ручний таран проти залізних дверей/воріт/мурів.",
                        "Shift + ПКМ по землі — розгорнути 3D Колісний Таран для екіпажу 1–3 бійців!"
                )
        ));

        addEntry(new GuideEntry(
                "bodkin_bolt", 2, 13, StationType.WORKBENCH,
                new Material[]{
                        null, Material.IRON_INGOT, null,
                        null, Material.FLINT, null,
                        Material.FEATHER, Material.IRON_NUGGET, null
                },
                List.of(
                        "Бронебійні сталеві болти-бодкіни (4 шт.).",
                        "При пострілі з арбалета пробивають щити (вимикають блок на 5с)",
                        "та завдають +45% шкоди по важких латах!"
                )
        ));

        addEntry(new GuideEntry(
                "pitch_fire_arrow", 2, 14, StationType.WORKBENCH,
                new Material[]{
                        null, Material.ARROW, null,
                        Material.ARROW, Material.MAGMA_CREAM, Material.ARROW,
                        null, Material.COAL, Material.ARROW
                },
                List.of(
                        "Смоляні запальні стріли (4 шт.).",
                        "Підпалюють ворогів на 7 секунд та запалюють вогонь у точці влучання."
                )
        ));

        // === РЯД 2: МОНЕТНИЙ ДВІР ВЛАСНИКА НЕСТОРА (slots 19..21) ===
        addEntry(new GuideEntry(
                "nestor_mint_die", 2, 19, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_BLOCK, Material.DIAMOND, Material.IRON_BLOCK,
                        Material.GOLD_BLOCK, Material.EMERALD, Material.GOLD_BLOCK,
                        Material.IRON_BLOCK, Material.GOLD_BLOCK, Material.IRON_BLOCK
                },
                List.of(
                        "Королівський Монетний Чекан Нестора.",
                        "Візьміть чекан у ліву руку, молот у праву і вдарте ПКМ по ковадлу.",
                        "УВАГА: Карбувати монету цим чеканом може ТІЛЬКИ Nestor_Churin!"
                )
        ));

        addEntry(new GuideEntry(
                "silver_denarius", 2, 20, StationType.ANVIL_MINT,
                new Material[]{
                        null, Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, null,
                        Material.IRON_INGOT, Material.ANVIL, Material.IRON_SHOVEL,
                        null, null, null
                },
                List.of(
                        "Срібний Денарій Нестора (4 монети з 1 залізного злитка).",
                        "Карбується на ковадлі Монетним Чеканом Нестора.",
                        "Має криптографічний підпис Корони (захист від підробок)."
                )
        ));

        addEntry(new GuideEntry(
                "gold_florin", 2, 21, StationType.ANVIL_MINT,
                new Material[]{
                        null, Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE, null,
                        Material.GOLD_INGOT, Material.ANVIL, Material.IRON_SHOVEL,
                        null, null, null
                },
                List.of(
                        "Золотий Флорин Нестора (4 монети з 1 золотого злитка).",
                        "Карбується на ковадлі Монетним Чеканом Нестора.",
                        "Вища золота монета світу Nestorium."
                )
        ));

        // === РЯД 3: РЕАЛІСТИЧНІ ШАХТИ, ЛІХТАРІ ТА ПІДПОРКИ (slots 28..29) ===
        addEntry(new GuideEntry(
                "oil_lantern", 2, 28, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.LANTERN, Material.COAL, Material.HONEYCOMB,
                        Material.IRON_NUGGET, null, null,
                        null, null, null
                },
                List.of(
                        "Безформний крафт: Ліхтар + Вугілля + Стільники + Залізний самородок.",
                        "Коли лежить на поясі (хотбар), освітлює печери (Y < 50)",
                        "і синіє при наближенні до вибухонебезпечного рудникового газу!"
                )
        ));

        addEntry(new GuideEntry(
                "mine_support_beam", 2, 29, StationType.WORKBENCH,
                new Material[]{
                        Material.OAK_LOG, Material.IRON_NUGGET, Material.OAK_LOG,
                        Material.STICK, null, Material.STICK,
                        Material.OAK_LOG, null, Material.OAK_LOG
                },
                List.of(
                        "Шахтна підпорка / кріплення склепіння (6 шт.).",
                        "Утримує склепіння шахти в радіусі 6 блоків від обвалів породи",
                        "під час видобутку руди глибоко під землею (Y <= 38)."
                )
        ));

        // === РЯД 4: СЕРЕДНЬОВІЧНА ПОЛЬОВА МЕДИЦИНА (slots 37..40) ===
        addEntry(new GuideEntry(
                "linen_bandage", 2, 37, StationType.WORKBENCH,
                new Material[]{
                        Material.PAPER, Material.STRING, Material.PAPER,
                        null, Material.WHITE_WOOL, null,
                        null, Material.STRING, null
                },
                List.of(
                        "Лляний перев'язувальний бинт (2 шт.).",
                        "ПКМ (по собі або пораненому другу) зупиняє кровотечу та лікує.",
                        "Порада: кровотечу також можна припекти розжареним клинком (Shift+ПКМ)!"
                )
        ));

        addEntry(new GuideEntry(
                "herbal_poultice", 2, 38, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.PAPER, Material.SWEET_BERRIES, Material.KELP,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Безформний крафт: Папір + Ягоди/Мед + Ламінарія/Папороть/Кульбаба.",
                        "Миттєво зупиняє кровотечу, знімає отруєння і дає Регенерацію I."
                )
        ));

        addEntry(new GuideEntry(
                "wooden_splint", 2, 39, StationType.WORKBENCH,
                new Material[]{
                        Material.STICK, Material.STRING, Material.STICK,
                        Material.STICK, Material.LEATHER, Material.STICK,
                        null, Material.STRING, null
                },
                List.of(
                        "Дерев'яна хірургічна шина.",
                        "ПКМ фіксує перелом ноги після падіння з висоти та знімає кульгавість."
                )
        ));

        addEntry(new GuideEntry(
                "chirurgeon_salve", 2, 40, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.HONEY_BOTTLE, Material.GLOW_BERRIES, Material.GOLDEN_CARROT,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Бальзам польового хірурга: Мед + Сяючі ягоди + Золота морква.",
                        "Зупиняє кровотечу, знімає всі недуги та дає Регенерацію II."
                )
        ));

        // =========================================================================
        // СТОРІНКА 3: НОВА АРТИЛЕРІЯ, ВОГНЕПАЛ, ДРЕВКОВА ЗБРОЯ ТА БРОНЯ
        // =========================================================================

        // === РЯД 1: ПОЛЬОВА МОРТИРА, КУЛЕВРИНА, РИБАДЕКІН (slots 10..12) ===
        addEntry(new GuideEntry(
                "field_mortar", 3, 10, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_INGOT, Material.CAULDRON, Material.IRON_INGOT,
                        Material.IRON_BLOCK, Material.ANVIL, Material.IRON_BLOCK,
                        Material.DARK_OAK_LOG, null, Material.DARK_OAK_LOG
                },
                List.of(
                        "Польова Мортира високої навісної траєкторії (+35°..+78°).",
                        "Перекидає чавунні та запальні бомби прямо через фортечні мури!",
                        "Посилений фугасний кратер 1.35x; приціл — Shift+ПКМ по повітрю."
                )
        ));

        addEntry(new GuideEntry(
                "culverin", 3, 11, StationType.WORKBENCH,
                new Material[]{
                        Material.COPPER_BLOCK, Material.COPPER_BLOCK, Material.COPPER_BLOCK,
                        Material.IRON_INGOT, Material.DISPENSER, Material.IRON_INGOT,
                        Material.OAK_LOG, Material.BLAST_FURNACE, Material.OAK_LOG
                },
                List.of(
                        "Довгоствольна бронзова Кулеврина (-12°..+30°) для снайперської стрільби.",
                        "Швидкість снаряду 1.42x, плоска настильна траєкторія та посилене пробиття.",
                        "Ідеальна для контрбатарейної боротьби й руйнування укріплень здалеку."
                )
        ));

        addEntry(new GuideEntry(
                "ribault", 3, 12, StationType.WORKBENCH,
                new Material[]{
                        Material.DISPENSER, Material.DISPENSER, Material.DISPENSER,
                        Material.IRON_BLOCK, Material.FLINT_AND_STEEL, Material.IRON_BLOCK,
                        Material.DARK_OAK_LOG, Material.DARK_OAK_LOG, Material.DARK_OAK_LOG
                },
                List.of(
                        "Багатоствольна залпова пушка «Рибадекін» (-10°..+25°).",
                        "Вистрілює каскадний залп із 5 стволів віялом (60 картечин або 5 ядер)!",
                        "Справжня м'ясорубка проти піхотних та кінних атак на підступах."
                )
        ));

        // === РЯД 2: ГНІТОВИЙ АРКЕБУЗ ТА 5 ВИДІВ МУШКЕТНИХ КУЛЬ (slots 19..24) ===
        addEntry(new GuideEntry(
                "arquebus_musket", 3, 19, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_BLOCK, Material.IRON_INGOT, Material.IRON_INGOT,
                        null, Material.FLINT_AND_STEEL, Material.DARK_OAK_LOG,
                        null, null, Material.DARK_OAK_LOG
                },
                List.of(
                        "Середньовічний гнітовий Аркебуз під 5 видів куль!",
                        "Shift+ЛКМ — перемкнути тип набою (або куля в лівій руці).",
                        "1-й ПКМ — заряджання (~4с) | 2-й ПКМ — вогонь з димом і віддачею!"
                )
        ));

        addEntry(new GuideEntry(
                "musket_ball", 3, 20, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.IRON_NUGGET, Material.IRON_NUGGET, Material.IRON_NUGGET,
                        Material.IRON_NUGGET, Material.GUNPOWDER, Material.PAPER,
                        null, null, null
                },
                List.of(
                        "Базовий набій (дає 4 шт.): 17.5 шкоди, 65м, обхід 45% лат, кровотеча 20с.",
                        "Рецепт (вільний): 4 Залізні самородки + Порох + Папір."
                )
        ));

        addEntry(new GuideEntry(
                "musket_buckshot", 3, 21, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.IRON_NUGGET, Material.IRON_NUGGET, Material.FLINT,
                        Material.FLINT, Material.GUNPOWDER, Material.PAPER,
                        null, null, null
                },
                List.of(
                        "Картеч (дає 4 шт.): 7 дробин віялом до 24м (до 28 шкоди упритул!).",
                        "Ідеальна проти груп/звірів/кінноти; 2 Самородки + 2 Кремені + Порох + Папір."
                )
        ));

        addEntry(new GuideEntry(
                "musket_armor_piercing", 3, 22, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.IRON_INGOT, Material.IRON_NUGGET, Material.IRON_NUGGET,
                        Material.GUNPOWDER, Material.GUNPOWDER, Material.PAPER,
                        null, null, null
                },
                List.of(
                        "Бронебійна куля (дає 4 шт.): 75м, 16 шкоди, ігнорує 85% лат (+3 зносу).",
                        "Пробиває 55% крізь щит (стан 1.5с) і прошиває 1 легку ціль!",
                        "Рецепт: Залізний злиток + 2 Самородки + 2 Порохи + Папір."
                )
        ));

        addEntry(new GuideEntry(
                "musket_incendiary", 3, 23, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.IRON_NUGGET, Material.IRON_NUGGET, Material.COAL,
                        Material.TORCH, Material.GUNPOWDER, Material.PAPER,
                        null, null, null
                },
                List.of(
                        "Запалювальна куля (дає 4 шт.): 55м, 15 шкоди, підпалює ціль на 6с.",
                        "Запалює дерево, багаття й ТНТ! 2 Самородки + Вугілля + Смолоскип + Порох + Папір."
                )
        ));

        addEntry(new GuideEntry(
                "musket_hollow_point", 3, 24, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.IRON_NUGGET, Material.IRON_NUGGET, Material.IRON_NUGGET,
                        Material.GOLD_NUGGET, Material.GUNPOWDER, Material.PAPER,
                        null, null, null
                },
                List.of(
                        "Експансивна куля (дає 4 шт.): 50м, 21.5 шкоди по легкій/безбронній цілі!",
                        "32с кровотечі та контузія (Уповільнення II 2.5с); слабка по важких латах.",
                        "Рецепт: 3 Залізні + 1 Золотий самородок + Порох + Папір."
                )
        ));

        // === РЯД 3: АЛЕБАРДА, ЦІП, КАВАЛЕРІЙСЬКИЙ СПИС, МОЛОТ (slots 28..31) ===
        addEntry(new GuideEntry(
                "steel_halberd", 3, 28, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_INGOT, Material.IRON_BLOCK, null,
                        Material.IRON_INGOT, Material.STICK, null,
                        null, Material.STICK, null
                },
                List.of(
                        "Кована Алебарда зі збільшеною дальністю бою (+1.1 блока).",
                        "Стягує ворожих вершників прямо із сідла коня чи мула та б'є щити!"
                )
        ));

        addEntry(new GuideEntry(
                "spiked_flail", 3, 29, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_NUGGET, Material.IRON_BLOCK, Material.IRON_NUGGET,
                        null, Material.CHAIN, null,
                        null, Material.STICK, null
                },
                List.of(
                        "Шипастий Ціп (Моргенштерн) — куля на ланцюзі огинає щит!",
                        "50% шкоди проходить крізь піднятий щит та викликає кровотечу."
                )
        ));

        addEntry(new GuideEntry(
                "cavalry_lance", 3, 30, StationType.WORKBENCH,
                new Material[]{
                        null, null, Material.IRON_INGOT,
                        Material.IRON_INGOT, Material.STICK, null,
                        Material.STICK, Material.LEATHER, null
                },
                List.of(
                        "Кавалерійський Спис (+1.4 блока досяжності; ПКМ — бойовий випад).",
                        "Верхи на скаку завдає +110% нищівної таранної шкоди з відкиданням!"
                )
        ));

        addEntry(new GuideEntry(
                "warhammer", 3, 31, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_BLOCK, Material.IRON_INGOT, Material.IRON_BLOCK,
                        null, Material.STICK, null,
                        null, Material.STICK, null
                },
                List.of(
                        "Бойовий Молот (Клевець) для нищення закутих у залізо/алмази лицарів.",
                        "+55% шкоди по латах, ламає броню на +2, глушить на 2.5с і збиває щит!"
                )
        ));

        // === РЯД 4: ШИПОВАНИЙ ЩИТ ТА ЛУСКАТА КІРАСА (slots 37..38) ===
        addEntry(new GuideEntry(
                "spiked_shield", 3, 37, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_NUGGET, Material.IRON_INGOT, Material.IRON_NUGGET,
                        Material.IRON_INGOT, Material.SHIELD, Material.IRON_INGOT,
                        Material.IRON_NUGGET, Material.IRON_INGOT, Material.IRON_NUGGET
                },
                List.of(
                        "Щит зі Сталевими Шипами: при блоці ближнього удару",
                        "повертає 3.5 колючої шкоди, відштовхує ворога та пускає кров."
                )
        ));

        addEntry(new GuideEntry(
                "scale_cuirass", 3, 38, StationType.WORKBENCH,
                new Material[]{
                        Material.LEATHER, Material.CHAIN, Material.LEATHER,
                        Material.IRON_INGOT, Material.CHAIN, Material.IRON_INGOT,
                        Material.IRON_INGOT, Material.IRON_INGOT, Material.IRON_INGOT
                },
                List.of(
                        "Середня Луската Кіраса: зменшує шкоду від стріл/куль на 25% і мечів на 15%.",
                        "Легша за важкі лати — не отримує бонусної контузії від бойових молотів!"
                )
        ));

        // =========================================================================
        // СТОРІНКА 4: НАВІГАЦІЯ (БЕЗ F3), СИГНАЛИ, МЛИН ТА ВИПІЧКА ХЛІБА
        // =========================================================================

        // === РЯД 1: СЕКСТАНТ, СИГНАЛЬНЕ ВОГНИЩЕ, БОЙОВИЙ РІГ (slots 10..12) ===
        addEntry(new GuideEntry(
                "brass_sextant", 4, 10, StationType.WORKBENCH,
                new Material[]{
                        null, Material.COPPER_INGOT, null,
                        Material.COPPER_INGOT, Material.COMPASS, Material.COPPER_INGOT,
                        null, Material.GLASS_PANE, null
                },
                List.of(
                        "Координати F3 вимкнено в усьому світі!",
                        "ПКМ — показує біом, курс, висоту, час дня та шлях до бази.",
                        "Shift + ПКМ — прив'язати точку бази/маяка в пам'ять Секстанта."
                )
        ));

        addEntry(new GuideEntry(
                "signal_bonfire", 4, 11, StationType.WORKBENCH,
                new Material[]{
                        null, Material.HAY_BLOCK, null,
                        Material.COAL_BLOCK, Material.CAMPFIRE, Material.COAL_BLOCK,
                        null, Material.HAY_BLOCK, null
                },
                List.of(
                        "Сигнальне Вогнище підіймає густий стовп диму до +48 блоків угору!",
                        "Подає тривогу на горизонті (500м) при запалюванні або роздуванні."
                )
        ));

        addEntry(new GuideEntry(
                "war_horn", 4, 12, StationType.WORKBENCH,
                new Material[]{
                        Material.COPPER_INGOT, null, Material.COPPER_INGOT,
                        null, Material.GOAT_HORN, null,
                        null, Material.GOLD_NUGGET, null
                },
                List.of(
                        "Бойовий Ріг Скликання: ПКМ лунає на 300 блоків і передає союзникам",
                        "точний напрямок та відстань до сурмача без координат F3!"
                )
        ));

        // === РЯД 2: БОРОШНО, ТІСТО, ПЕЧЕНИЙ ХЛІБ, М'ЯСНИЙ ПИРІГ (slots 19..22) ===
        addEntry(new GuideEntry(
                "wheat_flour", 4, 19, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.WHEAT, Material.WHEAT, Material.WHEAT,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Ванільний крафт хліба напряму з 3 пшениці вимкнено!",
                        "Змеліть 3 пшениці у 2 порції Пшеничного Борошна."
                )
        ));

        addEntry(new GuideEntry(
                "bread_dough", 4, 20, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.BONE_MEAL, Material.WATER_BUCKET, null,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Борошно + Відро води (або Пляшка води) = 2 порції Сирого Тіста.",
                        "Далі випікайте тісто в Печі чи Коптильні!"
                )
        ));

        addEntry(new GuideEntry(
                "baked_bread", 4, 21, StationType.FURNACE_SMOKER,
                new Material[]{
                        null, Material.CLAY_BALL, null,
                        null, Material.COAL, null,
                        null, null, null
                },
                List.of(
                        "Покладіть Сире Хлібне Тісто у Піч або Коптильню.",
                        "На виході отримаєте ароматний Хрусткий Печений Хліб!"
                )
        ));

        addEntry(new GuideEntry(
                "meat_pie", 4, 22, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.CLAY_BALL, Material.COOKED_BEEF, null,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Сире Тісто + Смажена яловичина/свинина/баранина.",
                        "Поживний гарячий пиріг: +6 голоду та +25% тепла тіла в мороз!"
                )
        ));

        addEntry(new GuideEntry(
                "royal_war_banner", 4, 13, StationType.WORKBENCH,
                new Material[]{
                        Material.GOLD_INGOT, Material.RED_WOOL, Material.GOLD_INGOT,
                        Material.IRON_INGOT, Material.RED_WOOL, Material.IRON_INGOT,
                        null, Material.STICK, null
                },
                List.of(
                        "Королівське стяго, що замінює вирізані Маяки та Провідники.",
                        "• Аура у 20 блоків: Стійкість I / Сила I / Швидкість I.",
                        "• Shift + ПКМ по поставленому стягу — переключення режиму."
                )
        ));

        addEntry(new GuideEntry(
                "black_powder", 3, 25, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.CHARCOAL, Material.CHARCOAL, Material.COAL,
                        Material.FLINT, null, null,
                        null, null, null
                },
                List.of(
                        "Середньовічний рецепт Пороху (дає 2x Порох) без кріперів:",
                        "• 2x Деревне вугілля + 1x Кам'яне вугілля + 1x Кремінь.",
                        "• Потрібен для Зарядів Гармат і всіх куль Мушкета."
                )
        ));
        // =========================================================================
        // СТОРІНКА 5: ФІЗІОЛОГІЯ, ОБЛОГОВА ТЕХНІКА, АРСЕНАЛ ТА ФЛОТ
        // =========================================================================

        // === РЯД 1: СПРАГА ТА ВОДА (slots 10..11) ===
        addEntry(new GuideEntry(
                "leather_waterskin", 5, 10, StationType.WORKBENCH,
                new Material[]{
                        null, Material.STRING, null,
                        Material.LEATHER, null, Material.LEATHER,
                        Material.LEATHER, Material.LEATHER, Material.LEATHER
                },
                List.of(
                        "Шкіряна Фляга на 4 ковтки чистої води.",
                        "Сиру воду з річки слід перекип'ятити над багаттям чи піччю (ПКМ)!"
                )
        ));

        addEntry(new GuideEntry(
                "well_pulley", 5, 11, StationType.WORKBENCH,
                new Material[]{
                        Material.OAK_LOG, Material.CHAIN, Material.OAK_LOG,
                        Material.OAK_FENCE, Material.BUCKET, Material.OAK_FENCE,
                        Material.COBBLESTONE, Material.COBBLESTONE, Material.COBBLESTONE
                },
                List.of(
                        "Колодязь із Корбою над водоймою дає кришталево чисту воду без хвороби.",
                        "Shift + ПКМ рукою біля річки — напитися сирої води з ризиком дизентерії."
                )
        ));

        // === РЯД 2: ТРЕБУШЕТ, ДРАБИНА, ГАК, ПАВЕЗА, МІНА (slots 19..23) ===
        addEntry(new GuideEntry(
                "trebuchet_kit", 5, 19, StationType.WORKBENCH,
                new Material[]{
                        Material.DARK_OAK_LOG, Material.CHAIN, Material.DARK_OAK_LOG,
                        Material.DARK_OAK_LOG, Material.IRON_BLOCK, Material.DARK_OAK_LOG,
                        Material.LEAD, null, Material.LEAD
                },
                List.of(
                        "Важкий 3D Требушет (дальність до 85 м).",
                        "Заряджається Кругляком чи Діжкою Смоли; Shift+ПКМ — прицілювання, Кресало — залп."
                )
        ));

        addEntry(new GuideEntry(
                "siege_ladder", 5, 20, StationType.WORKBENCH,
                new Material[]{
                        Material.STICK, null, Material.STICK,
                        Material.LADDER, Material.LADDER, Material.LADDER,
                        Material.STICK, null, Material.STICK
                },
                List.of(
                        "Штурмова Драбина: ПКМ по основі ворожого муру",
                        "миттєво викидає штурмові щаблі на 6 блоків угору!"
                )
        ));

        addEntry(new GuideEntry(
                "grappling_hook", 5, 21, StationType.WORKBENCH,
                new Material[]{
                        null, Material.IRON_INGOT, Material.IRON_INGOT,
                        null, Material.CHAIN, Material.IRON_INGOT,
                        Material.LEAD, null, null
                },
                List.of(
                        "Абордажний Гак-Кішка (18 м): ПКМ у ціль на стіні чи щоглі",
                        "стрімко підтягує бійця до верху укріплення!"
                )
        ));

        addEntry(new GuideEntry(
                "pavise_shield", 5, 22, StationType.WORKBENCH,
                new Material[]{
                        Material.OAK_PLANKS, Material.IRON_INGOT, Material.OAK_PLANKS,
                        Material.OAK_PLANKS, Material.SHIELD, Material.OAK_PLANKS,
                        null, Material.OAK_PLANKS, null
                },
                List.of(
                        "Станковий Щит-Павеза (80 HP): переносний дубовий щит 2 м заввишки,",
                        "що зупиняє ворожі стріли й мушкетні кулі на полі бою."
                )
        ));

        addEntry(new GuideEntry(
                "sapper_mine", 5, 23, StationType.WORKBENCH,
                new Material[]{
                        Material.GUNPOWDER, Material.STRING, Material.GUNPOWDER,
                        Material.GUNPOWDER, Material.BARREL, Material.GUNPOWDER,
                        Material.GUNPOWDER, Material.TNT, Material.GUNPOWDER
                },
                List.of(
                        "Саперна Порохова Міна: встановіть під браму чи мур",
                        "та підпаліть Кресалом (6 секунд до потужного прориву)."
                )
        ));

        // === РЯД 3: КОЛЧАН, ПІКА, ЦВАЙГАНДЕР (slots 28..30) ===
        addEntry(new GuideEntry(
                "leather_quiver", 5, 28, StationType.WORKBENCH,
                new Material[]{
                        Material.LEATHER, Material.STRING, Material.LEATHER,
                        Material.LEATHER, Material.TRIPWIRE_HOOK, Material.LEATHER,
                        null, Material.LEATHER, null
                },
                List.of(
                        "Колчан на 9 слотів: без нього в інвентарі поміститься не більше 8 стріл!",
                        "ПКМ у руці — заповнити; автоматично подає стріли при пострілі."
                )
        ));

        addEntry(new GuideEntry(
                "cavalry_pike", 5, 29, StationType.WORKBENCH,
                new Material[]{
                        null, null, Material.FLINT,
                        null, Material.STICK, null,
                        Material.IRON_INGOT, null, null
                },
                List.of(
                        "Протикінна Довга Піка: утримання Shift на місці утворює стіну пік,",
                        "яка скидає ворожих вершників із сідла (14 HP пробою)."
                )
        ));

        addEntry(new GuideEntry(
                "zweihander_claymore", 5, 30, StationType.WORKBENCH,
                new Material[]{
                        null, null, Material.IRON_INGOT,
                        Material.IRON_INGOT, Material.IRON_INGOT, null,
                        Material.STICK, Material.IRON_INGOT, null
                },
                List.of(
                        "Дворучний Цвайгандер (13 HP): широкий удар вражає до 3 ворогів.",
                        "У другій руці не можна тримати щит, а в тісних коридорах розмах падає."
                )
        ));

        // === РЯД 4: КОРАБЕЛЬ-КОГ (slot 37) ===
        addEntry(new GuideEntry(
                "royal_cog_ship", 5, 37, StationType.WORKBENCH,
                new Material[]{
                        Material.WHITE_WOOL, Material.CHAIN, Material.WHITE_WOOL,
                        Material.DARK_OAK_LOG, Material.CHAIN, Material.DARK_OAK_LOG,
                        Material.DARK_OAK_BOAT, Material.DARK_OAK_BOAT, Material.DARK_OAK_BOAT
                },
                List.of(
                        "Королівський Парусник-Ког: 3D вітрила, курс вітру, 27-слотовий трюм (Shift+ПКМ)",
                        "та бортовий фальконет (ПКМ із Залізним злитком)! Звичайні човни треба лагодити."
                )
        ));

        // =========================================================================
        // СТОРІНКА 6: СЕЗОНИ, ПОЛЮВАННЯ, ІНЖЕНЕРІЯ, РОЗВІДКА ТА ШЛЯХИ
        // =========================================================================

        // === РЯД 1: КОМПОСТ, НІЖ, ШКУРА, МОЛОТОК, СНІГОСТУПИ (slots 10..14) ===
        addEntry(new GuideEntry(
                "organic_compost", 6, 10, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.BONE_MEAL, Material.ROTTEN_FLESH, Material.DIRT,
                        Material.WHEAT_SEEDS, null, null,
                        null, null, null
                },
                List.of(
                        "Звичайне кісткове борошно більше не удобрює поля!",
                        "Органічний Компост прискорює ріст і лікує виснаження ґрунту (+35%)."
                )
        ));

        addEntry(new GuideEntry(
                "hunting_knife", 6, 11, StationType.WORKBENCH,
                new Material[]{
                        null, Material.IRON_INGOT, null,
                        null, Material.FLINT, null,
                        null, Material.STICK, null
                },
                List.of(
                        "Мисливський Ніж: великі звірі лишають тушу на землі замість миттєвого дропу.",
                        "Натисніть ПКМ ножем по туші, щоб зняти Сиру Шкуру та м'ясо!"
                )
        ));

        addEntry(new GuideEntry(
                "raw_hide", 6, 12, StationType.BOILING_CAULDRON,
                new Material[]{
                        null, Material.IRON_SWORD, null,
                        Material.OAK_LOG, Material.WATER_BUCKET, Material.OAK_LOG,
                        null, Material.CAULDRON, null
                },
                List.of(
                        "Сиру Шкуру отримують із туші здобичі (ПКМ Мисливським Ножем).",
                        "Дублення: ПКМ колодою у Чан з водою -> ПКМ Сирою Шкурою (15с) = Шкіра!"
                )
        ));

        addEntry(new GuideEntry(
                "prospecting_pick", 6, 13, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_INGOT, Material.IRON_INGOT, null,
                        null, Material.STICK, null,
                        null, Material.STICK, null
                },
                List.of(
                        "Геологічний Молоток: ПКМ по каменю досліджує породу на 8 м",
                        "і показує мінеральну жилу чанку. У горах багаті жили, в низинах менше!"
                )
        ));

        addEntry(new GuideEntry(
                "snowshoes", 6, 14, StationType.WORKBENCH,
                new Material[]{
                        Material.STICK, null, Material.STICK,
                        Material.LEATHER, Material.STICK, Material.LEATHER,
                        Material.STRING, null, Material.STRING
                },
                List.of(
                        "Плетені Снігоступи: захищають від в'язнення у зимовому снігу",
                        "та дозволяють не провалюватися в пухкий сніг."
                )
        ));

        // === РЯД 2: ВІТРЯК, ВОДЯНЕ КОЛЕСО, МІСТ, ПІДЙОМНИК (slots 19..22) ===
        addEntry(new GuideEntry(
                "windmill_core", 6, 19, StationType.WORKBENCH,
                new Material[]{
                        Material.OAK_PLANKS, Material.OAK_FENCE, Material.OAK_PLANKS,
                        Material.OAK_FENCE, Material.IRON_INGOT, Material.OAK_FENCE,
                        Material.OAK_PLANKS, Material.OAK_FENCE, Material.OAK_PLANKS
                },
                List.of(
                        "Вітряний Млин: автоматично меле пшеницю з сусідньої скрині в борошно",
                        "та піддуває печі в радіусі 6 блоків."
                )
        ));

        addEntry(new GuideEntry(
                "waterwheel_core", 6, 20, StationType.WORKBENCH,
                new Material[]{
                        Material.DARK_OAK_SLAB, Material.DARK_OAK_PLANKS, Material.DARK_OAK_SLAB,
                        Material.DARK_OAK_PLANKS, Material.IRON_INGOT, Material.DARK_OAK_PLANKS,
                        Material.DARK_OAK_SLAB, Material.DARK_OAK_PLANKS, Material.DARK_OAK_SLAB
                },
                List.of(
                        "Водяне Колесо: поставте біля течії води для безперервного помелу зерна",
                        "та прискорення плавки в горнах поруч."
                )
        ));

        addEntry(new GuideEntry(
                "drawbridge_winch", 6, 21, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_INGOT, Material.IRON_INGOT, Material.IRON_INGOT,
                        Material.OAK_LOG, Material.GRINDSTONE, Material.OAK_LOG,
                        null, Material.STICK, null
                },
                List.of(
                        "Лебідка Розвідного Мосту: ПКМ або важіль поруч висуває чи ховає",
                        "міцний дубовий міст довжиною до 6 блоків!"
                )
        ));

        addEntry(new GuideEntry(
                "scaffolding_pulley", 6, 22, StationType.WORKBENCH,
                new Material[]{
                        null, Material.IRON_INGOT, null,
                        Material.SCAFFOLDING, Material.SCAFFOLDING, Material.SCAFFOLDING,
                        Material.STRING, null, Material.STRING
                },
                List.of(
                        "Будівельний Блок-Підйомник: швидке підняття майстра вздовж муру.",
                        "Увага: кам'яний навис >= 6 блоків без колони під ним обвалюється!"
                )
        ));

        // === РЯД 3: ПЛАЩ, СОКІЛ, ТАЙНИК (slots 28..30) ===
        addEntry(new GuideEntry(
                "scout_cloak", 6, 28, StationType.WORKBENCH,
                new Material[]{
                        Material.LEATHER, null, Material.LEATHER,
                        Material.GREEN_WOOL, Material.LEATHER, Material.BLACK_DYE,
                        Material.GREEN_WOOL, null, Material.GREEN_WOOL
                },
                List.of(
                        "Плащ Розвідника: приховує ваш нікнейм уночі та при присіданні.",
                        "Також паперові мапи тепер без GPS-точки гравця!"
                )
        ));

        addEntry(new GuideEntry(
                "hunting_falcon", 6, 29, StationType.WORKBENCH,
                new Material[]{
                        null, Material.FEATHER, null,
                        Material.LEATHER, Material.GOLD_INGOT, Material.LEATHER,
                        null, Material.STRING, null
                },
                List.of(
                        "Мисливський Сокіл: ПКМ свистом перехоплює ворожих поштових голубів у небі (90 м)!",
                        "Також поштових голубів можна збивати влучною стрілою в повітрі."
                )
        ));

        addEntry(new GuideEntry(
                "secret_floor_stash", 6, 30, StationType.WORKBENCH,
                new Material[]{
                        Material.OAK_PLANKS, Material.OAK_PLANKS, Material.OAK_PLANKS,
                        Material.OAK_PLANKS, Material.CHEST, Material.OAK_PLANKS,
                        Material.OAK_PLANKS, Material.IRON_NUGGET, Material.OAK_PLANKS
                },
                List.of(
                        "Скритий Тайник Підлоги: виглядає як звичайна дубова дошка.",
                        "Shift + ПКМ відкриває потайний схов на 9 слотів!"
                )
        ));

        // === РЯД 4: ЛЮТНЯ, БАРАБАН (slots 37..38) ===
        addEntry(new GuideEntry(
                "medieval_lute", 6, 37, StationType.WORKBENCH,
                new Material[]{
                        null, null, Material.STICK,
                        null, Material.OAK_PLANKS, Material.STRING,
                        Material.BOWL, Material.OAK_PLANKS, null
                },
                List.of(
                        "Лютня Трубадура: ПКМ грає акорди, відновлює витривалість",
                        "і лікує союзників поруч із запаленим багаттям таверни."
                )
        ));

        addEntry(new GuideEntry(
                "war_drum", 6, 38, StationType.WORKBENCH,
                new Material[]{
                        Material.LEATHER, Material.LEATHER, Material.LEATHER,
                        Material.DARK_OAK_PLANKS, Material.NOTE_BLOCK, Material.DARK_OAK_PLANKS,
                        Material.DARK_OAK_PLANKS, Material.DARK_OAK_PLANKS, Material.DARK_OAK_PLANKS
                },
                List.of(
                        "Бойовий Барабан: ПКМ піднімає бойовий дух (Швидкість + Сила + Витривалість).",
                        "Обережно на шляхах: дзвін монет приваблює розбійників!"
                )
        ));

        // =========================================================================
        // СТОРІНКА 7: КАМ'ЯНА ДОБА, ВОГОНЬ, РИБОЛОВЛЯ ТА МЕД/МОЛОКО
        // =========================================================================

        // === РЯД 1: КРЕМІННІ ЗНАРЯДДЯ (slots 10..15) ===
        addEntry(new GuideEntry(
                "flint_hatchet", 7, 10, StationType.WORKBENCH,
                new Material[]{
                        Material.FLINT, Material.STRING, null,
                        null, Material.STICK, null,
                        null, null, null
                },
                List.of(
                        "Кремінний Тесак (2×2): необхідний первісний інструмент",
                        "для першої заготівлі дерева (голіруч стовбури не ламаються)."
                )
        ));

        addEntry(new GuideEntry(
                "flint_pickaxe", 7, 11, StationType.WORKBENCH,
                new Material[]{
                        Material.FLINT, Material.STRING, Material.FLINT,
                        null, Material.STICK, null,
                        null, Material.STICK, null
                },
                List.of(
                        "Кремінне Кайло: замінює ванільне дерев'яне та кам'яне кайло.",
                        "Добуває камінь, вугілля і перші залізні жили."
                )
        ));

        addEntry(new GuideEntry(
                "flint_axe", 7, 12, StationType.WORKBENCH,
                new Material[]{
                        Material.FLINT, Material.FLINT, null,
                        Material.STRING, Material.STICK, null,
                        null, Material.STICK, null
                },
                List.of("Кремінна Сокира: міцна сокира кам'яної доби для швидкої валки.")
        ));

        addEntry(new GuideEntry(
                "flint_shovel", 7, 13, StationType.WORKBENCH,
                new Material[]{
                        null, Material.FLINT, null,
                        null, Material.STRING, null,
                        null, Material.STICK, null
                },
                List.of("Кремінна Лопата: прискорює викопування гравію (кремінь) і черв'яків.")
        ));

        addEntry(new GuideEntry(
                "flint_sword", 7, 14, StationType.WORKBENCH,
                new Material[]{
                        null, Material.FLINT, null,
                        Material.FLINT, Material.STRING, Material.FLINT,
                        null, Material.STICK, null
                },
                List.of("Кремінний Кинджал: початковий клинок для полювання й захисту.")
        ));

        addEntry(new GuideEntry(
                "flint_hoe", 7, 15, StationType.WORKBENCH,
                new Material[]{
                        Material.FLINT, Material.STRING, null,
                        null, Material.STICK, null,
                        null, Material.STICK, null
                },
                List.of("Кремінна Мотика: обробка землі кам'яної доби.")
        ));

        // === РЯД 2: ВОГОНЬ БЕЗ МАГІЇ (slots 19..20) ===
        addEntry(new GuideEntry(
                "unlit_torch", 7, 19, StationType.WORKBENCH,
                new Material[]{
                        Material.COAL, null, null,
                        Material.STICK, null, null,
                        null, null, null
                },
                List.of(
                        "Незапалений Смолоскип (×4): також крафтиться з деревним вугіллям.",
                        "Запаліть ПКМ об багаття, піч або кресалом/свердлом у лівій руці!"
                )
        ));

        addEntry(new GuideEntry(
                "fire_drill", 7, 20, StationType.WORKBENCH,
                new Material[]{
                        Material.STICK, null, null,
                        Material.STICK, null, null,
                        null, null, null
                },
                List.of(
                        "Свердло для Вогню (Дві Палиці): утримуйте ПКМ 4 сек по блоку,",
                        "щоб висікти іскру (шанс 65%) або запалити смолоскип у лівій руці."
                )
        ));

        // === РЯД 3: РЕАЛІСТИЧНА РИБОЛОВЛЯ (slots 28..29) ===
        addEntry(new GuideEntry(
                "fish_trap", 7, 28, StationType.WORKBENCH,
                new Material[]{
                        Material.STICK, Material.STRING, null,
                        Material.STRING, null, Material.STRING,
                        null, Material.STICK, Material.STRING
                },
                List.of(
                        "Рибальська Верша: встановлюється у водоймі (≥3 боки води, глибина ≥2).",
                        "Ловить рибу кожні 10 хв, або кожні 3 хв із Черв'яком усередині!"
                )
        ));

        addEntry(new GuideEntry(
                "earthworm", 7, 29, StationType.FORAGE_SOIL,
                new Material[]{
                        Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT,
                        null, Material.IRON_SHOVEL, null,
                        null, null, null
                },
                List.of(
                        "Дощовий Черв'як: викопується лопатою чи мотикою із землі/дерну (14%).",
                        "Потрібен у лівій руці для риболовлі або як наживка у Вершу!"
                )
        ));

        // === РЯД 4: МЕДИЦИНА ТА МОЛОЧНІ ПРОДУКТИ (slots 37..38) ===
        addEntry(new GuideEntry(
                "honey_bandage", 7, 37, StationType.WORKBENCH,
                new Material[]{
                        Material.STRING, null, Material.STRING,
                        Material.PAPER, Material.HONEY_BOTTLE, Material.PAPER,
                        null, Material.STRING, null
                },
                List.of(
                        "Медова Пов'язка: замість сирого меду зупиняє кровотечу (-600 тіків),",
                        "лікує +4 HP і накладає Регенерацію II на себе або союзника."
                )
        ));

        addEntry(new GuideEntry(
                "sour_cheese", 7, 38, StationType.DAIRY_SPOIL,
                new Material[]{
                        null, null, null,
                        null, Material.MILK_BUCKET, null,
                        null, null, null
                },
                List.of(
                        "Кислий Сир: свіже молоко скисає в інвентарі за 20 хв,",
                        "перетворюючись на поживний сир із поверненням відра."
                )
        ));

        // =========================================================================
        // СТОРІНКА 8: БУЛАТ, МОДИФІКАЦІЇ ЗБРОЇ, ВАРТА ТА ВІЗКИ
        // =========================================================================

        // === РЯД 1: БУЛАТ ТА БЕЗМАГІЧНЕ КОВАЛЬСТВО (slots 10..13) ===
        addEntry(new GuideEntry(
                "bulat_blank", 8, 10, StationType.WORKBENCH,
                new Material[]{
                        null, Material.DIAMOND, null,
                        Material.DIAMOND, Material.IRON_BLOCK, Material.DIAMOND,
                        null, Material.CHARCOAL, null
                },
                List.of(
                        "Заготовка Булатного Клинка: перший крок до алмазного клинка.",
                        "Розжарте її у печі/горні до 500–850°C для проковки!"
                )
        ));

        addEntry(new GuideEntry(
                "damascus_bulat_sword", 8, 11, StationType.FORGE_ANVIL,
                new Material[]{
                        null, Material.WATER_BUCKET, null,
                        null, Material.IRON_INGOT, null,
                        null, Material.ANVIL, null
                },
                List.of(
                        "Булатний Меч (єдиний спосіб отримати алмазний клинок):",
                        "Розжарену Заготовку Булату прокуйте молотом ≥5 разів і загартуйте у воді!"
                )
        ));

        addEntry(new GuideEntry(
                "heavy_pommel", 8, 12, StationType.WORKBENCH,
                new Material[]{
                        null, Material.IRON_INGOT, null,
                        Material.IRON_INGOT, Material.IRON_BLOCK, Material.IRON_INGOT,
                        null, Material.IRON_NUGGET, null
                },
                List.of(
                        "Важке Навершя: поєднайте на ковадлі з мечем/сокирою (+1.5 шкоди,",
                        "оглушення цілі Сповільненням II і збиття ворожого щита)."
                )
        ));

        addEntry(new GuideEntry(
                "oiled_bowstring", 8, 13, StationType.WORKBENCH,
                new Material[]{
                        null, Material.STRING, null,
                        Material.STRING, Material.HONEYCOMB, Material.STRING,
                        null, Material.STRING, null
                },
                List.of(
                        "Промаслена Тятива: поєднайте на ковадлі з луком чи арбалетом.",
                        "+22% швидкості стріли (+28% у дощ) без магічних чарів!"
                )
        ));

        // === РЯД 2: ВАРТА ТА СИГНАЛИ (slots 19..20) ===
        addEntry(new GuideEntry(
                "golem_guard_contract", 8, 19, StationType.WORKBENCH,
                new Material[]{
                        Material.IRON_INGOT, Material.GOLD_INGOT, Material.IRON_INGOT,
                        Material.PAPER, Material.CARVED_PUMPKIN, Material.PAPER,
                        null, Material.IRON_INGOT, null
                },
                List.of(
                        "Грамота Найманого Вартового: Золотий Флорин по центру зверху.",
                        "ПКМ по землі закликає Залізного Вартового для охорони бази."
                )
        ));

        addEntry(new GuideEntry(
                "signal_flare", 8, 20, StationType.WORKBENCH,
                new Material[]{
                        null, Material.GUNPOWDER, null,
                        Material.PAPER, Material.RED_DYE, Material.PAPER,
                        null, Material.STICK, null
                },
                List.of(
                        "Сигнальна Ракета (×2): заміна ванільним феєрверкам.",
                        "Запускає високий димово-вогняний стовп і сповіщає союзників (до 320м)!"
                )
        ));

        // === РЯД 3: КАРАВАНИ ТА ПИСЬМО (slots 28..29) ===
        addEntry(new GuideEntry(
                "hand_cart", 8, 28, StationType.WORKBENCH,
                new Material[]{
                        Material.OAK_PLANKS, null, Material.OAK_PLANKS,
                        Material.OAK_PLANKS, Material.CHEST, Material.OAK_PLANKS,
                        Material.STICK, null, Material.STICK
                },
                List.of(
                        "Ручний Візок (27 слотів): ПКМ — тягнути слідом, Shift+ПКМ — відкрити.",
                        "Дозволяє перевозити важке каміння й руду попри ліміт 16 шт. у кишені!"
                )
        ));

        addEntry(new GuideEntry(
                "ink_quill", 8, 29, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.FEATHER, Material.INK_SAC, Material.PAPER,
                        null, null, null,
                        null, null, null
                },
                List.of(
                        "Перо з Чорнилом (заміна ванільним біркам):",
                        "Підпишіть Перо на ковадлі та натисніть ПКМ по тварині чи голуб'ятні."
                )
        ));

        // === РЯД 4: ПРИВАЛ БІЛЯ ВОГНИЩА (slots 37..38) ===
        addEntry(new GuideEntry(
                "herbal_tea", 8, 37, StationType.SHAPELESS_WORKBENCH,
                new Material[]{
                        Material.BOWL, Material.DANDELION, Material.SWEET_BERRIES,
                        Material.FERN, null, null,
                        null, null, null
                },
                List.of(
                        "Запашний Трав'яний Чай: зігріває, прибирає втому",
                        "й відновлює +25 стаміни (+35 біля запаленого багаття)!"
                )
        ));

        addEntry(new GuideEntry(
                "smoking_pipe", 8, 38, StationType.WORKBENCH,
                new Material[]{
                        null, null, Material.BOWL,
                        null, Material.STICK, null,
                        Material.DRIED_KELP, null, null
                },
                List.of(
                        "Дерев'яна Люлька: розкуріть біля багаття або кресалом (Сушена Ламінарія).",
                        "Миттєво відновлює +35 стаміни та знімає страх/темряву!"
                )
        ));
    }

    private void addEntry(GuideEntry entry) {
        entries.put(entry.id(), entry);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        unlockVanillaRecipeBook(event.getPlayer());
    }

    public void unlockVanillaRecipeBook(Player player) {
        List<NamespacedKey> toUnlock = new ArrayList<>();
        Bukkit.recipeIterator().forEachRemaining(recipe -> {
            if (recipe instanceof org.bukkit.Keyed keyed) {
                NamespacedKey key = keyed.getKey();
                if (key.getNamespace().equalsIgnoreCase(plugin.getName())) {
                    toUnlock.add(key);
                }
            }
        });
        if (!toUnlock.isEmpty()) {
            player.discoverRecipes(toUnlock);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Ця команда доступна лише гравцям у грі.", NamedTextColor.RED));
            return true;
        }

        if (args.length > 0) {
            String query = args[0].toLowerCase(Locale.ROOT);
            if ("2".equals(query) || "page2".equals(query)) {
                openMainGuideGui(player, 2);
                return true;
            }
            if ("3".equals(query) || "page3".equals(query)) {
                openMainGuideGui(player, 3);
                return true;
            }
            if ("4".equals(query) || "page4".equals(query)) {
                openMainGuideGui(player, 4);
                return true;
            }
            if ("5".equals(query) || "page5".equals(query)) {
                openMainGuideGui(player, 5);
                return true;
            }
            if ("6".equals(query) || "page6".equals(query)) {
                openMainGuideGui(player, 6);
                return true;
            }
            if ("7".equals(query) || "page7".equals(query)) {
                openMainGuideGui(player, 7);
                return true;
            }
            if ("8".equals(query) || "page8".equals(query)) {
                openMainGuideGui(player, 8);
                return true;
            }
            GuideEntry target = entries.get(query);
            if (target != null) {
                openRecipeDetailGui(player, target);
                return true;
            }
        }

        openMainGuideGui(player, 1);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return entries.keySet().stream()
                    .filter(k -> k.startsWith(prefix))
                    .toList();
        }
        return List.of();
    }

    public void openMainGuideGui(Player player, int page) {
        int currentPage = Math.max(1, Math.min(8, page));
        GuideInventoryHolder holder = new GuideInventoryHolder(GuiMode.MAIN, null, currentPage);
        Inventory inv = Bukkit.createInventory(
                holder,
                54,
                Component.text("Книга Ремесел Nestorium (Стор. " + currentPage + "/8)", NamedTextColor.DARK_GRAY)
                        .decoration(TextDecoration.BOLD, true)
        );
        holder.setInventory(inv);

        ItemStack borderPane = createGlass(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 54; i++) {
            inv.setItem(i, borderPane);
        }

        if (currentPage == 1) {
            inv.setItem(9, createCategoryBadge(
                    Material.DISPENSER,
                    "Облогова Артилерія",
                    List.of("Бомбарда з балістичним прицілом,", "банник, картузи та 3 типи ядер.")
            ));
            inv.setItem(18, createCategoryBadge(
                    Material.ANVIL,
                    "Ковальство, Коні та Ліс",
                    List.of("Кування розжареної криці (850°C),", "підкови, сакви мулів і валка лісу.")
            ));
            inv.setItem(27, createCategoryBadge(
                    Material.BARREL,
                    "Провізія, Льохи та Бродіння",
                    List.of("Виварювання солі, солонина,", "холодні погреби та бочковий ель/вино.")
            ));
            inv.setItem(36, createCategoryBadge(
                    Material.CHAIN,
                    "Правосуддя та Пошта",
                    List.of("Важкі залізні кайдани, ключі,", "сургучні укази та поштові голуби.")
            ));
        } else if (currentPage == 2) {
            inv.setItem(9, createCategoryBadge(
                    Material.LAVA_BUCKET,
                    "Фортечна Оборона та Штурм",
                    List.of("Кипляча смола, підйомні герси на ланцюгах,", "кілки, облоговий/колісний таран та болти-бодкіни.")
            ));
            inv.setItem(18, createCategoryBadge(
                    Material.GOLD_INGOT,
                    "Монетний Двір Нестора",
                    List.of("Іменний чекан власника світу,", "Срібні Денарії та Золоті Флорини.")
            ));
            inv.setItem(27, createCategoryBadge(
                    Material.LANTERN,
                    "Шахтна Справа та Обвали",
                    List.of("Олійні ліхтарі з індикатором метану", "та дерев'яні кріплення склепінь.")
            ));
            inv.setItem(36, createCategoryBadge(
                    Material.PAPER,
                    "Польова Хірургія та Трави",
                    List.of("Лляні бинти, компреси, шини для ніг", "та припікання ран розжареною крицею.")
            ));
        } else if (currentPage == 3) {
            inv.setItem(9, createCategoryBadge(
                    Material.CAULDRON,
                    "Важка Артилерія (Типи Гармат)",
                    List.of("Мортира (+35°..+78°), снайперська Кулеврина", "та 5-ствольна органна пушка Рибадекін.")
            ));
            inv.setItem(18, createCategoryBadge(
                    Material.IRON_HOE,
                    "Вогнепальна Зброя (5 Типів Куль)",
                    List.of("Аркебуз + Свинцева, Картеч, Бронебійна,", "Запалювальна й Експансивна кулі (Shift+ЛКМ).")
            ));
            inv.setItem(27, createCategoryBadge(
                    Material.IRON_AXE,
                    "Древкова та Ударна Зброя",
                    List.of("Алебарда (скидає вершників), Ціп крізь щит,", "Кавалерійський спис та Бойовий молот.")
            ));
            inv.setItem(36, createCategoryBadge(
                    Material.SHIELD,
                    "Середня Броня та Ковані Щити",
                    List.of("Щит зі сталевими шипами", "та Луската кіраса проти стріл і куль.")
            ));
        } else if (currentPage == 4) {
            inv.setItem(9, createCategoryBadge(
                    Material.COMPASS,
                    "Навігація та Сигнали (Без F3)",
                    List.of("Мідний секстант (координати F3 вимкнено),", "сигнальне вогнище (48м диму) та бойовий ріг.")
            ));
            inv.setItem(18, createCategoryBadge(
                    Material.BREAD,
                    "Млин, Тісто та Випічка Хліба",
                    List.of("Борошно з пшениці, заміс тіста з водою,", "випічка у печі/коптильні та м'ясний пиріг.")
            ));
            inv.setItem(27, createCategoryBadge(
                    Material.PACKED_ICE,
                    "Гіпотермія, Темрява та Вага",
                    List.of("Замерзання без шкіри/вогню/елю, темні печери", "без смолоскипа і навантаження від інвентарю.")
            ));
            inv.setItem(36, createCategoryBadge(
                    Material.ENDER_EYE,
                    "Вирізана Магія та Анти-Абузи",
                    List.of("Правила чистого середньовіччя Nestorium", "без телепортів, чарів та ферм-експлойтів.")
            ));

            inv.setItem(28, createCategoryBadge(
                    Material.LANTERN,
                    "Гіпотермія, Сезони і Темрява",
                    List.of(
                            "• Холод: крижана вода, дощ і сніжні гори",
                            "  студять тіло (гріє шкіра, багаття та ель/мед).",
                            "• Зима/Гори: посіви ростуть у 4 рази повільніше",
                            "  без тепла багаття чи печі поруч.",
                            "• Підземелля/ніч: без світла в руках — Тьма!"
                    )
            ));
            inv.setItem(29, createCategoryBadge(
                    Material.CHEST,
                    "Смерть, Бій, Вода та Шахти",
                    List.of(
                            "• Після смерті з'являється Могильна Скриня на 20 хв.",
                            "• PvP Combat Tag (18с): вихід із гри = миттєва смерть.",
                            "• Анти-MLG: відро води з >8.5м ламає ноги!",
                            "• Руда плавиться 2.5x довше; сон вимагає всіх гравців."
                    )
            ));
            inv.setItem(37, createCategoryBadge(
                    Material.BARRIER,
                    "Заборонені Ванільні Речі",
                    List.of(
                            "• ВИРІЗАНО: Вимір Енду, Елітри, Ендер-кристали, Хорус.",
                            "• ВИРІЗАНО: Ендер-перлини, Маяки, Провідники, Вітряний заряд, Булава, Riptide.",
                            "• ВИРІЗАНО: Стіл зачарувань, Зельєварка, Незерит, Тотеми, Чар-яблука.",
                            "• ВИРІЗАНО: Ендер-скрині, Шалкери, Mending/Infinity/Flame.",
                            "• ВИРІЗАНО: Криго-човни, ферми ґолемів, безкінечна 2x2 вода."
                    )
            ));
            inv.setItem(38, createCategoryBadge(
                    Material.IRON_NUGGET,
                    "Редстоун, Незер та Торгівля Монетами",
                    List.of(
                            "• ВИРІЗАНО: Поршні, Воронки, Спостерігачі, Автокрафтер, Редстоун-схеми.",
                            "  (Доступні лише прості важелі й кнопки для воріт/пасток.)",
                            "• НЕЗЕР І МОБИ: Портали закриті (лише івенти); Кріпери/Ендермени/Фантоми/Візер вирізані.",
                            "• ЖИТЕЛІ: Без алмазного краму, лише Срібні Денарії / Золоті Флорини,",
                            "  потрібен простір (>=6 клітинок) та ліжко замість кліток 1x1; ходять Каравани!"
                    )
            ));
        } else if (currentPage == 5) {
            inv.setItem(9, createCategoryBadge(
                    Material.POTION,
                    "Фізіологія, Спрага та Відродження",
                    List.of(
                            "• Ванільний авто-хіл від ситості вимкнено (відновлення: багаття, ліжко, медицина).",
                            "• Шкіряна Фляга (4 ковтки), кип'ятіння, Колодязь або річка (ризик дизентерії).",
                            "• Смужка Витривалості, злам стійки щита, важка броня тоне у воді, слабкість після смерті."
                    )
            ));
            inv.setItem(18, createCategoryBadge(
                    Material.DARK_OAK_LOG,
                    "Важка Облога та Штурм",
                    List.of("Требушет (каміння/смола), штурмові драбини 6 м,", "гак-кішка, станкові щити-павези та саперні міни.")
            ));
            inv.setItem(27, createCategoryBadge(
                    Material.LEATHER_HORSE_ARMOR,
                    "Арсенал, Колчан і Вм'ятини",
                    List.of("У кишені макс. 8 стріл (потрібен Колчан на 9 слотів),", "протикінна піка, Цвайгандер, знос/рихтування лат на ковадлі.")
            ));
            inv.setItem(36, createCategoryBadge(
                    Material.DARK_OAK_CHEST_BOAT,
                    "Мореплавство та Королівський Ког",
                    List.of("Звичайні човни більше не складаються в кишеню — будуйте судно", "Королівський Ког з 3D вітрилами, трюмом на 27 слотів і фальконетом!")
            ));
        } else if (currentPage == 6) {
            inv.setItem(9, createCategoryBadge(
                    Material.WHEAT,
                    "Сезони, Сівозміна, Полювання та Геологія",
                    List.of(
                            "• 4 пори року (по 7 діб); взимку відкриті посіви мерзнуть без теплиці/багаття.",
                            "• Туші звірів розробляються Ножем -> Сира Шкура -> дублення з корою в чані.",
                            "• Вугільні ями, випарювання Солі, Снігоступи та згасання вогню під зливою."
                    )
            ));
            inv.setItem(18, createCategoryBadge(
                    Material.FLETCHING_TABLE,
                    "Механіка, Млини та Будівництво",
                    List.of("Вітряні та Водяні Млини (мелють борошно й роздувають печі),", "розвідні мости, підйомники та обвал нависів >= 6 блоків.")
            ));
            inv.setItem(27, createCategoryBadge(
                    Material.FEATHER,
                    "Розвідка, Сліди Злочинів та Таємниці",
                    List.of("Присівши чи з Ліхтарем видно сліди зламу та крові (10 хв);", "Плащ Розвідника ховає нік, мапи без GPS, Тайник, перехоплення голубів!")
            ));
            inv.setItem(36, createCategoryBadge(
                    Material.DIRT_PATH,
                    "Стежки, Музика, Шепіт і Розбійники",
                    List.of(
                            "• Динамічні протоптані стежки від ваги вершників/броні й дощу (і заростання без руху)!",
                            "• Чат: '.' або '?' = [Шепіт 8 м], звичайний = [Локально], '!' = [Крик 260 м].",
                            "• Лютня/Барабан біля таверни та засідки розбійників, якщо носите багато монет."
                    )
            ));
        } else if (currentPage == 7) {
            inv.setItem(9, createCategoryBadge(
                    Material.FLINT,
                    "Кам'яна Доба (Старт без Дерев)",
                    List.of(
                            "• Ручна рубка дерев і дерев'яні/камінні ванільні знаряддя вимкнено.",
                            "• Листя дає Палиці (22%), Гравій дає Кремінь (28%).",
                            "• Перші знаряддя робляться з Кременю, Нитки та Палиць!"
                    )
            ));
            inv.setItem(18, createCategoryBadge(
                    Material.CAMPFIRE,
                    "Реалістичний Вогонь та Вода",
                    List.of(
                            "• Смолоскипи крафтяться незапаленими; паліть від багаття чи Свердла.",
                            "• Підводні двері/знаки більше не тримають повітря (ви дихаєте під водою чесно)!",
                            "• Відро води гасить вогонь у радіусі 3 блоків; дахи горять швидко."
                    )
            ));
            inv.setItem(27, createCategoryBadge(
                    Material.FISHING_ROD,
                    "Рибальство та Пастки-Верші",
                    List.of(
                            "• Потрібна водойма ≥5×5 і глибина ≥2 + наживка у лівій руці (Черв'як).",
                            "• Магічні книги, луки та бірки з риболовлі повністю видалені!",
                            "• Пастка-Верша ловить рибу пасивно (швидше з Черв'яком усередині)."
                    )
            ));
            inv.setItem(36, createCategoryBadge(
                    Material.MILK_BUCKET,
                    "Молоко, Сир, Мед та Отрута",
                    List.of(
                            "• Молоко/Мед більше НЕ знімають отруєння; молоко кисне за 20 хв у Кислий Сир.",
                            "• Сире м'ясо, риба й картопля викликають жорстке отруєння.",
                            "• Для лікування використовуйте Медову Пов'язку або Польову Хірургію."
                    )
            ));
        } else if (currentPage == 8) {
            inv.setItem(9, createCategoryBadge(
                    Material.DIAMOND_SWORD,
                    "Булат і Безмагічна Ковка",
                    List.of(
                            "• Ванільний алмазний меч і лати заборонено; чари ≥II рівня вирізано.",
                            "• Заготовку Булату треба розжарити (500–850°C), проковано ≥5× і загартовано!",
                            "• Брусок (+1.5/40 уд.), Важке Навершя та Промаслена Тятива без магії."
                    )
            ));
            inv.setItem(18, createCategoryBadge(
                    Material.SPYGLASS,
                    "Оптика, Ракети та Загрози Світу",
                    List.of(
                            "• Приціл Підзорної Труби показує сторони світу, дистанцію, HP та лати ворогів.",
                            "• Бріз, Болотник, Відьма, Гаст, Вартовий (океан), Ворден і Спавнери вимкнені!",
                            "• Наймайте Залізного Вартового по контракту; сигнальте Ракетами без F3."
                    )
            ));
            inv.setItem(27, createCategoryBadge(
                    Material.CHEST_MINECART,
                    "Обмеження Ваги та Візок на 27 Слотів",
                    List.of(
                            "• Важкі ресурси (камінь/руди/злитки/дерево) стакаються лише до 16 шт.",
                            "• У кишені можна нести максимум 3 скрині чи діжки.",
                            "• Будуйте тягловий Ручний Візок (27 слотів) для далеких експедицій!"
                    )
            ));
            inv.setItem(36, createCategoryBadge(
                    Material.MUSHROOM_STEW,
                    "Стрибки в Воду, Письмо та Привал",
                    List.of(
                            "• Падіння у воду з висоти >12 м завдає жорсткого удару й переломів.",
                            "• Заміна ванільним бірок — Перо з Чорнилом; у поході зігрійте Чай і Люльку."
                    )
            ));
        }

        for (GuideEntry entry : entries.values()) {
            if (entry.page() != currentPage) continue;
            ItemStack base = plugin.createCustomItem(entry.id(), 1);
            if (base == null) continue;
            ItemStack icon = base.clone();
            ItemMeta meta = icon.getItemMeta();
            if (meta != null) {
                if ("black_powder".equals(entry.id())) {
                    meta.displayName(Component.text("Чорний Порох (x2)", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false)
                            .decoration(TextDecoration.BOLD, true));
                }
                List<Component> lore = meta.hasLore() && meta.lore() != null
                        ? new ArrayList<>(meta.lore())
                        : new ArrayList<>();
                if ("black_powder".equals(entry.id())) {
                    lore.add(Component.text("Середньовічний порох із деревного вугілля, вугілля та кременю.", NamedTextColor.GRAY)
                            .decoration(TextDecoration.ITALIC, false));
                }
                lore.add(Component.empty());
                lore.add(Component.text("Спосіб отримання: ", NamedTextColor.GRAY)
                        .append(Component.text(entry.station().title(), NamedTextColor.GOLD))
                        .decoration(TextDecoration.ITALIC, false));
                lore.add(Component.text("▶ Натисніть ЛКМ, щоб відкрити схему крафту", NamedTextColor.GREEN)
                        .decoration(TextDecoration.BOLD, true)
                        .decoration(TextDecoration.ITALIC, false));
                if (NestoriumKeys.isOwner(player)) {
                    lore.add(Component.text("▶ Натисніть ПКМ, щоб одразу взяти предмет (Nestor_Churin)", NamedTextColor.AQUA)
                            .decoration(TextDecoration.ITALIC, false));
                }
                meta.lore(lore);
                meta.getPersistentDataContainer().set(guideEntryKey, PersistentDataType.STRING, entry.id());
                icon.setItemMeta(meta);
            }
            inv.setItem(entry.slot(), icon);
        }

        // Page navigation buttons (1 <-> 8)
        if (currentPage > 1) {
            int prevPage = currentPage - 1;
            ItemStack prevBtn = createCategoryBadge(
                    Material.ARROW,
                    "← Сторінка " + prevPage + " / 8",
                    List.of("Перейти до попередньої сторінки книги ремесел")
            );
            ItemMeta pm = prevBtn.getItemMeta();
            pm.getPersistentDataContainer().set(guideEntryKey, PersistentDataType.STRING, "__page_" + prevPage + "__");
            prevBtn.setItemMeta(pm);
            inv.setItem(45, prevBtn);
        }
        if (currentPage < 8) {
            int nextPage = currentPage + 1;
            ItemStack nextBtn = createCategoryBadge(
                    Material.ARROW,
                    "Сторінка " + nextPage + " / 8 →",
                    List.of("Перейти до наступної сторінки книги ремесел")
            );
            ItemMeta nm = nextBtn.getItemMeta();
            nm.getPersistentDataContainer().set(guideEntryKey, PersistentDataType.STRING, "__page_" + nextPage + "__");
            nextBtn.setItemMeta(nm);
            inv.setItem(53, nextBtn);
        }

        inv.setItem(49, createCategoryBadge(
                Material.WRITABLE_BOOK,
                "Довідник Механік Nestorium (Стор. " + currentPage + "/8)",
                List.of(
                        "• Натисніть ЛКМ на будь-який предмет,",
                        "  щоб відкрити точну схему 3x3 крафту.",
                        "• 3D Колісний Таран: Shift + ПКМ тараном по землі",
                        "  (штовхають 1–3 бійці, трощить ліс, мури та ворота!).",
                        "• Гармати (Бомбарда/Мортира/Кулеврина/Рибадекін):",
                        "  Shift+ПКМ у повітрі фіксує приціл, Кресало — вогонь!"
                )
        ));

        player.openInventory(inv);
        player.playSound(player.getLocation(), Sound.ITEM_BOOK_PAGE_TURN, 0.9f, 1.0f);
    }

    public void openRecipeDetailGui(Player player, GuideEntry entry) {
        ItemStack resultItem = plugin.createCustomItem(entry.id(), 1);
        if (resultItem == null) return;

        GuideInventoryHolder holder = new GuideInventoryHolder(GuiMode.DETAIL, entry.id(), entry.page());
        Inventory inv = Bukkit.createInventory(
                holder,
                54,
                Component.text("Рецепт: ", NamedTextColor.DARK_GRAY)
                        .append(resultItem.getItemMeta() != null && resultItem.getItemMeta().displayName() != null
                                ? resultItem.getItemMeta().displayName()
                                : Component.text(entry.id(), NamedTextColor.GOLD))
        );
        holder.setInventory(inv);

        ItemStack bgPane = createGlass(Material.BLACK_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 54; i++) {
            inv.setItem(i, bgPane);
        }

        ItemStack goldPane = createGlass(Material.YELLOW_STAINED_GLASS_PANE, "Сітка ремесла 3x3");
        int[] frameSlots = {0, 1, 2, 3, 4, 9, 13, 18, 22, 27, 31, 36, 37, 38, 39, 40};
        for (int slot : frameSlots) {
            inv.setItem(slot, goldPane);
        }

        Material[] grid = entry.grid();
        for (int i = 0; i < GRID_SLOTS.length; i++) {
            Material mat = (grid != null && i < grid.length) ? grid[i] : null;
            if (mat == null || mat == Material.AIR) {
                inv.setItem(GRID_SLOTS[i], null);
            } else if (mat == Material.SUGAR && (entry.id().equals("salted_meat") || entry.id().equals("cured_fish") || entry.id().equals("hardtack_biscuit"))) {
                ItemStack salt = plugin.createCustomItem("mineral_salt", 1);
                inv.setItem(GRID_SLOTS[i], salt != null ? salt : new ItemStack(mat));
            } else if (mat == Material.NETHERITE_UPGRADE_SMITHING_TEMPLATE && (entry.id().equals("silver_denarius") || entry.id().equals("gold_florin"))) {
                ItemStack die = plugin.createCustomItem("nestor_mint_die", 1);
                inv.setItem(GRID_SLOTS[i], die != null ? die : new ItemStack(mat));
            } else if (entry.id().equals("golem_guard_contract") && i == 1) {
                ItemStack florin = plugin.createCustomItem("gold_florin", 1);
                inv.setItem(GRID_SLOTS[i], florin != null ? florin : new ItemStack(mat));
            } else if (entry.id().equals("damascus_bulat_sword") && i == 4) {
                ItemStack blank = plugin.createCustomItem("bulat_blank", 1);
                inv.setItem(GRID_SLOTS[i], blank != null ? blank : new ItemStack(mat));
            } else if (entry.id().equals("damascus_bulat_sword") && i == 7) {
                ItemStack hammer = plugin.createCustomItem("blacksmith_hammer", 1);
                inv.setItem(GRID_SLOTS[i], hammer != null ? hammer : new ItemStack(mat));
            } else {
                inv.setItem(GRID_SLOTS[i], new ItemStack(mat));
            }
        }

        inv.setItem(23, createCategoryBadge(
                entry.station().icon(),
                entry.station().title(),
                entry.instructions()
        ));

        ItemStack preview = resultItem.clone();
        if ("black_powder".equals(entry.id())) {
            preview.setAmount(2);
        }
        inv.setItem(25, preview);

        ItemStack backBtn = createCategoryBadge(
                Material.ARROW,
                "← Назад до книги ремесел (Стор. " + entry.page() + ")",
                List.of("Повернутися до списку предметів")
        );
        ItemMeta backMeta = backBtn.getItemMeta();
        backMeta.getPersistentDataContainer().set(guideEntryKey, PersistentDataType.STRING, "__page_" + entry.page() + "__");
        backBtn.setItemMeta(backMeta);
        inv.setItem(49, backBtn);

        if (NestoriumKeys.isOwner(player)) {
            ItemStack giveBtn = createCategoryBadge(
                    Material.NETHER_STAR,
                    "Взяти предмет (Власник Світу)",
                    List.of("Натисніть, щоб отримати цей предмет у свій інвентар.")
            );
            ItemMeta giveMeta = giveBtn.getItemMeta();
            giveMeta.getPersistentDataContainer().set(guideEntryKey, PersistentDataType.STRING, "__give__:" + entry.id());
            giveBtn.setItemMeta(giveMeta);
            inv.setItem(53, giveBtn);
        }

        player.openInventory(inv);
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.8f, 1.2f);
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof GuideInventoryHolder holder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType().isAir() || !clicked.hasItemMeta()) {
            return;
        }

        String tag = clicked.getItemMeta().getPersistentDataContainer().get(guideEntryKey, PersistentDataType.STRING);
        if (tag == null) {
            return;
        }

        if ("__page_1__".equals(tag) || "__back__".equals(tag)) {
            openMainGuideGui(player, 1);
            return;
        }
        if ("__page_2__".equals(tag)) {
            openMainGuideGui(player, 2);
            return;
        }
        if ("__page_3__".equals(tag)) {
            openMainGuideGui(player, 3);
            return;
        }
        if ("__page_4__".equals(tag)) {
            openMainGuideGui(player, 4);
            return;
        }
        if ("__page_5__".equals(tag)) {
            openMainGuideGui(player, 5);
            return;
        }
        if ("__page_6__".equals(tag)) {
            openMainGuideGui(player, 6);
            return;
        }
        if ("__page_7__".equals(tag)) {
            openMainGuideGui(player, 7);
            return;
        }
        if ("__page_8__".equals(tag)) {
            openMainGuideGui(player, 8);
            return;
        }

        if (tag.startsWith("__give__:")) {
            if (NestoriumKeys.isOwner(player)) {
                String id = tag.substring("__give__:".length());
                ItemStack stack = plugin.createCustomItem(id, 1);
                if (stack != null) {
                    player.getInventory().addItem(stack);
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.9f, 1.1f);
                    player.sendMessage(Component.text("[Nestorium] ", NamedTextColor.GOLD)
                            .append(Component.text("Видано предмет із книги ремесел: " + id, NamedTextColor.GREEN)));
                }
            }
            return;
        }

        if (holder.mode() == GuiMode.MAIN) {
            if (event.isRightClick() && NestoriumKeys.isOwner(player)) {
                ItemStack stack = plugin.createCustomItem(tag, 1);
                if (stack != null) {
                    player.getInventory().addItem(stack);
                    player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.9f, 1.1f);
                    player.sendMessage(Component.text("[Nestorium] ", NamedTextColor.GOLD)
                            .append(Component.text("Видано предмет: " + tag, NamedTextColor.GREEN)));
                    return;
                }
            }
            GuideEntry entry = entries.get(tag);
            if (entry != null) {
                openRecipeDetailGui(player, entry);
            }
        }
    }

    private ItemStack createGlass(Material mat, String title) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(title, NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false));
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private ItemStack createCategoryBadge(Material mat, String title, List<String> lines) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(title, NamedTextColor.GOLD)
                    .decoration(TextDecoration.BOLD, true)
                    .decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            for (String line : lines) {
                lore.add(Component.text(line, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
            }
            meta.lore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private enum GuiMode {
        MAIN,
        DETAIL
    }

    private enum StationType {
        WORKBENCH(Material.CRAFTING_TABLE, "Верстат (Формений крафт 3x3)"),
        SHAPELESS_WORKBENCH(Material.CRAFTING_TABLE, "Верстат (Безформний крафт)"),
        BOILING_CAULDRON(Material.CAULDRON, "Випарювання в Казані над Вогнищем"),
        CELLAR_BARREL(Material.BARREL, "Бочкове Бродіння в Холодному Погребі"),
        ANVIL_MINT(Material.ANVIL, "Карбування на Ковадлі Чеканом Нестора"),
        FURNACE_SMOKER(Material.SMOKER, "Випікання в Печі або Коптильні"),
        FORGE_ANVIL(Material.ANVIL, "Горн (500–850°C), Кузня та Казан"),
        FORAGE_SOIL(Material.IRON_SHOVEL, "Добування Лопатою або Мотикою з Ґрунту"),
        DAIRY_SPOIL(Material.MILK_BUCKET, "Природне Скисання Молока (20 хв)");

        private final Material icon;
        private final String title;

        StationType(Material icon, String title) {
            this.icon = icon;
            this.title = title;
        }

        public Material icon() {
            return icon;
        }

        public String title() {
            return title;
        }
    }

    private record GuideEntry(
            String id,
            int page,
            int slot,
            StationType station,
            Material[] grid,
            List<String> instructions
    ) {
    }

    private static final class GuideInventoryHolder implements InventoryHolder {
        private final GuiMode mode;
        private final String entryId;
        private final int page;
        private Inventory inventory;

        private GuideInventoryHolder(GuiMode mode, String entryId, int page) {
            this.mode = mode;
            this.entryId = entryId;
            this.page = page;
        }

        public GuiMode mode() {
            return mode;
        }

        public String entryId() {
            return entryId;
        }

        public int page() {
            return page;
        }

        public void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
