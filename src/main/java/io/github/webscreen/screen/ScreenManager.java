package io.github.webscreen.screen;

import io.github.webscreen.WebScreenPlugin;
import io.github.webscreen.browser.BrowserService;
import io.github.webscreen.browser.UrlPolicy;
import io.github.webscreen.config.PluginConfig;
import io.github.webscreen.render.FrameEncoder;
import io.github.webscreen.render.MapPaletteLUT;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class ScreenManager {

    private final WebScreenPlugin plugin;
    private final PluginConfig config;
    private final BrowserService browser;
    private final FrameEncoder encoder;
    private final MapPaletteLUT palette;
    private final UrlPolicy urlPolicy;
    private final File screensFile;
    private final Map<String, WebScreen> screens = new LinkedHashMap<>();

    public ScreenManager(WebScreenPlugin plugin, PluginConfig config, BrowserService browser,
                         FrameEncoder encoder, MapPaletteLUT palette) {
        this.plugin = plugin;
        this.config = config;
        this.browser = browser;
        this.encoder = encoder;
        this.palette = palette;
        this.urlPolicy = new UrlPolicy(config);
        this.screensFile = new File(plugin.getDataFolder(), "screens.yml");
    }

    public void load() {
        if (!screensFile.isFile()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(screensFile);
        ConfigurationSection root = yaml.getConfigurationSection("screens");
        if (root == null) {
            return;
        }

        for (String key : root.getKeys(false)) {
            ConfigurationSection section = root.getConfigurationSection(key);
            if (section == null) {
                continue;
            }
            try {
                String name = key.toLowerCase(Locale.ROOT);
                String worldName = section.getString("world");
                World world = worldName == null ? null : Bukkit.getWorld(worldName);
                if (world == null) {
                    plugin.getLogger().warning("屏幕 " + name + " 的世界不存在，已跳过: " + worldName);
                    continue;
                }

                int x = section.getInt("x");
                int y = section.getInt("y");
                int z = section.getInt("z");
                BlockFace facing;
                try {
                    facing = BlockFace.valueOf(section.getString("facing", "SOUTH").toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    plugin.getLogger().warning("屏幕 " + name + " 的朝向无效，已跳过");
                    continue;
                }
                if (!ScreenGeometry.isVertical(facing)) {
                    plugin.getLogger().warning("屏幕 " + name + " 不是竖直墙面，已跳过");
                    continue;
                }

                int width = section.getInt("width", config.defaultWidth);
                int height = section.getInt("height", config.defaultHeight);
                if (width < 1 || height < 1 || width > config.maxWidth || height > config.maxHeight) {
                    plugin.getLogger().warning("屏幕 " + name + " 的尺寸超出配置，已跳过");
                    continue;
                }

                String url = section.getString("url", "");
                List<Integer> mapIds = section.getIntegerList("map-ids");
                List<UUID> frameIds = new ArrayList<>();
                for (String raw : section.getStringList("frame-ids")) {
                    try {
                        frameIds.add(UUID.fromString(raw));
                    } catch (IllegalArgumentException ignored) {
                        frameIds.add(null);
                    }
                }

                Block anchor = world.getBlockAt(x, y, z);
                WebScreen screen = new WebScreen(plugin, this, name, url, world, anchor, facing,
                        width, height, mapIds, frameIds);
                screens.put(name, screen);
                screen.load();
            } catch (Throwable throwable) {
                plugin.getLogger().warning("加载屏幕 " + key + " 失败: " + throwable.getMessage());
            }
        }
        plugin.getLogger().info("已加载 " + screens.size() + " 个 WebScreen 屏幕");
    }

    public WebScreen create(Player creator, String rawName, String rawUrl, int width, int height,
                            Block anchor, BlockFace facing) {
        String name = rawName.toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z0-9_-]{1,32}")) {
            throw new IllegalArgumentException("屏幕名称只能包含字母、数字、下划线和短横线，长度 1-32");
        }
        if (screens.containsKey(name)) {
            throw new IllegalArgumentException("屏幕名称已存在: " + name);
        }
        if (screens.size() >= config.maxScreens) {
            throw new IllegalArgumentException("已达到最大屏幕数量: " + config.maxScreens);
        }
        if (width < 1 || width > config.maxWidth || height < 1 || height > config.maxHeight) {
            throw new IllegalArgumentException("尺寸必须在 1-" + config.maxWidth + " x 1-" + config.maxHeight + " 之间");
        }
        if (!ScreenGeometry.isVertical(facing)) {
            throw new IllegalArgumentException("只支持在竖直墙面上创建屏幕");
        }

        URI uri = urlPolicy.normalize(rawUrl);
        validatePlacement(anchor, facing, width, height);

        WebScreen screen = new WebScreen(plugin, this, name, uri.toString(), anchor.getWorld(), anchor, facing,
                width, height, List.of(), List.of());
        screen.load();
        if (screen.status() == WebScreen.Status.ERROR) {
            screen.remove();
            throw new IllegalStateException(screen.detail());
        }
        screens.put(name, screen);
        save();
        return screen;
    }

    public void validatePlacement(Block anchor, BlockFace facing, int width, int height) {
        World world = anchor.getWorld();
        BlockFace right = ScreenGeometry.rightOf(facing);
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                Block backing = anchor.getRelative(right, col).getRelative(BlockFace.UP, row);
                if (!backing.getType().isSolid()) {
                    throw new IllegalArgumentException("墙面不连续：第 " + (col + 1) + "," + (row + 1)
                            + " 格背面不是完整固体方块 (" + backing.getType() + ")");
                }
                Block air = ScreenGeometry.blockAt(anchor, facing, right, col, row);
                if (!air.getType().isAir()) {
                    throw new IllegalArgumentException("第 " + (col + 1) + "," + (row + 1)
                            + " 格前方不是空气 (" + air.getType() + ")");
                }
                if (air.getY() < world.getMinHeight() || air.getY() >= world.getMaxHeight()) {
                    throw new IllegalArgumentException("屏幕超出世界高度限制");
                }
                Location center = air.getLocation().add(0.5, 0.5, 0.5);
                if (!world.getWorldBorder().isInside(center)) {
                    throw new IllegalArgumentException("屏幕超出世界边界");
                }
                Collection<Entity> entities = world.getNearbyEntities(air.getBoundingBox().expand(0.05));
                if (!entities.isEmpty()) {
                    throw new IllegalArgumentException("第 " + (col + 1) + "," + (row + 1)
                            + " 格前方有实体，无法放置物品展示框");
                }
            }
        }
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        ConfigurationSection root = yaml.createSection("screens");
        for (WebScreen screen : screens.values()) {
            ConfigurationSection section = root.createSection(screen.name());
            section.set("world", screen.world().getName());
            section.set("x", screen.anchor().getX());
            section.set("y", screen.anchor().getY());
            section.set("z", screen.anchor().getZ());
            section.set("facing", screen.facing().name());
            section.set("width", screen.width());
            section.set("height", screen.height());
            section.set("url", screen.url());
            section.set("map-ids", screen.mapIds());
            List<String> frames = new ArrayList<>();
            for (UUID frameId : screen.frameIds()) {
                frames.add(frameId == null ? "" : frameId.toString());
            }
            section.set("frame-ids", frames);
        }
        try {
            if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
                throw new IOException("无法创建插件数据目录");
            }
            yaml.save(screensFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("保存 screens.yml 失败: " + ex.getMessage());
        }
    }

    public void remove(String rawName) {
        WebScreen screen = get(rawName);
        if (screen == null) {
            return;
        }
        screen.remove();
        screens.remove(screen.name());
        save();
    }

    public WebScreen get(String rawName) {
        if (rawName == null) {
            return null;
        }
        return screens.get(rawName.toLowerCase(Locale.ROOT));
    }

    public WebScreen getByFrame(Entity entity) {
        if (!(entity instanceof ItemFrame frame)) {
            return null;
        }
        String name = frame.getPersistentDataContainer().get(plugin.screenKey(), PersistentDataType.STRING);
        return name == null ? null : get(name);
    }

    public boolean isScreenFrame(Entity entity) {
        return getByFrame(entity) != null;
    }

    public WebScreen findScreenAt(Player player) {
        WebScreen best = null;
        double bestDistance = Double.MAX_VALUE;
        for (WebScreen screen : screens.values()) {
            if (screen.status() == WebScreen.Status.REMOVED || player.getWorld() != screen.world()) {
                continue;
            }
            ScreenGeometry.Hit hit = screen.geometry().raycast(player, config.viewDistance);
            if (hit != null && hit.distance() < bestDistance) {
                bestDistance = hit.distance();
                best = screen;
            }
        }
        return best;
    }

    public Collection<WebScreen> all() {
        return screens.values();
    }

    public Collection<String> names() {
        return screens.keySet();
    }

    public int count() {
        return screens.size();
    }

    public void tick() {
        for (WebScreen screen : new ArrayList<>(screens.values())) {
            try {
                screen.tick();
            } catch (Throwable throwable) {
                plugin.getLogger().warning("屏幕 " + screen.name() + " tick 失败: " + throwable.getMessage());
            }
        }
    }

    public void removeViewer(UUID playerId) {
        for (WebScreen screen : screens.values()) {
            screen.removeViewer(playerId);
        }
    }

    public int cleanupMapData() {
        int cleaned = 0;
        for (WebScreen screen : screens.values()) {
            cleaned += screen.cleanupMapData();
        }
        return cleaned;
    }

    public URI validateUrl(String raw) {
        return urlPolicy.normalize(raw);
    }

    public UrlPolicy urlPolicy() {
        return urlPolicy;
    }

    public PluginConfig config() {
        return config;
    }

    public BrowserService browser() {
        return browser;
    }

    public FrameEncoder encoder() {
        return encoder;
    }

    public MapPaletteLUT palette() {
        return palette;
    }

    public void shutdown() {
        for (WebScreen screen : screens.values()) {
            try {
                screen.stopBrowser();
                screen.cleanupMapData();
            } catch (Throwable ignored) {
                // Best effort.
            }
        }
        save();
        screens.clear();
    }
}
