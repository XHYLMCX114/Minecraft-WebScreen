package io.github.webscreen.command;

import io.github.webscreen.WebScreenPlugin;
import io.github.webscreen.screen.ScreenGeometry;
import io.github.webscreen.screen.WebScreen;
import io.github.webscreen.util.Messages;
import org.bukkit.FluidCollisionMode;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class WebScreenCommand implements CommandExecutor, TabCompleter {

    private static final Set<String> SUBCOMMANDS = Set.of(
            "help", "about", "create", "createat", "remove", "list", "info", "debug", "goto", "reload", "back", "forward",
            "type", "key", "scroll", "click", "stop", "start", "reloadconfig", "cleanupmaps"
    );
    private static final Set<String> KEYS = Set.of(
            "enter", "return", "tab", "escape", "esc", "backspace", "delete", "del",
            "arrowup", "up", "arrowdown", "down", "arrowleft", "left", "arrowright", "right",
            "pageup", "pagedown", "home", "end", "space"
    );

    private final WebScreenPlugin plugin;

    public WebScreenCommand(WebScreenPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            help(sender, label);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        try {
            switch (sub) {
                case "help" -> help(sender, label);
                case "about", "version" -> about(sender);
                case "create" -> create(sender, label, args);
                case "createat" -> createAt(sender, label, args);
                case "remove" -> remove(sender, args);
                case "list" -> list(sender);
                case "info" -> info(sender, args);
                case "debug" -> debug(sender, args);
                case "goto" -> gotoUrl(sender, args);
                case "reload" -> reload(sender, args);
                case "back" -> back(sender, args);
                case "forward" -> forward(sender, args);
                case "type" -> type(sender, args);
                case "key" -> key(sender, args);
                case "scroll" -> scroll(sender, args);
                case "click" -> click(sender, args);
                case "stop" -> stop(sender, args);
                case "start" -> start(sender, args);
                case "reloadconfig" -> reloadConfig(sender);
                case "cleanupmaps" -> cleanupMaps(sender);
                default -> Messages.error(sender, "未知子命令，使用 /" + label + " help 查看帮助");
            }
        } catch (IllegalArgumentException | IllegalStateException ex) {
            Messages.error(sender, ex.getMessage() == null ? "操作失败" : ex.getMessage());
        } catch (Throwable throwable) {
            plugin.getLogger().warning("执行 /" + label + " " + sub + " 失败: " + throwable.getMessage());
            Messages.error(sender, "操作失败: " + throwable.getMessage());
        }
        return true;
    }

    private void create(CommandSender sender, String label, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (!(sender instanceof Player player)) {
            Messages.error(sender, "create 只能由游戏内玩家执行（需要玩家面前的墙）");
            return;
        }
        if (args.length < 3) {
            Messages.error(sender, "用法: /" + label + " create <名称> <网址> [宽] [高]");
            return;
        }

        int width = args.length >= 4 ? parseInt(args[3], "宽度") : plugin.getPluginConfig().defaultWidth;
        int height = args.length >= 5 ? parseInt(args[4], "高度") : plugin.getPluginConfig().defaultHeight;
        if (width < 1 || width > plugin.getPluginConfig().maxWidth
                || height < 1 || height > plugin.getPluginConfig().maxHeight) {
            Messages.error(sender, "尺寸必须在 1-" + plugin.getPluginConfig().maxWidth + " x 1-"
                    + plugin.getPluginConfig().maxHeight + " 之间");
            return;
        }

        Block target = player.getTargetBlockExact(10, FluidCollisionMode.NEVER);
        BlockFace face = player.getTargetBlockFace(10, FluidCollisionMode.NEVER);
        if (target == null || face == null) {
            Messages.error(sender, "请先面对一面墙（10 格以内）再执行创建");
            return;
        }
        if (!ScreenGeometry.isVertical(face)) {
            Messages.error(sender, "只能创建在竖直墙面上，不能创建在天花板或地板上");
            return;
        }

        WebScreen screen = plugin.getScreenManager().create(player, args[1], args[2], width, height, target, face);
        Messages.success(sender, "已创建屏幕 " + screen.name() + "，尺寸 " + width + "x" + height
                + "，像素 " + screen.pixelWidth() + "x" + screen.pixelHeight());
        Messages.send(sender, "瞄准屏幕：左键点击网页；右键点击网页。输入文字请用 /" + label + " type " + screen.name() + " <文字>");
    }

    private void createAt(CommandSender sender, String label, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length < 8) {
            Messages.error(sender, "用法: /" + label
                    + " createat <名称> <网址> <世界> <x> <y> <z> <facing> [宽] [高]");
            return;
        }

        org.bukkit.World world = org.bukkit.Bukkit.getWorld(args[3]);
        if (world == null) {
            Messages.error(sender, "世界不存在: " + args[3]);
            return;
        }
        int x = parseInt(args[4], "x");
        int y = parseInt(args[5], "y");
        int z = parseInt(args[6], "z");
        BlockFace face;
        try {
            face = BlockFace.valueOf(args[7].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            Messages.error(sender, "朝向无效: " + args[7] + "（NORTH/SOUTH/EAST/WEST）");
            return;
        }
        if (!ScreenGeometry.isVertical(face)) {
            Messages.error(sender, "朝向必须是 NORTH/SOUTH/EAST/WEST");
            return;
        }

        int width = args.length >= 9 ? parseInt(args[8], "宽度") : plugin.getPluginConfig().defaultWidth;
        int height = args.length >= 10 ? parseInt(args[9], "高度") : plugin.getPluginConfig().defaultHeight;
        WebScreen screen = plugin.getScreenManager().create(null, args[1], args[2], width, height,
                world.getBlockAt(x, y, z), face);
        Messages.success(sender, "已创建屏幕 " + screen.name() + "（" + width + "x" + height
                + "，像素 " + screen.pixelWidth() + "x" + screen.pixelHeight() + "）");
    }

    private void remove(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length < 2) {
            Messages.error(sender, "用法: /webscreen remove <名称>");
            return;
        }
        WebScreen screen = plugin.getScreenManager().get(args[1]);
        if (screen == null) {
            Messages.error(sender, "找不到屏幕: " + args[1]);
            return;
        }
        plugin.getScreenManager().remove(screen.name());
        Messages.success(sender, "已删除屏幕 " + screen.name());
    }

    private void list(CommandSender sender) {
        if (!sender.hasPermission("webscreen.use")) {
            Messages.error(sender, "没有权限");
            return;
        }
        if (plugin.getScreenManager().count() == 0) {
            Messages.send(sender, "当前没有网页屏幕");
            return;
        }
        Messages.send(sender, "网页屏幕 (" + plugin.getScreenManager().count() + "):");
        for (WebScreen screen : plugin.getScreenManager().all()) {
            Messages.send(sender, "- " + screen.name() + " [" + screen.status().label() + "] "
                    + screen.width() + "x" + screen.height() + " " + screen.url());
        }
    }

    private void info(CommandSender sender, String[] args) {
        if (!sender.hasPermission("webscreen.use")) {
            Messages.error(sender, "没有权限");
            return;
        }
        if (args.length < 2) {
            Messages.error(sender, "用法: /webscreen info <名称>");
            return;
        }
        WebScreen screen = plugin.getScreenManager().get(args[1]);
        if (screen == null) {
            Messages.error(sender, "找不到屏幕: " + args[1]);
            return;
        }
        screen.sendInfo(sender);
    }

    private void debug(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "debug");
        if (screen != null) {
            screen.sendViewerDebug(sender);
        }
    }

    private void gotoUrl(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        if (args.length < 3) {
            Messages.error(sender, "用法: /webscreen goto <名称> <网址>");
            return;
        }
        WebScreen screen = plugin.getScreenManager().get(args[1]);
        if (screen == null) {
            Messages.error(sender, "找不到屏幕: " + args[1]);
            return;
        }
        URI uri = plugin.getScreenManager().validateUrl(args[2]);
        screen.navigate(uri.toString());
        plugin.getScreenManager().save();
        Messages.success(sender, "屏幕 " + screen.name() + " 正在打开: " + uri);
    }

    private void about(CommandSender sender) {
        String authors = plugin.getDescription().getAuthors().isEmpty()
                ? "XHYLMCX114, DeepSeek"
                : String.join(", ", plugin.getDescription().getAuthors());
        Messages.send(sender, "==================================================");
        Messages.send(sender, " WebScreen v" + plugin.getDescription().getVersion());
        Messages.send(sender, " 作者: " + authors);
        Messages.send(sender, " 服务端: " + plugin.getServer().getName() + " "
                + plugin.getServer().getMinecraftVersion() + " / Java " + System.getProperty("java.version"));
        Messages.send(sender, " 功能: 在纯原版客户端观看和交互服务器网页");
        Messages.send(sender, " 命令: /webscreen help");
        Messages.send(sender, "==================================================");
    }

    private void reload(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "reload");
        if (screen == null) {
            return;
        }
        screen.reload();
        Messages.success(sender, "正在刷新屏幕 " + screen.name());
    }

    private void back(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "back");
        if (screen != null) {
            screen.back();
            Messages.success(sender, "屏幕 " + screen.name() + " 后退");
        }
    }

    private void forward(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "forward");
        if (screen != null) {
            screen.forward();
            Messages.success(sender, "屏幕 " + screen.name() + " 前进");
        }
    }

    private void type(CommandSender sender, String[] args) {
        if (!requireInteract(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "type");
        if (screen == null) {
            return;
        }
        if (args.length < 3) {
            Messages.error(sender, "用法: /webscreen type <名称> <文字...>");
            return;
        }
        String text = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        screen.type(text);
        Messages.success(sender, "已向屏幕 " + screen.name() + " 发送文字（" + text.length() + " 字符）");
    }

    private void key(CommandSender sender, String[] args) {
        if (!requireInteract(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "key");
        if (screen == null) {
            return;
        }
        if (args.length < 3) {
            Messages.error(sender, "用法: /webscreen key <名称> <按键>");
            return;
        }
        String key = args[2].toLowerCase(Locale.ROOT);
        if (!KEYS.contains(key)) {
            Messages.error(sender, "不支持的按键: " + key);
            return;
        }
        screen.key(key);
        Messages.success(sender, "已向屏幕 " + screen.name() + " 发送按键 " + key);
    }

    private void scroll(CommandSender sender, String[] args) {
        if (!requireInteract(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "scroll");
        if (screen == null) {
            return;
        }
        if (args.length < 3) {
            Messages.error(sender, "用法: /webscreen scroll <名称> <up|down> [格数]");
            return;
        }
        String direction = args[2].toLowerCase(Locale.ROOT);
        if (!direction.equals("up") && !direction.equals("down")) {
            Messages.error(sender, "方向必须是 up 或 down");
            return;
        }
        int amount = args.length >= 4 ? parseInt(args[3], "格数") : 5;
        if (amount < 1 || amount > 50) {
            Messages.error(sender, "格数必须在 1-50 之间");
            return;
        }
        int delta = amount * 120;
        if (direction.equals("up")) {
            delta = -delta;
        }
        if (sender instanceof Player player) {
            screen.scroll(player, delta);
        } else {
            screen.scrollDirect(delta);
        }
        Messages.success(sender, "屏幕 " + screen.name() + " 已滚动 " + direction + " " + amount);
    }

    private void click(CommandSender sender, String[] args) {
        if (!requireInteract(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "click");
        if (screen == null) {
            return;
        }
        if (args.length < 4) {
            Messages.error(sender, "用法: /webscreen click <名称> <x> <y> [left|right]");
            return;
        }
        int x = parseInt(args[2], "x");
        int y = parseInt(args[3], "y");
        if (x < 0 || x >= screen.pixelWidth() || y < 0 || y >= screen.pixelHeight()) {
            Messages.error(sender, "坐标必须在 0-" + (screen.pixelWidth() - 1)
                    + " x 0-" + (screen.pixelHeight() - 1) + " 之间");
            return;
        }
        String button = args.length >= 5 ? args[4] : "left";
        if (!button.equalsIgnoreCase("left") && !button.equalsIgnoreCase("right")) {
            Messages.error(sender, "按键必须是 left 或 right");
            return;
        }
        screen.clickAt(x, y, button);
        Messages.success(sender, "已在屏幕 " + screen.name() + " 的 (" + x + "," + y + ") 执行 " + button + " 点击");
    }

    private void stop(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "stop");
        if (screen != null) {
            screen.stopBrowser();
            Messages.success(sender, "屏幕 " + screen.name() + " 已停止");
        }
    }

    private void start(CommandSender sender, String[] args) {
        if (!requireAdmin(sender)) {
            return;
        }
        WebScreen screen = screenArg(sender, args, "start");
        if (screen != null) {
            screen.showLoading();
            screen.startBrowser();
            Messages.success(sender, "屏幕 " + screen.name() + " 正在启动");
        }
    }

    private void cleanupMaps(CommandSender sender) {
        if (!requireAdmin(sender)) {
            return;
        }
        int cleaned = plugin.getScreenManager().cleanupMapData();
        Messages.success(sender, "已清理 " + cleaned + " 张 WebScreen 地图的 .dat 数据；屏幕仍可继续显示。");
        Messages.send(sender, "注意：本次只清理当前屏幕记录的地图；旧版本已删除屏幕遗留的孤立 map_*.dat 需要手动确认后删除。");
    }

    private void reloadConfig(CommandSender sender) {
        if (!requireAdmin(sender)) {
            return;
        }
        plugin.reloadAll();
        Messages.success(sender, "配置和屏幕已重新加载（浏览器会重启）");
    }

    private WebScreen screenArg(CommandSender sender, String[] args, String sub) {
        if (args.length < 2) {
            Messages.error(sender, "用法: /webscreen " + sub + " <名称>");
            return null;
        }
        WebScreen screen = plugin.getScreenManager().get(args[1]);
        if (screen == null) {
            Messages.error(sender, "找不到屏幕: " + args[1]);
        }
        return screen;
    }

    private boolean requireAdmin(CommandSender sender) {
        if (!sender.hasPermission("webscreen.admin")) {
            Messages.error(sender, "需要 webscreen.admin 权限（OP）");
            return false;
        }
        return true;
    }

    private boolean requireInteract(CommandSender sender) {
        if (!sender.hasPermission("webscreen.interact")) {
            Messages.error(sender, "需要 webscreen.interact 权限");
            return false;
        }
        return true;
    }

    private static int parseInt(String value, String field) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(field + " 必须是整数: " + value);
        }
    }

    private void help(CommandSender sender, String label) {
        Messages.send(sender, "WebScreen 命令（别名 /" + label + "）:");
        Messages.send(sender, "/" + label + " about - 插件版本与作者信息");
        Messages.send(sender, "/" + label + " create <名称> <网址> [宽] [高] - 在面前的墙上创建屏幕");
        Messages.send(sender, "/" + label + " createat <名称> <网址> <世界> <x> <y> <z> <facing> [宽] [高] - 控制台/定点创建");
        Messages.send(sender, "/" + label + " remove <名称> - 删除屏幕");
        Messages.send(sender, "/" + label + " list - 列出屏幕");
        Messages.send(sender, "/" + label + " info <名称> - 屏幕详情");
        Messages.send(sender, "/" + label + " debug <名称> - 观众距离诊断");
        Messages.send(sender, "/" + label + " goto <名称> <网址> - 打开新网址");
        Messages.send(sender, "/" + label + " reload <名称> - 刷新网页");
        Messages.send(sender, "/" + label + " back|forward <名称> - 后退/前进");
        Messages.send(sender, "/" + label + " type <名称> <文字...> - 向网页输入文字（先点击输入框）");
        Messages.send(sender, "/" + label + " key <名称> <按键> - 发送 Enter/Tab/Backspace/方向键等");
        Messages.send(sender, "/" + label + " scroll <名称> <up|down> [格数] - 滚动网页");
        Messages.send(sender, "/" + label + " click <名称> <x> <y> [left|right] - 在指定像素点击");
        Messages.send(sender, "/" + label + " stop|start <名称> - 停止/启动屏幕");
        Messages.send(sender, "/" + label + " cleanupmaps - 清理当前屏幕的地图 .dat 数据");
        Messages.send(sender, "交互：准星瞄准屏幕，左键/右键点击；文字通过 type 命令输入。");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> result = new ArrayList<>();
            for (String sub : SUBCOMMANDS) {
                if (sub.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    result.add(sub);
                }
            }
            return result;
        }
        if (args.length == 2) {
            List<String> names = new ArrayList<>(plugin.getScreenManager().names());
            names.removeIf(name -> !name.startsWith(args[1].toLowerCase(Locale.ROOT)));
            return names;
        }
        if (args.length == 3) {
            return switch (args[0].toLowerCase(Locale.ROOT)) {
                case "key" -> KEYS.stream().filter(key -> key.startsWith(args[2].toLowerCase(Locale.ROOT))).sorted().toList();
                case "scroll" -> List.of("up", "down");
                case "click" -> List.of("0");
                case "goto" -> List.of("https://");
                default -> List.of();
            };
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("scroll")) {
            return List.of("5");
        }
        if (args.length == 5 && args[0].equalsIgnoreCase("click")) {
            return List.of("left", "right");
        }
        return List.of();
    }
}
