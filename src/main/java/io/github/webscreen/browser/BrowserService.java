package io.github.webscreen.browser;

import com.google.gson.JsonObject;
import io.github.webscreen.config.PluginConfig;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;

/**
 * Owns one headless Edge/Chrome process and creates isolated browser contexts
 * and pages through CDP. All browser management commands run on a single
 * control thread, so target creation and teardown never race.
 */
public final class BrowserService implements AutoCloseable {

    private final JavaPlugin plugin;
    private final PluginConfig config;
    private final Path profileDir;
    private final Path logFile;
    private final Path pidFile;
    private final ExecutorService controlExecutor;
    private final ScheduledExecutorService captureExecutor;
    private final Object startLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean();

    private CompletableFuture<Void> startFuture;
    private Process process;
    private CdpClient client;

    public BrowserService(JavaPlugin plugin, PluginConfig config) {
        this.plugin = plugin;
        this.config = config;
        Path data = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
        this.profileDir = data.resolve("browser-profile");
        this.logFile = data.resolve("browser.log");
        this.pidFile = data.resolve("browser.pid");
        this.controlExecutor = Executors.newSingleThreadExecutor(daemonFactory("WebScreen-Browser"));
        this.captureExecutor = Executors.newScheduledThreadPool(2, daemonFactory("WebScreen-Capture"));
    }

    public ScheduledExecutorService captureExecutor() {
        return captureExecutor;
    }

    public boolean isRunning() {
        CdpClient c = client;
        return c != null && c.isOpen();
    }

    public CompletableFuture<Void> ensureStarted() {
        synchronized (startLock) {
            if (closed.get()) {
                return CompletableFuture.failedFuture(new CdpException("浏览器服务已关闭"));
            }
            if (startFuture != null) {
                if (!startFuture.isDone()) {
                    return startFuture;
                }
                if (!startFuture.isCompletedExceptionally() && isRunning()) {
                    return startFuture;
                }
            }

            CompletableFuture<Void> next = new CompletableFuture<>();
            startFuture = next;
            controlExecutor.execute(() -> {
                try {
                    if (client != null) {
                        try {
                            client.close();
                        } catch (Throwable ignored) {
                            // ignore
                        }
                        client = null;
                    }
                    killBrowser();
                    launchBrowser();
                    next.complete(null);
                } catch (Throwable throwable) {
                    try {
                        killBrowser();
                    } catch (Throwable ignored) {
                        // Best effort.
                    }
                    next.completeExceptionally(throwable);
                }
            });
            return next;
        }
    }

    public CompletableFuture<BrowserPage> createPage(String url, int width, int height) {
        return ensureStarted().thenCompose(ready -> {
            CompletableFuture<BrowserPage> pageFuture = new CompletableFuture<>();
            controlExecutor.execute(() -> {
                String contextId = null;
                String targetId = null;
                try {
                    JsonObject context = client.send("Target.createBrowserContext", new JsonObject());
                    contextId = context.get("browserContextId").getAsString();

                    JsonObject target = new JsonObject();
                    target.addProperty("url", "about:blank");
                    target.addProperty("browserContextId", contextId);
                    JsonObject targetResult = client.send("Target.createTarget", target);
                    targetId = targetResult.get("targetId").getAsString();

                    JsonObject attach = new JsonObject();
                    attach.addProperty("targetId", targetId);
                    attach.addProperty("flatten", true);
                    JsonObject attachResult = client.send("Target.attachToTarget", attach);
                    String sessionId = attachResult.get("sessionId").getAsString();

                    BrowserPage page = new BrowserPage(client, sessionId, targetId, contextId, width, height, config);
                    page.initialize();
                    page.navigate(url);
                    pageFuture.complete(page);
                } catch (Throwable throwable) {
                    if (targetId != null) {
                        try {
                            JsonObject closeTarget = new JsonObject();
                            closeTarget.addProperty("targetId", targetId);
                            client.send("Target.closeTarget", closeTarget);
                        } catch (Throwable ignored) {
                            // ignore
                        }
                    }
                    if (contextId != null) {
                        try {
                            JsonObject dispose = new JsonObject();
                            dispose.addProperty("browserContextId", contextId);
                            client.send("Target.disposeBrowserContext", dispose);
                        } catch (Throwable ignoredDispose) {
                            // ignore
                        }
                    }
                    pageFuture.completeExceptionally(unwrap(throwable));
                }
            });
            return pageFuture;
        });
    }

    public void closePage(BrowserPage page) {
        if (page == null) {
            return;
        }
        if (closed.get()) {
            return;
        }
        controlExecutor.execute(() -> {
            try {
                page.close();
            } catch (Throwable throwable) {
                plugin.getLogger().log(Level.FINE, "关闭网页失败", throwable);
            }
        });
    }

    private void launchBrowser() throws Exception {
        Files.createDirectories(profileDir);
        Files.createDirectories(logFile.getParent());

        String executable = findBrowserExecutable();
        killStaleBrowser();
        try {
            Files.deleteIfExists(profileDir.resolve("DevToolsActivePort"));
        } catch (IOException ignored) {
            // Chrome may still be shutting down; the new launch will report it.
        }

        List<String> command = buildCommand(executable);
        Files.writeString(logFile, "=== WebScreen browser launch ===\n" + String.join("\n", command) + "\n\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

        ProcessBuilder builder = new ProcessBuilder(command);
        builder.redirectErrorStream(true);
        builder.redirectOutput(ProcessBuilder.Redirect.appendTo(logFile.toFile()));
        process = builder.start();
        Files.writeString(pidFile, Long.toString(process.pid()), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);

        Path portFile = profileDir.resolve("DevToolsActivePort");
        long deadline = System.currentTimeMillis() + config.browserStartupTimeoutSeconds * 1000L;
        long lastProcessCheck = System.currentTimeMillis();
        int port = -1;
        String browserPath = null;
        while (System.currentTimeMillis() < deadline) {
            if (Files.isRegularFile(portFile)) {
                try {
                    List<String> lines = Files.readAllLines(portFile, StandardCharsets.UTF_8);
                    if (!lines.isEmpty()) {
                        port = Integer.parseInt(lines.get(0).trim());
                        if (lines.size() > 1) {
                            browserPath = lines.get(1).trim();
                        }
                        if (port > 0 && browserPath != null && !browserPath.isBlank()) {
                            break;
                        }
                    }
                } catch (Exception ignored) {
                    // The file is being written; retry.
                }
            }

            // Edge/Chrome's launcher process often exits after handing off to
            // the real browser process, so check for a live process with our
            // profile rather than relying on the direct child.
            if (System.currentTimeMillis() - lastProcessCheck > 10000) {
                lastProcessCheck = System.currentTimeMillis();
                if (!process.isAlive() && !hasBrowserProcessWithProfile()) {
                    throw new CdpException("浏览器进程已退出。\n" + tailLog());
                }
            }
            Thread.sleep(100);
        }

        if (port <= 0 || browserPath == null || browserPath.isBlank()) {
            throw new CdpException("浏览器启动超时（" + config.browserStartupTimeoutSeconds + " 秒）。\n" + tailLog());
        }

        URI endpoint = URI.create("ws://127.0.0.1:" + port + browserPath);
        CdpClient newClient = new CdpClient(endpoint, plugin.getLogger());
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                newClient.connect(Duration.ofSeconds(10));
                last = null;
                break;
            } catch (Exception ex) {
                last = ex;
                Thread.sleep(250);
            }
        }
        if (last != null) {
            throw new CdpException("无法连接浏览器调试端口: " + last.getMessage(), last);
        }
        this.client = newClient;

        try {
            JsonObject download = new JsonObject();
            download.addProperty("behavior", "deny");
            download.addProperty("eventsEnabled", false);
            client.send("Browser.setDownloadBehavior", download);
        } catch (Throwable ignored) {
            // Not all Chromium variants support this.
        }

        if (config.browserDebug) {
            try {
                JsonObject version = client.send("Browser.getVersion", new JsonObject());
                plugin.getLogger().info("WebScreen 浏览器: " + version);
            } catch (Throwable ignored) {
                // Not fatal.
            }
        }
        plugin.getLogger().info("WebScreen 无头浏览器已启动（端口 " + port + "）");
    }

    private List<String> buildCommand(String executable) {
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.add("legacy".equalsIgnoreCase(config.headlessMode) ? "--headless" : "--headless=new");
        command.add("--remote-debugging-port=0");
        command.add("--remote-debugging-address=127.0.0.1");
        command.add("--remote-allow-origins=*");
        command.add("--user-data-dir=" + profileDir);
        command.add("--no-first-run");
        command.add("--no-default-browser-check");
        command.add("--disable-extensions");
        command.add("--disable-sync");
        command.add("--disable-component-update");
        command.add("--disable-background-networking");
        command.add("--disable-breakpad");
        command.add("--disable-crash-reporter");
        command.add("--disable-client-side-phishing-detection");
        command.add("--disable-default-apps");
        command.add("--disable-translate");
        command.add("--disable-background-timer-throttling");
        command.add("--disable-renderer-backgrounding");
        command.add("--disable-backgrounding-occluded-windows");
        command.add("--disable-features=CalculateNativeWinOcclusion,TranslateUI,MediaRouter,OptimizationHints");
        command.add("--disable-hang-monitor");
        command.add("--disable-ipc-flooding-protection");
        command.add("--metrics-recording-only");
        command.add("--mute-audio");
        command.add("--hide-scrollbars");
        command.add("--force-device-scale-factor=1");
        command.add("--window-size=1280,720");
        command.add("--disable-gpu");
        command.add("--lang=" + (config.locale == null || config.locale.isBlank() ? "zh-CN" : config.locale));

        if (config.noSandbox) {
            command.add("--no-sandbox");
        }
        if (config.proxy != null) {
            command.add("--proxy-server=" + config.proxy);
        }
        if (config.userAgent != null) {
            command.add("--user-agent=" + config.userAgent);
        }
        if (config.ignoreCertificateErrors) {
            command.add("--ignore-certificate-errors");
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("win")) {
            command.add("--disable-dev-shm-usage");
            command.add("--password-store=basic");
        }
        if (os.contains("mac")) {
            command.add("--use-mock-keychain");
        }
        command.addAll(config.browserExtraArgs);
        command.add("about:blank");
        return command;
    }

    private String findBrowserExecutable() {
        if (config.browserExecutable != null) {
            Path configured = Path.of(config.browserExecutable);
            if (Files.isRegularFile(configured)) {
                return configured.toAbsolutePath().toString();
            }
            throw new CdpException("browser.executable 不存在: " + config.browserExecutable);
        }

        String fromEnv = System.getenv("WEBSCREEN_BROWSER");
        if (fromEnv != null && !fromEnv.isBlank() && Files.isRegularFile(Path.of(fromEnv))) {
            return Path.of(fromEnv).toAbsolutePath().toString();
        }

        List<String> candidates = new ArrayList<>();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            String programFiles = System.getenv("ProgramFiles");
            String programFilesX86 = System.getenv("ProgramFiles(x86)");
            String localAppData = System.getenv("LOCALAPPDATA");
            addCandidate(candidates, programFilesX86, "Microsoft\\Edge\\Application\\msedge.exe");
            addCandidate(candidates, programFiles, "Microsoft\\Edge\\Application\\msedge.exe");
            addCandidate(candidates, localAppData, "Microsoft\\Edge\\Application\\msedge.exe");
            addCandidate(candidates, programFiles, "Google\\Chrome\\Application\\chrome.exe");
            addCandidate(candidates, programFilesX86, "Google\\Chrome\\Application\\chrome.exe");
            addCandidate(candidates, localAppData, "Google\\Chrome\\Application\\chrome.exe");
        } else if (os.contains("mac")) {
            candidates.add("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge");
            candidates.add("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
            candidates.add("/Applications/Chromium.app/Contents/MacOS/Chromium");
        } else {
            candidates.add("/usr/bin/microsoft-edge");
            candidates.add("/usr/bin/google-chrome");
            candidates.add("/usr/bin/google-chrome-stable");
            candidates.add("/usr/bin/chromium");
            candidates.add("/usr/bin/chromium-browser");
            candidates.add("/snap/bin/chromium");
        }

        for (String candidate : candidates) {
            if (candidate != null && Files.isRegularFile(Path.of(candidate))) {
                return candidate;
            }
        }
        throw new CdpException("找不到 Edge/Chrome。请安装浏览器，或在 config.yml 设置 browser.executable。");
    }

    private static void addCandidate(List<String> candidates, String base, String relative) {
        if (base != null && !base.isBlank()) {
            candidates.add(Path.of(base, relative).toString());
        }
    }

    private void killStaleBrowser() {
        try {
            if (Files.isRegularFile(pidFile)) {
                String text = Files.readString(pidFile, StandardCharsets.UTF_8).trim();
                long pid = Long.parseLong(text);
                ProcessHandle.of(pid).ifPresent(handle -> {
                    String commandLine = handle.info().commandLine().orElse("");
                    if (usesProfile(commandLine)) {
                        handle.descendants().forEach(ProcessHandle::destroyForcibly);
                        handle.destroyForcibly();
                    }
                });
                Files.deleteIfExists(pidFile);
            }
        } catch (Exception ignored) {
            // Best effort.
        }

        killProcessesWithProfile();
        try {
            Thread.sleep(300);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean hasBrowserProcessWithProfile() {
        try {
            return ProcessHandle.allProcesses()
                    .anyMatch(handle -> handle.info().commandLine()
                            .map(this::usesProfile)
                            .orElse(false));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void killProcessesWithProfile() {
        try {
            List<ProcessHandle> handles = ProcessHandle.allProcesses()
                    .filter(handle -> handle.info().commandLine()
                            .map(this::usesProfile)
                            .orElse(false))
                    .toList();
            for (ProcessHandle handle : handles) {
                handle.descendants().forEach(ProcessHandle::destroyForcibly);
                handle.destroyForcibly();
            }
        } catch (Throwable ignored) {
            // Some processes cannot be inspected; ignore.
        }
    }

    private boolean usesProfile(String commandLine) {
        if (commandLine == null) {
            return false;
        }
        String normalized = commandLine.replace("\"", "");
        return normalized.contains("--user-data-dir=" + profileDir.toAbsolutePath());
    }

    private void killBrowser() {
        Process p = process;
        process = null;
        if (p != null) {
            try {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
            } catch (Throwable ignored) {
                // ignore
            }
            p.destroyForcibly();
            try {
                p.waitFor(3, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
        // The direct child is often just Edge's launcher; kill the real
        // browser process (and its renderers) by profile marker as well.
        killProcessesWithProfile();
        try {
            Files.deleteIfExists(pidFile);
        } catch (IOException ignored) {
            // ignore
        }
    }

    private String tailLog() {
        try {
            if (!Files.isRegularFile(logFile)) {
                return "(没有浏览器日志)";
            }
            List<String> lines = Files.readAllLines(logFile, StandardCharsets.UTF_8);
            int from = Math.max(0, lines.size() - 25);
            return String.join("\n", lines.subList(from, lines.size()));
        } catch (Exception ex) {
            return "(无法读取浏览器日志: " + ex.getMessage() + ")";
        }
    }

    private static Throwable unwrap(Throwable throwable) {
        if (throwable instanceof java.util.concurrent.CompletionException && throwable.getCause() != null) {
            return throwable.getCause();
        }
        return throwable;
    }

    private static ThreadFactory daemonFactory(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        CdpClient c = client;
        client = null;
        if (c != null) {
            try {
                c.close();
            } catch (Throwable ignored) {
                // ignore
            }
        }
        killBrowser();
        controlExecutor.shutdownNow();
        captureExecutor.shutdownNow();
        plugin.getLogger().info("WebScreen 浏览器已关闭");
    }
}
