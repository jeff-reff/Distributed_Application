package com.travel.notify;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

public class NotificationWorker {
    private final String rabbitMqApiBaseUrl;
    private final String authHeader;
    public final List<String> processedAlerts = new ArrayList<>();

    public NotificationWorker(String rabbitMqApiBaseUrl, String user, String pass) {
        this.rabbitMqApiBaseUrl = rabbitMqApiBaseUrl;
        String raw = user + ":" + pass;
        this.authHeader = "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static void main(String[] args) throws InterruptedException {
        String rabbitUrl = System.getenv().getOrDefault("RABBITMQ_API_URL", "http://localhost:15672/api");
        String user = System.getenv().getOrDefault("RABBITMQ_USER", "guest");
        String pass = System.getenv().getOrDefault("RABBITMQ_PASS", "guest");

        NotificationWorker worker = new NotificationWorker(rabbitUrl, user, pass);
        System.out.println("Notification Worker polling RabbitMQ queue 'travel.alerts'...");
        while (true) {
            worker.pollOnce();
            Thread.sleep(2000);
        }
    }

    public int pollOnce() {
        int count = 0;
        try {
            HttpClient client = HttpClient.newHttpClient();
            String body = "{\"count\":5,\"ackmode\":\"ack_requeue_false\",\"encoding\":\"auto\"}";
            HttpResponse<String> resp = client.send(
                    HttpRequest.newBuilder()
                            .uri(URI.create(rabbitMqApiBaseUrl + "/queues/%2F/travel.alerts/get"))
                            .header("Content-Type", "application/json")
                            .header("Authorization", authHeader)
                            .POST(HttpRequest.BodyPublishers.ofString(body))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());

            String respBody = resp.body();
            if (resp.statusCode() == 200 && respBody != null && respBody.contains("\"payload\"")) {
                int idx = respBody.indexOf("\"payload\":\"");
                while (idx >= 0) {
                    int start = idx + 11;
                    int end = findClosingQuote(respBody, start);
                    if (end > start) {
                        String payload = respBody.substring(start, end).replace("\\\"", "\"");
                        dispatchAlert(payload);
                        count++;
                        idx = respBody.indexOf("\"payload\":\"", end + 1);
                    } else {
                        break;
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("Error polling RabbitMQ: " + e.getMessage());
        }
        return count;
    }

    private static int findClosingQuote(String s, int start) {
        for (int i = start; i < s.length(); i++) {
            if (s.charAt(i) == '"' && (i == 0 || s.charAt(i - 1) != '\\')) {
                return i;
            }
        }
        return -1;
    }

    // Hardcoded if/else channel routing (no Observer/Strategy/Factory)
    public void dispatchAlert(String payload) {
        String formatted;
        if (payload.contains("SMS")) {
            formatted = "[SMS ALERT] " + payload;
        } else if (payload.contains("PUSH")) {
            formatted = "[PUSH ALERT] " + payload;
        } else {
            formatted = "[EMAIL ALERT] " + payload;
        }
        processedAlerts.add(formatted);
        System.out.println(formatted);
    }
}
