package dev.reliquary;

import dev.reliquary.ability.ChargedAuraTask;
import dev.reliquary.ability.AbilityWheel;
import dev.reliquary.ability.GenericAbilities;
import dev.reliquary.ability.GhostHammerTask;
import dev.reliquary.ability.MarkRenderTask;
import dev.reliquary.ability.StormHudTask;
import dev.reliquary.ability.HammerThrowTask;
import dev.reliquary.bounty.BountyService;
import dev.reliquary.command.BountyCommand;
import dev.reliquary.command.DoctorCommand;
import dev.reliquary.command.ReliquaryCommand;
import dev.reliquary.config.ReliquaryConfig;
import dev.reliquary.item.CustomItemCatalog;
import dev.reliquary.item.ItemRegistry;
import dev.reliquary.item.impl.Mjolnir;
import dev.reliquary.ability.StormDiveTask;
import dev.reliquary.listener.CombatListener;
import dev.reliquary.listener.ControlsListener;
import dev.reliquary.listener.DeathListener;
import dev.reliquary.listener.GenericItemListener;
import dev.reliquary.listener.WheelListener;
import dev.reliquary.listener.JoinListener;
import dev.reliquary.listener.MarkListener;
import dev.reliquary.listener.PickupListener;
import dev.reliquary.listener.ProtectionListener;
import dev.reliquary.listener.UseListener;
import dev.reliquary.service.AbilityGuard;
import dev.reliquary.service.CooldownService;
import dev.reliquary.service.DisarmService;
import dev.reliquary.service.FlightService;
import dev.reliquary.service.FloatingTextService;
import dev.reliquary.service.PackServer;
import dev.reliquary.service.StormMarks;
import dev.reliquary.service.TimedFlags;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Reliquary - custom items, abilities and bounties for a survival server.
 *
 * <p>Entry point only: every behaviour lives in an item, a listener or a service so that adding the
 * next relic does not mean touching this class.</p>
 */
public final class ReliquaryPlugin extends JavaPlugin {

    private final ItemRegistry items = new ItemRegistry();
    private final CustomItemCatalog customItems = new CustomItemCatalog(this);
    private final AbilityWheel wheel = new AbilityWheel(this);
    private ReliquaryConfig config;
    private CooldownService cooldowns;
    private DisarmService disarm;
    private AbilityGuard guard;
    private PackServer packs;
    private TimedFlags flags;
    private FlightService flight;
    private BountyService bounties;
    private StormMarks marks;
    private StormHudTask hud;
    private GhostHammerTask ghosts;
    private FloatingTextService floatingText;
    /** Last {@code ResourcePackStatusEvent} per player, so {@code /reliquary doctor} can report it. */
    private final java.util.Map<java.util.UUID, String> packStatuses = new java.util.concurrent.ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();

        this.cooldowns = new CooldownService();
        this.disarm = new DisarmService();
        this.guard = new AbilityGuard();
        this.flags = new TimedFlags();
        this.flight = new FlightService(this);
        this.config = ReliquaryConfig.load(getConfig(), getLogger());
        this.bounties = new BountyService(this);
        this.bounties.load();
        this.marks = new StormMarks(this);
        this.hud = new StormHudTask(this);
        this.ghosts = new GhostHammerTask(this);
        this.floatingText = new FloatingTextService(this);

        items.register(new Mjolnir(this));
        customItems.load(items); // 60 data-driven items from items.yml
        wheel.load();            // 60 abilities with 60 distinct binds from abilities.yml

        this.packs = new PackServer(this);
        this.packs.start(config.resourcePack);

        registerListeners();
        registerCommand();
        startTasks();

        getLogger().info("Reliquary enabled | items=" + items.ids()
                + " | mjolnir model=" + config.mjolnir.model
                + " | resource pack=" + packs.describe()
                + " | disabled worlds=" + config.disabledWorlds
                + " | bounties=" + (config.bounties.enabled ? "on" : "off")
                + " | storm marks=" + (config.marks.enabled ? "on" : "off")
                + " | hud=" + (config.effects.hud ? "on" : "off"));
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
        if (bounties != null) {
            bounties.save(); // contracts were paid for - flush them before the server goes down
        }
        if (marks != null) {
            marks.clearAll(); // marks are volatile by design; never leave one half-rendered
        }
        if (hud != null) {
            hud.hideAll(); // a boss bar outlives the plugin otherwise and stays on screen
        }
        if (ghosts != null) {
            ghosts.clearAll(); // display entities are real entities: never leave them behind
        }
        if (floatingText != null) {
            floatingText.clearAll();
        }
        GenericAbilities.cancelAll(); // lingering zone fields
        AbilityWheel.cancelAll();    // wheel meteors and lingering fields
        // Ultimates: displays must never outlive the plugin, and a player must never be left in a
        // storm-darkened sky by a reload.
        dev.reliquary.ability.RagnarokTask.cancelAll();
        dev.reliquary.ability.AvatarTask.cancelAll();
        dev.reliquary.ability.MeteorTask.cancelAll();
        dev.reliquary.ability.SummonTask.cancelAll();
        dev.reliquary.service.Spectacle.restoreAll(getServer());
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
        manager.registerEvents(new MarkListener(this), this);
        manager.registerEvents(new GenericItemListener(this), this);
        manager.registerEvents(new WheelListener(this), this);
    }

    /** Repeating work that must survive a {@code /reliquary reload}, so it is started exactly once. */
    private void startTasks() {
        long auraTicks = Math.max(2L, config.effects.chargedAuraIntervalTicks);
        getServer().getScheduler().runTaskTimer(this, new ChargedAuraTask(this), 20L, auraTicks);
        // Marks render twice a second: fast enough to read as a spinning ring, slow enough to be free.
        getServer().getScheduler().runTaskTimer(this, new MarkRenderTask(this), 20L, 10L);
        getServer().getScheduler().runTaskTimer(this, hud, 40L,
                Math.max(5L, config.effects.hudIntervalTicks));
        // Ghost hammers move every 2 ticks; the client interpolates between the poses we send.
        getServer().getScheduler().runTaskTimer(this, ghosts, 30L, 2L);
        getServer().getScheduler().runTaskTimer(this, floatingText, 40L, 2L);
        // Expiry sweep: once a minute is plenty for a contract lifetime measured in days.
        getServer().getScheduler().runTaskTimer(this, () -> bounties.expire(), 20L * 30L, 20L * 60L);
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

        PluginCommand bounty = getCommand("bounty");
        if (bounty == null) {
            getLogger().severe("Command 'bounty' is missing from plugin.yml - the bounty board is unusable.");
            return;
        }
        BountyCommand bountyExecutor = new BountyCommand(this);
        bounty.setExecutor(bountyExecutor);
        bounty.setTabCompleter(bountyExecutor);
    }

    /** Re-reads config.yml and swaps in a fresh validated snapshot. */
    public ReliquaryConfig reloadAll() {
        reloadConfig();
        this.config = ReliquaryConfig.load(getConfig(), getLogger());
        if (bounties != null) {
            bounties.reload(); // the board is a file, not config - but a reload should re-read it
        }
        customItems.load(items); // items.yml is a data file: re-read it on reload
        wheel.load();            // and so is abilities.yml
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

    public CustomItemCatalog customItems() {
        return customItems;
    }

    public AbilityWheel wheel() {
        return wheel;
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

    public BountyService bounties() {
        return bounties;
    }

    public StormMarks marks() {
        return marks;
    }

    public StormHudTask hud() {
        return hud;
    }

    public GhostHammerTask ghosts() {
        return ghosts;
    }

    public FloatingTextService floatingText() {
        return floatingText;
    }

    /** Remembers what a client did with the resource pack (join listener calls this). */
    public void rememberPackStatus(java.util.UUID player, String status) {
        packStatuses.put(player, status);
    }

    /** Last known pack status for a player, or {@code unknown} if they have not answered yet. */
    public String packStatus(java.util.UUID player) {
        String status = packStatuses.get(player);
        return status == null ? "UNKNOWN" : status;
    }

    /** False in worlds listed under {@code disabled-worlds}. */
    public boolean canUseAbilities(Player player) {
        return config.abilitiesAllowedIn(player.getWorld().getName());
    }
}
