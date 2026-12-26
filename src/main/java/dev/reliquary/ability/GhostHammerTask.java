package dev.reliquary.ability;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.impl.Mjolnir;
import dev.reliquary.service.DisplayRig;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ghost hammers: spectral copies of Mjölnir orbiting the player while it holds Stormcharge.
 *
 * <p>This is the one piece of the armed player's silhouette that no amount of texture could give:
 * real 3D objects moving in an orbit around you. Each charge spawns one copy, they rotate the same
 * direction, and the orbit speeds up as the charge fills, so the passive is legible from twenty
 * blocks away without a single number on screen.</p>
 *
 * <p>How it works, and why it is cheap:</p>
 * <ul>
 *   <li>Each copy is an {@link ItemDisplay} - a server-side entity with no hitbox, no physics and no
 *       persistence ({@link DisplayRig}).</li>
 *   <li>The orbit is driven by {@code teleport} with {@code teleport_duration = 3}: we send a new
 *       position every 2 ticks and the client eases between them, so 10 packets/second per hammer
 *       looks like 20 fps of motion.</li>
 *   <li>The spin is a single {@code transformation} update (one rotation quaternion), sent on the
 *       same schedule. No per-tick work anywhere.</li>
 *   <li>Copies are fullbright: they are visible in an unlit cave, which is the only way a plugin can
 *       fake an emissive material.</li>
 * </ul>
 *
 * <p>Every exit path removes them - charge spent, item swapped, player quit, plugin disabled -
 * because a leaked display entity is an invisible object that stays in the world forever.</p>
 */
public final class GhostHammerTask implements Runnable {

    private static final int MAX_GHOSTS = 3;

    private final ReliquaryPlugin plugin;
    private final Map<UUID, List<ItemDisplay>> ghosts = new HashMap<>();
    private double phase;

    public GhostHammerTask(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        if (!plugin.config().effects.ghostHammers || !plugin.config().effects.particles) {
            clearAll();
            return;
        }

        // Drop ghost sets for players who are gone.
        Iterator<Map.Entry<UUID, List<ItemDisplay>>> iterator = ghosts.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, List<ItemDisplay>> entry = iterator.next();
            if (plugin.getServer().getPlayer(entry.getKey()) == null) {
                entry.getValue().forEach(DisplayRig::discard);
                iterator.remove();
            }
        }

        phase += 0.14D;
        int maxStacks = Math.min(MAX_GHOSTS, plugin.config().mjolnir.stormcharge.hitsRequired);

        for (Player player : plugin.getServer().getOnlinePlayers()) {
            ItemStack held = player.getInventory().getItemInMainHand();
            int wanted = 0;
            if (ItemTags.is(held, Mjolnir.ID) && plugin.canUseAbilities(player)) {
                int charges = ItemTags.charges(held);
                long since = System.currentTimeMillis() - ItemTags.chargedAt(held);
                if (charges > 0 && since <= plugin.config().mjolnir.stormcharge.decayMs) {
                    wanted = Math.min(charges, maxStacks);
                }
            }
            if (wanted == 0) {
                remove(player);
                continue;
            }

            List<ItemDisplay> current = ghosts.computeIfAbsent(player.getUniqueId(), id -> new ArrayList<>());
            for (int i = 0; i < wanted; i++) {
                double angle = phase + (Math.PI * 2.0D / wanted) * i;
                double radius = 1.05D;
                Location target = player.getLocation().clone().add(
                        Math.cos(angle) * radius,
                        1.05D + Math.sin(phase * 1.7D + i) * 0.12D,
                        Math.sin(angle) * radius);
                target.setYaw((float) Math.toDegrees(-angle));

                if (i >= current.size()) {
                    ItemDisplay fresh = DisplayRig.item(target, held, 0.55F, 0.5F);
                    if (fresh == null) {
                        continue;
                    }
                    current.add(fresh);
                    player.getWorld().spawnParticle(org.bukkit.Particle.ELECTRIC_SPARK, target, 8,
                            0.15D, 0.15D, 0.15D, 0.03D);
                    pendulum(player, fresh, target); // first pass: put it where it belongs instantly
                } else {
                    ItemDisplay display = current.get(i);
                    if (!display.isValid()) {
                        current.set(i, DisplayRig.item(target, held, 0.55F, 0.5F));
                        continue;
                    }
                    display.teleport(target);
                }
                if (i < current.size()) {
                    ItemDisplay display = current.get(i);
                    DisplayRig.pose(display, (float) Math.toDegrees(angle) * 3.0F, 0.55F,
                            (float) (Math.sin(phase * 2.0D + i) * 0.05D));
                }
            }
            // More charges than ghosts is impossible, but a config change while running is not.
            while (current.size() > wanted) {
                DisplayRig.discard(current.remove(current.size() - 1));
            }
            if (wanted >= maxStacks) {
                player.getWorld().spawnParticle(org.bukkit.Particle.DUST_COLOR_TRANSITION,
                        player.getLocation().add(0.0D, 1.05D, 0.0D), 2, 0.35D, 0.25D, 0.35D, 0.0D,
                        new org.bukkit.Particle.DustTransition(Color.WHITE, Color.fromRGB(0x128186), 1.1F));
            }
        }
    }

    /** Places a brand new display exactly where it should be (no interpolation from the origin). */
    private void pendulum(Player player, ItemDisplay display, Location target) {
        display.teleport(target);
        DisplayRig.pose(display, 0.0F, 0.55F, 0.0F);
        if (!plugin.config().effects.sounds) {
            return;
        }
        player.playSound(net.kyori.adventure.sound.Sound.sound(
                net.kyori.adventure.key.Key.key("minecraft:block.beacon.ambient"),
                net.kyori.adventure.sound.Sound.Source.PLAYER, 0.25F, 1.9F));
    }

    /** Removes one player's ghosts (charge spent, item swapped, quit). */
    public void remove(Player player) {
        List<ItemDisplay> list = ghosts.remove(player.getUniqueId());
        if (list != null) {
            list.forEach(DisplayRig::discard);
        }
    }

    /** Called from onDisable: a display entity is persistent in memory until removed. */
    public void clearAll() {
        for (List<ItemDisplay> list : ghosts.values()) {
            list.forEach(DisplayRig::discard);
        }
        ghosts.clear();
    }

    public int tracked() {
        int total = 0;
        for (List<ItemDisplay> list : ghosts.values()) {
            total += list.size();
        }
        return total;
    }
}
