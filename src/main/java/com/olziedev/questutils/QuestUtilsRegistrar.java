package com.olziedev.questutils;

import com.leonardobishop.quests.bukkit.BukkitQuestsPlugin;
import com.leonardobishop.quests.bukkit.tasktype.BukkitTaskType;
import com.leonardobishop.quests.bukkit.tasktype.BukkitTaskTypeManager;
import com.leonardobishop.quests.common.plugin.Quests;
import com.olziedev.questutils.type.ChatTaskType;
import com.olziedev.questutils.type.DisguiseKillTaskType;
import com.olziedev.questutils.type.DyingTaskType;
import com.olziedev.questutils.type.EntityInteractionTaskType;
import com.olziedev.questutils.type.HoneyBottlingTaskType;
import com.olziedev.questutils.type.PistonPushingTaskType;
import org.bukkit.Bukkit;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;

final class QuestUtilsRegistrar {

    private static final List<BukkitTaskType> REGISTERED = new ArrayList<>();

    private QuestUtilsRegistrar() {
    }

    static void registerAll(QuestUtils module) {
        Plugin raw = Bukkit.getPluginManager().getPlugin("Quests");
        if (!(raw instanceof BukkitQuestsPlugin questsPlugin)) {
            module.getLogger().warn("Quests plugin is not an instance of BukkitQuestsPlugin; skipping task type registration.");
            return;
        }
        BukkitTaskTypeManager taskTypeManager = (BukkitTaskTypeManager) ((Quests) questsPlugin).getTaskTypeManager();
        if (taskTypeManager == null || !taskTypeManager.areRegistrationsOpen()) {
            module.getLogger().warn("Quests task type registrations are closed; cannot register QuestUtils task types.");
            return;
        }
        REGISTERED.clear();
        List<BukkitTaskType> types = List.of(
                new ChatTaskType(questsPlugin),
                new EntityInteractionTaskType(questsPlugin),
                new HoneyBottlingTaskType(questsPlugin),
                new DisguiseKillTaskType(questsPlugin),
                new DyingTaskType(questsPlugin),
                new PistonPushingTaskType(questsPlugin)
        );
        for (BukkitTaskType type : types) {
            taskTypeManager.registerTaskType(type);
            REGISTERED.add(type);
        }
        module.getLogger().info("Registered " + REGISTERED.size() + " Evergreen QuestUtils task types with Quests.");
    }

    static void unregisterAll(QuestUtils module) {
        if (REGISTERED.isEmpty()) return;
        int count = 0;
        for (BukkitTaskType type : REGISTERED) {
            try {
                HandlerList.unregisterAll(type);
                count++;
            } catch (Throwable ignored) {
            }
        }
        REGISTERED.clear();
        if (count > 0) {
            module.getLogger().info("Unregistered " + count + " Evergreen QuestUtils listener(s) cleanly.");
        }
    }
}
