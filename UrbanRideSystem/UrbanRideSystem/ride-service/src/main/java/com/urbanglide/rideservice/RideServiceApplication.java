package com.urbanglide.rideservice;

import com.urbanglide.rideservice.dto.OutstationRideRequest;
import com.urbanglide.rideservice.dto.ScheduledRideRequest;
import com.urbanglide.rideservice.model.Ride;
import com.urbanglide.rideservice.model.VehicleType;
import com.urbanglide.rideservice.repository.RideRepository;
import com.urbanglide.rideservice.service.FareCalculationService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.core.env.Environment;

@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients
@RestController
@RequestMapping("/api/rides")
public class RideServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(RideServiceApplication.class, args);
    }

    @Autowired
    private RideRepository rideRepository;

    @Autowired
    private PaymentClient paymentClient;

    @Autowired
    private com.urbanglide.rideservice.repository.RideFeedbackRepository feedbackRepository;

    @Autowired
    private DriverClient driverClient;

    @Autowired
    private FareCalculationService fareCalculationService;

    @Autowired
    private Environment env;

    @GetMapping("/instance")
    public ResponseEntity<?> getInstanceInfo() {
        String port = env.getProperty("local.server.port");
        if (port == null)
            port = env.getProperty("server.port");
        return ResponseEntity.ok(Map.of("service", "RIDE-SERVICE", "port", port != null ? port : "unknown"));
    }

    @Operation(summary = "Book an instant local ride")
    @PostMapping("/book")
    public ResponseEntity<?> bookRide(@RequestParam("userId") String userId,
            @RequestParam("source") String source,
            @RequestParam("destination") String destination,
            @RequestParam(value = "sourceLatitude", required = false) Double sourceLatitude,
            @RequestParam(value = "sourceLongitude", required = false) Double sourceLongitude,
            @RequestParam(value = "destinationLatitude", required = false) Double destinationLatitude,
            @RequestParam(value = "destinationLongitude", required = false) Double destinationLongitude,
            @RequestParam(value = "vehicleType", defaultValue = "CAR") String vehicleType) {
        Optional<VehicleType> parsedType = VehicleType.fromString(vehicleType);
        if (parsedType.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Unsupported vehicle type: " + vehicleType));
        }

        Ride ride = new Ride();
        ride.setRideId("RIDE-" + System.currentTimeMillis());
        ride.setUserId(userId);
        ride.setSource(source);
        ride.setDestination(destination);
        ride.setSourceLatitude(sourceLatitude);
        ride.setSourceLongitude(sourceLongitude);
        ride.setDestinationLatitude(destinationLatitude);
        ride.setDestinationLongitude(destinationLongitude);
        ride.setVehicleType(parsedType.get().name());
        ride.setStatus("REQUESTED");
        ride.setBookingType("INSTANT");
        ride.setRideType("LOCAL");

        FareCalculationService.DistanceEstimate distEstimate = fareCalculationService.estimateDistance(
                sourceLatitude, sourceLongitude, destinationLatitude, destinationLongitude, false);
        ride.setEstimatedDistanceKm(distEstimate.distanceKm());

        // Dynamic Surge Pricing Engine
        int activeRequests = rideRepository.findByStatus("REQUESTED").size();
        int activeDrivers = 1; // Default to 1 to avoid division by zero
        try {
            List<Map<String, Object>> nearby = driverClient.getNearbyDrivers(
                    sourceLatitude != null ? sourceLatitude : 16.5,
                    sourceLongitude != null ? sourceLongitude : 80.6,
                    15.0, vehicleType);
            if (nearby != null && !nearby.isEmpty()) {
                activeDrivers = nearby.size();
            }
        } catch (Exception e) {
        }

        double surgeMultiplier = 1.0;
        double ratio = (double) activeRequests / activeDrivers;
        if (ratio > 1.5)
            surgeMultiplier = 1.5;
        if (ratio > 3.0)
            surgeMultiplier = 2.0;
        if (activeDrivers == 1 && activeRequests > 5)
            surgeMultiplier = 2.5;

        BigDecimal finalFare = fareCalculationService.calculateLocalFare(
                distEstimate.distanceKm(), vehicleType, surgeMultiplier);
        ride.setAmount(finalFare);

        rideRepository.save(ride);
        return ResponseEntity
                .ok(Map.of("ride", ride, "surgeApplied", surgeMultiplier > 1.0, "surgeMultiplier", surgeMultiplier));
    }

    @GetMapping("/all")
    public ResponseEntity<List<Ride>> getAllRides() {
        return ResponseEntity.ok(rideRepository.findAll());
    }

    @Operation(summary = "List requested rides filtered by the authenticated driver's registered vehicle type")
    @GetMapping("/requested")
    public ResponseEntity<?> getRequestedRides(
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole) {
        if (authDriverId != null && !authDriverId.isBlank() && !"ADMIN".equalsIgnoreCase(authRole)) {
            Optional<String> eligibleVehicleType = resolveEligibleDriverVehicleType(authDriverId);
            if (eligibleVehicleType.isEmpty()) {
                return ResponseEntity.ok(List.of());
            }
            return ResponseEntity.ok(
                    rideRepository.findByStatusAndVehicleTypeIgnoreCase("REQUESTED", eligibleVehicleType.get()));
        }
        return ResponseEntity.ok(rideRepository.findByStatus("REQUESTED"));
    }

    @GetMapping("/clearstale")
    public ResponseEntity<?> clearStale() {
        List<Ride> stale = rideRepository.findByStatus("REQUESTED");
        for (Ride r : stale) {
            r.setStatus("COMPLETED");
            rideRepository.save(r);
        }
        return ResponseEntity.ok("Cleared " + stale.size() + " stale rides.");
    }

    @Operation(summary = "List rides for the authenticated passenger")
    @GetMapping("/user")
    public ResponseEntity<?> getUserRides(
            @RequestHeader(value = "X-User-Id", required = false) String authUserId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole,
            @RequestParam(value = "userId", required = false) String userId) {
        String effectiveUserId = resolveAuthorizedPassenger(authUserId, authRole, userId);
        if (effectiveUserId == null) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied: cannot view another passenger's rides"));
        }
        return ResponseEntity.ok(rideRepository.findByUserIdOrderByIdDesc(effectiveUserId));
    }

    @Operation(summary = "Get ride summary counts for the authenticated passenger")
    @GetMapping("/user/summary")
    public ResponseEntity<?> getUserRideSummary(
            @RequestHeader(value = "X-User-Id", required = false) String authUserId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole,
            @RequestParam(value = "userId", required = false) String userId) {
        String effectiveUserId = resolveAuthorizedPassenger(authUserId, authRole, userId);
        if (effectiveUserId == null) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied: cannot view another passenger's summary"));
        }

        List<Ride> all = rideRepository.findByUserIdOrderByIdDesc(effectiveUserId);
        long totalRides = all.size();
        long scheduledRides = 0;
        long activeRides = 0;
        long completedRides = 0;

        for (Ride r : all) {
            String status = r.getStatus() != null ? r.getStatus().toUpperCase() : "";
            boolean isCompleted = "COMPLETED".equals(status) || "COMPLETED_PAID".equals(status);
            boolean isCancelledOrRejected = "CANCELLED".equals(status) || "REJECTED".equals(status);

            if (isCompleted) {
                completedRides++;
            } else if (!isCancelledOrRejected) {
                boolean isScheduledNotStarted = "SCHEDULED".equalsIgnoreCase(r.getBookingType())
                        && ("SCHEDULED".equals(status) || "ACCEPTED".equals(status));
                if (isScheduledNotStarted) {
                    scheduledRides++;
                } else if ("REQUESTED".equals(status)
                        || "ACCEPTED".equals(status)
                        || "DRIVER_APPROACHING".equals(status)
                        || "DRIVER_ARRIVED".equals(status)
                        || "IN_PROGRESS".equals(status)) {
                    activeRides++;
                }
            }
        }

        Map<String, Object> summary = new HashMap<>();
        summary.put("userId", effectiveUserId);
        summary.put("totalRides", totalRides);
        summary.put("scheduledRides", scheduledRides);
        summary.put("activeRides", activeRides);
        summary.put("completedRides", completedRides);
        return ResponseEntity.ok(summary);
    }

    @Operation(summary = "List active/upcoming scheduled rides for the authenticated passenger")
    @GetMapping("/user/scheduled")
    public ResponseEntity<?> getUserScheduledDashboardRides(
            @RequestHeader(value = "X-User-Id", required = false) String authUserId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole,
            @RequestParam(value = "userId", required = false) String userId) {
        String effectiveUserId = resolveAuthorizedPassenger(authUserId, authRole, userId);
        if (effectiveUserId == null) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied: cannot view another passenger's scheduled rides"));
        }
        List<Ride> scheduled = rideRepository
                .findByUserIdAndBookingTypeOrderByScheduledPickupTimeAsc(effectiveUserId, "SCHEDULED")
                .stream()
                .filter(r -> {
                    String s = r.getStatus() != null ? r.getStatus().toUpperCase() : "";
                    return !"COMPLETED".equals(s) && !"COMPLETED_PAID".equals(s)
                            && !"CANCELLED".equals(s) && !"REJECTED".equals(s);
                })
                .toList();
        return ResponseEntity.ok(scheduled);
    }

    @Operation(summary = "List completed rides for the authenticated passenger")
    @GetMapping("/user/completed")
    public ResponseEntity<?> getUserCompletedRides(
            @RequestHeader(value = "X-User-Id", required = false) String authUserId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole,
            @RequestParam(value = "userId", required = false) String userId) {
        String effectiveUserId = resolveAuthorizedPassenger(authUserId, authRole, userId);
        if (effectiveUserId == null) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied: cannot view another passenger's completed rides"));
        }
        return ResponseEntity.ok(rideRepository.findByUserIdAndStatusInOrderByIdDesc(
                effectiveUserId, List.of("COMPLETED", "COMPLETED_PAID")));
    }

    private String resolveAuthorizedPassenger(String authUserId, String authRole, String requestedUserId) {
        if (authUserId != null && !authUserId.isBlank()) {
            if (requestedUserId != null && !requestedUserId.isBlank()
                    && !requestedUserId.equals(authUserId)
                    && !"ADMIN".equalsIgnoreCase(authRole)) {
                return null;
            }
            return authUserId;
        }
        return (requestedUserId != null && !requestedUserId.isBlank()) ? requestedUserId : null;
    }

    private void populateDriverSnapshot(Ride ride, String driverId) {
        ride.setDriverId(driverId);
        ride.setAcceptedAt(LocalDateTime.now());
        String resolvedName = driverId;
        String resolvedVehicleType = ride.getVehicleType();
        String resolvedVehicleNumber = null;
        try {
            Map<String, Object> driverInfo = driverClient.getDriverStatus(driverId);
            if (driverInfo != null) {
                if (driverInfo.get("name") != null && !String.valueOf(driverInfo.get("name")).isBlank()) {
                    resolvedName = String.valueOf(driverInfo.get("name"));
                }
                if (driverInfo.get("vehicleType") != null && !String.valueOf(driverInfo.get("vehicleType")).isBlank()) {
                    resolvedVehicleType = String.valueOf(driverInfo.get("vehicleType"));
                }
                if (driverInfo.get("vehicleNumber") != null && !String.valueOf(driverInfo.get("vehicleNumber")).isBlank()) {
                    resolvedVehicleNumber = String.valueOf(driverInfo.get("vehicleNumber"));
                }
            }
        } catch (Exception e) {
            // Keep fallback values if driver-service lookup is temporarily unavailable
        }
        ride.setDriverName(resolvedName);
        ride.setDriverVehicleType(resolvedVehicleType);
        ride.setDriverVehicleNumber(resolvedVehicleNumber);
    }

    private boolean isDriverAuthorizedForRide(Ride ride, String authDriverId, String authRole) {
        if (authDriverId != null && !authDriverId.isBlank() && !"ADMIN".equalsIgnoreCase(authRole)) {
            return ride.getDriverId() != null && ride.getDriverId().equals(authDriverId);
        }
        return true;
    }

    private String resolveAuthorizedDriver(String authDriverId, String authRole, String requestedDriverId) {
        if (authDriverId != null && !authDriverId.isBlank()) {
            if (requestedDriverId != null && !requestedDriverId.isBlank()
                    && !requestedDriverId.equals(authDriverId)
                    && !"ADMIN".equalsIgnoreCase(authRole)) {
                return null;
            }
            return authDriverId;
        }
        return (requestedDriverId != null && !requestedDriverId.isBlank()) ? requestedDriverId : null;
    }

    private Optional<String> resolveEligibleDriverVehicleType(String driverId) {
        try {
            Map<String, Object> driverInfo = driverClient.getDriverStatus(driverId);
            if (driverInfo == null) {
                return Optional.empty();
            }
            String verification = driverInfo.get("verificationStatus") != null
                    ? String.valueOf(driverInfo.get("verificationStatus")) : "";
            String status = driverInfo.get("status") != null
                    ? String.valueOf(driverInfo.get("status")) : "";
            String vType = driverInfo.get("vehicleType") != null
                    ? String.valueOf(driverInfo.get("vehicleType")) : "";
            if (!"APPROVED".equalsIgnoreCase(verification) || !"AVAILABLE".equalsIgnoreCase(status) || vType.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(vType.trim().toUpperCase());
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private ResponseEntity<?> verifyDriverEligibilityForRide(String driverId, Ride ride) {
        Map<String, Object> driverInfo;
        try {
            driverInfo = driverClient.getDriverStatus(driverId);
        } catch (Exception e) {
            return ResponseEntity.status(403).body(Map.of("error", "Unable to verify driver eligibility"));
        }
        if (driverInfo == null) {
            return ResponseEntity.status(403).body(Map.of("error", "Driver profile not found"));
        }
        String verification = driverInfo.get("verificationStatus") != null
                ? String.valueOf(driverInfo.get("verificationStatus")) : "";
        if (!"APPROVED".equalsIgnoreCase(verification)) {
            return ResponseEntity.status(403).body(Map.of("error", "Driver KYC is not approved"));
        }
        String driverStatus = driverInfo.get("status") != null
                ? String.valueOf(driverInfo.get("status")) : "";
        if (!"AVAILABLE".equalsIgnoreCase(driverStatus)) {
            return ResponseEntity.status(403).body(Map.of("error", "Driver is not available to accept rides"));
        }
        String driverVehicleType = driverInfo.get("vehicleType") != null
                ? String.valueOf(driverInfo.get("vehicleType")) : "";
        String rideVehicleType = ride.getVehicleType() != null ? ride.getVehicleType() : "";
        if (driverVehicleType.isBlank() || !driverVehicleType.trim().equalsIgnoreCase(rideVehicleType.trim())) {
            return ResponseEntity.status(403).body(Map.of(
                    "error", "Vehicle type mismatch: ride requires " + rideVehicleType
                            + " but driver is registered as " + (driverVehicleType.isBlank() ? "UNKNOWN" : driverVehicleType)));
        }
        return null;
    }

    @Operation(summary = "List rides assigned to the authenticated driver")
    @GetMapping("/driver")
    public ResponseEntity<?> getDriverRides(
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole,
            @RequestParam(value = "driverId", required = false) String driverId) {
        String effectiveDriverId = resolveAuthorizedDriver(authDriverId, authRole, driverId);
        if (effectiveDriverId == null) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied: cannot view another driver's rides"));
        }
        return ResponseEntity.ok(rideRepository.findByDriverIdOrderByIdDesc(effectiveDriverId));
    }

    @Operation(summary = "Accept an instant or scheduled ride")
    @PostMapping("/accept")
    @Transactional
    public ResponseEntity<?> acceptRide(@RequestParam("rideId") String rideId,
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole,
            @RequestParam(value = "driverId", required = false) String providedDriverId) {

        Optional<Ride> optionalRide = rideRepository.findByRideIdForUpdate(rideId);
        if (optionalRide.isPresent()) {
            Ride ride = optionalRide.get();

            // Broadcast Model: Safely derive trusted identity
            String actualDriverId = (authDriverId != null && !authDriverId.isEmpty()) ? authDriverId : providedDriverId;

            // SECURITY 403 CHECK
            if (actualDriverId == null || actualDriverId.isEmpty()
                    || (providedDriverId != null && !providedDriverId.equals(actualDriverId))) {
                return ResponseEntity.status(403)
                        .body(Map.of("error", "Driver is not authorized to accept this ride."));
            }
            if (authRole != null && !authRole.isBlank()
                    && !"DRIVER".equalsIgnoreCase(authRole) && !"ADMIN".equalsIgnoreCase(authRole)) {
                return ResponseEntity.status(403)
                        .body(Map.of("error", "Insufficient permissions: DRIVER role required."));
            }

            if ("ACCEPTED".equals(ride.getStatus()) || "IN_PROGRESS".equals(ride.getStatus())) {
                return ResponseEntity.status(409)
                        .body(Map.of("error", "Ride has already been accepted by another driver."));
            }
            if (!"REQUESTED".equals(ride.getStatus()) && !"SCHEDULED".equals(ride.getStatus())) {
                return ResponseEntity.badRequest().body(Map.of("error", "Ride is not in REQUESTED or SCHEDULED state"));
            }

            ResponseEntity<?> eligibilityError = verifyDriverEligibilityForRide(actualDriverId, ride);
            if (eligibilityError != null) {
                return eligibilityError;
            }

            // Mark driver as Busy only for instant rides
            if (!"SCHEDULED".equalsIgnoreCase(ride.getBookingType())) {
                try {
                    driverClient.updateDriverStatus(actualDriverId, "ON_RIDE");
                } catch (Exception e) {
                }
            }

            ride.setStatus("ACCEPTED");
            populateDriverSnapshot(ride, actualDriverId);
            rideRepository.save(ride);
            return ResponseEntity.ok(ride);
        }
        return ResponseEntity.status(404).body(Map.of("error", "Ride no longer exists."));
    }

    @PostMapping("/approach")
    public ResponseEntity<?> approachRide(@RequestParam("rideId") String rideId,
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole) {
        Optional<Ride> optionalRide = rideRepository.findByRideId(rideId);
        if (optionalRide.isPresent()) {
            Ride ride = optionalRide.get();
            if (!isDriverAuthorizedForRide(ride, authDriverId, authRole)) {
                return ResponseEntity.status(403).body(Map.of("error", "Driver is not authorized to update this ride"));
            }
            if (!"ACCEPTED".equals(ride.getStatus())) {
                return ResponseEntity.badRequest().body(Map.of("error", "Ride is not in ACCEPTED state"));
            }
            ride.setStatus("DRIVER_APPROACHING");
            rideRepository.save(ride);
            return ResponseEntity.ok(ride);
        }
        return ResponseEntity.badRequest().body(Map.of("error", "Ride not found"));
    }

    @PostMapping("/arrive")
    public ResponseEntity<?> arriveRide(@RequestParam("rideId") String rideId,
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole) {
        Optional<Ride> optionalRide = rideRepository.findByRideId(rideId);
        if (optionalRide.isPresent()) {
            Ride ride = optionalRide.get();
            if (!isDriverAuthorizedForRide(ride, authDriverId, authRole)) {
                return ResponseEntity.status(403).body(Map.of("error", "Driver is not authorized to update this ride"));
            }
            if (!"DRIVER_APPROACHING".equals(ride.getStatus())) {
                return ResponseEntity.badRequest().body(Map.of("error", "Ride is not in DRIVER_APPROACHING state"));
            }
            ride.setStatus("DRIVER_ARRIVED");
            rideRepository.save(ride);
            return ResponseEntity.ok(ride);
        }
        return ResponseEntity.badRequest().body(Map.of("error", "Ride not found"));
    }

    @PostMapping("/start")
    public ResponseEntity<?> startRide(@RequestParam("rideId") String rideId,
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole) {
        Optional<Ride> optionalRide = rideRepository.findByRideId(rideId);
        if (optionalRide.isPresent()) {
            Ride ride = optionalRide.get();
            if (!isDriverAuthorizedForRide(ride, authDriverId, authRole)) {
                return ResponseEntity.status(403).body(Map.of("error", "Driver is not authorized to update this ride"));
            }
            if (!"DRIVER_ARRIVED".equals(ride.getStatus())) {
                return ResponseEntity.badRequest().body(Map.of("error", "Ride is not in DRIVER_ARRIVED state"));
            }
            ride.setStatus("IN_PROGRESS");
            rideRepository.save(ride);
            return ResponseEntity.ok(ride);
        }
        return ResponseEntity.badRequest().body(Map.of("error", "Ride not found"));
    }

    @PostMapping("/complete")
    public ResponseEntity<?> completeRide(@RequestParam("rideId") String rideId,
            @RequestParam("driverId") String driverId,
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole) {
        Optional<Ride> optionalRide = rideRepository.findByRideId(rideId);
        if (optionalRide.isPresent()) {
            Ride ride = optionalRide.get();

            // Check duplicate completion
            if ("COMPLETED".equals(ride.getStatus())) {
                return ResponseEntity.status(409).body(Map.of("error", "Ride already completed"));
            }

            // Validate state
            if (!"IN_PROGRESS".equals(ride.getStatus())) {
                return ResponseEntity.badRequest().body(Map.of("error", "Ride is not in IN_PROGRESS state"));
            }

            // Validate driver ownership
            if (ride.getDriverId() == null || !ride.getDriverId().equals(driverId)
                    || !isDriverAuthorizedForRide(ride, authDriverId, authRole)) {
                return ResponseEntity.status(403).body(Map.of("error", "Driver does not own this ride"));
            }

            // Auto process payment safely
            Map<String, Object> paymentStatus;
            try {
                paymentStatus = paymentClient.processPayment(rideId, ride.getAmount());
            } catch (Exception e) {
                return ResponseEntity.status(500).body(Map.of("error", "Payment processing failed", "message",
                        e.getMessage(), "rideId", rideId, "fare", ride.getAmount()));
            }

            ride.setStatus("COMPLETED");
            ride.setCompletedAt(LocalDateTime.now());
            ride.setPaymentStatus("PAID");
            rideRepository.save(ride);

            // Free the driver
            try {
                driverClient.updateDriverStatus(ride.getDriverId(), "AVAILABLE");
            } catch (Exception e) {
                // Ignore driver status update failure to not rollback actual completion
            }

            return ResponseEntity.ok(Map.of("message", "Ride completed and payment processed automatically.", "ride",
                    ride, "payment", paymentStatus));
        }
        return ResponseEntity.badRequest().body(Map.of("error", "Ride not found"));
    }

    @PostMapping("/pay")
    public ResponseEntity<?> payForRide(@RequestParam("rideId") String rideId) {
        Optional<Ride> optionalRide = rideRepository.findByRideId(rideId);
        if (optionalRide.isPresent()) {
            Ride ride = optionalRide.get();
            if (!"PENDING_PAYMENT".equals(ride.getStatus())) {
                return ResponseEntity.badRequest().body(Map.of("error", "Ride is not in PENDING_PAYMENT state"));
            }

            Map<String, Object> paymentStatus = paymentClient.processPayment(rideId, ride.getAmount());
            ride.setStatus("COMPLETED_PAID");
            rideRepository.save(ride);

            Map<String, Object> response = new HashMap<>();
            response.put("ride", ride);
            response.put("paymentDetails", paymentStatus);
            response.put("message", "Payment processed successfully.");

            return ResponseEntity.ok(response);
        }
        return ResponseEntity.badRequest().body(Map.of("error", "Ride not found"));
    }

    @PostMapping("/{rideId}/feedback")
    public ResponseEntity<?> submitFeedback(@PathVariable("rideId") String rideId,
            @RequestHeader(value = "X-User-Id", required = false) String passengerId,
            @RequestBody java.util.Map<String, Object> body) {
        Optional<Ride> optRide = rideRepository.findByRideId(rideId);
        if (optRide.isEmpty())
            return ResponseEntity.status(404).body(Map.of("error", "Ride not found"));

        Ride ride = optRide.get();
        if (!"COMPLETED".equals(ride.getStatus())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Ride is not completed yet"));
        }

        if (passengerId != null && !passengerId.equals(ride.getUserId())) {
            return ResponseEntity.status(403).body(Map.of("error", "Only the passenger can submit feedback"));
        }

        if (feedbackRepository.findByRideId(rideId).isPresent()) {
            return ResponseEntity.status(409).body(Map.of("error", "Feedback already submitted for this ride"));
        }

        Integer rating = (Integer) body.get("rating");
        if (rating == null || rating < 1 || rating > 5) {
            return ResponseEntity.badRequest().body(Map.of("error", "Rating must be between 1 and 5"));
        }

        String comment = (String) body.get("comment");

        com.urbanglide.rideservice.model.RideFeedback feedback = new com.urbanglide.rideservice.model.RideFeedback(
                rideId, ride.getUserId(), ride.getDriverId(), rating, comment);
        feedbackRepository.save(feedback);

        return ResponseEntity.ok(Map.of("success", true, "message", "Feedback submitted"));
    }

    @GetMapping("/nearby-drivers")
    public ResponseEntity<?> findNearbyDrivers(@RequestParam("latitude") Double latitude,
            @RequestParam("longitude") Double longitude,
            @RequestParam(value = "radius", defaultValue = "5.0") Double radius,
            @RequestParam(value = "vehicleType", required = false) String vehicleType) {
        List<Map<String, Object>> nearbyDrivers = driverClient.getNearbyDrivers(latitude, longitude, radius,
                vehicleType);
        return ResponseEntity.ok(nearbyDrivers);
    }

    @GetMapping("/track/{rideId}")
    public ResponseEntity<?> shareableTrackLive(@PathVariable("rideId") String rideId) {
        Optional<Ride> optionalRide = rideRepository.findByRideId(rideId);
        if (optionalRide.isPresent()) {
            Ride ride = optionalRide.get();
            Map<String, Object> trackingData = new HashMap<>();
            trackingData.put("ride", ride);

            // If driver assigned, fetch their live location & details for tracking
            if (ride.getDriverId() != null && !ride.getDriverId().isEmpty()) {
                Map<String, Object> driverInfo = new HashMap<>();
                driverInfo.put("driverId", ride.getDriverId());
                driverInfo.put("driverName", ride.getDriverName() != null ? ride.getDriverName() : ride.getDriverId());
                driverInfo.put("vehicleType", ride.getDriverVehicleType() != null ? ride.getDriverVehicleType() : ride.getVehicleType());
                driverInfo.put("vehicleNumber", ride.getDriverVehicleNumber());
                try {
                    Map<String, Object> driverData = driverClient.getDriverStatus(ride.getDriverId());
                    trackingData.put("driverLocation", driverData);
                    if (driverData != null) {
                        if (driverData.get("name") != null) driverInfo.put("driverName", driverData.get("name"));
                        if (driverData.get("vehicleType") != null) driverInfo.put("vehicleType", driverData.get("vehicleType"));
                        if (driverData.get("vehicleNumber") != null) driverInfo.put("vehicleNumber", driverData.get("vehicleNumber"));
                    }
                } catch (Exception e) {
                    trackingData.put("driverLocation", "Unavailable");
                }
                trackingData.put("driverInfo", driverInfo);
            }
            return ResponseEntity.ok(trackingData);
        }
        return ResponseEntity.notFound().build();
    }

    // ======= SCHEDULED & OUTSTATION BOOKING APIs =======

    @Operation(summary = "Book a scheduled ride (Local or Outstation)")
    @PostMapping("/scheduled/book")
    public ResponseEntity<?> bookScheduledRide(
            @RequestHeader(value = "X-User-Id", required = false) String authUserId,
            @RequestBody ScheduledRideRequest request) {
        String effectiveUserId = (authUserId != null && !authUserId.isBlank()) ? authUserId : request.getUserId();
        if (effectiveUserId == null || effectiveUserId.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "userId is required"));
        }
        if (request.getSource() == null || request.getSource().isBlank()
                || request.getDestination() == null || request.getDestination().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Pickup and destination are required"));
        }
        if (request.getSource().trim().equalsIgnoreCase(request.getDestination().trim())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Pickup and destination cannot be identical"));
        }
        if (request.getScheduledPickupTime() == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "scheduledPickupTime is required"));
        }
        if (!request.getScheduledPickupTime().isAfter(LocalDateTime.now())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Scheduled pickup time must be in the future"));
        }

        String rideType = request.getRideType() != null ? request.getRideType().toUpperCase().trim() : "LOCAL";
        if (!"LOCAL".equals(rideType) && !"OUTSTATION".equals(rideType)) {
            return ResponseEntity.badRequest().body(Map.of("error", "rideType must be LOCAL or OUTSTATION"));
        }

        String tripType = null;
        LocalDate returnDate = null;
        if ("OUTSTATION".equals(rideType)) {
            tripType = request.getTripType() != null ? request.getTripType().toUpperCase().trim() : "ONE_WAY";
            if (!"ONE_WAY".equals(tripType) && !"ROUND_TRIP".equals(tripType)) {
                return ResponseEntity.badRequest().body(Map.of("error", "tripType must be ONE_WAY or ROUND_TRIP"));
            }
            if ("ROUND_TRIP".equals(tripType)) {
                if (request.getReturnDate() == null) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Return date is required for round-trip outstation rides"));
                }
                LocalDate departureDate = request.getScheduledPickupTime().toLocalDate();
                if (!request.getReturnDate().isAfter(departureDate)) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Return date must be after departure date"));
                }
                returnDate = request.getReturnDate();
            }
        }

        // Prevent accidental duplicate scheduled bookings within +/- 5 minutes
        List<Ride> duplicates = rideRepository.findDuplicateScheduledRides(
                effectiveUserId,
                request.getSource().trim(),
                request.getDestination().trim(),
                request.getScheduledPickupTime().minusMinutes(5),
                request.getScheduledPickupTime().plusMinutes(5));
        if (!duplicates.isEmpty()) {
            return ResponseEntity.status(409).body(Map.of("error", "Duplicate scheduled booking already exists for this route and time"));
        }

        boolean isOutstation = "OUTSTATION".equals(rideType);
        FareCalculationService.DistanceEstimate dist = fareCalculationService.estimateDistance(
                request.getSourceLatitude(), request.getSourceLongitude(),
                request.getDestinationLatitude(), request.getDestinationLongitude(),
                isOutstation);

        String rawVehicleType = request.getVehicleType() != null ? request.getVehicleType() : "CAR";
        Optional<VehicleType> parsedVehicle = VehicleType.fromString(rawVehicleType);
        if (parsedVehicle.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Unsupported vehicle type: " + rawVehicleType));
        }
        String vehicleType = parsedVehicle.get().name();
        BigDecimal fare = isOutstation
                ? fareCalculationService.calculateOutstationFare(dist.distanceKm(), vehicleType, tripType)
                : fareCalculationService.calculateLocalFare(dist.distanceKm(), vehicleType, 1.0);

        Ride ride = new Ride();
        ride.setRideId("SCH-" + System.currentTimeMillis());
        ride.setUserId(effectiveUserId);
        ride.setSource(request.getSource().trim());
        ride.setDestination(request.getDestination().trim());
        ride.setSourceLatitude(request.getSourceLatitude());
        ride.setSourceLongitude(request.getSourceLongitude());
        ride.setDestinationLatitude(request.getDestinationLatitude());
        ride.setDestinationLongitude(request.getDestinationLongitude());
        ride.setVehicleType(vehicleType);
        ride.setBookingType("SCHEDULED");
        ride.setRideType(rideType);
        ride.setTripType(tripType);
        ride.setScheduledPickupTime(request.getScheduledPickupTime());
        ride.setReturnDate(returnDate);
        ride.setEstimatedDistanceKm(dist.distanceKm());
        ride.setAmount(fare);
        ride.setStatus("SCHEDULED");

        rideRepository.save(ride);
        return ResponseEntity.ok(Map.of(
                "ride", ride,
                "distanceSource", dist.source(),
                "message", "Scheduled ride booked successfully"
        ));
    }

    @Operation(summary = "List available scheduled rides matching the driver's registered vehicle type")
    @GetMapping("/scheduled/available")
    public ResponseEntity<List<Ride>> getAvailableScheduledRides(
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole) {
        if (authDriverId != null && !authDriverId.isBlank() && !"ADMIN".equalsIgnoreCase(authRole)) {
            Optional<String> eligibleVehicleType = resolveEligibleDriverVehicleType(authDriverId);
            if (eligibleVehicleType.isEmpty()) {
                return ResponseEntity.ok(List.of());
            }
            return ResponseEntity.ok(
                    rideRepository.findByBookingTypeAndStatusAndVehicleTypeIgnoreCaseOrderByScheduledPickupTimeAsc(
                            "SCHEDULED", "SCHEDULED", eligibleVehicleType.get()));
        }
        return ResponseEntity.ok(
                rideRepository.findByBookingTypeAndStatusOrderByScheduledPickupTimeAsc("SCHEDULED", "SCHEDULED"));
    }

    @Operation(summary = "Accept a scheduled ride (concurrency-safe with pessimistic lock and strict vehicle matching)")
    @PostMapping("/scheduled/accept")
    @Transactional
    public ResponseEntity<?> acceptScheduledRide(
            @RequestParam("rideId") String rideId,
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole,
            @RequestParam(value = "driverId", required = false) String providedDriverId) {

        String actualDriverId = (authDriverId != null && !authDriverId.isBlank()) ? authDriverId : providedDriverId;
        if (actualDriverId == null || actualDriverId.isBlank()
                || (providedDriverId != null && !providedDriverId.equals(actualDriverId))) {
            return ResponseEntity.status(403).body(Map.of("error", "Driver is not authorized to accept this ride."));
        }
        if (authRole != null && !authRole.isBlank()
                && !"DRIVER".equalsIgnoreCase(authRole) && !"ADMIN".equalsIgnoreCase(authRole)) {
            return ResponseEntity.status(403).body(Map.of("error", "Insufficient permissions: DRIVER role required."));
        }

        Optional<Ride> optionalRide = rideRepository.findByRideIdForUpdate(rideId);
        if (optionalRide.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Scheduled ride not found"));
        }

        Ride ride = optionalRide.get();
        if (!"SCHEDULED".equalsIgnoreCase(ride.getBookingType())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Ride is not a scheduled booking"));
        }
        if ("ACCEPTED".equals(ride.getStatus()) || "IN_PROGRESS".equals(ride.getStatus())
                || "COMPLETED".equals(ride.getStatus())) {
            return ResponseEntity.status(409).body(Map.of("error", "Scheduled ride has already been accepted by another driver."));
        }
        if (!"SCHEDULED".equals(ride.getStatus())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Ride is not in SCHEDULED state"));
        }

        ResponseEntity<?> eligibilityError = verifyDriverEligibilityForRide(actualDriverId, ride);
        if (eligibilityError != null) {
            return eligibilityError;
        }

        ride.setStatus("ACCEPTED");
        populateDriverSnapshot(ride, actualDriverId);
        rideRepository.save(ride);
        return ResponseEntity.ok(ride);
    }

    @Operation(summary = "List scheduled rides for a passenger")
    @GetMapping("/scheduled/user")
    public ResponseEntity<?> getUserScheduledRides(
            @RequestHeader(value = "X-User-Id", required = false) String authUserId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole,
            @RequestParam(value = "userId", required = false) String userId) {
        String effectiveUserId = resolveAuthorizedPassenger(authUserId, authRole, userId);
        if (effectiveUserId == null) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied: cannot view another passenger's scheduled rides"));
        }
        return ResponseEntity.ok(
                rideRepository.findByUserIdAndBookingTypeOrderByScheduledPickupTimeAsc(effectiveUserId, "SCHEDULED"));
    }

    @Operation(summary = "List scheduled rides assigned to the authenticated driver")
    @GetMapping("/scheduled/driver")
    public ResponseEntity<?> getDriverScheduledRides(
            @RequestHeader(value = "X-User-Id", required = false) String authDriverId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole,
            @RequestParam(value = "driverId", required = false) String driverId) {
        String effectiveDriverId = resolveAuthorizedDriver(authDriverId, authRole, driverId);
        if (effectiveDriverId == null) {
            return ResponseEntity.status(403).body(Map.of("error", "Access denied: cannot view another driver's scheduled rides"));
        }
        return ResponseEntity.ok(
                rideRepository.findByDriverIdAndBookingTypeOrderByScheduledPickupTimeAsc(effectiveDriverId, "SCHEDULED"));
    }

    @Operation(summary = "Estimate distance and fare for an outstation ride")
    @GetMapping("/outstation/estimate")
    public ResponseEntity<?> estimateOutstationFare(
            @RequestParam(value = "sourceLatitude", required = false) Double sourceLatitude,
            @RequestParam(value = "sourceLongitude", required = false) Double sourceLongitude,
            @RequestParam(value = "destinationLatitude", required = false) Double destinationLatitude,
            @RequestParam(value = "destinationLongitude", required = false) Double destinationLongitude,
            @RequestParam(value = "vehicleType", defaultValue = "CAR") String vehicleType,
            @RequestParam(value = "tripType", defaultValue = "ONE_WAY") String tripType) {
        FareCalculationService.DistanceEstimate dist = fareCalculationService.estimateDistance(
                sourceLatitude, sourceLongitude, destinationLatitude, destinationLongitude, true);
        BigDecimal fare = fareCalculationService.calculateOutstationFare(dist.distanceKm(), vehicleType, tripType);

        Map<String, Object> response = new HashMap<>();
        response.put("estimatedDistanceKm", dist.distanceKm());
        response.put("distanceSource", dist.source());
        response.put("estimatedFare", fare);
        response.put("baseFare", fareCalculationService.getOutstationBaseFare());
        response.put("ratePerKm", fareCalculationService.getOutstationRatePerKm());
        response.put("roundTripMultiplier", fareCalculationService.getRoundTripMultiplier());
        response.put("tripType", tripType.toUpperCase());
        response.put("vehicleType", vehicleType.toUpperCase());
        return ResponseEntity.ok(response);
    }

    @Operation(summary = "Book an outstation ride (One-Way or Round-Trip, Instant or Scheduled)")
    @PostMapping("/outstation/book")
    public ResponseEntity<?> bookOutstationRide(
            @RequestHeader(value = "X-User-Id", required = false) String authUserId,
            @RequestBody OutstationRideRequest request) {
        String effectiveUserId = (authUserId != null && !authUserId.isBlank()) ? authUserId : request.getUserId();
        if (effectiveUserId == null || effectiveUserId.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "userId is required"));
        }
        if (request.getSource() == null || request.getSource().isBlank()
                || request.getDestination() == null || request.getDestination().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Pickup and destination are required"));
        }
        if (request.getSource().trim().equalsIgnoreCase(request.getDestination().trim())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Pickup and destination cannot be identical"));
        }

        String tripType = request.getTripType() != null ? request.getTripType().toUpperCase().trim() : "ONE_WAY";
        if (!"ONE_WAY".equals(tripType) && !"ROUND_TRIP".equals(tripType)) {
            return ResponseEntity.badRequest().body(Map.of("error", "tripType must be ONE_WAY or ROUND_TRIP"));
        }

        String bookingType = request.getBookingType() != null ? request.getBookingType().toUpperCase().trim() : "SCHEDULED";
        if (!"INSTANT".equals(bookingType) && !"SCHEDULED".equals(bookingType)) {
            return ResponseEntity.badRequest().body(Map.of("error", "bookingType must be INSTANT or SCHEDULED"));
        }

        LocalDateTime pickupTime = request.getScheduledPickupTime();
        if ("SCHEDULED".equals(bookingType)) {
            if (pickupTime == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "Travel date and time are required for scheduled outstation rides"));
            }
            if (!pickupTime.isAfter(LocalDateTime.now())) {
                return ResponseEntity.badRequest().body(Map.of("error", "Travel date and pickup time must be in the future"));
            }
        } else if (pickupTime != null && !pickupTime.isAfter(LocalDateTime.now().minusMinutes(5))) {
            return ResponseEntity.badRequest().body(Map.of("error", "Travel date and pickup time cannot be in the past"));
        }

        LocalDate returnDate = null;
        if ("ROUND_TRIP".equals(tripType)) {
            if (request.getReturnDate() == null) {
                return ResponseEntity.badRequest().body(Map.of("error", "Return date is required for round-trip outstation rides"));
            }
            LocalDate departureDate = pickupTime != null ? pickupTime.toLocalDate() : LocalDate.now();
            if (!request.getReturnDate().isAfter(departureDate)) {
                return ResponseEntity.badRequest().body(Map.of("error", "Return date must be after departure date"));
            }
            returnDate = request.getReturnDate();
        }

        if ("SCHEDULED".equals(bookingType)) {
            List<Ride> duplicates = rideRepository.findDuplicateScheduledRides(
                    effectiveUserId,
                    request.getSource().trim(),
                    request.getDestination().trim(),
                    pickupTime.minusMinutes(5),
                    pickupTime.plusMinutes(5));
            if (!duplicates.isEmpty()) {
                return ResponseEntity.status(409).body(Map.of("error", "Duplicate outstation booking already exists"));
            }
        }

        FareCalculationService.DistanceEstimate dist = fareCalculationService.estimateDistance(
                request.getSourceLatitude(), request.getSourceLongitude(),
                request.getDestinationLatitude(), request.getDestinationLongitude(),
                true);
        String rawVehicleType = request.getVehicleType() != null ? request.getVehicleType() : "CAR";
        Optional<VehicleType> parsedVehicle = VehicleType.fromString(rawVehicleType);
        if (parsedVehicle.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Unsupported vehicle type: " + rawVehicleType));
        }
        String vehicleType = parsedVehicle.get().name();
        BigDecimal fare = fareCalculationService.calculateOutstationFare(dist.distanceKm(), vehicleType, tripType);

        Ride ride = new Ride();
        ride.setRideId("OUT-" + System.currentTimeMillis());
        ride.setUserId(effectiveUserId);
        ride.setSource(request.getSource().trim());
        ride.setDestination(request.getDestination().trim());
        ride.setSourceLatitude(request.getSourceLatitude());
        ride.setSourceLongitude(request.getSourceLongitude());
        ride.setDestinationLatitude(request.getDestinationLatitude());
        ride.setDestinationLongitude(request.getDestinationLongitude());
        ride.setVehicleType(vehicleType);
        ride.setBookingType(bookingType);
        ride.setRideType("OUTSTATION");
        ride.setTripType(tripType);
        ride.setScheduledPickupTime(pickupTime);
        ride.setReturnDate(returnDate);
        ride.setEstimatedDistanceKm(dist.distanceKm());
        ride.setAmount(fare);
        ride.setStatus("INSTANT".equals(bookingType) ? "REQUESTED" : "SCHEDULED");

        rideRepository.save(ride);
        return ResponseEntity.ok(Map.of(
                "ride", ride,
                "distanceSource", dist.source(),
                "message", "Outstation ride booked successfully"
        ));
    }

    @Operation(summary = "Retrieve ride booking details by rideId")
    @GetMapping("/details/{rideId}")
    public ResponseEntity<?> getRideDetails(
            @PathVariable("rideId") String rideId,
            @RequestHeader(value = "X-User-Id", required = false) String authUserId,
            @RequestHeader(value = "X-User-Role", required = false) String authRole) {
        Optional<Ride> optionalRide = rideRepository.findByRideId(rideId);
        if (optionalRide.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Ride not found"));
        }
        Ride ride = optionalRide.get();
        if (authUserId != null && !authUserId.isBlank() && !"ADMIN".equalsIgnoreCase(authRole)) {
            boolean isOwner = authUserId.equals(ride.getUserId())
                    || (ride.getDriverId() != null && authUserId.equals(ride.getDriverId()));
            if (!isOwner) {
                return ResponseEntity.status(403).body(Map.of("error", "Access denied to this ride"));
            }
        }
        return ResponseEntity.ok(ride);
    }
}

@FeignClient(name = "payment-service")
interface PaymentClient {
    @PostMapping("/api/payments/process")
    Map<String, Object> processPayment(@RequestParam("rideId") String rideId,
            @RequestParam("amount") java.math.BigDecimal amount);
}

@FeignClient(name = "driver-service")
interface DriverClient {
    @PostMapping("/api/drivers/status")
    void updateDriverStatus(@RequestParam("driverId") String driverId, @RequestParam("status") String status);

    @GetMapping("/api/drivers/status")
    Map<String, Object> getDriverStatus(@RequestParam("driverId") String driverId);

    @GetMapping("/api/drivers/nearby")
    List<Map<String, Object>> getNearbyDrivers(@RequestParam("latitude") Double latitude,
            @RequestParam("longitude") Double longitude,
            @RequestParam(value = "radius", required = false) Double radius,
            @RequestParam(value = "vehicleType", required = false) String vehicleType);
}
