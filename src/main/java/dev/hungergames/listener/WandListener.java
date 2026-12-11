package dev.hungergames.listener;

import dev.hungergames.HungerGamesPlugin;
import dev.hungergames.arena.ArenaManager;
import dev.hungergames.game.GameManager;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

/** Handles the tagged arena and spawn-point tools. */
public final class WandListener implements Listener {
    private final HungerGamesPlugin plugin;
    private final ArenaManager arenaManager;
    private final GameManager gameManager;

    public WandListener(HungerGamesPlugin plugin, ArenaManager arenaManager, GameManager gameManager) {
        this.plugin = plugin;
        this.arenaManager = arenaManager;
        this.gameManager = gameManager;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getClickedBlock() == null) {
            return;
        }
        ItemStack item = event.getItem();
        if (isTagged(item, plugin.getArenaWandKey())) {
            event.setCancelled(true);
            if (!event.getPlayer().isOp()) {
                event.getPlayer().sendMessage("§cOnly operators can use the arena wand.");
                return;
            }
            if (gameManager.isRunning()) {
                event.getPlayer().sendMessage("§cArena setup is locked while a match is running.");
                return;
            }
            handleArenaWand(event);
        } else if (isTagged(item, plugin.getSpawnWandKey())) {
            event.setCancelled(true);
            if (!event.getPlayer().isOp()) {
                event.getPlayer().sendMessage("§cOnly operators can use the spawn wand.");
                return;
            }
            if (gameManager.isRunning()) {
                event.getPlayer().sendMessage("§cSpawn setup is locked while a match is running.");
                return;
            }
            handleSpawnWand(event);
        }
    }

    private boolean isTagged(ItemStack item, org.bukkit.NamespacedKey key) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = item.getItemMeta();
        return meta.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    private void handleArenaWand(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            arenaManager.setPos1(event.getClickedBlock().getLocation());
            player.sendMessage("§aArena Pos1 set to §f" + formatBlock(event.getClickedBlock().getLocation()) + "§a.");
            if (arenaManager.getPos2() == null) {
                player.sendMessage("§7Right-click another block to set Pos2.");
            }
        } else if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            if (!arenaManager.setPos2(event.getClickedBlock().getLocation())) {
                player.sendMessage("§cPos2 must be in the same world as Pos1. Set Pos1 in this world first.");
                return;
            }
            player.sendMessage("§aArena Pos2 set to §f" + formatBlock(event.getClickedBlock().getLocation()) + "§a.");
            player.sendMessage("§aArena bounds saved in config.yml.");
        }
    }

    private void handleSpawnWand(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            Location spawn = event.getClickedBlock().getLocation().add(0.5, 1.0, 0.5);
            spawn.setYaw(player.getLocation().getYaw());
            spawn.setPitch(0.0f);
            if (arenaManager.isReady() && !arenaManager.isInside(spawn)) {
                player.sendMessage("§cThat spawn position is outside the selected arena.");
                return;
            }
            if (arenaManager.addSpawn(spawn)) {
                player.sendMessage("§aSpawn point added. Total saved spawns: §f" + arenaManager.getSpawnCount());
            } else {
                player.sendMessage("§eA spawn point already exists at that block.");
            }
        } else if (event.getAction() == Action.LEFT_CLICK_BLOCK) {
            if (arenaManager.removeSpawnAt(event.getClickedBlock())) {
                player.sendMessage("§aSpawn point removed. Total saved spawns: §f" + arenaManager.getSpawnCount());
            } else {
                player.sendMessage("§eNo spawn point is attached to that block.");
            }
        }
    }

    private String formatBlock(Location location) {
        return location.getBlockX() + ", " + location.getBlockY() + ", " + location.getBlockZ()
                + " in " + location.getWorld().getName();
    }
}
