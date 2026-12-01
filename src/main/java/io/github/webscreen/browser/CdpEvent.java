package io.github.webscreen.browser;

import com.google.gson.JsonObject;

public record CdpEvent(String method, String sessionId, JsonObject params) {
}
