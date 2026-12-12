package com.travel.strategy;

import com.travel.builder.TravelAdvisoryBuilder;

public interface RiskScoringStrategy {
    String evaluate(String city, double tempC, double windKmh, double fxRate);

    class StandardRiskStrategy implements RiskScoringStrategy {
        @Override
        public String evaluate(String city, double tempC, double windKmh, double fxRate) {
            int score = 0;
            if (tempC >= 38.0 || tempC <= -10.0) score += 50;
            else if (tempC >= 32.0 || tempC <= 0.0) score += 25;
            else score += 5;

            if (windKmh >= 60.0) score += 45;
            else if (windKmh >= 30.0) score += 20;

            String level = score >= 70 ? "HIGH" : (score >= 30 ? "MODERATE" : "LOW");
            String rec = score >= 70 ? "Delay non-essential outdoor travel"
                    : (score >= 30 ? "Pack weather-appropriate gear and monitor alerts"
                    : "Conditions are favorable for travel");

            return new TravelAdvisoryBuilder()
                    .city(city)
                    .riskScore(score)
                    .riskLevel(level)
                    .fxRate(fxRate)
                    .recommendation(rec)
                    .toJson();
        }
    }
}
