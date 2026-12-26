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

/** {@code /reliquary give|info|reload|debug|pack|controls|abilities}. */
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
            case "abilities" -> abilities(sender);
            case "wheel" -> wheel(sender, args);
            case "page" -> page(sender, args);
            case "cast" -> cast(sender, args);
            case "doctor" -> doctor(sender);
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
            target.sendMessage(Component.text("10 abilities on this hammer - run /reliquary controls",
                    NamedTextColor.GRAY));
        }
    }

    private void info(CommandSender sender) {
        List<String> ids = plugin.items().ids();
        sender.sendMessage(Component.text("Reliquary " + plugin.getPluginMeta().getVersion(),
                NamedTextColor.AQUA));
        sender.sendMessage(Component.text("Items (" + ids.size() + "): " + String.join(", ", ids),
                NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Bounties: " + (plugin.config().bounties.enabled ? "on" : "off")
                + " | open contracts: " + plugin.bounties().open().size(), NamedTextColor.GRAY));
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
        sender.sendMessage(Component.text(plugin.marks().describe(), NamedTextColor.GRAY));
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
        sender.sendMessage(Component.text("Left-click  Stormcharge (passive)", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Right-click  Hammer Throw", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Sneak + right-click  Stormcall", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Sprint + right-click  Ride the Storm (leap)",
                NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Sneak + left-click  Ground Slam", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("F  Skyward (flight)   |   Sneak + F  Thunder Dash",
                NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Q  Storm Ward         |   Sneak + Q  Chain Lightning",
                NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Sneak in mid-air  Storm Dive", NamedTextColor.GRAY));
        sender.sendMessage(Component.text("Sprint + F  RAGNAROK  |  Sneak + Sprint + F  THUNDER AVATAR",
                NamedTextColor.AQUA));
        sender.sendMessage(Component.text("Sprint + Q  METEOR  |  F with no hammer in hand  SUMMON MJÖLNIR",
                NamedTextColor.AQUA));
        sender.sendMessage(Component.text("/reliquary abilities for cooldowns and numbers",
                NamedTextColor.DARK_GRAY));
    }

    /** All ten abilities with what they do and what they currently cost in cooldown. */
    /** {@code /reliquary doctor} - see {@link DoctorCommand}. */
    private void doctor(CommandSender sender) {
        if (!sender.hasPermission("reliquary.command.debug")) {
            sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
            return;
        }
        new DoctorCommand(plugin).run(sender);
    }

    /** {@code /reliquary wheel [page]} - the page's nine binds, and what each one does. */
    private void wheel(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("The wheel is per player.", NamedTextColor.RED));
            return;
        }
        var wheel = plugin.wheel();
        if (wheel.size() == 0) {
            sender.sendMessage(Component.text("No abilities loaded - check abilities.yml.",
                    NamedTextColor.RED));
            return;
        }
        int page = args.length > 1 ? parseInt(args[1], wheel.page(player.getUniqueId())) : wheel.page(player.getUniqueId());
        wheel.setPage(player, page);
        sender.sendMessage(Component.text("Ability wheel - page " + page + "/" + wheel.maxPage(),
                NamedTextColor.AQUA));
        for (int slot = 1; slot <= 9; slot++) {
            var ability = wheel.at(page, slot);
            if (ability == null) {
                continue;
            }
            sender.sendMessage(Component.text("  sneak + " + slot + "  ", NamedTextColor.WHITE)
                    .append(Text.of(ability.name()))
                    .append(Component.text("  " + ability.kind() + ", " + ability.damage()
                            + " dmg, " + ability.radius() + " blocks, "
                            + (ability.cooldownMs() / 1000.0) + "s", NamedTextColor.DARK_GRAY)));
        }
        sender.sendMessage(Component.text("/reliquary page next | /reliquary cast <id>",
                NamedTextColor.DARK_GRAY));
    }

    /** {@code /reliquary page <1..n|next|prev>} - which page the sneak + slot binds use. */
    private void page(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Pages are per player.", NamedTextColor.RED));
            return;
        }
        var wheel = plugin.wheel();
        int page;
        if (args.length > 1 && args[1].equalsIgnoreCase("next")) {
            page = wheel.cyclePage(player, 1);
        } else if (args.length > 1 && args[1].equalsIgnoreCase("prev")) {
            page = wheel.cyclePage(player, -1);
        } else {
            wheel.setPage(player, parseInt(args.length > 1 ? args[1] : "1", 1));
            page = wheel.page(player.getUniqueId());
        }
        player.sendActionBar(Text.of("&bAbility page &f" + page + "&7/&f" + wheel.maxPage()));
    }

    /** {@code /reliquary cast <id>} - the same ability, without the wheel. Admins and macros. */
    private void cast(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only a player can cast.", NamedTextColor.RED));
            return;
        }
        if (args.length < 2) {
            sender.sendMessage(Component.text("Usage: /reliquary cast <ability id>", NamedTextColor.GRAY));
            return;
        }
        var ability = plugin.wheel().byId(args[1]);
        if (ability == null) {
            sender.sendMessage(Component.text("No ability '" + args[1] + "'. Try /reliquary wheel.",
                    NamedTextColor.RED));
            return;
        }
        plugin.wheel().cast(player, player.getInventory().getItemInMainHand(), ability);
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private void abilities(CommandSender sender) {
        var m = plugin.config().mjolnir;
        sender.sendMessage(Component.text("Mjölnir - 14 abilities", NamedTextColor.AQUA));

        sender.sendMessage(line("Left-click", "Stormcharge",
                "every hit stacks a charge; at " + m.stormcharge.hitsRequired
                        + " the next strike calls lightning and " + trim(m.stormcharge.bonusDamage)
                        + " AoE damage", 0L));
        sender.sendMessage(line("Right-click", "Hammer Throw",
                "flies up to " + trim(m.throwSettings.range) + " blocks, " + trim(m.throwSettings.damage)
                        + " damage, knocks back, returns; disarms you for "
                        + seconds(m.throwSettings.disarmedMs) + "s (no abilities)",
                m.throwSettings.cooldownMs));
        sender.sendMessage(line("Sneak+RMB", "Stormcall",
                "marks a point under open sky for a " + (m.stormcall.telegraphTicks / 20.0)
                        + "s telegraph, then lightning: " + trim(m.stormcall.damagePlayers)
                        + " to players, " + trim(m.stormcall.damageMobs) + " to mobs + Slowness",
                m.stormcall.cooldownMs));
        sender.sendMessage(line("Sprint+RMB", "Ride the Storm",
                "long leap forward; no fall damage for " + seconds(m.leap.noFallMs) + "s",
                m.leap.cooldownMs));
        sender.sendMessage(line("Sneak+LMB", "Ground Slam",
                "shockwave around the target: " + trim(m.slam.damage) + " damage in "
                        + trim(m.slam.radius) + " blocks + knockback", m.slam.cooldownMs));
        sender.sendMessage(line("F", "Skyward",
                trim(m.skyward.durationMs / 1000.0) + "s of real flight (taken back automatically)",
                m.skyward.cooldownMs));
        sender.sendMessage(line("Sneak+F", "Thunder Dash",
                "blink forward " + trim(m.dash.speed) + " and ignore damage for "
                        + m.dash.invulnerableMs + "ms", m.dash.cooldownMs));
        sender.sendMessage(line("Q", "Storm Ward",
                "-" + Math.round((1.0 - m.ward.damageMultiplier) * 100) + "% incoming damage for "
                        + seconds(m.ward.durationMs) + "s", m.ward.cooldownMs));
        sender.sendMessage(line("Sneak+Q", "Chain Lightning",
                "arcs to up to " + m.chain.maxTargets + " enemies within " + trim(m.chain.radius)
                        + " blocks, " + trim(m.chain.damage) + " damage x"
                        + trim(m.chain.falloff) + " per hop", m.chain.cooldownMs));
        sender.sendMessage(line("Sneak (air)", "Storm Dive",
                "dives at " + trim(m.dive.speed) + " and explodes on landing: " + trim(m.dive.damage)
                        + " damage in " + trim(m.dive.radius) + " blocks", m.dive.cooldownMs));
        sender.sendMessage(line("Sprint+F", "RAGNARÖK",
                "the sky turns to midnight over you: 6 hammers orbit, lightning strikes "
                        + m.ragnarok.strikesPerSecond + "/s for " + seconds(m.ragnarok.durationMs)
                        + "s in " + trim(m.ragnarok.radius) + " blocks, ending in an 8-point barrage",
                m.ragnarok.cooldownMs));
        sender.sendMessage(line("Sneak+Sprint+F", "THUNDER AVATAR",
                "wings of lightning + flight for " + seconds(m.avatar.durationMs) + "s; anything within "
                        + trim(m.avatar.auraRadius) + " blocks takes " + trim(m.avatar.auraDamage)
                        + " every half second", m.avatar.cooldownMs));
        sender.sendMessage(line("Sprint+Q", "METEOR",
                "Mjölnir falls " + trim(m.meteor.height) + " blocks onto what you look at: "
                        + trim(m.meteor.damage) + " damage in " + trim(m.meteor.radius) + " blocks",
                m.meteor.cooldownMs));
        sender.sendMessage(line("F (no hammer)", "SUMMON MJÖLNIR",
                "calls the hammer home from the ground, your inventory or mid-flight, within "
                        + trim(m.summon.range) + " blocks", m.summon.cooldownMs));
        var marks = plugin.config().marks;
        sender.sendMessage(line("Any hit", "Storm Mark",
                marks.enabled
                        ? "marks the target for " + seconds(marks.durationMs) + "s: +"
                                + Math.round(marks.damagePerStack * 100) + "% hammer damage per stack (max "
                                + marks.maxStacks + "), and a marked kill arcs "
                                + trim(marks.dischargeDamage) + " damage into " + trim(marks.dischargeRadius)
                                + " blocks"
                        : "disabled on this server", 0L));
        sender.sendMessage(Component.text("Every ability has its own permission: reliquary.item.mjolnir.<name>",
                NamedTextColor.DARK_GRAY));
    }

    private Component line(String input, String name, String description, long cooldownMs) {
        Component head = Component.text(input + " ", NamedTextColor.WHITE)
                .append(Component.text(name, NamedTextColor.AQUA));
        if (cooldownMs > 0) {
            head = head.append(Component.text(" (" + seconds(cooldownMs) + "s cd)", NamedTextColor.DARK_AQUA));
        }
        return head.append(Component.text(" - " + description, NamedTextColor.GRAY));
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? String.valueOf((long) value)
                : String.format(Locale.ROOT, "%.1f", value);
    }

    private static String seconds(long millis) {
        return trim(millis / 1000.0D);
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
        sender.sendMessage(Component.text("/" + label + " abilities", NamedTextColor.WHITE));
        sender.sendMessage(Component.text("/" + label + " doctor", NamedTextColor.WHITE)
                .append(Component.text(" - is the pack arriving, are the assets in the jar", NamedTextColor.GRAY)));
        sender.sendMessage(Component.text("/bounty", NamedTextColor.WHITE)
                .append(Component.text(" - put a price on somebody, collect it", NamedTextColor.GRAY)));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(List.of("give", "info", "reload", "debug", "pack", "controls", "abilities",
                    "doctor", "wheel", "page", "cast"), args[0]);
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
        if (args.length == 2 && args[0].equalsIgnoreCase("page")) {
            List<String> pages = new ArrayList<>(List.of("next", "prev"));
            for (int page = 1; page <= plugin.wheel().maxPage(); page++) {
                pages.add(String.valueOf(page));
            }
            return filter(pages, args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("cast")) {
            return filter(new ArrayList<>(plugin.wheel().ids()), args[1]);
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("wheel")) {
            List<String> pages = new ArrayList<>();
            for (int page = 1; page <= plugin.wheel().maxPage(); page++) {
                pages.add(String.valueOf(page));
            }
            return filter(pages, args[1]);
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
