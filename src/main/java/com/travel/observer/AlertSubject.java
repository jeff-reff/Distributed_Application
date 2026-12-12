package com.travel.observer;

import com.travel.factory.NotificationChannelFactory;
import java.util.ArrayList;
import java.util.List;

public class AlertSubject {
    public interface AlertObserver {
        void onAlertReceived(String rawPayload);
    }

    private final List<AlertObserver> observers = new ArrayList<>();

    public void addObserver(AlertObserver observer) {
        observers.add(observer);
    }

    public void publish(String rawPayload) {
        for (AlertObserver o : observers) {
            o.onAlertReceived(rawPayload);
        }
    }

    public static class ChannelDispatchObserver implements AlertObserver {
        public final List<String> dispatchedLog = new ArrayList<>();

        @Override
        public void onAlertReceived(String rawPayload) {
            String formatted = NotificationChannelFactory.createChannel(rawPayload).format(rawPayload);
            dispatchedLog.add(formatted);
            System.out.println(formatted);
        }
    }
}
