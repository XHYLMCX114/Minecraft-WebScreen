package io.github.webscreen.config;

import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Immutable snapshot of config.yml. Reloading creates a new instance.
 */
public final class PluginConfig {

    public final String browserExecutable;
    public final String headlessMode;
    public final List<String> browserExtraArgs;
    public final int browserStartupTimeoutSeconds;
    public final int pageLoadTimeoutSeconds;
    public final String locale;
    public final String userAgent;
    public final boolean ignoreCertificateErrors;
    public final String proxy;
    public final boolean noSandbox;
    public final boolean blockPopups;
    public final boolean browserDebug;

    public final int maxScreens;
    public final int maxWidth;
    public final int maxHeight;
    public final int defaultWidth;
    public final int defaultHeight;
    public final int renderWidth;
    public final int maxRenderHeight;
    public final int fps;
    public final int jpegQuality;
    public final int viewDistance;
    public final int idlePauseSeconds;
    public final boolean hoverUpdates;

    public final Set<String> allowedSchemes;
    public final boolean allowPrivateAddresses;

    public PluginConfig(JavaPlugin plugin) {
        FileConfiguration c = plugin.getConfig();

        this.browserExecutable = trimToNull(c.getString("browser.executable", ""));
        this.headlessMode = c.getString("browser.headless-mode", "new").toLowerCase(Locale.ROOT);
        this.browserExtraArgs = Collections.unmodifiableList(new ArrayList<>(c.getStringList("browser.extra-args")));
        this.browserStartupTimeoutSeconds = clamp(c.getInt("browser.startup-timeout-seconds", 30), 5, 180);
        this.pageLoadTimeoutSeconds = clamp(c.getInt("browser.page-load-timeout-seconds", 20), 3, 120);
        this.locale = c.getString("browser.locale", "zh-CN");
        this.userAgent = trimToNull(c.getString("browser.user-agent", ""));
        this.ignoreCertificateErrors = c.getBoolean("browser.ignore-certificate-errors", false);
        this.proxy = trimToNull(c.getString("browser.proxy", ""));
        this.noSandbox = c.getBoolean("browser.no-sandbox", false);
        this.blockPopups = c.getBoolean("browser.block-popups", true);
        this.browserDebug = c.getBoolean("browser.debug", false);

        this.maxScreens = clamp(c.getInt("screens.max-screens", 8), 1, 64);
        this.maxWidth = clamp(c.getInt("screens.max-width", 8), 1, 16);
        this.maxHeight = clamp(c.getInt("screens.max-height", 6), 1, 16);
        this.defaultWidth = clamp(c.getInt("screens.default-width", 4), 1, maxWidth);
        this.defaultHeight = clamp(c.getInt("screens.default-height", 3), 1, maxHeight);
        this.renderWidth = clamp(c.getInt("screens.render-width", 1280), 0, 2560);
        this.maxRenderHeight = clamp(c.getInt("screens.max-render-height", 1600), 256, 4096);
        this.fps = clamp(c.getInt("screens.fps", 4), 1, 10);
        this.jpegQuality = clamp(c.getInt("screens.jpeg-quality", 75), 30, 95);
        this.viewDistance = clamp(c.getInt("screens.view-distance", 48), 8, 128);
        this.idlePauseSeconds = clamp(c.getInt("screens.idle-pause-seconds", 20), 0, 3600);
        this.hoverUpdates = c.getBoolean("screens.hover-updates", true);

        Set<String> schemes = new LinkedHashSet<>();
        for (String scheme : c.getStringList("security.allowed-schemes")) {
            if (scheme != null && !scheme.isBlank()) {
                schemes.add(scheme.trim().toLowerCase(Locale.ROOT));
            }
        }
        if (schemes.isEmpty()) {
            schemes.add("http");
            schemes.add("https");
        }
        this.allowedSchemes = Collections.unmodifiableSet(schemes);
        this.allowPrivateAddresses = c.getBoolean("security.allow-private-addresses", false);
    }

    public int capturePeriodMillis() {
        return Math.max(100, 1000 / fps);
    }

    public int pushIntervalTicks() {
        return Math.max(1, (int) Math.round(20.0 / fps));
    }

    public int maxTilesPerScreen() {
        return maxWidth * maxHeight;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
