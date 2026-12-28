package com.olziedev.questutils.type;

import com.google.common.collect.HashBasedTable;
import com.google.common.collect.Table;
import com.leonardobishop.quests.bukkit.BukkitQuestsPlugin;
import com.leonardobishop.quests.bukkit.item.QuestItem;
import com.leonardobishop.quests.bukkit.tasktype.BukkitTaskType;
import com.leonardobishop.quests.bukkit.util.TaskUtils;
import com.leonardobishop.quests.bukkit.util.constraint.TaskConstraintSet;
import com.leonardobishop.quests.common.player.QPlayer;
import com.leonardobishop.quests.common.player.questprogressfile.TaskProgress;
import com.leonardobishop.quests.common.quest.Quest;
import com.leonardobishop.quests.common.quest.Task;
import org.bukkit.Material;
import org.bukkit.entity.Animals;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.inventory.ItemStack;

public final class DisguiseKillTaskType extends BukkitTaskType {

    private final BukkitQuestsPlugin plugin;
    private final Table<String, String, QuestItem> fixedQuestItemCache = HashBasedTable.create();

    public DisguiseKillTaskType(BukkitQuestsPlugin plugin) {
        super("disguisekill", "<built-in>", "Kill mobs while wearing their head.");
        this.plugin = plugin;
        super.addConfigValidator(TaskUtils.useRequiredConfigValidator(this, "amount"));
        super.addConfigValidator(TaskUtils.useIntegerConfigValidator(this, "amount"));
        super.addConfigValidator(TaskUtils.useEntityListConfigValidator(this, "mob", "mobs"));
        super.addConfigValidator(TaskUtils.useSpawnReasonListConfigValidator(this, "spawn-reason", "spawn-reasons"));
        super.addConfigValidator(TaskUtils.useBooleanConfigValidator(this, "hostile"));
        super.addConfigValidator(TaskUtils.useItemStackConfigValidator(this, "item"));
        super.addConfigValidator(TaskUtils.useIntegerConfigValidator(this, "data"));
        super.addConfigValidator(TaskUtils.useBooleanConfigValidator(this, "exact-match"));
        super.addConfigValidator(TaskUtils.useEnumConfigValidator(this, TaskUtils.StringMatchMode.class, "name-match-mode", "name-match-modes", false));
    }

    @Override
    public void onReady() {
        this.fixedQuestItemCache.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        LivingEntity entity = event.getEntity();
        Player killer = entity.getKiller();
        Player player;
        if (killer != null) {
            player = killer;
        } else {
            EntityDamageEvent damageEvent = entity.getLastDamageCause();
            player = this.plugin.getVersionSpecificHandler().getDamager(damageEvent);
        }
        this.handle(player, entity, 1);
    }

    private void handle(Player player, LivingEntity entity, int eventAmount) {
        if (player == null || player.hasMetadata("NPC")) {
            return;
        }
        if (entity instanceof Player victim) {
            if (victim.hasMetadata("NPC") || victim.getUniqueId().equals(player.getUniqueId())) {
                return;
            }
        }
        QPlayer qPlayer = this.plugin.getPlayerManager().getPlayer(player.getUniqueId());
        if (qPlayer == null) {
            return;
        }
        ItemStack item = this.plugin.getVersionSpecificHandler().getItemInMainHand(player);
        String customName = entity.getCustomName();
        for (TaskUtils.PendingTask pendingTask : TaskUtils.getApplicableTasks(player, qPlayer, this, TaskConstraintSet.ALL)) {
            Quest quest = pendingTask.quest();
            Task task = pendingTask.task();
            TaskProgress taskProgress = pendingTask.taskProgress();
            super.debug("Player killed " + entity.getType(), quest.getId(), task.getId(), player.getUniqueId());
            if (task.hasConfigKey("hostile")) {
                boolean hostile = TaskUtils.getConfigBoolean(task, "hostile");
                if ((!hostile && !(entity instanceof Animals)) || (hostile && !(entity instanceof Monster))) {
                    continue;
                }
            }
            if (!TaskUtils.matchEntity(this, pendingTask, entity, player.getUniqueId())
                    || !TaskUtils.matchSpawnReason(this, pendingTask, entity, player.getUniqueId())
                    || !TaskUtils.matchString(this, pendingTask, customName, player.getUniqueId(), "name", "names", true, "name-match-mode", false)) {
                continue;
            }
            ItemStack helmet = player.getInventory().getHelmet();
            if (!this.matchesDisguise(entity, helmet)) {
                super.debug("Player not wearing correct mob head", quest.getId(), task.getId(), player.getUniqueId());
                continue;
            }
            if (task.hasConfigKey("item")) {
                if (item == null) {
                    continue;
                }
                QuestItem qi = this.fixedQuestItemCache.get(quest.getId(), task.getId());
                if (qi == null) {
                    qi = TaskUtils.getConfigQuestItem(task, "item", "data");
                    this.fixedQuestItemCache.put(quest.getId(), task.getId(), qi);
                }
                boolean exactMatch = TaskUtils.getConfigBoolean(task, "exact-match", true);
                if (!qi.compareItemStack(item, exactMatch)) {
                    continue;
                }
            }
            int progress = TaskUtils.incrementIntegerTaskProgress(taskProgress, eventAmount);
            int amount = (Integer) task.getConfigValue("amount");
            if (progress >= amount) {
                taskProgress.setCompleted(true);
            }
            TaskUtils.sendTrackAdvancement(player, quest, task, pendingTask, amount);
        }
    }

    private boolean matchesDisguise(LivingEntity entity, ItemStack helmet) {
        if (helmet == null) {
            return false;
        }
        Material type = helmet.getType();
        return switch (entity.getType()) {
            case CREEPER -> type == Material.CREEPER_HEAD;
            case ZOMBIE -> type == Material.ZOMBIE_HEAD;
            case SKELETON -> type == Material.SKELETON_SKULL;
            case WITHER_SKELETON, WITHER -> type == Material.WITHER_SKELETON_SKULL;
            case ENDER_DRAGON -> type == Material.DRAGON_HEAD;
            case PIGLIN -> type == Material.PIGLIN_HEAD;
            case PLAYER -> type == Material.PLAYER_HEAD;
            default -> false;
        };
    }
}
