package com.travel.builder;

public class TravelAdvisoryBuilder {
    private String city = "Unknown";
    private int riskScore = 0;
    private String riskLevel = "LOW";
    private double fxRate = 1.0;
    private String recommendation = "Conditions are favorable for travel";

    public TravelAdvisoryBuilder city(String city) { this.city = city; return this; }
    public TravelAdvisoryBuilder riskScore(int riskScore) { this.riskScore = riskScore; return this; }
    public TravelAdvisoryBuilder riskLevel(String riskLevel) { this.riskLevel = riskLevel; return this; }
    public TravelAdvisoryBuilder fxRate(double fxRate) { this.fxRate = fxRate; return this; }
    public TravelAdvisoryBuilder recommendation(String recommendation) { this.recommendation = recommendation; return this; }

    public String toJson() {
        return "{\"city\":\"" + city + "\",\"riskScore\":" + riskScore
                + ",\"riskLevel\":\"" + riskLevel + "\",\"fxRate\":" + fxRate
                + ",\"recommendation\":\"" + recommendation + "\"}";
    }
}
