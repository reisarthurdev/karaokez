package com.reisarthurdev.karaokez.ytapi;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** HTTP fornecido pelo app (OkHttp), para o plugin não precisar trazer o seu. */
public interface HttpExecutor {
    HttpResult execute(String method, String url, Map<String, List<String>> headers, byte[] body)
            throws IOException;
}
