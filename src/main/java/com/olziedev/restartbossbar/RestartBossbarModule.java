package com.olziedev.restartbossbar;

import com.olziedev.spotextras.api.SpotPlugin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Manages:
 * 1. Calm, completely silent Evergreen-green bossbar countdown during the final 60s before restarts.
 * 2. Full /admin startrestart <time> & /admin cancelrestart lifecycle (chat milestones + silent bossbar + clean shutdown).
 * 3. Automatic hook for Bloom's scheduled MyCommand restart commands.
 */
public class RestartBossbarModule extends SpotPlugin implements Listener {

    private static final int DEFAULT_FINAL_WINDOW_SEC = 60;
    private static final int[] CHAT_MILESTONES_SEC = {
            3600, 1800, 900, 600, 300, 180, 120, 60, 30, 10, 5, 4, 3, 2, 1
    };

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .build();

    private static volatile RestartBossbarModule activeInstance;

    private BossBar activeBar;
    private BukkitTask delayedStartTask;
    private BukkitTask tickTask;
    private long endTimeMs;
    private long totalDurationMs;
    private int lastChimedSecond = -1;

    // Active /admin startrestart state
    private boolean restartScheduled = false;
    private long scheduledRestartAtMs = 0L;
    private final List<BukkitTask> scheduledRestartTasks = new ArrayList<>();

    public static RestartBossbarModule getActiveInstance() {
        return activeInstance;
    }

    @Override
    public String getName() {
        return "RestartBossbar";
    }

    @Override
    public void onEnable() {
        activeInstance = this;
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
    }

    @Override
    public void onDisable() {
        if (activeInstance == this) {
            activeInstance = null;
        }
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
                cancelBarOnly();
                player.sendMessage(color("&8» &#48ab76Restart countdown bossbar hidden."));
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

        if (lower.startsWith("/serverrestartannouncement5minbefore")
                || lower.startsWith("/restartcountdown")) {
            handleRestartCommand(raw.substring(1));
        }
    }

    // -------------------------------------------------------------------------
    // /admin startrestart <time> & /admin cancelrestart
    // -------------------------------------------------------------------------

    public boolean isRestartScheduled() {
        return restartScheduled;
    }

    public int getRemainingRestartSeconds() {
        if (!restartScheduled) return 0;
        long rem = Math.max(0L, scheduledRestartAtMs - System.currentTimeMillis());
        return (int) Math.ceil(rem / 1000.0);
    }

    public void startScheduledRestart(int totalSeconds, String initiator) {
        cancelAll();
        this.restartScheduled = true;
        this.scheduledRestartAtMs = System.currentTimeMillis() + (totalSeconds * 1000L);

        // Immediate announcement
        broadcastRestartMessage(formatHumanDuration(totalSeconds));

        // Schedule intermediate chat milestones strictly below totalSeconds
        for (int milestone : CHAT_MILESTONES_SEC) {
            if (milestone < totalSeconds) {
                long delayTicks = (long) (totalSeconds - milestone) * 20L;
                final int secLeft = milestone;
                scheduledRestartTasks.add(Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                    if (!restartScheduled) return;
                    broadcastRestartMessage(formatHumanDuration(secLeft));
                }, delayTicks));
            }
        }

        // Silent bossbar during final 60s (or immediately if totalSeconds <= 60)
        if (totalSeconds <= DEFAULT_FINAL_WINDOW_SEC) {
            startCountdown(totalSeconds);
        } else {
            long bossbarDelayTicks = (long) (totalSeconds - DEFAULT_FINAL_WINDOW_SEC) * 20L;
            delayedStartTask = Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
                delayedStartTask = null;
                if (restartScheduled) {
                    startCountdown(DEFAULT_FINAL_WINDOW_SEC);
                }
            }, bossbarDelayTicks);
        }

        // Clean shutdown at t=0 (Pterodactyl automatically restarts the container cleanly)
        scheduledRestartTasks.add(Bukkit.getScheduler().runTaskLater(this.plugin, () -> {
            if (!restartScheduled) return;
            showRestartingNow();
            Bukkit.broadcast(Component.empty());
            Bukkit.broadcast(color("&cSERVER &8| &7Restarting now... See you shortly!"));
            Bukkit.broadcast(Component.empty());
            getLogger().info("[Restart] Executing scheduled restart initiated by " + initiator + ".");
            Bukkit.getScheduler().runTaskLater(this.plugin, Bukkit::shutdown, 20L);
        }, (long) totalSeconds * 20L));
    }

    public boolean cancelScheduledRestart(String initiator) {
        if (!restartScheduled && activeBar == null && delayedStartTask == null) {
            return false;
        }
        boolean wasRealRestart = this.restartScheduled;
        cancelAll();
        if (wasRealRestart) {
            Bukkit.broadcast(Component.empty());
            Bukkit.broadcast(color("&cSERVER &8| &7The scheduled server restart has been &#48ab76cancelled&7."));
            Bukkit.broadcast(Component.empty());
            getLogger().info("[Restart] Scheduled restart cancelled by " + initiator + ".");
        }
        return true;
    }

    private static void broadcastRestartMessage(String timeText) {
        boolean spaced = !timeText.endsWith("seconds") || timeText.equals("30 seconds") || timeText.equals("10 seconds") || timeText.equals("5 seconds") || timeText.equals("1 second");
        if (spaced) Bukkit.broadcast(Component.empty());
        Bukkit.broadcast(color("&cSERVER &8| &7Evergreen will be restarting in &f" + timeText + "&7!"));
        if (spaced) Bukkit.broadcast(Component.empty());
    }

    public static String formatHumanDuration(int totalSeconds) {
        if (totalSeconds >= 3600 && totalSeconds % 3600 == 0) {
            int h = totalSeconds / 3600;
            return h == 1 ? "1 hour" : h + " hours";
        }
        if (totalSeconds >= 60 && totalSeconds % 60 == 0) {
            int m = totalSeconds / 60;
            return m == 1 ? "1 minute" : m + " minutes";
        }
        if (totalSeconds >= 60) {
            int m = totalSeconds / 60;
            int s = totalSeconds % 60;
            return m + "m " + s + "s";
        }
        return totalSeconds == 1 ? "1 second" : totalSeconds + " seconds";
    }

    // -------------------------------------------------------------------------
    // Bloom Scheduled Command Hook & Bossbar Lifecycle
    // -------------------------------------------------------------------------

    private void handleRestartCommand(String rawCommand) {
        if (rawCommand == null || rawCommand.isBlank()) return;
        String cmd = rawCommand.trim();
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        String[] parts = cmd.split("\\s+");
        if (parts.length == 0) return;
        String name = parts[0].toLowerCase(Locale.ROOT);

        if (name.equals("serverrestartannouncement5minbefore")) {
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
        this.endTimeMs = now + (secondsRemaining * 1000L);
        if (this.totalDurationMs < secondsRemaining * 1000L) {
            this.totalDurationMs = secondsRemaining * 1000L;
        }
        updateBarVisuals();
    }

    public void startCountdown(int seconds) {
        cancelBarOnly();
        long now = System.currentTimeMillis();
        this.totalDurationMs = Math.max(1000L, seconds * 1000L);
        this.endTimeMs = now + this.totalDurationMs;

        this.activeBar = BossBar.bossBar(
                formatBarTitle(seconds),
                1.0f,
                BossBar.Color.GREEN,
                BossBar.Overlay.PROGRESS
        );
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showBossBar(activeBar);
        }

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
                    BossBar.Color.YELLOW,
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
            if (!restartScheduled) {
                Bukkit.getScheduler().runTaskLater(this.plugin, this::cancelBarOnly, 300L);
            }
            return;
        }

        int sec = (int) Math.ceil(remainingMs / 1000.0);
        float progress = Math.max(0.0f, Math.min(1.0f, (float) remainingMs / (float) totalDurationMs));

        activeBar.name(formatBarTitle(sec));
        activeBar.progress(progress);
        activeBar.color(sec <= 10 ? BossBar.Color.YELLOW : BossBar.Color.GREEN);

        // Soft, clean celesta/bell chimes in the final 5 seconds (distinct from TP amethyst chime)
        if (sec >= 1 && sec <= 5 && sec != lastChimedSecond) {
            lastChimedSecond = sec;
            float pitch = switch (sec) {
                case 5 -> 0.79f;
                case 4 -> 0.89f;
                case 3 -> 1.00f;
                case 2 -> 1.19f;
                case 1 -> 1.33f;
                default -> 1.00f;
            };
            for (Player p : Bukkit.getOnlinePlayers()) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.22f, pitch);
            }
        }
    }

    private Component formatBarTitle(int sec) {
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

    public void cancelBarOnly() {
        cancelDelayedStart();
        lastChimedSecond = -1;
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

    public void cancelAll() {
        this.restartScheduled = false;
        this.scheduledRestartAtMs = 0L;
        for (BukkitTask t : scheduledRestartTasks) {
            try { t.cancel(); } catch (Throwable ignored) {}
        }
        scheduledRestartTasks.clear();
        cancelBarOnly();
    }

    private static Component color(String raw) {
        return raw == null || raw.isEmpty() ? Component.empty() : LEGACY.deserialize(raw);
    }
}
