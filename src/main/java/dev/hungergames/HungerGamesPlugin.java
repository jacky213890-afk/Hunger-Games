package dev.hungergames;

import dev.hungergames.arena.ArenaManager;
import dev.hungergames.command.HungerGamesCommand;
import dev.hungergames.command.TeamCommand;
import dev.hungergames.game.GameManager;
import dev.hungergames.listener.PlayerListener;
import dev.hungergames.listener.WandListener;
import dev.hungergames.team.TeamManager;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.java.JavaPlugin;

public final class HungerGamesPlugin extends JavaPlugin {
    private NamespacedKey arenaWandKey;
    private NamespacedKey spawnWandKey;
    private ArenaManager arenaManager;
    private TeamManager teamManager;
    private GameManager gameManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        arenaWandKey = new NamespacedKey(this, "arena_wand");
        spawnWandKey = new NamespacedKey(this, "spawn_wand");

        arenaManager = new ArenaManager(this);
        teamManager = new TeamManager(this);
        gameManager = new GameManager(this, arenaManager, teamManager);

        getServer().getPluginManager().registerEvents(new WandListener(this, arenaManager, gameManager), this);
        getServer().getPluginManager().registerEvents(new PlayerListener(this, gameManager, arenaManager), this);

        HungerGamesCommand hungerGamesCommand = new HungerGamesCommand(this, arenaManager, teamManager, gameManager);
        if (getCommand("hg") != null) {
            getCommand("hg").setExecutor(hungerGamesCommand);
            getCommand("hg").setTabCompleter(hungerGamesCommand);
        }
        if (getCommand("start") != null) {
            getCommand("start").setExecutor(hungerGamesCommand);
        }
        if (getCommand("team") != null) {
            TeamCommand teamCommand = new TeamCommand(teamManager, gameManager);
            getCommand("team").setExecutor(teamCommand);
            getCommand("team").setTabCompleter(teamCommand);
        }

        getLogger().info("HungerGames enabled. Arena: " + arenaManager.getWorldName()
                + ", saved spawns: " + arenaManager.getSpawnCount()
                + ", team size: " + teamManager.getMaxTeamSize());
    }

    @Override
    public void onDisable() {
        if (gameManager != null) {
            gameManager.shutdown();
        }
    }

    public NamespacedKey getArenaWandKey() {
        return arenaWandKey;
    }

    public NamespacedKey getSpawnWandKey() {
        return spawnWandKey;
    }
}
