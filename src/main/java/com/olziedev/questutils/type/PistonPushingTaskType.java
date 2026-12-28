package com.olziedev.questutils.type;

import com.leonardobishop.quests.bukkit.BukkitQuestsPlugin;
import com.leonardobishop.quests.bukkit.tasktype.BukkitTaskType;
import com.leonardobishop.quests.bukkit.util.TaskUtils;
import com.leonardobishop.quests.bukkit.util.constraint.TaskConstraintSet;
import com.leonardobishop.quests.common.player.QPlayer;
import com.leonardobishop.quests.common.player.questprogressfile.TaskProgress;
import com.leonardobishop.quests.common.quest.Quest;
import com.leonardobishop.quests.common.quest.Task;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class PistonPushingTaskType extends BukkitTaskType {

    private static final long ACTION_WINDOW_MILLIS = 2000L;
    private static final int DEFAULT_TRIGGER_RADIUS = 32;

    private final BukkitQuestsPlugin plugin;
    private final Map<UUID, RecentAction> recentActions = new HashMap<>();

    public PistonPushingTaskType(BukkitQuestsPlugin plugin) {
        super("pistonpushing", "<built-in>", "Activate a piston which pushes a configured number of blocks.");
        this.plugin = plugin;
        super.addConfigValidator(TaskUtils.useIntegerConfigValidator(this, "amount"));
        super.addConfigValidator(TaskUtils.useRequiredConfigValidator(this, "blocks"));
        super.addConfigValidator(TaskUtils.useIntegerConfigValidator(this, "blocks"));
        super.addConfigValidator(TaskUtils.useIntegerConfigValidator(this, "trigger-radius"));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        Block clicked = event.getClickedBlock();
        if (clicked == null) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_BLOCK && action != Action.PHYSICAL) {
            return;
        }
        if (action == Action.RIGHT_CLICK_BLOCK && event.getHand() != null && event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (this.isInteractiveRedstoneControl(clicked.getType())) {
            this.rememberAction(event.getPlayer(), clicked.getLocation());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Block block = event.getBlockPlaced();
        if (this.isRedstoneComponent(block.getType()) || this.isPiston(block.getType())) {
            this.rememberAction(event.getPlayer(), block.getLocation());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Material type = block.getType();
        if (this.isRedstoneComponent(type) || this.isPiston(type)) {
            this.rememberAction(event.getPlayer(), block.getLocation());
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        this.recentActions.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        int movedBlocks = event.getBlocks().size();
        if (movedBlocks <= 0) {
            return;
        }
        this.processActivation(event.getBlock(), movedBlocks);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (!event.isSticky()) {
            return;
        }
        int movedBlocks = event.getBlocks().size();
        if (movedBlocks <= 0) {
            return;
        }
        this.processActivation(event.getBlock(), movedBlocks);
    }

    private void processActivation(Block piston, int affectedBlocks) {
        Player player = this.findMostLikelyActor(piston);
        if (player == null || player.hasMetadata("NPC")) {
            return;
        }
        QPlayer qPlayer = this.plugin.getPlayerManager().getPlayer(player.getUniqueId());
        if (qPlayer == null) {
            return;
        }
        RecentAction action = this.recentActions.get(player.getUniqueId());
        if (action == null) {
            return;
        }
        for (TaskUtils.PendingTask pendingTask : TaskUtils.getApplicableTasks(player, qPlayer, this, TaskConstraintSet.ALL)) {
            Quest quest = pendingTask.quest();
            Task task = pendingTask.task();
            TaskProgress taskProgress = pendingTask.taskProgress();
            super.debug("Player moved " + affectedBlocks + " blocks with a piston", quest.getId(), task.getId(), player.getUniqueId());
            Integer requiredBlocks = (Integer) task.getConfigValue("blocks");
            Integer configuredAmount = (Integer) task.getConfigValue("amount");
            Integer configuredRadius = (Integer) task.getConfigValue("trigger-radius");
            int amount = configuredAmount == null ? 1 : configuredAmount;
            int triggerRadius = configuredRadius == null ? DEFAULT_TRIGGER_RADIUS : configuredRadius;
            if (requiredBlocks == null || requiredBlocks <= 0 || amount <= 0 || triggerRadius <= 0) {
                super.debug("Invalid piston task values, continuing...", quest.getId(), task.getId(), player.getUniqueId());
                continue;
            }
            if (action.distanceSquared(piston.getLocation()) > (double) triggerRadius * (double) triggerRadius) {
                super.debug("Player action was too far from the piston, continuing...", quest.getId(), task.getId(), player.getUniqueId());
                continue;
            }
            if (affectedBlocks != requiredBlocks) {
                super.debug("Piston block count does not match, continuing...", quest.getId(), task.getId(), player.getUniqueId());
                continue;
            }
            int progress = TaskUtils.incrementIntegerTaskProgress(taskProgress);
            super.debug("Incrementing task progress (now " + progress + ")", quest.getId(), task.getId(), player.getUniqueId());
            if (progress >= amount) {
                super.debug("Marking task as complete", quest.getId(), task.getId(), player.getUniqueId());
                taskProgress.setCompleted(true);
            }
            TaskUtils.sendTrackAdvancement(player, quest, task, pendingTask, amount);
        }
    }

    private Player findMostLikelyActor(Block piston) {
        long cutoff = System.currentTimeMillis() - ACTION_WINDOW_MILLIS;
        UUID worldId = piston.getWorld().getUID();
        Player bestPlayer = null;
        double bestDistanceSquared = Double.MAX_VALUE;
        this.recentActions.entrySet().removeIf(entry -> entry.getValue().timestampMillis < cutoff);
        for (Map.Entry<UUID, RecentAction> entry : this.recentActions.entrySet()) {
            RecentAction action = entry.getValue();
            if (!action.worldId.equals(worldId)) {
                continue;
            }
            Player candidate = Bukkit.getPlayer(entry.getKey());
            if (candidate == null || !candidate.isOnline()) {
                continue;
            }
            double distanceSquared = action.distanceSquared(piston.getLocation());
            if (distanceSquared < bestDistanceSquared) {
                bestDistanceSquared = distanceSquared;
                bestPlayer = candidate;
            }
        }
        return bestPlayer;
    }

    private void rememberAction(Player player, Location location) {
        World world = location.getWorld();
        if (world == null) {
            return;
        }
        this.recentActions.put(player.getUniqueId(), new RecentAction(world.getUID(), location.getX(), location.getY(), location.getZ(), System.currentTimeMillis()));
    }

    private boolean isPiston(Material material) {
        return material == Material.PISTON || material == Material.STICKY_PISTON;
    }

    private boolean isInteractiveRedstoneControl(Material material) {
        String name = material.name();
        return name.equals("LEVER") || name.endsWith("_BUTTON") || name.endsWith("_PRESSURE_PLATE") || name.equals("TRIPWIRE");
    }

    private boolean isRedstoneComponent(Material material) {
        String name = material.name();
        return this.isInteractiveRedstoneControl(material)
                || name.equals("REDSTONE")
                || name.equals("REDSTONE_WIRE")
                || name.equals("REDSTONE_BLOCK")
                || name.contains("REDSTONE_TORCH")
                || name.contains("REPEATER")
                || name.contains("COMPARATOR")
                || name.equals("OBSERVER")
                || name.equals("TRIPWIRE_HOOK")
                || name.equals("DAYLIGHT_DETECTOR")
                || name.equals("TARGET");
    }

    private record RecentAction(UUID worldId, double x, double y, double z, long timestampMillis) {
        double distanceSquared(Location other) {
            double dx = this.x - other.getX();
            double dy = this.y - other.getY();
            double dz = this.z - other.getZ();
            return dx * dx + dy * dy + dz * dz;
        }
    }
}
