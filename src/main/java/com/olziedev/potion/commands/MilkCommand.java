package com.olziedev.potion.commands;

import com.olziedev.olziecommand.v1_3_3.framework.CommandExecutor;
import com.olziedev.olziecommand.v1_3_3.framework.ExecutorType;
import com.olziedev.olziecommand.v1_3_3.framework.api.FrameworkCommand;
import com.olziedev.potion.Potion;
import com.olziedev.potion.utils.Configuration;
import com.olziedev.potion.utils.Utils;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;

public class MilkCommand extends FrameworkCommand {

    public MilkCommand() {
        super("milk");
        this.setPermissions("potion.command.milk");
        this.setExecutorType(ExecutorType.PLAYER_ONLY);
    }

    @Override
    public void onExecute(CommandExecutor cmd) {
        Player player = (Player) cmd.getSender();

        player.getPersistentDataContainer().remove(Potion.POTION_KEY);
        clearGpFlagsPausedPotions(player);

        Bukkit.getScheduler().runTask(Potion.getInstance().getPlugin(), () -> {
            for (PotionEffect effect : player.getActivePotionEffects()) {
                player.removePotionEffect(effect.getType());
            }
        });

        Utils.sendMessage(player, Configuration.getString(Configuration.getConfig(), "lang.milk-command"));
    }

    private void clearGpFlagsPausedPotions(Player player) {
        if (!Bukkit.getPluginManager().isPluginEnabled("GPFlags")) return;
        try {
            Class<?> gpFlagsClass = Class.forName("me.ryanhamshire.GPFlags.GPFlags");
            Object gpFlags = gpFlagsClass.getMethod("getInstance").invoke(null);
            if (gpFlags == null) return;
            Object flagManager = gpFlagsClass.getMethod("getFlagManager").invoke(gpFlags);
            if (flagManager == null) return;
            Object flagDef = flagManager.getClass().getMethod("getFlagDefinitionByName", String.class)
                    .invoke(flagManager, "NoPotionEffects");
            if (flagDef == null) return;
            for (java.lang.reflect.Field field : flagDef.getClass().getDeclaredFields()) {
                if (java.util.Map.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    Object mapObj = field.get(flagDef);
                    if (mapObj instanceof java.util.Map<?, ?> map) {
                        map.remove(player.getUniqueId());
                    }
                }
            }
        } catch (Throwable ignored) {}
    }
}
