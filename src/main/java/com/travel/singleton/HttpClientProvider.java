package com.travel.singleton;

import java.net.http.HttpClient;
import java.time.Duration;

public final class HttpClientProvider {
    private static volatile HttpClient instance;

    private HttpClientProvider() {}

    public static HttpClient getInstance() {
        if (instance == null) {
            synchronized (HttpClientProvider.class) {
                if (instance == null) {
                    instance = HttpClient.newBuilder()
                            .version(HttpClient.Version.HTTP_1_1)
                            .connectTimeout(Duration.ofSeconds(10))
                            .build();
                }
            }
        }
        return instance;
    }
}
