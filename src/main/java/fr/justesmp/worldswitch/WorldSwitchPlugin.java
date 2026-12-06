package fr.justesmp.worldswitch;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.EnumSet;
import java.util.stream.Collectors;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

public final class WorldSwitchPlugin extends JavaPlugin {

    /** Blocs sur lesquels on ne veut ni atterrir, ni avoir dans les jambes / la tête. */
    private static final Set<Material> DANGEROUS = EnumSet.of(
            Material.MAGMA_BLOCK, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
            Material.CACTUS, Material.FIRE, Material.SOUL_FIRE,
            Material.LAVA, Material.WATER, Material.POWDER_SNOW,
            Material.SWEET_BERRY_BUSH, Material.COBWEB, Material.WITHER_ROSE
    );

    /** Joueurs dont une recherche /survie est en cours (évite le spam de la commande). */
    private final Set<UUID> searching = ConcurrentHashMap.newKeySet();

    @Override
    public void onEnable() {
        saveDefaultConfig();
        // On attend le premier tick pour que le monde principal soit entièrement chargé.
        getServer().getScheduler().runTask(this, this::loadSurvivalWorld);
        getLogger().info("JUSTE-SMP-WorldSwitch activé !");
    }

    /** Paper ne charge que le monde principal : on charge ici le monde de survie s'il existe sur le disque. */
    private void loadSurvivalWorld() {
        if (getConfig().getBoolean("auto-load-survival-world", true)) {
            String name = getConfig().getString("survival-world", "Survie").trim();
            if (resolveWorld(name) == null) {
                File folder = new File(getServer().getWorldContainer(), name);
                if (!folder.isDirectory()) {
                    getLogger().warning("Dossier du monde '" + name + "' introuvable dans "
                            + getServer().getWorldContainer().getAbsolutePath()
                            + " : le monde de survie n'a pas été chargé.");
                } else {
                    try {
                        World loaded = new WorldCreator(name).createWorld();
                        if (loaded != null) {
                            getLogger().info("Monde de survie '" + loaded.getName() + "' chargé.");
                        } else {
                            getLogger().warning("Le monde '" + name + "' n'a pas pu être chargé.");
                        }
                    } catch (Exception e) {
                        getLogger().warning("Erreur au chargement du monde '" + name + "' : " + e);
                    }
                }
            }
        }
        getLogger().info("Mondes chargés : " + getServer().getWorlds().stream()
                .map(World::getName).collect(Collectors.joining(", ")));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Cette commande doit être utilisée en jeu.", NamedTextColor.RED));
            return true;
        }

        switch (command.getName().toLowerCase()) {
            case "setlobby" -> setLobby(player);
            case "lobby" -> goToLobby(player);
            case "survie" -> goToSurvival(player);
            default -> {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ /setlobby

    private void setLobby(Player player) {
        if (!player.hasPermission("worldswitch.setlobby")) {
            player.sendMessage(Component.text("Tu n'as pas la permission.", NamedTextColor.RED));
            return;
        }
        Location loc = player.getLocation();
        getConfig().set("lobby.world", loc.getWorld().getName());
        getConfig().set("lobby.x", loc.getX());
        getConfig().set("lobby.y", loc.getY());
        getConfig().set("lobby.z", loc.getZ());
        getConfig().set("lobby.yaw", (double) loc.getYaw());
        getConfig().set("lobby.pitch", (double) loc.getPitch());
        saveConfig();
        player.sendMessage(Component.text("Point du lobby enregistré !", NamedTextColor.GREEN));
    }

    // ------------------------------------------------------------------ /lobby

    private void goToLobby(Player player) {
        String worldName = getConfig().getString("lobby.world");
        if (worldName == null) {
            player.sendMessage(Component.text(
                    "Le lobby n'est pas encore défini. Utilise /setlobby au point d'arrivée.", NamedTextColor.RED));
            return;
        }
        World world = resolveWorld(worldName);
        if (world == null) {
            reportMissingWorld(player, worldName, "du lobby");
            return;
        }
        Location target = new Location(world,
                getConfig().getDouble("lobby.x"),
                getConfig().getDouble("lobby.y"),
                getConfig().getDouble("lobby.z"),
                (float) getConfig().getDouble("lobby.yaw"),
                (float) getConfig().getDouble("lobby.pitch"));
        player.teleportAsync(target).thenAccept(success -> {
            if (success) player.sendMessage(Component.text("Téléportation au lobby !", NamedTextColor.GREEN));
            else player.sendMessage(Component.text("La téléportation a échoué.", NamedTextColor.RED));
        });
    }

    // ------------------------------------------------------------------ /survie

    private void goToSurvival(Player player) {
        String worldName = getConfig().getString("survival-world", "survie");
        World world = resolveWorld(worldName);
        if (world == null) {
            reportMissingWorld(player, worldName, "survie");
            return;
        }

        UUID id = player.getUniqueId();
        if (!searching.add(id)) {
            player.sendMessage(Component.text("Une recherche est déjà en cours...", NamedTextColor.YELLOW));
            return;
        }

        int radius = Math.max(100, getConfig().getInt("random-teleport.radius", 5000));
        int attempts = Math.max(10, getConfig().getInt("random-teleport.attempts", 80));
        player.sendMessage(Component.text("Recherche d'une zone sûre...", NamedTextColor.GRAY));

        findSafeLocation(world, radius, attempts, safe -> {
            if (!player.isOnline()) {
                searching.remove(id);
                return;
            }
            if (safe == null) {
                searching.remove(id);
                player.sendMessage(Component.text(
                        "Impossible de trouver une zone sûre. Réessaie dans quelques instants.", NamedTextColor.RED));
                return;
            }
            player.teleportAsync(safe).whenComplete((success, error) -> {
                searching.remove(id);
                if (error == null && Boolean.TRUE.equals(success)) {
                    player.sendMessage(Component.text("Bienvenue dans le monde survie !", NamedTextColor.GREEN));
                } else {
                    player.sendMessage(Component.text("La téléportation a échoué.", NamedTextColor.RED));
                }
            });
        });
    }

    // ------------------------------------------------------------------ mondes

    /** Cherche un monde chargé par son nom, sans tenir compte des majuscules ni des espaces autour. */
    private World resolveWorld(String name) {
        if (name == null) return null;
        String wanted = name.trim();
        World exact = getServer().getWorld(wanted);
        if (exact != null) return exact;
        for (World candidate : getServer().getWorlds()) {
            if (candidate.getName().equalsIgnoreCase(wanted)) return candidate;
        }
        return null;
    }

    /** Signale un monde introuvable et liste les mondes réellement chargés (aux admins et dans la console). */
    private void reportMissingWorld(Player player, String configured, String role) {
        String loaded = getServer().getWorlds().stream()
                .map(World::getName)
                .collect(Collectors.joining(", "));
        getLogger().warning("Monde " + role + " '" + configured + "' introuvable. Mondes chargés : " + loaded);
        player.sendMessage(Component.text(
                "Le monde " + role + " '" + configured + "' n'est pas chargé.", NamedTextColor.RED));
        if (player.hasPermission("worldswitch.setlobby")) {
            player.sendMessage(Component.text("Mondes chargés : " + loaded, NamedTextColor.YELLOW));
            player.sendMessage(Component.text(
                    "Corrige 'survival-world' dans plugins/JUSTE-SMP-WorldSwitch/config.yml.", NamedTextColor.YELLOW));
        }
    }

    /**
     * Cherche une position sûre sans bloquer le serveur : chaque chunk est chargé
     * de façon asynchrone, un essai après l'autre. Le callback est toujours appelé
     * sur le thread principal (avec null si rien n'a été trouvé).
     */
    private void findSafeLocation(World world, int radius, int attempts, Consumer<Location> callback) {
        Location origin = world.getSpawnLocation();
        attempt(world, origin.getBlockX(), origin.getBlockZ(), radius, attempts, callback);
    }

    private void attempt(World world, int originX, int originZ, int radius, int remaining,
                         Consumer<Location> callback) {
        if (remaining <= 0) {
            callback.accept(null);
            return;
        }
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        int x = originX + rnd.nextInt(radius * 2 + 1) - radius;
        int z = originZ + rnd.nextInt(radius * 2 + 1) - radius;

        world.getChunkAtAsync(x >> 4, z >> 4).whenComplete((chunk, error) ->
                getServer().getScheduler().runTask(this, () -> {
                    Location safe = (error == null && chunk != null) ? evaluate(world, x, z) : null;
                    if (safe != null) {
                        callback.accept(safe);
                    } else {
                        attempt(world, originX, originZ, radius, remaining - 1, callback);
                    }
                }));
    }

    /** Renvoie une position sûre en (x, z), ou null si la colonne n'est pas adaptée. */
    private Location evaluate(World world, int x, int z) {
        int y = world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        if (y <= world.getMinHeight() || y + 2 >= world.getMaxHeight()) return null;

        Material floor = world.getBlockAt(x, y, z).getType();
        if (!floor.isSolid() || DANGEROUS.contains(floor)) return null;
        if (!isFree(world.getBlockAt(x, y + 1, z)) || !isFree(world.getBlockAt(x, y + 2, z))) return null;

        Location loc = new Location(world, x + 0.5, y + 1.0, z + 0.5);
        if (!world.getWorldBorder().isInside(loc)) return null;
        return loc;
    }

    private boolean isFree(Block block) {
        return block.isPassable() && !block.isLiquid() && !DANGEROUS.contains(block.getType());
    }
}
