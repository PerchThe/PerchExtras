package com.olziedev.perchpatches;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.permissions.Permissible;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Workaround for upstream mcMMO bug where Herbalism Green Thumb fails to replant
 * Torchflowers and Pitcher Pods/Crops (missing cases + Ageable check in HerbalismManager).
 * Hooks into live mcMMO permissions, config toggles, Green Terra state, RNG, and rank
 * via cached reflection so behavior matches native mcMMO Green Thumb 1:1 without forking mcMMO.
 */
public class GreenThumbCropFix implements Listener {

    private final Plugin plugin;
    private final Set<String> pendingReplants = ConcurrentHashMap.newKeySet();

    private volatile boolean mcMmoInitialized = false;
    private volatile boolean mcMmoAvailable = false;

    private Field mcMmoPluginField;
    private Method getGeneralConfigMethod;
    private Method isGreenThumbReplantableCropMethod;
    private Method permissionsGreenThumbPlantMethod;
    private Method userManagerGetPlayerMethod;
    private Method getAbilityModeMethod;
    private Method isSkillRngSuccessfulMethod;
    private Method rankUtilsGetRankMethod;
    private Method rankUtilsGetHighestRankMethod;
    private Object greenTerraEnum;
    private Object greenThumbEnum;

    public GreenThumbCropFix(Plugin plugin) {
        this.plugin = plugin;
    }

    private boolean ensureMcMmoHook() {
        if (mcMmoInitialized) return mcMmoAvailable;
        synchronized (this) {
            if (mcMmoInitialized) return mcMmoAvailable;
            try {
                if (Bukkit.getPluginManager().getPlugin("mcMMO") == null) {
                    mcMmoAvailable = false;
                    mcMmoInitialized = true;
                    return false;
                }
                Class<?> mcMmoClass = Class.forName("com.gmail.nossr50.mcMMO");
                Class<?> permissionsClass = Class.forName("com.gmail.nossr50.util.Permissions");
                Class<?> userManagerClass = Class.forName("com.gmail.nossr50.util.player.UserManager");
                Class<?> mcMmoPlayerClass = Class.forName("com.gmail.nossr50.datatypes.player.McMMOPlayer");
                Class<?> superAbilityClass = Class.forName("com.gmail.nossr50.datatypes.skills.SuperAbilityType");
                Class<?> subSkillClass = Class.forName("com.gmail.nossr50.datatypes.skills.SubSkillType");
                Class<?> probUtilClass = Class.forName("com.gmail.nossr50.util.random.ProbabilityUtil");
                Class<?> rankUtilsClass = Class.forName("com.gmail.nossr50.util.skills.RankUtils");

                mcMmoPluginField = mcMmoClass.getField("p");
                getGeneralConfigMethod = mcMmoClass.getMethod("getGeneralConfig");
                Object generalConfig = getGeneralConfigMethod.invoke(mcMmoPluginField.get(null));
                isGreenThumbReplantableCropMethod = generalConfig.getClass().getMethod("isGreenThumbReplantableCrop", Material.class);

                permissionsGreenThumbPlantMethod = permissionsClass.getMethod("greenThumbPlant", Permissible.class, Material.class);
                userManagerGetPlayerMethod = userManagerClass.getMethod("getPlayer", Player.class);
                getAbilityModeMethod = mcMmoPlayerClass.getMethod("getAbilityMode", superAbilityClass);
                isSkillRngSuccessfulMethod = probUtilClass.getMethod("isSkillRNGSuccessful", subSkillClass, mcMmoPlayerClass);
                rankUtilsGetRankMethod = rankUtilsClass.getMethod("getRank", Player.class, subSkillClass);
                rankUtilsGetHighestRankMethod = rankUtilsClass.getMethod("getHighestRank", subSkillClass);

                @SuppressWarnings({"unchecked", "rawtypes"})
                Object gt = Enum.valueOf((Class<? extends Enum>) superAbilityClass, "GREEN_TERRA");
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object gth = Enum.valueOf((Class<? extends Enum>) subSkillClass, "HERBALISM_GREEN_THUMB");
                greenTerraEnum = gt;
                greenThumbEnum = gth;

                mcMmoAvailable = true;
            } catch (Throwable t) {
                plugin.getLogger().warning("[PerchPatches] Could not hook mcMMO for GreenThumbCropFix: " + t.getMessage());
                mcMmoAvailable = false;
            }
            mcMmoInitialized = true;
            return mcMmoAvailable;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCropBreak(BlockBreakEvent event) {
        Block broken = event.getBlock();
        Material type = broken.getType();
        if (type != Material.TORCHFLOWER
                && type != Material.TORCHFLOWER_CROP
                && type != Material.PITCHER_CROP
                && type != Material.PITCHER_PLANT) {
            return;
        }

        Player player = event.getPlayer();
        if (player.isSneaking() || player.getGameMode() == GameMode.CREATIVE) return;

        ItemStack mainHand = player.getInventory().getItemInMainHand();
        if (mainHand == null || !mainHand.getType().name().endsWith("_HOE")) return;

        // Resolve the bottom block for 2-block tall pitcher plants/crops
        Block baseBlock = broken;
        BlockData data = broken.getBlockData();
        if ((type == Material.PITCHER_CROP || type == Material.PITCHER_PLANT)
                && data instanceof Bisected bisected
                && bisected.getHalf() == Bisected.Half.TOP) {
            baseBlock = broken.getRelative(BlockFace.DOWN);
        }

        // Only replant crops actually growing on farmland (never decorative flowers on grass/dirt!)
        if (baseBlock.getRelative(BlockFace.DOWN).getType() != Material.FARMLAND) return;

        if (!ensureMcMmoHook()) return;

        boolean isTorchflower = (type == Material.TORCHFLOWER || type == Material.TORCHFLOWER_CROP);
        Material seedMaterial = isTorchflower ? Material.TORCHFLOWER_SEEDS : Material.PITCHER_POD;
        Material replantBlockType = isTorchflower ? Material.TORCHFLOWER_CROP : Material.PITCHER_CROP;

        boolean mature;
        if (type == Material.TORCHFLOWER || type == Material.PITCHER_PLANT) {
            mature = true;
        } else if (data instanceof Ageable ageable) {
            mature = ageable.getAge() >= ageable.getMaximumAge();
        } else {
            mature = false;
        }

        // Check mcMMO permission, config toggle, RNG, Green Terra, and rank
        boolean greenTerra;
        int stage;
        try {
            if (!Boolean.TRUE.equals(permissionsGreenThumbPlantMethod.invoke(null, player, type))) {
                return;
            }
            Object mcMmoInstance = mcMmoPluginField.get(null);
            Object generalConfig = getGeneralConfigMethod.invoke(mcMmoInstance);
            if (!Boolean.TRUE.equals(isGreenThumbReplantableCropMethod.invoke(generalConfig, type))) {
                return;
            }
            Object mmoPlayer = userManagerGetPlayerMethod.invoke(null, player);
            if (mmoPlayer == null) return;

            greenTerra = Boolean.TRUE.equals(getAbilityModeMethod.invoke(mmoPlayer, greenTerraEnum));
            if (!greenTerra && !Boolean.TRUE.equals(isSkillRngSuccessfulMethod.invoke(null, greenThumbEnum, mmoPlayer))) {
                return;
            }

            int rank = ((Number) rankUtilsGetRankMethod.invoke(null, player, greenThumbEnum)).intValue();
            int highestRank = ((Number) rankUtilsGetHighestRankMethod.invoke(null, greenThumbEnum)).intValue();
            stage = greenTerra ? Math.min(highestRank, rank + 1) : rank;
        } catch (Throwable t) {
            return;
        }

        if (!hasSeedIncludingOffhand(player.getInventory(), seedMaterial)) return;

        // Calculate safe replanted age:
        // - TORCHFLOWER_CROP has ages 0..1 (mature flower is separate block TORCHFLOWER): cap at 1
        // - PITCHER_CROP has ages 0..4 where 0..2 are 1-block tall and 3..4 are 2-block tall: cap at 2
        int finalAge;
        if (!mature) {
            finalAge = 0;
        } else if (isTorchflower) {
            finalAge = (greenTerra || stage >= 2) ? 1 : 0;
        } else {
            if (greenTerra || stage > 2) {
                finalAge = 2;
            } else if (stage == 2) {
                finalAge = 1;
            } else {
                finalAge = 0;
            }
        }

        Location baseLoc = baseBlock.getLocation();
        String posKey = baseLoc.getWorld().getName() + ":" + baseLoc.getBlockX() + ":" + baseLoc.getBlockY() + ":" + baseLoc.getBlockZ();
        if (!pendingReplants.add(posKey)) return;

        final int targetAge = finalAge;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try {
                if (!player.isOnline()) return;
                Block target = baseLoc.getBlock();
                if (!target.getType().isAir()) return;
                if (target.getRelative(BlockFace.DOWN).getType() != Material.FARMLAND) return;
                if (!consumeOneSeedIncludingOffhand(player.getInventory(), seedMaterial)) return;

                BlockData newData = Bukkit.createBlockData(replantBlockType);
                if (newData instanceof Ageable ageable) {
                    ageable.setAge(Math.max(0, Math.min(targetAge, ageable.getMaximumAge())));
                }
                if (newData instanceof Bisected bisected) {
                    bisected.setHalf(Bisected.Half.BOTTOM);
                }
                target.setBlockData(newData, true);
                player.playSound(target.getLocation(), Sound.ITEM_CROP_PLANT, 1.0f, 1.0f);
            } finally {
                pendingReplants.remove(posKey);
            }
        }, 1L);
    }

    private boolean hasSeedIncludingOffhand(PlayerInventory inv, Material seed) {
        if (inv.contains(seed, 1)) return true;
        ItemStack offhand = inv.getItemInOffHand();
        return offhand != null && offhand.getType() == seed && offhand.getAmount() >= 1;
    }

    private boolean consumeOneSeedIncludingOffhand(PlayerInventory inv, Material seed) {
        ItemStack[] storage = inv.getStorageContents();
        for (int i = 0; i < storage.length; i++) {
            ItemStack stack = storage[i];
            if (stack != null && stack.getType() == seed && stack.getAmount() >= 1) {
                if (stack.getAmount() == 1) {
                    storage[i] = null;
                } else {
                    stack.setAmount(stack.getAmount() - 1);
                }
                inv.setStorageContents(storage);
                return true;
            }
        }
        ItemStack offhand = inv.getItemInOffHand();
        if (offhand != null && offhand.getType() == seed && offhand.getAmount() >= 1) {
            if (offhand.getAmount() == 1) {
                inv.setItemInOffHand(null);
            } else {
                offhand.setAmount(offhand.getAmount() - 1);
            }
            return true;
        }
        return false;
    }
}
