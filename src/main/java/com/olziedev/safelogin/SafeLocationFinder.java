package com.olziedev.safelogin;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;

public class SafeLocationFinder {

    private final FileConfiguration config;

    public SafeLocationFinder(FileConfiguration config) {
        this.config = config;
    }

    public boolean isInDanger(Player player, Location loc) {
        World world = loc.getWorld();
        if (world == null) {
            return false;
        }

        boolean checkSuffocation = config.getBoolean("hazards.suffocation", true);
        boolean checkLava = config.getBoolean("hazards.lava", true);
        boolean checkFire = config.getBoolean("hazards.fire", true);
        boolean checkFallOrVoid = config.getBoolean("hazards.fall-or-void", true);
        double fallThreshold = config.getDouble("hazards.fall-distance-threshold", 8.0);

        Block feet = loc.getBlock();
        Block head = loc.clone().add(0, 1, 0).getBlock();
        Block eye = player.getEyeLocation().getBlock();

        if (checkSuffocation) {
            if (isSolidSuffocating(feet) || isSolidSuffocating(head) || isSolidSuffocating(eye)
                    || isBoundingBoxSuffocating(loc, player)) {
                return true;
            }
        }

        if (checkLava) {
            if (isLava(feet) || isLava(head) || isLava(eye)) {
                return true;
            }
        }

        if (checkFire) {
            if (player.getFireTicks() > 0 || isFire(feet) || isFire(head)) {
                return true;
            }
        }

        if (checkFallOrVoid) {
            if (loc.getY() < world.getMinHeight()) {
                return true;
            }
            if (player.getFallDistance() >= fallThreshold && !feet.isSolid()) {
                return true;
            }
            if (!player.isFlying() && !player.getAllowFlight() && !isSafeSupport(feet)) {
                int maxDrop = Math.max(1, (int) Math.ceil(fallThreshold));
                int startY = loc.getBlockY() - 1;
                int minY = world.getMinHeight();
                boolean foundSafeLanding = false;
                for (int dy = 0; dy <= maxDrop; dy++) {
                    int checkY = startY - dy;
                    if (checkY < minY) {
                        return true;
                    }
                    Block below = world.getBlockAt(loc.getBlockX(), checkY, loc.getBlockZ());
                    if (isLava(below) || isFire(below)) {
                        return true;
                    }
                    if (isSafeSupport(below)) {
                        foundSafeLanding = true;
                        break;
                    }
                }
                if (!foundSafeLanding) {
                    return true;
                }
            }
        }

        return false;
    }

    private boolean isSafeSupport(Block block) {
        Material type = block.getType();
        if (type == Material.WATER || type == Material.COBWEB || type == Material.LADDER
                || type == Material.VINE || type == Material.TWISTING_VINES || type == Material.WEEPING_VINES
                || type == Material.SCAFFOLDING || type == Material.POWDER_SNOW) {
            return true;
        }
        return type.isSolid() && !block.isPassable();
    }

    public Location getConfiguredSpawnLocation(World fallbackWorld) {
        String configuredWorldName = config.getString("spawn-target.world", "");
        World targetWorld = fallbackWorld;

        if (configuredWorldName != null && !configuredWorldName.isBlank()) {
            World resolved = Bukkit.getWorld(configuredWorldName);
            if (resolved != null) {
                targetWorld = resolved;
            }
        }

        if (targetWorld == null) {
            return null;
        }

        double x = config.getDouble("spawn-target.x", 6.5);
        double y = config.getDouble("spawn-target.y", 97.0);
        double z = config.getDouble("spawn-target.z", -229.5);
        float yaw = (float) config.getDouble("spawn-target.yaw", 0.0);
        float pitch = (float) config.getDouble("spawn-target.pitch", 0.0);

        return new Location(targetWorld, x, y, z, yaw, pitch);
    }

    /**
     * Strict suffocation check safe to run in any world (including Nest) to catch players
     * dropped underground when a deleted resource world falls back to the main overworld.
     */
    public boolean isBuriedInSolidBlocks(Player player, Location loc) {
        if (loc == null || loc.getWorld() == null) return false;
        Block feet = loc.getBlock();
        Block head = loc.clone().add(0, 1, 0).getBlock();
        Block eye = player.getEyeLocation().getBlock();
        return isStrictSolidBlock(feet) && (isStrictSolidBlock(head) || isStrictSolidBlock(eye));
    }

    private boolean isBoundingBoxSuffocating(Location loc, Player player) {
        World world = loc.getWorld();
        if (world == null) return false;
        double[] offsets = {-0.28, 0.28};
        double[] yOffsets = {0.1, 1.0, Math.max(1.2, player.getEyeHeight())};
        for (double dx : offsets) {
            for (double dz : offsets) {
                for (double dy : yOffsets) {
                    Block b = world.getBlockAt(
                            (int) Math.floor(loc.getX() + dx),
                            (int) Math.floor(loc.getY() + dy),
                            (int) Math.floor(loc.getZ() + dz)
                    );
                    if (isSolidSuffocating(b)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean isStrictSolidBlock(Block block) {
        Material type = block.getType();
        return type.isSolid() && type.isOccluding() && !block.isPassable();
    }

    private boolean isSolidSuffocating(Block block) {
        Material type = block.getType();
        if (type == Material.POWDER_SNOW || type == Material.MUD || type == Material.SOUL_SAND) {
            return true;
        }
        return type.isSolid() && type.isOccluding() && !block.isPassable();
    }

    private boolean isLava(Block block) {
        return block.getType() == Material.LAVA;
    }

    private boolean isFire(Block block) {
        Material type = block.getType();
        return type == Material.FIRE || type == Material.SOUL_FIRE;
    }
}