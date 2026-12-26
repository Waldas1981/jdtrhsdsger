package dev.reliquary.command;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.bounty.Bounty;
import dev.reliquary.bounty.BountyService;
import dev.reliquary.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * {@code /bounty} - the public board, placing contracts, and the admin off-switch.
 *
 * <p>Kept out of {@link ReliquaryCommand} because the two audiences are different: {@code /reliquary}
 * is for admins handing out items, {@code /bounty} is for players and has to be safe to expose to
 * everybody. Every branch checks its own permission.</p>
 */
public final class BountyCommand implements CommandExecutor, TabCompleter {

    private static final int LIST_LIMIT = 10;

    private final ReliquaryPlugin plugin;

    public BountyCommand(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("reliquary.command.bounty")) {
            sender.sendMessage(Text.of("&cYou do not have permission."));
            return true;
        }
        String sub = args.length == 0 ? "list" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "place", "post" -> place(sender, args);
            case "info" -> info(sender, args);
            case "mine" -> mine(sender);
            case "cancel", "remove" -> cancel(sender, args);
            case "help" -> help(sender, label);
            case "list" -> list(sender);
            default -> list(sender);
        }
        return true;
    }

    // ------------------------------------------------------------------ subcommands

    private void place(CommandSender sender, String[] args) {
        if (!(sender instanceof Player placer)) {
            sender.sendMessage(Text.of("&7Only a player can place a bounty (it costs levels)."));
            return;
        }
        if (!placer.hasPermission("reliquary.bounty.place")) {
            placer.sendMessage(Text.of("&cYou do not have permission to place bounties."));
            return;
        }
        if (args.length < 3) {
            placer.sendMessage(Text.of("&7Usage: &f/bounty place <player> <levels>"));
            return;
        }
        int levels;
        try {
            levels = Integer.parseInt(args[2]);
        } catch (NumberFormatException ex) {
            placer.sendMessage(Text.of("&cThe reward must be a whole number of levels."));
            return;
        }
        var target = plugin.bounties().resolve(args[1]);
        if (target == null) {
            placer.sendMessage(Text.of("&cNo player called &f" + args[1] + " &chas ever played here."));
            return;
        }

        BountyService.PlaceResult result = plugin.bounties()
                .place(placer, target.getUniqueId(), target.getName(), levels);
        switch (result) {
            case OK -> {
                placer.sendMessage(Text.of("&aBounty posted: &f" + levels + " levels &aon &f"
                        + target.getName() + "&a. You have &f" + placer.getLevel() + " &aleft."));
                String broadcast = "&bBounty &7- &f" + placer.getName() + " &7put &f" + levels
                        + " levels &7on &f" + target.getName();
                for (Player online : Bukkit.getOnlinePlayers()) {
                    online.sendMessage(Text.of(broadcast));
                }
            }
            case DISABLED -> placer.sendMessage(Text.of("&7Bounties are disabled on this server."));
            case SELF -> placer.sendMessage(Text.of("&cYou cannot put a bounty on yourself."));
            case EXEMPT -> placer.sendMessage(Text.of("&cThat player cannot be hunted."));
            case WRONG_WORLD -> placer.sendMessage(Text.of("&cBounties are disabled in this world."));
            case TOO_POOR -> placer.sendMessage(Text.of("&cYou need &f" + levels
                    + " levels &cto post that - you have &f" + placer.getLevel() + "&c."));
            case TOO_MANY -> placer.sendMessage(Text.of("&cRewards must be between &f"
                    + plugin.config().bounties.minLevels + "&c and &f"
                    + plugin.config().bounties.maxLevels + "&c levels, and you may have at most &f"
                    + plugin.config().bounties.maxActivePerPlacer + " &copen bounties."));
            case TOO_SOON -> placer.sendMessage(Text.of("&cSlow down - you can post another bounty in &f"
                    + seconds(plugin.config().bounties.cooldownMs) + "&c."));
            case UNKNOWN_TARGET -> placer.sendMessage(Text.of("&cThat player is not known here."));
        }
    }

    private void list(CommandSender sender) {
        Map<UUID, Integer> board = plugin.bounties().leaderboard();
        if (board.isEmpty()) {
            sender.sendMessage(Text.of("&7No open bounties. &7Post one with &f/bounty place <player> <levels>&7."));
            return;
        }
        sender.sendMessage(Text.of("&b&lBounty board &7(" + board.size() + " target"
                + (board.size() == 1 ? "" : "s") + ")"));
        int rank = 0;
        for (Map.Entry<UUID, Integer> entry : board.entrySet()) {
            if (++rank > LIST_LIMIT) {
                break;
            }
            String name = plugin.bounties().nameOf(entry.getKey());
            sender.sendMessage(Text.of("&8" + rank + ". &f" + name + " &7- &b" + entry.getValue()
                    + " levels &8(" + plugin.bounties().forTarget(entry.getKey()).size() + " contract"
                    + (plugin.bounties().forTarget(entry.getKey()).size() == 1 ? "" : "s") + ")"));
        }
        if (board.size() > LIST_LIMIT) {
            sender.sendMessage(Text.of("&7...and " + (board.size() - LIST_LIMIT) + " more."));
        }
    }

    private void info(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Text.of("&7Usage: &f/bounty info <player>"));
            return;
        }
        var target = plugin.bounties().resolve(args[1]);
        if (target == null) {
            sender.sendMessage(Text.of("&cNo player called &f" + args[1] + " &chas ever played here."));
            return;
        }
        List<Bounty> contracts = plugin.bounties().forTarget(target.getUniqueId());
        if (contracts.isEmpty()) {
            sender.sendMessage(Text.of("&7There is no price on &f" + target.getName() + "&7."));
            return;
        }
        sender.sendMessage(Text.of("&bPrice on &f" + target.getName() + "&b: &f"
                + plugin.bounties().totalFor(target.getUniqueId()) + " levels"));
        long now = System.currentTimeMillis();
        for (Bounty bounty : contracts) {
            sender.sendMessage(Text.of("&8- &b" + bounty.rewardLevels() + " levels &7from &f"
                    + bounty.placerName() + " &8| &7" + expiresIn(bounty, now)));
        }
    }

    private void mine(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Text.of("&7Run this in game."));
            return;
        }
        List<Bounty> mine = new ArrayList<>();
        for (Bounty bounty : plugin.bounties().open()) {
            if (bounty.placer().equals(player.getUniqueId())) {
                mine.add(bounty);
            }
        }
        if (mine.isEmpty()) {
            sender.sendMessage(Text.of("&7You have no open bounties."));
            return;
        }
        sender.sendMessage(Text.of("&bYour open bounties"));
        long now = System.currentTimeMillis();
        for (Bounty bounty : mine) {
            sender.sendMessage(Text.of("&8- &f" + bounty.targetName() + " &7for &b"
                    + bounty.rewardLevels() + " levels &8| &7" + expiresIn(bounty, now)
                    + " &8| &7id " + bounty.id().toString().substring(0, 8)));
        }
    }

    private void cancel(CommandSender sender, String[] args) {
        if (!sender.hasPermission("reliquary.bounty.admin")) {
            sender.sendMessage(Text.of("&cYou do not have permission to cancel bounties."));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(Text.of("&7Usage: &f/bounty cancel <id>&7 - ids are shown by &f/bounty mine&7."));
            return;
        }
        String wanted = args[1].toLowerCase(Locale.ROOT);
        for (Bounty bounty : plugin.bounties().open()) {
            if (bounty.id().toString().startsWith(wanted)) {
                plugin.bounties().cancel(bounty.id());
                sender.sendMessage(Text.of("&aCancelled the bounty on &f" + bounty.targetName() + "&a."));
                return;
            }
        }
        sender.sendMessage(Text.of("&cNo open bounty with id &f" + args[1] + "&c."));
    }

    private void help(CommandSender sender, String label) {
        sender.sendMessage(Text.of("&b&lBounties"));
        sender.sendMessage(Text.of("&f/" + label + " &7- the board, biggest reward first"));
        sender.sendMessage(Text.of("&f/" + label + " place <player> <levels> &7- put a price on someone"));
        sender.sendMessage(Text.of("&f/" + label + " info <player> &7- every contract on one player"));
        sender.sendMessage(Text.of("&f/" + label + " mine &7- what you have posted, with ids"));
        if (sender.hasPermission("reliquary.bounty.admin")) {
            sender.sendMessage(Text.of("&f/" + label + " cancel <id> &7- remove a contract (no refund)"));
        }
        sender.sendMessage(Text.of("&8Rewards are paid from the poster's levels to whoever lands the kill."));
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("reliquary.command.bounty")) {
            return List.of();
        }
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(List.of("list", "place", "info", "mine", "help"));
            if (sender.hasPermission("reliquary.bounty.admin")) {
                subs.add("cancel");
            }
            return matching(subs, args[0]);
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("place") || sub.equals("info")) {
                return matching(onlineAndKnown(), args[1]);
            }
            if (sub.equals("cancel") && sender.hasPermission("reliquary.bounty.admin")) {
                List<String> ids = new ArrayList<>();
                for (Bounty bounty : plugin.bounties().open()) {
                    ids.add(bounty.id().toString().substring(0, 8));
                }
                return matching(ids, args[1]);
            }
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("place")) {
            return matching(List.of("5", "10", "20", String.valueOf(
                    plugin.config().bounties.minLevels)), args[2]);
        }
        return List.of();
    }

    private List<String> onlineAndKnown() {
        List<String> names = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            names.add(player.getName());
        }
        for (String known : plugin.bounties().knownTargets()) {
            if (!names.contains(known)) {
                names.add(known);
            }
        }
        return names;
    }

    private static List<String> matching(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(option);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ formatting

    private static String expiresIn(Bounty bounty, long now) {
        long remaining = bounty.remainingMillis(now);
        if (remaining < 0L) {
            return "never expires";
        }
        return "expires in " + seconds(remaining);
    }

    private static String seconds(long millis) {
        long seconds = Math.max(0L, millis / 1000L);
        if (seconds < 60L) {
            return seconds + "s";
        }
        if (seconds < 3600L) {
            return (seconds / 60L) + "m";
        }
        if (seconds < 86_400L) {
            return (seconds / 3600L) + "h";
        }
        return (seconds / 86_400L) + "d";
    }
}
