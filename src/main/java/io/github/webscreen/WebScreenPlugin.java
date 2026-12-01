package io.github.webscreen;

import io.github.webscreen.browser.BrowserService;
import io.github.webscreen.command.WebScreenCommand;
import io.github.webscreen.config.PluginConfig;
import io.github.webscreen.render.FrameEncoder;
import io.github.webscreen.render.MapPaletteLUT;
import io.github.webscreen.screen.ScreenInteractionListener;
import io.github.webscreen.screen.ScreenManager;
import org.bukkit.NamespacedKey;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.java.JavaPlugin;

public final class WebScreenPlugin extends JavaPlugin {

    private PluginConfig pluginConfig;
    private MapPaletteLUT palette;
    private FrameEncoder encoder;
    private BrowserService browserService;
    private ScreenManager screenManager;
    private ScreenInteractionListener interactionListener;

    private NamespacedKey screenKey;
    private NamespacedKey tileColKey;
    private NamespacedKey tileRowKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        this.screenKey = new NamespacedKey(this, "screen");
        this.tileColKey = new NamespacedKey(this, "tile_col");
        this.tileRowKey = new NamespacedKey(this, "tile_row");

        this.pluginConfig = new PluginConfig(this);
        this.palette = new MapPaletteLUT();
        this.encoder = new FrameEncoder(palette);
        this.browserService = new BrowserService(this, pluginConfig);
        this.screenManager = new ScreenManager(this, pluginConfig, browserService, encoder, palette);

        WebScreenCommand command = new WebScreenCommand(this);
        PluginCommand pluginCommand = getCommand("webscreen");
        if (pluginCommand == null) {
            getLogger().severe("无法注册 /webscreen 命令（plugin.yml 是否完整？）");
        } else {
            pluginCommand.setExecutor(command);
            pluginCommand.setTabCompleter(command);
        }

        this.interactionListener = new ScreenInteractionListener(screenManager);
        getServer().getPluginManager().registerEvents(interactionListener, this);

        screenManager.load();

        getServer().getScheduler().runTaskTimer(this, () -> {
            ScreenManager current = screenManager;
            if (current != null) {
                current.tick();
            }
        }, 1L, 1L);

        logBanner();
    }

    private void logBanner() {
        String version = getDescription().getVersion();
        String authors = getDescription().getAuthors().isEmpty()
                ? "XHYLMCX114, DeepSeek"
                : String.join(", ", getDescription().getAuthors());
        getLogger().info("==================================================");
        getLogger().info("  WebScreen v" + version + "  |  Vanilla web screens");
        getLogger().info("  Authors: " + authors);
        getLogger().info("  Server: " + getServer().getName() + " " + getServer().getMinecraftVersion()
                + "  |  Java " + System.getProperty("java.version"));
        getLogger().info("  Commands: /webscreen help   |   Docs: README.md");
        getLogger().info("==================================================");
    }

    @Override
    public void onDisable() {
        ScreenManager currentScreens = screenManager;
        screenManager = null;
        if (currentScreens != null) {
            try {
                currentScreens.shutdown();
            } catch (Throwable throwable) {
                getLogger().warning("关闭屏幕时出错: " + throwable.getMessage());
            }
        }
        BrowserService currentBrowser = browserService;
        browserService = null;
        if (currentBrowser != null) {
            try {
                currentBrowser.close();
            } catch (Throwable throwable) {
                getLogger().warning("关闭浏览器时出错: " + throwable.getMessage());
            }
        }
        getLogger().info("WebScreen 已禁用。");
    }

    /**
     * Full re-initialization used by /webscreen reloadconfig. Existing item frames
     * and maps are kept and rebound by the new ScreenManager.
     */
    public synchronized void reloadAll() {
        if (!isEnabled()) {
            return;
        }
        ScreenManager oldScreens = screenManager;
        BrowserService oldBrowser = browserService;
        ScreenInteractionListener oldListener = interactionListener;

        if (oldListener != null) {
            HandlerList.unregisterAll(oldListener);
        }
        if (oldScreens != null) {
            oldScreens.shutdown();
        }
        if (oldBrowser != null) {
            oldBrowser.close();
        }

        reloadConfig();
        this.pluginConfig = new PluginConfig(this);
        this.encoder = new FrameEncoder(palette);
        this.browserService = new BrowserService(this, pluginConfig);
        this.screenManager = new ScreenManager(this, pluginConfig, browserService, encoder, palette);
        this.interactionListener = new ScreenInteractionListener(screenManager);
        getServer().getPluginManager().registerEvents(interactionListener, this);
        screenManager.load();
    }

    public PluginConfig getPluginConfig() {
        return pluginConfig;
    }

    public MapPaletteLUT getPalette() {
        return palette;
    }

    public FrameEncoder getEncoder() {
        return encoder;
    }

    public BrowserService getBrowserService() {
        return browserService;
    }

    public ScreenManager getScreenManager() {
        return screenManager;
    }

    public NamespacedKey screenKey() {
        return screenKey;
    }

    public NamespacedKey tileColKey() {
        return tileColKey;
    }

    public NamespacedKey tileRowKey() {
        return tileRowKey;
    }
}
