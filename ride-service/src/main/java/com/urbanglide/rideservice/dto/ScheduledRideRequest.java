package com.urbanglide.rideservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Schema(description = "Request payload for scheduling a future Local or Outstation ride")
public class ScheduledRideRequest {
    @Schema(description = "Passenger user ID", example = "rider1", requiredMode = Schema.RequiredMode.REQUIRED)
    private String userId;

    @Schema(description = "Pickup address or location", example = "Benz Circle, Vijayawada", requiredMode = Schema.RequiredMode.REQUIRED)
    private String source;

    @Schema(description = "Destination address or city", example = "Gannavaram Airport", requiredMode = Schema.RequiredMode.REQUIRED)
    private String destination;

    private Double sourceLatitude;
    private Double sourceLongitude;
    private Double destinationLatitude;
    private Double destinationLongitude;

    @Schema(description = "Vehicle category", example = "CAR", defaultValue = "CAR")
    private String vehicleType = "CAR";

    @Schema(description = "Ride category: LOCAL or OUTSTATION", example = "LOCAL", defaultValue = "LOCAL")
    private String rideType = "LOCAL";

    @Schema(description = "Trip type for OUTSTATION: ONE_WAY or ROUND_TRIP", example = "ONE_WAY")
    private String tripType;

    @Schema(description = "Future pickup date and time (ISO-8601)", example = "2026-12-01T10:30:00", requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDateTime scheduledPickupTime;

    @Schema(description = "Return date (required only for OUTSTATION + ROUND_TRIP)", example = "2026-12-03")
    private LocalDate returnDate;

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public String getDestination() { return destination; }
    public void setDestination(String destination) { this.destination = destination; }
    public Double getSourceLatitude() { return sourceLatitude; }
    public void setSourceLatitude(Double sourceLatitude) { this.sourceLatitude = sourceLatitude; }
    public Double getSourceLongitude() { return sourceLongitude; }
    public void setSourceLongitude(Double sourceLongitude) { this.sourceLongitude = sourceLongitude; }
    public Double getDestinationLatitude() { return destinationLatitude; }
    public void setDestinationLatitude(Double destinationLatitude) { this.destinationLatitude = destinationLatitude; }
    public Double getDestinationLongitude() { return destinationLongitude; }
    public void setDestinationLongitude(Double destinationLongitude) { this.destinationLongitude = destinationLongitude; }
    public String getVehicleType() { return vehicleType; }
    public void setVehicleType(String vehicleType) { this.vehicleType = vehicleType; }
    public String getRideType() { return rideType; }
    public void setRideType(String rideType) { this.rideType = rideType; }
    public String getTripType() { return tripType; }
    public void setTripType(String tripType) { this.tripType = tripType; }
    public LocalDateTime getScheduledPickupTime() { return scheduledPickupTime; }
    public void setScheduledPickupTime(LocalDateTime scheduledPickupTime) { this.scheduledPickupTime = scheduledPickupTime; }
    public LocalDate getReturnDate() { return returnDate; }
    public void setReturnDate(LocalDate returnDate) { this.returnDate = returnDate; }
}

