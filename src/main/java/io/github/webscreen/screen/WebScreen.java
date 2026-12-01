package io.github.webscreen.screen;

import io.github.webscreen.WebScreenPlugin;
import io.github.webscreen.render.EncodedFrame;
import io.github.webscreen.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapPalette;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

public final class WebScreen {

    public enum Status {
        LOADING("加载中"),
        LIVE("运行中"),
        ERROR("错误"),
        STOPPED("已停止"),
        REMOVED("已删除");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final WebScreenPlugin plugin;
    private final ScreenManager manager;
    private final String name;
    private final World world;
    private final Block anchor;
    private final BlockFace facing;
    private final int width;
    private final int height;
    private final ScreenGeometry geometry;
    private final List<ScreenTile> tiles = new ArrayList<>();
    private final List<UUID> frameIds = new ArrayList<>();
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private final AtomicReference<EncodedFrame> pendingFrame = new AtomicReference<>();

    private volatile String url;
    private volatile String currentUrl;
    private volatile ScreenBrowser browser;
    private volatile Status status = Status.LOADING;
    private volatile String detail = "";
    private long lastViewerAt = System.currentTimeMillis();
    private int tickCounter;
    private boolean removed;

    public WebScreen(WebScreenPlugin plugin, ScreenManager manager, String name, String url,
                     World world, Block anchor, BlockFace facing, int width, int height,
                     List<Integer> savedMapIds, List<UUID> savedFrameIds) {
        this.plugin = plugin;
        this.manager = manager;
        this.name = name;
        this.url = url;
        this.currentUrl = url;
        this.world = world;
        this.anchor = anchor;
        this.facing = facing;
        this.width = width;
        this.height = height;
        this.geometry = new ScreenGeometry(anchor.getLocation().add(0.5, 0.5, 0.5).toVector(), facing, width, height);

        int tileCount = width * height;
        for (int i = 0; i < tileCount; i++) {
            int col = i % width;
            int row = i / width;
            int savedId = i < savedMapIds.size() ? savedMapIds.get(i) : -1;
            this.tiles.add(createTile(i, col, row, savedId));
            this.frameIds.add(i < savedFrameIds.size() ? savedFrameIds.get(i) : null);
        }
    }

    private ScreenTile createTile(int index, int col, int row, int savedId) {
        MapView view = null;
        if (savedId >= 0) {
            view = Bukkit.getMap(savedId);
            if (view != null && (view.getWorld() == null || !view.getWorld().getUID().equals(world.getUID()))) {
                view = null;
            }
        }
        if (view == null) {
            view = Bukkit.createMap(world);
        }

        view.setScale(MapView.Scale.CLOSEST);
        view.setTrackingPosition(false);
        view.setUnlimitedTracking(false);
        for (MapRenderer renderer : new ArrayList<>(view.getRenderers())) {
            view.removeRenderer(renderer);
        }
        WebMapRenderer renderer = new WebMapRenderer(MapPalette.DARK_GRAY);
        view.addRenderer(renderer);
        MapDataCleaner.makeEphemeral(world, view.getId(), plugin.getLogger());
        return new ScreenTile(index, col, row, view, renderer);
    }

    public void load() {
        if (removed) {
            return;
        }
        try {
            placeFrames();
            showLoading();
            startBrowser();
        } catch (Throwable throwable) {
            status = Status.ERROR;
            detail = throwable.getMessage() == null ? throwable.getClass().getSimpleName() : throwable.getMessage();
            applyImage(plugin.getEncoder().status(width, height, "屏幕初始化失败", detail, new Color(196, 64, 64)));
            status = Status.ERROR;
            plugin.getLogger().warning("屏幕 " + name + " 初始化失败: " + detail);
        }
    }

    public void startBrowser() {
        if (removed || browser != null) {
            return;
        }
        browser = new ScreenBrowser(plugin, this, plugin.getBrowserService(), plugin.getPluginConfig(), plugin.getEncoder());
        browser.start();
    }

    public void placeFrames() {
        for (ScreenTile tile : tiles) {
            Block block = geometry.blockAt(anchor, tile.col(), tile.row());
            ItemFrame frame = findFrameAt(block);
            if (frame == null) {
                Location location = block.getLocation().add(0.5, 0.5, 0.5);
                Entity spawned = world.spawn(location, ItemFrame.class);
                if (!(spawned instanceof ItemFrame itemFrame)) {
                    spawned.remove();
                    throw new IllegalStateException("无法创建物品展示框");
                }
                frame = itemFrame;
                if (!frame.setFacingDirection(facing, true)) {
                    frame.remove();
                    throw new IllegalStateException("物品展示框无法朝向该方向");
                }
            }

            frame.setFixed(true);
            frame.setInvulnerable(true);
            frame.setVisible(false);
            frame.setItemDropChance(0.0F);
            frame.setPersistent(true);
            frame.getPersistentDataContainer().set(plugin.screenKey(), PersistentDataType.STRING, name);
            frame.getPersistentDataContainer().set(plugin.tileColKey(), PersistentDataType.INTEGER, tile.col());
            frame.getPersistentDataContainer().set(plugin.tileRowKey(), PersistentDataType.INTEGER, tile.row());
            frame.setItem(mapItem(tile), false);

            frameIds.set(tile.index(), frame.getUniqueId());
            tile.frameId(frame.getUniqueId());
        }
    }

    private ItemFrame findFrameAt(Block block) {
        // Prefer the saved UUID when it still points at the expected block.
        for (UUID uuid : frameIds) {
            if (uuid == null) {
                continue;
            }
            Entity entity = Bukkit.getEntity(uuid);
            if (entity instanceof ItemFrame frame && sameBlock(frame.getLocation(), block)) {
                String owner = frame.getPersistentDataContainer().get(plugin.screenKey(), PersistentDataType.STRING);
                if (owner != null && !owner.equals(name)) {
                    throw new IllegalStateException("该位置已有其他屏幕的物品展示框");
                }
                return frame;
            }
        }

        for (Entity entity : world.getNearbyEntities(block.getBoundingBox().expand(0.75))) {
            if (entity instanceof ItemFrame frame && sameBlock(frame.getLocation(), block)) {
                String owner = frame.getPersistentDataContainer().get(plugin.screenKey(), PersistentDataType.STRING);
                if (owner != null && !owner.equals(name)) {
                    throw new IllegalStateException("该位置已有其他屏幕的物品展示框");
                }
                return frame;
            }
        }
        return null;
    }

    private static boolean sameBlock(Location location, Block block) {
        return location.getWorld() != null
                && location.getWorld().getUID().equals(block.getWorld().getUID())
                && location.getBlockX() == block.getX()
                && location.getBlockY() == block.getY()
                && location.getBlockZ() == block.getZ();
    }

    private ItemStack mapItem(ScreenTile tile) {
        ItemStack item = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) item.getItemMeta();
        meta.setMapView(tile.mapView());
        item.setItemMeta(meta);
        return item;
    }

    public void tick() {
        if (removed) {
            return;
        }
        tickCounter++;

        EncodedFrame frame = pendingFrame.getAndSet(null);
        if (frame != null) {
            applyFrame(frame);
        }

        if (tickCounter % 10 == 0) {
            refreshViewers();
        }
        if (!viewers.isEmpty()) {
            lastViewerAt = System.currentTimeMillis();
        } else if (browser != null && plugin.getPluginConfig().idlePauseSeconds > 0
                && System.currentTimeMillis() - lastViewerAt > plugin.getPluginConfig().idlePauseSeconds * 1000L
                && browser.isActive()) {
            browser.setActive(false);
        }

        if (tickCounter % plugin.getPluginConfig().pushIntervalTicks() == 0) {
            pushFrames();
        }
        if (plugin.getPluginConfig().hoverUpdates && tickCounter % 5 == 0) {
            hoverTick();
        }
    }

    public void refreshViewers() {
        if (removed || world == null) {
            return;
        }
        Location center = geometry.centerLocation(world);
        double maxDistanceSq = (double) plugin.getPluginConfig().viewDistance * plugin.getPluginConfig().viewDistance;
        Set<UUID> seen = new HashSet<>();

        for (Player player : world.getPlayers()) {
            if (!player.isOnline() || player.getWorld() != world) {
                continue;
            }
            // Distance-only tracking is intentional. Bukkit's
            // hasLineOfSight(Location) is unreliable against a map plane that
            // sits a fraction of a block in front of a wall, and a missed
            // viewer means the screen would never update. The interaction
            // raycast still performs precise block occlusion.
            if (player.getLocation().distanceSquared(center) > maxDistanceSq) {
                continue;
            }
            seen.add(player.getUniqueId());
            if (!viewers.containsKey(player.getUniqueId())) {
                Viewer viewer = new Viewer(player, tiles.size());
                viewers.put(player.getUniqueId(), viewer);
                lastViewerAt = System.currentTimeMillis();
                if (browser != null && !browser.isActive()) {
                    browser.setActive(true);
                }
            }
        }

        boolean hadViewers = !viewers.isEmpty();
        Iterator<Map.Entry<UUID, Viewer>> iterator = viewers.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<UUID, Viewer> entry = iterator.next();
            if (!seen.contains(entry.getKey()) || !entry.getValue().player.isOnline()) {
                iterator.remove();
            }
        }
        if (hadViewers && viewers.isEmpty()) {
            lastViewerAt = System.currentTimeMillis();
        }
    }

    private void pushFrames() {
        if (removed || viewers.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<UUID, Viewer>> iterator = viewers.entrySet().iterator();
        while (iterator.hasNext()) {
            Viewer viewer = iterator.next().getValue();
            Player player = viewer.player;
            if (!player.isOnline() || player.getWorld() != world) {
                iterator.remove();
                continue;
            }
            for (int i = 0; i < tiles.size(); i++) {
                ScreenTile tile = tiles.get(i);
                if (viewer.sentVersions[i] != tile.version()) {
                    try {
                        player.sendMap(tile.mapView());
                        viewer.sentVersions[i] = tile.version();
                    } catch (Throwable throwable) {
                        plugin.getLogger().fine("向 " + player.getName() + " 发送地图失败: " + throwable.getMessage());
                    }
                }
            }
        }
    }

    public void applyFrame(EncodedFrame frame) {
        if (removed || frame == null) {
            return;
        }
        if (frame.tilesWide() != width || frame.tilesHigh() != height
                || frame.tiles().length != tiles.size()) {
            return;
        }
        for (int i = 0; i < tiles.size(); i++) {
            ScreenTile tile = tiles.get(i);
            byte[] data = frame.tiles()[i];
            if (!Arrays.equals(tile.pixels(), data)) {
                tile.pixels(data);
                tile.bumpVersion();
            }
        }
        status = Status.LIVE;
        detail = "";
    }

    private void applyImage(EncodedFrame frame) {
        applyFrame(frame);
    }

    public void offerFrame(EncodedFrame frame) {
        pendingFrame.set(frame);
    }

    public void showLoading() {
        status = Status.LOADING;
        detail = "";
        applyImage(plugin.getEncoder().status(width, height, "正在加载网页…", url, new Color(64, 156, 255)));
        status = Status.LOADING;
    }

    public void reportBrowserError(String message) {
        if (removed) {
            return;
        }
        Runnable task = () -> {
            if (removed) {
                return;
            }
            status = Status.ERROR;
            applyImage(plugin.getEncoder().status(width, height, "网页加载失败", message, new Color(208, 72, 72)));
            status = Status.ERROR;
            detail = message;
        };
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else if (plugin.isEnabled()) {
            try {
                Bukkit.getScheduler().runTask(plugin, task);
            } catch (Throwable ignored) {
                // Plugin is shutting down.
            }
        }
    }

    private void hoverTick() {
        if (browser == null || viewers.isEmpty()) {
            return;
        }
        for (Viewer viewer : viewers.values()) {
            Player player = viewer.player;
            if (!player.isOnline()) {
                continue;
            }
            ScreenGeometry.Hit hit = geometry.raycast(player, plugin.getPluginConfig().viewDistance);
            if (hit != null && !isOccluded(player, hit)) {
                browser.move(toRenderX(hit.pixelX()), toRenderY(hit.pixelY()));
            }
        }
    }

    public void click(Player player, String button) {
        if (removed || browser == null || !player.hasPermission("webscreen.interact")) {
            return;
        }
        ScreenGeometry.Hit hit = geometry.raycast(player, plugin.getPluginConfig().viewDistance);
        if (hit == null || isOccluded(player, hit)) {
            return;
        }
        browser.click(toRenderX(hit.pixelX()), toRenderY(hit.pixelY()), button);
    }

    public void clickAt(int x, int y, String button) {
        if (browser != null) {
            browser.click(toRenderX(x), toRenderY(y), button);
        }
    }

    public void scroll(Player player, int deltaY) {
        if (removed || browser == null || !player.hasPermission("webscreen.interact")) {
            return;
        }
        ScreenGeometry.Hit hit = geometry.raycast(player, plugin.getPluginConfig().viewDistance);
        if (hit == null || isOccluded(player, hit)) {
            return;
        }
        browser.scroll(deltaY);
    }

    public void scrollDirect(int deltaY) {
        if (!removed && browser != null) {
            browser.scroll(deltaY);
        }
    }

    public void type(String text) {
        if (!removed && browser != null) {
            browser.type(text);
        }
    }

    public void key(String key) {
        if (!removed && browser != null) {
            browser.key(key);
        }
    }

    public void navigate(String newUrl) {
        if (removed) {
            return;
        }
        this.url = newUrl;
        this.currentUrl = newUrl;
        showLoading();
        if (browser != null) {
            browser.navigate(newUrl);
        } else {
            startBrowser();
        }
    }

    public void updateCurrentUrl(String newUrl) {
        if (newUrl != null && !newUrl.isBlank() && !"about:blank".equals(newUrl)) {
            this.currentUrl = newUrl;
        }
    }

    public String currentUrl() {
        return currentUrl;
    }

    public void reload() {
        if (removed) {
            return;
        }
        showLoading();
        if (browser != null) {
            browser.reload();
        } else {
            startBrowser();
        }
    }

    public void back() {
        if (browser != null) {
            browser.back();
        }
    }

    public void forward() {
        if (browser != null) {
            browser.forward();
        }
    }

    public boolean isOccluded(Player player, ScreenGeometry.Hit hit) {
        try {
            Block target = player.getTargetBlockExact((int) Math.ceil(hit.distance()) + 1, FluidCollisionMode.NEVER);
            if (target == null || !target.getType().isSolid()) {
                return false;
            }
            if (isBackingBlock(target)) {
                return false;
            }
            Location eye = player.getEyeLocation();
            org.bukkit.util.RayTraceResult trace = target.getBoundingBox().rayTrace(
                    eye.toVector(),
                    eye.getDirection(),
                    hit.distance() + 1.0
            );
            if (trace == null) {
                return false;
            }
            double blockDistance = trace.getHitPosition().distance(eye.toVector());
            return blockDistance < hit.distance() - 0.06;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private boolean isBackingBlock(Block block) {
        BlockFace right = geometry.rightFace();
        for (int row = 0; row < height; row++) {
            for (int col = 0; col < width; col++) {
                Block backing = anchor.getRelative(right, col).getRelative(BlockFace.UP, row);
                if (backing.getX() == block.getX() && backing.getY() == block.getY() && backing.getZ() == block.getZ()) {
                    return true;
                }
            }
        }
        return false;
    }

    public void removeViewer(UUID playerId) {
        viewers.remove(playerId);
        if (viewers.isEmpty()) {
            lastViewerAt = System.currentTimeMillis();
        }
    }

    public void remove() {
        if (removed) {
            return;
        }
        removed = true;
        status = Status.REMOVED;
        ScreenBrowser currentBrowser = browser;
        browser = null;
        if (currentBrowser != null) {
            currentBrowser.close();
        }
        viewers.clear();

        for (ScreenTile tile : tiles) {
            for (Entity entity : world.getNearbyEntities(
                    geometry.blockAt(anchor, tile.col(), tile.row()).getBoundingBox().expand(0.75))) {
                if (entity instanceof ItemFrame frame && name.equals(
                        frame.getPersistentDataContainer().get(plugin.screenKey(), PersistentDataType.STRING))) {
                    frame.setItem(new ItemStack(Material.AIR), false);
                    frame.remove();
                }
            }
            if (tile.frameId() != null) {
                Entity entity = Bukkit.getEntity(tile.frameId());
                if (entity instanceof ItemFrame frame) {
                    frame.setItem(new ItemStack(Material.AIR), false);
                    frame.remove();
                }
            }
            try {
                tile.mapView().removeRenderer(tile.renderer());
            } catch (Throwable ignored) {
                // Map may already be gone.
            }
            MapDataCleaner.delete(world, tile.mapView().getId(), plugin.getLogger());
        }
    }

    public int cleanupMapData() {
        int cleaned = 0;
        for (ScreenTile tile : tiles) {
            if (MapDataCleaner.delete(world, tile.mapView().getId(), plugin.getLogger())) {
                cleaned++;
            }
        }
        return cleaned;
    }

    public void stopBrowser() {
        ScreenBrowser current = browser;
        browser = null;
        if (current != null) {
            current.close();
        }
        status = Status.STOPPED;
        detail = "浏览器已停止";
        applyImage(plugin.getEncoder().status(width, height, "屏幕已停止", "/webscreen start " + name, new Color(140, 148, 160)));
        status = Status.STOPPED;
        detail = "浏览器已停止";
    }

    public boolean isFrame(Entity entity) {
        if (!(entity instanceof ItemFrame frame)) {
            return false;
        }
        String owner = frame.getPersistentDataContainer().get(plugin.screenKey(), PersistentDataType.STRING);
        return name.equals(owner);
    }

    public String name() {
        return name;
    }

    public String url() {
        return url;
    }

    public World world() {
        return world;
    }

    public Block anchor() {
        return anchor;
    }

    public BlockFace facing() {
        return facing;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int pixelWidth() {
        return geometry.pixelWidth();
    }

    public int pixelHeight() {
        return geometry.pixelHeight();
    }

    /**
     * Browser CSS viewport width. The page is rendered at this size and the
     * screenshot is then scaled down to the map's native pixel grid.
     */
    public int renderWidth() {
        return renderSize()[0];
    }

    public int renderHeight() {
        return renderSize()[1];
    }

    private int[] renderSize() {
        int mapWidth = pixelWidth();
        int mapHeight = pixelHeight();
        int configured = plugin.getPluginConfig().renderWidth;
        if (configured <= 0) {
            return new int[]{mapWidth, mapHeight};
        }
        int rw = configured;
        int rh = Math.max(1, (int) Math.round(rw * (double) mapHeight / mapWidth));
        int maxHeight = plugin.getPluginConfig().maxRenderHeight;
        if (rh > maxHeight) {
            rh = maxHeight;
            rw = Math.max(1, (int) Math.round(rh * (double) mapWidth / mapHeight));
        }
        return new int[]{Math.max(1, rw), Math.max(1, rh)};
    }

    private int toRenderX(int screenX) {
        int max = Math.max(1, renderWidth() - 1);
        return Math.max(0, Math.min(max, (int) Math.round(screenX * (double) renderWidth() / pixelWidth())));
    }

    private int toRenderY(int screenY) {
        int max = Math.max(1, renderHeight() - 1);
        return Math.max(0, Math.min(max, (int) Math.round(screenY * (double) renderHeight() / pixelHeight())));
    }

    public ScreenGeometry geometry() {
        return geometry;
    }

    public List<ScreenTile> tiles() {
        return tiles;
    }

    public List<UUID> frameIds() {
        return frameIds;
    }

    public List<Integer> mapIds() {
        List<Integer> ids = new ArrayList<>(tiles.size());
        for (ScreenTile tile : tiles) {
            ids.add(tile.mapView().getId());
        }
        return ids;
    }

    public int viewerCount() {
        return viewers.size();
    }

    public Status status() {
        return status;
    }

    public String detail() {
        return detail;
    }

    public ScreenBrowser browser() {
        return browser;
    }

    public String describe() {
        return name + " (" + width + "x" + height + " 格, " + pixelWidth() + "x" + pixelHeight() + " px) "
                + status.label() + ", 观众 " + viewerCount() + ", URL " + url;
    }

    public void sendInfo(org.bukkit.command.CommandSender sender) {
        Messages.send(sender, "屏幕: " + name);
        Messages.send(sender, "状态: " + status.label() + (detail.isBlank() ? "" : " (" + detail + ")"));
        Messages.send(sender, "位置: " + world.getName() + " " + anchor.getX() + "," + anchor.getY() + "," + anchor.getZ()
                + " 朝向 " + facing.name());
        Messages.send(sender, "尺寸: " + width + "x" + height + " 格 / " + pixelWidth() + "x" + pixelHeight() + " 像素");
        Messages.send(sender, "浏览器视口: " + renderWidth() + "x" + renderHeight()
                + (renderWidth() == pixelWidth() ? "（未缩放）" : "（缩放到 " + pixelWidth() + "x" + pixelHeight() + "）"));
        Messages.send(sender, "观众: " + viewerCount());
        Messages.send(sender, "网址: " + url);
        if (!url.equals(currentUrl)) {
            Messages.send(sender, "当前页面: " + currentUrl);
        }
    }

    public void sendViewerDebug(org.bukkit.command.CommandSender sender) {
        Location center = geometry.centerLocation(world);
        Messages.send(sender, "屏幕 " + name + " 观众调试（中心 " + fmt(center) + "）:");
        for (Player player : world.getPlayers()) {
            Messages.send(sender, "- " + player.getName() + " 距离="
                    + String.format(java.util.Locale.ROOT, "%.2f", Math.sqrt(player.getLocation().distanceSquared(center)))
                    + " 已记录=" + viewers.containsKey(player.getUniqueId()));
        }
    }

    private static String fmt(Location location) {
        return String.format(java.util.Locale.ROOT, "%.3f,%.3f,%.3f", location.getX(), location.getY(), location.getZ());
    }

    private static final class Viewer {
        private final Player player;
        private final long[] sentVersions;

        private Viewer(Player player, int tiles) {
            this.player = player;
            this.sentVersions = new long[tiles];
            Arrays.fill(this.sentVersions, -1L);
        }
    }
}
