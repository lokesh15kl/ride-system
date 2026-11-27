package com.urbanglide.rideservice.model;

import java.util.Optional;

public enum VehicleType {
    BIKE,
    AUTO,
    CAR,
    PREMIUM_CAR,
    E_RIKSHAW;

    public static Optional<VehicleType> fromString(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        String normalized = value.trim().toUpperCase();
        for (VehicleType vt : values()) {
            if (vt.name().equals(normalized)) {
                return Optional.of(vt);
            }
        }
        return Optional.empty();
    }
}

