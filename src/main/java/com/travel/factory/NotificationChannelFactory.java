package com.travel.factory;

public class NotificationChannelFactory {
    public interface NotificationChannel {
        String format(String payload);
    }

    public static NotificationChannel createChannel(String payload) {
        if (payload.contains("SMS")) return p -> "[SMS ALERT] " + p;
        if (payload.contains("PUSH")) return p -> "[PUSH ALERT] " + p;
        return p -> "[EMAIL ALERT] " + p;
    }
}
