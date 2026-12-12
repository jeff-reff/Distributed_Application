package com.travel.adapter;

import com.travel.singleton.HttpClientProvider;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

public class PublicApiAdapters {
    public record WeatherReading(double tempC, double windKmh) {}

    public interface WeatherProvider {
        WeatherReading fetchWeather(String lat, String lon) throws Exception;
    }

    public interface FxRateProvider {
        double fetchRate(String from, String to) throws Exception;
    }

    public static class OpenMeteoAdapter implements WeatherProvider {
        private final String baseUrl;
        public OpenMeteoAdapter(String baseUrl) { this.baseUrl = baseUrl; }

        @Override
        public WeatherReading fetchWeather(String lat, String lon) throws Exception {
            String uri = baseUrl + "?latitude=" + lat + "&longitude=" + lon + "&current_weather=true";
            HttpResponse<String> resp = HttpClientProvider.getInstance().send(
                    HttpRequest.newBuilder().uri(URI.create(uri)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            double temp = extractDouble(resp.body(), "temperature", 22.0);
            double wind = extractDouble(resp.body(), "windspeed", 12.0);
            return new WeatherReading(temp, wind);
        }
    }

    public static class FrankfurterFxAdapter implements FxRateProvider {
        private final String baseUrl;
        public FrankfurterFxAdapter(String baseUrl) { this.baseUrl = baseUrl; }

        @Override
        public double fetchRate(String from, String to) throws Exception {
            String uri = baseUrl + "?from=" + from + "&to=" + to;
            HttpResponse<String> resp = HttpClientProvider.getInstance().send(
                    HttpRequest.newBuilder().uri(URI.create(uri)).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            return extractDouble(resp.body(), to, 1.0);
        }
    }

    public static double extractDouble(String json, String key, double defaultVal) {
        String pattern = "\"" + key + "\":";
        int idx = json.lastIndexOf(pattern);
        if (idx < 0) return defaultVal;
        int start = idx + pattern.length();
        while (start < json.length() && json.charAt(start) == ' ') start++;
        int end = start;
        while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '.' || json.charAt(end) == '-')) {
            end++;
        }
        try { return Double.parseDouble(json.substring(start, end)); }
        catch (Exception e) { return defaultVal; }
    }
}
