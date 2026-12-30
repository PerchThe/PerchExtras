package com.olziedev.restartbossbar;

import com.olziedev.spotextras.api.SpotPlugin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.Locale;

/**
 * Displays a calm, completely silent Evergreen-green bossbar countdown during the final 60 seconds
 * before scheduled or manual server restarts.
 * Automatically hooks Bloom's scheduled MyCommand restart commands AND supports /restartbar <seconds|cancel>.
 */
public class RestartBossbarModule extends SpotPlugin implements Listener {

    private static final int DEFAULT_FINAL_WINDOW_SEC = 60;
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private BossBar activeBar;
    private BukkitTask delayedStartTask;
    private BukkitTask tickTask;
    private long endTimeMs;
    private long totalDurationMs;

    @Override
    public String getName() {
        return "RestartBossbar";
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        HandlerList.unregisterAll(this);
        cancelAll();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (activeBar != null) {
            event.getPlayer().showBossBar(activeBar);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onServerCommand(ServerCommandEvent event) {
        handleRestartCommand(event.getCommand());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage().trim();
        String lower = raw.toLowerCase(Locale.ROOT);
        Player player = event.getPlayer();

        if (lower.equals("/restartbar") || lower.startsWith("/restartbar ")) {
            if (!player.isOp() && !player.hasPermission("evergreen.admin") && !player.hasPermission("perchextras.survey.admin")) {
                return;
            }
            event.setCancelled(true);
            String[] parts = raw.split("\\s+");
            if (parts.length < 2) {
                player.sendMessage(color("&8» &fUsage: &#7db597/restartbar <seconds|cancel>"));
                return;
            }
            if (parts[1].equalsIgnoreCase("cancel") || parts[1].equalsIgnoreCase("stop") || parts[1].equalsIgnoreCase("off")) {
                cancelAll();
                player.sendMessage(color("&8» &#48ab76Restart countdown bossbar cancelled."));
                return;
            }
            try {
                int sec = Integer.parseInt(parts[1]);
                if (sec <= 0 || sec > 3600) {
                    player.sendMessage(color("&8» &cSeconds must be between 1 and 3600."));
                    return;
                }
                startCountdown(sec);
                player.sendMessage(color("&8» &#48ab76Started silent restart bossbar for &f" + sec + "s&7."));
            } catch (NumberFormatException e) {
                player.sendMessage(color("&8» &cInvalid number of seconds."));
            }
            return;
        }

        // Also mirror if an admin manually runs the restart countdown commands
        if (lower.startsWith("/serverrestartannouncement5minbefore")
                || lower.startsWith("/restartcountdown")) {
            handleRestartCommand(raw.substring(1));
        }
    }

    private void handleRestartCommand(String rawCommand) {
        if (rawCommand == null || rawCommand.isBlank()) return;
        String cmd = rawCommand.trim();
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        String[] parts = cmd.split("\\s+");
        if (parts.length == 0) return;
        String name = parts[0].toLowerCase(Locale.ROOT);

        if (name.equals("serverrestartannouncement5minbefore")) {
            // Schedule the 60s final bossbar to appear 240s later (with 60s remaining before restart)
            cancelDelayedStart();
            delayedStartTask = Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                delayedStartTask = null;
                startCountdown(DEFAULT_FINAL_WINDOW_SEC);
            }, (300L - DEFAULT_FINAL_WINDOW_SEC) * 20L);
            return;
        }

        if (name.equals("restartcountdownnow")) {
            Bukkit.getScheduler().runTask(this.plugin, this::showRestartingNow);
            return;
        }

        if (name.equals("restartcountdownblankboth")
                || name.equals("restartcountdownblankup")
                || name.equals("restartcountdown")) {
            if (parts.length >= 2) {
                try {
                    int sec = Integer.parseInt(parts[1]);
                    if (sec > 0 && sec <= 300) {
                        Bukkit.getScheduler().runTask(this.plugin, () -> syncOrStartCountdown(sec));
                    }
                } catch (NumberFormatException ignored) {}
            }
        }
    }

    private void syncOrStartCountdown(int secondsRemaining) {
        cancelDelayedStart();
        long now = System.currentTimeMillis();
        if (activeBar == null) {
            startCountdown(secondsRemaining);
            return;
        }
        // Keep existing totalDurationMs for smooth progress bar; just sync endTimeMs to exact schedule
        this.endTimeMs = now + (secondsRemaining * 1000L);
        if (this.totalDurationMs < secondsRemaining * 1000L) {
            this.totalDurationMs = secondsRemaining * 1000L;
        }
        updateBarVisuals();
    }

    public void startCountdown(int seconds) {
        cancelAll();
        long now = System.currentTimeMillis();
        this.totalDurationMs = Math.max(1000L, seconds * 1000L);
        this.endTimeMs = now + this.totalDurationMs;

        this.activeBar = BossBar.bossBar(
                formatTitle(seconds),
                1.0f,
                BossBar.Color.GREEN,
                BossBar.Overlay.PROGRESS
        );
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showBossBar(activeBar);
        }

        // Update every 5 ticks (0.25s) for smooth progress bar movement, completely silent
        this.tickTask = Bukkit.getScheduler().runTaskTimer(this.plugin, this::updateBarVisuals, 5L, 5L);
    }

    private void showRestartingNow() {
        cancelDelayedStart();
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        if (activeBar == null) {
            activeBar = BossBar.bossBar(
                    color("&8• &#48ab76Restarting now... See you shortly! &8•"),
                    0.0f,
                    BossBar.Color.GREEN,
                    BossBar.Overlay.PROGRESS
            );
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.showBossBar(activeBar);
            }
        } else {
            activeBar.name(color("&8• &#48ab76Restarting now... See you shortly! &8•"));
            activeBar.progress(0.0f);
            activeBar.color(BossBar.Color.YELLOW);
        }
    }

    private void updateBarVisuals() {
        if (activeBar == null) return;
        long remainingMs = Math.max(0L, endTimeMs - System.currentTimeMillis());
        if (remainingMs <= 0L) {
            showRestartingNow();
            // Auto-hide after 15s if this was a manual test (not an actual power restart)
            Bukkit.getScheduler().runTaskLater(this.plugin, this::cancelAll, 300L);
            return;
        }

        int sec = (int) Math.ceil(remainingMs / 1000.0);
        float progress = Math.max(0.0f, Math.min(1.0f, (float) remainingMs / (float) totalDurationMs));

        activeBar.name(formatTitle(sec));
        activeBar.progress(progress);
        activeBar.color(sec <= 10 ? BossBar.Color.YELLOW : BossBar.Color.GREEN);
    }

    private Component formatTitle(int sec) {
        String timeStr;
        if (sec >= 60) {
            int m = sec / 60;
            int s = sec % 60;
            timeStr = s == 0 ? m + "m" : m + "m " + s + "s";
        } else {
            timeStr = sec + "s";
        }
        String accent = sec <= 10 ? "&#FFE2A6" : "&#7db597";
        return color("&8• &#48ab76Evergreen is restarting in " + accent + timeStr + " &8•");
    }

    private void cancelDelayedStart() {
        if (delayedStartTask != null) {
            delayedStartTask.cancel();
            delayedStartTask = null;
        }
    }

    private void cancelAll() {
        cancelDelayedStart();
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        if (activeBar != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.hideBossBar(activeBar);
            }
            activeBar = null;
        }
    }

    private static Component color(String raw) {
        return raw == null || raw.isEmpty() ? Component.empty() : LEGACY.deserialize(raw);
    }
}
