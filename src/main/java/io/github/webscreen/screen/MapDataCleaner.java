package io.github.webscreen.screen;

import org.bukkit.World;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * WebScreen maps are ephemeral: the map item IDs exist in memory for the
 * lifetime of the server process, but their MapItemSavedData must not be
 * written to world/data/map_&lt;id&gt;.dat.
 *
 * Paper 1.21.11 stores every map in the overworld DimensionDataStorage. We
 * remove the cache entry and the .dat file after creating a map, and remove
 * it again on screen deletion. This uses the server's Mojang-mapped internals
 * by reflection so the plugin still compiles against the Paper API only.
 */
public final class MapDataCleaner {

    private static final String MAP_ID_CLASS = "net.minecraft.world.level.saveddata.maps.MapId";
    private static final String MAP_DATA_CLASS = "net.minecraft.world.level.saveddata.maps.MapItemSavedData";

    private MapDataCleaner() {
    }

    public static boolean makeEphemeral(World world, int mapId, Logger logger) {
        return delete(world, mapId, logger);
    }

    public static boolean delete(World world, int mapId, Logger logger) {
        if (world == null || mapId < 0) {
            return false;
        }
        try {
            Object serverLevel = world.getClass().getMethod("getHandle").invoke(world);
            Object server = serverLevel.getClass().getMethod("getServer").invoke(serverLevel);
            Object overworld = server.getClass().getMethod("overworld").invoke(server);
            Object dataStorage = overworld.getClass().getMethod("getDataStorage").invoke(overworld);

            Class<?> mapIdClass = Class.forName(MAP_ID_CLASS);
            Object nativeMapId = mapIdClass.getConstructor(int.class).newInstance(mapId);
            Class<?> mapDataClass = Class.forName(MAP_DATA_CLASS);
            Object type = mapDataClass.getMethod("type", mapIdClass).invoke(null, nativeMapId);

            Field cacheField = dataStorage.getClass().getField("cache");
            Object cacheObject = cacheField.get(dataStorage);
            if (cacheObject instanceof Map<?, ?> cache) {
                cache.remove(type);
            }

            Object overworldBukkit = overworld.getClass().getMethod("getWorld").invoke(overworld);
            if (overworldBukkit instanceof World overworldWorld) {
                Path dataDirectory = overworldWorld.getWorldFolder().toPath().resolve("data");
                Files.deleteIfExists(dataDirectory.resolve("map_" + mapId + ".dat"));
            } else {
                Path dataDirectory = world.getWorldFolder().toPath().resolve("data");
                Files.deleteIfExists(dataDirectory.resolve("map_" + mapId + ".dat"));
            }
            return true;
        } catch (Throwable throwable) {
            if (logger != null) {
                logger.log(Level.WARNING, "无法清理 WebScreen 地图数据 map_" + mapId + ".dat（服务端内部结构可能已变化）", throwable);
            }
            return false;
        }
    }

    /**
     * Best-effort removal of an already loaded map from the DataStorage cache.
     * Kept separate for diagnostics/tests.
     */
    public static boolean evictCache(World world, int mapId, Logger logger) {
        try {
            Object serverLevel = world.getClass().getMethod("getHandle").invoke(world);
            Object server = serverLevel.getClass().getMethod("getServer").invoke(serverLevel);
            Object overworld = server.getClass().getMethod("overworld").invoke(server);
            Object dataStorage = overworld.getClass().getMethod("getDataStorage").invoke(overworld);
            Class<?> mapIdClass = Class.forName(MAP_ID_CLASS);
            Object nativeMapId = mapIdClass.getConstructor(int.class).newInstance(mapId);
            Class<?> mapDataClass = Class.forName(MAP_DATA_CLASS);
            Object type = mapDataClass.getMethod("type", mapIdClass).invoke(null, nativeMapId);
            Field cacheField = dataStorage.getClass().getField("cache");
            Object cacheObject = cacheField.get(dataStorage);
            if (cacheObject instanceof Map<?, ?> cache) {
                cache.remove(type);
            }
            return true;
        } catch (Throwable throwable) {
            if (logger != null) {
                logger.log(Level.FINE, "无法从 DataStorage 缓存移除地图 " + mapId, throwable);
            }
            return false;
        }
    }
}
