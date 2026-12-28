package com.olziedev.purpurextras.modules;

import com.olziedev.purpurextras.PurpurExtras;
import com.olziedev.purpurextras.modules.listeners.SpawnersProtectionModule;
import org.bukkit.Bukkit;
import org.bukkit.permissions.Permission;

import java.util.List;
import java.util.function.Supplier;

public interface PurpurExtrasModule {

    void enable();

    boolean shouldEnable();

    default void registerPermissions(Permission... permissions) {
        for (Permission permission : permissions) {
            if (Bukkit.getServer().getPluginManager().getPermission(permission.getName()) == null) {
                Bukkit.getServer().getPluginManager().addPermission(permission);
            }
        }
    }

    static void reloadModules() {
        PurpurExtras.unregisterAllListeners();

        List<Supplier<PurpurExtrasModule>> factories = List.of(
                AnvilChangesBlocksModule::new,
                AnvilSplitsMinecartsAndBoatsModule::new,
                BeehiveLoreModule::new,
                CancelPetDamageFromOwnerModule::new,
                ChorusFlowerAlwaysDropsModule::new,
                ColoredBossBarsModule::new,
                CreateSusBlocksModule::new,
                CreeperSquidsModule::new,
                DispenserBlocksModule::new,
                EscapeCommandSlashModule::new,
                ForceNametaggedForRidingModule::new,
                FurnaceBurnTimeModule::new,
                GrindstoneEnchantsBooksModule::new,
                InvisibleItemFrameModule::new,
                LightningTransformsMobsModule::new,
                LoomMaxLayersModule::new,
                LootBlocksProtectionModule::new,
                MobNoTargetModule::new,
                NetherBuildHeightModule::new,
                NoFallDamageWhileHavingJumpBoostModule::new,
                OpenIronDoorsWithHandModule::new,
                RaidTotemDropsModule::new,
                RandomColorJebSheepShearModule::new,
                RespawnAnchorNeedsChargeModule::new,
                RunFasterOnPathsModule::new,
                ShieldSettingsModule::new,
                SleepPercentageMessageModule::new,
                SnowGolemShearDropsPumpkinModule::new,
                SpawnerMinecartModule::new,
                SpawnerPlacementPermissionsModule::new,
                SpawnersProtectionModule::new,
                StonecutterDamageModule::new,
                StopDropNRollModule::new,
                UnlockAllRecipesModule::new,
                VoidTotemModule::new
        );

        for (Supplier<PurpurExtrasModule> factory : factories) {
            try {
                PurpurExtrasModule module = factory.get();
                if (module.shouldEnable()) {
                    module.enable();
                }
            } catch (Throwable e) {
                PurpurExtras.getInstance().getSLF4JLogger().warn("Failed to load PurpurExtras module", e);
            }
        }
    }
}
