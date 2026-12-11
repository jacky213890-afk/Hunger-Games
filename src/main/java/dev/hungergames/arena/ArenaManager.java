package dev.hungergames.arena;

import dev.hungergames.HungerGamesPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Loads and persists the selected arena cuboid and player spawn points. */
public final class ArenaManager {
    private final HungerGamesPlugin plugin;
    private Location pos1;
    private Location pos2;
    private final List<Location> spawnPoints = new ArrayList<>();

    public ArenaManager(HungerGamesPlugin plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        pos1 = readCorner("arena.pos1");
        pos2 = readCorner("arena.pos2");

        spawnPoints.clear();
        for (Map<?, ?> entry : plugin.getConfig().getMapList("spawns")) {
            Object worldObject = entry.get("world");
            if (worldObject == null) {
                continue;
            }
            World world = Bukkit.getWorld(String.valueOf(worldObject));
            if (world == null) {
                plugin.getLogger().warning("Skipping a saved spawn because world '" + worldObject + "' is not loaded.");
                continue;
            }
            try {
                double x = number(entry.get("x"));
                double y = number(entry.get("y"));
                double z = number(entry.get("z"));
                Object yawValue = entry.containsKey("yaw") ? entry.get("yaw") : 0;
                Object pitchValue = entry.containsKey("pitch") ? entry.get("pitch") : 0;
                float yaw = (float) number(yawValue);
                float pitch = (float) number(pitchValue);
                Location loadedSpawn = new Location(world, x, y, z, yaw, pitch);
                if (spawnPoints.stream().noneMatch(existing -> sameBlock(existing, loadedSpawn))) {
                    spawnPoints.add(loadedSpawn);
                }
            } catch (IllegalArgumentException exception) {
                plugin.getLogger().warning("Skipping an invalid saved spawn point: " + exception.getMessage());
            }
        }
    }

    private Location readCorner(String path) {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection(path);
        if (section == null) {
            return null;
        }
        String worldName = plugin.getConfig().getString("arena.world", "");
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            return null;
        }
        return new Location(world,
                section.getInt("x"),
                section.getInt("y"),
                section.getInt("z"));
    }

    private double number(Object value) {
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        throw new IllegalArgumentException("expected a numeric coordinate");
    }

    public boolean setPos1(Location location) {
        Location blockLocation = blockLocation(location);
        if (pos2 != null && !Objects.equals(pos2.getWorld(), blockLocation.getWorld())) {
            pos2 = null;
            plugin.getConfig().set("arena.pos2", null);
        }
        pos1 = blockLocation;
        persistCorner("arena.pos1", pos1);
        plugin.getConfig().set("arena.world", pos1.getWorld().getName());
        plugin.saveConfig();
        return true;
    }

    public boolean setPos2(Location location) {
        Location blockLocation = blockLocation(location);
        if (pos1 != null && !Objects.equals(pos1.getWorld(), blockLocation.getWorld())) {
            return false;
        }
        pos2 = blockLocation;
        plugin.getConfig().set("arena.world", blockLocation.getWorld().getName());
        persistCorner("arena.pos2", pos2);
        plugin.saveConfig();
        return true;
    }

    private Location blockLocation(Location location) {
        return new Location(location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private void persistCorner(String path, Location location) {
        Map<String, Object> values = new HashMap<>();
        values.put("x", location.getBlockX());
        values.put("y", location.getBlockY());
        values.put("z", location.getBlockZ());
        plugin.getConfig().set(path, values);
    }

    public boolean isReady() {
        return pos1 != null && pos2 != null && pos1.getWorld() != null
                && pos1.getWorld().equals(pos2.getWorld());
    }

    public boolean isInside(Location location) {
        if (!isReady() || location == null || location.getWorld() == null
                || !pos1.getWorld().equals(location.getWorld())) {
            return false;
        }
        int minX = Math.min(pos1.getBlockX(), pos2.getBlockX());
        int maxX = Math.max(pos1.getBlockX(), pos2.getBlockX());
        int minY = Math.min(pos1.getBlockY(), pos2.getBlockY());
        int maxY = Math.max(pos1.getBlockY(), pos2.getBlockY());
        int minZ = Math.min(pos1.getBlockZ(), pos2.getBlockZ());
        int maxZ = Math.max(pos1.getBlockZ(), pos2.getBlockZ());
        return location.getX() >= minX && location.getX() < maxX + 1.0
                && location.getY() >= minY && location.getY() < maxY + 1.0
                && location.getZ() >= minZ && location.getZ() < maxZ + 1.0;
    }

    public boolean addSpawn(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        Location stored = location.clone();
        for (Location existing : spawnPoints) {
            if (sameBlock(existing, stored)) {
                return false;
            }
        }
        if (isReady() && !isInside(stored)) {
            return false;
        }
        spawnPoints.add(stored);
        saveSpawns();
        return true;
    }

    public boolean removeSpawnAt(Block clickedBlock) {
        if (clickedBlock == null) {
            return false;
        }
        int x = clickedBlock.getX();
        int y = clickedBlock.getY();
        int z = clickedBlock.getZ();
        World world = clickedBlock.getWorld();
        for (int i = 0; i < spawnPoints.size(); i++) {
            Location spawn = spawnPoints.get(i);
            if (world.equals(spawn.getWorld()) && spawn.getBlockX() == x && spawn.getBlockZ() == z
                    && (spawn.getBlockY() == y || spawn.getBlockY() - 1 == y)) {
                spawnPoints.remove(i);
                saveSpawns();
                return true;
            }
        }
        return false;
    }

    public void clearSpawns() {
        spawnPoints.clear();
        saveSpawns();
    }

    private boolean sameBlock(Location first, Location second) {
        return Objects.equals(first.getWorld(), second.getWorld())
                && first.getBlockX() == second.getBlockX()
                && first.getBlockY() == second.getBlockY()
                && first.getBlockZ() == second.getBlockZ();
    }

    private void saveSpawns() {
        List<Map<String, Object>> serialized = new ArrayList<>(spawnPoints.size());
        for (Location spawn : spawnPoints) {
            Map<String, Object> values = new HashMap<>();
            values.put("world", spawn.getWorld().getName());
            values.put("x", spawn.getX());
            values.put("y", spawn.getY());
            values.put("z", spawn.getZ());
            values.put("yaw", spawn.getYaw());
            values.put("pitch", spawn.getPitch());
            serialized.add(values);
        }
        plugin.getConfig().set("spawns", serialized);
        plugin.saveConfig();
    }

    public List<Location> getValidSpawns() {
        if (!isReady()) {
            return Collections.emptyList();
        }
        List<Location> valid = new ArrayList<>();
        for (Location spawn : spawnPoints) {
            if (isInside(spawn)) {
                valid.add(spawn.clone());
            }
        }
        return valid;
    }

    public List<Location> getSpawns() {
        List<Location> copies = new ArrayList<>(spawnPoints.size());
        for (Location spawn : spawnPoints) {
            copies.add(spawn.clone());
        }
        return Collections.unmodifiableList(copies);
    }

    public int getSpawnCount() {
        return spawnPoints.size();
    }

    public Location getPos1() {
        return pos1 == null ? null : pos1.clone();
    }

    public Location getPos2() {
        return pos2 == null ? null : pos2.clone();
    }

    public String getWorldName() {
        return pos1 != null && pos1.getWorld() != null ? pos1.getWorld().getName()
                : (pos2 != null && pos2.getWorld() != null ? pos2.getWorld().getName() : "not set");
    }
}
