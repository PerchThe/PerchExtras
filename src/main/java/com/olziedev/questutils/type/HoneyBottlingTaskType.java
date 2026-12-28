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
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Beehive;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

public final class HoneyBottlingTaskType extends BukkitTaskType {

    private final BukkitQuestsPlugin plugin;
    private final Set<BlockKey> pendingChecks = new HashSet<>();

    public HoneyBottlingTaskType(BukkitQuestsPlugin plugin) {
        super("honeybottling", "<built-in>", "Collect honey from beehives or bee nests using bottles.");
        this.plugin = plugin;
        super.addConfigValidator(TaskUtils.useRequiredConfigValidator(this, "amount"));
        super.addConfigValidator(TaskUtils.useIntegerConfigValidator(this, "amount"));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND && event.getHand() != EquipmentSlot.OFF_HAND) {
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        Player player = event.getPlayer();
        if (player.hasMetadata("NPC")) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null) {
            return;
        }
        Material type = block.getType();
        if (type != Material.BEEHIVE && type != Material.BEE_NEST) {
            return;
        }
        ItemStack item = event.getItem();
        if (item == null || item.getType() != Material.GLASS_BOTTLE) {
            return;
        }
        BlockData blockData = block.getBlockData();
        if (!(blockData instanceof Beehive beehive)) {
            return;
        }
        int beforeLevel = beehive.getHoneyLevel();
        if (beforeLevel < beehive.getMaximumHoneyLevel()) {
            return;
        }
        BlockKey key = BlockKey.of(block);
        if (!this.pendingChecks.add(key)) {
            return;
        }
        Location blockLoc = block.getLocation();
        // Verify on the next tick that honey was actually drained from the hive.
        Bukkit.getScheduler().runTask(this.plugin, () -> {
            this.pendingChecks.remove(key);
            if (!player.isOnline()) {
                return;
            }
            World world = blockLoc.getWorld();
            if (world == null || !world.isChunkLoaded(blockLoc.getBlockX() >> 4, blockLoc.getBlockZ() >> 4)) {
                return;
            }
            Block currentBlock = world.getBlockAt(blockLoc);
            Material currentType = currentBlock.getType();
            if (currentType != Material.BEEHIVE && currentType != Material.BEE_NEST) {
                return;
            }
            BlockData afterData = currentBlock.getBlockData();
            if (!(afterData instanceof Beehive afterBeehive)) {
                return;
            }
            if (afterBeehive.getHoneyLevel() >= beforeLevel) {
                return;
            }
            QPlayer qPlayer = this.plugin.getPlayerManager().getPlayer(player.getUniqueId());
            if (qPlayer == null) {
                return;
            }
            for (TaskUtils.PendingTask pendingTask : TaskUtils.getApplicableTasks(player, qPlayer, this, TaskConstraintSet.ALL)) {
                Quest quest = pendingTask.quest();
                Task task = pendingTask.task();
                TaskProgress taskProgress = pendingTask.taskProgress();
                super.debug("Player harvested honey", quest.getId(), task.getId(), player.getUniqueId());
                int progress = TaskUtils.incrementIntegerTaskProgress(taskProgress, 1);
                int amount = (Integer) task.getConfigValue("amount");
                if (progress >= amount) {
                    super.debug("Marking task as complete", quest.getId(), task.getId(), player.getUniqueId());
                    taskProgress.setCompleted(true);
                }
                TaskUtils.sendTrackAdvancement(player, quest, task, pendingTask, amount);
            }
        });
    }

    private record BlockKey(UUID worldId, int x, int y, int z) {
        static BlockKey of(Block block) {
            return new BlockKey(block.getWorld().getUID(), block.getX(), block.getY(), block.getZ());
        }
    }
}
