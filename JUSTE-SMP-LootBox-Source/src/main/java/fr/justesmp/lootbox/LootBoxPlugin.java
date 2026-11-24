package fr.justesmp.lootbox;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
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
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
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
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

public final class LootBoxPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private static final String PERM_ADMIN = "justesmp.lootbox.admin";
    private static final List<String> TIERS = List.of("citoyen", "guerrier", "heros", "dieux", "olympe");
    private static final Map<String, String> BOX_NAMES = Map.of(
            "citoyen", "§6Caisse Citoyen", "guerrier", "§bCaisse Guerrier",
            "heros", "§fCaisse Héros", "dieux", "§eCaisse Dieux", "olympe", "§5Caisse Olympe");
    private static final Map<String, String> LABELS = Map.of(
            "citoyen", "Citoyen", "guerrier", "Guerrier", "heros", "Héros", "dieux", "Dieux", "olympe", "Olympe");

    private final Random random = new Random();
    private final Map<String, EntityType> generatorTypes = Map.of(
            "ZOMBIE_GENERATOR", EntityType.ZOMBIE,
            "CREEPER_GENERATOR", EntityType.CREEPER,
            "IRON_GOLEM_GENERATOR", EntityType.IRON_GOLEM);
    /** Évite que le coup de foudre de Zeus ne se redéclenche lui-même en boucle. */
    private final Set<UUID> zeusBusy = new HashSet<>();

    private Economy economy;
    private NamespacedKey idKey;
    private File generatorsFile;
    private YamlConfiguration generators;

    // ------------------------------------------------------------------ cycle de vie

    @Override
    public void onEnable() {
        saveDefaultConfig();
        idKey = new NamespacedKey(this, "item_id");
        if (economy() == null) {
            getLogger().warning("Aucune économie Vault trouvée pour l'instant (EssentialsX chargé ?). "
                    + "Nouvelle tentative à l'ouverture de la boutique.");
        }
        generatorsFile = new File(getDataFolder(), "generators.yml");
        if (!generatorsFile.exists()) {
            try {
                getDataFolder().mkdirs();
                generatorsFile.createNewFile();
            } catch (IOException e) {
                getLogger().severe("Impossible de créer generators.yml");
            }
        }
        generators = YamlConfiguration.loadConfiguration(generatorsFile);
        getServer().getPluginManager().registerEvents(this, this);
        var cmd = Objects.requireNonNull(getCommand("lootbox"));
        cmd.setExecutor(this);
        cmd.setTabCompleter(this);
        startGeneratorTask();
        startHermesTask();
        startMedusaTask();
        getLogger().info("JUSTE-SMP LootBox activé.");
    }

    /** Récupère l'économie Vault au moment du besoin (EssentialsX peut s'enregistrer après nous). */
    private Economy economy() {
        if (economy == null) {
            RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
            if (rsp != null) economy = rsp.getProvider();
        }
        return economy;
    }

    // ------------------------------------------------------------------ commandes

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("§e/lootbox give <joueur> <caisse|all>");
            sender.sendMessage("§e/lootbox shop");
            return true;
        }
        if (args[0].equalsIgnoreCase("shop")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Commande joueur uniquement.");
                return true;
            }
            openShop(p);
            return true;
        }
        if (!sender.hasPermission(PERM_ADMIN)) {
            sender.sendMessage("§cTu n'as pas la permission.");
            return true;
        }
        if (args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            sender.sendMessage("§aConfiguration rechargée.");
            return true;
        }
        if (args[0].equalsIgnoreCase("give") && args.length >= 3) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage("§cJoueur introuvable ou hors ligne.");
                return true;
            }
            String wanted = args[2].toLowerCase(Locale.ROOT);
            if (wanted.equals("all")) {
                for (String tier : TIERS) givePair(target, tier);
                sender.sendMessage("§aLes 5 caisses et clés ont été données à " + target.getName() + ".");
            } else if (BOX_NAMES.containsKey(wanted)) {
                givePair(target, wanted);
                sender.sendMessage("§aCaisse et clé données à " + target.getName() + ".");
            } else {
                sender.sendMessage("§cCaisse inconnue.");
            }
            return true;
        }
        sender.sendMessage("§e/lootbox give <joueur> <citoyen|guerrier|heros|dieux|olympe|all>");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission(PERM_ADMIN);
        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            options.add("shop");
            if (admin) {
                options.add("give");
                options.add("reload");
            }
            return filter(options, args[0]);
        }
        if (admin && args.length == 2 && args[0].equalsIgnoreCase("give")) {
            return filter(Bukkit.getOnlinePlayers().stream().map(Player::getName).toList(), args[1]);
        }
        if (admin && args.length == 3 && args[0].equalsIgnoreCase("give")) {
            List<String> options = new ArrayList<>(TIERS);
            options.add("all");
            return filter(options, args[2]);
        }
        return List.of();
    }

    private List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(o -> o.toLowerCase(Locale.ROOT).startsWith(p)).toList();
    }

    // ------------------------------------------------------------------ création d'objets

    private Component text(String legacy) {
        return LegacyComponentSerializer.legacySection().deserialize(legacy).decoration(TextDecoration.ITALIC, false);
    }

    private String title(String tier) {
        return LABELS.getOrDefault(tier, tier);
    }

    private ItemStack makeItem(String id, Material material, String name, String lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(text(name));
        meta.lore(List.of(text(lore), text("§8JUSTE-SMP")));
        meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, id);
        meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        stack.setItemMeta(meta);
        return stack;
    }

    private ItemStack makeBox(String tier) {
        return makeItem("BOX_" + tier.toUpperCase(Locale.ROOT), Material.CHEST, BOX_NAMES.get(tier),
                "§7Clic droit avec une clé assortie.");
    }

    private ItemStack makeKey(String tier) {
        Material mat = switch (tier) {
            case "citoyen" -> Material.IRON_NUGGET;
            case "guerrier" -> Material.IRON_INGOT;
            case "heros" -> Material.GOLD_INGOT;
            case "dieux" -> Material.AMETHYST_SHARD;
            default -> Material.NETHER_STAR;
        };
        return makeItem("KEY_" + tier.toUpperCase(Locale.ROOT), mat, "§eClé " + title(tier),
                "§7Ouvre uniquement la caisse " + title(tier) + ".");
    }

    private String idOf(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return null;
        return stack.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
    }

    private void giveOrDrop(Player p, ItemStack item) {
        Map<Integer, ItemStack> leftovers = p.getInventory().addItem(item);
        for (ItemStack rest : leftovers.values()) p.getWorld().dropItemNaturally(p.getLocation(), rest);
        if (!leftovers.isEmpty()) p.sendMessage("§eInventaire plein : l'objet a été déposé au sol.");
    }

    private void givePair(Player p, String tier) {
        giveOrDrop(p, makeBox(tier));
        giveOrDrop(p, makeKey(tier));
    }

    // ------------------------------------------------------------------ ouverture des caisses

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (!e.getAction().isRightClick()) return;
        EquipmentSlot hand = e.getHand();
        ItemStack held = e.getItem();
        String id = idOf(held);
        if (hand == null || id == null || !id.startsWith("BOX_")) return;
        e.setCancelled(true);

        Player p = e.getPlayer();
        String tier = id.substring(4).toLowerCase(Locale.ROOT);
        if (!BOX_NAMES.containsKey(tier)) return;

        int keySlot = findItem(p, "KEY_" + tier.toUpperCase(Locale.ROOT));
        if (keySlot < 0) {
            p.sendMessage("§cIl te faut la clé " + title(tier) + " !");
            return;
        }
        ItemStack reward = rollReward(tier);
        if (reward == null) {
            p.sendMessage("§cCette caisse est mal configurée, préviens un administrateur. La clé n'a pas été consommée.");
            return;
        }

        removeOne(p, keySlot);
        // On consomme la caisse dans la main qui a servi (et non toujours la main principale).
        if (held.getAmount() <= 1) p.getInventory().setItem(hand, null);
        else held.setAmount(held.getAmount() - 1);

        p.sendMessage("§aTu as ouvert la caisse " + title(tier) + " !");
        p.sendMessage("§6Récompense : §f" + rewardName(reward) + " §7x" + reward.getAmount());
        giveOrDrop(p, reward);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
    }

    private int findItem(Player p, String wanted) {
        for (int i = 0; i < p.getInventory().getSize(); i++) {
            if (wanted.equals(idOf(p.getInventory().getItem(i)))) return i;
        }
        return -1;
    }

    private void removeOne(Player p, int slot) {
        ItemStack s = p.getInventory().getItem(slot);
        if (s == null) return;
        if (s.getAmount() <= 1) p.getInventory().setItem(slot, null);
        else s.setAmount(s.getAmount() - 1);
    }

    private String rewardName(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            return PlainTextComponentSerializer.plainText().serialize(meta.displayName());
        }
        return item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static double weight(Map<?, ?> entry) {
        return entry.get("chance") instanceof Number n ? Math.max(0, n.doubleValue()) : 0;
    }

    /** Tire UNE récompense (retourne null si la config est invalide). */
    private ItemStack rollReward(String tier) {
        List<Map<?, ?>> entries = getConfig().getMapList("rewards." + tier);
        double total = 0;
        for (Map<?, ?> entry : entries) total += weight(entry);
        if (entries.isEmpty() || total <= 0) return null;

        double roll = random.nextDouble() * total;
        Map<?, ?> selected = entries.get(entries.size() - 1);
        for (Map<?, ?> entry : entries) {
            roll -= weight(entry);
            if (roll < 0) {
                selected = entry;
                break;
            }
        }
        ItemStack item = createReward(String.valueOf(selected.get("id")));
        if (item == null) return null;
        int amount = selected.get("amount") instanceof Number n ? Math.max(1, n.intValue()) : 1;
        item.setAmount(amount);
        return item;
    }

    private ItemStack createReward(String id) {
        return switch (id) {
            case "KEY_GUERRIER" -> makeKey("guerrier");
            case "KEY_HEROS" -> makeKey("heros");
            case "KEY_DIEUX" -> makeKey("dieux");
            case "KEY_OLYMPE" -> makeKey("olympe");
            case "SILENCE_HELMET" -> trimmedArmor(Material.IRON_HELMET, id, TrimPattern.SILENCE);
            case "WARD_CHESTPLATE" -> trimmedArmor(Material.IRON_CHESTPLATE, id, TrimPattern.WARD);
            case "WARD_LEGGINGS" -> trimmedArmor(Material.IRON_LEGGINGS, id, TrimPattern.WARD);
            case "WARD_BOOTS" -> trimmedArmor(Material.IRON_BOOTS, id, TrimPattern.WARD);
            case "GUERRIER_SWORD" -> guerrierSword(id);
            case "HERMES_BOOTS" -> hermesBoots(id);
            case "ZOMBIE_GENERATOR", "CREEPER_GENERATOR", "IRON_GOLEM_GENERATOR" ->
                    makeItem(id, Material.SPAWNER, "§dGénérateur " + id.replace("_GENERATOR", "").toLowerCase(Locale.ROOT),
                            "§7À poser pour générer le mob.");
            case "ZEUS_LIGHTNING" -> makeItem(id, Material.TRIDENT, "§eFoudre de Zeus",
                    "§750% de chance d'invoquer la foudre à chaque coup.");
            case "MEDUSA_HEAD" -> makeItem(id, Material.PLAYER_HEAD, "§5Tête de Méduse",
                    "§7Immobilise les créatures regardées à courte portée.");
            default -> vanillaItem(id);
        };
    }

    /** Objet vanilla : aucun marquage, pour qu'il se cumule normalement avec les objets du jeu. */
    private ItemStack vanillaItem(String id) {
        Material material = Material.matchMaterial(id);
        if (material == null || !material.isItem()) {
            getLogger().warning("Récompense inconnue dans config.yml : " + id);
            return null;
        }
        return new ItemStack(material);
    }

    private ItemStack trimmedArmor(Material material, String id, TrimPattern pattern) {
        ItemStack s = makeItem(id, material, "§bArmure du Guerrier", "§7Ornement de Silence/Ward.");
        if (s.getItemMeta() instanceof ArmorMeta meta) {
            meta.setTrim(new ArmorTrim(TrimMaterial.NETHERITE, pattern));
            s.setItemMeta(meta);
        }
        return s;
    }

    private ItemStack guerrierSword(String id) {
        ItemStack s = makeItem(id, Material.IRON_SWORD, "§bÉpée du Guerrier", "§7Tranchant III • Butin personnalisé");
        ItemMeta m = s.getItemMeta();
        m.addEnchant(Enchantment.SHARPNESS, 3, true);
        m.addEnchant(Enchantment.SWEEPING_EDGE, 3, true);
        m.addEnchant(Enchantment.UNBREAKING, 3, true);
        m.addEnchant(Enchantment.MENDING, 1, true);
        m.removeItemFlags(ItemFlag.HIDE_ENCHANTS); // les vrais enchantements doivent rester visibles
        s.setItemMeta(m);
        return s;
    }

    private ItemStack hermesBoots(String id) {
        ItemStack s = makeItem(id, Material.LEATHER_BOOTS, "§fBottes d'Hermès", "§fAiles blanches • Vitesse 30 • Saut III");
        if (s.getItemMeta() instanceof LeatherArmorMeta m) {
            m.setColor(Color.fromRGB(245, 245, 245));
            s.setItemMeta(m);
        }
        return s;
    }

    // ------------------------------------------------------------------ générateurs de mobs

    @EventHandler(ignoreCancelled = true)
    public void onGeneratorPlace(BlockPlaceEvent e) {
        String id = idOf(e.getItemInHand());
        EntityType type = id == null ? null : generatorTypes.get(id);
        if (type == null) return;
        Block block = e.getBlockPlaced();
        // Neutralise le spawner vanilla (sinon il ferait apparaître des cochons en plus de notre tâche).
        if (block.getState() instanceof CreatureSpawner spawner) {
            spawner.setSpawnedType(type);
            spawner.setRequiredPlayerRange(0);
            spawner.update();
        }
        generators.set(locKey(block.getLocation()), id);
        saveGenerators();
        e.getPlayer().sendMessage("§aGénérateur placé !");
    }

    @EventHandler(ignoreCancelled = true)
    public void onGeneratorBreak(BlockBreakEvent e) {
        Block block = e.getBlock();
        if (block.getType() != Material.SPAWNER) return;
        String key = locKey(block.getLocation());
        String id = generators.getString(key);
        if (id == null) return;
        generators.set(key, null);
        saveGenerators();
        e.setDropItems(false);
        e.setExpToDrop(0);
        if (e.getPlayer().getGameMode() != GameMode.CREATIVE) {
            ItemStack item = createReward(id);
            if (item != null) block.getWorld().dropItemNaturally(block.getLocation().add(0.5, 0.5, 0.5), item);
        }
    }

    private void startGeneratorTask() {
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            boolean dirty = false;
            for (String key : new ArrayList<>(generators.getKeys(false))) {
                EntityType type = generatorTypes.get(generators.getString(key));
                if (type == null) continue;
                Location loc = parseLoc(key);
                if (loc == null) continue;
                World world = loc.getWorld();
                if (world == null) continue; // monde non chargé : on garde l'entrée
                if (!world.isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) continue; // ne force pas le chargement
                if (loc.getBlock().getType() != Material.SPAWNER) {
                    generators.set(key, null);
                    dirty = true;
                    continue;
                }
                if (world.getNearbyPlayers(loc, 24).isEmpty()) continue; // comme un spawner vanilla : seulement si un joueur est proche
                long sameType = world.getNearbyEntities(loc, 8, 5, 8, en -> en.getType() == type).size();
                if (sameType >= 12) continue;
                Location spawn = loc.clone().add(0.5, 1, 0.5);
                if (!spawn.getBlock().isPassable() || !spawn.clone().add(0, 1, 0).getBlock().isPassable()) continue;
                world.spawnEntity(spawn, type);
            }
            if (dirty) saveGenerators();
        }, 100L, 200L);
    }

    private void saveGenerators() {
        try {
            generators.save(generatorsFile);
        } catch (IOException e) {
            getLogger().warning("Sauvegarde des générateurs impossible.");
        }
    }

    private String locKey(Location l) {
        return l.getWorld().getName() + "," + l.getBlockX() + "," + l.getBlockY() + "," + l.getBlockZ();
    }

    private Location parseLoc(String key) {
        try {
            String[] a = key.split(",");
            return new Location(Bukkit.getWorld(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]));
        } catch (Exception ex) {
            return null;
        }
    }

    // ------------------------------------------------------------------ objets spéciaux

    private void startHermesTask() {
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if ("HERMES_BOOTS".equals(idOf(p.getInventory().getBoots()))) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 29, true, false, true));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 40, 2, true, false, true));
                }
            }
        }, 1L, 20L);
    }

    private void startMedusaTask() {
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!"MEDUSA_HEAD".equals(idOf(p.getInventory().getItemInMainHand()))
                        && !"MEDUSA_HEAD".equals(idOf(p.getInventory().getItemInOffHand()))) continue;
                Location eye = p.getEyeLocation();
                Vector direction = eye.getDirection().normalize();
                for (Entity entity : p.getWorld().getNearbyEntities(eye, 10, 6, 10)) {
                    if (!(entity instanceof Mob target) || !p.hasLineOfSight(target)) continue;
                    Vector toTarget = target.getLocation().add(0, target.getHeight() / 2, 0).toVector()
                            .subtract(eye.toVector()).normalize();
                    if (direction.dot(toTarget) < 0.82) continue;
                    target.setVelocity(new Vector(0, target.getVelocity().getY(), 0));
                    target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 10, 10, true, false, false));
                }
            }
        }, 1L, 5L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onZeusHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        if (zeusBusy.contains(p.getUniqueId())) return;
        if (!"ZEUS_LIGHTNING".equals(idOf(p.getInventory().getItemInMainHand()))) return;
        if (!(e.getEntity() instanceof LivingEntity target)) return;
        if (random.nextDouble() >= 0.5) return;
        target.getWorld().strikeLightningEffect(target.getLocation());
        zeusBusy.add(p.getUniqueId());
        try {
            target.damage(10.0, p); // vrais dégâts attribués au joueur (kill, protections, etc.)
        } finally {
            zeusBusy.remove(p.getUniqueId());
        }
    }

    // ------------------------------------------------------------------ boutique

    private static final class ShopHolder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private void openShop(Player p) {
        if (economy() == null) {
            p.sendMessage("§cLa boutique est indisponible (aucune économie détectée).");
            return;
        }
        ShopHolder holder = new ShopHolder();
        Inventory inv = Bukkit.createInventory(holder, 27, text("§8JUSTE-SMP • Clés"));
        holder.inventory = inv;
        fillShop(inv, p);
        p.openInventory(inv);
    }

    private void fillShop(Inventory inv, Player p) {
        Economy eco = economy();
        for (int i = 0; i < TIERS.size(); i++) {
            String tier = TIERS.get(i);
            ItemStack key = makeKey(tier);
            ItemMeta meta = key.getItemMeta();
            // L'objet affiché n'est PAS une vraie clé : on retire son identifiant (anti-duplication en créatif).
            meta.getPersistentDataContainer().remove(idKey);
            double price = getConfig().getDouble("prices." + tier);
            meta.lore(List.of(
                    text("§7Prix : §e" + eco.format(price)),
                    text("§7Solde : §a" + eco.format(eco.getBalance(p))),
                    text("§eClique pour acheter")));
            key.setItemMeta(meta);
            inv.setItem(10 + i, key);
        }
    }

    @EventHandler
    public void onShopClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof ShopHolder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        int index = e.getSlot() - 10;
        if (index < 0 || index >= TIERS.size()) return;

        Economy eco = economy();
        if (eco == null) {
            p.sendMessage("§cLa boutique est indisponible.");
            return;
        }
        String tier = TIERS.get(index);
        double price = getConfig().getDouble("prices." + tier);
        if (!eco.has(p, price)) {
            p.sendMessage("§cTu n'as pas assez d'argent.");
            return;
        }
        EconomyResponse response = eco.withdrawPlayer(p, price);
        if (!response.transactionSuccess()) {
            p.sendMessage("§cPaiement refusé : " + response.errorMessage);
            return;
        }
        giveOrDrop(p, makeKey(tier));
        p.sendMessage("§aTu as acheté une clé " + title(tier) + " pour " + eco.format(price) + " !");
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        fillShop(e.getView().getTopInventory(), p); // met à jour le solde sans rouvrir le menu
    }

    @EventHandler
    public void onShopDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof ShopHolder) e.setCancelled(true);
    }
}
