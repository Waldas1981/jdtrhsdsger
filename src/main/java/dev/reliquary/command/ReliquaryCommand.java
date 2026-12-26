package dev.reliquary.command;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import dev.reliquary.item.ReliquaryItem;
import dev.reliquary.util.Text;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** {@code /reliquary give|info|reload|debug|pack|controls}. */
public final class ReliquaryCommand implements CommandExecutor, TabCompleter {

    private final ReliquaryPlugin plugin;

    public ReliquaryCommand(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            help(sender, label);
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "give" -> give(sender, args);
            case "info" -> info(sender);
            case "reload" -> reload(sender);
            case "debug" -> debug(sender);
            case "pack" -> pack(sender, args);
            case "controls" -> controls(sender);
            default -> help(sender, label);
        }
        return true;
    }

    private void give(CommandSender sender, String[] args) {
        if (!sender.hasPermission("reliquary.command.give")) {
            sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
            return;
        }
        if (args.length < 3) {
            sender.sendMessage(Component.text("Usage: /reliquary give <player> <item> [amount]",
                    NamedTextColor.GRAY));
            return;
        }

        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            sender.sendMessage(Component.text("No online player named " + args[1] + ".", NamedTextColor.RED));
            return;
        }

        ReliquaryItem item = plugin.items().get(args[2]);
        if (item == null) {
            sender.sendMessage(Component.text("Unknown item '" + args[2] + "'. Known: "
                    + String.join(", ", plugin.items().ids()), NamedTextColor.RED));
            return;
        }

        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Math.max(1, Math.min(64, Integer.parseInt(args[3])));
            } catch (NumberFormatException ex) {
                sender.sendMessage(Component.text("Amount must be a number.", NamedTextColor.RED));
                return;
            }
        }

        for (int i = 0; i < amount; i++) {
            ItemStack stack = item.create(target.getUniqueId());
            var leftovers = target.getInventory().addItem(stack);
            leftovers.values().forEach(left -> target.getWorld().dropItemNaturally(target.getLocation(), left));
        }

        sender.sendMessage(Component.text("Gave " + amount + "x " + item.id() + " to " + target.getName(),
                NamedTextColor.GREEN));
        target.sendMessage(Component.text("You received " + item.id() + ".", NamedTextColor.AQUA));
        if (Mjolnir.ID.equals(item.id())) {
            target.sendMessage(Component.text("Right-click: throw | Sneak + right-click: stormcall | "
                    + "hit things to charge", NamedTextColor.GRAY));
        }
    }

    private void info(CommandSender sender) {
        List<String> ids = plugin.items().ids();
        sender.sendMessage(Component.text("Reliquary " + plugin.getPluginMeta().getVersion(),
                NamedTextColor.AQUA));
        sender.sendMessage(Component.text("Items: " + String.join(", ", ids), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Disabled worlds: "
                + (plugin.config().disabledWorlds.isEmpty() ? "none"
                : String.join(", ", plugin.config().disabledWorlds)), NamedTextColor.GRAY));
    }

    private void reload(CommandSender sender) {
        if (!sender.hasPermission("reliquary.command.reload")) {
            sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
            return;
        }
        plugin.reloadAll();
        sender.sendMessage(Component.text("Reliquary reloaded.", NamedTextColor.GREEN));
    }

    private void debug(CommandSender sender) {
        if (!sender.hasPermission("reliquary.command.debug")) {
            sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Text.of("&7Run this in game while holding the item."));
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        sender.sendMessage(Component.text("Held: " + ItemTags.describe(held), NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Model: " + plugin.config().mjolnir.model
                + " | disarm: " + plugin.disarm().remainingMillis(player.getUniqueId()) + "ms",
                NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Stormcharge config: "
                + plugin.config().mjolnir.stormcharge.hitsRequired + " hits, "
                + plugin.config().mjolnir.stormcharge.bonusDamage + " dmg", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Throw: " + plugin.config().mjolnir.throwSettings.cooldownMs
                + "ms cd, " + plugin.config().mjolnir.throwSettings.damage + " dmg | Stormcall: "
                + plugin.config().mjolnir.stormcall.cooldownMs + "ms cd", NamedTextColor.GRAY));
    }

    /** {@code /reliquary pack [player]} - where the pack comes from, and re-send it on demand. */
    private void pack(CommandSender sender, String[] args) {
        if (!sender.hasPermission("reliquary.command.pack")) {
            sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
            return;
        }
        var packs = plugin.packs();
        sender.sendMessage(Component.text("Resource pack: " + packs.describe(), NamedTextColor.AQUA));
        if (!packs.url().isBlank()) {
            sender.sendMessage(Component.text(packs.url(), NamedTextColor.GRAY));
        }

        if (args.length >= 2) {
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("No online player named " + args[1] + ".", NamedTextColor.RED));
                return;
            }
            if (!packs.available()) {
                sender.sendMessage(Component.text("There is no pack to send - see the console line above.",
                        NamedTextColor.RED));
                return;
            }
            packs.send(target);
            sender.sendMessage(Component.text("Re-sent the pack to " + target.getName() + ".", NamedTextColor.GREEN));
        }
    }

    /** The exact inputs, because "how do I use it" is the single most asked question in game. */
    private void controls(CommandSender sender) {
        sender.sendMessage(Component.text("Mjölnir controls", NamedTextColor.AQUA));
        sender.sendMessage(Component.text("Left-click a mob = Stormcharge (passive, stacks to 3)",
                NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Right-click (air or block) = Hammer Throw", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("Sneak + right-click = Stormcall", NamedTextColor.WHITE));
    }

    private void help(CommandSender sender, String label) {
        sender.sendMessage(Component.text("Reliquary", NamedTextColor.AQUA)
                .append(Component.text(" - custom items for the SMP", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/" + label + " give <player> <item> [amount]", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("/" + label + " info", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("/" + label + " reload", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("/" + label + " debug", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("/" + label + " pack [player]", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("/" + label + " controls", NamedTextColor.WHITE));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(List.of("give", "info", "reload", "debug", "pack", "controls"), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("give") || args[0].equalsIgnoreCase("pack"))) {
            List<String> names = new ArrayList<>();
            for (Player player : Bukkit.getOnlinePlayers()) {
                names.add(player.getName());
            }
            return filter(names, args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            return filter(plugin.items().ids(), args[2]);
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("give")) {
            return filter(List.of("1", "2", "5"), args[3]);
        }
        return List.of();
    }

    private List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(option);
            }
        }
        return out;
    }
}
