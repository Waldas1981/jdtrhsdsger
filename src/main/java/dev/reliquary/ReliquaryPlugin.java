package dev.reliquary;

import dev.reliquary.ability.HammerThrowTask;
import dev.reliquary.command.ReliquaryCommand;
import dev.reliquary.config.ReliquaryConfig;
import dev.reliquary.item.ItemRegistry;
import dev.reliquary.item.impl.Mjolnir;
import dev.reliquary.ability.StormDiveTask;
import dev.reliquary.listener.CombatListener;
import dev.reliquary.listener.ControlsListener;
import dev.reliquary.listener.DeathListener;
import dev.reliquary.listener.JoinListener;
import dev.reliquary.listener.PickupListener;
import dev.reliquary.listener.ProtectionListener;
import dev.reliquary.listener.UseListener;
import dev.reliquary.service.AbilityGuard;
import dev.reliquary.service.CooldownService;
import dev.reliquary.service.DisarmService;
import dev.reliquary.service.FlightService;
import dev.reliquary.service.PackServer;
import dev.reliquary.service.TimedFlags;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Reliquary - custom items, abilities and (soon) bounties for a survival server.
 *
 * <p>Entry point only: every behaviour lives in an item, a listener or a service so that adding the
 * next relic does not mean touching this class.</p>
 */
public final class ReliquaryPlugin extends JavaPlugin {

    private final ItemRegistry items = new ItemRegistry();
    private ReliquaryConfig config;
    private CooldownService cooldowns;
    private DisarmService disarm;
    private AbilityGuard guard;
    private PackServer packs;
    private TimedFlags flags;
    private FlightService flight;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.cooldowns = new CooldownService();
        this.disarm = new DisarmService();
        this.guard = new AbilityGuard();
        this.flags = new TimedFlags();
        this.flight = new FlightService(this);
        this.config = ReliquaryConfig.load(getConfig(), getLogger());

        items.register(new Mjolnir(this));

        this.packs = new PackServer(this);
        this.packs.start(config.resourcePack);

        registerListeners();
        registerCommand();

        getLogger().info("Reliquary enabled | items=" + items.ids()
                + " | mjolnir model=" + config.mjolnir.model
                + " | resource pack=" + packs.describe()
                + " | disabled worlds=" + config.disabledWorlds);
    }

    @Override
    public void onDisable() {
        HammerThrowTask.cancelAll(); // never orphan an ItemDisplay entity on /reload or shutdown
        StormDiveTask.cancelAll();
        if (flight != null) {
            flight.revokeAll(); // nobody keeps Skyward flight through a /reload
        }
        if (packs != null) {
            packs.stop(); // release the pack port immediately so a restart can bind it again
        }
    }

    private void registerListeners() {
        var manager = getServer().getPluginManager();
        manager.registerEvents(new UseListener(this), this);
        manager.registerEvents(new CombatListener(this), this);
        manager.registerEvents(new PickupListener(this), this);
        manager.registerEvents(new DeathListener(this), this);
        manager.registerEvents(new JoinListener(this), this);
        manager.registerEvents(new ControlsListener(this), this);
        manager.registerEvents(new ProtectionListener(this), this);
    }

    private void registerCommand() {
        PluginCommand command = getCommand("reliquary");
        if (command == null) {
            getLogger().severe("Command 'reliquary' is missing from plugin.yml - the plugin is unusable.");
            return;
        }
        ReliquaryCommand executor = new ReliquaryCommand(this);
        command.setExecutor(executor);
        command.setTabCompleter(executor);
    }

    /** Re-reads config.yml and swaps in a fresh validated snapshot. */
    public ReliquaryConfig reloadAll() {
        reloadConfig();
        this.config = ReliquaryConfig.load(getConfig(), getLogger());
        if (packs != null) {
            packs.start(config.resourcePack); // rebinds the port only if the listen address changed
        }
        return this.config;
    }

    public ReliquaryConfig config() {
        return config;
    }

    public ItemRegistry items() {
        return items;
    }

    public CooldownService cooldowns() {
        return cooldowns;
    }

    public DisarmService disarm() {
        return disarm;
    }

    public AbilityGuard guard() {
        return guard;
    }

    public PackServer packs() {
        return packs;
    }

    public TimedFlags flags() {
        return flags;
    }

    public FlightService flight() {
        return flight;
    }

    /** False in worlds listed under {@code disabled-worlds}. */
    public boolean canUseAbilities(Player player) {
        return config.abilitiesAllowedIn(player.getWorld().getName());
    }
}
