package io.github.webscreen.screen;

import io.github.webscreen.browser.BrowserPage;
import io.github.webscreen.browser.BrowserService;
import io.github.webscreen.config.PluginConfig;
import io.github.webscreen.render.EncodedFrame;
import io.github.webscreen.render.FrameEncoder;
import org.bukkit.plugin.java.JavaPlugin;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * One browser page plus its capture loop. All Chrome calls are made off the
 * Minecraft main thread.
 */
public final class ScreenBrowser implements AutoCloseable {

    private final JavaPlugin plugin;
    private final WebScreen screen;
    private final BrowserService browser;
    private final PluginConfig config;
    private final FrameEncoder encoder;
    private final ExecutorService actionExecutor;
    private final AtomicBoolean capturing = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final AtomicBoolean starting = new AtomicBoolean();
    private final AtomicBoolean restartScheduled = new AtomicBoolean();
    private final AtomicBoolean forceCapture = new AtomicBoolean();
    private final AtomicInteger failures = new AtomicInteger();
    private final AtomicInteger startAttempts = new AtomicInteger();

    private volatile BrowserPage page;
    private volatile boolean active = true;
    private volatile ScheduledFuture<?> captureTask;

    public ScreenBrowser(JavaPlugin plugin, WebScreen screen, BrowserService browser,
                         PluginConfig config, FrameEncoder encoder) {
        this.plugin = plugin;
        this.screen = screen;
        this.browser = browser;
        this.config = config;
        this.encoder = encoder;
        this.actionExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "WebScreen-Action-" + screen.name());
            thread.setDaemon(true);
            return thread;
        });
    }

    public void start() {
        active = true;
        startPage();
    }

    public void setActive(boolean active) {
        this.active = active;
        if (active && page == null && !closed.get()) {
            startPage();
        }
    }

    public boolean isActive() {
        return active;
    }

    private void startPage() {
        if (closed.get() || !starting.compareAndSet(false, true)) {
            return;
        }
        browser.createPage(screen.url(), screen.renderWidth(), screen.renderHeight())
                .whenComplete((created, error) -> {
                    starting.set(false);
                    if (closed.get()) {
                        if (created != null) {
                            browser.closePage(created);
                        }
                        return;
                    }
                    if (error != null) {
                        handleStartFailure(error);
                        return;
                    }
                    BrowserPage old = page;
                    page = created;
                    created.setNavigationListener(screen::updateCurrentUrl);
                    if (old != null) {
                        browser.closePage(old);
                    }
                    failures.set(0);
                    startAttempts.set(0);
                    scheduleCapture();
                    captureNow();
                });
    }

    private void scheduleCapture() {
        ScheduledFuture<?> old = captureTask;
        if (old != null) {
            old.cancel(false);
        }
        captureTask = browser.captureExecutor().scheduleAtFixedRate(
                this::captureNow,
                0,
                config.capturePeriodMillis(),
                TimeUnit.MILLISECONDS
        );
    }

    private void captureNow() {
        if (closed.get()) {
            return;
        }
        if (!active && !forceCapture.getAndSet(false)) {
            return;
        }
        BrowserPage current = page;
        if (current == null || !capturing.compareAndSet(false, true)) {
            return;
        }
        try {
            if (current.isCrashed()) {
                throw new IllegalStateException("网页渲染进程已崩溃");
            }
            byte[] jpeg = current.screenshotJpeg();
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
            if (image == null) {
                throw new IllegalStateException("无法解码浏览器截图");
            }
            EncodedFrame frame = encoder.encode(image, screen.width(), screen.height());
            screen.offerFrame(frame);
            failures.set(0);
        } catch (Throwable throwable) {
            int count = failures.incrementAndGet();
            if (count == 1 || count % 10 == 0) {
                plugin.getLogger().log(Level.FINE, "WebScreen " + screen.name() + " 截图失败", throwable);
            }
            if (count >= 5) {
                screen.reportBrowserError("截图失败: " + shortMessage(throwable));
            }
            if (count == 5) {
                plugin.getLogger().warning("WebScreen " + screen.name() + " 连续截图失败: " + shortMessage(throwable));
                plugin.getLogger().log(Level.FINE, "截图失败详情", throwable);
            }
            if (count >= 10) {
                restartLater("连续截图失败");
            }
        } finally {
            capturing.set(false);
        }
    }

    private void handleStartFailure(Throwable error) {
        String message = shortMessage(error);
        plugin.getLogger().warning("WebScreen " + screen.name() + " 无法打开网页: " + message);
        plugin.getLogger().log(Level.FINE, "浏览器启动失败详情", error);
        screen.reportBrowserError("无法打开网页: " + message);
        int attempts = startAttempts.incrementAndGet();
        if (attempts <= 2 && active && !closed.get()) {
            browser.captureExecutor().schedule(this::startPage, 5, TimeUnit.SECONDS);
        }
    }

    private void restartLater(String reason) {
        if (!restartScheduled.compareAndSet(false, true) || closed.get()) {
            return;
        }
        plugin.getLogger().warning("WebScreen " + screen.name() + " 将重启网页: " + reason);
        browser.captureExecutor().schedule(() -> {
            restartScheduled.set(false);
            if (closed.get()) {
                return;
            }
            BrowserPage old = page;
            page = null;
            if (old != null) {
                browser.closePage(old);
            }
            failures.set(0);
            startPage();
        }, 5, TimeUnit.SECONDS);
    }

    public void navigate(String url) {
        runAction("导航", page -> {
            page.navigate(url);
            forceCapture.set(true);
        });
    }

    public void reload() {
        runAction("刷新", page -> {
            page.reload();
            forceCapture.set(true);
        });
    }

    public void back() {
        runAction("后退", page -> {
            page.historyBack();
            forceCapture.set(true);
        });
    }

    public void forward() {
        runAction("前进", page -> {
            page.historyForward();
            forceCapture.set(true);
        });
    }

    public void click(int x, int y, String button) {
        runAction("点击", page -> page.click(x, y, button));
    }

    public void move(int x, int y) {
        runAction("移动鼠标", page -> page.move(x, y));
    }

    public void scroll(int deltaY) {
        runAction("滚动", page -> page.scroll(deltaY));
    }

    public void type(String text) {
        runAction("输入文字", page -> page.insertText(text));
    }

    public void key(String key) {
        runAction("按键", page -> page.pressKey(key));
    }

    private void runAction(String description, PageAction action) {
        if (closed.get()) {
            return;
        }
        actionExecutor.execute(() -> {
            BrowserPage current = page;
            if (current == null) {
                return;
            }
            try {
                action.run(current);
            } catch (Throwable throwable) {
                plugin.getLogger().log(Level.FINE,
                        "WebScreen " + screen.name() + " " + description + "失败", throwable);
            }
        });
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        active = false;
        ScheduledFuture<?> task = captureTask;
        if (task != null) {
            task.cancel(false);
        }
        actionExecutor.shutdownNow();
        BrowserPage current = page;
        page = null;
        if (current != null) {
            browser.closePage(current);
        }
    }

    private static String shortMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        if (message == null || message.isBlank()) {
            message = current.getClass().getSimpleName();
        }
        return message.length() > 240 ? message.substring(0, 237) + "..." : message;
    }

    @FunctionalInterface
    private interface PageAction {
        void run(BrowserPage page) throws Exception;
    }
}
