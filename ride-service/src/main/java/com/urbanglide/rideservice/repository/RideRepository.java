package com.urbanglide.rideservice.repository;

import com.urbanglide.rideservice.model.Ride;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface RideRepository extends JpaRepository<Ride, Long> {
    Optional<Ride> findByRideId(String rideId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Ride r WHERE r.rideId = :rideId")
    Optional<Ride> findByRideIdForUpdate(@Param("rideId") String rideId);

    List<Ride> findByUserId(String userId);

    List<Ride> findByUserIdOrderByIdDesc(String userId);

    List<Ride> findByUserIdAndStatusInOrderByIdDesc(String userId, List<String> statuses);

    List<Ride> findByDriverId(String driverId);

    List<Ride> findByDriverIdOrderByIdDesc(String driverId);

    List<Ride> findByStatus(String status);

    List<Ride> findByStatusAndVehicleTypeIgnoreCase(String status, String vehicleType);

    List<Ride> findByBookingTypeAndStatusOrderByScheduledPickupTimeAsc(String bookingType, String status);

    List<Ride> findByBookingTypeAndStatusAndVehicleTypeIgnoreCaseOrderByScheduledPickupTimeAsc(
            String bookingType, String status, String vehicleType);

    List<Ride> findByUserIdAndBookingTypeOrderByScheduledPickupTimeAsc(String userId, String bookingType);

    List<Ride> findByDriverIdAndBookingTypeOrderByScheduledPickupTimeAsc(String driverId, String bookingType);

    @Query("SELECT r FROM Ride r WHERE r.userId = :userId AND r.bookingType = 'SCHEDULED' " +
           "AND r.status IN ('SCHEDULED', 'ACCEPTED') " +
           "AND LOWER(r.source) = LOWER(:source) AND LOWER(r.destination) = LOWER(:destination) " +
           "AND r.scheduledPickupTime BETWEEN :windowStart AND :windowEnd")
    List<Ride> findDuplicateScheduledRides(
            @Param("userId") String userId,
            @Param("source") String source,
            @Param("destination") String destination,
            @Param("windowStart") LocalDateTime windowStart,
            @Param("windowEnd") LocalDateTime windowEnd);
}
