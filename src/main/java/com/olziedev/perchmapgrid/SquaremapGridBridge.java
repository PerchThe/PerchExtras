package com.olziedev.perchmapgrid;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import xyz.jpenilla.squaremap.api.BukkitAdapter;
import xyz.jpenilla.squaremap.api.Key;
import xyz.jpenilla.squaremap.api.Point;
import xyz.jpenilla.squaremap.api.SimpleLayerProvider;
import xyz.jpenilla.squaremap.api.Squaremap;
import xyz.jpenilla.squaremap.api.SquaremapProvider;
import xyz.jpenilla.squaremap.api.marker.Marker;
import xyz.jpenilla.squaremap.api.marker.MarkerOptions;
import xyz.jpenilla.squaremap.api.marker.Polyline;

import java.awt.Color;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Isolated Squaremap API bridge so PerchExtras can safely boot even if squaremap is not installed.
 */
final class SquaremapGridBridge {

    private static final int MAP_OFFSET = -64;

    private final PerchMapGrid module;
    private final Map<String, Key> registeredLayers = new HashMap<>();

    SquaremapGridBridge(PerchMapGrid module) {
        this.module = module;
    }

    void registerGridLayers(YamlConfiguration config) {
        Squaremap api = SquaremapProvider.get();
        int scale = Math.max(0, Math.min(4, config.getInt("map-scale", 4)));
        int mapSize = 128 << scale;
        for (World world : Bukkit.getWorlds()) {
            api.getWorldIfEnabled(BukkitAdapter.worldIdentifier(world)).ifPresent(mapWorld -> {
                SimpleLayerProvider provider = SimpleLayerProvider.builder(config.getString("layer.label", "Map Grid"))
                        .showControls(true)
                        .defaultHidden(config.getBoolean("layer.default-hidden", false))
                        .layerPriority(config.getInt("layer.priority", 20))
                        .zIndex(config.getInt("layer.z-index", 250))
                        .build();
                Bounds bounds = getBounds(config, world);
                if (!addGrid(config, provider, bounds, mapSize, world.getName())) {
                    return;
                }
                String safeWorldName = sanitizeKeyPart(world.getName().toLowerCase(Locale.ROOT));
                Key layerKey = Key.key("perchmapgrid_grid_" + safeWorldName);
                mapWorld.layerRegistry().register(layerKey, provider);
                registeredLayers.put(world.getName(), layerKey);
                module.getLogger().info("Registered map grid for " + world.getName() + " using " + mapSize + "x" + mapSize + " map cells.");
            });
        }
    }

    void removeGridLayers() {
        Squaremap api = SquaremapProvider.get();
        for (World world : Bukkit.getWorlds()) {
            Key layerKey = registeredLayers.remove(world.getName());
            if (layerKey == null) {
                String safeWorldName = sanitizeKeyPart(world.getName().toLowerCase(Locale.ROOT));
                layerKey = Key.key("perchmapgrid_grid_" + safeWorldName);
            }
            Key finalLayerKey = layerKey;
            api.getWorldIfEnabled(BukkitAdapter.worldIdentifier(world)).ifPresent(mapWorld -> {
                try {
                    mapWorld.layerRegistry().unregister(finalLayerKey);
                } catch (IllegalArgumentException ignored) {
                }
            });
        }
        registeredLayers.clear();
    }

    private boolean addGrid(YamlConfiguration config, SimpleLayerProvider provider, Bounds bounds, int mapSize, String worldName) {
        int minGridX = firstGridLine(bounds.minX(), mapSize);
        int maxGridX = lastGridLine(bounds.maxX(), mapSize);
        int minGridZ = firstGridLine(bounds.minZ(), mapSize);
        int maxGridZ = lastGridLine(bounds.maxZ(), mapSize);
        int verticalLines = (maxGridX - minGridX) / mapSize + 1;
        int horizontalLines = (maxGridZ - minGridZ) / mapSize + 1;
        int maxLinesPerAxis = config.getInt("max-lines-per-axis", 200);
        if (verticalLines > maxLinesPerAxis || horizontalLines > maxLinesPerAxis) {
            module.getLogger().warn("Skipping grid for " + worldName + ": too many lines. Vertical=" + verticalLines
                    + ", horizontal=" + horizontalLines + ", max per axis=" + maxLinesPerAxis
                    + ". Increase map-scale or reduce bounds.");
            return false;
        }
        int verticalIndex = 0;
        for (int x = minGridX; x <= maxGridX; x += mapSize) {
            Polyline line = Marker.polyline(new Point[]{Point.of(x, bounds.minZ()), Point.of(x, bounds.maxZ())});
            style(config, line);
            provider.addMarker(Key.key("perchmapgrid_v_" + verticalIndex++), line);
        }
        int horizontalIndex = 0;
        for (int z = minGridZ; z <= maxGridZ; z += mapSize) {
            Polyline line = Marker.polyline(new Point[]{Point.of(bounds.minX(), z), Point.of(bounds.maxX(), z)});
            style(config, line);
            provider.addMarker(Key.key("perchmapgrid_h_" + horizontalIndex++), line);
        }
        return true;
    }

    private void style(YamlConfiguration config, Marker marker) {
        String color = config.getString("line-color", "#ffffff");
        double opacity = config.getDouble("line-opacity", 0.45);
        int weight = config.getInt("line-weight", 2);
        MarkerOptions options = MarkerOptions.builder()
                .strokeColor(parseColor(color))
                .strokeOpacity(opacity)
                .strokeWeight(weight)
                .build();
        marker.markerOptions(options);
    }

    private Color parseColor(String hex) {
        if (hex == null || hex.isBlank()) {
            return Color.WHITE;
        }
        if (hex.startsWith("#")) {
            hex = hex.substring(1);
        }
        try {
            return new Color(Integer.parseInt(hex, 16));
        } catch (NumberFormatException exception) {
            module.getLogger().warn("Invalid line-color in config.yml: " + hex + ". Using white instead.");
            return Color.WHITE;
        }
    }

    private int firstGridLine(int min, int mapSize) {
        return Math.floorDiv(min - MAP_OFFSET, mapSize) * mapSize + MAP_OFFSET;
    }

    private int lastGridLine(int max, int mapSize) {
        return Math.floorDiv(max - MAP_OFFSET, mapSize) * mapSize + MAP_OFFSET;
    }

    private Bounds getBounds(YamlConfiguration config, World world) {
        String path = "worlds." + world.getName();
        if (config.isConfigurationSection(path)) {
            return new Bounds(
                    config.getInt(path + ".min-x", -2500),
                    config.getInt(path + ".max-x", 2500),
                    config.getInt(path + ".min-z", -2500),
                    config.getInt(path + ".max-z", 2500)
            );
        }
        return new Bounds(
                config.getInt("default-bounds.min-x", -2500),
                config.getInt("default-bounds.max-x", 2500),
                config.getInt("default-bounds.min-z", -2500),
                config.getInt("default-bounds.max-z", 2500)
        );
    }

    private String sanitizeKeyPart(String input) {
        return input.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    private record Bounds(int minX, int maxX, int minZ, int maxZ) {}
}
