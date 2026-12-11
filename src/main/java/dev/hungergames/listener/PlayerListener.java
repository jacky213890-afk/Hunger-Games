package dev.hungergames.listener;

import dev.hungergames.HungerGamesPlugin;
import dev.hungergames.arena.ArenaManager;
import dev.hungergames.game.GameManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Match-related movement, combat-state, and player lifecycle listeners. */
public final class PlayerListener implements Listener {
    private final HungerGamesPlugin plugin;
    private final GameManager gameManager;
    private final ArenaManager arenaManager;
    private final Map<UUID, Long> lastBoundaryWarning = new HashMap<>();

    public PlayerListener(HungerGamesPlugin plugin, GameManager gameManager, ArenaManager arenaManager) {
        this.plugin = plugin;
        this.gameManager = gameManager;
        this.arenaManager = arenaManager;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        if (!gameManager.isParticipant(playerId) || gameManager.isEliminated(playerId)) {
            return;
        }
        // Teleports have their own handler; this prevents the setup teleport from being mistaken for movement.
        if (event instanceof PlayerTeleportEvent) {
            return;
        }
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) {
            return;
        }

        if (gameManager.isCountdown()) {
            if (hasPositionChanged(from, to)) {
                // Hold the player at their assigned spawn, but allow them to turn
                // their head and look around while waiting for the countdown.
                Location heldPosition = from.clone();
                heldPosition.setYaw(to.getYaw());
                heldPosition.setPitch(to.getPitch());
                event.setTo(heldPosition);
                player.setVelocity(new Vector(0.0, 0.0, 0.0));
                player.setFallDistance(0.0f);
            }
            return;
        }

        if (gameManager.isActive() && !arenaManager.isInside(to)) {
            event.setTo(from);
            warnBoundary(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        UUID playerId = player.getUniqueId();
        if (!gameManager.isParticipant(playerId) || gameManager.isEliminated(playerId)) {
            return;
        }

        if (gameManager.isCountdown() && !gameManager.isSetupTeleportAllowed(playerId)) {
            event.setCancelled(true);
            player.sendMessage("§cYou cannot teleport during the start countdown.");
            return;
        }
        if (gameManager.isActive() && !arenaManager.isInside(event.getTo())) {
            event.setCancelled(true);
            warnBoundary(player);
        }
    }

    private boolean hasPositionChanged(Location from, Location to) {
        return Double.compare(from.getX(), to.getX()) != 0
                || Double.compare(from.getY(), to.getY()) != 0
                || Double.compare(from.getZ(), to.getZ()) != 0;
    }

    private void warnBoundary(Player player) {
        long now = System.currentTimeMillis();
        long last = lastBoundaryWarning.getOrDefault(player.getUniqueId(), 0L);
        if (now - last >= 1200L) {
            lastBoundaryWarning.put(player.getUniqueId(), now);
            player.sendMessage("§cYou cannot leave the Hunger Games arena.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (gameManager.isParticipant(player.getUniqueId())
                && (gameManager.isCountdown() || gameManager.getState() == GameManager.State.FINISHING)) {
            event.setCancelled(true);
        }
        // Active-match damage is deliberately not cancelled: friendly fire is enabled.
    }


    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isFrozen(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && isFrozen(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player && isFrozen(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && isFrozen(player)) {
            event.setCancelled(true);
        }
    }

    private boolean isFrozen(Player player) {
        return gameManager.isCountdown() && gameManager.isParticipant(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        if (event.getEntity() instanceof Player player && gameManager.isCountdown()
                && gameManager.isParticipant(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (!gameManager.isParticipant(player.getUniqueId())) {
            return;
        }
        // Keep normal Bukkit drops enabled; the eliminated player's inventory is dropped at the death location.
        event.setKeepInventory(false);
        event.setKeepLevel(false);
        event.setDeathMessage(null);
        gameManager.handleDeath(player);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (!gameManager.isRunning() || !gameManager.isEliminated(player.getUniqueId())) {
            return;
        }
        Location spectatorLocation = gameManager.getSpectatorLocation(player.getUniqueId());
        if (spectatorLocation != null) {
            event.setRespawnLocation(spectatorLocation);
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (player.isOnline() && gameManager.isRunning() && gameManager.isEliminated(player.getUniqueId())) {
                player.setGameMode(GameMode.SPECTATOR);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        lastBoundaryWarning.remove(event.getPlayer().getUniqueId());
        gameManager.handleQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> gameManager.handleJoin(event.getPlayer()));
    }
}
