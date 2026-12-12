package com.travel.gateway;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

public class GatewayServer {
    private HttpServer server;
    private final String weatherApiBaseUrl;
    private final String fxApiBaseUrl;
    private final String workerBaseUrl;
    private final String rabbitMqApiBaseUrl;
    private final String rabbitMqAuthHeader;

    public GatewayServer(String weatherApiBaseUrl, String fxApiBaseUrl, String workerBaseUrl,
                         String rabbitMqApiBaseUrl, String rabbitUser, String rabbitPass) {
        this.weatherApiBaseUrl = weatherApiBaseUrl;
        this.fxApiBaseUrl = fxApiBaseUrl;
        this.workerBaseUrl = workerBaseUrl;
        this.rabbitMqApiBaseUrl = rabbitMqApiBaseUrl;
        String raw = rabbitUser + ":" + rabbitPass;
        this.rabbitMqAuthHeader = "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws IOException {
        int port = Integer.parseInt(System.getenv().getOrDefault("GATEWAY_PORT", "8080"));
        String weatherUrl = System.getenv().getOrDefault("WEATHER_API_URL", "https://api.open-meteo.com/v1/forecast");
        String fxUrl = System.getenv().getOrDefault("FX_API_URL", "https://api.frankfurter.app/latest");
        String workerUrl = System.getenv().getOrDefault("WORKER_URL", "http://localhost:8082");
        String rabbitUrl = System.getenv().getOrDefault("RABBITMQ_API_URL", "http://localhost:15672/api");
        String rabbitUser = System.getenv().getOrDefault("RABBITMQ_USER", "guest");
        String rabbitPass = System.getenv().getOrDefault("RABBITMQ_PASS", "guest");

        GatewayServer gateway = new GatewayServer(weatherUrl, fxUrl, workerUrl, rabbitUrl, rabbitUser, rabbitPass);
        gateway.start(port);
        System.out.println("Travel Advisory Gateway REST API running on http://localhost:" + port);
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
                  <h2>Travel Advisory Distributed Tester</h2>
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

        server.createContext("/api/health", exchange ->
                sendJson(exchange, 200, "{\"status\":\"UP\",\"service\":\"gateway-service\"}"));

        server.createContext("/api/advisory", exchange -> {
            if (!"GET".equals(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"Method Not Allowed\"}");
                return;
            }
            try {
                Map<String, String> params = parseQuery(exchange.getRequestURI().getQuery());
                String city = params.getOrDefault("city", "Tokyo");
                String lat = params.getOrDefault("lat", "35.68");
                String lon = params.getOrDefault("lon", "139.76");
                String currency = params.getOrDefault("currency", "JPY");

                HttpClient client = HttpClient.newHttpClient();

                // 1. Call Open Public Weather API (Open-Meteo)
                String weatherUri = weatherApiBaseUrl + "?latitude=" + lat + "&longitude=" + lon + "&current_weather=true";
                HttpResponse<String> weatherResp = client.send(
                        HttpRequest.newBuilder().uri(URI.create(weatherUri)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());

                double tempC = extractNestedDouble(weatherResp.body(), "temperature", 22.0);
                double windKmh = extractNestedDouble(weatherResp.body(), "windspeed", 12.0);

                // 2. Call Open Public FX API (Frankfurter)
                String fxUri = fxApiBaseUrl + "?from=USD&to=" + currency;
                HttpResponse<String> fxResp = client.send(
                        HttpRequest.newBuilder().uri(URI.create(fxUri)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());

                double fxRate = extractNestedDouble(fxResp.body(), currency, 1.0);

                // 3. Call Distributed Advisory Worker Service
                String workerPayload = "{\"city\":\"" + city + "\",\"tempC\":" + tempC
                        + ",\"windKmh\":" + windKmh + ",\"fxRate\":" + fxRate + "}";
                HttpResponse<String> workerResp = client.send(
                        HttpRequest.newBuilder()
                                .uri(URI.create(workerBaseUrl + "/worker/evaluate"))
                                .header("Content-Type", "application/json")
                                .POST(HttpRequest.BodyPublishers.ofString(workerPayload))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

                sendJson(exchange, 200, workerResp.body());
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
                String escapedPayload = body.replace("\"", "\\\"");

                // Direct publish to RabbitMQ HTTP API (no Broker Adapter/Facade)
                String rabbitBody = "{\"properties\":{},\"routing_key\":\"travel.alerts\",\"payload\":\""
                        + escapedPayload + "\",\"payload_encoding\":\"string\"}";

                HttpClient client = HttpClient.newHttpClient();
                HttpResponse<String> rabbitResp = client.send(
                        HttpRequest.newBuilder()
                                .uri(URI.create(rabbitMqApiBaseUrl + "/exchanges/%2F/amq.default/publish"))
                                .header("Content-Type", "application/json")
                                .header("Authorization", rabbitMqAuthHeader)
                                .POST(HttpRequest.BodyPublishers.ofString(rabbitBody))
                                .build(),
                        HttpResponse.BodyHandlers.ofString());

                if (rabbitResp.statusCode() >= 200 && rabbitResp.statusCode() < 300) {
                    sendJson(exchange, 202, "{\"status\":\"QUEUED\",\"queue\":\"travel.alerts\"}");
                } else {
                    sendJson(exchange, 502, "{\"error\":\"RabbitMQ publish failed\",\"code\":" + rabbitResp.statusCode() + "}");
                }
            } catch (Exception e) {
                sendJson(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
            }
        });

        server.setExecutor(null);
        server.start();
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    public static double extractNestedDouble(String json, String key, double defaultVal) {
        String pattern = "\"" + key + "\":";
        int idx = json.lastIndexOf(pattern);
        if (idx < 0) return defaultVal;
        int start = idx + pattern.length();
        while (start < json.length() && json.charAt(start) == ' ') {
            start++;
        }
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
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}