package dev.reliquary.service;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Display-entity rigging: the only way a plugin can move a real 3D object around the world.
 *
 * <p>A plugin cannot add a shader, a model renderer or a client animation. What it <em>can</em> do is
 * spawn display entities - server-side entities whose only job is to be rendered - and drive their
 * transformation, which is what this class wraps. Everything here is deliberately one place: display
 * entities must always be non-persistent (or a crash leaves ghost hammers in the world save
 * forever), always silent, always without gravity, and always given a display width/height, because
 * a display whose culling box is 0x0 can pop out of view while it is still on screen.</p>
 *
 * <p>The {@code brightness} override is the trick that matters most: an item display with
 * {@code Brightness(15, 15)} renders fully lit in a pitch-black cave. That is the closest a plugin
 * gets to an emissive material, and it is why the ghost hammers read as "spectral" rather than as
 * "another dropped item".</p>
 */
public final class DisplayRig {

    /** Full block light + full sky light: the display ignores world lighting entirely. */
    public static final Display.Brightness FULLBRIGHT = new Display.Brightness(15, 15);

    private DisplayRig() {
    }

    /**
     * Spawns a non-persistent item display showing {@code stack}.
     *
     * @param viewRange multiplier of the default view distance; below ~0.5 it is only sent to
     *                  players standing near it, which is what we want for cosmetics
     */
    public static ItemDisplay item(Location location, ItemStack stack, float scale, float viewRange) {
        ItemDisplay display = location.getWorld().spawn(location, ItemDisplay.class, entity -> {
            entity.setItemStack(stack);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setBrightness(FULLBRIGHT);
            entity.setViewRange(Math.max(0.05F, viewRange));
            entity.setDisplayWidth(scale);
            entity.setDisplayHeight(scale);
            entity.setShadowRadius(0.0F);
            entity.setShadowStrength(0.0F);
            entity.setInterpolationDuration(4);
            entity.setInterpolationDelay(0);
            entity.setTeleportDuration(3);
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setSilent(true);
            entity.setTransformation(new Transformation(
                    new Vector3f(), new Quaternionf(),
                    new Vector3f(scale, scale, scale), new Quaternionf()));
        });
        if (display != null) {
            display.setRotation(location.getYaw(), location.getPitch());
        }
        return display;
    }

    /** Spawns a floating text display (billboarded, no background, fullbright). */
    public static TextDisplay text(Location location, Component text, float viewRange) {
        return location.getWorld().spawn(location, TextDisplay.class, entity -> {
            entity.text(text);
            entity.setBillboard(Display.Billboard.CENTER);
            entity.setAlignment(TextDisplay.TextAlignment.CENTER);
            entity.setDefaultBackground(false);
            entity.setShadowed(true);
            entity.setSeeThrough(true);
            entity.setBrightness(FULLBRIGHT);
            entity.setViewRange(Math.max(0.05F, viewRange));
            entity.setInterpolationDuration(4);
            entity.setInterpolationDelay(0);
            entity.setTeleportDuration(3);
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setSilent(true);
        });
    }

    /**
     * Re-poses a display: spin it and resize it in one interpolation step.
     *
     * <p>Called every few ticks rather than every tick - the client interpolates between the poses we
     * send, so an orbit costs four packets a second per hammer instead of twenty, and it looks
     * smoother than a per-tick teleport because the client is doing the easing.</p>
     */
    public static void pose(ItemDisplay display, float yawDegrees, float scale, float bob) {
        if (display == null || !display.isValid()) {
            return;
        }
        Quaternionf rotation = new Quaternionf().rotateY((float) Math.toRadians(yawDegrees));
        display.setTransformation(new Transformation(
                new Vector3f(0.0F, bob, 0.0F),
                rotation,
                new Vector3f(scale, scale, scale),
                new Quaternionf()));
    }

    /**
     * A stretched item display - a shard scaled into a blade, used for the Avatar's wings.
     *
     * <p>Non-uniform scale is the only way to get a long thin shape out of an item, and because the
     * client interpolates the transformation the wing sweeps smoothly instead of snapping between
     * poses.</p>
     */
    public static ItemDisplay blade(Location location, ItemStack stack, float length, float width) {
        ItemDisplay display = location.getWorld().spawn(location, ItemDisplay.class, entity -> {
            entity.setItemStack(stack);
            entity.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            entity.setBillboard(Display.Billboard.FIXED);
            entity.setBrightness(FULLBRIGHT);
            entity.setViewRange(1.0F);
            entity.setDisplayWidth(length);
            entity.setDisplayHeight(length);
            entity.setShadowRadius(0.0F);
            entity.setShadowStrength(0.0F);
            entity.setInterpolationDuration(4);
            entity.setInterpolationDelay(0);
            entity.setTeleportDuration(3);
            entity.setPersistent(false);
            entity.setInvulnerable(true);
            entity.setGravity(false);
            entity.setSilent(true);
            entity.setTransformation(new Transformation(
                    new Vector3f(), new Quaternionf(),
                    new Vector3f(width, length, width), new Quaternionf()));
        });
        if (display != null) {
            display.setRotation(location.getYaw(), location.getPitch());
        }
        return display;
    }

    /** Despawns without dropping anything and without firing death events into other plugins. */
    public static void discard(Display display) {
        if (display != null && display.isValid()) {
            display.remove();
        }
    }
}
