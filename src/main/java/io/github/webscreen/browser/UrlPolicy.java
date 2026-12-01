package io.github.webscreen.browser;

import io.github.webscreen.config.PluginConfig;

import java.net.IDN;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalizes and vets navigation targets. This is a guard rail, not a sandbox:
 * a rendered page can still make its own network requests.
 */
public final class UrlPolicy {

    private static final Pattern HAS_SCHEME = Pattern.compile("^[A-Za-z][A-Za-z0-9+.-]*:.*$");
    private static final Pattern HOST_PORT = Pattern.compile("^[^/:@]+:\\d+(?:/.*)?$");

    private final PluginConfig config;

    public UrlPolicy(PluginConfig config) {
        this.config = config;
    }

    public URI normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("网址不能为空");
        }

        String value = raw.trim();
        if (value.startsWith("//")) {
            value = "https:" + value;
        }

        if (value.regionMatches(true, 0, "http:", 0, 5) && !value.regionMatches(true, 0, "http://", 0, 7)) {
            value = "http://" + value.substring(5);
        } else if (value.regionMatches(true, 0, "https:", 0, 6) && !value.regionMatches(true, 0, "https://", 0, 8)) {
            value = "https://" + value.substring(6);
        } else if (!value.contains("://")) {
            if (HAS_SCHEME.matcher(value).matches() && !HOST_PORT.matcher(value).matches()) {
                String scheme = value.substring(0, value.indexOf(':')).toLowerCase(Locale.ROOT);
                throw new IllegalArgumentException("不支持的协议: " + scheme + "（只允许 " + config.allowedSchemes + "）");
            }
            value = "https://" + value;
        }

        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("网址格式无效: " + ex.getMessage());
        }

        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!config.allowedSchemes.contains(scheme)) {
            throw new IllegalArgumentException("不支持的协议: " + (scheme.isEmpty() ? "(无)" : scheme)
                    + "（只允许 " + config.allowedSchemes + "）");
        }
        if (uri.isOpaque()) {
            throw new IllegalArgumentException("网址格式无效");
        }

        String host = extractHost(uri);
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("网址缺少域名");
        }
        if (uri.getPort() < -1 || uri.getPort() > 65535) {
            throw new IllegalArgumentException("网址端口无效");
        }

        if (!config.allowPrivateAddresses && isPrivateHost(host)) {
            throw new IllegalArgumentException(
                    "出于安全原因，默认禁止 localhost/局域网/私有地址；如确需访问，请在 config.yml 设置 security.allow-private-addresses: true");
        }

        return uri;
    }

    private String extractHost(URI uri) {
        String host = uri.getHost();
        if (host != null && !host.isBlank()) {
            return stripBrackets(host);
        }

        String authority = uri.getRawAuthority();
        if (authority == null || authority.isBlank()) {
            return null;
        }

        int at = authority.lastIndexOf('@');
        if (at >= 0) {
            authority = authority.substring(at + 1);
        }

        if (authority.startsWith("[")) {
            int end = authority.indexOf(']');
            if (end > 0) {
                return authority.substring(1, end);
            }
            return null;
        }

        int colon = authority.lastIndexOf(':');
        if (colon > 0 && authority.substring(colon + 1).chars().allMatch(Character::isDigit)) {
            authority = authority.substring(0, colon);
        }

        try {
            return IDN.toASCII(authority);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String stripBrackets(String host) {
        if (host.startsWith("[") && host.endsWith("]")) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    public boolean isPrivateHost(String rawHost) {
        String host = stripBrackets(rawHost).toLowerCase(Locale.ROOT);
        if (host.equals("localhost") || host.endsWith(".localhost") || host.equals("local") || host.endsWith(".local")) {
            return true;
        }

        try {
            InetAddress[] addresses = InetAddress.getAllByName(host);
            if (addresses.length == 0) {
                return false;
            }
            for (InetAddress address : addresses) {
                if (isPrivateAddress(address)) {
                    return true;
                }
            }
            return false;
        } catch (UnknownHostException ex) {
            throw new IllegalArgumentException("无法解析域名: " + rawHost);
        }
    }

    private static boolean isPrivateAddress(InetAddress address) {
        if (address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }

        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            int first = bytes[0] & 0xFF;
            int second = bytes[1] & 0xFF;
            if (first == 0 || first == 127) {
                return true;
            }
            if (first == 169 && second == 254) {
                return true;
            }
            // RFC 6598 carrier-grade NAT
            if (first == 100 && second >= 64 && second <= 127) {
                return true;
            }
        } else if (bytes.length == 16) {
            // fc00::/7 unique local addresses
            if ((bytes[0] & 0xFE) == 0xFC) {
                return true;
            }
            // IPv4-mapped ::ffff:a.b.c.d
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                if (bytes[i] != 0) {
                    mapped = false;
                    break;
                }
            }
            if (mapped && (bytes[10] & 0xFF) == 0xFF && (bytes[11] & 0xFF) == 0xFF) {
                int first = bytes[12] & 0xFF;
                int second = bytes[13] & 0xFF;
                if (first == 0 || first == 127 || first == 10
                        || (first == 169 && second == 254)
                        || (first == 172 && second >= 16 && second <= 31)
                        || (first == 192 && second == 168)
                        || (first == 100 && second >= 64 && second <= 127)) {
                    return true;
                }
            }
        }
        return false;
    }
}
