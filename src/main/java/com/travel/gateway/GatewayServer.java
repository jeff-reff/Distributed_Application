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
                System.getenv().getOrDefault("RABBITMQ_API_URL", "http://127.0.0.1:15672/api"),
                System.getenv().getOrDefault("RABBITMQ_USER", "guest"),
                System.getenv().getOrDefault("RABBITMQ_PASS", "guest")
        );
        GatewayServer gateway = new GatewayServer(facade);
        gateway.start(port);
        System.out.println("Refactored Gateway REST API running on http://localhost:" + port);
    }

    public void start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(port), 0);

        server.createContext("/", exchange -> {
            if (!"/".equals(exchange.getRequestURI().getPath())) {
                sendJson(exchange, 404, "{\"error\":\"Not Found\"}");
                return;
            }
            String html = """
                <!DOCTYPE html>
                <html>
                <body style="font-family: sans-serif; max-width: 720px; margin: 24px auto;">
                  <h2>Travel Advisory Distributed Tester (v2 Refactored)</h2>
                  <p>
                    City: <select id="citySel" onchange="setCoords()">
                      <option value="Tokyo|35.68|139.76|JPY">Tokyo (JPY)</option>
                      <option value="London|51.51|-0.13|GBP">London (GBP)</option>
                      <option value="Paris|48.85|2.35|EUR">Paris (EUR)</option>
                    </select>
                    <button onclick="call('GET', '/api/health')">Check Health</button>
                    <button onclick="getAdvisory()">Get Travel Advisory</button>
                  </p>
                  <p>
                    Channel: <select id="ch">
                      <option value="SMS">SMS</option>
                      <option value="PUSH">PUSH</option>
                      <option value="EMAIL">EMAIL</option>
                    </select>
                    Message: <input id="msg" value="Heatwave warning" style="width:200px">
                    <button onclick="sendAlert()">Send Alert to RabbitMQ</button>
                  </p>
                  <pre id="out" style="background:#f4f4f4; padding:12px; white-space:pre-wrap;"></pre>
                  <script>
                    let lat = '35.68', lon = '139.76', cur = 'JPY', city = 'Tokyo';
                    function setCoords() {
                      [city, lat, lon, cur] = citySel.value.split('|');
                    }
                    async function call(method, url, body) {
                      const opts = { method };
                      if (body) { opts.headers = {'Content-Type':'application/json'}; opts.body = body; }
                      const res = await fetch(url, opts);
                      out.textContent = res.status + ' -> ' + await res.text();
                    }
                    function getAdvisory() {
                      call('GET', `/api/advisory?city=${city}&lat=${lat}&lon=${lon}&currency=${cur}`);
                    }
                    function sendAlert() {
                      call('POST', '/api/alerts', JSON.stringify({ channel: ch.value, city, msg: msg.value }));
                    }
                  </script>
                </body>
                </html>
                """;
            byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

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
                String msg = e.getClass().getSimpleName()
                        + (e.getMessage() != null ? ": " + e.getMessage() : " (target service not reachable)");
                sendJson(exchange, 500, "{\"error\":\"" + msg + "\"}");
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
                String msg = e.getClass().getSimpleName()
                        + (e.getMessage() != null ? ": " + e.getMessage() : " (target service not reachable)");
                sendJson(exchange, 500, "{\"error\":\"" + msg + "\"}");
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