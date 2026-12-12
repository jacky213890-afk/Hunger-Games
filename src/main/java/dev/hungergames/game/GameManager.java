package dev.hungergames.game;

import dev.hungergames.HungerGamesPlugin;
import dev.hungergames.arena.ArenaManager;
import dev.hungergames.loot.ChestLootManager;
import dev.hungergames.team.TeamManager;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Controls the match lifecycle, batched teleports, countdown, and eliminations. */
public final class GameManager {
    public enum State {
        IDLE, COUNTDOWN, ACTIVE, FINISHING
    }

    private final HungerGamesPlugin plugin;
    private final ArenaManager arenaManager;
    private final TeamManager teamManager;
    private final ChestLootManager chestLootManager;

    private State state = State.IDLE;
    private final LinkedHashSet<UUID> participants = new LinkedHashSet<>();
    private final Set<UUID> eliminated = new HashSet<>();
    private final Map<UUID, GameMode> originalGameModes = new HashMap<>();
    private final Map<UUID, GameMode> lateJoinOriginalGameModes = new HashMap<>();
    private final Map<UUID, LinkedHashSet<UUID>> matchTeams = new LinkedHashMap<>();
    private final Map<UUID, Location> assignedSpawns = new HashMap<>();
    private final Map<UUID, Location> deathLocations = new HashMap<>();
    private final Set<UUID> permittedSetupTeleports = new HashSet<>();

    private final List<TeleportEntry> teleportQueue = new ArrayList<>();
    private int teleportQueueIndex;
    private BukkitTask teleportTask;
    private BukkitTask countdownTask;
    private BukkitTask finishTask;

    public GameManager(HungerGamesPlugin plugin, ArenaManager arenaManager,
                       TeamManager teamManager, ChestLootManager chestLootManager) {
        this.plugin = plugin;
        this.arenaManager = arenaManager;
        this.teamManager = teamManager;
        this.chestLootManager = chestLootManager;
    }

    public State getState() {
        return state;
    }

    public boolean isRunning() {
        return state != State.IDLE;
    }

    public boolean isCountdown() {
        return state == State.COUNTDOWN;
    }

    public boolean isActive() {
        return state == State.ACTIVE || state == State.FINISHING;
    }

    public boolean isParticipant(UUID playerId) {
        return participants.contains(playerId);
    }

    public boolean isEliminated(UUID playerId) {
        return eliminated.contains(playerId);
    }

    public boolean isSetupTeleportAllowed(UUID playerId) {
        return permittedSetupTeleports.contains(playerId);
    }

    public int getRemainingPlayers() {
        int count = 0;
        for (UUID uuid : participants) {
            if (isAlive(uuid)) {
                count++;
            }
        }
        return count;
    }

    public int getRemainingTeams() {
        int count = 0;
        for (Set<UUID> teamMembers : matchTeams.values()) {
            if (teamMembers.stream().anyMatch(this::isAlive)) {
                count++;
            }
        }
        return count;
    }

    public boolean startMatch(CommandSender sender) {
        if (state != State.IDLE) {
            sender.sendMessage("§cA Hunger Games match is already running.");
            return false;
        }
        if (!arenaManager.isReady()) {
            sender.sendMessage("§cSet both arena corners first with /hg wand.");
            return false;
        }

        List<Player> players = Bukkit.getOnlinePlayers().stream()
                .filter(player -> player.getGameMode() != GameMode.SPECTATOR)
                .sorted(Comparator.comparing(Player::getName, String.CASE_INSENSITIVE_ORDER))
                .map(player -> (Player) player)
                .toList();
        if (players.size() < 2) {
            sender.sendMessage("§cAt least two non-spectator players are required to start.");
            return false;
        }

        List<Location> validSpawns = arenaManager.getValidSpawns();
        if (validSpawns.size() < players.size()) {
            sender.sendMessage("§cNot enough valid spawn points. Need " + players.size()
                    + " inside the arena, but only " + validSpawns.size() + " are valid.");
            return false;
        }

        Map<UUID, List<Player>> groupedPlayers = buildMatchGroups(players);
        int maximumTeamSize = teamManager.getMaxTeamSize();
        if (groupedPlayers.values().stream().anyMatch(group -> group.size() > maximumTeamSize)) {
            sender.sendMessage("§cAt least one online team is larger than the configured team size of "
                    + maximumTeamSize + ". An admin must correct the team size before starting.");
            return false;
        }
        if (groupedPlayers.size() < 2) {
            sender.sendMessage("§cA match needs at least two different teams. Split up or invite more players.");
            return false;
        }

        clearMatchData();
        state = State.COUNTDOWN;
        participants.addAll(players.stream().map(Player::getUniqueId).toList());
        for (Map.Entry<UUID, List<Player>> entry : groupedPlayers.entrySet()) {
            LinkedHashSet<UUID> memberIds = new LinkedHashSet<>();
            for (Player player : entry.getValue()) {
                UUID playerId = player.getUniqueId();
                memberIds.add(playerId);
                originalGameModes.put(playerId, player.getGameMode());
            }
            matchTeams.put(entry.getKey(), memberIds);
        }

        assignSpawns(groupedPlayers, validSpawns);
        if (teleportQueue.size() != players.size()) {
            clearMatchData();
            state = State.IDLE;
            sender.sendMessage("§cCould not assign a unique spawn to every player. Check your spawn setup.");
            return false;
        }

        int refilledChests = chestLootManager.refillArenaChests();
        if (refilledChests > 0) {
            plugin.getLogger().info("Refilled " + refilledChests + " arena chest(s) before match start.");
        }

        Bukkit.broadcastMessage("§6[HungerGames] §ePreparing a match for " + players.size()
                + " players across " + groupedPlayers.size() + " teams.");
        sender.sendMessage("§aPlayers are being teleported in small batches. The countdown starts when everyone is in position.");
        int batchSize = Math.max(1, Math.min(25, plugin.getConfig().getInt("settings.teleport-batch-size", 10)));
        teleportQueueIndex = 0;
        teleportTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> processTeleportBatch(batchSize), 1L, 1L);
        return true;
    }

    private Map<UUID, List<Player>> buildMatchGroups(Collection<Player> players) {
        Map<UUID, List<Player>> groups = new LinkedHashMap<>();
        for (Player player : players) {
            TeamManager.Party party = teamManager.getParty(player.getUniqueId());
            UUID groupId = party == null ? player.getUniqueId() : party.getLeader();
            groups.computeIfAbsent(groupId, ignored -> new ArrayList<>()).add(player);
        }
        return groups;
    }

    private void assignSpawns(Map<UUID, List<Player>> groups, List<Location> availableSpawns) {
        List<Location> remaining = new ArrayList<>(availableSpawns);
        for (List<Player> group : groups.values()) {
            int required = group.size();
            List<Location> selected = chooseNearestCluster(remaining, required);
            if (selected.size() != required) {
                return;
            }
            for (int i = 0; i < group.size(); i++) {
                Player player = group.get(i);
                Location spawn = selected.get(i).clone();
                assignedSpawns.put(player.getUniqueId(), spawn);
                teleportQueue.add(new TeleportEntry(player.getUniqueId(), spawn));
            }
            remaining.removeAll(selected);
        }
    }

    /** Selects a compact group of unused spawns, so party members start close together. */
    private List<Location> chooseNearestCluster(List<Location> available, int amount) {
        if (amount <= 0 || available.size() < amount) {
            return List.of();
        }
        if (amount == 1) {
            return List.of(available.get(0));
        }

        List<Location> best = null;
        double bestScore = Double.MAX_VALUE;
        for (Location anchor : available) {
            List<Location> nearest = new ArrayList<>(available);
            nearest.sort(Comparator.comparingDouble(anchor::distanceSquared));
            List<Location> candidate = new ArrayList<>(nearest.subList(0, amount));
            double score = candidate.stream().mapToDouble(anchor::distanceSquared).sum();
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best == null ? List.of() : best;
    }

    private void processTeleportBatch(int batchSize) {
        if (state != State.COUNTDOWN) {
            cancelTask(teleportTask);
            teleportTask = null;
            return;
        }
        int processed = 0;
        while (processed < batchSize && teleportQueueIndex < teleportQueue.size()) {
            TeleportEntry entry = teleportQueue.get(teleportQueueIndex++);
            Player player = Bukkit.getPlayer(entry.playerId());
            if (player == null || !player.isOnline()) {
                stopMatch("§cA player disconnected during setup. The match was cancelled.");
                return;
            }

            player.setGameMode(GameMode.SURVIVAL);
            player.setHealth(player.getMaxHealth());
            player.setFoodLevel(20);
            player.setSaturation(20.0f);
            player.setFireTicks(0);
            player.setFallDistance(0.0f);

            permittedSetupTeleports.add(player.getUniqueId());
            boolean success;
            try {
                success = player.teleport(entry.location());
            } finally {
                permittedSetupTeleports.remove(player.getUniqueId());
            }
            if (!success) {
                stopMatch("§cA player could not be teleported. The match was cancelled.");
                return;
            }
            processed++;
        }

        if (teleportQueueIndex >= teleportQueue.size()) {
            cancelTask(teleportTask);
            teleportTask = null;
            beginCountdown();
        }
    }

    private void beginCountdown() {
        if (state != State.COUNTDOWN || getRemainingPlayers() < 2 || getRemainingTeams() < 2) {
            stopMatch("§cNot enough players or teams remain. The match was cancelled.");
            return;
        }

        // Give players a full minute to prepare, but only display the large on-screen
        // countdown during the final ten seconds (or the configured threshold).
        int seconds = Math.max(1, Math.min(600,
                plugin.getConfig().getInt("settings.countdown-seconds", 60)));
        int titleFromSeconds = Math.max(1, Math.min(seconds,
                plugin.getConfig().getInt("settings.countdown-title-from-seconds", 10)));

        Bukkit.broadcastMessage("§6[HungerGames] §eAll players are in position. The match begins in "
                + seconds + " seconds. The on-screen countdown starts at "
                + titleFromSeconds + " seconds.");

        countdownTask = Bukkit.getScheduler().runTaskTimer(plugin, new Runnable() {
            private int remaining = seconds;

            @Override
            public void run() {
                if (state != State.COUNTDOWN) {
                    cancelTask(countdownTask);
                    countdownTask = null;
                    return;
                }
                if (remaining > 0) {
                    if (remaining <= titleFromSeconds) {
                        showCountdown(remaining, titleFromSeconds);
                    }
                    remaining--;
                    return;
                }
                cancelTask(countdownTask);
                countdownTask = null;
                state = State.ACTIVE;
                Bukkit.broadcastMessage("§6[HungerGames] §aThe games have begun! Good luck!");
                forEachLivingParticipant(player -> {
                    player.sendTitle("GO!", "The Hunger Games have begun", 2, 40, 6);
                    player.playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.8f, 1.2f);
                });
            }
        }, 0L, 20L);
    }

    private void showCountdown(int seconds, int titleFromSeconds) {
        forEachLivingParticipant(player -> {
            player.sendTitle(Integer.toString(seconds), "Get ready!", 0, 18, 2);
            float pitch = 0.9f + ((titleFromSeconds - seconds) * 0.035f);
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, pitch);
        });
    }

    public void handleDeath(Player player) {
        if (!participants.contains(player.getUniqueId())) {
            return;
        }
        if (state == State.COUNTDOWN) {
            stopMatch("§cA participant was eliminated before the game began. The match was cancelled.");
            return;
        }
        if (state != State.ACTIVE || !eliminated.add(player.getUniqueId())) {
            return;
        }
        deathLocations.put(player.getUniqueId(), player.getLocation().clone());
        broadcastElimination(player.getName(), "was eliminated");
        checkWinCondition();
    }

    public void handleQuit(Player player) {
        UUID playerId = player.getUniqueId();
        GameMode lateJoinMode = lateJoinOriginalGameModes.remove(playerId);
        if (lateJoinMode != null) {
            player.setGameMode(lateJoinMode);
        }
        if (!participants.contains(playerId)) {
            return;
        }
        if (state == State.COUNTDOWN) {
            stopMatch("§cA participant disconnected during setup. The match was cancelled.");
            return;
        }
        if (state == State.ACTIVE && eliminated.add(playerId)) {
            broadcastElimination(player.getName(), "left the match and was eliminated");
            checkWinCondition();
        }
        // Restore before the player data is saved on logout, including players who had already died.
        GameMode original = originalGameModes.get(playerId);
        if (original != null) {
            player.setGameMode(original);
        }
    }

    private void broadcastElimination(String playerName, String reason) {
        Bukkit.broadcastMessage("§6[HungerGames] §e" + playerName + " " + reason + ". §7Remaining: "
                + getRemainingPlayers() + " players in " + getRemainingTeams() + " teams.");
    }

    private void checkWinCondition() {
        if (state != State.ACTIVE || getRemainingTeams() > 1) {
            return;
        }
        List<Player> winners = new ArrayList<>();
        if (getRemainingTeams() == 1) {
            for (UUID uuid : participants) {
                if (isAlive(uuid)) {
                    Player player = Bukkit.getPlayer(uuid);
                    if (player != null) {
                        winners.add(player);
                    }
                }
            }
        }
        declareWinner(winners);
    }

    private void declareWinner(List<Player> winners) {
        if (state != State.ACTIVE) {
            return;
        }
        state = State.FINISHING;
        if (winners.isEmpty()) {
            Bukkit.broadcastMessage("§6[HungerGames] §cNo team survived. The match is over!");
        } else if (winners.size() == 1) {
            Bukkit.broadcastMessage("§6[HungerGames] §6" + winners.get(0).getName() + " §ahas won the Hunger Games!");
        } else {
            String names = String.join(", ", winners.stream().map(Player::getName).toList());
            Bukkit.broadcastMessage("§6[HungerGames] §aTeam victory! Winners: §e" + names);
        }
        for (Player player : winners) {
            player.sendTitle("VICTORY!", "You survived the Hunger Games", 4, 80, 10);
            player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1.0f, 1.0f);
        }

        int delaySeconds = Math.max(0, Math.min(30, plugin.getConfig().getInt("settings.winner-display-seconds", 5)));
        finishTask = Bukkit.getScheduler().runTaskLater(plugin, this::finishMatch, delaySeconds * 20L);
    }

    public boolean stopMatch(String message) {
        if (state == State.IDLE) {
            return false;
        }
        Bukkit.broadcastMessage("§6[HungerGames] " + message);
        finishMatch();
        return true;
    }

    private void finishMatch() {
        cancelTask(teleportTask);
        cancelTask(countdownTask);
        cancelTask(finishTask);
        teleportTask = null;
        countdownTask = null;
        finishTask = null;
        restoreOriginalGameModes();
        clearMatchData();
        state = State.IDLE;
        Bukkit.broadcastMessage("§6[HungerGames] §7Match state has been reset. An admin can start another game with /start.");
    }

    private void restoreOriginalGameModes() {
        for (Map.Entry<UUID, GameMode> entry : originalGameModes.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && player.isOnline()) {
                player.setGameMode(entry.getValue());
            }
        }
        for (Map.Entry<UUID, GameMode> entry : lateJoinOriginalGameModes.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null && player.isOnline()) {
                player.setGameMode(entry.getValue());
            }
        }
    }

    private void clearMatchData() {
        participants.clear();
        eliminated.clear();
        originalGameModes.clear();
        lateJoinOriginalGameModes.clear();
        matchTeams.clear();
        assignedSpawns.clear();
        deathLocations.clear();
        permittedSetupTeleports.clear();
        teleportQueue.clear();
        teleportQueueIndex = 0;
    }

    private void cancelTask(BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }

    private boolean isAlive(UUID playerId) {
        return participants.contains(playerId) && !eliminated.contains(playerId) && Bukkit.getPlayer(playerId) != null;
    }

    private void forEachLivingParticipant(java.util.function.Consumer<Player> action) {
        for (UUID uuid : participants) {
            if (isAlive(uuid)) {
                Player player = Bukkit.getPlayer(uuid);
                if (player != null) {
                    action.accept(player);
                }
            }
        }
    }

    public Location getSpectatorLocation(UUID playerId) {
        Location deathLocation = deathLocations.get(playerId);
        if (deathLocation != null && arenaManager.isInside(deathLocation)) {
            return deathLocation.clone();
        }
        Location assigned = assignedSpawns.get(playerId);
        if (assigned != null) {
            return assigned.clone();
        }
        return null;
    }

    public void handleJoin(Player player) {
        if (!isRunning()) {
            return;
        }
        UUID playerId = player.getUniqueId();
        if (participants.contains(playerId)) {
            // A disconnected participant is not allowed to re-enter the active match.
            player.setGameMode(GameMode.SPECTATOR);
        } else {
            lateJoinOriginalGameModes.putIfAbsent(playerId, player.getGameMode());
            player.setGameMode(GameMode.SPECTATOR);
        }
        player.sendMessage("§eA Hunger Games match is in progress. You have joined as a spectator.");
    }

    public void shutdown() {
        if (state != State.IDLE) {
            finishMatch();
        }
    }

    private record TeleportEntry(UUID playerId, Location location) { }
}
