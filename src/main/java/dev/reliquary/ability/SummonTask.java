package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.config.ReliquaryConfig;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import dev.reliquary.service.DisplayRig;
import dev.reliquary.service.Spectacle;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Summon: call Mjölnir back to your hand, from anywhere.
 *
 * <p>This is the fantasy the item is named for - the hammer is not something you carry, it is
 * something you <em>call</em>. It works from three places, in priority order:</p>
 * <ol>
 *   <li>in flight (you threw it) - the throw is cancelled and the hammer comes home</li>
 *   <li>lying on the ground nearby - a display lifts off it, flies a lightning trail to your hand,
 *       and the ground item is consumed</li>
 *   <li>anywhere in your own inventory - it is moved into your main hand with a clap of thunder</li>
 * </ol>
 *
 * <p>It never takes a hammer that belongs to somebody else's ground item outside {@code range}, and
 * it never duplicates one: the ground entity is removed in the same tick the item is handed over.</p>
 */
public final class SummonTask extends BukkitRunnable {

    private static final Set<SummonTask> LIVE = ConcurrentHashMap.newKeySet();

    private final ReliquaryPlugin plugin;
    private final Player player;
    private final Location from;
    private final Item source;
    private final ItemDisplay display;
    private final int flightTicks;

    private int ticks;

    private SummonTask(ReliquaryPlugin plugin, Player player, Location from, Item source,
                       ItemDisplay display, int flightTicks) {
        this.plugin = plugin;
        this.player = player;
        this.from = from.clone();
        this.source = source;
        this.display = display;
        this.flightTicks = Math.max(6, flightTicks);
    }

    /**
     * Runs the whole summon. Returns true when something was actually called - the caller uses that
     * to decide whether to spend the cooldown.
     */
    public static boolean attempt(ReliquaryPlugin plugin, Player player, ReliquaryConfig.Summon cfg) {
        if (!cfg.enabled) {
            return false;
        }

        // 1. in flight - the hammer is still "in hand" during a throw, so this has to come first
        if (HammerThrowTask.recall(player, plugin)) {
            Spectacle.thunder(plugin, player, 1.0f);
            player.sendActionBar(dev.reliquary.util.Text.of("&bMjölnir &7returns to your hand"));
            return true;
        }

        // already in hand: nothing to summon
        if (ItemTags.is(player.getInventory().getItemInMainHand(), Mjolnir.ID)) {
            return false;
        }

        // 2. on the ground
        Item ground = nearestGroundHammer(plugin, player, cfg.range);
        if (ground != null) {
            Location start = ground.getLocation().clone().add(0.0D, 0.6D, 0.0D);
            ItemDisplay puppet = DisplayRig.item(start, ground.getItemStack(), 1.0F, 1.0F);
            new SummonTask(plugin, player, start, ground, puppet, 14).start();
            player.sendActionBar(dev.reliquary.util.Text.of("&bSummoning Mjölnir&7..."));
            return true;
        }

        // 3. tucked away in the inventory
        ItemStack recall = takeFromInventory(player);
        if (recall != null) {
            player.getInventory().setItemInMainHand(recall);
            Spectacle.thunder(plugin, player, 0.8f);
            player.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, player.getEyeLocation(), 24,
                    0.4D, 0.4D, 0.4D, 0.15D);
            player.sendActionBar(dev.reliquary.util.Text.of("&bMjölnir &7answers"));
            return true;
        }
        player.sendActionBar(dev.reliquary.util.Text.of("&7Mjölnir is out of reach."));
        return false;
    }

    private void start() {
        LIVE.add(this);
        Spectacle.thunder(plugin, player, 1.2f);
        runTaskTimer(plugin, 0L, 1L);
    }

    @Override
    public void run() {
        if (!player.isOnline() || source == null || source.isDead()) {
            finish(false);
            return;
        }
        ticks++;
        double progress = Math.min(1.0D, ticks / (double) flightTicks);
        Location target = player.getEyeLocation().add(player.getEyeLocation().getDirection().multiply(0.6D));
        // Bukkit's Location has no lerp(), so interpolate the three axes by hand.
        Location at = from.clone();
        at.setX(from.getX() + (target.getX() - from.getX()) * progress);
        at.setY(from.getY() + (target.getY() - from.getY()) * progress);
        at.setZ(from.getZ() + (target.getZ() - from.getZ()) * progress);
        // arc: a real thrown hammer comes in high, not in a straight line
        at.add(0.0D, Math.sin(progress * Math.PI) * 2.2D, 0.0D);

        if (display != null && display.isValid()) {
            display.teleport(at);
            DisplayRig.pose(display, ticks * 40.0F, 1.0F + (float) progress * 0.3F, 0.0F);
        }
        if (plugin.config().effects.particles) {
            at.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, 6, 0.15D, 0.15D, 0.15D, 0.02D);
            at.getWorld().spawnParticle(Particle.END_ROD, at, 3, 0.1D, 0.1D, 0.1D, 0.01D);
            StormArcs.drawArc(at, target, 5, 0.15D);
        }
        if (ticks % 4 == 0) {
            player.playSound(net.kyori.adventure.sound.Sound.sound(
                    net.kyori.adventure.key.Key.key("minecraft:entity.lightning_bolt.impact"),
                    net.kyori.adventure.sound.Sound.Source.PLAYER, 0.4f, 1.6f));
        }

        if (progress >= 1.0D) {
            finish(true);
        }
    }

    /** The hammer lands: the ground entity is removed and the item goes straight into the hand. */
    private void finish(boolean success) {
        LIVE.remove(this);
        DisplayRig.discard(display);
        if (success) {
            ItemStack stack = source.getItemStack().clone();
            source.remove();
            player.getInventory().setItemInMainHand(stack);
            Spectacle.thunder(plugin, player, 1.0f);
            if (plugin.config().effects.particles) {
                ParticleFX.torus(player.getLocation().add(0.0D, 1.0D, 0.0D), 1.4D, 28,
                        Color.WHITE, Color.fromRGB(0x2A1E52), plugin.config().effects.fxDensity);
            }
            player.sendActionBar(dev.reliquary.util.Text.of("&bMjölnir &7is yours"));
        }
        cancel();
    }

    public static void cancelAll() {
        for (SummonTask task : LIVE) {
            task.finish(false);
        }
        LIVE.clear();
    }

    private static Item nearestGroundHammer(ReliquaryPlugin plugin, Player player, double range) {
        Item best = null;
        double bestDistance = range * range;
        for (Item item : player.getWorld().getEntitiesByClass(Item.class)) {
            if (!ItemTags.is(item.getItemStack(), Mjolnir.ID)) {
                continue;
            }
            double distance = item.getLocation().distanceSquared(player.getLocation());
            if (distance < bestDistance) {
                bestDistance = distance;
                best = item;
            }
        }
        return best;
    }

    /** Pulls the hammer out of the player's own inventory (any slot) and returns it. */
    private static ItemStack takeFromInventory(Player player) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack stack = contents[slot];
            if (ItemTags.is(stack, Mjolnir.ID)) {
                player.getInventory().setItem(slot, null);
                return stack;
            }
        }
        return null;
    }

    /** Unused helper kept for symmetry with the other tasks: the vector from player to hammer. */
    @SuppressWarnings("unused")
    private static Vector toward(Location from, Location to) {
        return to.toVector().subtract(from.toVector());
    }
}
