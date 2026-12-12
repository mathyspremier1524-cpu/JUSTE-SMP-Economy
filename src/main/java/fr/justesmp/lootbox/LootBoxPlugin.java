package fr.justesmp.lootbox;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * JUSTE-SMP LootBox 1.1.0
 *
 * Les caisses se posent au sol. Clic droit avec la clé correspondante en main :
 * un menu fait défiler les récompenses puis s'arrête sur celle qui est gagnée.
 * Clic droit sans clé : aperçu de toutes les récompenses possibles.
 */
public final class LootBoxPlugin extends JavaPlugin implements Listener, TabExecutor {

    private static final String PERM_ADMIN = "justesmp.lootbox.admin";

    private static final List<String> TIERS = List.of("citoyen", "guerrier", "heros", "dieux", "olympe");

    private static final Map<String, String> BOX_NAMES = Map.of(
            "citoyen", "§6Caisse Citoyen",
            "guerrier", "§bCaisse Guerrier",
            "heros", "§fCaisse Héros",
            "dieux", "§eCaisse Dieux",
            "olympe", "§5Caisse Olympe");

    private static final Map<String, EntityType> GENERATOR_TYPES = Map.of(
            "ZOMBIE_GENERATOR", EntityType.ZOMBIE,
            "CREEPER_GENERATOR", EntityType.CREEPER,
            "IRON_GOLEM_GENERATOR", EntityType.IRON_GOLEM);

    private static final Map<String, String> GENERATOR_NAMES = Map.of(
            "ZOMBIE_GENERATOR", "Zombie",
            "CREEPER_GENERATOR", "Creeper",
            "IRON_GOLEM_GENERATOR", "Golem de fer");

    /** Animation : nombre d'objets dans la bande, position du gagnant, nombre de décalages. */
    private static final int STRIP_LENGTH = 40;
    private static final int WIN_INDEX = 34;
    private static final int TOTAL_SHIFTS = WIN_INDEX - 4;

    private enum Kind { ROLL, PREVIEW, SHOP }

    private record Crate(String world, int x, int y, int z, String tier, String owner, String holo) {}

    private record Generator(String world, int x, int y, int z, String id) {}

    private static final class CrateHolder implements InventoryHolder {
        final Kind kind;
        private Inventory inventory;

        CrateHolder(Kind kind) {
            this.kind = kind;
        }

        void setInventory(Inventory inventory) {
            this.inventory = inventory;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private static final class Session {
        final ItemStack reward;
        final Crate crate;
        BukkitTask task;
        boolean finished;

        Session(ItemStack reward, Crate crate) {
            this.reward = reward;
            this.crate = crate;
        }
    }

    private final Map<String, Crate> crates = new HashMap<>();
    private final Map<String, Generator> generators = new HashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();

    private NamespacedKey itemKey;
    private Economy economy;
    private File cratesFile;
    private File generatorsFile;
    private YamlConfiguration cratesYml;
    private YamlConfiguration generatorsYml;

    // =====================================================================
    //  Démarrage / arrêt
    // =====================================================================

    @Override
    public void onEnable() {
        saveDefaultConfig();
        itemKey = new NamespacedKey(this, "item_id");

        if (!setupEconomy()) {
            // EssentialsX peut s'enregistrer juste après nous : on réessaie au premier tick.
            getServer().getScheduler().runTask(this, () -> {
                if (!setupEconomy()) {
                    getLogger().severe("Aucune économie Vault trouvée : la boutique est désactivée (installe EssentialsX).");
                }
            });
        }

        loadData();
        getServer().getPluginManager().registerEvents(this, this);
        if (getCommand("lootbox") != null) {
            getCommand("lootbox").setExecutor(this);
            getCommand("lootbox").setTabCompleter(this);
        }
        startHermesTask();
        startMedusaTask();
        startGeneratorTask();
        getLogger().info("JUSTE-SMP-LootBox activé !");
    }

    @Override
    public void onDisable() {
        // Personne ne perd sa récompense si le serveur s'arrête pendant une ouverture.
        for (UUID id : new ArrayList<>(sessions.keySet())) {
            Session s = sessions.get(id);
            Player p = Bukkit.getPlayer(id);
            if (s != null && p != null) {
                finishNow(p, s);
                p.closeInventory();
            }
        }
        sessions.clear();
    }

    private boolean setupEconomy() {
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    // =====================================================================
    //  Textes / objets
    // =====================================================================

    private static Component L(String legacy) {
        return LegacyComponentSerializer.legacySection().deserialize(legacy).decoration(TextDecoration.ITALIC, false);
    }

    private static String title(String tier) {
        String name = BOX_NAMES.getOrDefault(tier, tier);
        return name.replace("Caisse ", "");
    }

    private String itemId(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return null;
        return stack.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
    }

    private static String modelFor(String id) {
        if (id.startsWith("BOX_")) return "crate_" + id.substring(4).toLowerCase(Locale.ROOT);
        if (id.startsWith("KEY_")) return "key_" + id.substring(4).toLowerCase(Locale.ROOT);
        return switch (id) {
            case "HERMES_BOOTS" -> "hermes_boots";
            case "ZEUS_LIGHTNING" -> "zeus_stormbreaker";
            case "MEDUSA_HEAD" -> "medusa_head";
            case "ZOMBIE_GENERATOR" -> "zombie_generator";
            case "CREEPER_GENERATOR" -> "creeper_generator";
            case "IRON_GOLEM_GENERATOR" -> "iron_golem_generator";
            default -> null;
        };
    }

    /** Crée un objet personnalisé : nom, description, identifiant caché et modèle du pack de ressources. */
    private ItemStack makeItem(String id, Material material, String name, String lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(L(name));
        meta.lore(List.of(L(lore), L("§8JUSTE-SMP")));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, id);
        meta.setEnchantmentGlintOverride(true);
        String model = modelFor(id);
        if (model != null) {
            NamespacedKey modelKey = NamespacedKey.fromString("justesmp:" + model);
            if (modelKey != null) meta.setItemModel(modelKey);
        }
        stack.setItemMeta(meta);
        return stack;
    }

    private ItemStack makeCrate(String tier) {
        return makeItem("BOX_" + tier.toUpperCase(Locale.ROOT), Material.ENDER_CHEST,
                BOX_NAMES.get(tier), "§7Pose-la au sol, puis clic droit avec la clé.");
    }

    private ItemStack makeKey(String tier) {
        Material material = switch (tier) {
            case "citoyen" -> Material.IRON_NUGGET;
            case "guerrier" -> Material.IRON_INGOT;
            case "heros" -> Material.GOLD_INGOT;
            case "dieux" -> Material.AMETHYST_SHARD;
            default -> Material.NETHER_STAR;
        };
        return makeItem("KEY_" + tier.toUpperCase(Locale.ROOT), material,
                BOX_NAMES.get(tier).replace("Caisse", "Clé"),
                "§7Fais clic droit avec sur une caisse " + title(tier) + " posée au sol.");
    }

    private ItemStack trimmedArmor(Material material, String id, String name, TrimPattern pattern, String patternName) {
        ItemStack stack = makeItem(id, material, name, "§7Ornement " + patternName);
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof ArmorMeta armor) {
            armor.setTrim(new ArmorTrim(TrimMaterial.NETHERITE, pattern));
            stack.setItemMeta(armor);
        }
        return stack;
    }

    /** Fabrique l'objet correspondant à un identifiant de récompense (objet spécial ou matériau vanilla). */
    private ItemStack createReward(String id) {
        if (id.startsWith("KEY_")) {
            String tier = id.substring(4).toLowerCase(Locale.ROOT);
            if (TIERS.contains(tier)) return makeKey(tier);
        }
        switch (id) {
            case "SILENCE_HELMET":
                return trimmedArmor(Material.IRON_HELMET, id, "§bCasque du Guerrier", TrimPattern.SILENCE, "Silence");
            case "WARD_CHESTPLATE":
                return trimmedArmor(Material.IRON_CHESTPLATE, id, "§bPlastron du Guerrier", TrimPattern.WARD, "Ward");
            case "WARD_LEGGINGS":
                return trimmedArmor(Material.IRON_LEGGINGS, id, "§bJambières du Guerrier", TrimPattern.WARD, "Ward");
            case "WARD_BOOTS":
                return trimmedArmor(Material.IRON_BOOTS, id, "§bBottes du Guerrier", TrimPattern.WARD, "Ward");
            case "GUERRIER_SWORD": {
                ItemStack sword = makeItem(id, Material.IRON_SWORD, "§bÉpée du Guerrier",
                        "§7Tranchant III • Balayage III • Solidité III");
                ItemMeta m = sword.getItemMeta();
                m.addEnchant(Enchantment.SHARPNESS, 3, true);
                m.addEnchant(Enchantment.SWEEPING_EDGE, 3, true);
                m.addEnchant(Enchantment.UNBREAKING, 3, true);
                m.addEnchant(Enchantment.MENDING, 1, true);
                sword.setItemMeta(m);
                return sword;
            }
            case "HERMES_BOOTS": {
                ItemStack boots = makeItem(id, Material.LEATHER_BOOTS, "§fBottes d'Hermès",
                        "§7Vitesse et saut renforcés quand tu les portes.");
                ItemMeta m = boots.getItemMeta();
                if (m instanceof LeatherArmorMeta lm) {
                    lm.setColor(Color.WHITE);
                    boots.setItemMeta(lm);
                }
                return boots;
            }
            case "ZEUS_LIGHTNING":
                return makeItem(id, Material.TRIDENT, "§eFoudre de Zeus",
                        "§7Chance d'invoquer la foudre à chaque coup.");
            case "MEDUSA_HEAD":
                return makeItem(id, Material.PLAYER_HEAD, "§5Tête de Méduse",
                        "§7Tenue en main, elle fige les monstres que tu regardes.");
            case "ZOMBIE_GENERATOR":
            case "CREEPER_GENERATOR":
            case "IRON_GOLEM_GENERATOR":
                return makeItem(id, Material.SPAWNER, "§dGénérateur " + GENERATOR_NAMES.get(id),
                        "§7Pose-le : il fait apparaître un mob régulièrement.");
            default:
                break;
        }
        Material material = Material.matchMaterial(id);
        if (material == null || material.isAir()) {
            getLogger().warning("Récompense inconnue dans config.yml : " + id);
            return new ItemStack(Material.BARRIER);
        }
        return new ItemStack(material);
    }

    private void giveItem(Player p, ItemStack item) {
        Map<Integer, ItemStack> left = p.getInventory().addItem(item);
        for (ItemStack rest : left.values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), rest);
        }
    }

    // =====================================================================
    //  Récompenses (lecture de la config)
    // =====================================================================

    private List<Map<?, ?>> rewardEntries(String tier) {
        return getConfig().getMapList("rewards." + tier);
    }

    private static double num(Map<?, ?> map, String key, double def) {
        Object o = map.get(key);
        return o instanceof Number n ? n.doubleValue() : def;
    }

    private Map<?, ?> pickEntry(List<Map<?, ?>> entries) {
        double total = 0;
        for (Map<?, ?> m : entries) total += num(m, "chance", 0);
        if (total <= 0) return entries.get(ThreadLocalRandom.current().nextInt(entries.size()));
        double roll = ThreadLocalRandom.current().nextDouble() * total;
        for (Map<?, ?> m : entries) {
            roll -= num(m, "chance", 0);
            if (roll < 0) return m;
        }
        return entries.get(entries.size() - 1);
    }

    private ItemStack buildReward(Map<?, ?> entry) {
        String id = String.valueOf(entry.get("id"));
        int amount = (int) num(entry, "amount", 1);
        ItemStack item = createReward(id);
        item.setAmount(Math.max(1, Math.min(amount, item.getMaxStackSize())));
        return item;
    }

    // =====================================================================
    //  Sauvegarde des caisses et générateurs posés
    // =====================================================================

    private static String key(String world, int x, int y, int z) {
        return world + ":" + x + ":" + y + ":" + z;
    }

    private static String key(Block b) {
        return key(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    private void loadData() {
        cratesFile = new File(getDataFolder(), "crates.yml");
        generatorsFile = new File(getDataFolder(), "generators.yml");
        cratesYml = YamlConfiguration.loadConfiguration(cratesFile);
        generatorsYml = YamlConfiguration.loadConfiguration(generatorsFile);

        for (Map<?, ?> m : cratesYml.getMapList("crates")) {
            Object holo = m.get("holo");
            Object owner = m.get("owner");
            Crate c = new Crate(String.valueOf(m.get("world")), (int) num(m, "x", 0), (int) num(m, "y", 0),
                    (int) num(m, "z", 0), String.valueOf(m.get("tier")),
                    owner == null ? null : String.valueOf(owner),
                    holo == null ? null : String.valueOf(holo));
            crates.put(key(c.world(), c.x(), c.y(), c.z()), c);
        }
        for (Map<?, ?> m : generatorsYml.getMapList("generators")) {
            Generator g = new Generator(String.valueOf(m.get("world")), (int) num(m, "x", 0), (int) num(m, "y", 0),
                    (int) num(m, "z", 0), String.valueOf(m.get("id")));
            generators.put(key(g.world(), g.x(), g.y(), g.z()), g);
        }
    }

    private void saveCrates() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Crate c : crates.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("world", c.world());
            m.put("x", c.x());
            m.put("y", c.y());
            m.put("z", c.z());
            m.put("tier", c.tier());
            if (c.owner() != null) m.put("owner", c.owner());
            if (c.holo() != null) m.put("holo", c.holo());
            list.add(m);
        }
        cratesYml.set("crates", list);
        try {
            cratesYml.save(cratesFile);
        } catch (IOException e) {
            getLogger().warning("Impossible d'enregistrer crates.yml : " + e.getMessage());
        }
    }

    private void saveGenerators() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Generator g : generators.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("world", g.world());
            m.put("x", g.x());
            m.put("y", g.y());
            m.put("z", g.z());
            m.put("id", g.id());
            list.add(m);
        }
        generatorsYml.set("generators", list);
        try {
            generatorsYml.save(generatorsFile);
        } catch (IOException e) {
            getLogger().warning("Impossible d'enregistrer generators.yml : " + e.getMessage());
        }
    }

    // =====================================================================
    //  Caisses posées au sol
    // =====================================================================

    private String spawnHologram(Block b, String tier) {
        Location l = b.getLocation().add(0.5, 1.35, 0.5);
        TextDisplay display = b.getWorld().spawn(l, TextDisplay.class, t -> {
            t.text(L(BOX_NAMES.get(tier) + "\n§7Clic droit avec la clé"));
            t.setBillboard(Display.Billboard.CENTER);
        });
        return display.getUniqueId().toString();
    }

    private void removeHologram(String uuid) {
        if (uuid == null) return;
        try {
            Entity entity = Bukkit.getEntity(UUID.fromString(uuid));
            if (entity != null) entity.remove();
        } catch (IllegalArgumentException ignored) {
            // identifiant invalide : rien à supprimer
        }
    }

    private void removeCrate(Crate c) {
        crates.remove(key(c.world(), c.x(), c.y(), c.z()));
        removeHologram(c.holo());
        saveCrates();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        String id = itemId(e.getItemInHand());
        if (id == null) return;
        Block block = e.getBlockPlaced();
        Player p = e.getPlayer();

        if (id.startsWith("BOX_")) {
            String tier = id.substring(4).toLowerCase(Locale.ROOT);
            if (!TIERS.contains(tier)) return;
            String holo = spawnHologram(block, tier);
            Crate crate = new Crate(block.getWorld().getName(), block.getX(), block.getY(), block.getZ(),
                    tier, p.getUniqueId().toString(), holo);
            crates.put(key(block), crate);
            saveCrates();
            p.sendMessage(L("§aCaisse " + title(tier) + "§a posée ! Clic droit avec la clé pour l'ouvrir."));
            return;
        }

        if (GENERATOR_TYPES.containsKey(id)) {
            Generator g = new Generator(block.getWorld().getName(), block.getX(), block.getY(), block.getZ(), id);
            generators.put(key(block), g);
            saveGenerators();
            // Le spawner vanilla reste inactif : c'est le plugin qui fait apparaître les mobs.
            if (block.getState() instanceof CreatureSpawner spawner) {
                spawner.setRequiredPlayerRange(0);
                spawner.update();
            }
            p.sendMessage(L("§aGénérateur posé !"));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        Player p = e.getPlayer();
        String k = key(b);

        Crate c = crates.get(k);
        if (c != null) {
            boolean admin = p.hasPermission(PERM_ADMIN);
            boolean owner = p.getUniqueId().toString().equals(c.owner());
            if (!admin && !owner) {
                e.setCancelled(true);
                p.sendMessage(L("§cTu ne peux pas casser cette caisse."));
                return;
            }
            removeCrate(c);
            e.setDropItems(false);
            if (p.getGameMode() != GameMode.CREATIVE) {
                b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), makeCrate(c.tier()));
            }
            return;
        }

        Generator g = generators.get(k);
        if (g != null) {
            generators.remove(k);
            saveGenerators();
            e.setDropItems(false);
            e.setExpToDrop(0);
            if (p.getGameMode() != GameMode.CREATIVE) {
                b.getWorld().dropItemNaturally(b.getLocation().add(0.5, 0.5, 0.5), createReward(g.id()));
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> crates.containsKey(key(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> crates.containsKey(key(b)));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        for (Block b : e.getBlocks()) {
            if (crates.containsKey(key(b))) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        for (Block b : e.getBlocks()) {
            if (crates.containsKey(key(b))) {
                e.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent e) {
        if (crates.containsKey(key(e.getBlock()))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block block = e.getClickedBlock();
        if (block == null) return;
        Crate crate = crates.get(key(block));
        if (crate == null) return;

        e.setCancelled(true); // jamais d'ouverture "coffre" vanilla
        if (e.getHand() != EquipmentSlot.HAND) return;

        Player p = e.getPlayer();
        String tier = crate.tier();
        ItemStack hand = p.getInventory().getItemInMainHand();

        if (!("KEY_" + tier.toUpperCase(Locale.ROOT)).equals(itemId(hand))) {
            openPreview(p, tier);
            p.sendMessage(L("§cIl te faut la clé " + title(tier) + "§c en main pour ouvrir cette caisse."));
            return;
        }
        if (sessions.containsKey(p.getUniqueId())) return;

        List<Map<?, ?>> entries = rewardEntries(tier);
        if (entries.isEmpty()) {
            p.sendMessage(L("§cCette caisse n'a aucune récompense configurée."));
            return;
        }

        ItemStack rest = hand.clone();
        rest.setAmount(hand.getAmount() - 1);
        p.getInventory().setItemInMainHand(rest.getAmount() <= 0 ? null : rest);

        startRoll(p, crate, entries);
    }

    // =====================================================================
    //  Menus : aperçu, défilement, boutique
    // =====================================================================

    private ItemStack filler() {
        ItemStack pane = new ItemStack(Material.BLACK_STAINED_GLASS_PANE);
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(Component.text(" "));
        pane.setItemMeta(meta);
        return pane;
    }

    private ItemStack pointer(String text) {
        ItemStack pane = new ItemStack(Material.LIME_STAINED_GLASS_PANE);
        ItemMeta meta = pane.getItemMeta();
        meta.displayName(L(text));
        pane.setItemMeta(meta);
        return pane;
    }

    private void openPreview(Player p, String tier) {
        List<Map<?, ?>> entries = rewardEntries(tier);
        int rows = Math.min(6, Math.max(3, (entries.size() + 8) / 9 + 2));
        CrateHolder holder = new CrateHolder(Kind.PREVIEW);
        Inventory inv = Bukkit.createInventory(holder, rows * 9, L("§8Caisse " + title(tier) + " §8• Récompenses"));
        holder.setInventory(inv);
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, filler());

        double total = 0;
        for (Map<?, ?> m : entries) total += num(m, "chance", 0);

        for (int i = 0; i < entries.size() && 9 + i < (rows - 1) * 9; i++) {
            Map<?, ?> entry = entries.get(i);
            ItemStack item = buildReward(entry);
            ItemMeta meta = item.getItemMeta();
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            lore.add(Component.text(" "));
            double percent = total > 0 ? num(entry, "chance", 0) / total * 100.0 : 0;
            lore.add(L("§7Chance : §e" + String.format(Locale.ROOT, "%.1f", percent) + "%"));
            meta.lore(lore);
            item.setItemMeta(meta);
            inv.setItem(9 + i, item);
        }

        ItemStack info = new ItemStack(Material.PAPER);
        ItemMeta infoMeta = info.getItemMeta();
        infoMeta.displayName(L("§eComment ouvrir ?"));
        infoMeta.lore(List.of(L("§7Tiens la clé " + title(tier) + "§7 en main"), L("§7et fais clic droit sur la caisse.")));
        info.setItemMeta(infoMeta);
        inv.setItem(rows * 9 - 5, info);

        p.openInventory(inv);
    }

    private ItemStack displayItem(Map<?, ?> entry) {
        return buildReward(entry);
    }

    private static int delayFor(int shift) {
        if (shift < 14) return 2;
        if (shift < 20) return 3;
        if (shift < 24) return 4;
        if (shift < 27) return 6;
        if (shift < 29) return 9;
        return 14;
    }

    private void render(Inventory inv, List<ItemStack> strip, int offset) {
        for (int i = 0; i < 9; i++) {
            inv.setItem(9 + i, strip.get(offset + i).clone());
        }
    }

    private void startRoll(Player p, Crate crate, List<Map<?, ?>> entries) {
        ItemStack reward = buildReward(pickEntry(entries));
        List<ItemStack> strip = new ArrayList<>();
        for (int i = 0; i < STRIP_LENGTH; i++) {
            if (i == WIN_INDEX) {
                strip.add(reward.clone());
            } else {
                strip.add(displayItem(entries.get(ThreadLocalRandom.current().nextInt(entries.size()))));
            }
        }

        CrateHolder holder = new CrateHolder(Kind.ROLL);
        Inventory inv = Bukkit.createInventory(holder, 27, L("§8Caisse " + title(crate.tier()) + " §8• Ouverture"));
        holder.setInventory(inv);
        for (int i = 0; i < 27; i++) inv.setItem(i, filler());
        inv.setItem(4, pointer("§a▼ Récompense ▼"));
        inv.setItem(22, pointer("§a▲ Récompense ▲"));
        render(inv, strip, 0);

        // On ouvre d'abord le menu (ça ferme un éventuel aperçu), puis on enregistre la session.
        p.openInventory(inv);
        Session session = new Session(reward, crate);
        sessions.put(p.getUniqueId(), session);

        session.task = new BukkitRunnable() {
            int offset = 0;
            int wait = 0;

            @Override
            public void run() {
                if (!p.isOnline() || session.finished) {
                    cancel();
                    return;
                }
                if (wait > 0) {
                    wait--;
                    return;
                }
                if (offset >= TOTAL_SHIFTS) {
                    p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
                    finishNow(p, session);
                    Bukkit.getScheduler().runTaskLater(LootBoxPlugin.this, () -> {
                        if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder() instanceof CrateHolder) {
                            p.closeInventory();
                        }
                    }, 40L);
                    return;
                }
                offset++;
                render(inv, strip, offset);
                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.0f + offset * 0.02f);
                wait = delayFor(offset - 1);
            }
        }.runTaskTimer(this, 1L, 1L);
    }

    /** Donne la récompense (une seule fois), nettoie la session et applique l'option "caisse consommée". */
    private void finishNow(Player p, Session s) {
        if (s.finished) return;
        s.finished = true;
        if (s.task != null) s.task.cancel();
        sessions.remove(p.getUniqueId());

        giveItem(p, s.reward);
        int amount = s.reward.getAmount();
        p.sendMessage(L("§6Tu as gagné : ").append(s.reward.displayName()).append(L(" §7x" + amount)));

        if (getConfig().getBoolean("crates.consume-on-open", false)) {
            Crate c = s.crate;
            if (crates.get(key(c.world(), c.x(), c.y(), c.z())) == c) {
                removeCrate(c);
                World w = Bukkit.getWorld(c.world());
                if (w != null) w.getBlockAt(c.x(), c.y(), c.z()).setType(Material.AIR);
            }
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof CrateHolder holder)) return;
        e.setCancelled(true);
        if (holder.kind != Kind.SHOP) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        int slot = e.getRawSlot() - 10;
        if (slot >= 0 && slot < TIERS.size()) buyKey(p, TIERS.get(slot));
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof CrateHolder) e.setCancelled(true);
    }

    @EventHandler
    public void onInventoryClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        Session s = sessions.get(p.getUniqueId());
        if (s != null && !s.finished
                && e.getInventory().getHolder() instanceof CrateHolder holder && holder.kind == Kind.ROLL) {
            finishNow(p, s); // fermeture anticipée : la récompense est donnée tout de suite
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Session s = sessions.get(e.getPlayer().getUniqueId());
        if (s != null) finishNow(e.getPlayer(), s);
    }

    // ---------------------------------------------------------------- boutique

    private void openShop(Player p) {
        CrateHolder holder = new CrateHolder(Kind.SHOP);
        Inventory inv = Bukkit.createInventory(holder, 27, L("§8JUSTE-SMP §8• Clés"));
        holder.setInventory(inv);
        for (int i = 0; i < 27; i++) inv.setItem(i, filler());

        for (int i = 0; i < TIERS.size(); i++) {
            String tier = TIERS.get(i);
            double price = getConfig().getDouble("prices." + tier);
            ItemStack key = makeKey(tier);
            ItemMeta meta = key.getItemMeta();
            String priceText = economy != null ? economy.format(price) : String.valueOf(price);
            meta.lore(List.of(L("§7Prix : §e" + priceText), L("§aClique pour acheter")));
            key.setItemMeta(meta);
            inv.setItem(10 + i, key);
        }
        p.openInventory(inv);
    }

    private void buyKey(Player p, String tier) {
        if (economy == null) {
            p.sendMessage(L("§cL'économie n'est pas disponible pour le moment."));
            return;
        }
        double price = getConfig().getDouble("prices." + tier);
        if (!economy.has(p, price)) {
            p.sendMessage(L("§cTu n'as pas assez d'argent (" + economy.format(price) + ")."));
            return;
        }
        EconomyResponse response = economy.withdrawPlayer(p, price);
        if (!response.transactionSuccess()) {
            p.sendMessage(L("§cLe paiement a été refusé."));
            return;
        }
        Map<Integer, ItemStack> left = p.getInventory().addItem(makeKey(tier));
        if (!left.isEmpty()) {
            economy.depositPlayer(p, price);
            p.sendMessage(L("§cInventaire plein : achat annulé et remboursé."));
            return;
        }
        p.sendMessage(L("§aClé " + title(tier) + "§a achetée pour " + economy.format(price) + "."));
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
    }

    // =====================================================================
    //  Objets spéciaux
    // =====================================================================

    private void startHermesTask() {
        getServer().getScheduler().runTaskTimer(this, () -> {
            int speed = Math.max(0, Math.min(254, getConfig().getInt("hermes.speed-level", 30) - 1));
            int jump = Math.max(0, Math.min(254, getConfig().getInt("hermes.jump-level", 3) - 1));
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!"HERMES_BOOTS".equals(itemId(p.getInventory().getBoots()))) continue;
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, speed, false, false, false));
                p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 40, jump, false, false, false));
            }
        }, 20L, 20L);
    }

    private void startMedusaTask() {
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!"MEDUSA_HEAD".equals(itemId(p.getInventory().getItemInMainHand()))) continue;
                Location eye = p.getEyeLocation();
                for (Entity nearby : p.getNearbyEntities(10, 10, 10)) {
                    if (!(nearby instanceof LivingEntity target) || target instanceof Player) continue;
                    org.bukkit.util.Vector toTarget = target.getEyeLocation().toVector().subtract(eye.toVector());
                    if (toTarget.lengthSquared() == 0) continue;
                    if (eye.getDirection().normalize().dot(toTarget.normalize()) < 0.82) continue;
                    if (!p.hasLineOfSight(target)) continue;
                    target.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
                    target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 10, 10, false, false, false));
                    target.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 10, 128, false, false, false));
                }
            }
        }, 5L, 5L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onZeusHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        if (!"ZEUS_LIGHTNING".equals(itemId(p.getInventory().getItemInMainHand()))) return;
        if (!(e.getEntity() instanceof LivingEntity target)) return;
        if (ThreadLocalRandom.current().nextDouble() >= getConfig().getDouble("zeus.chance", 0.5)) return;
        target.getWorld().strikeLightningEffect(target.getLocation());
        e.setDamage(e.getDamage() + getConfig().getDouble("zeus.bonus-damage", 10.0));
    }

    private void startGeneratorTask() {
        long interval = Math.max(1, getConfig().getInt("generators.interval-seconds", 10)) * 20L;
        getServer().getScheduler().runTaskTimer(this, () -> {
            int max = getConfig().getInt("generators.max-entities", 12);
            int range = getConfig().getInt("generators.player-range", 48);
            boolean removed = false;
            for (Generator g : new ArrayList<>(generators.values())) {
                World w = Bukkit.getWorld(g.world());
                if (w == null) continue; // monde non chargé : on garde le générateur
                if (!w.isChunkLoaded(g.x() >> 4, g.z() >> 4)) continue; // aucun chargement forcé de chunk
                Location loc = new Location(w, g.x(), g.y(), g.z());
                if (loc.getBlock().getType() != Material.SPAWNER) {
                    generators.remove(key(g.world(), g.x(), g.y(), g.z()));
                    removed = true;
                    continue;
                }
                EntityType type = GENERATOR_TYPES.get(g.id());
                if (type == null) continue;
                if (w.getNearbyPlayers(loc, range).isEmpty()) continue;
                Location above = new Location(w, g.x() + 0.5, g.y() + 1.0, g.z() + 0.5);
                if (!above.getBlock().isPassable()) continue;
                int count = w.getNearbyEntities(loc, 8, 5, 8, en -> en.getType() == type).size();
                if (count < max) w.spawnEntity(above, type);
            }
            if (removed) saveGenerators();
        }, 100L, interval);
    }

    // =====================================================================
    //  Commandes
    // =====================================================================

    private void usage(CommandSender sender) {
        sender.sendMessage(L("§e/lootbox shop §7- ouvre la boutique de clés"));
        if (sender.hasPermission(PERM_ADMIN)) {
            sender.sendMessage(L("§e/lootbox give <joueur> <niveau|all> [caisse|cle] §7- donne des objets"));
            sender.sendMessage(L("§e/lootbox reload §7- recharge la configuration"));
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            usage(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("shop")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage(L("§cCommande réservée aux joueurs."));
                return true;
            }
            openShop(p);
            return true;
        }
        if (!sender.hasPermission(PERM_ADMIN)) {
            sender.sendMessage(L("§cTu n'as pas la permission."));
            return true;
        }
        switch (sub) {
            case "reload" -> {
                reloadConfig();
                sender.sendMessage(L("§aConfiguration rechargée."));
            }
            case "give" -> give(sender, args);
            default -> usage(sender);
        }
        return true;
    }

    private void give(CommandSender sender, String[] args) {
        if (args.length < 3) {
            usage(sender);
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(L("§cJoueur introuvable ou hors ligne."));
            return;
        }
        String what = args.length >= 4 ? args[3].toLowerCase(Locale.ROOT) : "tout";
        boolean withCrate = !(what.equals("cle") || what.equals("clé"));
        boolean withKey = !what.equals("caisse");

        List<String> tiers;
        String wanted = args[2].toLowerCase(Locale.ROOT);
        if (wanted.equals("all")) {
            tiers = TIERS;
        } else if (TIERS.contains(wanted)) {
            tiers = List.of(wanted);
        } else {
            sender.sendMessage(L("§cNiveau inconnu. Niveaux : " + String.join(", ", TIERS) + ", all."));
            return;
        }
        for (String tier : tiers) {
            if (withCrate) giveItem(target, makeCrate(tier));
            if (withKey) giveItem(target, makeKey(tier));
        }
        sender.sendMessage(L("§aObjets donnés à " + target.getName() + "."));
    }

    private static List<String> filter(Collection<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).collect(Collectors.toList());
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> subs = sender.hasPermission(PERM_ADMIN) ? List.of("give", "shop", "reload") : List.of("shop");
            return filter(subs, args[0]);
        }
        if (sender.hasPermission(PERM_ADMIN) && args[0].equalsIgnoreCase("give")) {
            if (args.length == 2) {
                return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).collect(Collectors.toList()), args[1]);
            }
            if (args.length == 3) {
                List<String> opts = new ArrayList<>(TIERS);
                opts.add("all");
                return filter(opts, args[2]);
            }
            if (args.length == 4) return filter(List.of("caisse", "cle"), args[3]);
        }
        return List.of();
    }
}
