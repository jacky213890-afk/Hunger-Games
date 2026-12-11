package dev.hungergames.team;

import dev.hungergames.HungerGamesPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** In-memory player parties and expiring invitations. */
public final class TeamManager {
    private final HungerGamesPlugin plugin;
    private final Map<UUID, Party> partiesByMember = new HashMap<>();
    private final Map<UUID, Invitation> invitationsByInvitee = new HashMap<>();

    public TeamManager(HungerGamesPlugin plugin) {
        this.plugin = plugin;
    }

    public int getMaxTeamSize() {
        return Math.max(1, Math.min(100, plugin.getConfig().getInt("team-size", 1)));
    }

    public Party getParty(UUID memberId) {
        return partiesByMember.get(memberId);
    }

    public boolean createParty(UUID leaderId) {
        if (getMaxTeamSize() < 2 || partiesByMember.containsKey(leaderId)) {
            return false;
        }
        Party party = new Party(leaderId);
        partiesByMember.put(leaderId, party);
        return true;
    }

    public InviteResult invite(UUID inviterId, UUID inviteeId) {
        Party party = partiesByMember.get(inviterId);
        if (party == null || !party.leader.equals(inviterId)) {
            return InviteResult.NOT_LEADER;
        }
        if (inviterId.equals(inviteeId)) {
            return InviteResult.SELF;
        }
        if (partiesByMember.containsKey(inviteeId)) {
            return InviteResult.ALREADY_IN_TEAM;
        }
        if (party.members.size() >= getMaxTeamSize()) {
            return InviteResult.TEAM_FULL;
        }
        long expiryMillis = System.currentTimeMillis()
                + plugin.getConfig().getLong("settings.invitation-expiry-seconds", 120L) * 1000L;
        invitationsByInvitee.put(inviteeId, new Invitation(inviterId, expiryMillis));
        return InviteResult.SENT;
    }

    public AcceptResult accept(UUID inviteeId, UUID inviterId) {
        Invitation invitation = invitationsByInvitee.get(inviteeId);
        if (invitation == null || !invitation.inviter.equals(inviterId)) {
            return AcceptResult.NO_INVITE;
        }
        if (System.currentTimeMillis() > invitation.expiresAtMillis) {
            invitationsByInvitee.remove(inviteeId);
            return AcceptResult.EXPIRED;
        }
        Party party = partiesByMember.get(inviterId);
        if (party == null || !party.leader.equals(inviterId)) {
            invitationsByInvitee.remove(inviteeId);
            return AcceptResult.INVALID_LEADER;
        }
        if (partiesByMember.containsKey(inviteeId)) {
            invitationsByInvitee.remove(inviteeId);
            return AcceptResult.ALREADY_IN_TEAM;
        }
        if (party.members.size() >= getMaxTeamSize()) {
            invitationsByInvitee.remove(inviteeId);
            return AcceptResult.TEAM_FULL;
        }
        party.members.add(inviteeId);
        partiesByMember.put(inviteeId, party);
        invitationsByInvitee.remove(inviteeId);
        return AcceptResult.ACCEPTED;
    }

    public boolean leave(UUID memberId) {
        Party party = partiesByMember.get(memberId);
        if (party == null) {
            invitationsByInvitee.remove(memberId);
            return false;
        }
        party.members.remove(memberId);
        partiesByMember.remove(memberId);
        if (party.members.isEmpty()) {
            return true;
        }
        if (party.leader.equals(memberId)) {
            party.leader = party.members.iterator().next();
        }
        return true;
    }

    public int getLargestPartySize() {
        int largest = 1;
        Set<Party> seen = new LinkedHashSet<>(partiesByMember.values());
        for (Party party : seen) {
            largest = Math.max(largest, party.members.size());
        }
        return largest;
    }

    public void removeExpiredInvitations() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Invitation>> iterator = invitationsByInvitee.entrySet().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().getValue().expiresAtMillis < now) {
                iterator.remove();
            }
        }
    }

    public String formatParty(UUID memberId) {
        Party party = getParty(memberId);
        if (party == null) {
            return "You are not in a team. Use /team create to start one.";
        }
        List<String> names = new ArrayList<>();
        for (UUID uuid : party.members) {
            String name = playerName(uuid);
            if (uuid.equals(party.leader)) {
                name += " (leader)";
            }
            names.add(name);
        }
        return "Team (" + party.members.size() + "/" + getMaxTeamSize() + "): " + String.join(", ", names);
    }

    private String playerName(UUID uuid) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            return online.getName();
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(uuid);
        return offline.getName() == null ? uuid.toString().substring(0, 8) : offline.getName();
    }

    public static final class Party {
        private UUID leader;
        private final LinkedHashSet<UUID> members = new LinkedHashSet<>();

        private Party(UUID leader) {
            this.leader = leader;
            this.members.add(leader);
        }

        public UUID getLeader() {
            return leader;
        }

        public Set<UUID> getMembers() {
            return Collections.unmodifiableSet(members);
        }

        public boolean contains(UUID uuid) {
            return members.contains(uuid);
        }
    }

    private record Invitation(UUID inviter, long expiresAtMillis) { }

    public enum InviteResult {
        SENT, NOT_LEADER, SELF, ALREADY_IN_TEAM, TEAM_FULL
    }

    public enum AcceptResult {
        ACCEPTED, NO_INVITE, EXPIRED, INVALID_LEADER, ALREADY_IN_TEAM, TEAM_FULL
    }
}
