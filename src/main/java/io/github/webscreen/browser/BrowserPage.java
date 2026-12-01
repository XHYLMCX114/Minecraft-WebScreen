package io.github.webscreen.browser;

import com.google.gson.JsonObject;
import io.github.webscreen.config.PluginConfig;

import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

public final class BrowserPage {

    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration SCREENSHOT_TIMEOUT = Duration.ofSeconds(30);

    private final CdpClient client;
    private final String sessionId;
    private final String targetId;
    private final String contextId;
    private final int width;
    private final int height;
    private final PluginConfig config;
    private final Consumer<CdpEvent> eventHandler;
    private volatile boolean closed;
    private volatile boolean crashed;
    private volatile double lastMouseX;
    private volatile double lastMouseY;
    private volatile Consumer<String> navigationListener;

    public BrowserPage(CdpClient client, String sessionId, String targetId, String contextId,
                       int width, int height, PluginConfig config) {
        this.client = client;
        this.sessionId = sessionId;
        this.targetId = targetId;
        this.contextId = contextId;
        this.width = width;
        this.height = height;
        this.config = config;
        this.lastMouseX = width / 2.0;
        this.lastMouseY = height / 2.0;
        this.eventHandler = this::onEvent;
    }

    public void initialize() {
        send("Page.enable", new JsonObject());
        send("Runtime.enable", new JsonObject());
        send("Network.enable", new JsonObject());

        JsonObject metrics = new JsonObject();
        metrics.addProperty("width", width);
        metrics.addProperty("height", height);
        metrics.addProperty("deviceScaleFactor", 1);
        metrics.addProperty("mobile", false);
        metrics.addProperty("screenWidth", width);
        metrics.addProperty("screenHeight", height);
        send("Emulation.setDeviceMetricsOverride", metrics);

        try {
            JsonObject focus = new JsonObject();
            focus.addProperty("enabled", true);
            send("Emulation.setFocusEmulationEnabled", focus);
        } catch (CdpException ignored) {
            // Older browser; not fatal.
        }

        if (config.locale != null && !config.locale.isBlank()) {
            try {
                JsonObject locale = new JsonObject();
                locale.addProperty("locale", config.locale);
                send("Emulation.setLocaleOverride", locale);
            } catch (CdpException ignored) {
                // Older browser; not fatal.
            }
        }

        if (config.userAgent != null && !config.userAgent.isBlank()) {
            JsonObject ua = new JsonObject();
            ua.addProperty("userAgent", config.userAgent);
            if (config.locale != null && !config.locale.isBlank()) {
                ua.addProperty("acceptLanguage", config.locale);
            }
            try {
                send("Network.setUserAgentOverride", ua);
            } catch (CdpException ignored) {
                // Not fatal.
            }
        }

        if (config.blockPopups) {
            JsonObject script = new JsonObject();
            script.addProperty("source", """
                    (function() {
                      try {
                        window.open = function(url, name, features) {
                          try {
                            if (url) {
                              var s = String(url);
                              if (s === 'about:blank') return null;
                              var relative = s.indexOf(':') < 0;
                              if (/^(https?:)?\\/\\//i.test(s) || relative) {
                                window.location.href = s;
                                return window;
                              }
                            }
                          } catch (e) {}
                          return null;
                        };
                      } catch (e) {}
                      try {
                        window.addEventListener('click', function(e) {
                          var node = e.target;
                          while (node && node.tagName !== 'A') node = node.parentElement;
                          if (node && node.target === '_blank') node.target = '_self';
                        }, true);
                      } catch (e) {}
                    })();
                    """);
            try {
                send("Page.addScriptToEvaluateOnNewDocument", script);
            } catch (CdpException ignored) {
                // Not fatal.
            }
        }

        client.addEventHandler(eventHandler);
    }

    public void navigate(String url) {
        JsonObject params = new JsonObject();
        params.addProperty("url", url);
        JsonObject result = send("Page.navigate", params);
        if (result.has("errorText") && !result.get("errorText").isJsonNull()) {
            throw new CdpException("网页加载失败: " + result.get("errorText").getAsString());
        }
        waitUntilReady();
    }

    public void reload() {
        JsonObject params = new JsonObject();
        params.addProperty("ignoreCache", false);
        send("Page.reload", params);
    }

    public void historyBack() {
        evaluate("history.back()");
    }

    public void historyForward() {
        evaluate("history.forward()");
    }

    public byte[] screenshotJpeg() {
        JsonObject params = new JsonObject();
        params.addProperty("format", "jpeg");
        params.addProperty("quality", config.jpegQuality);
        params.addProperty("fromSurface", true);
        params.addProperty("captureBeyondViewport", false);
        JsonObject result = send("Page.captureScreenshot", params, SCREENSHOT_TIMEOUT);
        if (!result.has("data")) {
            throw new CdpException("浏览器没有返回截图");
        }
        return Base64.getDecoder().decode(result.get("data").getAsString());
    }

    public void click(int x, int y, String button) {
        String normalized = "right".equalsIgnoreCase(button) ? "right" : "left";
        int buttons = "right".equals(normalized) ? 2 : 1;
        move(x, y);
        sendMouse("mousePressed", x, y, normalized, buttons);
        sendMouse("mouseReleased", x, y, normalized, 0);
    }

    public void move(int x, int y) {
        lastMouseX = x;
        lastMouseY = y;
        sendMouse("mouseMoved", x, y, "none", 0);
    }

    public void scroll(int deltaY) {
        JsonObject params = new JsonObject();
        params.addProperty("type", "mouseWheel");
        params.addProperty("x", lastMouseX);
        params.addProperty("y", lastMouseY);
        params.addProperty("deltaX", 0);
        params.addProperty("deltaY", deltaY);
        send("Input.dispatchMouseEvent", params);
    }

    public void insertText(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        JsonObject params = new JsonObject();
        params.addProperty("text", text);
        send("Input.insertText", params);
    }

    public void pressKey(String key) {
        KeySpec spec = keySpec(key);
        if (spec == null) {
            throw new IllegalArgumentException("不支持的按键: " + key);
        }

        JsonObject down = new JsonObject();
        down.addProperty("type", "keyDown");
        down.addProperty("key", spec.key());
        down.addProperty("code", spec.code());
        down.addProperty("windowsVirtualKeyCode", spec.vk());
        down.addProperty("nativeVirtualKeyCode", spec.vk());
        if (spec.text() != null) {
            down.addProperty("text", spec.text());
            down.addProperty("unmodifiedText", spec.text());
        }
        send("Input.dispatchKeyEvent", down);

        JsonObject up = new JsonObject();
        up.addProperty("type", "keyUp");
        up.addProperty("key", spec.key());
        up.addProperty("code", spec.code());
        up.addProperty("windowsVirtualKeyCode", spec.vk());
        up.addProperty("nativeVirtualKeyCode", spec.vk());
        send("Input.dispatchKeyEvent", up);
    }

    public boolean isCrashed() {
        return crashed || closed;
    }

    public void setNavigationListener(Consumer<String> navigationListener) {
        this.navigationListener = navigationListener;
    }

    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        client.removeEventHandler(eventHandler);
        try {
            JsonObject params = new JsonObject();
            params.addProperty("targetId", targetId);
            client.send("Target.closeTarget", params);
        } catch (Throwable ignored) {
            // Best effort.
        }
        try {
            JsonObject params = new JsonObject();
            params.addProperty("browserContextId", contextId);
            client.send("Target.disposeBrowserContext", params);
        } catch (Throwable ignored) {
            // Best effort.
        }
    }

    public String targetId() {
        return targetId;
    }

    public String contextId() {
        return contextId;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    private void waitUntilReady() {
        long deadline = System.currentTimeMillis() + config.pageLoadTimeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline && !closed && !crashed) {
            try {
                JsonObject result = send("Runtime.evaluate", expression("document.readyState"));
                if (result.has("result") && result.getAsJsonObject("result").has("value")) {
                    String state = result.getAsJsonObject("result").get("value").getAsString();
                    if ("complete".equals(state)) {
                        return;
                    }
                }
            } catch (CdpException ex) {
                if (ex.getMessage() != null && ex.getMessage().contains("Execution context was destroyed")) {
                    // Navigation replaced the context; keep waiting.
                } else {
                    throw ex;
                }
            }
            sleep(100);
        }
    }

    private JsonObject evaluate(String expression) {
        JsonObject result = send("Runtime.evaluate", expression(expression));
        if (result.has("exceptionDetails")) {
            JsonObject details = result.getAsJsonObject("exceptionDetails");
            String text = details.has("text") ? details.get("text").getAsString() : details.toString();
            throw new CdpException("网页脚本执行失败: " + text);
        }
        return result;
    }

    private static JsonObject expression(String expression) {
        JsonObject params = new JsonObject();
        params.addProperty("expression", expression);
        params.addProperty("returnByValue", true);
        params.addProperty("awaitPromise", true);
        params.addProperty("userGesture", true);
        return params;
    }

    private void onEvent(CdpEvent event) {
        if (!sessionId.equals(event.sessionId())) {
            return;
        }
        switch (event.method()) {
            case "Page.javascriptDialogOpening" -> CompletableFuture.runAsync(() -> {
                try {
                    JsonObject params = new JsonObject();
                    params.addProperty("accept", true);
                    send("Page.handleJavaScriptDialog", params);
                } catch (Throwable ignored) {
                    // Page may have gone away.
                }
            });
            case "Inspector.targetCrashed" -> crashed = true;
            case "Page.frameNavigated" -> {
                JsonObject frame = event.params().getAsJsonObject("frame");
                if (frame != null && !frame.has("parentId") && frame.has("url")) {
                    Consumer<String> listener = navigationListener;
                    if (listener != null) {
                        listener.accept(frame.get("url").getAsString());
                    }
                }
            }
            default -> {
            }
        }
    }

    private void sendMouse(String type, int x, int y, String button, int buttons) {
        JsonObject params = new JsonObject();
        params.addProperty("type", type);
        params.addProperty("x", x);
        params.addProperty("y", y);
        params.addProperty("button", button);
        params.addProperty("buttons", buttons);
        params.addProperty("clickCount", "mouseMoved".equals(type) ? 0 : 1);
        params.addProperty("pointerType", "mouse");
        send("Input.dispatchMouseEvent", params);
    }

    private JsonObject send(String method, JsonObject params) {
        return send(method, params, COMMAND_TIMEOUT);
    }

    private JsonObject send(String method, JsonObject params, Duration timeout) {
        if (closed) {
            throw new CdpException("页面已关闭");
        }
        return client.send(sessionId, method, params, timeout);
    }

    private static KeySpec keySpec(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "enter", "return" -> new KeySpec("Enter", "Enter", 13, "\r");
            case "tab" -> new KeySpec("Tab", "Tab", 9, null);
            case "escape", "esc" -> new KeySpec("Escape", "Escape", 27, null);
            case "backspace" -> new KeySpec("Backspace", "Backspace", 8, null);
            case "delete", "del" -> new KeySpec("Delete", "Delete", 46, null);
            case "arrowup", "up" -> new KeySpec("ArrowUp", "ArrowUp", 38, null);
            case "arrowdown", "down" -> new KeySpec("ArrowDown", "ArrowDown", 40, null);
            case "arrowleft", "left" -> new KeySpec("ArrowLeft", "ArrowLeft", 37, null);
            case "arrowright", "right" -> new KeySpec("ArrowRight", "ArrowRight", 39, null);
            case "pageup" -> new KeySpec("PageUp", "PageUp", 33, null);
            case "pagedown" -> new KeySpec("PageDown", "PageDown", 34, null);
            case "home" -> new KeySpec("Home", "Home", 36, null);
            case "end" -> new KeySpec("End", "End", 35, null);
            case "space" -> new KeySpec(" ", "Space", 32, " ");
            default -> null;
        };
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private record KeySpec(String key, String code, int vk, String text) {
    }
}
