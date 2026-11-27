package com.urbanglide.rideservice.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * Calculates distance estimates and configurable fares for Local and Outstation rides.
 */
@Service
public class FareCalculationService {

    private static final Map<String, Double> VEHICLE_MULTIPLIERS = Map.of(
            "PREMIUM_CAR", 2.0,
            "BIKE", 0.5,
            "E_RIKSHAW", 0.4,
            "AUTO", 0.7,
            "CAR", 1.0
    );

    @Value("${urbanglide.pricing.local.base-fare:50.0}")
    private double localBaseFare;

    @Value("${urbanglide.pricing.local.rate-per-km:15.0}")
    private double localRatePerKm;

    @Value("${urbanglide.pricing.local.default-distance-km:5.0}")
    private double localDefaultDistanceKm;

    @Value("${urbanglide.pricing.outstation.base-fare:250.0}")
    private double outstationBaseFare;

    @Value("${urbanglide.pricing.outstation.rate-per-km:18.0}")
    private double outstationRatePerKm;

    @Value("${urbanglide.pricing.outstation.default-distance-km:120.0}")
    private double outstationDefaultDistanceKm;

    @Value("${urbanglide.pricing.outstation.min-billable-km:50.0}")
    private double outstationMinBillableKm;

    @Value("${urbanglide.pricing.outstation.round-trip-multiplier:2.0}")
    private double roundTripMultiplier;

    public record DistanceEstimate(double distanceKm, String source) {}

    public DistanceEstimate estimateDistance(
            Double sourceLat, Double sourceLon,
            Double destLat, Double destLon,
            boolean isOutstation) {
        if (sourceLat != null && sourceLon != null && destLat != null && destLon != null) {
            double r = 6371.0;
            double dLat = Math.toRadians(destLat - sourceLat);
            double dLon = Math.toRadians(destLon - sourceLon);
            double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                    + Math.cos(Math.toRadians(sourceLat)) * Math.cos(Math.toRadians(destLat))
                    * Math.sin(dLon / 2) * Math.sin(dLon / 2);
            double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
            double rawKm = r * c;
            double minKm = isOutstation ? outstationMinBillableKm : 1.0;
            double rounded = Math.round(Math.max(minKm, rawKm) * 10.0) / 10.0;
            return new DistanceEstimate(rounded, "HAVERSINE_ESTIMATE");
        }
        double fallback = isOutstation ? outstationDefaultDistanceKm : localDefaultDistanceKm;
        return new DistanceEstimate(fallback, "DEFAULT_ESTIMATE");
    }

    public double getVehicleMultiplier(String vehicleType) {
        if (vehicleType == null) {
            return 1.0;
        }
        return VEHICLE_MULTIPLIERS.getOrDefault(vehicleType.toUpperCase(), 1.0);
    }

    public BigDecimal calculateLocalFare(double distanceKm, String vehicleType, double surgeMultiplier) {
        double baseFare = localBaseFare + (distanceKm * localRatePerKm);
        double total = baseFare * getVehicleMultiplier(vehicleType) * surgeMultiplier;
        return BigDecimal.valueOf(Math.round(total * 100.0) / 100.0)
                .setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal calculateOutstationFare(double distanceKm, String vehicleType, String tripType) {
        double billableKm = Math.max(outstationMinBillableKm, distanceKm);
        double tripFactor = "ROUND_TRIP".equalsIgnoreCase(tripType) ? roundTripMultiplier : 1.0;
        double oneWayBase = outstationBaseFare + (billableKm * outstationRatePerKm);
        double total = oneWayBase * getVehicleMultiplier(vehicleType) * tripFactor;
        return BigDecimal.valueOf(Math.round(total * 100.0) / 100.0)
                .setScale(2, RoundingMode.HALF_UP);
    }

    public double getOutstationRatePerKm() {
        return outstationRatePerKm;
    }

    public double getOutstationBaseFare() {
        return outstationBaseFare;
    }

    public double getRoundTripMultiplier() {
        return roundTripMultiplier;
    }
}

