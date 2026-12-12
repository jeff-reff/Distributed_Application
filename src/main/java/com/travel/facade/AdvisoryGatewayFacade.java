package com.travel.facade;

import com.travel.adapter.PublicApiAdapters.*;
import com.travel.singleton.HttpClientProvider;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

public class AdvisoryGatewayFacade {
    private final WeatherProvider weatherProvider;
    private final FxRateProvider fxRateProvider;
    private final String workerBaseUrl;
    private final String rabbitApiBaseUrl;
    private final String rabbitAuthHeader;

    public AdvisoryGatewayFacade(WeatherProvider weatherProvider, FxRateProvider fxRateProvider,
                                 String workerBaseUrl, String rabbitApiBaseUrl, String user, String pass) {
        this.weatherProvider = weatherProvider;
        this.fxRateProvider = fxRateProvider;
        this.workerBaseUrl = workerBaseUrl;
        this.rabbitApiBaseUrl = rabbitApiBaseUrl;
        this.rabbitAuthHeader = "Basic " + Base64.getEncoder().encodeToString((user + ":" + pass).getBytes(StandardCharsets.UTF_8));
    }

    public String getTravelAdvisory(String city, String lat, String lon, String currency) throws Exception {
        WeatherReading weather = weatherProvider.fetchWeather(lat, lon);
        double fxRate = fxRateProvider.fetchRate("USD", currency);

        String workerPayload = "{\"city\":\"" + city + "\",\"tempC\":" + weather.tempC()
                + ",\"windKmh\":" + weather.windKmh() + ",\"fxRate\":" + fxRate + "}";

        HttpResponse<String> workerResp = HttpClientProvider.getInstance().send(
                HttpRequest.newBuilder()
                        .uri(URI.create(workerBaseUrl + "/worker/evaluate"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(workerPayload))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        return workerResp.body();
    }

    public boolean publishAlertToRabbitMq(String alertJson) throws Exception {
        String escaped = alertJson.replace("\"", "\\\"");
        String rabbitBody = "{\"properties\":{},\"routing_key\":\"travel.alerts\",\"payload\":\""
                + escaped + "\",\"payload_encoding\":\"string\"}";
        HttpResponse<String> resp = HttpClientProvider.getInstance().send(
                HttpRequest.newBuilder()
                        .uri(URI.create(rabbitApiBaseUrl + "/exchanges/%2F/amq.default/publish"))
                        .header("Content-Type", "application/json")
                        .header("Authorization", rabbitAuthHeader)
                        .POST(HttpRequest.BodyPublishers.ofString(rabbitBody))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        return resp.statusCode() >= 200 && resp.statusCode() < 300;
    }
}
