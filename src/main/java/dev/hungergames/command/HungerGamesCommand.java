package dev.hungergames.command;

import dev.hungergames.HungerGamesPlugin;
import dev.hungergames.arena.ArenaManager;
import dev.hungergames.game.GameManager;
import dev.hungergames.team.TeamManager;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Implements /hg and /start. */
public final class HungerGamesCommand implements CommandExecutor, TabCompleter {
    private final HungerGamesPlugin plugin;
    private final ArenaManager arenaManager;
    private final TeamManager teamManager;
    private final GameManager gameManager;

    public HungerGamesCommand(HungerGamesPlugin plugin, ArenaManager arenaManager,
                              TeamManager teamManager, GameManager gameManager) {
        this.plugin = plugin;
        this.arenaManager = arenaManager;
        this.teamManager = teamManager;
        this.gameManager = gameManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("start")) {
            if (!requireOperator(sender)) {
                return true;
            }
            gameManager.startMatch(sender);
            return true;
        }

        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }
        String subcommand = args[0].toLowerCase(Locale.ROOT);
        if (!subcommand.equals("info") && !requireOperator(sender)) {
            return true;
        }

        switch (subcommand) {
            case "wand" -> giveTool(sender, Material.GOLDEN_AXE, "Arena Selection Wand",
                    "Left-click: Pos1", "Right-click: Pos2", plugin.getArenaWandKey());
            case "spawnwand" -> giveTool(sender, Material.BLAZE_ROD, "Spawn Point Wand",
                    "Right-click: add spawn", "Left-click: remove spawn", plugin.getSpawnWandKey());
            case "clearspawns" -> {
                if (gameManager.isRunning()) {
                    sender.sendMessage("§cSpawn setup is locked while a match is running.");
                } else {
                    arenaManager.clearSpawns();
                    sender.sendMessage("§aAll spawn points have been cleared.");
                }
            }
            case "teamsize" -> {
                if (gameManager.isRunning()) {
                    sender.sendMessage("§cTeam size cannot be changed while a match is running.");
                } else {
                    setTeamSize(sender, args);
                }
            }
            case "stop" -> {
                if (!gameManager.stopMatch("§cThe match was stopped by an administrator. The server will remain online.")) {
                    sender.sendMessage("§eThere is no active match to stop.");
                } else {
                    sender.sendMessage("§aThe Hunger Games match has stopped. The Minecraft server is still running.");
                }
            }
            case "info" -> sendInfo(sender);
            default -> sendHelp(sender);
        }
        return true;
    }

    private boolean requireOperator(CommandSender sender) {
        if (!sender.isOp()) {
            sender.sendMessage("§cOnly server operators can use this command.");
            return false;
        }
        return true;
    }

    private void giveTool(CommandSender sender, Material material, String displayName,
                          String firstLore, String secondLore, org.bukkit.NamespacedKey key) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cThis tool can only be given to an in-game player.");
            return;
        }
        for (ItemStack item : player.getInventory().getContents()) {
            if (isTagged(item, key)) {
                player.sendMessage("§eYou already have this tool in your inventory.");
                return;
            }
        }
        ItemStack tool = new ItemStack(material);
        ItemMeta meta = tool.getItemMeta();
        meta.setDisplayName("§6" + displayName);
        meta.setLore(List.of(
                "§7" + firstLore,
                "§7" + secondLore,
                "§8HungerGames admin tool"));
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        tool.setItemMeta(meta);
        player.getInventory().addItem(tool).values().forEach(leftover ->
                player.getWorld().dropItemNaturally(player.getLocation(), leftover));
        player.sendMessage("§aYou received the " + displayName + ".");
    }

    private boolean isTagged(ItemStack item, org.bukkit.NamespacedKey key) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    private void setTeamSize(CommandSender sender, String[] args) {
        if (args.length != 2) {
            sender.sendMessage("§cUsage: /hg teamsize <1-100>");
            return;
        }
        int newSize;
        try {
            newSize = Integer.parseInt(args[1]);
        } catch (NumberFormatException exception) {
            sender.sendMessage("§cTeam size must be a whole number from 1 to 100.");
            return;
        }
        if (newSize < 1 || newSize > 100) {
            sender.sendMessage("§cTeam size must be between 1 and 100.");
            return;
        }
        if (newSize < teamManager.getLargestPartySize()) {
            sender.sendMessage("§cAt least one existing team is larger than that. Have players leave teams first.");
            return;
        }
        plugin.getConfig().set("team-size", newSize);
        plugin.saveConfig();
        sender.sendMessage("§aMaximum team size set to §f" + newSize + "§a.");
    }

    private void sendInfo(CommandSender sender) {
        sender.sendMessage("§6§lHungerGames status");
        sender.sendMessage("§7Match: §f" + gameManager.getState());
        sender.sendMessage("§7Arena: §f" + (arenaManager.isReady() ? arenaManager.getWorldName() : "not configured"));
        sender.sendMessage("§7Spawn points: §f" + arenaManager.getSpawnCount()
                + " §7(valid in arena: §f" + arenaManager.getValidSpawns().size() + "§7)");
        sender.sendMessage("§7Maximum team size: §f" + teamManager.getMaxTeamSize());
        if (gameManager.isActive()) {
            sender.sendMessage("§7Remaining: §f" + gameManager.getRemainingPlayers() + " players / "
                    + gameManager.getRemainingTeams() + " teams");
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage("§6§lHungerGames commands");
        sender.sendMessage("§e/hg wand §7- get the arena boundary wand");
        sender.sendMessage("§e/hg spawnwand §7- get the spawn point tool");
        sender.sendMessage("§e/hg clearspawns §7- remove all spawn points");
        sender.sendMessage("§e/hg teamsize <1-100> §7- set maximum party size");
        sender.sendMessage("§e/hg info §7- view arena and match status");
        sender.sendMessage("§e/start §7- teleport players and start the countdown");
        sender.sendMessage("§e/hg stop §7- force-end the current match");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (command.getName().equalsIgnoreCase("start")) {
            return List.of();
        }
        if (args.length == 1) {
            List<String> options = new ArrayList<>(List.of("wand", "spawnwand", "clearspawns", "teamsize", "stop", "info"));
            return options.stream().filter(value -> value.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("teamsize")) {
            return List.of("1", "2", "4", "8", "16", "100").stream()
                    .filter(value -> value.startsWith(args[1])).toList();
        }
        return List.of();
    }
}
