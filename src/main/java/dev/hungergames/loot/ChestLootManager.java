package dev.hungergames.loot;

import dev.hungergames.HungerGamesPlugin;
import dev.hungergames.arena.ArenaManager;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** Refills all chests inside the configured arena cuboid with random loot. */
public final class ChestLootManager {
    private final HungerGamesPlugin plugin;
    private final ArenaManager arenaManager;

    public ChestLootManager(HungerGamesPlugin plugin, ArenaManager arenaManager) {
        this.plugin = plugin;
        this.arenaManager = arenaManager;
    }

    /**
     * Scans the arena cuboid and refills every chest found.
     *
     * @return the number of chest inventories refilled
     */
    public int refillArenaChests() {
        if (!plugin.getConfig().getBoolean("loot.enabled", true)) {
            return 0;
        }
        if (!arenaManager.isReady()) {
            return 0;
        }

        List<LootEntry> lootTable = loadLootTable();
        if (lootTable.isEmpty()) {
            plugin.getLogger().warning("Chest refill skipped: loot.items in config.yml is empty or invalid.");
            return 0;
        }

        int totalWeight = lootTable.stream().mapToInt(LootEntry::weight).sum();
        int minItems = Math.max(1, plugin.getConfig().getInt("loot.min-items-per-chest", 3));
        int maxItems = Math.max(minItems, plugin.getConfig().getInt("loot.max-items-per-chest", 7));

        Location pos1 = arenaManager.getPos1();
        Location pos2 = arenaManager.getPos2();
        World world = pos1.getWorld();

        int minX = Math.min(pos1.getBlockX(), pos2.getBlockX());
        int maxX = Math.max(pos1.getBlockX(), pos2.getBlockX());
        int minY = Math.min(pos1.getBlockY(), pos2.getBlockY());
        int maxY = Math.max(pos1.getBlockY(), pos2.getBlockY());
        int minZ = Math.min(pos1.getBlockZ(), pos2.getBlockZ());
        int maxZ = Math.max(pos1.getBlockZ(), pos2.getBlockZ());

        int minChunkX = minX >> 4;
        int maxChunkX = maxX >> 4;
        int minChunkZ = minZ >> 4;
        int maxChunkZ = maxZ >> 4;

        Set<Location> refilledInventories = new HashSet<>();
        int refilledCount = 0;

        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                Chunk chunk = world.getChunkAt(cx, cz);
                for (BlockState state : chunk.getTileEntities()) {
                    if (!(state instanceof Chest chest)) {
                        continue;
                    }
                    int bx = chest.getX();
                    int by = chest.getY();
                    int bz = chest.getZ();
                    if (bx < minX || bx > maxX || by < minY || by > maxY || bz < minZ || bz > maxZ) {
                        continue;
                    }

                    Inventory inventory = chest.getInventory();
                    Location invLocation = inventory.getLocation();
                    if (invLocation != null && !refilledInventories.add(invLocation)) {
                        // Already filled the other half of this double chest.
                        continue;
                    }

                    fillInventory(inventory, lootTable, totalWeight, minItems, maxItems);
                    refilledCount++;
                }
            }
        }

        return refilledCount;
    }

    private void fillInventory(Inventory inventory, List<LootEntry> lootTable, int totalWeight,
                               int minItems, int maxItems) {
        inventory.clear();
        ThreadLocalRandom random = ThreadLocalRandom.current();

        int size = inventory.getSize();
        int itemCount = Math.min(size, random.nextInt(minItems, maxItems + 1));

        List<Integer> slots = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            slots.add(i);
        }
        Collections.shuffle(slots, random);

        for (int i = 0; i < itemCount; i++) {
            LootEntry entry = pickWeighted(lootTable, totalWeight, random);
            int amount = random.nextInt(entry.minAmount(), entry.maxAmount() + 1);
            inventory.setItem(slots.get(i), new ItemStack(entry.material(), amount));
        }
    }

    private LootEntry pickWeighted(List<LootEntry> table, int totalWeight, ThreadLocalRandom random) {
        int roll = random.nextInt(totalWeight);
        int cumulative = 0;
        for (LootEntry entry : table) {
            cumulative += entry.weight();
            if (roll < cumulative) {
                return entry;
            }
        }
        return table.get(table.size() - 1);
    }

    private List<LootEntry> loadLootTable() {
        List<LootEntry> entries = new ArrayList<>();
        for (Map<?, ?> raw : plugin.getConfig().getMapList("loot.items")) {
            Object matObj = raw.get("material");
            if (matObj == null) {
                continue;
            }
            Material material = Material.matchMaterial(String.valueOf(matObj));
            if (material == null || !material.isItem()) {
                plugin.getLogger().warning("Skipping invalid loot material: " + matObj);
                continue;
            }
            int min = Math.max(1, toInt(raw.get("min-amount"), 1));
            int max = Math.max(min, toInt(raw.get("max-amount"), min));
            int weight = Math.max(1, toInt(raw.get("weight"), 10));
            entries.add(new LootEntry(material, min, max, weight));
        }
        return entries;
    }

    private int toInt(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String str) {
            try {
                return Integer.parseInt(str);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private record LootEntry(Material material, int minAmount, int maxAmount, int weight) { }
}
