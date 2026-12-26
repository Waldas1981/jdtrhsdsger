package dev.reliquary.command;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.service.PackServer;
import dev.reliquary.util.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * {@code /reliquary doctor} - one command that answers "is anything actually broken?".
 *
 * <p>Written after a player reported "the texture is broken" on a server where the resource pack had
 * never reached the client at all. The lesson: a plugin that ships a resource pack needs to be able to
 * prove, from inside the running server, that (a) it has a pack, (b) the pack contains the model the
 * config names, (c) the url it hands to clients is reachable, and (d) what each client actually did
 * with it. Without those four checks every visual bug looks like a texture bug.</p>
 *
 * <p>The url probe is a real HTTP request with short timeouts, run off the main thread, so a hung
 * host cannot stall the server. Only {@code http} and {@code https} are probed; anything else is
 * reported as unprobeable rather than silently "ok".</p>
 */
public final class DoctorCommand {

    private final ReliquaryPlugin plugin;

    public DoctorCommand(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    public void run(CommandSender sender) {
        sender.sendMessage(Text.of("&b&lReliquary doctor &7- " + version()));
        checkConfigFile(sender);
        checkPackMode(sender);
        checkBundledAssets(sender);
        checkPlayers(sender);
        checkLive(sender);
        probeUrl(sender);
        sender.sendMessage(Text.of("&8If the item is black or missing in game, the pack did not reach the "
                + "client - not a texture problem."));
    }

    private String version() {
        return plugin.getPluginMeta().getVersion();
    }

    // ------------------------------------------------------------------ config

    private void checkConfigFile(CommandSender sender) {
        var file = new java.io.File(plugin.getDataFolder(), "config.yml");
        sender.sendMessage(Text.of("&7config: &f" + (file.isFile() ? file.getPath() : "not generated yet")));
        var cfg = plugin.config();
        sender.sendMessage(Text.of("&7worlds without abilities: &f"
                + (cfg.disabledWorlds.isEmpty() ? "none" : String.join(", ", cfg.disabledWorlds))
                + " &8| &7marks: &f" + (cfg.marks.enabled ? "on" : "off")
                + " &8| &7bounties: &f" + (cfg.bounties.enabled ? "on" : "off")
                + " &8| &7hud: &f" + (cfg.effects.hud ? "on" : "off")));
    }

    // ------------------------------------------------------------------ pack mode

    private void checkPackMode(CommandSender sender) {
        PackServer packs = plugin.packs();
        sender.sendMessage(Text.of("&7pack mode: &f" + packs.mode() + " &8| &7url: &f"
                + (packs.url().isBlank() ? "(none - nothing is being sent!)" : packs.url())));
        if (!packs.available()) {
            sender.sendMessage(Text.of("&c  -> no pack is being offered to players at all. "
                    + "Set resource-pack.url to an https link, or resource-pack.embedded.public-host."));
            return;
        }
        sender.sendMessage(Text.of("&7bundle: &8" + packs.packSize() + " bytes &7sha1 &8" + packs.sha1()));
        if (packs.url().startsWith("http://")) {
            sender.sendMessage(Text.of("&e  -> plain http. Modern clients refuse plain-http packs on "
                    + "public addresses; use https."));
        }
    }

    // ------------------------------------------------------------------ jar assets

    /**
     * Confirms the configured model id actually exists inside the packaged zip.
     *
     * <p>This is the check that catches a config/pack mismatch: {@code items.mjolnir.model:
     * reliquary:mjolnir_3d} needs {@code assets/reliquary/items/mjolnir_3d.json} in the pack. If the
     * id and the assets disagree, the client downloads the pack happily and still renders nothing -
     * which looks exactly like a broken texture.</p>
     */
    private void checkBundledAssets(CommandSender sender) {
        String model = plugin.config().mjolnir.model;
        if (model == null || model.isBlank()) {
            sender.sendMessage(Text.of("&7model id: &fnone configured &8(plain mace looks, no pack needed)"));
            return;
        }
        String path = model.contains(":") ? model.substring(model.indexOf(':') + 1) : model;
        String namespace = model.contains(":") ? model.substring(0, model.indexOf(':')) : "minecraft";
        String itemDefinition = "assets/" + namespace + "/items/" + path + ".json";
        String modelFile = "assets/" + namespace + "/models/item/" + path + ".json";

        boolean hasItem = false;
        boolean hasModel = false;
        int entries = 0;
        try (InputStream raw = plugin.getResource(PackServer.RESOURCE_PATH)) {
            if (raw == null) {
                sender.sendMessage(Text.of("&c  -> " + PackServer.RESOURCE_PATH + " is not inside this jar. "
                        + "The build is broken; reinstall the release jar."));
                return;
            }
            try (ZipInputStream zip = new ZipInputStream(raw)) {
                ZipEntry entry;
                while ((entry = zip.getNextEntry()) != null) {
                    entries++;
                    String name = entry.getName();
                    if (name.equals(itemDefinition)) {
                        hasItem = true;
                    }
                    if (name.equals(modelFile)) {
                        hasModel = true;
                    }
                }
            }
        } catch (IOException ex) {
            sender.sendMessage(Text.of("&c  -> could not read the packaged zip: " + ex.getMessage()));
            return;
        }

        sender.sendMessage(Text.of("&7model id: &f" + model + " &8(" + entries + " files in the pack)"));
        if (hasItem && hasModel) {
            sender.sendMessage(Text.of("&a  -> " + itemDefinition + " and its model are both in the pack."));
        } else {
            sender.sendMessage(Text.of("&c  -> " + (hasItem ? "" : "MISSING " + itemDefinition + " ")
                    + (hasModel ? "" : "MISSING " + modelFile)));
            sender.sendMessage(Text.of("&c     The config and the pack disagree, so the client will draw "
                    + "nothing even with the pack installed. Fix items.mjolnir.model or the pack."));
        }
    }

    // ------------------------------------------------------------------ players

    private void checkPlayers(CommandSender sender) {
        if (plugin.getServer().getOnlinePlayers().isEmpty()) {
            sender.sendMessage(Text.of("&7pack status: &8nobody online to report"));
            return;
        }
        sender.sendMessage(Text.of("&7pack status per player:"));
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            String status = plugin.packStatus(player.getUniqueId());
            String colour = status.startsWith("SUCCESSFULLY") ? "&a"
                    : status.startsWith("FAILED") || status.startsWith("INVALID") ? "&c"
                    : status.startsWith("DECLINED") || status.startsWith("DISCARD") ? "&e" : "&8";
            sender.sendMessage(Text.of("  &8- &f" + player.getName() + " " + colour
                    + status.toLowerCase(Locale.ROOT)));
        }
    }

    // ------------------------------------------------------------------ live systems

    private void checkLive(CommandSender sender) {
        sender.sendMessage(Text.of("&7live: &f" + plugin.ghosts().tracked() + " &7ghost hammer(s), &f"
                + plugin.marks().count() + " &7storm mark(s), &f" + plugin.floatingText().live()
                + " &7damage number(s), &f" + plugin.hud().tracked() + " &7hud bar(s), &f"
                + plugin.bounties().open().size() + " &7bounty contract(s)"));
    }

    // ------------------------------------------------------------------ url probe

    private void probeUrl(CommandSender sender) {
        String url = plugin.packs().url();
        if (url.isBlank()) {
            return;
        }
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            sender.sendMessage(Text.of("&7url probe: &8skipped (not http/https)"));
            return;
        }
        sender.sendMessage(Text.of("&7url probe: &8checking " + url + " ..."));
        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            String result = probe(url);
            plugin.getServer().getScheduler().runTask(plugin, () -> sender.sendMessage(Text.of(result)));
        });
    }

    /** Blocking HTTP probe. Only ever called from an async task. */
    private String probe(String url) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(6_000);
            connection.setReadTimeout(6_000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "Reliquary-Doctor");
            connection.setRequestProperty("Range", "bytes=0-1"); // do not pull the whole pack twice
            int code = connection.getResponseCode();
            long length = connection.getContentLengthLong();
            String type = connection.getContentType();
            if (code >= 200 && code < 400) {
                return "&a  -> reachable: HTTP " + code + (length > 0 ? ", " + length + " bytes" : "")
                        + (type == null ? "" : ", " + type);
            }
            return "&c  -> HTTP " + code + " from the server. Clients will fail to download this url.";
        } catch (IOException | IllegalArgumentException ex) {
            return "&c  -> unreachable from the server: " + ex.getClass().getSimpleName() + ": "
                    + ex.getMessage();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
