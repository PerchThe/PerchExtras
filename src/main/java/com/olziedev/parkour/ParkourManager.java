package com.olziedev.parkour;

import com.olziedev.parkour.model.LeaderboardEntry;
import com.olziedev.parkour.model.ParkourCourse;
import com.olziedev.parkour.model.ParkourPoint;
import com.olziedev.parkour.model.ParkourType;
import com.olziedev.parkour.model.PlateMatch;
import com.olziedev.parkour.model.PlayerProgress;
import com.olziedev.parkour.utils.Configuration;
import com.olziedev.parkour.utils.Messages;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Comparator;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class ParkourManager {

    private final Parkour plugin;

    private final Map<String, ParkourCourse> courses = new LinkedHashMap<>();
    private final Map<String, PlateMatch> plateIndex = new HashMap<>();
    private final Map<String, Set<Long>> plateCoordsByWorld = new HashMap<>();
    private final Map<UUID, PlayerProgress> progress = new HashMap<>();
    private final Set<String> blockedCommands = new HashSet<>();
    private final Set<Material> resetBlocks = new HashSet<>();
    private final Set<PotionEffectType> disabledPotionEffects = new HashSet<>();
    private final Set<UUID> restoringEffects = new HashSet<>();
    private final Set<UUID> internalTeleports = new HashSet<>();
    private final Map<UUID, String> suppressedPlate = new HashMap<>();
    private final Map<UUID, Long> lastMissingCheckpointNotice = new HashMap<>();
    private final Map<UUID, PendingDeletion> pendingDeletions = new ConcurrentHashMap<>();
    private final Map<UUID, BossBar> bossBars = new HashMap<>();
    private final Map<UUID, Set<BossBar>> fadingBossBars = new HashMap<>();

    private File coursesFile;
    private FileConfiguration coursesConfig;

    private File playersFile;
    private FileConfiguration playersConfig;

    public ParkourManager(Parkour plugin) {
        this.plugin = plugin;
    }

    public void loadAll() {
        loadCourses();
        loadBlockedCommands();
        loadResetBlocks();
        loadDisabledPotionEffects();
        loadPlayers();
    }

    public void reload() {
        new Configuration(plugin).load();
        loadBlockedCommands();
        loadResetBlocks();
        loadDisabledPotionEffects();
        loadCourses();
    }

    private void loadCourses() {
        courses.clear();
        plateIndex.clear();

        coursesFile = new File(plugin.getDataFolder(), "courses.yml");
        if (!coursesFile.getParentFile().exists()) coursesFile.getParentFile().mkdirs();
        if (!coursesFile.exists()) plugin.saveResource("Parkour" + File.separator + "courses.yml", false);
        coursesConfig = YamlConfiguration.loadConfiguration(coursesFile);

        ConfigurationSection section = coursesConfig.getConfigurationSection("parkours");
        if (section != null) {
            for (String name : section.getKeys(false)) {
                ConfigurationSection courseSection = section.getConfigurationSection(name);
                if (courseSection == null) continue;
                ParkourCourse course = ParkourCourse.deserialize(name, courseSection);
                courses.put(name.toLowerCase(Locale.ROOT), course);
            }
        }
        rebuildIndex();
    }

    private void loadBlockedCommands() {
        blockedCommands.clear();
        for (String command : Configuration.getConfig().getStringList("settings.blocked-commands")) {
            blockedCommands.add(command.toLowerCase(Locale.ROOT));
        }
        // Always block Essentials/common teleport & flight bypass aliases even if omitted from config
        blockedCommands.addAll(List.of("ehome", "ejump", "tpyes", "etpaccept", "eback", "etop", "ewarp", "espawn", "etpa", "etpahere", "efly", "fly"));
    }

    private void loadResetBlocks() {
        resetBlocks.clear();
        for (String name : Configuration.getConfig().getStringList("settings.reset-blocks")) {
            Material material = Material.matchMaterial(name);
            if (material == null) {
                plugin.getLogger().warn("Unknown reset-block material: " + name);
                continue;
            }
            resetBlocks.add(material);
        }
    }

    private void loadDisabledPotionEffects() {
        disabledPotionEffects.clear();
        List<String> configured = Configuration.getConfig().getStringList("settings.disabled-potion-effects");
        if (configured.isEmpty()) {
            // Sensible defaults when older config.yml doesn't yet declare disabled-potion-effects
            configured = List.of("SPEED", "JUMP_BOOST", "LEVITATION", "SLOW_FALLING", "DOLPHINS_GRACE", "WIND_CHARGED");
        }
        for (String raw : configured) {
            if (raw == null || raw.isBlank()) continue;
            String trimmed = raw.trim();
            if (trimmed.equalsIgnoreCase("ALL")) {
                for (PotionEffectType t : Registry.EFFECT) {
                    disabledPotionEffects.add(t);
                }
                return;
            }
            PotionEffectType type = resolveEffectType(trimmed);
            if (type == null) {
                plugin.getLogger().warn("Unknown disabled-potion-effects entry: " + trimmed);
                continue;
            }
            disabledPotionEffects.add(type);
        }
    }

    private static PotionEffectType resolveEffectType(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        NamespacedKey key = lower.contains(":")
                ? NamespacedKey.fromString(lower)
                : NamespacedKey.minecraft(lower);
        if (key != null) {
            PotionEffectType byKey = Registry.EFFECT.get(key);
            if (byKey != null) return byKey;
        }
        return PotionEffectType.getByName(raw.trim().toUpperCase(Locale.ROOT));
    }

    private static List<String> serializeEffects(List<PotionEffect> effects) {
        List<String> out = new ArrayList<>();
        for (PotionEffect e : effects) {
            out.add(e.getType().getKey().getKey() + ":" + e.getDuration() + ":" + e.getAmplifier()
                    + ":" + e.isAmbient() + ":" + e.hasParticles() + ":" + e.hasIcon());
        }
        return out;
    }

    private static List<PotionEffect> deserializeEffects(List<String> rawList) {
        List<PotionEffect> out = new ArrayList<>();
        if (rawList == null) return out;
        for (String entry : rawList) {
            if (entry == null || entry.isBlank()) continue;
            String[] parts = entry.split(":");
            if (parts.length < 3) continue;
            PotionEffectType type = resolveEffectType(parts[0]);
            if (type == null) continue;
            try {
                int duration = Integer.parseInt(parts[1]);
                int amplifier = Integer.parseInt(parts[2]);
                boolean ambient = parts.length > 3 && Boolean.parseBoolean(parts[3]);
                boolean particles = parts.length <= 4 || Boolean.parseBoolean(parts[4]);
                boolean icon = parts.length <= 5 || Boolean.parseBoolean(parts[5]);
                out.add(new PotionEffect(type, duration, amplifier, ambient, particles, icon));
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    public static long packBlockCoords(int x, int y, int z) {
        return (((long) x & 0x3FFFFFFL) << 38) | (((long) z & 0x3FFFFFFL) << 12) | ((long) y & 0xFFFL);
    }

    public boolean hasPlatesInWorld(String worldName) {
        Set<Long> set = plateCoordsByWorld.get(worldName);
        return set != null && !set.isEmpty();
    }

    public boolean isRegisteredPlateCoord(String worldName, long packedCoord) {
        Set<Long> set = plateCoordsByWorld.get(worldName);
        return set != null && set.contains(packedCoord);
    }

    private void indexPointCoord(ParkourPoint point) {
        if (point == null || point.getWorld() == null) return;
        plateCoordsByWorld
                .computeIfAbsent(point.getWorld(), k -> new HashSet<>())
                .add(packBlockCoords(point.getX(), point.getY(), point.getZ()));
    }

    private void rebuildIndex() {
        plateIndex.clear();
        plateCoordsByWorld.clear();
        for (ParkourCourse course : courses.values()) {
            if (course.getStart() != null) {
                plateIndex.put(course.getStart().key(), new PlateMatch(course.getName(), ParkourType.START, -1));
                indexPointCoord(course.getStart());
            }
            if (course.getEnd() != null) {
                plateIndex.put(course.getEnd().key(), new PlateMatch(course.getName(), ParkourType.END, -1));
                indexPointCoord(course.getEnd());
            }
            List<ParkourPoint> checkpoints = course.getCheckpoints();
            for (int i = 0; i < checkpoints.size(); i++) {
                plateIndex.put(checkpoints.get(i).key(), new PlateMatch(course.getName(), ParkourType.CHECKPOINT, i));
                indexPointCoord(checkpoints.get(i));
            }
        }
    }

    public void saveCourses() {
        coursesConfig.set("parkours", null);
        ConfigurationSection root = coursesConfig.createSection("parkours");
        for (ParkourCourse course : courses.values()) {
            course.serialize(root.createSection(course.getName()));
        }
        try {
            coursesConfig.save(coursesFile);
        } catch (Exception ex) {
            ex.printStackTrace();
        }
        rebuildIndex();
    }

    private void loadPlayers() {
        playersFile = new File(plugin.getDataFolder(), "players.yml");
        if (!playersFile.getParentFile().exists()) playersFile.getParentFile().mkdirs();
        playersConfig = YamlConfiguration.loadConfiguration(playersFile);

        progress.clear();
        ConfigurationSection section = playersConfig.getConfigurationSection("players");
        if (section == null) return;
        for (String uuid : section.getKeys(false)) {
            String parkour = section.getString(uuid + ".parkour");
            int checkpoint = section.getInt(uuid + ".checkpoint", PlayerProgress.START);
            boolean flight = section.getBoolean(uuid + ".flight", false);
            long elapsed = section.getLong(uuid + ".elapsed", 0L);
            List<PotionEffect> savedEffects = deserializeEffects(section.getStringList(uuid + ".saved-effects"));
            if (parkour == null) continue;
            // Drop progress for courses that no longer exist.
            ParkourCourse course = courses.get(parkour.toLowerCase(Locale.ROOT));
            if (course == null) continue;
            try {
                UUID playerId = UUID.fromString(uuid);
                PlayerProgress loaded = new PlayerProgress(parkour, checkpoint, flight, elapsed, savedEffects);
                progress.put(playerId, loaded);

                // If the plugin was reloaded while the player is online, sweep any orphaned parkour
                // bossbars, resume their timer immediately, and re-attach a single live bossbar.
                Player online = Bukkit.getPlayer(playerId);
                if (online != null) {
                    sweepOrphanedParkourBossBars(online);
                    loaded.startSession(System.currentTimeMillis());
                    applyRestrictions(online);
                    showBossBar(online, course, loaded);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        // Also sweep any orphaned parkour bars on online players who are no longer in progress
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!progress.containsKey(online.getUniqueId())) {
                sweepOrphanedParkourBossBars(online);
            }
        }
    }

    private void sweepOrphanedParkourBossBars(Player player) {
        if (courses.isEmpty()) return;
        List<BossBar> toHide = new ArrayList<>();
        BossBar tracked = bossBars.get(player.getUniqueId());
        for (BossBar active : player.activeBossBars()) {
            if (active == tracked) continue;
            String plain = PlainTextComponentSerializer.plainText().serialize(active.name()).toLowerCase(Locale.ROOT);
            for (ParkourCourse course : courses.values()) {
                String prefix = course.getName().toLowerCase(Locale.ROOT) + " »";
                if (plain.startsWith(prefix)) {
                    toHide.add(active);
                    break;
                }
            }
        }
        for (BossBar stale : toHide) {
            player.hideBossBar(stale);
        }
    }

    private void persist(UUID uuid) {
        writePlayer(uuid);
        savePlayersFile();
    }

    private void writePlayer(UUID uuid) {
        PlayerProgress p = progress.get(uuid);
        if (p == null) {
            playersConfig.set("players." + uuid, null);
        } else {
            playersConfig.set("players." + uuid + ".parkour", p.getParkourName());
            playersConfig.set("players." + uuid + ".checkpoint", p.getCheckpointIndex());
            playersConfig.set("players." + uuid + ".flight", p.hadFlight());
            playersConfig.set("players." + uuid + ".elapsed", p.getElapsedMillis());
            playersConfig.set("players." + uuid + ".saved-effects", serializeEffects(p.getSavedEffects()));
        }
    }

    private void savePlayersFile() {
        try {
            playersConfig.save(playersFile);
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    public void saveOnDisable() {
        // Pause running timers so the current session's time is captured on a clean shutdown.
        long now = System.currentTimeMillis();
        for (UUID uuid : progress.keySet()) {
            PlayerProgress p = progress.get(uuid);
            if (p != null && p.isRunning()) p.pauseSession(now);
            writePlayer(uuid);
        }
        savePlayersFile();

        // Hide all active and fading parkour bossbars so reloads never leave frozen duplicate bars.
        for (Map.Entry<UUID, BossBar> entry : bossBars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) player.hideBossBar(entry.getValue());
        }
        bossBars.clear();

        for (Map.Entry<UUID, Set<BossBar>> entry : fadingBossBars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player != null) {
                for (BossBar bar : entry.getValue()) {
                    player.hideBossBar(bar);
                }
            }
        }
        fadingBossBars.clear();
    }

    public boolean handlePlate(Player player, Block block) {
        String key = ParkourPoint.keyOf(block);
        // Ignore the plate an admin just added while they're still standing on it.
        if (key.equals(suppressedPlate.get(player.getUniqueId()))) return true;

        PlateMatch match = plateIndex.get(key);
        if (match == null) return false;

        ParkourCourse course = courses.get(match.getCourseName().toLowerCase(Locale.ROOT));
        if (course == null) return false;

        switch (match.getType()) {
            case START -> handleStart(player, course);
            case CHECKPOINT -> handleCheckpoint(player, course, match.getCheckpointIndex());
            case END -> handleEnd(player, course);
        }
        return true;
    }

    private void handleStart(Player player, ParkourCourse course) {
        PlayerProgress current = progress.get(player.getUniqueId());
        if (current != null && current.getParkourName().equalsIgnoreCase(course.getName())) return;

        boolean hadFlight;
        List<PotionEffect> capturedEffects;
        if (current != null) {
            // Preserve original pre-parkour flight & potion state when switching directly between courses.
            hadFlight = current.hadFlight();
            capturedEffects = new ArrayList<>(current.getSavedEffects());
            for (PotionEffect extra : captureDisabledEffects(player)) {
                boolean present = capturedEffects.stream().anyMatch(e -> e.getType().equals(extra.getType()));
                if (!present) capturedEffects.add(extra);
            }
        } else {
            hadFlight = player.getAllowFlight();
            capturedEffects = captureDisabledEffects(player);
        }
        PlayerProgress fresh = new PlayerProgress(course.getName(), PlayerProgress.START, hadFlight, 0L, capturedEffects);
        fresh.startSession(System.currentTimeMillis());
        progress.put(player.getUniqueId(), fresh);
        applyRestrictions(player);
        persist(player.getUniqueId());
        showBossBar(player, course, fresh);
        Messages.send(player, "started", "parkour", course.getName());
    }

    private void handleCheckpoint(Player player, ParkourCourse course, int index) {
        PlayerProgress current = progress.get(player.getUniqueId());
        if (current == null || !current.getParkourName().equalsIgnoreCase(course.getName())) return;
        if (index != current.getCheckpointIndex() + 1) return;

        if (!current.isRunning()) {
            current.startSession(System.currentTimeMillis());
        }
        current.setCheckpointIndex(index);
        persist(player.getUniqueId());
        showBossBar(player, course, current);
        Messages.send(player, "checkpoint", "stage", String.valueOf(current.getStage()), "parkour", course.getName());
    }

    private void handleEnd(Player player, ParkourCourse course) {
        PlayerProgress current = progress.get(player.getUniqueId());
        if (current == null || !current.getParkourName().equalsIgnoreCase(course.getName())) return;
        int totalCheckpoints = course.getCheckpoints().size();
        if (totalCheckpoints > 0 && current.getCheckpointIndex() < totalCheckpoints - 1) {
            long now = System.currentTimeMillis();
            Long last = lastMissingCheckpointNotice.get(player.getUniqueId());
            if (last == null || now - last >= 2000L) {
                lastMissingCheckpointNotice.put(player.getUniqueId(), now);
                int reached = Math.max(0, current.getCheckpointIndex() + 1);
                player.sendMessage(org.bukkit.ChatColor.RED + "You must reach all checkpoints before finishing! (" + reached + "/" + totalCheckpoints + ")");
            }
            return;
        }

        long time = current.getElapsed(System.currentTimeMillis());
        progress.remove(player.getUniqueId());
        persist(player.getUniqueId());
        restoreAbilities(player, current);
        completeBossBar(player, course, time);
        recordTime(course, player, time);
        Messages.send(player, "completed", "parkour", course.getName(), "time", formatTime(time));

        for (String command : course.getEndCommands()) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), applyPlaceholders(player, course.getName(), command));
        }
    }

    private String applyPlaceholders(Player player, String parkourName, String text) {
        String result = text
                .replace("%player%", player.getName())
                .replace("%player_name%", player.getName())
                .replace("%uuid%", player.getUniqueId().toString())
                .replace("%parkour%", parkourName);

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            try {
                Class<?> papi = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
                result = (String) papi
                        .getMethod("setPlaceholders", org.bukkit.OfflinePlayer.class, String.class)
                        .invoke(null, player, result);
            } catch (Throwable ex) {
                plugin.getLogger().warn("Failed to apply PlaceholderAPI placeholders: " + ex.getMessage());
            }
        }
        return result;
    }

    public void reset(Player player) {
        if (!isDoingParkour(player.getUniqueId())) {
            Messages.send(player, "not-in-parkour");
            return;
        }
        Boolean toStart = teleportToCheckpoint(player);
        if (toStart == null) {
            Messages.send(player, "not-in-parkour");
            return;
        }
        Messages.send(player, toStart ? "reset-start" : "reset");
    }

    public void resetToCheckpointSilently(Player player) {
        Bukkit.getScheduler().runTask(plugin.plugin, () -> {
            if (!isDoingParkour(player.getUniqueId())) return;
            teleportToCheckpoint(player);
        });
    }

    public void tick() {
        tickResetBlocks();
        tickBossBars();
    }

    private void tickResetBlocks() {
        if (resetBlocks.isEmpty() || progress.isEmpty()) return;
        for (UUID uuid : progress.keySet()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) checkResetBlock(player);
        }
    }

    private boolean bossBarEnabled() {
        return Configuration.getConfig().getBoolean("settings.bossbar.enabled", true);
    }

    private BossBar.Color bossBarColor() {
        try {
            return BossBar.Color.valueOf(
                    Configuration.getConfig().getString("settings.bossbar.color", "GREEN").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return BossBar.Color.GREEN;
        }
    }

    private float progressFraction(ParkourCourse course, PlayerProgress p) {
        int segments = course.getCheckpoints().size() + 1; // start -> cp... -> end
        float fraction = segments <= 0 ? 0f : (float) p.getStage() / segments;
        return Math.max(0f, Math.min(1f, fraction));
    }

    private Component bossBarTitle(ParkourCourse course, PlayerProgress p) {
        return Messages.get("bossbar", "parkour", course.getName(),
                "time", formatTime(p.getElapsed(System.currentTimeMillis())));
    }

    private void showBossBar(Player player, ParkourCourse course, PlayerProgress p) {
        if (!bossBarEnabled()) return;
        clearFadingBossBars(player);
        BossBar bar = bossBars.get(player.getUniqueId());
        if (bar == null) {
            bar = BossBar.bossBar(bossBarTitle(course, p), progressFraction(course, p),
                    bossBarColor(), BossBar.Overlay.PROGRESS);
            bossBars.put(player.getUniqueId(), bar);
        } else {
            bar.name(bossBarTitle(course, p));
            bar.progress(progressFraction(course, p));
        }
        player.showBossBar(bar);
    }

    private void clearFadingBossBars(Player player) {
        Set<BossBar> fading = fadingBossBars.remove(player.getUniqueId());
        if (fading != null) {
            for (BossBar bar : fading) {
                player.hideBossBar(bar);
            }
        }
    }

    private void removeBossBar(Player player) {
        clearFadingBossBars(player);
        BossBar bar = bossBars.remove(player.getUniqueId());
        if (bar != null) player.hideBossBar(bar);
    }

    private void completeBossBar(Player player, ParkourCourse course, long finalMillis) {
        clearFadingBossBars(player);
        BossBar bar = bossBars.remove(player.getUniqueId());
        if (bar == null) return;
        bar.name(Messages.get("bossbar", "parkour", course.getName(), "time", formatTime(finalMillis)));
        bar.progress(1.0f);
        UUID uuid = player.getUniqueId();
        fadingBossBars.computeIfAbsent(uuid, k -> new HashSet<>()).add(bar);
        Bukkit.getScheduler().runTaskLater(plugin.plugin, () -> {
            Set<BossBar> set = fadingBossBars.get(uuid);
            if (set != null) {
                set.remove(bar);
                if (set.isEmpty()) fadingBossBars.remove(uuid);
            }
            player.hideBossBar(bar);
        }, 40L);
    }

    private void tickBossBars() {
        if (bossBars.isEmpty()) return;
        for (Map.Entry<UUID, BossBar> entry : bossBars.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            PlayerProgress p = progress.get(entry.getKey());
            if (player == null || p == null) continue;
            ParkourCourse course = courses.get(p.getParkourName().toLowerCase(Locale.ROOT));
            if (course != null) entry.getValue().name(bossBarTitle(course, p));
        }
    }

    public void checkResetBlock(Player player) {
        if (resetBlocks.isEmpty() || !isDoingParkour(player.getUniqueId())) return;
        // isInWater() catches waterlogged/flowing cases the feet-block type check would miss.
        boolean inFailBlock = resetBlocks.contains(player.getLocation().getBlock().getType())
                || (resetBlocks.contains(Material.WATER) && player.isInWater());
        if (inFailBlock) {
            resetToCheckpointSilently(player);
        }
    }

    private Boolean teleportToCheckpoint(Player player) {
        PlayerProgress current = progress.get(player.getUniqueId());
        if (current == null) return null;
        ParkourCourse course = courses.get(current.getParkourName().toLowerCase(Locale.ROOT));
        if (course == null) {
            progress.remove(player.getUniqueId());
            persist(player.getUniqueId());
            restoreAbilities(player, current);
            removeBossBar(player);
            return null;
        }

        List<ParkourPoint> checkpoints = course.getCheckpoints();
        int index = current.getCheckpointIndex();
        boolean toStart = index < 0 || index >= checkpoints.size();
        ParkourPoint target = toStart ? course.getStart() : checkpoints.get(index);
        if (target == null) target = course.getStart();

        Location location = target == null ? null : target.toLocation();
        if (location == null) return null;

        player.setFallDistance(0f);
        UUID id = player.getUniqueId();
        internalTeleports.add(id);
        try {
            player.teleport(location);
        } finally {
            internalTeleports.remove(id);
        }
        applyRestrictions(player);
        return toStart;
    }

    public boolean isInternalTeleport(UUID uuid) {
        return internalTeleports.contains(uuid);
    }

    public void handleDeath(Player player) {
        PlayerProgress current = progress.remove(player.getUniqueId());
        if (current == null) return;
        persist(player.getUniqueId());
        removeBossBar(player);
        // Do NOT restore pre-death potions or flight after death.
    }

    public void stop(Player player) {
        PlayerProgress current = progress.remove(player.getUniqueId());
        if (current == null) {
            Messages.send(player, "not-in-parkour");
            return;
        }
        persist(player.getUniqueId());
        restoreAbilities(player, current);
        removeBossBar(player);
        Messages.send(player, "stopped");
    }

    public void reapplyRestrictions(Player player) {
        PlayerProgress current = progress.get(player.getUniqueId());
        if (current == null) return;
        for (PotionEffect effect : captureDisabledEffects(player)) {
            current.addSavedEffectIfAbsent(effect);
        }
        applyRestrictions(player);
        persist(player.getUniqueId());
        current.startSession(System.currentTimeMillis());
        ParkourCourse course = courses.get(current.getParkourName().toLowerCase(Locale.ROOT));
        if (course != null) showBossBar(player, course, current);
    }

    public void handleQuit(Player player) {
        lastMissingCheckpointNotice.remove(player.getUniqueId());
        PlayerProgress current = progress.get(player.getUniqueId());
        if (current == null) return;
        current.pauseSession(System.currentTimeMillis());
        persist(player.getUniqueId());
        removeBossBar(player);
    }

    public String formatTime(long millis) {
        long totalSeconds = millis / 1000;
        long hours = totalSeconds / 3600;
        long minutes = (totalSeconds % 3600) / 60;
        long seconds = totalSeconds % 60;
        long ms = millis % 1000;
        if (hours > 0) {
            return String.format("%d:%02d:%02d.%03d", hours, minutes, seconds, ms);
        }
        return String.format("%d:%02d.%03d", minutes, seconds, ms);
    }

    public void recordTime(ParkourCourse course, Player player, long timeMillis) {
        Map<UUID, LeaderboardEntry> records = course.getRecords();
        LeaderboardEntry existing = records.get(player.getUniqueId());
        if (existing != null && timeMillis >= existing.getTimeMillis()) return; // not a personal best

        records.put(player.getUniqueId(), new LeaderboardEntry(player.getUniqueId(), player.getName(), timeMillis));
        saveCourses();
        Messages.send(player, "personal-best", "player", player.getName(),
                "parkour", course.getName(), "time", formatTime(timeMillis));
    }

    public LeaderboardEntry getPersonalBest(ParkourCourse course, UUID uuid) {
        return course.getRecords().get(uuid);
    }

    public List<LeaderboardEntry> getTopTimes(ParkourCourse course, int limit) {
        List<LeaderboardEntry> sorted = new ArrayList<>(course.getRecords().values());
        sorted.sort(Comparator.comparingLong(LeaderboardEntry::getTimeMillis));
        return sorted.size() > limit ? sorted.subList(0, limit) : sorted;
    }

    private List<PotionEffect> captureDisabledEffects(Player player) {
        List<PotionEffect> captured = new ArrayList<>();
        for (PotionEffect effect : player.getActivePotionEffects()) {
            if (disabledPotionEffects.contains(effect.getType())) {
                captured.add(effect);
            }
        }
        return captured;
    }

    private void applyRestrictions(Player player) {
        player.setFlying(false);
        player.setAllowFlight(false);
        player.setGliding(false);
        for (PotionEffectType type : disabledPotionEffects) {
            if (player.hasPotionEffect(type)) {
                player.removePotionEffect(type);
            }
        }
    }

    private void restoreAbilities(Player player, PlayerProgress finished) {
        GameMode mode = player.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR) {
            player.setAllowFlight(true);
        } else if (finished.hadFlight()) {
            boolean hasFlightPerm = player.hasPermission("essentials.fly")
                    || player.hasPermission("ClaimFlight.fly")
                    || player.hasPermission("ClaimFlight.bypass")
                    || player.hasPermission("gpfly.bypass");
            if (hasFlightPerm && com.olziedev.claimflight.PerchClaimFlight.canPlayerFlyAt(player, player.getLocation())) {
                player.setAllowFlight(true);
            }
        }
        List<PotionEffect> toRestore = finished.getSavedEffects();
        if (!toRestore.isEmpty()) {
            UUID id = player.getUniqueId();
            restoringEffects.add(id);
            try {
                for (PotionEffect effect : toRestore) {
                    player.addPotionEffect(effect);
                }
            } finally {
                restoringEffects.remove(id);
            }
        }
    }

    public boolean isDisabledPotionEffect(PotionEffectType type) {
        return type != null && disabledPotionEffects.contains(type);
    }

    public boolean isRestoringEffects(UUID uuid) {
        return restoringEffects.contains(uuid);
    }

    public void suppressPlate(UUID uuid, String plateKey) {
        suppressedPlate.put(uuid, plateKey);
    }

    public boolean hasSuppressions() {
        return !suppressedPlate.isEmpty();
    }

    public void clearSuppression(UUID uuid) {
        suppressedPlate.remove(uuid);
    }

    public void clearSuppressionIfMoved(Player player) {
        String suppressed = suppressedPlate.get(player.getUniqueId());
        if (suppressed != null && !suppressed.equals(ParkourPoint.keyOf(player.getLocation().getBlock()))) {
            suppressedPlate.remove(player.getUniqueId());
        }
    }

    public boolean isDoingParkour(UUID uuid) {
        return progress.containsKey(uuid);
    }

    public boolean isBlockedCommand(String label) {
        return blockedCommands.contains(label.toLowerCase(Locale.ROOT));
    }

    public ParkourCourse getCourse(String name) {
        return courses.get(name.toLowerCase(Locale.ROOT));
    }

    public List<String> getCourseNames() {
        List<String> names = new ArrayList<>();
        for (ParkourCourse course : courses.values()) names.add(course.getName());
        return names;
    }

    public boolean createCourse(String name) {
        if (courses.containsKey(name.toLowerCase(Locale.ROOT))) return false;
        courses.put(name.toLowerCase(Locale.ROOT), new ParkourCourse(name));
        saveCourses();
        return true;
    }

    public String getConfirmWord() {
        return Configuration.getConfig().getString("settings.delete-confirm-word", "DELETE");
    }

    private long getConfirmWindowMs() {
        return Configuration.getConfig().getLong("settings.delete-confirm-seconds", 30) * 1000L;
    }

    public void requestDeletion(UUID uuid, String courseName) {
        pendingDeletions.put(uuid, new PendingDeletion(courseName, System.currentTimeMillis() + getConfirmWindowMs()));
    }

    public boolean handleDeletionConfirm(Player player, String message) {
        PendingDeletion pending = pendingDeletions.get(player.getUniqueId());
        if (pending == null) return false;
        if (System.currentTimeMillis() > pending.expiry) {
            pendingDeletions.remove(player.getUniqueId());
            return false;
        }
        if (!message.trim().equals(getConfirmWord())) return false;

        pendingDeletions.remove(player.getUniqueId());
        Bukkit.getScheduler().runTask(plugin.plugin, () -> {
            boolean deleted = deleteCourse(pending.courseName);
            player.sendMessage(Messages.prefixed(deleted ? "delete-success" : "delete-missing",
                    "parkour", pending.courseName));
        });
        return true;
    }

    public boolean deleteCourse(String name) {
        ParkourCourse removed = courses.remove(name.toLowerCase(Locale.ROOT));
        if (removed == null) return false;

        // Drop progress for anyone on this course so they aren't left restricted.
        for (UUID uuid : new ArrayList<>(progress.keySet())) {
            PlayerProgress p = progress.get(uuid);
            if (p == null || !p.getParkourName().equalsIgnoreCase(removed.getName())) continue;
            progress.remove(uuid);
            persist(uuid);
            Player online = Bukkit.getPlayer(uuid);
            if (online != null) {
                restoreAbilities(online, p);
                removeBossBar(online);
            }
        }

        saveCourses();
        return true;
    }

    public void setPoint(ParkourCourse course, ParkourType type, ParkourPoint point) {
        switch (type) {
            case START -> course.setStart(point);
            case END -> course.setEnd(point);
            case CHECKPOINT -> course.getCheckpoints().add(point);
        }
        saveCourses();
    }

    public boolean removePoint(ParkourCourse course, ParkourType type) {
        boolean removed;
        switch (type) {
            case START -> {
                removed = course.getStart() != null;
                course.setStart(null);
            }
            case END -> {
                removed = course.getEnd() != null;
                course.setEnd(null);
            }
            default -> {
                return false; // checkpoints are ambiguous without a specific plate
            }
        }
        if (removed) saveCourses();
        return removed;
    }

    public boolean removePoint(ParkourCourse course, ParkourType type, Block block) {
        String key = ParkourPoint.keyOf(block);
        boolean removed = false;
        switch (type) {
            case START -> {
                if (course.getStart() != null && course.getStart().key().equals(key)) {
                    course.setStart(null);
                    removed = true;
                }
            }
            case END -> {
                if (course.getEnd() != null && course.getEnd().key().equals(key)) {
                    course.setEnd(null);
                    removed = true;
                }
            }
            case CHECKPOINT -> removed = course.getCheckpoints().removeIf(p -> p.key().equals(key));
        }
        if (removed) saveCourses();
        return removed;
    }

    public void addEndCommand(ParkourCourse course, String command) {
        course.getEndCommands().add(command);
        saveCourses();
    }

    public boolean removeEndCommand(ParkourCourse course, int index) {
        List<String> commands = course.getEndCommands();
        if (index < 1 || index > commands.size()) return false;
        commands.remove(index - 1);
        saveCourses();
        return true;
    }

    public boolean reorderCheckpoint(ParkourCourse course, int from, int to) {
        List<ParkourPoint> checkpoints = course.getCheckpoints();
        if (from < 1 || from > checkpoints.size() || to < 1 || to > checkpoints.size()) return false;
        ParkourPoint moved = checkpoints.remove(from - 1);
        checkpoints.add(to - 1, moved);
        saveCourses();
        return true;
    }

    private static final class PendingDeletion {
        final String courseName;
        final long expiry;

        PendingDeletion(String courseName, long expiry) {
            this.courseName = courseName;
            this.expiry = expiry;
        }
    }
}
