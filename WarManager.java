package de.siegekills;

import com.palmergames.bukkit.towny.TownyAPI;
import com.palmergames.bukkit.towny.event.CancellableTownyEvent;
import com.palmergames.bukkit.towny.event.PreDeleteNationEvent;
import com.palmergames.bukkit.towny.event.PreDeleteTownEvent;
import com.palmergames.bukkit.towny.event.damage.TownyPlayerDamagePlayerEvent;
import com.palmergames.bukkit.towny.event.nation.NationPreMergeEvent;
import com.palmergames.bukkit.towny.event.nation.NationPreTownKickEvent;
import com.palmergames.bukkit.towny.event.nation.NationPreTownLeaveEvent;
import com.palmergames.bukkit.towny.event.town.TownLeaveEvent;
import com.palmergames.bukkit.towny.exceptions.AlreadyRegisteredException;
import com.palmergames.bukkit.towny.object.Nation;
import com.palmergames.bukkit.towny.object.Town;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class WarManager implements Listener {

    private static class War {
        final UUID defender;
        final UUID attacker;
        final long endsAt;
        final boolean revolt;
        int defenderPoints;
        int attackerPoints;

        War(UUID defender, UUID attacker, long endsAt, boolean revolt) {
            this.defender = defender;
            this.attacker = attacker;
            this.endsAt = endsAt;
            this.revolt = revolt;
        }

        boolean involves(UUID nation) {
            return defender.equals(nation) || attacker.equals(nation);
        }
    }

    private final SiegeKills plugin;
    private final File file;
    private final List<War> wars = new ArrayList<>();

    public WarManager(SiegeKills plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "wars.yml");
        load();
    }

    /** @return error message or null on success */
    public String start(Nation defender, Nation attacker, boolean revolt) {
        if (defender.equals(attacker)) return "A nation cannot attack itself.";
        if (warOf(defender) != null) return defender.getName() + " is already in a war.";
        if (warOf(attacker) != null) return attacker.getName() + " is already in a war.";

        long durationHours = plugin.getConfig().getLong("war.duration-hours", 24);
        wars.add(new War(defender.getUUID(), attacker.getUUID(),
                System.currentTimeMillis() + durationHours * 3_600_000L, revolt));
        save();
        if (revolt) {
            broadcast("§c" + attacker.getName() + " §7started a §erevolt war §7against §9" + defender.getName() + "§7!");
        } else {
            broadcast("§c" + attacker.getName() + " §7is attacking §9" + defender.getName() + "§7!");
        }
        broadcast("Attackers need §c" + goal("attacker") + "§7, defenders need §9"
                + goal("defender") + " §7points to win; otherwise points decide after " + durationHours + " hours.");
        return null;
    }

    public boolean stop(Nation nation) {
        War war = warOf(nation);
        if (war == null) return false;
        wars.remove(war);
        save();
        broadcast("The war involving §f" + nation.getName() + " §7was stopped by an admin.");
        return true;
    }

    public void tick() {
        for (War war : new ArrayList<>(wars)) {
            Nation defender = nation(war.defender);
            Nation attacker = nation(war.attacker);
            if (defender == null || attacker == null) {
                wars.remove(war);
                save();
                broadcast("A war ended because one of the nations no longer exists.");
            } else if (System.currentTimeMillis() >= war.endsAt) {
                timeout(war, defender, attacker);
            }
        }
    }

    private void timeout(War war, Nation defender, Nation attacker) {
        broadcast("Time is up! §c" + attacker.getName() + " " + war.attackerPoints
                + " §7: §9" + war.defenderPoints + " " + defender.getName());
        if (war.attackerPoints == war.defenderPoints) {
            wars.remove(war);
            save();
            broadcast("The war ended in a draw. No towns changed sides.");
            return;
        }
        boolean attackerWins = war.attackerPoints > war.defenderPoints;
        boolean transfer = !war.revolt && (attackerWins || plugin.getConfig().getBoolean("war.defender-conquers"));
        finish(war, attackerWins ? attacker : defender, attackerWins ? defender : attacker, transfer);
    }

    private void finish(War war, Nation winner, Nation loser, boolean transferTowns) {
        // Remove first so the leave-lock does not block town transfers
        wars.remove(war);
        save();
        if (war.revolt) {
            broadcast("§a" + winner.getName() + " §7won the revolt war against §f" + loser.getName() + "§7!");
            broadcast("§e" + winner.getName() + " §7remains intact and is free to start future wars or revolts.");
            return;
        }
        broadcast("§a" + winner.getName() + " §7won the war against §f" + loser.getName() + "§7!");
        if (transferTowns) annexTowns(winner, loser);
    }

    private void annexTowns(Nation winner, Nation loser) {
        List<Town> towns = new ArrayList<>(loser.getTowns());
        int transferred = 0;

        for (Town town : towns) {
            // Keep the capital in the losing nation so Towny does not disband the nation
            if (town.isCapital()) continue;
            try {
                town.removeNation();
                town.setNation(winner);
                town.setConquered(false);
                town.setConqueredDays(0);
                town.save();
                transferred++;
            } catch (AlreadyRegisteredException e) {
                plugin.getLogger().warning("Town " + town.getName()
                        + " could not be transferred: " + e.getMessage());
            }
        }
        winner.save();
        loser.save();

        if (transferred > 0) {
            broadcast("§a" + transferred + " §7town(s) from §f" + loser.getName()
                    + " §7permanently joined §a" + winner.getName()
                    + "§7! §f" + loser.getName() + " §7was not disbanded.");
        } else {
            broadcast("§f" + loser.getName()
                    + " §7only has its capital left, so no town was moved and the nation was not disbanded.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;

        Nation killerNation = TownyAPI.getInstance().getNation(killer);
        Nation victimNation = TownyAPI.getInstance().getNation(victim);
        War war = commonWar(killerNation, victimNation);
        if (war == null) return;

        boolean isAttacker = war.attacker.equals(killerNation.getUUID());
        String side = isAttacker ? "attacker" : "defender";
        int points = plugin.getConfig().getInt("war." + side + "-points-per-kill");
        int total;
        if (isAttacker) {
            war.attackerPoints += points;
            total = war.attackerPoints;
        } else {
            war.defenderPoints += points;
            total = war.defenderPoints;
        }
        save();

        String message = SiegeKills.PREFIX + "§f" + killer.getName() + " §7killed §f"
                + victim.getName() + "§7: §a+" + points + " §7for " + killerNation.getName()
                + " (" + total + "/" + goal(side) + ")";
        TownyAPI.getInstance().getOnlinePlayers(killerNation).forEach(p -> p.sendMessage(message));
        TownyAPI.getInstance().getOnlinePlayers(victimNation).forEach(p -> p.sendMessage(message));

        if (total >= goal(side)) {
            boolean transfer = !war.revolt
                    && (isAttacker || plugin.getConfig().getBoolean("war.defender-conquers"));
            finish(war, killerNation, victimNation, transfer);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTownyPvp(TownyPlayerDamagePlayerEvent event) {
        if (!plugin.getConfig().getBoolean("war.force-pvp")) return;
        Nation a = TownyAPI.getInstance().getNation(event.getAttackingPlayer());
        Nation b = TownyAPI.getInstance().getNation(event.getVictimPlayer());
        if (commonWar(a, b) != null) event.setCancelled(false);
    }

    @EventHandler
    public void onNationLeave(NationPreTownLeaveEvent event) {
        lock(event, event.getNation());
    }

    @EventHandler
    public void onNationKick(NationPreTownKickEvent event) {
        lock(event, event.getNation());
    }

    @EventHandler
    public void onTownLeave(TownLeaveEvent event) {
        lock(event, event.getTown().getNationOrNull());
    }

    @EventHandler
    public void onNationDelete(PreDeleteNationEvent event) {
        lock(event, event.getNation());
    }

    @EventHandler
    public void onTownDelete(PreDeleteTownEvent event) {
        lock(event, event.getTown().getNationOrNull());
    }

    @EventHandler
    public void onMerge(NationPreMergeEvent event) {
        lock(event, event.getNation());
        lock(event, event.getRemainingNation());
    }

    private void lock(CancellableTownyEvent event, Nation nation) {
        if (nation == null || warOf(nation) == null) return;
        event.setCancelMessage("You cannot do that while your nation is at war!");
        event.setCancelled(true);
    }

    public void showStatus(CommandSender sender) {
        if (wars.isEmpty()) {
            sender.sendMessage(SiegeKills.PREFIX + "There are currently no active wars.");
            return;
        }
        for (War war : wars) {
            Nation attacker = nation(war.attacker);
            Nation defender = nation(war.defender);
            if (attacker == null || defender == null) continue;
            long minutes = Math.max(0, (war.endsAt - System.currentTimeMillis()) / 60_000L);
            String type = war.revolt ? "§e[Revolt] §7" : "";
            sender.sendMessage(SiegeKills.PREFIX + type + "§c" + attacker.getName() + " "
                    + war.attackerPoints + "/" + goal("attacker") + " §7vs §9" + defender.getName()
                    + " " + war.defenderPoints + "/" + goal("defender") + " §7| "
                    + minutes / 60 + "h " + minutes % 60 + "m left");
        }
    }

    private War warOf(Nation nation) {
        for (War war : wars) {
            if (war.involves(nation.getUUID())) return war;
        }
        return null;
    }

    private War commonWar(Nation a, Nation b) {
        if (a == null || b == null || a.equals(b)) return null;
        War war = warOf(a);
        return war != null && war.involves(b.getUUID()) ? war : null;
    }

    private Nation nation(UUID uuid) {
        return TownyAPI.getInstance().getNation(uuid);
    }

    private int goal(String side) {
        return plugin.getConfig().getInt("war." + side + "-points-to-win");
    }

    private void broadcast(String message) {
        Bukkit.broadcastMessage(SiegeKills.PREFIX + message);
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (int i = 0; i < wars.size(); i++) {
            War war = wars.get(i);
            String path = "wars." + i + ".";
            yaml.set(path + "defender", war.defender.toString());
            yaml.set(path + "attacker", war.attacker.toString());
            yaml.set(path + "ends-at", war.endsAt);
            yaml.set(path + "revolt", war.revolt);
            yaml.set(path + "defender-points", war.defenderPoints);
            yaml.set(path + "attacker-points", war.attackerPoints);
        }
        try {
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save wars.yml: " + e.getMessage());
        }
    }

    private void load() {
        ConfigurationSection root = YamlConfiguration.loadConfiguration(file)
                .getConfigurationSection("wars");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s == null) continue;
            War war = new War(UUID.fromString(s.getString("defender")),
                    UUID.fromString(s.getString("attacker")),
                    s.getLong("ends-at"),
                    s.getBoolean("revolt", false));
            war.defenderPoints = s.getInt("defender-points");
            war.attackerPoints = s.getInt("attacker-points");
            wars.add(war);
        }
    }
}
