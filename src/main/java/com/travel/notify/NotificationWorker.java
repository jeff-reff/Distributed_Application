package com.travel.notify;

import com.travel.observer.AlertSubject;
import com.travel.singleton.HttpClientProvider;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

public class NotificationWorker {
    private final String rabbitApiBaseUrl;
    private final String authHeader;
    private final AlertSubject subject;

    public NotificationWorker(String rabbitApiBaseUrl, String user, String pass, AlertSubject subject) {
        this.rabbitApiBaseUrl = rabbitApiBaseUrl;
        this.authHeader = "Basic " + Base64.getEncoder().encodeToString((user + ":" + pass).getBytes(StandardCharsets.UTF_8));
        this.subject = subject;
    }

    public static void main(String[] args) throws InterruptedException {
        AlertSubject subject = new AlertSubject();
        subject.addObserver(new AlertSubject.ChannelDispatchObserver());
        NotificationWorker worker = new NotificationWorker(
                System.getenv().getOrDefault("RABBITMQ_API_URL", "http://localhost:15672/api"),
                System.getenv().getOrDefault("RABBITMQ_USER", "guest"),
                System.getenv().getOrDefault("RABBITMQ_PASS", "guest"),
                subject);
        while (true) {
            worker.pollOnce();
            Thread.sleep(2000);
        }
    }

    public int pollOnce() {
        int count = 0;
        try {
            String body = "{\"count\":5,\"ackmode\":\"ack_requeue_false\",\"encoding\":\"auto\"}";
            HttpResponse<String> resp = HttpClientProvider.getInstance().send(
                    HttpRequest.newBuilder()
                            .uri(URI.create(rabbitApiBaseUrl + "/queues/%2F/travel.alerts/get"))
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
                        subject.publish(payload);
                        count++;
                        idx = respBody.indexOf("\"payload\":\"", end + 1);
                    } else break;
                }
            }
        } catch (Exception e) {
            System.err.println("RabbitMQ poll error: " + e.getMessage());
        }
        return count;
    }

    private static int findClosingQuote(String s, int start) {
        for (int i = start; i < s.length(); i++) {
            if (s.charAt(i) == '"' && (i == 0 || s.charAt(i - 1) != '\\')) return i;
        }
        return -1;
    }
}
