package dev.reliquary.listener;

import dev.reliquary.ReliquaryPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Sends the resource pack on join when one is configured.
 *
 * <p>The item_model component is a no-op for a client without the pack, so the plugin never
 * depends on it for gameplay - a player who declines simply sees a normal mace.</p>
 */
public final class JoinListener implements Listener {

    private final ReliquaryPlugin plugin;

    public JoinListener(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        String url = plugin.config().resourcePackUrl;
        if (url == null || url.isBlank()) {
            return;
        }
        // Single-argument overload: stable across the whole Paper API range. A custom prompt needs
        // the newer overload, which is a nice-to-have rather than a requirement.
        event.getPlayer().setResourcePack(url);
    }
}
