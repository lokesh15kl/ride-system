package com.urbanglide.rideservice;

import com.urbanglide.rideservice.model.Ride;
import com.urbanglide.rideservice.repository.RideFeedbackRepository;
import com.urbanglide.rideservice.repository.RideRepository;
import org.junit.jupiter.api.*;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.*;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class RideServiceApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private RideRepository rideRepository;

    @Autowired
    private RideFeedbackRepository feedbackRepository;

    @MockBean
    private PaymentClient paymentClient;

    @MockBean
    private DriverClient driverClient;

    @BeforeEach
    void setUp() {
        feedbackRepository.deleteAll();
        rideRepository.deleteAll();

        // Default mock behaviors
        Map<String, Object> paymentResult = new HashMap<>();
        paymentResult.put("status", "PAID");
        paymentResult.put("message", "Payment processed");
        Mockito.when(paymentClient.processPayment(anyString(), any(BigDecimal.class)))
                .thenReturn(paymentResult);

        Map<String, Object> driverStatus = new HashMap<>();
        driverStatus.put("driverId", "driver1");
        driverStatus.put("name", "Driver One");
        driverStatus.put("status", "AVAILABLE");
        driverStatus.put("verificationStatus", "APPROVED");
        driverStatus.put("vehicleType", "CAR");
        driverStatus.put("vehicleNumber", "KA03CR1234");
        driverStatus.put("latitude", 16.5);
        driverStatus.put("longitude", 80.6);
        Mockito.when(driverClient.getDriverStatus(anyString()))
                .thenReturn(driverStatus);

        Map<String, Object> nearbyDriver = new HashMap<>();
        nearbyDriver.put("driverId", "driver1");
        nearbyDriver.put("status", "AVAILABLE");
        Mockito.when(driverClient.getNearbyDrivers(any(), any(), any(), any()))
                .thenReturn(List.of(nearbyDriver));
    }

    // ======= BOOKING TESTS =======

    @Test
    @Order(1)
    void testBookRide_Success() throws Exception {
        mockMvc.perform(post("/api/rides/book")
                        .param("userId", "rider1")
                        .param("source", "Point A")
                        .param("destination", "Point B")
                        .param("vehicleType", "CAR"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ride.rideId").exists())
                .andExpect(jsonPath("$.ride.status").value("REQUESTED"))
                .andExpect(jsonPath("$.ride.userId").value("rider1"))
                .andExpect(jsonPath("$.ride.amount").isNumber());

        assertEquals(1, rideRepository.count());
    }

    @Test
    @Order(2)
    void testBookRide_WithCoordinates() throws Exception {
        mockMvc.perform(post("/api/rides/book")
                        .param("userId", "rider2")
                        .param("source", "Home")
                        .param("destination", "Office")
                        .param("sourceLatitude", "16.5")
                        .param("sourceLongitude", "80.6")
                        .param("destinationLatitude", "16.55")
                        .param("destinationLongitude", "80.65")
                        .param("vehicleType", "BIKE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ride.vehicleType").value("BIKE"))
                .andExpect(jsonPath("$.ride.sourceLatitude").value(16.5));
    }

    // ======= RIDE LIFECYCLE TESTS =======

    private Ride createRide(String status, String driverId) {
        Ride ride = new Ride();
        ride.setRideId("RIDE-TEST-" + System.nanoTime());
        ride.setUserId("rider1");
        ride.setSource("A");
        ride.setDestination("B");
        ride.setStatus(status);
        ride.setAmount(BigDecimal.valueOf(100.00));
        ride.setVehicleType("CAR");
        if (driverId != null) ride.setDriverId(driverId);
        return rideRepository.save(ride);
    }

    @Test
    @Order(10)
    void testAcceptRide_Success() throws Exception {
        Ride ride = createRide("REQUESTED", null);

        mockMvc.perform(post("/api/rides/accept")
                        .param("rideId", ride.getRideId())
                        .param("driverId", "driver1")
                        .header("X-User-Id", "driver1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.driverId").value("driver1"));
    }

    @Test
    @Order(11)
    void testAcceptRide_AlreadyAccepted_Returns409() throws Exception {
        Ride ride = createRide("ACCEPTED", "driver1");

        mockMvc.perform(post("/api/rides/accept")
                        .param("rideId", ride.getRideId())
                        .param("driverId", "driver2")
                        .header("X-User-Id", "driver2"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Ride has already been accepted by another driver."));
    }

    @Test
    @Order(12)
    void testApproachRide_Success() throws Exception {
        Ride ride = createRide("ACCEPTED", "driver1");

        mockMvc.perform(post("/api/rides/approach")
                        .param("rideId", ride.getRideId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRIVER_APPROACHING"));
    }

    @Test
    @Order(13)
    void testApproachRide_InvalidState() throws Exception {
        Ride ride = createRide("REQUESTED", null);

        mockMvc.perform(post("/api/rides/approach")
                        .param("rideId", ride.getRideId()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ride is not in ACCEPTED state"));
    }

    @Test
    @Order(14)
    void testArriveRide_Success() throws Exception {
        Ride ride = createRide("DRIVER_APPROACHING", "driver1");

        mockMvc.perform(post("/api/rides/arrive")
                        .param("rideId", ride.getRideId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRIVER_ARRIVED"));
    }

    @Test
    @Order(15)
    void testStartRide_Success() throws Exception {
        Ride ride = createRide("DRIVER_ARRIVED", "driver1");

        mockMvc.perform(post("/api/rides/start")
                        .param("rideId", ride.getRideId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    @Test
    @Order(16)
    void testStartRide_InvalidState() throws Exception {
        Ride ride = createRide("ACCEPTED", "driver1");

        mockMvc.perform(post("/api/rides/start")
                        .param("rideId", ride.getRideId()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ride is not in DRIVER_ARRIVED state"));
    }

    @Test
    @Order(17)
    void testCompleteRide_FullLifecycle() throws Exception {
        Ride ride = createRide("IN_PROGRESS", "driver1");

        mockMvc.perform(post("/api/rides/complete")
                        .param("rideId", ride.getRideId())
                        .param("driverId", "driver1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ride.status").value("COMPLETED"))
                .andExpect(jsonPath("$.payment.status").value("PAID"))
                .andExpect(jsonPath("$.message").exists());
    }

    @Test
    @Order(18)
    void testCompleteRide_DuplicateCompletion_Returns409() throws Exception {
        Ride ride = createRide("COMPLETED", "driver1");

        mockMvc.perform(post("/api/rides/complete")
                        .param("rideId", ride.getRideId())
                        .param("driverId", "driver1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("Ride already completed"));
    }

    @Test
    @Order(19)
    void testCompleteRide_WrongDriver_Returns403() throws Exception {
        Ride ride = createRide("IN_PROGRESS", "driver1");

        mockMvc.perform(post("/api/rides/complete")
                        .param("rideId", ride.getRideId())
                        .param("driverId", "driver2"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Driver does not own this ride"));
    }

    @Test
    @Order(20)
    void testCompleteRide_InvalidState_Returns400() throws Exception {
        Ride ride = createRide("ACCEPTED", "driver1");

        mockMvc.perform(post("/api/rides/complete")
                        .param("rideId", ride.getRideId())
                        .param("driverId", "driver1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Ride is not in IN_PROGRESS state"));
    }

    // ======= FULL RIDE LIFECYCLE (REQUESTED -> COMPLETED) =======

    @Test
    @Order(30)
    void testFullRideLifecycle() throws Exception {
        // 1. Book a ride
        var bookResult = mockMvc.perform(post("/api/rides/book")
                        .param("userId", "lifecycle_rider")
                        .param("source", "Start")
                        .param("destination", "End")
                        .param("vehicleType", "CAR"))
                .andExpect(status().isOk())
                .andReturn();

        String rideId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(bookResult.getResponse().getContentAsString())
                .get("ride").get("rideId").asText();

        // 2. Accept
        mockMvc.perform(post("/api/rides/accept")
                        .param("rideId", rideId)
                        .param("driverId", "lc_driver")
                        .header("X-User-Id", "lc_driver"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        // 3. Approach
        mockMvc.perform(post("/api/rides/approach")
                        .param("rideId", rideId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRIVER_APPROACHING"));

        // 4. Arrive
        mockMvc.perform(post("/api/rides/arrive")
                        .param("rideId", rideId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRIVER_ARRIVED"));

        // 5. Start
        mockMvc.perform(post("/api/rides/start")
                        .param("rideId", rideId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        // 6. Complete + Payment
        mockMvc.perform(post("/api/rides/complete")
                        .param("rideId", rideId)
                        .param("driverId", "lc_driver"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ride.status").value("COMPLETED"))
                .andExpect(jsonPath("$.payment.status").value("PAID"));

        // 7. Verify final state
        Ride finalRide = rideRepository.findByRideId(rideId).orElseThrow();
        assertEquals("COMPLETED", finalRide.getStatus());
        assertEquals("lc_driver", finalRide.getDriverId());
    }

    // ======= QUERY TESTS =======

    @Test
    @Order(40)
    void testGetUserRides() throws Exception {
        createRide("REQUESTED", null);

        mockMvc.perform(get("/api/rides/user")
                        .param("userId", "rider1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    @Order(41)
    void testGetDriverRides() throws Exception {
        createRide("IN_PROGRESS", "testdriver");

        mockMvc.perform(get("/api/rides/driver")
                        .param("driverId", "testdriver"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
    }

    // ======= TRACKING TESTS =======

    @Test
    @Order(50)
    void testTrackRide() throws Exception {
        Ride ride = createRide("IN_PROGRESS", "trackdriver");

        mockMvc.perform(get("/api/rides/track/{rideId}", ride.getRideId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ride.rideId").value(ride.getRideId()));
    }

    @Test
    @Order(51)
    void testTrackRide_NotFound() throws Exception {
        mockMvc.perform(get("/api/rides/track/NONEXISTENT"))
                .andExpect(status().isNotFound());
    }

    // ======= SCHEDULED RIDE TESTS =======

    @Test
    @Order(60)
    void testScheduledRideCreation_Success() throws Exception {
        String futurePickup = java.time.LocalDateTime.now().plusDays(2).withNano(0).toString();
        String body = String.format(
                "{\"userId\":\"rider1\",\"source\":\"Benz Circle\",\"destination\":\"Airport\",\"vehicleType\":\"CAR\",\"scheduledPickupTime\":\"%s\"}",
                futurePickup);

        mockMvc.perform(post("/api/rides/scheduled/book")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ride.bookingType").value("SCHEDULED"))
                .andExpect(jsonPath("$.ride.rideType").value("LOCAL"))
                .andExpect(jsonPath("$.ride.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.ride.amount").isNumber());
    }

    @Test
    @Order(61)
    void testScheduledRide_PastDateTime_Rejected() throws Exception {
        String pastPickup = java.time.LocalDateTime.now().minusHours(2).withNano(0).toString();
        String body = String.format(
                "{\"userId\":\"rider1\",\"source\":\"Benz Circle\",\"destination\":\"Airport\",\"vehicleType\":\"CAR\",\"scheduledPickupTime\":\"%s\"}",
                pastPickup);

        mockMvc.perform(post("/api/rides/scheduled/book")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Scheduled pickup time must be in the future"));
    }

    @Test
    @Order(62)
    void testScheduledRide_AvailableAndSingleDriverAcceptAndUserVisibility() throws Exception {
        String futurePickup = java.time.LocalDateTime.now().plusDays(1).withNano(0).toString();
        String body = String.format(
                "{\"userId\":\"sched_user\",\"source\":\"Station\",\"destination\":\"Mall\",\"vehicleType\":\"CAR\",\"scheduledPickupTime\":\"%s\"}",
                futurePickup);

        var createRes = mockMvc.perform(post("/api/rides/scheduled/book")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn();

        String rideId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(createRes.getResponse().getContentAsString())
                .get("ride").get("rideId").asText();

        // Visible to drivers
        mockMvc.perform(get("/api/rides/scheduled/available"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].rideId").value(rideId));

        // First driver accepts -> 200, status ACCEPTED (NOT IN_PROGRESS)
        mockMvc.perform(post("/api/rides/scheduled/accept")
                        .param("rideId", rideId)
                        .param("driverId", "driver1")
                        .header("X-User-Id", "driver1")
                        .header("X-User-Role", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.driverId").value("driver1"));

        // Second driver tries to accept -> 409 Conflict
        mockMvc.perform(post("/api/rides/scheduled/accept")
                        .param("rideId", rideId)
                        .param("driverId", "driver2")
                        .header("X-User-Id", "driver2")
                        .header("X-User-Role", "DRIVER"))
                .andExpect(status().isConflict());

        // User can see assigned driver
        mockMvc.perform(get("/api/rides/scheduled/user")
                        .param("userId", "sched_user"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].driverId").value("driver1"))
                .andExpect(jsonPath("$[0].status").value("ACCEPTED"));
    }

    // ======= OUTSTATION RIDE TESTS =======

    @Test
    @Order(70)
    void testOutstationOneWayBooking_SuccessAndBackendFare() throws Exception {
        String futurePickup = java.time.LocalDateTime.now().plusDays(3).withNano(0).toString();
        String body = String.format(
                "{\"userId\":\"out_user1\",\"source\":\"Vijayawada\",\"destination\":\"Hyderabad\",\"vehicleType\":\"CAR\",\"bookingType\":\"SCHEDULED\",\"tripType\":\"ONE_WAY\",\"scheduledPickupTime\":\"%s\"}",
                futurePickup);

        mockMvc.perform(post("/api/rides/outstation/book")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ride.rideType").value("OUTSTATION"))
                .andExpect(jsonPath("$.ride.tripType").value("ONE_WAY"))
                .andExpect(jsonPath("$.ride.amount").value(2410.0)); // 250 + (120 * 18) = 2410.00
    }

    @Test
    @Order(71)
    void testOutstationRoundTripBooking_SuccessAndDoubleFare() throws Exception {
        String futurePickup = java.time.LocalDateTime.now().plusDays(3).withNano(0).toString();
        String returnDate = java.time.LocalDate.now().plusDays(5).toString();
        String body = String.format(
                "{\"userId\":\"out_user2\",\"source\":\"Vijayawada\",\"destination\":\"Tirupati\",\"vehicleType\":\"CAR\",\"bookingType\":\"SCHEDULED\",\"tripType\":\"ROUND_TRIP\",\"scheduledPickupTime\":\"%s\",\"returnDate\":\"%s\"}",
                futurePickup, returnDate);

        mockMvc.perform(post("/api/rides/outstation/book")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ride.rideType").value("OUTSTATION"))
                .andExpect(jsonPath("$.ride.tripType").value("ROUND_TRIP"))
                .andExpect(jsonPath("$.ride.returnDate").value(returnDate))
                .andExpect(jsonPath("$.ride.amount").value(4820.0)); // (250 + 120*18) * 2.0 = 4820.00
    }

    @Test
    @Order(72)
    void testOutstationRoundTrip_InvalidReturnDate_Rejected() throws Exception {
        String futurePickup = java.time.LocalDateTime.now().plusDays(5).withNano(0).toString();
        String invalidReturnDate = java.time.LocalDate.now().plusDays(4).toString();
        String body = String.format(
                "{\"userId\":\"out_user3\",\"source\":\"Vijayawada\",\"destination\":\"Chennai\",\"vehicleType\":\"CAR\",\"bookingType\":\"SCHEDULED\",\"tripType\":\"ROUND_TRIP\",\"scheduledPickupTime\":\"%s\",\"returnDate\":\"%s\"}",
                futurePickup, invalidReturnDate);

        mockMvc.perform(post("/api/rides/outstation/book")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Return date must be after departure date"));
    }

    // ======= DASHBOARD SYNC & AUTHORIZATION TESTS =======

    @Test
    @Order(80)
    void testPassengerSummaryAndLifecycleSync() throws Exception {
        // 1. Book instant ride
        var bookRes = mockMvc.perform(post("/api/rides/book")
                        .param("userId", "sync_rider")
                        .param("source", "Origin")
                        .param("destination", "Dest")
                        .param("vehicleType", "CAR"))
                .andExpect(status().isOk())
                .andReturn();

        String rideId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(bookRes.getResponse().getContentAsString())
                .get("ride").get("rideId").asText();

        // Summary: total=1, active=1, completed=0
        mockMvc.perform(get("/api/rides/user/summary").header("X-User-Id", "sync_rider"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRides").value(1))
                .andExpect(jsonPath("$.activeRides").value(1))
                .andExpect(jsonPath("$.completedRides").value(0));

        // 2. Driver accepts -> acceptedAt & driverInfo populated
        mockMvc.perform(post("/api/rides/accept")
                        .param("rideId", rideId)
                        .param("driverId", "driver1")
                        .header("X-User-Id", "driver1")
                        .header("X-User-Role", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.driverId").value("driver1"))
                .andExpect(jsonPath("$.acceptedAt").exists());

        mockMvc.perform(get("/api/rides/track/{rideId}", rideId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.driverInfo.driverId").value("driver1"));

        // 3. Approach -> Arrive -> Start -> Complete
        mockMvc.perform(post("/api/rides/approach").param("rideId", rideId)
                        .header("X-User-Id", "driver1").header("X-User-Role", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRIVER_APPROACHING"));

        mockMvc.perform(post("/api/rides/arrive").param("rideId", rideId)
                        .header("X-User-Id", "driver1").header("X-User-Role", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRIVER_ARRIVED"));

        mockMvc.perform(post("/api/rides/start").param("rideId", rideId)
                        .header("X-User-Id", "driver1").header("X-User-Role", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        mockMvc.perform(post("/api/rides/complete").param("rideId", rideId).param("driverId", "driver1")
                        .header("X-User-Id", "driver1").header("X-User-Role", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ride.status").value("COMPLETED"))
                .andExpect(jsonPath("$.ride.paymentStatus").value("PAID"));

        // 4. Summary updates: active=0, completed=1 & appears in /user/completed
        mockMvc.perform(get("/api/rides/user/summary").header("X-User-Id", "sync_rider"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRides").value(1))
                .andExpect(jsonPath("$.activeRides").value(0))
                .andExpect(jsonPath("$.completedRides").value(1));

        mockMvc.perform(get("/api/rides/user/completed").header("X-User-Id", "sync_rider"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].rideId").value(rideId))
                .andExpect(jsonPath("$[0].paymentStatus").value("PAID"));
    }

    @Test
    @Order(81)
    void testPassengerIsolation_CannotViewOtherPassengersRides() throws Exception {
        createRide("REQUESTED", null); // belongs to rider1

        mockMvc.perform(get("/api/rides/user")
                        .param("userId", "rider1")
                        .header("X-User-Id", "other_rider")
                        .header("X-User-Role", "RIDER"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/rides/user/summary")
                        .param("userId", "rider1")
                        .header("X-User-Id", "other_rider")
                        .header("X-User-Role", "RIDER"))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(82)
    void testUnauthorizedDriver_CannotUpdateRideStatus() throws Exception {
        Ride ride = createRide("ACCEPTED", "driver1");

        mockMvc.perform(post("/api/rides/approach")
                        .param("rideId", ride.getRideId())
                        .header("X-User-Id", "driver2")
                        .header("X-User-Role", "DRIVER"))
                .andExpect(status().isForbidden());
    }

    // ======= STRICT VEHICLE MATCHING & ISOLATION TESTS =======

    private void mockDriverProfile(String driverId, String vehicleType, String verificationStatus, String status) {
        Map<String, Object> profile = new HashMap<>();
        profile.put("driverId", driverId);
        profile.put("name", driverId);
        profile.put("vehicleType", vehicleType);
        profile.put("verificationStatus", verificationStatus);
        profile.put("status", status);
        profile.put("vehicleNumber", "KA01TEST");
        Mockito.when(driverClient.getDriverStatus(driverId)).thenReturn(profile);
    }

    @Test
    @Order(90)
    void testStrictVehicleVisibilityMatrix_BikeAutoCar() throws Exception {
        // Create 1 BIKE, 1 AUTO, 1 CAR ride
        Ride bikeRide = createRide("REQUESTED", null);
        bikeRide.setVehicleType("BIKE");
        rideRepository.save(bikeRide);

        Ride autoRide = createRide("REQUESTED", null);
        autoRide.setVehicleType("AUTO");
        rideRepository.save(autoRide);

        Ride carRide = createRide("REQUESTED", null);
        carRide.setVehicleType("CAR");
        rideRepository.save(carRide);

        mockDriverProfile("bike_drv", "BIKE", "APPROVED", "AVAILABLE");
        mockDriverProfile("auto_drv", "AUTO", "APPROVED", "AVAILABLE");
        mockDriverProfile("car_drv", "CAR", "APPROVED", "AVAILABLE");

        // BIKE driver sees ONLY BIKE ride
        mockMvc.perform(get("/api/rides/requested").header("X-User-Id", "bike_drv").header("X-User-Role", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].vehicleType").value("BIKE"));

        // AUTO driver sees ONLY AUTO ride
        mockMvc.perform(get("/api/rides/requested").header("X-User-Id", "auto_drv").header("X-User-Role", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].vehicleType").value("AUTO"));

        // CAR driver sees ONLY CAR ride
        mockMvc.perform(get("/api/rides/requested").header("X-User-Id", "car_drv").header("X-User-Role", "DRIVER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].vehicleType").value("CAR"));
    }

    @Test
    @Order(91)
    void testDriverAccept_VehicleMismatch_Rejected403() throws Exception {
        Ride bikeRide = createRide("REQUESTED", null);
        bikeRide.setVehicleType("BIKE");
        rideRepository.save(bikeRide);

        mockDriverProfile("auto_drv", "AUTO", "APPROVED", "AVAILABLE");

        mockMvc.perform(post("/api/rides/accept")
                        .param("rideId", bikeRide.getRideId())
                        .header("X-User-Id", "auto_drv")
                        .header("X-User-Role", "DRIVER"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error", containsString("Vehicle type mismatch")));
    }

    @Test
    @Order(92)
    void testDriverAccept_PendingKycAndUnavailable_Rejected403() throws Exception {
        Ride carRide = createRide("REQUESTED", null);

        mockDriverProfile("pending_drv", "CAR", "PENDING", "AVAILABLE");
        mockMvc.perform(post("/api/rides/accept")
                        .param("rideId", carRide.getRideId())
                        .header("X-User-Id", "pending_drv")
                        .header("X-User-Role", "DRIVER"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Driver KYC is not approved"));

        mockDriverProfile("busy_drv", "CAR", "APPROVED", "ON_RIDE");
        mockMvc.perform(post("/api/rides/accept")
                        .param("rideId", carRide.getRideId())
                        .header("X-User-Id", "busy_drv")
                        .header("X-User-Role", "DRIVER"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("Driver is not available to accept rides"));
    }

    @Test
    @Order(93)
    void testDriverIsolation_CannotViewOtherDriversAssignedRides() throws Exception {
        createRide("ACCEPTED", "driver1");

        mockMvc.perform(get("/api/rides/driver")
                        .param("driverId", "driver1")
                        .header("X-User-Id", "driver2")
                        .header("X-User-Role", "DRIVER"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/rides/scheduled/driver")
                        .param("driverId", "driver1")
                        .header("X-User-Id", "driver2")
                        .header("X-User-Role", "DRIVER"))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(94)
    void testEmptySummary_ReturnsZeros() throws Exception {
        mockMvc.perform(get("/api/rides/user/summary").header("X-User-Id", "brand_new_rider"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRides").value(0))
                .andExpect(jsonPath("$.scheduledRides").value(0))
                .andExpect(jsonPath("$.activeRides").value(0))
                .andExpect(jsonPath("$.completedRides").value(0));
    }

    @Test
    @Order(95)
    void testRideDetails_EnforcesOwnership() throws Exception {
        Ride ride = createRide("ACCEPTED", "driver1"); // userId = rider1

        mockMvc.perform(get("/api/rides/details/{rideId}", ride.getRideId())
                        .header("X-User-Id", "other_rider")
                        .header("X-User-Role", "RIDER"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/rides/details/{rideId}", ride.getRideId())
                        .header("X-User-Id", "rider1")
                        .header("X-User-Role", "RIDER"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rideId").value(ride.getRideId()));
    }
}
