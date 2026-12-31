package com.olziedev.lpextracontexts;

import com.olziedev.spotextras.api.SpotPlugin;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldguard.WorldGuard;
import com.sk89q.worldguard.protection.ApplicableRegionSet;
import com.sk89q.worldguard.protection.flags.Flag;
import com.sk89q.worldguard.protection.managers.RegionManager;
import com.sk89q.worldguard.protection.regions.ProtectedRegion;
import com.sk89q.worldguard.protection.regions.RegionContainer;
import com.sk89q.worldguard.protection.regions.RegionQuery;
import me.clip.placeholderapi.PlaceholderAPI;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.context.ContextCalculator;
import net.luckperms.api.context.ContextConsumer;
import net.luckperms.api.context.ContextManager;
import net.luckperms.api.context.ContextSet;
import net.luckperms.api.context.ImmutableContextSet;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.scoreboard.Team;
import org.checkerframework.checker.nullness.qual.NonNull;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Drop-in replacement for Lucko's ExtraContexts plugin, using WorldGuard 7 directly
 * (no legacy WorldGuardWrapper / Javassist shading) with clean reload unregistering.
 */
public class LPExtraContexts extends SpotPlugin {

    private static final String DEFAULT_CONFIG = """
            # LPExtraContexts (embedded ExtraContexts module for LuckPerms)
            # Set a provider to true to enable it.

            # Provides 'worldguard:region' and 'worldguard:in-region' contexts.
            worldguard-region: true

            # Provides 'worldguard:flag-<name>' contexts for flags at the player's location.
            worldguard-flag: false

            # Provides 'whitelisted' (true/false) context.
            whitelisted: false

            # Provides 'team' (scoreboard team name) context.
            team: false

            # Provides 'has-played-before' (true/false) context.
            has-played-before: false

            # Provides custom contexts from PlaceholderAPI placeholders.
            placeholderapi: false
            placeholderapi-placeholders:
              allowflight: "%player_allow_flight%"
            """;

    private ContextManager contextManager;
    private final List<ContextCalculator<Player>> registeredCalculators = new ArrayList<>();

    @Override
    public String getName() {
        return "LPExtraContexts";
    }

    @Override
    public void onEnable() {
        RegisteredServiceProvider<LuckPerms> provider = Bukkit.getServicesManager().getRegistration(LuckPerms.class);
        if (provider == null) {
            getLogger().warn("LuckPerms is not loaded; LPExtraContexts will remain inactive.");
            return;
        }
        this.contextManager = provider.getProvider().getContextManager();

        YamlConfiguration config = loadConfig();

        if (config.getBoolean("worldguard-region", true)) {
            if (isPluginEnabled("WorldGuard")) {
                register("worldguard-region", new WorldGuardRegionCalculator());
            } else {
                getLogger().warn("WorldGuard is not enabled; skipping worldguard-region calculator.");
            }
        }

        if (config.getBoolean("worldguard-flag", false)) {
            if (isPluginEnabled("WorldGuard")) {
                register("worldguard-flag", new WorldGuardFlagCalculator());
            } else {
                getLogger().warn("WorldGuard is not enabled; skipping worldguard-flag calculator.");
            }
        }

        if (config.getBoolean("whitelisted", false)) {
            register("whitelisted", new WhitelistedCalculator());
        }

        if (config.getBoolean("team", false)) {
            register("team", new TeamCalculator());
        }

        if (config.getBoolean("has-played-before", false)) {
            register("has-played-before", new HasPlayedBeforeCalculator());
        }

        if (config.getBoolean("placeholderapi", false)) {
            if (isPluginEnabled("PlaceholderAPI")) {
                ConfigurationSection section = config.getConfigurationSection("placeholderapi-placeholders");
                if (section != null) {
                    register("placeholderapi", new PlaceholderApiCalculator(section));
                }
            } else {
                getLogger().warn("PlaceholderAPI is not enabled; skipping placeholderapi calculator.");
            }
        }
    }

    @Override
    public void onDisable() {
        if (this.contextManager != null) {
            for (ContextCalculator<Player> calculator : this.registeredCalculators) {
                try {
                    this.contextManager.unregisterCalculator(calculator);
                } catch (Throwable ignored) {}
            }
        }
        this.registeredCalculators.clear();
        this.contextManager = null;
    }

    private void register(String id, ContextCalculator<Player> calculator) {
        this.contextManager.registerCalculator(calculator);
        this.registeredCalculators.add(calculator);
        getLogger().info("Registered '" + id + "' LuckPerms context calculator.");
    }

    private boolean isPluginEnabled(String name) {
        return Bukkit.getPluginManager().isPluginEnabled(name);
    }

    private YamlConfiguration loadConfig() {
        File dir = getDataFolder();
        if (!dir.exists()) {
            dir.mkdirs();
        }
        File file = new File(dir, "config.yml");
        if (!file.exists()) {
            try {
                Files.writeString(file.toPath(), DEFAULT_CONFIG, StandardCharsets.UTF_8);
            } catch (IOException e) {
                getLogger().warn("Could not write default LPExtraContexts config.yml: " + e.getMessage());
            }
        }
        return YamlConfiguration.loadConfiguration(file);
    }

    // ---- Calculators ----

    private static final class WorldGuardRegionCalculator implements ContextCalculator<Player> {
        private static final String KEY = "worldguard:region";
        private static final String IN_REGION_KEY = "worldguard:in-region";

        @Override
        public void calculate(@NonNull Player target, @NonNull ContextConsumer consumer) {
            Set<ProtectedRegion> regions = getRegionsAt(target.getLocation());
            if (regions.isEmpty()) {
                consumer.accept(IN_REGION_KEY, "false");
                return;
            }
            consumer.accept(IN_REGION_KEY, "true");
            for (ProtectedRegion region : regions) {
                consumer.accept(KEY, region.getId());
            }
        }

        @Override
        public @NonNull ContextSet estimatePotentialContexts() {
            ImmutableContextSet.Builder builder = ImmutableContextSet.builder();
            try {
                RegionContainer container = WorldGuard.getInstance().getPlatform().getRegionContainer();
                if (container != null) {
                    for (World world : Bukkit.getWorlds()) {
                        RegionManager manager = container.get(BukkitAdapter.adapt(world));
                        if (manager == null) continue;
                        for (ProtectedRegion region : manager.getRegions().values()) {
                            builder.add(KEY, region.getId());
                        }
                    }
                }
            } catch (Throwable ignored) {}
            builder.add(IN_REGION_KEY, "true");
            builder.add(IN_REGION_KEY, "false");
            return builder.build();
        }

        private static Set<ProtectedRegion> getRegionsAt(Location loc) {
            if (loc == null || loc.getWorld() == null) {
                return Collections.emptySet();
            }
            try {
                RegionContainer container = WorldGuard.getInstance().getPlatform().getRegionContainer();
                if (container == null) return Collections.emptySet();
                RegionQuery query = container.createQuery();
                ApplicableRegionSet set = query.getApplicableRegions(BukkitAdapter.adapt(loc));
                return set != null ? set.getRegions() : Collections.emptySet();
            } catch (Throwable ignored) {
                return Collections.emptySet();
            }
        }
    }

    private static final class WorldGuardFlagCalculator implements ContextCalculator<Player> {
        private static final String KEY_PREFIX = "worldguard:flag-";

        @Override
        public void calculate(@NonNull Player target, @NonNull ContextConsumer consumer) {
            Location loc = target.getLocation();
            if (loc == null || loc.getWorld() == null) return;
            try {
                RegionContainer container = WorldGuard.getInstance().getPlatform().getRegionContainer();
                if (container == null) return;
                ApplicableRegionSet set = container.createQuery().getApplicableRegions(BukkitAdapter.adapt(loc));
                if (set == null) return;
                for (ProtectedRegion region : set.getRegions()) {
                    for (Map.Entry<Flag<?>, Object> entry : region.getFlags().entrySet()) {
                        if (entry.getKey() == null || entry.getValue() == null) continue;
                        String val = entry.getValue().toString();
                        if (!val.isBlank()) {
                            consumer.accept(KEY_PREFIX + entry.getKey().getName().toLowerCase(Locale.ROOT), val);
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
    }

    private static final class WhitelistedCalculator implements ContextCalculator<Player> {
        private static final String KEY = "whitelisted";

        @Override
        public void calculate(@NonNull Player target, @NonNull ContextConsumer consumer) {
            consumer.accept(KEY, Boolean.toString(target.isWhitelisted()));
        }

        @Override
        public @NonNull ContextSet estimatePotentialContexts() {
            return ImmutableContextSet.builder()
                    .add(KEY, "true")
                    .add(KEY, "false")
                    .build();
        }
    }

    private static final class TeamCalculator implements ContextCalculator<Player> {
        private static final String KEY = "team";

        @Override
        public void calculate(@NonNull Player target, @NonNull ContextConsumer consumer) {
            ScoreboardManager sm = Bukkit.getScoreboardManager();
            if (sm == null) return;
            Scoreboard main = sm.getMainScoreboard();
            Team team = main.getEntryTeam(target.getName());
            if (team != null && !team.getName().isBlank()) {
                consumer.accept(KEY, team.getName());
            }
        }

        @Override
        public @NonNull ContextSet estimatePotentialContexts() {
            ImmutableContextSet.Builder builder = ImmutableContextSet.builder();
            ScoreboardManager sm = Bukkit.getScoreboardManager();
            if (sm != null) {
                for (Team team : sm.getMainScoreboard().getTeams()) {
                    if (team != null && !team.getName().isBlank()) {
                        builder.add(KEY, team.getName());
                    }
                }
            }
            return builder.build();
        }
    }

    private static final class HasPlayedBeforeCalculator implements ContextCalculator<Player> {
        private static final String KEY = "has-played-before";

        @Override
        public void calculate(@NonNull Player target, @NonNull ContextConsumer consumer) {
            consumer.accept(KEY, Boolean.toString(target.hasPlayedBefore()));
        }

        @Override
        public @NonNull ContextSet estimatePotentialContexts() {
            return ImmutableContextSet.builder()
                    .add(KEY, "true")
                    .add(KEY, "false")
                    .build();
        }
    }

    private static final class PlaceholderApiCalculator implements ContextCalculator<Player> {
        private final Map<String, String> placeholders;

        private PlaceholderApiCalculator(ConfigurationSection section) {
            Map<String, String> map = new LinkedHashMap<>();
            for (String key : section.getKeys(false)) {
                String value = section.getString(key);
                if (value != null && !value.isBlank()) {
                    map.put(key, value);
                }
            }
            this.placeholders = Collections.unmodifiableMap(map);
        }

        @Override
        public void calculate(@NonNull Player target, @NonNull ContextConsumer consumer) {
            for (Map.Entry<String, String> entry : this.placeholders.entrySet()) {
                String resolved = PlaceholderAPI.setPlaceholders(target, entry.getValue());
                if (resolved != null && !resolved.trim().isEmpty()) {
                    consumer.accept(entry.getKey(), resolved);
                }
            }
        }
    }
}
