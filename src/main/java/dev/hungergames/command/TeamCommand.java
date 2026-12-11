package dev.hungergames.command;

import dev.hungergames.game.GameManager;
import dev.hungergames.team.TeamManager;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Implements the player-facing /team commands. */
public final class TeamCommand implements CommandExecutor, TabCompleter {
    private final TeamManager teamManager;
    private final GameManager gameManager;

    public TeamCommand(TeamManager teamManager, GameManager gameManager) {
        this.teamManager = teamManager;
        this.gameManager = gameManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("§cOnly players can use /team.");
            return true;
        }
        if (args.length == 0) {
            sendHelp(player);
            return true;
        }
        teamManager.removeExpiredInvitations();
        String subcommand = args[0].toLowerCase(Locale.ROOT);

        if (subcommand.equals("list")) {
            player.sendMessage("§6" + teamManager.formatParty(player.getUniqueId()));
            return true;
        }
        if (gameManager.isRunning()) {
            player.sendMessage("§cTeams cannot be changed while a match is running.");
            return true;
        }

        switch (subcommand) {
            case "create" -> createTeam(player);
            case "invite" -> invitePlayer(player, args);
            case "accept" -> acceptInvite(player, args);
            case "leave" -> leaveTeam(player);
            default -> sendHelp(player);
        }
        return true;
    }

    private void createTeam(Player player) {
        if (teamManager.getMaxTeamSize() < 2) {
            player.sendMessage("§cThe server is configured for solo games. An admin must use /hg teamsize 2 or higher.");
            return;
        }
        if (teamManager.createParty(player.getUniqueId())) {
            player.sendMessage("§aTeam created. You are the leader. Use /team invite <player> to invite others.");
        } else {
            player.sendMessage("§cYou are already in a team.");
        }
    }

    private void invitePlayer(Player player, String[] args) {
        if (args.length != 2) {
            player.sendMessage("§cUsage: /team invite <player>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            player.sendMessage("§cThat player is not online.");
            return;
        }
        TeamManager.InviteResult result = teamManager.invite(player.getUniqueId(), target.getUniqueId());
        switch (result) {
            case SENT -> {
                player.sendMessage("§aInvitation sent to " + target.getName() + ".");
                target.sendMessage("§e" + player.getName() + " invited you to their team. Use /team accept "
                        + player.getName() + " to join.");
            }
            case NOT_LEADER -> player.sendMessage("§cOnly your team's leader can invite players.");
            case SELF -> player.sendMessage("§cYou cannot invite yourself.");
            case ALREADY_IN_TEAM -> player.sendMessage("§cThat player is already in a team.");
            case TEAM_FULL -> player.sendMessage("§cYour team is already at the configured maximum size.");
        }
    }

    private void acceptInvite(Player player, String[] args) {
        if (args.length != 2) {
            player.sendMessage("§cUsage: /team accept <leader>");
            return;
        }
        Player inviter = Bukkit.getPlayerExact(args[1]);
        if (inviter == null) {
            player.sendMessage("§cThat team leader is not online.");
            return;
        }
        TeamManager.AcceptResult result = teamManager.accept(player.getUniqueId(), inviter.getUniqueId());
        switch (result) {
            case ACCEPTED -> {
                player.sendMessage("§aYou joined " + inviter.getName() + "'s team.");
                inviter.sendMessage("§a" + player.getName() + " joined your team.");
            }
            case NO_INVITE -> player.sendMessage("§cYou do not have a pending invitation from that player.");
            case EXPIRED -> player.sendMessage("§cThat invitation has expired.");
            case INVALID_LEADER -> player.sendMessage("§cThat player is no longer a team leader.");
            case ALREADY_IN_TEAM -> player.sendMessage("§cYou are already in a team.");
            case TEAM_FULL -> player.sendMessage("§cThat team is already full.");
        }
    }

    private void leaveTeam(Player player) {
        TeamManager.Party party = teamManager.getParty(player.getUniqueId());
        if (party == null) {
            player.sendMessage("§eYou are not in a team.");
            return;
        }
        List<Player> notify = party.getMembers().stream()
                .filter(uuid -> !uuid.equals(player.getUniqueId()))
                .map(Bukkit::getPlayer)
                .filter(other -> other != null && other.isOnline())
                .toList();
        boolean wasLeader = party.getLeader().equals(player.getUniqueId());
        teamManager.leave(player.getUniqueId());
        player.sendMessage("§aYou left your team.");
        for (Player other : notify) {
            other.sendMessage("§e" + player.getName() + " left the team."
                    + (wasLeader ? " A new leader has been selected." : ""));
        }
    }

    private void sendHelp(Player player) {
        player.sendMessage("§6§lTeam commands");
        player.sendMessage("§e/team create §7- create a team");
        player.sendMessage("§e/team invite <player> §7- invite an online player (leader only)");
        player.sendMessage("§e/team accept <leader> §7- accept a team invitation");
        player.sendMessage("§e/team leave §7- leave your current team");
        player.sendMessage("§e/team list §7- show your current team");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("create", "invite", "accept", "leave", "list").stream()
                    .filter(value -> value.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("invite") || args[0].equalsIgnoreCase("accept"))) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream().map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix)).toList();
        }
        return new ArrayList<>();
    }
}
