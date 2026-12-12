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
    private final Map<UUID
