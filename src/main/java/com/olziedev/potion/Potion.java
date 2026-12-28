package com.olziedev.potion;

import com.olziedev.olziecommand.v1_3_3.OlzieCommand;
import com.olziedev.olziecommand.v1_3_3.framework.action.CommandActionType;
import com.olziedev.olziecommand.v1_3_3.framework.api.FrameworkCommand;
import com.olziedev.potion.commands.MilkCommand;
import com.olziedev.potion.commands.PotionCommand;
import com.olziedev.potion.listeners.PotionListener;
import com.olziedev.potion.utils.Configuration;
import com.olziedev.potion.utils.Utils;
import com.olziedev.spotextras.api.SpotPlugin;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class Potion extends SpotPlugin {

    private static Potion instance = null;

    public static NamespacedKey POTION_KEY;

    @Override
    public String getName() {
        return "Potion";
    }

    @Override
    public void onEnable() {
        instance = this;
        POTION_KEY = new NamespacedKey(this.plugin, "saved_potions");
        new Configuration(this).load();
        Bukkit.getPluginManager().registerEvents(new PotionListener(), this.plugin);

        OlzieCommand olzieCommand = new OlzieCommand(this.plugin, getClass())
                .getActionRegister()
                .registerAction(CommandActionType.CMD_NO_PERMISSION, cmd -> {
                    Utils.sendMessage(cmd.getSender(), Configuration.getConfig().getString("lang.no-permission"));
                }).buildActions();

        List<FrameworkCommand> commands = new ArrayList<>();
        commands.add(new MilkCommand());

        ConfigurationSection section = Configuration.getConfig().getConfigurationSection("settings.potions");
        for (String s : section == null ? Collections.<String>emptyList() : section.getKeys(false)) {
            PotionEffectType potionType = resolvePotionEffectType(s);
            if (potionType == null) {
                this.getLogger().info(s + " is an invalid potion!");
                continue;
            }
            commands.add(new PotionCommand(potionType, s, section.getString(s + ".command")));
        }
        olzieCommand.registerCommands(commands);
    }

    @Override
    public void onDisable() {
        instance = null;
    }

    public static Potion getInstance() {
        return instance;
    }

    public JavaPlugin getPlugin() {
        return (JavaPlugin) this.plugin;
    }

    public static PotionEffectType resolvePotionEffectType(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String trimmed = raw.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        NamespacedKey key = lower.contains(":")
                ? NamespacedKey.fromString(lower)
                : NamespacedKey.minecraft(lower);
        if (key != null) {
            PotionEffectType byKey = Registry.EFFECT.get(key);
            if (byKey != null) return byKey;
        }
        return switch (trimmed.toUpperCase(Locale.ROOT)) {
            case "FAST_DIGGING" -> PotionEffectType.HASTE;
            case "SLOW_DIGGING" -> PotionEffectType.MINING_FATIGUE;
            case "SLOW" -> PotionEffectType.SLOWNESS;
            case "INCREASE_DAMAGE" -> PotionEffectType.STRENGTH;
            case "HEAL" -> PotionEffectType.INSTANT_HEALTH;
            case "HARM" -> PotionEffectType.INSTANT_DAMAGE;
            case "JUMP" -> PotionEffectType.JUMP_BOOST;
            case "CONFUSION" -> PotionEffectType.NAUSEA;
            case "DAMAGE_RESISTANCE" -> PotionEffectType.RESISTANCE;
            default -> {
                NamespacedKey fallback = NamespacedKey.minecraft(trimmed.toLowerCase(Locale.ROOT));
                yield Registry.EFFECT.get(fallback);
            }
        };
    }

    public static PotionEffect createEffect(Player player, PotionEffectType effect) {
        List<Integer> limits = new ArrayList<>();
        if (player != null) player.recalculatePermissions();

        String legacyPrefix = "potion." + effect.getName().toLowerCase(Locale.ROOT) + ".";
        String keyPrefix = "potion." + effect.getKey().getKey().toLowerCase(Locale.ROOT) + ".";

        for (PermissionAttachmentInfo perms : player == null ? Collections.<PermissionAttachmentInfo>emptyList() : player.getEffectivePermissions()) {
            // Respect negated LuckPerms/Bukkit permission nodes!
            if (!perms.getValue()) continue;

            String permName = perms.getPermission().toLowerCase(Locale.ROOT);
            String suffix = null;
            if (permName.startsWith(legacyPrefix)) {
                suffix = permName.substring(legacyPrefix.length());
            } else if (permName.startsWith(keyPrefix)) {
                suffix = permName.substring(keyPrefix.length());
            }
            if (suffix != null && !suffix.isEmpty() && suffix.chars().allMatch(Character::isDigit)) {
                try {
                    limits.add(Integer.parseInt(suffix));
                } catch (NumberFormatException ignored) {}
            }
        }

        if (limits.isEmpty()) return null;

        return new PotionEffect(effect, Integer.MAX_VALUE, Collections.max(limits), false, false);
    }

    public static boolean isInNoPotionEffectsClaim(Player player) {
        if (player == null || !Bukkit.getPluginManager().isPluginEnabled("GPFlags")) return false;
        try {
            Class<?> gpFlagsClass = Class.forName("me.ryanhamshire.GPFlags.GPFlags");
            Object gpFlags = gpFlagsClass.getMethod("getInstance").invoke(null);
            if (gpFlags == null) return false;
            Object flagManager = gpFlagsClass.getMethod("getFlagManager").invoke(gpFlags);
            if (flagManager == null) return false;
            me.ryanhamshire.GriefPrevention.Claim claim = me.ryanhamshire.GriefPrevention.GriefPrevention.instance != null
                    ? me.ryanhamshire.GriefPrevention.GriefPrevention.instance.dataStore.getClaimAt(player.getLocation(), false, null)
                    : null;
            Object flag = flagManager.getClass()
                    .getMethod("getEffectiveFlag", org.bukkit.Location.class, String.class, me.ryanhamshire.GriefPrevention.Claim.class)
                    .invoke(flagManager, player.getLocation(), "NoPotionEffects", claim);
            return flag != null;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
