package com.urbanglide.rideservice.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Schema(description = "Request payload for booking an Outstation ride (instant or scheduled)")
public class OutstationRideRequest {
    @Schema(description = "Passenger user ID", example = "rider1", requiredMode = Schema.RequiredMode.REQUIRED)
    private String userId;

    @Schema(description = "Pickup city or address", example = "Vijayawada", requiredMode = Schema.RequiredMode.REQUIRED)
    private String source;

    @Schema(description = "Destination city or address", example = "Hyderabad", requiredMode = Schema.RequiredMode.REQUIRED)
    private String destination;

    private Double sourceLatitude;
    private Double sourceLongitude;
    private Double destinationLatitude;
    private Double destinationLongitude;

    @Schema(description = "Vehicle category", example = "CAR", defaultValue = "CAR")
    private String vehicleType = "CAR";

    @Schema(description = "Booking timing: INSTANT or SCHEDULED", example = "SCHEDULED", defaultValue = "SCHEDULED")
    private String bookingType = "SCHEDULED";

    @Schema(description = "Trip type: ONE_WAY or ROUND_TRIP", example = "ONE_WAY", requiredMode = Schema.RequiredMode.REQUIRED)
    private String tripType = "ONE_WAY";

    @Schema(description = "Travel pickup date and time (ISO-8601)", example = "2026-12-05T08:00:00", requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDateTime scheduledPickupTime;

    @Schema(description = "Return date (required only for ROUND_TRIP)", example = "2026-12-07")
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
    public String getBookingType() { return bookingType; }
    public void setBookingType(String bookingType) { this.bookingType = bookingType; }
    public String getTripType() { return tripType; }
    public void setTripType(String tripType) { this.tripType = tripType; }
    public LocalDateTime getScheduledPickupTime() { return scheduledPickupTime; }
    public void setScheduledPickupTime(LocalDateTime scheduledPickupTime) { this.scheduledPickupTime = scheduledPickupTime; }
    public LocalDate getReturnDate() { return returnDate; }
    public void setReturnDate(LocalDate returnDate) { this.returnDate = returnDate; }
}

