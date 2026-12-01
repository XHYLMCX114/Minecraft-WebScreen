package io.github.webscreen.browser;

public class CdpException extends RuntimeException {

    private final int code;

    public CdpException(String message) {
        this(message, 0);
    }

    public CdpException(String message, int code) {
        super(message);
        this.code = code;
    }

    public CdpException(String message, Throwable cause) {
        super(message, cause);
        this.code = 0;
    }

    public int code() {
        return code;
    }
}
