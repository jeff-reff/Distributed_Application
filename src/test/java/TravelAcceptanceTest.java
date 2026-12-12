import com.sun.net.httpserver.HttpServer;
import com.travel.adapter.PublicApiAdapters.*;
import com.travel.facade.AdvisoryGatewayFacade;
import com.travel.gateway.GatewayServer;
import com.travel.notify.NotificationWorker;
import com.travel.observer.AlertSubject;
import com.travel.singleton.HttpClientProvider;
import com.travel.strategy.RiskScoringStrategy;
import com.travel.worker.AdvisoryWorkerServer;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

public class TravelAcceptanceTest {

    @Test
    void testDistributedEndToEndWithPatterns() throws Exception {
        List<String> rabbitQueue = new ArrayList<>();

        HttpServer stubServer = HttpServer.create(new InetSocketAddress(18091), 0);
        stubServer.createContext("/weather", ex ->
                sendJson(ex, 200, "{\"current_weather\":{\"temperature\":39.0,\"windspeed\":62.0}}"));
        stubServer.createContext("/fx", ex ->
                sendJson(ex, 200, "{\"rates\":{\"JPY\":153.25}}"));
        stubServer.createContext("/rabbit/exchanges/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int idx = body.indexOf("\"payload\":\"");
            int end = body.indexOf("\",\"payload_encoding\"");
            if (idx >= 0 && end > idx) rabbitQueue.add(body.substring(idx + 11, end));
            sendJson(ex, 200, "{\"routed\":true}");
        });
        stubServer.createContext("/rabbit/queues/", ex -> {
            String resp = rabbitQueue.isEmpty() ? "[]" : "[{\"payload\":\"" + rabbitQueue.remove(0) + "\"}]";
            sendJson(ex, 200, resp);
        });
        stubServer.start();

        AdvisoryWorkerServer workerServer = new AdvisoryWorkerServer(new RiskScoringStrategy.StandardRiskStrategy());
        workerServer.start(18083);

        AdvisoryGatewayFacade facade = new AdvisoryGatewayFacade(
                new OpenMeteoAdapter("http://localhost:18091/weather"),
                new FrankfurterFxAdapter("http://localhost:18091/fx"),
                "http://localhost:18083",
                "http://localhost:18091/rabbit",
                "guest", "guest");
        GatewayServer gatewayServer = new GatewayServer(facade);
        gatewayServer.start(18081);

        try {
            HttpResponse<String> adv = HttpClientProvider.getInstance().send(
                    HttpRequest.newBuilder()
                            .uri(URI.create("http://localhost:18081/api/advisory?city=Tokyo&currency=JPY"))
                            .GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, adv.statusCode());
            assertTrue(adv.body().contains("\"riskLevel\":\"HIGH\""));

            HttpResponse<String> alert = HttpClientProvider.getInstance().send(
                    HttpRequest.newBuilder()
                            .uri(URI.create("http://localhost:18081/api/alerts"))
                            .POST(HttpRequest.BodyPublishers.ofString("{\"channel\":\"SMS\",\"city\":\"Tokyo\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(202, alert.statusCode());

            AlertSubject subject = new AlertSubject();
            AlertSubject.ChannelDispatchObserver observer = new AlertSubject.ChannelDispatchObserver();
            subject.addObserver(observer);
            NotificationWorker notifyWorker = new NotificationWorker("http://localhost:18091/rabbit", "guest", "guest", subject);

            assertEquals(1, notifyWorker.pollOnce());
            assertTrue(observer.dispatchedLog.get(0).startsWith("[SMS ALERT]"));
        } finally {
            gatewayServer.stop();
            workerServer.stop();
            stubServer.stop(0);
        }
    }

    private static void sendJson(com.sun.net.httpserver.HttpExchange ex, int status, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(b);
        }
    }
}