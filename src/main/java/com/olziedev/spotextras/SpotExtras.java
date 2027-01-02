package com.olziedev.spotextras;

import com.olziedev.antibackteleport.AntiBackTeleport;
import com.olziedev.armorstandcmd.ArmorStandCmd;
import com.olziedev.bulkmapart.BulkMapart;
import com.olziedev.potion.Potion;
import com.olziedev.realestate.RealEstate;
import com.olziedev.safelogin.SafeLoginListener;
import com.olziedev.specialsnowballs.specialsnowballs;
import com.olziedev.spotextras.api.SpotPlugin;

import com.olziedev.lapis.LapisListener;
import com.olziedev.runcommandall.RunAllCommand;

import com.olziedev.hatchturtleeggsfaster.Hatchturtleeggsfaster;
import com.olziedev.openirondoorsbyhand.Openirondoorsbyhand;
import com.olziedev.parkour.Parkour;
import com.olziedev.beehivenormalizer.BeehiveNormalizer;
import com.olziedev.cauldronmud.CauldronMud;
import com.olziedev.copperunwaxing.CopperUnwaxing;
import com.olziedev.stonecutterextras.StonecutterExtras;
import com.olziedev.coralsmelting.CoralSmelting;
import com.olziedev.invisibleitemframes.Invisibleitemframes;
import com.olziedev.openblockedcontainers.Openblockedcontainers;
import com.olziedev.preventplayersfromgrabbingtoomanyelytras.Preventplayersfromgrabbingtoomanyelytras;
import com.olziedev.preventplayersfromdestroyingtheirseeb.Preventplayersfromdestroyingtheirseeb;
import com.olziedev.slimechunkchecker.SlimeChunkChecker;
import com.olziedev.evergreenconcrete.EvergreenConcrete;
import com.olziedev.evergreenlinks.EvergreenLinks;
import com.olziedev.evergreensponges.EvergreenSponges;
import com.olziedev.eventutilities.EvergreenEventUtilities;
import com.olziedev.perchpatches.PerchPatches;
import com.olziedev.perchdescriptions.PerchDescriptions;
import com.olziedev.locatorbartweaks.LocatorBarTweaks;
import com.olziedev.claimflight.PerchClaimFlight;
import com.olziedev.togglepvp.TogglePvpModule;
import com.olziedev.purpurextras.PurpurExtras;
import com.olziedev.perchvouchers.PerchVouchers;
import com.olziedev.perchmapgrid.PerchMapGrid;
import com.olziedev.perchboosters.PerchBoosters;
import com.olziedev.admin.AdminCommandModule;
import com.olziedev.afkpersist.AfkPersistModule;
import com.olziedev.celebrations.MilestoneCelebrationModule;
import com.olziedev.claimdialogs.ClaimDialogsModule;
import com.olziedev.claimmessages.ClaimMessagesModule;
import com.olziedev.evergreenmcmmo.EvergreenMcMMOModule;
import com.olziedev.exchange.ExchangeDialogModule;
import com.olziedev.loginnudges.LoginNudgesModule;
import com.olziedev.lpextracontexts.LPExtraContexts;
import com.olziedev.discordverify.DiscordVerifyModule;
import com.olziedev.glowdialog.GlowDialogModule;
import com.olziedev.jobslb.JobsLeaderboardDialogModule;
import com.olziedev.keys.KeysDialogModule;
import com.olziedev.milestonetracker.MilestoneTrackerModule;
import com.olziedev.rtpdialog.RtpDialogModule;
import com.olziedev.terminator.EvergreenTerminatorModule;
import com.olziedev.mcmmotoggles.McMMOTogglesModule;
import com.olziedev.menusounds.MenuSoundsModule;
import com.olziedev.playereffects.PlayerEffectsModule;
import com.olziedev.preferences.PreferencesDialogModule;
import com.olziedev.quickshopfix.QuickShopChunkFixModule;
import com.olziedev.restartbossbar.RestartBossbarModule;
import com.olziedev.rtpcooldown.RtpCooldownModule;
import com.olziedev.shieldwash.ShieldWashModule;
import com.olziedev.survey.SurveyModule;
import com.olziedev.teleporteffects.TeleportEffectsModule;
import com.olziedev.vote.VoteModule;
import com.olziedev.warpcategory.WarpCategoryDialogModule;
import com.olziedev.workbenches.WorkbenchesDialogModule;

import org.bukkit.NamespacedKey;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class SpotExtras extends JavaPlugin {

    private static SpotExtras instance;
    private List<SpotPlugin> plugins;

    private NamespacedKey lapisKey;
    private LapisListener lapisListener; // Replaced TableManager with LapisListener
    private specialsnowballs specialSnowballs;

    @Override
    public void onLoad() {
        TogglePvpModule.registerWorldGuardFlagOnLoad();
        PerchVouchers.registerCommandsOnLoad(this);
        PerchBoosters.registerCommandsOnLoad(this);
    }

    @Override
    public void onEnable() {
        instance = this;
        SafeLoginListener safeLoginListener = new SafeLoginListener(this);
        getServer().getPluginManager().registerEvents(safeLoginListener, this);

        this.lapisKey = new NamespacedKey(this, "stored_lapis");

        // Initialize and register listener directly
        this.lapisListener = new LapisListener(this);
        getServer().getPluginManager().registerEvents(lapisListener, this);

        this.specialSnowballs = new specialsnowballs(this);
        this.specialSnowballs.enable();

        if (getCommand("runcommandall") != null) {
            getCommand("runcommandall").setExecutor(new RunAllCommand(this));
        } else {
            getLogger().warning("Could not find 'runcommandall' in plugin.yml!");
        }

        plugins = new ArrayList<>();

        plugins.addAll(Arrays.asList(
                new RealEstate(),
                new Potion(),
                new AntiBackTeleport(),
                new ArmorStandCmd(),
                new Parkour(),
                new BulkMapart(),
                new Hatchturtleeggsfaster(),
                new Invisibleitemframes(),
                new CauldronMud(),
                new CoralSmelting(),
                new CopperUnwaxing(),
                new StonecutterExtras(),
                new BeehiveNormalizer(),
                new Openblockedcontainers(),
                new Preventplayersfromgrabbingtoomanyelytras(),
                new Preventplayersfromdestroyingtheirseeb(),
                new SlimeChunkChecker(),
                new EvergreenConcrete(),
                new EvergreenLinks(),
                new EvergreenSponges(),
                new EvergreenEventUtilities(),
                new PerchPatches(),
                new PerchDescriptions(),
                new LocatorBarTweaks(),
                new PerchClaimFlight(),
                new TogglePvpModule(),
                new PurpurExtras(),
                new PerchVouchers(),
                new PerchMapGrid(),
                new PerchBoosters(),
                new RtpCooldownModule(),
                new SurveyModule(),
                new VoteModule(),
                new ClaimMessagesModule(),
                new LoginNudgesModule(),
                new PlayerEffectsModule(),
                new McMMOTogglesModule(),
                new EvergreenMcMMOModule(),
                new PreferencesDialogModule(),
                new ExchangeDialogModule(),
                new WarpCategoryDialogModule(),
                new ClaimDialogsModule(),
                new TeleportEffectsModule(),
                new MenuSoundsModule(),
                new RestartBossbarModule(),
                new MilestoneCelebrationModule(),
                new AdminCommandModule(),
                new QuickShopChunkFixModule(),
                new WorkbenchesDialogModule(),
                new LPExtraContexts(),
                new MilestoneTrackerModule(),
                new EvergreenTerminatorModule(),
                new DiscordVerifyModule(),
                new KeysDialogModule(),
                new RtpDialogModule(),
                new GlowDialogModule(),
                new JobsLeaderboardDialogModule(),
                new AfkPersistModule(),
                new ShieldWashModule()
        ));

        for (SpotPlugin plugin : plugins) {
            try {
                this.getLogger().info("Enabling " + plugin.getName());
                plugin.onEnable();
            } catch (Throwable ex) {
                ex.printStackTrace();
            }
        }
    }

    @Override
    public void onDisable() {
        for (SpotPlugin plugin : plugins) {
            try {
                this.getLogger().info("Disabling " + plugin.getName());
                plugin.onDisable();
            } catch (Throwable ex) {
                ex.printStackTrace();
            }
        }

        if (specialSnowballs != null) {
            specialSnowballs.disable();
        }

        if (lapisListener != null) {
            lapisListener.clearAllLocks();
        }

        instance = null;
    }

    public static SpotExtras getInstance() {
        return instance;
    }

    public NamespacedKey getLapisKey() {
        return lapisKey;
    }
}