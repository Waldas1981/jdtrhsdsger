package dev.reliquary.service;

import dev.reliquary.ReliquaryPlugin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
import org.bukkit.WeatherType;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bits that make an ability feel like an event rather than a damage number.
 *
 * <p>A plugin cannot add a shader, a screen shake or a camera effect - Bukkit simply has no such
 * API. What it <em>can</em> do is change what a single player's client sees and hears: their own
 * weather, their own time of day, their title, their boss bar, and layered sound. Those five levers
 * are enough that walking into a Ragnarok reads as "the sky changed" instead of "some particles
 * spawned": the client's sky darkens, rain starts, thunder rolls, the sun disappears, and a bar
 * across the screen says how long it lasts.</p>
 *
 * <p>Everything here is per-player. {@code setPlayerWeather} and {@code setPlayerTime} change only
 * that connection's view of the world, so a Ragnarok does not force night on the whole server, and
 * the original state is restored when it ends. The restore is deliberately defensive: if a player
 * quits mid-storm we drop the entry, and if the plugin is disabled we put every sky back.</p>
 */
public final class Spectacle {

    /** What the player's client looked like before we touched it. */
    private record Sky(WeatherType weather, boolean hadWeather) {
    }

    private static final Map<UUID, Sky> SKIES = new ConcurrentHashMap<>();

    private static final Sound THUNDER_NEAR =
            Sound.sound(Key.key("minecraft:entity.lightning_bolt.thunder"), Sound.Source.PLAYER, 1.4f, 0.85f);
    private static final Sound THUNDER_FAR =
            Sound.sound(Key.key("minecraft:entity.lightning_bolt.thunder"), Sound.Source.WEATHER, 0.7f, 0.55f);
    private static final Sound RUMBLE =
            Sound.sound(Key.key("minecraft:entity.warden.sonic_boom"), Sound.Source.PLAYER, 0.45f, 0.7f);

    private Spectacle() {
    }

    /**
     * Makes the world look like the end of it, for one player: midnight, downpour, thunder.
     *
     * <p>Idempotent - calling it twice does not lose the original state, so a second ultimate during
     * the first cannot permanently change a player's sky.</p>
     */
    public static void stormSky(Player player) {
        SKIES.computeIfAbsent(player.getUniqueId(), id -> new Sky(
                player.getPlayerWeather(), player.getPlayerWeather() != null));
        player.setPlayerWeather(WeatherType.DOWNFALL);
        player.setPlayerTime(18_000L, false);
    }

    /** Puts the player's own sky back exactly as it was. Safe to call when nothing was changed. */
    public static void restoreSky(Player player) {
        Sky previous = SKIES.remove(player.getUniqueId());
        if (!player.isOnline()) {
            return;
        }
        if (previous == null) {
            player.resetPlayerWeather();
            player.resetPlayerTime();
            return;
        }
        if (previous.hadWeather() && previous.weather() != null) {
            player.setPlayerWeather(previous.weather());
        } else {
            player.resetPlayerWeather();
        }
        // We always set an absolute time, so resetting returns the client to the world clock.
        player.resetPlayerTime();
    }

    public static boolean hasStormSky(Player player) {
        return SKIES.containsKey(player.getUniqueId());
    }

    /** Puts every sky back. Called from {@code onDisable} so a reload cannot leave players in night. */
    public static void restoreAll(org.bukkit.Server server) {
        for (UUID id : SKIES.keySet()) {
            Player player = server.getPlayer(id);
            if (player != null) {
                restoreSky(player);
            }
        }
        SKIES.clear();
    }

    /** A thunderclap the player feels in their chest: near sound, far rumble, and a sub-bass hit. */
    public static void thunder(ReliquaryPlugin plugin, Player player, float power) {
        if (!plugin.config().effects.sounds) {
            return;
        }
        float volume = Math.max(0.2f, Math.min(1.6f, power));
        player.playSound(THUNDER_NEAR, Sound.Emitter.self());
        player.playSound(THUNDER_FAR, Sound.Emitter.self());
        player.playSound(RUMBLE, Sound.Emitter.self());
        // a second, delayed far clap - two claps is what a real storm sounds like
        plugin.getServer().getScheduler().runTaskLater(plugin,
                () -> player.playSound(Sound.sound(Key.key("minecraft:entity.lightning_bolt.thunder"),
                        Sound.Source.WEATHER, volume * 0.5f, 0.6f), Sound.Emitter.self()), 14L);
    }

    /** Big centred text with a subtitle, plus the sound that usually goes with it. */
    public static void announce(Player player, String main, String sub) {
        Title title = Title.title(
                dev.reliquary.util.Text.of(main),
                dev.reliquary.util.Text.of(sub),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1_600), Duration.ofMillis(400)));
        player.showTitle(title);
    }

    /** A boss bar in the plugin's own style, already shown to the player. */
    public static BossBar gauge(Player player, Component name, BossBar.Color color) {
        BossBar bar = BossBar.bossBar(name, 1.0F, color, BossBar.Overlay.NOTCHED_10);
        player.showBossBar(bar);
        return bar;
    }

    public static void hide(Player player, BossBar bar) {
        if (player != null && bar != null) {
            player.hideBossBar(bar);
        }
    }
}
