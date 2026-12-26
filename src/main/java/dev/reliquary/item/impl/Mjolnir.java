package dev.reliquary.item.impl;

import dev.reliquary.ReliquaryPlugin;
import dev.reliquary.ability.HammerThrowTask;
import dev.reliquary.ability.StormcallTask;
import dev.reliquary.config.ReliquaryConfig;
import dev.reliquary.item.ItemKeys;
import dev.reliquary.item.ItemTags;
import dev.reliquary.item.ReliquaryItem;
import dev.reliquary.util.Text;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemRarity;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Mjölnir: the Thor relic.
 *
 * <ul>
 *   <li><b>Stormcharge</b> (passive) - every landed melee hit adds a charge; at
 *       {@code hits-required} the next hit calls a visual lightning bolt and damages everything
 *       around the victim.</li>
 *   <li><b>Worthy</b> (passive) - only the owner may lift it; handled in the pickup listener.</li>
 *   <li><b>Hammer Throw</b> (right-click) - the hammer flies out, hits, and returns. The throw
 *       starts a disarm window, which is the counterplay.</li>
 *   <li><b>Stormcall</b> (sneak + right-click) - telegraphed lightning at a point that must have
 *       open sky above it, so it cannot be used to wreck somebody's base.</li>
 * </ul>
 */
public final class Mjolnir implements ReliquaryItem {

    public static final String ID = "mjolnir";
    public static final String ABILITY_THROW = "throw";
    public static final String ABILITY_STORMCALL = "stormcall";

    private static final Sound THROW_SOUND =
            Sound.sound(Key.key("minecraft:item.trident.throw"), Sound.Source.PLAYER, 1.0f, 0.8f);
    private static final Sound CHARGE_SOUND =
            Sound.sound(Key.key("minecraft:entity.lightning_bolt.thunder"), Sound.Source.PLAYER, 0.6f, 1.6f);
    private static final Sound STORMCALL_SOUND =
            Sound.sound(Key.key("minecraft:block.beacon.activate"), Sound.Source.PLAYER, 0.8f, 1.4f);

    private final ReliquaryPlugin plugin;

    public Mjolnir(ReliquaryPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public ItemStack create(UUID owner) {
        ReliquaryConfig.Mjolnir cfg = plugin.config().mjolnir;

        ItemStack stack = new ItemStack(Material.MACE);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            plugin.getLogger().severe("Could not read ItemMeta for MACE - item will be inert.");
            return stack;
        }

        meta.displayName(Text.of(cfg.name));

        List<Component> lore = new ArrayList<>();
        for (String line : cfg.lore) {
            lore.add(Text.of(line));
        }
        meta.lore(lore);

        meta.setRarity(ItemRarity.EPIC);
        meta.setEnchantmentGlintOverride(Boolean.TRUE);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);

        // An empty model means "no resource pack on this server": leave the item_model component
        // off so the item simply looks like a vanilla mace. Without this, a client that has not
        // installed the pack renders the magenta/black missing-model texture instead.
        if (cfg.model == null || cfg.model.isBlank()) {
            plugin.getLogger().fine("items.mjolnir.model is empty - using the vanilla mace model");
        } else {
            NamespacedKey model = NamespacedKey.fromString(cfg.model);
            if (model == null) {
                plugin.getLogger().warning("items.mjolnir.model '" + cfg.model + "' is not a valid "
                        + "namespaced key (expected e.g. reliquary:mjolnir_3d). Falling back to the "
                        + "vanilla mace model.");
            } else {
                meta.setItemModel(model);
            }
        }

        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(ItemKeys.ID, PersistentDataType.STRING, ID);
        pdc.set(ItemKeys.CHARGES, PersistentDataType.INTEGER, 0);
        pdc.set(ItemKeys.CHARGED_AT, PersistentDataType.LONG, 0L);
        if (owner != null) {
            pdc.set(ItemKeys.OWNER, PersistentDataType.STRING, owner.toString());
        }

        stack.setItemMeta(meta);
        return stack;
    }

    // ------------------------------------------------------------------ abilities

    /** Right-click: throw the hammer. Returns false when the ability did not fire. */
    public boolean throwHammer(Player player, ItemStack stack) {
        ReliquaryConfig.Mjolnir cfg = plugin.config().mjolnir;
        if (!cfg.enabled) {
            return false;
        }
        if (!plugin.canUseAbilities(player)) {
            player.sendActionBar(Component.text("Abilities are disabled here.", NamedTextColor.RED));
            return false;
        }
        long disarmed = plugin.disarm().remainingMillis(player.getUniqueId());
        if (disarmed > 0) {
            player.sendActionBar(Component.text("Disarmed for " + seconds(disarmed) + "s",
                    NamedTextColor.GRAY));
            return false;
        }
        long remaining = plugin.cooldowns().remainingMillis(player, stack, ABILITY_THROW);
        if (remaining > 0) {
            player.sendActionBar(Component.text("Hammer Throw: " + seconds(remaining) + "s",
                    NamedTextColor.GRAY));
            return false;
        }

        plugin.cooldowns().start(player, stack, ABILITY_THROW, cfg.throwSettings.cooldownMs);
        plugin.disarm().disarm(player.getUniqueId(), cfg.throwSettings.disarmedMs);
        playSound(player, THROW_SOUND);
        if (plugin.config().effects.particles) {
            // a short swirl in the throwing hand so the launch has a visual tell as well as a sound
            Location hand = player.getEyeLocation().add(player.getEyeLocation().getDirection().multiply(0.5D))
                    .subtract(0.0D, 0.25D, 0.0D);
            player.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, hand, 12, 0.18D, 0.18D, 0.18D, 0.04D);
            player.getWorld().spawnParticle(Particle.CRIT, hand, 6, 0.2D, 0.2D, 0.2D, 0.06D);
        }

        new HammerThrowTask(plugin, player, stack.clone(), cfg.throwSettings)
                .runTaskTimer(plugin, 1L, 1L);
        return true;
    }

    /** Sneak + right-click: call lightning down on the aimed point. */
    public boolean stormcall(Player player, ItemStack stack) {
        ReliquaryConfig.Mjolnir cfg = plugin.config().mjolnir;
        if (!cfg.enabled) {
            return false;
        }
        if (!player.hasPermission("reliquary.item.mjolnir.stormcall")) {
            player.sendActionBar(Component.text("You cannot call the storm.", NamedTextColor.RED));
            return false;
        }
        if (!plugin.canUseAbilities(player)) {
            player.sendActionBar(Component.text("Abilities are disabled here.", NamedTextColor.RED));
            return false;
        }
        long disarmed = plugin.disarm().remainingMillis(player.getUniqueId());
        if (disarmed > 0) {
            player.sendActionBar(Component.text("Disarmed for " + seconds(disarmed) + "s",
                    NamedTextColor.GRAY));
            return false;
        }
        long remaining = plugin.cooldowns().remainingMillis(player, stack, ABILITY_STORMCALL);
        if (remaining > 0) {
            player.sendActionBar(Component.text("Stormcall: " + seconds(remaining) + "s",
                    NamedTextColor.GRAY));
            return false;
        }

        Location target = resolveTarget(player, cfg.stormcall.range);
        if (target == null || target.getWorld() == null) {
            player.sendActionBar(Component.text("No target in range.", NamedTextColor.GRAY));
            return false;
        }
        if (cfg.stormcall.requireOpenSky && !hasOpenSky(target)) {
            player.sendActionBar(Component.text("The storm needs open sky.", NamedTextColor.RED));
            return false;
        }

        plugin.cooldowns().start(player, stack, ABILITY_STORMCALL, cfg.stormcall.cooldownMs);
        playSound(player, STORMCALL_SOUND);
        if (plugin.config().effects.particles) {
            player.getWorld().spawnParticle(Particle.ENCHANT, player.getLocation().add(0.0D, 1.0D, 0.0D),
                    24, 0.6D, 0.9D, 0.6D, 0.6D);
        }

        new StormcallTask(plugin, player, target, cfg.stormcall).runTaskTimer(plugin, 1L, 2L);
        return true;
    }

    /**
     * Passive: called from the combat listener on a landed melee hit.
     *
     * @return true when the charge released (so the caller can update the action bar)
     */
    public boolean addCharge(Player attacker, ItemStack stack, LivingEntity victim) {
        ReliquaryConfig.Stormcharge cfg = plugin.config().mjolnir.stormcharge;
        long now = System.currentTimeMillis();

        boolean decayed = now - ItemTags.chargedAt(stack) > cfg.decayMs;
        int charges = decayed ? 0 : ItemTags.charges(stack);
        charges++;

        if (charges < cfg.hitsRequired) {
            ItemTags.setCharges(stack, charges);
            ItemTags.setChargedAt(stack, now);
            attacker.sendActionBar(Component.text("Stormcharge " + charges + "/" + cfg.hitsRequired,
                    NamedTextColor.AQUA));
            return false;
        }

        ItemTags.setCharges(stack, 0);
        ItemTags.setChargedAt(stack, now);

        World world = victim.getWorld();
        world.strikeLightningEffect(victim.getLocation());
        playSound(attacker, CHARGE_SOUND);
        if (plugin.config().effects.particles) {
            Location centre = victim.getLocation().add(0.0D, 0.9D, 0.0D);
            world.spawnParticle(Particle.ELECTRIC_SPARK, centre, 26, cfg.radius / 2, 0.7D, cfg.radius / 2, 0.25D);
            world.spawnParticle(Particle.ENCHANTED_HIT, centre, 18, 0.5D, 0.6D, 0.5D, 0.35D);
        }

        plugin.guard().enter();
        try {
            for (Entity entity : world.getNearbyEntities(victim.getLocation(), cfg.radius, cfg.radius, cfg.radius)) {
                if (entity.equals(attacker) || !(entity instanceof LivingEntity living) || living.equals(victim)) {
                    continue;
                }
                living.damage(cfg.bonusDamage, attacker);
            }
            // the victim takes the bonus separately so the main hit's own damage is not doubled
            // when the charge releases on the killing blow
            if (!victim.isDead()) {
                victim.damage(cfg.bonusDamage, attacker);
            }
        } finally {
            plugin.guard().exit();
        }
        attacker.sendActionBar(Component.text("Stormcharge released!", NamedTextColor.AQUA));
        return true;
    }

    // ------------------------------------------------------------------ helpers

    private Location resolveTarget(Player player, int range) {
        Block block = player.getTargetBlockExact(range);
        if (block != null) {
            return block.getLocation().add(0.5D, 1.0D, 0.5D);
        }
        Location eye = player.getEyeLocation();
        Location fallback = eye.clone().add(eye.getDirection().multiply(range));
        return fallback.getBlockY() < player.getWorld().getMinHeight() ? null : fallback;
    }

    private boolean hasOpenSky(Location location) {
        World world = location.getWorld();
        if (world == null) {
            return false;
        }
        int x = location.getBlockX();
        int z = location.getBlockZ();
        for (int y = location.getBlockY() + 1; y < world.getMaxHeight(); y++) {
            if (!world.getBlockAt(x, y, z).getType().isAir()) {
                return false;
            }
        }
        return true;
    }

    /** Every ability sound goes through here so {@code effects.sounds: false} really means silence. */
    private void playSound(Player player, Sound sound) {
        if (plugin.config().effects.sounds) {
            player.playSound(sound);
        }
    }

    private static String seconds(long millis) {
        return String.format(java.util.Locale.ROOT, "%.1f", millis / 1000.0D);
    }
}
