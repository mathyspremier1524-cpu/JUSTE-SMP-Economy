package fr.justesmp.lootbox;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class LootBoxPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private Economy economy;
    private NamespacedKey itemId;
    private final Random random = new Random();
    private final Map<String, EntityType> generatorTypes = Map.of(
            "ZOMBIE_GENERATOR", EntityType.ZOMBIE,
            "CREEPER_GENERATOR", EntityType.CREEPER,
            "IRON_GOLEM_GENERATOR", EntityType.IRON_GOLEM
    );
    private File generatorsFile;
    private YamlConfiguration generators;

    private static final Map<String, String> BOX_NAMES = Map.of(
            "citoyen", "§6Caisse Citoyen", "guerrier", "§bCaisse Guerrier",
            "heros", "§fCaisse Héros", "dieux", "§eCaisse Dieux", "olympe", "§5Caisse Olympe"
    );

    @Override public void onEnable() {
        saveDefaultConfig();
        itemId = new NamespacedKey(this, "item_id");
        if (!setupEconomy()) {
            getLogger().severe("Vault/Economy introuvable. Vérifie Vault et EssentialsX.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        generatorsFile = new File(getDataFolder(), "generators.yml");
        if (!generatorsFile.exists()) {
            try { getDataFolder().mkdirs(); generatorsFile.createNewFile(); }
            catch (IOException e) { getLogger().severe("Impossible de créer generators.yml"); }
        }
        generators = YamlConfiguration.loadConfiguration(generatorsFile);
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("lootbox")).setExecutor(this);
        startGeneratorTask();
        startHermesTask();
        startMedusaTask();
        getLogger().info("JUSTE-SMP LootBox activé.");
    }

    private boolean setupEconomy() {
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) return false;
        economy = rsp.getProvider();
        return economy != null;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) { sender.sendMessage("§e/lootbox give <joueur> <caisse|all>"); sender.sendMessage("§e/lootbox shop"); return true; }
        if (args[0].equalsIgnoreCase("shop")) {
            if (!(sender instanceof Player p)) { sender.sendMessage("Commande joueur uniquement."); return true; }
            openShop(p); return true;
        }
        if (!sender.hasPermission("justesmp.lootbox.admin")) { sender.sendMessage("§cTu n'as pas la permission."); return true; }
        if (args[0].equalsIgnoreCase("reload")) {
            reloadConfig(); sender.sendMessage("§aConfiguration rechargée."); return true;
        }
        if (args[0].equalsIgnoreCase("give") && args.length >= 3) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) { sender.sendMessage("§cJoueur introuvable ou hors ligne."); return true; }
            if (args[2].equalsIgnoreCase("all")) {
                for (String tier : BOX_NAMES.keySet()) givePair(target, tier);
                sender.sendMessage("§aLes 5 caisses et clés ont été données à " + target.getName() + ".");
            } else if (BOX_NAMES.containsKey(args[2].toLowerCase(Locale.ROOT))) {
                givePair(target, args[2].toLowerCase(Locale.ROOT));
                sender.sendMessage("§aCaisse et clé données à " + target.getName() + ".");
            } else sender.sendMessage("§cCaisse inconnue.");
            return true;
        }
        sender.sendMessage("§e/lootbox give <joueur> <citoyen|guerrier|heros|dieux|olympe|all>");
        return true;
    }

    private void givePair(Player p, String tier) {
        p.getInventory().addItem(makeItem("BOX_" + tier.toUpperCase(Locale.ROOT), Material.CHEST, BOX_NAMES.get(tier), "§7Clic droit avec une clé assortie."));
        p.getInventory().addItem(makeKey(tier));
    }

    private ItemStack makeKey(String tier) {
        Material mat = switch (tier) {
            case "citoyen" -> Material.IRON_NUGGET; case "guerrier" -> Material.IRON_INGOT;
            case "heros" -> Material.GOLD_INGOT; case "dieux" -> Material.AMETHYST_SHARD;
            default -> Material.NETHER_STAR;
        };
        return makeItem("KEY_" + tier.toUpperCase(Locale.ROOT), mat, "§eClé " + title(tier), "§7Ouvre uniquement la caisse " + title(tier) + ".");
    }

    private ItemStack makeItem(String id, Material material, String name, String lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(List.of(lore, "§8JUSTE-SMP"));
        meta.getPersistentDataContainer().set(itemId, PersistentDataType.STRING, id);
        meta.addEnchant(Enchantment.UNBREAKING, 1, true);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
        stack.setItemMeta(meta);
        return stack;
    }

    private String itemId(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return null;
        return stack.getItemMeta().getPersistentDataContainer().get(itemId, PersistentDataType.STRING);
    }

    @EventHandler public void onInteract(PlayerInteractEvent e) {
        if (!e.getAction().isRightClick()) return;
        ItemStack hand = e.getItem();
        String id = itemId(hand);
        if (id == null || !id.startsWith("BOX_")) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        String tier = id.substring(4).toLowerCase(Locale.ROOT);
        String keyId = "KEY_" + tier.toUpperCase(Locale.ROOT);
        int slot = findItem(p, keyId);
        if (slot < 0) { p.sendMessage("§cIl te faut la clé " + title(tier) + " !"); return; }
        if (!canFitReward(p, tier)) { p.sendMessage("§cTon inventaire est plein ! La clé n'a pas été consommée."); return; }
        removeOne(p, slot);
        giveReward(p, tier);
        p.sendMessage("§aTu as ouvert la caisse " + title(tier) + " !");
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
        if (hand.getAmount() <= 1) p.getInventory().setItemInMainHand(null);
        else hand.setAmount(hand.getAmount() - 1);
    }

    private int findItem(Player p, String wanted) {
        for (int i = 0; i < p.getInventory().getSize(); i++) if (wanted.equals(itemId(p.getInventory().getItem(i)))) return i;
        return -1;
    }
    private void removeOne(Player p, int slot) {
        ItemStack s = p.getInventory().getItem(slot);
        if (s.getAmount() <= 1) p.getInventory().setItem(slot, null); else s.setAmount(s.getAmount() - 1);
    }
    private boolean canFitReward(Player p, String tier) {
        ItemStack test = rollReward(tier);
        ItemStack[] contents = p.getInventory().getStorageContents();
        Map<Integer, ItemStack> leftovers = p.getInventory().addItem(test.clone());
        p.getInventory().setStorageContents(contents);
        return leftovers.isEmpty();
    }

    private void giveReward(Player p, String tier) {
        ItemStack reward = rollReward(tier);
        p.getInventory().addItem(reward);
        p.sendMessage("§6Récompense : §f" + reward.getItemMeta().getDisplayName() + " §7x" + reward.getAmount());
    }

    private ItemStack rollReward(String tier) {
        List<Map<?, ?>> entries = getConfig().getMapList("rewards." + tier);
        double total = entries.stream().mapToDouble(m -> ((Number)m.get("chance")).doubleValue()).sum();
        double roll = random.nextDouble() * total;
        Map<?, ?> selected = entries.get(entries.size() - 1);
        for (Map<?, ?> entry : entries) {
            roll -= ((Number)entry.get("chance")).doubleValue();
            if (roll < 0) { selected = entry; break; }
        }
        String id = String.valueOf(selected.get("id"));
        int amount = ((Number)selected.get("amount")).intValue();
        ItemStack item = createReward(id);
        item.setAmount(amount);
        return item;
    }

    private ItemStack createReward(String id) {
        Material material;
        String name = "§f" + id.replace('_', ' ');
        switch (id) {
            case "KEY_GUERRIER" -> { return makeKey("guerrier"); }
            case "KEY_HEROS" -> { return makeKey("heros"); }
            case "KEY_DIEUX" -> { return makeKey("dieux"); }
            case "KEY_OLYMPE" -> { return makeKey("olympe"); }
            case "SILENCE_HELMET" -> { return trimmedArmor(Material.IRON_HELMET, "SILENCE_HELMET"); }
            case "WARD_CHESTPLATE" -> { return trimmedArmor(Material.IRON_CHESTPLATE, id); }
            case "WARD_LEGGINGS" -> { return trimmedArmor(Material.IRON_LEGGINGS, id); }
            case "WARD_BOOTS" -> { return trimmedArmor(Material.IRON_BOOTS, id); }
            case "GUERRIER_SWORD" -> {
                ItemStack s = makeItem(id, Material.IRON_SWORD, "§bÉpée du Guerrier", "§7Tranchant III • Butin personnalisé");
                ItemMeta m = s.getItemMeta();
                m.addEnchant(Enchantment.SHARPNESS, 3, true);
                m.addEnchant(Enchantment.SWEEPING_EDGE, 3, true);
                m.addEnchant(Enchantment.UNBREAKING, 3, true);
                m.addEnchant(Enchantment.MENDING, 1, true);
                s.setItemMeta(m); return s;
            }
            case "HERMES_BOOTS" -> {
                ItemStack s = makeItem(id, Material.LEATHER_BOOTS, "§fBottes d'Hermès", "§fAiles blanches • Vitesse 30 • Saut III");
                LeatherArmorMeta m = (LeatherArmorMeta)s.getItemMeta();
                m.setColor(Color.fromRGB(245,245,245)); s.setItemMeta(m); return s;
            }
            case "ZOMBIE_GENERATOR", "CREEPER_GENERATOR", "IRON_GOLEM_GENERATOR" ->
                    { return makeItem(id, Material.SPAWNER, "§dGénérateur " + id.replace("_GENERATOR","").toLowerCase(), "§7À poser pour générer le mob."); }
            case "ZEUS_LIGHTNING" -> { return makeItem(id, Material.TRIDENT, "§eFoudre de Zeus", "§750% de chance d'invoquer la foudre à chaque coup."); }
            case "MEDUSA_HEAD" -> { return makeItem(id, Material.PLAYER_HEAD, "§5Tête de Méduse", "§7Immobilise les créatures regardées à courte portée."); }
            default -> {
                material = Material.matchMaterial(id);
                if (material == null) material = Material.PAPER;
            }
        }
        return makeItem(id, material, name, "§8Récompense JUSTE-SMP");
    }

    private ItemStack trimmedArmor(Material material, String id) {
        ItemStack s = makeItem(id, material, "§bArmure du Guerrier", "§7Ornement de Silence/Ward.");
        return s;
    }

    @EventHandler public void onGeneratorPlace(BlockPlaceEvent e) {
        String id = itemId(e.getItemInHand());
        if (id == null || !generatorTypes.containsKey(id)) return;
        Location l = e.getBlockPlaced().getLocation();
        String key = locKey(l);
        generators.set(key, id);
        saveGenerators();
        e.getPlayer().sendMessage("§aGénérateur placé !");
    }

    private void startGeneratorTask() {
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (String key : new HashSet<>(generators.getKeys(false))) {
                String id = generators.getString(key);
                EntityType type = generatorTypes.get(id);
                if (type == null) continue;
                Location loc = parseLoc(key);
                if (loc == null || loc.getWorld() == null || loc.getBlock().getType() != Material.SPAWNER) {
                    generators.set(key, null); saveGenerators(); continue;
                }
                if (loc.getWorld().getNearbyEntities(loc, 8, 5, 8).size() < 12) {
                    loc.getWorld().spawnEntity(loc.clone().add(0.5, 1, 0.5), type);
                }
            }
        }, 100L, 200L);
    }

    private void startHermesTask() {
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                ItemStack boots = p.getInventory().getBoots();
                if ("HERMES_BOOTS".equals(itemId(boots))) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 29, true, false, true));
                    p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 40, 2, true, false, true));
                }
            }
        }, 1L, 20L);
    }

    private void startMedusaTask() {
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!"MEDUSA_HEAD".equals(itemId(p.getInventory().getItemInMainHand())) &&
                    !"MEDUSA_HEAD".equals(itemId(p.getInventory().getItemInOffHand()))) continue;
                Location eye = p.getEyeLocation();
                for (Entity entity : p.getWorld().getNearbyEntities(eye, 10, 6, 10)) {
                    if (!(entity instanceof LivingEntity target) || target == p || target instanceof Player) continue;
                    VectorDirection.freezeIfInFront(p, target);
                }
            }
        }, 1L, 5L);
    }

    @EventHandler public void onZeusHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        ItemStack weapon = p.getInventory().getItemInMainHand();
        if (!"ZEUS_LIGHTNING".equals(itemId(weapon))) return;
        if (random.nextDouble() >= 0.5 || !(e.getEntity() instanceof LivingEntity target)) return;
        target.getWorld().strikeLightningEffect(target.getLocation());
        double newHealth = Math.max(0.0, target.getHealth() - 10.0);
        target.setHealth(newHealth);
    }

    private void openShop(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, "§8JUSTE-SMP • Clés");
        String[] tiers = {"citoyen","guerrier","heros","dieux","olympe"};
        for (int i=0;i<tiers.length;i++) {
            String tier = tiers[i];
            ItemStack key = makeKey(tier);
            ItemMeta meta = key.getItemMeta();
            double price = getConfig().getDouble("prices." + tier);
            meta.setLore(List.of("§7Prix : §e" + economy.format(price), "§7Solde : §a" + economy.format(economy.getBalance(p)), "§eClique pour acheter"));
            key.setItemMeta(meta);
            inv.setItem(10+i, key);
        }
        p.openInventory(inv);
    }

    @EventHandler public void onShopClick(org.bukkit.event.inventory.InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !e.getView().getTitle().equals("§8JUSTE-SMP • Clés")) return;
        e.setCancelled(true);
        int slot = e.getRawSlot();
        if (slot < 10 || slot > 14) return;
        String tier = new String[]{"citoyen","guerrier","heros","dieux","olympe"}[slot-10];
        double price = getConfig().getDouble("prices." + tier);
        if (!economy.has(p, price)) { p.sendMessage("§cTu n'as pas assez d'argent."); return; }
        economy.withdrawPlayer(p, price);
        p.getInventory().addItem(makeKey(tier));
        p.sendMessage("§aTu as acheté une clé " + title(tier) + " pour " + economy.format(price) + " !");
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
        openShop(p);
    }

    private void saveGenerators() {
        try { generators.save(generatorsFile); } catch (IOException e) { getLogger().warning("Sauvegarde des générateurs impossible."); }
    }
    private String locKey(Location l) { return l.getWorld().getName()+","+l.getBlockX()+","+l.getBlockY()+","+l.getBlockZ(); }
    private Location parseLoc(String key) {
        try { String[] a=key.split(","); return new Location(Bukkit.getWorld(a[0]), Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3])); }
        catch (Exception ex) { return null; }
    }
    private String title(String tier) { return tier.substring(0,1).toUpperCase(Locale.ROOT)+tier.substring(1); }

    private static final class VectorDirection {
        static void freezeIfInFront(Player p, LivingEntity target) {
            org.bukkit.util.Vector direction = p.getEyeLocation().getDirection().normalize();
            org.bukkit.util.Vector toTarget = target.getLocation().add(0, target.getHeight()/2, 0).toVector()
                    .subtract(p.getEyeLocation().toVector()).normalize();
            if (direction.dot(toTarget) < 0.82) return;
            if (target instanceof Player victim && victim.isBlocking()) return;
            target.setVelocity(new org.bukkit.util.Vector(0,0,0));
            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 10, 10, true, false, false));
            target.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 10, 128, true, false, false));
        }
    }
}
