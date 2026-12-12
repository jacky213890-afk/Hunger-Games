package dev.hungergames;

import dev.hungergames.arena.ArenaManager;
import dev.hungergames.command.HungerGamesCommand;
import dev.hungergames.command.TeamCommand;
import dev.hungergames.game.GameManager;
import dev.hungergames.listener.PlayerListener;
import dev.hungergames.listener.WandListener;
import dev.hungergames.loot.ChestLootManager;
import dev.hungergames.team.TeamManager;
import org.bukkit.NamespacedKey;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;

public final class HungerGamesPlugin extends JavaPlugin {
    private NamespacedKey arenaWandKey;
    private NamespacedKey spawnWandKey;
    private ArenaManager arenaManager;
    private TeamManager teamManager;
    private ChestLootManager chestLootManager;
    private GameManager gameManager;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        migrateConfig();
        arenaWandKey = new NamespacedKey(this, "arena_wand");
        spawnWandKey = new NamespacedKey(this, "spawn_wand");

        arenaManager = new ArenaManager(this);
        teamManager = new TeamManager(this);
        chestLootManager = new ChestLootManager(this, arenaManager);
        gameManager = new GameManager(this, arenaManager, teamManager, chestLootManager);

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

    /** Applies non-destructive defaults for installations upgrading from earlier versions. */
    private void migrateConfig() {
        int configVersion = getConfig().getInt("config-version", 1);
        if (configVersion < 2) {
            // Version 1 shipped with a 10-second default. Upgrade that default to
            // 60 seconds, but leave any custom value chosen by the server owner alone.
            if (getConfig().getInt("settings.countdown-seconds", 10) == 10) {
                getConfig().set("settings.countdown-seconds", 60);
            }
            if (!getConfig().contains("settings.countdown-title-from-seconds")) {
                getConfig().set("settings.countdown-title-from-seconds", 10);
            }
            getConfig().set("config-version", 2);
            saveConfig();
        }
        if (configVersion < 3) {
            if (!getConfig().contains("loot")) {
                getConfig().set("loot.enabled", true);
                getConfig().set("loot.min-items-per-chest", 3);
                getConfig().set("loot.max-items-per-chest", 7);
                getConfig().set("loot.items", getConfig().getDefaults() != null
                        ? getConfig().getDefaults().getMapList("loot.items")
                        : List.of());
            }
            getConfig().set("config-version", 3);
            saveConfig();
        }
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
