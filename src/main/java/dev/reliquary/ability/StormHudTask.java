package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.config.ReliquaryConfig;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * A boss bar that shows the hammer's own state: Stormcharge, and which abilities are ready.
 *
 * <p>Ten abilities on one item means ten cooldowns a player has to hold in their head. Vanilla has no
 * HUD for that (the action bar is transient and gets overwritten by every damage number), so the
 * plugin draws its own: one boss bar, only while the hammer is in hand, gone the moment it is not.
 *
 * <p>The bar is a real Adventure {@link BossBar} rather than a title or action bar because it does
 * not collide with anything - an ability's own feedback still reads on the action bar, boss bars do
 * not stack up like titles do, and hiding it is a single call in both the quit path and
 * {@code onDisable}.</p>
 *
 * <p>Cost: one shared bar object per player, mutated in place, updated
 * {@code effects.hud-interval-ticks} apart (default once a second). Nothing here allocates per tick
 * and nothing is scheduled per player.</p>
 */
public final class StormHudTask implements Runnable {

    private final ReliquaryPlugin plugin;
    private final Map<UUID, BossBar> bars = new HashMap<>();

    public StormHudTask(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        ReliquaryConfig config = plugin.config();
        if (!config.effects.hud || !config.mjolnir.enabled) {
            hideAll();
            return;
        }

        // Forget players who are no longer here, so the map cannot grow forever.
        Iterator<Map.Entry<UUID, BossBar>> iterator = bars.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, BossBar> entry = iterator.next();
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null) {
                iterator.remove();
            }
        }

        ReliquaryConfig.Stormcharge charge = config.mjolnir.stormcharge;
        for (Player player : Bukkit.getOnlinePlayers()) {
            ItemStack held = player.getInventory().getItemInMainHand();
            if (!ItemTags.is(held, Mjolnir.ID) || !plugin.canUseAbilities(player)) {
                hide(player);
                continue;
            }

            int charges = ItemTags.charges(held);
            long now = System.currentTimeMillis();
            boolean stale = now - ItemTags.chargedAt(held) > charge.decayMs;
            int shownCharges = stale ? 0 : charges;

            BossBar bar = bars.computeIfAbsent(player.getUniqueId(),
                    id -> BossBar.bossBar(Component.empty(), 0.0F, BossBar.Color.BLUE,
                            BossBar.Overlay.NOTCHED_10));

            bar.name(Component.text("Mjölnir ", NamedTextColor.AQUA)
                    .append(Component.text("| ", NamedTextColor.DARK_GRAY))
                    .append(Component.text("Stormcharge " + shownCharges + "/" + charge.hitsRequired,
                            shownCharges >= charge.hitsRequired - 1 ? NamedTextColor.WHITE : NamedTextColor.GRAY))
                    .append(Component.text(" | ", NamedTextColor.DARK_GRAY))
                    .append(ability(player, held, Mjolnir.ABILITY_THROW, "RMB"))
                    .append(Component.text("  ", NamedTextColor.DARK_GRAY))
                    .append(ability(player, held, Mjolnir.ABILITY_STORMCALL, "S+RMB"))
                    .append(Component.text("  ", NamedTextColor.DARK_GRAY))
                    .append(ability(player, held, Mjolnir.ABILITY_CHAIN, "S+Q"))
                    .append(Component.text("  ", NamedTextColor.DARK_GRAY))
                    .append(ability(player, held, Mjolnir.ABILITY_SKYWARD, "F"))
                    .append(Component.text("  ", NamedTextColor.DARK_GRAY))
                    .append(ability(player, held, Mjolnir.ABILITY_DIVE, "AIR+S")));

            float progress = charge.hitsRequired <= 0 ? 0.0F
                    : Math.min(1.0F, (float) shownCharges / (float) charge.hitsRequired);
            bar.progress(progress);
            bar.color(shownCharges >= charge.hitsRequired - 1 ? BossBar.Color.PURPLE : BossBar.Color.BLUE);
            player.showBossBar(bar);
        }
    }

    /** One cooldown (or "ready") chip for the bar. */
    private Component ability(Player player, ItemStack stack, String ability, String key) {
        long remaining = plugin.cooldowns().remainingMillis(player, stack, ability);
        if (remaining <= 0L) {
            return Component.text(key + " \u2713", NamedTextColor.GREEN);
        }
        long seconds = (remaining + 999L) / 1000L;
        return Component.text(key + " " + seconds + "s", NamedTextColor.RED);
    }

    /** Removes the bar for one player (quit, world change, cooldown reset). */
    public void hide(Player player) {
        BossBar bar = bars.remove(player.getUniqueId());
        if (bar != null) {
            player.hideBossBar(bar);
        }
    }

    /** Cleanup for {@code onDisable}: a boss bar outlives the plugin otherwise. */
    public void hideAll() {
        for (Map.Entry<UUID, BossBar> entry : bars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                player.hideBossBar(entry.getValue());
            }
        }
        bars.clear();
    }

    public int tracked() {
        return bars.size();
    }
}
