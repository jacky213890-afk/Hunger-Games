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
    private List<Location> chooseNearestCluster(List
