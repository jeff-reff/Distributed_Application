package com.travel.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.travel.adapter.PublicApiAdapters.*;
import com.travel.facade.AdvisoryGatewayFacade;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

public class GatewayServer {
    private HttpServer server;
    private final AdvisoryGatewayFacade facade;

    public GatewayServer(AdvisoryGatewayFacade facade) {
        this.facade = facade;
    }

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("GATEWAY_PORT", "8080"));
        AdvisoryGatewayFacade facade = new AdvisoryGatewayFacade(
                new OpenMeteoAdapter(System.getenv().getOrDefault("WEATHER_API_URL", "https://api.open-meteo.com/v1/forecast")),
                new FrankfurterFxAdapter(System.getenv().getOrDefault("FX_API_URL", "https://api.frankfurter.app/latest")),
                System.getenv().getOrDefault("WORKER_URL", "http://localhost:8082"),
                System.getenv().getOrDefault("RABBITMQ_API_URL", "http://localhost:15672/api"),
                System.getenv().getOrDefault("RABBITMQ_USER", "guest"),
                System.getenv().getOrDefault("RABBITMQ_PASS", "guest")
        );
        GatewayServer gateway = new GatewayServer(facade);
        gateway.start(port);
        System.out.println("Refactored Gateway REST API running on port " + port);
    }

    public void start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/api/health", exchange -> sendJson(exchange, 200, "{\"status\":\"UP\"}"));

        server.createContext("/api/advisory", exchange -> {
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
                return;
            }
            try {
                Map<String, String> p = parseQuery(exchange.getRequestURI().getQuery());
                String json = facade.getTravelAdvisory(
                        p.getOrDefault("city", "Tokyo"),
                        p.getOrDefault("lat", "35.68"),
                        p.getOrDefault("lon", "139.76"),
                        p.getOrDefault("currency", "JPY"));
                sendJson(exchange, 200, json);
            } catch (Exception e) {
                sendJson(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
            }
        });

        server.createContext("/api/alerts", exchange -> {
            if (!"POST".equals(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
                return;
            }
            try {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                boolean ok = facade.publishAlertToRabbitMq(body);
                sendJson(exchange, ok ? 202 : 502, ok ? "{\"status\":\"QUEUED\"}" : "{\"error\":\"Broker error\"}");
            } catch (Exception e) {
                sendJson(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
            }
        });

        server.setExecutor(null);
        server.start();
    }

    public void stop() { if (server != null) server.stop(0); }

    private static Map<String, String> parseQuery(String query) {
        Map<String, String> map = new HashMap<>();
        if (query == null || query.isEmpty()) return map;
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2) map.put(kv[0], kv[1]);
        }
        return map;
    }

    private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) { os.write(bytes); }
    }
}
