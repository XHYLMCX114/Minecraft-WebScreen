package io.github.webscreen.browser;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Minimal Chrome DevTools Protocol client over a single WebSocket.
 */
public final class CdpClient implements AutoCloseable {

    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(20);

    private final URI uri;
    private final Logger logger;
    private final HttpClient httpClient;
    private final AtomicInteger nextId = new AtomicInteger();
    private final Map<Integer, CompletableFuture<JsonObject>> pending = new ConcurrentHashMap<>();
    private final List<Consumer<CdpEvent>> eventHandlers = new CopyOnWriteArrayList<>();
    private final Object sendLock = new Object();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile WebSocket socket;

    public CdpClient(URI uri, Logger logger) {
        this.uri = uri;
        this.logger = logger;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public void connect(Duration timeout) throws Exception {
        WebSocket ws = httpClient.newWebSocketBuilder()
                .connectTimeout(timeout)
                .buildAsync(uri, new Listener())
                .get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        this.socket = ws;
    }

    public boolean isOpen() {
        WebSocket ws = socket;
        return !closed.get() && ws != null && !ws.isOutputClosed();
    }

    public void addEventHandler(Consumer<CdpEvent> handler) {
        eventHandlers.add(handler);
    }

    public void removeEventHandler(Consumer<CdpEvent> handler) {
        eventHandlers.remove(handler);
    }

    public JsonObject send(String method, JsonObject params) {
        return send(null, method, params, DEFAULT_TIMEOUT);
    }

    public JsonObject send(String method, JsonObject params, Duration timeout) {
        return send(null, method, params, timeout);
    }

    public JsonObject send(String sessionId, String method, JsonObject params, Duration timeout) {
        WebSocket ws = socket;
        if (ws == null || closed.get()) {
            throw new CdpException("浏览器连接已关闭");
        }

        int id = nextId.incrementAndGet();
        JsonObject request = new JsonObject();
        request.addProperty("id", id);
        request.addProperty("method", method);
        if (params != null) {
            request.add("params", params);
        }
        if (sessionId != null) {
            request.addProperty("sessionId", sessionId);
        }

        CompletableFuture<JsonObject> future = new CompletableFuture<>();
        pending.put(id, future);

        try {
            synchronized (sendLock) {
                ws.sendText(request.toString(), true).get(5, TimeUnit.SECONDS);
            }
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (CdpException ex) {
            pending.remove(id);
            throw ex;
        } catch (Exception ex) {
            pending.remove(id);
            throw new CdpException("CDP 调用失败: " + method + " (" + ex.getMessage() + ")", ex);
        }
    }

    private void handleMessage(String text) {
        JsonObject message;
        try {
            message = JsonParser.parseString(text).getAsJsonObject();
        } catch (Exception ex) {
            logger.log(Level.FINE, "无法解析 CDP 消息", ex);
            return;
        }

        JsonElement idElement = message.get("id");
        if (idElement != null && idElement.isJsonPrimitive()) {
            int id = idElement.getAsInt();
            CompletableFuture<JsonObject> future = pending.remove(id);
            if (future == null) {
                return;
            }
            JsonElement error = message.get("error");
            if (error != null && error.isJsonObject()) {
                JsonObject errorObject = error.getAsJsonObject();
                String errorMessage = errorObject.has("message")
                        ? errorObject.get("message").getAsString()
                        : errorObject.toString();
                int code = errorObject.has("code") ? errorObject.get("code").getAsInt() : 0;
                future.completeExceptionally(new CdpException(errorMessage, code));
            } else {
                JsonElement result = message.get("result");
                future.complete(result != null && result.isJsonObject() ? result.getAsJsonObject() : new JsonObject());
            }
            return;
        }

        JsonElement methodElement = message.get("method");
        if (methodElement == null || !methodElement.isJsonPrimitive()) {
            return;
        }

        String method = methodElement.getAsString();
        String sessionId = message.has("sessionId") ? message.get("sessionId").getAsString() : null;
        JsonObject params = message.has("params") && message.get("params").isJsonObject()
                ? message.getAsJsonObject("params")
                : new JsonObject();
        CdpEvent event = new CdpEvent(method, sessionId, params);
        for (Consumer<CdpEvent> handler : eventHandlers) {
            try {
                handler.accept(event);
            } catch (Throwable throwable) {
                logger.log(Level.FINE, "CDP 事件处理器异常: " + method, throwable);
            }
        }
    }

    private void failAll(Throwable cause) {
        for (Integer id : pending.keySet()) {
            CompletableFuture<JsonObject> future = pending.remove(id);
            if (future != null) {
                future.completeExceptionally(cause);
            }
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        WebSocket ws = socket;
        if (ws != null) {
            try {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye").orTimeout(2, TimeUnit.SECONDS);
            } catch (Exception ignored) {
                // The browser is probably already gone.
            }
        }
        failAll(new CdpException("浏览器连接已关闭"));
    }

    private final class Listener implements WebSocket.Listener {

        private final StringBuilder buffer = new StringBuilder();

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            buffer.append(data);
            if (last) {
                String text = buffer.toString();
                buffer.setLength(0);
                handleMessage(text);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            closed.set(true);
            failAll(new CdpException("浏览器连接关闭: " + statusCode + " " + reason));
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            closed.set(true);
            logger.log(Level.FINE, "CDP WebSocket 错误", error);
            failAll(new CdpException("浏览器连接错误: " + error.getMessage(), error));
        }
    }
}
