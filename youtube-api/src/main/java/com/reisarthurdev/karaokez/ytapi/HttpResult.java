package com.reisarthurdev.karaokez.ytapi;

import java.util.List;
import java.util.Map;

public final class HttpResult {
    public final int code;
    public final String message;
    public final Map<String, List<String>> headers;
    public final String body;
    public final String finalUrl;

    public HttpResult(int code, String message, Map<String, List<String>> headers, String body, String finalUrl) {
        this.code = code;
        this.message = message;
        this.headers = headers;
        this.body = body;
        this.finalUrl = finalUrl;
    }
}
