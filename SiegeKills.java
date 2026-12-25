package de.siegekills;

import com.palmergames.bukkit.towny.TownyAPI;
import com.palmergames.bukkit.towny.object.Nation;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

public class SiegeKills extends JavaPlugin {

    public static final String PREFIX = "§8[§cSiege§8] §7";
    public static final String ADMIN = "siegekills.admin";

    private WarManager wars;
    private ChestManager chests;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        wars = new WarManager(this);
        chests = new ChestManager(this);
        getServer().getPluginManager().registerEvents(wars, this);
        getServer().getPluginManager().registerEvents(chests, this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            wars.tick();
            chests.tick();
        }, 20L, 20L);
    }

    @Override
    public void onDisable() {
        if (wars != null) wars.save();
        if (chests != null) chests.save();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "siege" -> siege(sender, args);
            case "sw" -> {
                if (args.length == 1 && (args[0].equalsIgnoreCase("resources")
                        || args[0].equalsIgnoreCase("rescources"))) {
                    chests.showResources(sender);
                } else {
                    sender.sendMessage(PREFIX + "/sw resources");
                }
            }
            case "restockchest" -> restockChest(sender, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void siege(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);

        if (sub.equals("status")) {
            wars.showStatus(sender);
            return;
        }
        if (!sender.hasPermission(ADMIN)) {
            sender.sendMessage(PREFIX + "§cYou do not have permission for this.");
            return;
        }
        if ((sub.equals("start") || sub.equals("revolt")) && args.length == 3) {
            boolean revolt = sub.equals("revolt");
            Nation defender = TownyAPI.getInstance().getNation(args[1]);
            Nation attacker = TownyAPI.getInstance().getNation(args[2]);
            if (defender == null || attacker == null) {
                sender.sendMessage(PREFIX + "§cNation not found: "
                        + (defender == null ? args[1] : args[2]));
                return;
            }
            String error = wars.start(defender, attacker, revolt);
            sender.sendMessage(PREFIX + (error == null
                    ? (revolt ? "§aRevolt war started." : "§aWar started.")
                    : "§c" + error));
            return;
        }
        if (sub.equals("stop") && args.length == 2) {
            Nation nation = TownyAPI.getInstance().getNation(args[1]);
            boolean stopped = nation != null && wars.stop(nation);
            sender.sendMessage(PREFIX + (stopped ? "§aWar stopped."
                    : "§cThis nation is not in a war."));
            return;
        }
        sender.sendMessage(PREFIX + "/siege start <defender> <attacker>");
        sender.sendMessage(PREFIX + "/siege revolt <defender> <attacker>");
        sender.sendMessage(PREFIX + "/siege stop <nation>");
        sender.sendMessage(PREFIX + "/siege status");
    }

    private void restockChest(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Players only.");
            return;
        }
        ChestManager.Kind kind = args.length == 1 ? ChestManager.Kind.parse(args[0]) : null;
        if (kind == null) {
            player.sendMessage(PREFIX + "/restockchest <heal|speed|strength|fireresistance|steak|tntminecart|xp|rails|cobblestone>");
            return;
        }
        if (!player.getInventory().addItem(chests.createChestItem(kind)).isEmpty()) {
            player.sendMessage(PREFIX + "§cYour inventory is full.");
            return;
        }
        player.sendMessage(PREFIX + "§aPlace the chest and it will restock automatically.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        Stream<String> options = Stream.empty();
        String name = command.getName().toLowerCase(Locale.ROOT);

        if (name.equals("sw") && args.length == 1) {
            options = Stream.of("resources");
        } else if (name.equals("restockchest") && args.length == 1) {
            options = Arrays.stream(ChestManager.Kind.values()).map(ChestManager.Kind::id);
        } else if (name.equals("siege")) {
            if (args.length == 1) {
                options = sender.hasPermission(ADMIN)
                        ? Stream.of("start", "revolt", "stop", "status") : Stream.of("status");
            } else if (((args[0].equalsIgnoreCase("start") || args[0].equalsIgnoreCase("revolt")) && args.length <= 3)
                    || (args[0].equalsIgnoreCase("stop") && args.length == 2)) {
                options = TownyAPI.getInstance().getNations().stream().map(Nation::getName);
            }
        }
        String typed = args[args.length - 1].toLowerCase(Locale.ROOT);
        return options.filter(o -> o.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
    }
}
