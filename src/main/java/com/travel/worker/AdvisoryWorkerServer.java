package com.travel.worker;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

public class AdvisoryWorkerServer {
    private HttpServer server;

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("WORKER_PORT", "8082"));
        AdvisoryWorkerServer worker = new AdvisoryWorkerServer();
        worker.start(port);
        System.out.println("Advisory Worker Service running on port " + port);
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
            double tempC = extractDouble(body, "tempC", 20.0);
            double windKmh = extractDouble(body, "windKmh", 10.0);
            double fxRate = extractDouble(body, "fxRate", 1.0);

            String resultJson = evaluateTravelRisk(city, tempC, windKmh, fxRate);
            sendJson(exchange, 200, resultJson);
        });
        server.setExecutor(null);
        server.start();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    // Procedural risk scoring with direct if/else (no Strategy/Chain of Responsibility)
    public static String evaluateTravelRisk(String city, double tempC, double windKmh, double fxRate) {
        int riskScore = 0;
        if (tempC >= 38.0 || tempC <= -10.0) {
            riskScore += 50;
        } else if (tempC >= 32.0 || tempC <= 0.0) {
            riskScore += 25;
        } else {
            riskScore += 5;
        }

        if (windKmh >= 60.0) {
            riskScore += 45;
        } else if (windKmh >= 30.0) {
            riskScore += 20;
        }

        String level;
        String recommendation;
        if (riskScore >= 70) {
            level = "HIGH";
            recommendation = "Delay non-essential outdoor travel";
        } else if (riskScore >= 30) {
            level = "MODERATE";
            recommendation = "Pack weather-appropriate gear and monitor alerts";
        } else {
            level = "LOW";
            recommendation = "Conditions are favorable for travel";
        }

        return "{\"city\":\"" + city + "\",\"riskScore\":" + riskScore
                + ",\"riskLevel\":\"" + level + "\",\"fxRate\":" + fxRate
                + ",\"recommendation\":\"" + recommendation + "\"}";
    }

    private static String extractString(String json, String key, String defaultVal) {
        String pattern = "\"" + key + "\":\"";
        int idx = json.indexOf(pattern);
        if (idx < 0) return defaultVal;
        int start = idx + pattern.length();
        int end = json.indexOf("\"", start);
        return end > start ? json.substring(start, end) : defaultVal;
    }

    private static double extractDouble(String json, String key, double defaultVal) {
        String pattern = "\"" + key + "\":";
        int idx = json.indexOf(pattern);
        if (idx < 0) return defaultVal;
        int start = idx + pattern.length();
        int end = start;
        while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '.' || json.charAt(end) == '-')) {
            end++;
        }
        try {
            return Double.parseDouble(json.substring(start, end));
        } catch (Exception e) {
            return defaultVal;
        }
    }

    private static void sendJson(com.sun.net.httpserver.HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
