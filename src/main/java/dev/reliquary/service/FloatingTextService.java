package dev.reliquary.service;

import dev.reliquary.ReliquaryPlugin;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.TextDisplay;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Floating damage numbers.
 *
 * <p>Every hit that goes through {@link StormDamage} can leave a small, bright number hanging in the
 * air above the target - the single most "this is not vanilla" thing a plugin can add to combat
 * without touching the client, because vanilla never shows damage numerically.</p>
 *
 * <p>The implementation is deliberately boring for a reason: display entities are real entities, so
 * an unbounded spawn-per-hit would be a lag machine on an AoE ability. There is one shared task, a
 * hard on-screen cap ({@value #MAX_LIVE}), numbers rise in small steps every 4 ticks and are removed
 * after {@value #LIFETIME_TICKS} ticks - and the whole thing is skipped when the config or the
 * client's particle settings say no.</p>
 */
public final class FloatingTextService implements Runnable {

    private static final int MAX_LIVE = 48;
    private static final int LIFETIME_TICKS = 16;
    private static final double RISE = 0.11D;

    private static final class Entry {
        private final TextDisplay display;
        private int ticksLeft;
        private int age;

        private Entry(TextDisplay display) {
            this.display = display;
            this.ticksLeft = LIFETIME_TICKS;
        }
    }

    private final ReliquaryPlugin plugin;
    private final List<Entry> entries = new ArrayList<>();

    public FloatingTextService(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    /** Spawns one number, if the feature is on and the screen is not already full. */
    public void show(Location where, Component text) {
        if (!plugin.config().effects.damageNumbers || entries.size() >= MAX_LIVE) {
            return;
        }
        TextDisplay display = DisplayRig.text(where, text, 0.45F);
        if (display != null) {
            entries.add(new Entry(display));
        }
    }

    @Override
    public void run() {
        if (entries.isEmpty()) {
            return;
        }
        boolean enabled = plugin.config().effects.damageNumbers;
        Iterator<Entry> iterator = entries.iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            if (!enabled || !entry.display.isValid() || entry.ticksLeft <= 0) {
                DisplayRig.discard(entry.display);
                iterator.remove();
                continue;
            }
            entry.age += 2;
            entry.ticksLeft -= 2;
            if (entry.age % 4 == 0) {
                Location up = entry.display.getLocation().add(0.0D, RISE, 0.0D);
                entry.display.teleport(up);
            }
        }
    }

    /** Cleanup for onDisable and world unloads. */
    public void clearAll() {
        for (Entry entry : entries) {
            DisplayRig.discard(entry.display);
        }
        entries.clear();
    }

    public int live() {
        return entries.size();
    }
}
