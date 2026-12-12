package com.travel.worker;

import com.sun.net.httpserver.HttpServer;
import com.travel.adapter.PublicApiAdapters;
import com.travel.strategy.RiskScoringStrategy;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public class AdvisoryWorkerServer {
    private HttpServer server;
    private final RiskScoringStrategy scoringStrategy;

    public AdvisoryWorkerServer(RiskScoringStrategy scoringStrategy) {
        this.scoringStrategy = scoringStrategy;
    }

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("WORKER_PORT", "8082"));
        AdvisoryWorkerServer worker = new AdvisoryWorkerServer(new RiskScoringStrategy.StandardRiskStrategy());
        worker.start(port);
        System.out.println("Refactored Advisory Worker running on port " + port);
    }

    public void start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/worker/evaluate", exchange -> {
            if (!"POST".equals(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
                return;
            }
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String city = extractString(body, "city", "Unknown");
            double tempC = PublicApiAdapters.extractDouble(body, "tempC", 20.0);
            double windKmh = PublicApiAdapters.extractDouble(body, "windKmh", 10.0);
            double fxRate = PublicApiAdapters.extractDouble(body, "fxRate", 1.0);

            String result = scoringStrategy.evaluate(city, tempC, windKmh, fxRate);
            sendJson(exchange, 200, result);
        });
        server.setExecutor(null);
        server.start();
    }

    public void stop() { if (server != null) server.stop(0); }

    private static String extractString(String json, String key, String def) {
        String p = "\"" + key + "\":\"";
        int idx = json.indexOf(p);
        if (idx < 0) return def;
        int start = idx + p.length();
        int end = json.indexOf("\"", start);
        return end > start ? json.substring(start, end) : def;
    }

    private static void sendJson(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
    }
}
