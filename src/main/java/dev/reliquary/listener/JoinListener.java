package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

/**
 * Offers the built-in resource pack on join and reports what the client did with it.
 *
 * <p>Gameplay never depends on the pack: a player who declines simply sees a plain mace (or the
 * missing-model texture if {@code items.mjolnir.model} still names a model). The status lines exist
 * because "it didn't work" is otherwise invisible from the server console - the most common cause
 * is a url the client cannot reach, which shows up here as FAILED_DOWNLOAD.</p>
 */
public final class JoinListener implements Listener {

    private final ReliquaryPlugin plugin;

    public JoinListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        plugin.packs().send(event.getPlayer());
    }

    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent event) {
        Player player = event.getPlayer();
        // Compared by name on purpose: the enum lost and gained constants across the versions this
        // plugin supports, and a status the code has never heard of must never throw.
        String status = String.valueOf(event.getStatus());
        plugin.rememberPackStatus(player.getUniqueId(), status);
        if (status.contains("FAIL") || status.contains("INVALID") || status.contains("DECLINE")
                || status.contains("DISCARD")) {
            plugin.getLogger().warning("Resource pack: " + player.getName() + " -> " + status
                    + " (url " + plugin.packs().url() + "). If this is FAILED_DOWNLOAD the client cannot "
                    + "reach that url; if it is DECLINED the player said no, which costs no gameplay.");
            if (status.contains("DECLINE") || status.contains("DISCARD")) {
                player.sendMessage(Component.text("This server has a resource pack for custom items. "
                        + "You can enable it from the download prompt, or install it later from the "
                        + "server list.", NamedTextColor.GRAY));
            }
        } else if (plugin.getLogger().isLoggable(java.util.logging.Level.FINE)) {
            plugin.getLogger().fine("Resource pack: " + player.getName() + " -> " + status);
        }
    }
}
