import React, { useState, useEffect, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import {
    MapPin, Navigation, ShieldAlert, Crosshair, Calendar, Clock,
    Compass, ArrowRightLeft, CheckCircle2, AlertCircle, UserCheck, RefreshCw
} from 'lucide-react';
import { apiService } from '../services/api';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';

const VEHICLES = [
    { id: 'BIKE', name: 'Urban Bike', multiplier: 0.5, icon: '🚲', time: '2 min' },
    { id: 'AUTO', name: 'Grid Auto', multiplier: 0.7, icon: '🛺', time: '4 min' },
    { id: 'CAR', name: 'Comfort Sedan', multiplier: 1.0, icon: '🚗', time: '3 min' },
    { id: 'PREMIUM_CAR', name: 'Pulse Premium', multiplier: 2.0, icon: '🚙', time: '6 min' },
    { id: 'E_RIKSHAW', name: 'Eco Rikshaw', multiplier: 0.4, icon: '🔋', time: '5 min' },
];

type LocationOption = { name: string; lat: number; lon: number };

const getTodayDateStr = () => {
    const now = new Date();
    const yyyy = now.getFullYear();
    const mm = String(now.getMonth() + 1).padStart(2, '0');
    const dd = String(now.getDate()).padStart(2, '0');
    return `${yyyy}-${mm}-${dd}`;
};

const getDefaultFutureTimeStr = () => {
    const future = new Date(Date.now() + 60 * 60 * 1000);
    const hh = String(future.getHours()).padStart(2, '0');
    const min = String(future.getMinutes()).padStart(2, '0');
    return `${hh}:${min}`;
};

const getCurrentUserId = () => {
    try {
        const token = localStorage.getItem('token');
        if (token) {
            const payload = JSON.parse(atob(token.split('.')[1]));
            if (payload.sub) return payload.sub;
        }
    } catch (e) { }
    return 'PASSENGER-1';
};

export default function PassengerDashboard() {
    const navigate = useNavigate();
    const [step, setStep] = useState(1); // 1: Form, 2: Summary Confirmation, 4: Searching, 5: Success
    const [rideCategory, setRideCategory] = useState<'LOCAL' | 'OUTSTATION'>('LOCAL');
    const [bookingTiming, setBookingTiming] = useState<'INSTANT' | 'SCHEDULED'>('INSTANT');
    const [tripType, setTripType] = useState<'ONE_WAY' | 'ROUND_TRIP'>('ONE_WAY');

    const [pickupDate, setPickupDate] = useState<string>(getTodayDateStr());
    const [pickupTime, setPickupTime] = useState<string>(getDefaultFutureTimeStr());
    const [returnDate, setReturnDate] = useState<string>('');

    const [source, setSource] = useState('');
    const [destination, setDestination] = useState('');
    const [sourceSuggestions, setSourceSuggestions] = useState<LocationOption[]>([]);
    const [destSuggestions, setDestSuggestions] = useState<LocationOption[]>([]);
    const [sourceCoords, setSourceCoords] = useState<{ lat: number; lon: number } | null>(null);
    const [destCoords, setDestCoords] = useState<{ lat: number; lon: number } | null>(null);
    const [isSourceFocused, setIsSourceFocused] = useState(false);
    const [isDestFocused, setIsDestFocused] = useState(false);
    const [vehicle, setVehicle] = useState(VEHICLES[2]);
    const [isSearching, setIsSearching] = useState(false);
    const [isSubmitting, setIsSubmitting] = useState(false);

    const [outstationEstimate, setOutstationEstimate] = useState<any>(null);
    const [formError, setFormError] = useState<string | null>(null);
    const [bookingSuccessMsg, setBookingSuccessMsg] = useState<string | null>(null);

    const [scheduledRides, setScheduledRides] = useState<any[]>([]);
    const [completedRides, setCompletedRides] = useState<any[]>([]);
    const [activeRidesList, setActiveRidesList] = useState<any[]>([]);
    const [rideSummary, setRideSummary] = useState({ totalRides: 0, scheduledRides: 0, activeRides: 0, completedRides: 0 });
    const [loadingDashboard, setLoadingDashboard] = useState(false);

    const calculateDistance = () => {
        if (!sourceCoords || !destCoords) return 0;
        const R = 6371;
        const dLat = (destCoords.lat - sourceCoords.lat) * Math.PI / 180;
        const dLon = (destCoords.lon - sourceCoords.lon) * Math.PI / 180;
        const a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(sourceCoords.lat * Math.PI / 180) * Math.cos(destCoords.lat * Math.PI / 180) *
            Math.sin(dLon / 2) * Math.sin(dLon / 2);
        const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return Math.max(1, R * c);
    };

    const fetchDashboardData = async () => {
        setLoadingDashboard(true);
        try {
            const uid = getCurrentUserId();
            const [sumRes, allRes, schRes, compRes] = await Promise.all([
                apiService.getUserSummary(uid),
                apiService.getUserRides(uid),
                apiService.getUserScheduledDashboardRides(uid),
                apiService.getUserCompletedRides(uid)
            ]);
            if (sumRes.data) {
                setRideSummary({
                    totalRides: sumRes.data.totalRides || 0,
                    scheduledRides: sumRes.data.scheduledRides || 0,
                    activeRides: sumRes.data.activeRides || 0,
                    completedRides: sumRes.data.completedRides || 0
                });
            }
            const allUserRides = allRes.data || [];
            const liveActive = allUserRides.filter((r: any) => {
                const st = String(r.status || '').toUpperCase();
                if (st === 'COMPLETED' || st === 'COMPLETED_PAID' || st === 'CANCELLED' || st === 'REJECTED') {
                    return false;
                }
                if (r.bookingType === 'SCHEDULED' && (st === 'SCHEDULED' || st === 'ACCEPTED')) {
                    return false; // Kept in Scheduled Rides section until lifecycle begins
                }
                return ['REQUESTED', 'ACCEPTED', 'DRIVER_APPROACHING', 'DRIVER_ARRIVED', 'IN_PROGRESS'].includes(st);
            });
            setActiveRidesList(liveActive);
            setScheduledRides(schRes.data || []);
            setCompletedRides(compRes.data || []);
        } catch (e) {
            console.error('Failed to sync passenger dashboard', e);
        } finally {
            setLoadingDashboard(false);
        }
    };

    useEffect(() => {
        fetchDashboardData();
        const poll = setInterval(fetchDashboardData, 3000);
        return () => clearInterval(poll);
    }, []);

    // Fetch backend outstation fare estimate whenever outstation options change
    useEffect(() => {
        if (rideCategory !== 'OUTSTATION') {
            setOutstationEstimate(null);
            return;
        }
        const fetchEstimate = async () => {
            try {
                const res = await apiService.getOutstationEstimate({
                    sourceLatitude: sourceCoords?.lat,
                    sourceLongitude: sourceCoords?.lon,
                    destinationLatitude: destCoords?.lat,
                    destinationLongitude: destCoords?.lon,
                    vehicleType: vehicle.id,
                    tripType
                });
                setOutstationEstimate(res.data);
            } catch (e) {
                console.error('Failed to estimate outstation fare', e);
            }
        };
        fetchEstimate();
    }, [rideCategory, tripType, vehicle.id, sourceCoords, destCoords]);

    useEffect(() => {
        if (!source || source.length < 3 || !isSourceFocused) { setSourceSuggestions([]); return; }
        const delay = setTimeout(async () => {
            try {
                const queryParam = rideCategory === 'OUTSTATION'
                    ? `https://nominatim.openstreetmap.org/search?format=json&q=${encodeURIComponent(source)}&limit=5&countrycodes=in`
                    : `https://nominatim.openstreetmap.org/search?format=json&q=${encodeURIComponent(source)}&limit=5&countrycodes=in&viewbox=80.00,17.00,81.30,16.00&bounded=1`;
                const res = await fetch(queryParam);
                const data = await res.json();
                setSourceSuggestions(data.map((d: any) => ({ name: d.display_name, lat: parseFloat(d.lat), lon: parseFloat(d.lon) })));
            } catch (e) { }
        }, 800);
        return () => clearTimeout(delay);
    }, [source, isSourceFocused, rideCategory]);

    useEffect(() => {
        if (!destination || destination.length < 3 || !isDestFocused) { setDestSuggestions([]); return; }
        const delay = setTimeout(async () => {
            try {
                const queryParam = rideCategory === 'OUTSTATION'
                    ? `https://nominatim.openstreetmap.org/search?format=json&q=${encodeURIComponent(destination)}&limit=5&countrycodes=in`
                    : `https://nominatim.openstreetmap.org/search?format=json&q=${encodeURIComponent(destination)}&limit=5&countrycodes=in&viewbox=80.00,17.00,81.30,16.00&bounded=1`;
                const res = await fetch(queryParam);
                const data = await res.json();
                setDestSuggestions(data.map((d: any) => ({ name: d.display_name, lat: parseFloat(d.lat), lon: parseFloat(d.lon) })));
            } catch (e) { }
        }, 800);
        return () => clearTimeout(delay);
    }, [destination, isDestFocused, rideCategory]);

    const mapRef = useRef<HTMLDivElement>(null);
    const leafletMapRef = useRef<L.Map | null>(null);
    const markersRef = useRef<L.CircleMarker[]>([]);
    const [nearbyDrivers, setNearbyDrivers] = useState<any[]>([]);

    useEffect(() => {
        if (navigator.geolocation) {
            navigator.geolocation.getCurrentPosition((pos) => {
                const lat = pos.coords.latitude;
                const lon = pos.coords.longitude;
                setSourceCoords({ lat, lon });
                setSource('Current Live Location');
                if (leafletMapRef.current) {
                    leafletMapRef.current.setView([lat, lon], 14);
                    L.circleMarker([lat, lon], { radius: 7, color: '#00f0ff', fillColor: '#00f0ff', fillOpacity: 1, className: 'animate-ping' }).addTo(leafletMapRef.current);
                    L.circleMarker([lat, lon], { radius: 7, color: '#00f0ff', fillColor: '#00f0ff', fillOpacity: 1 }).addTo(leafletMapRef.current);
                }
            }, (err) => {
                console.log('Geolocation error', err);
            });
        }
    }, []);

    useEffect(() => {
        if (!sourceCoords) return;
        const fetchDrivers = async () => {
            try {
                const res = await apiService.getNearbyDrivers(sourceCoords.lat, sourceCoords.lon, vehicle.id);
                setNearbyDrivers(res.data || []);
            } catch (e) {
                console.error('Failed to fetch nearby drivers', e);
            }
        };
        fetchDrivers();
    }, [sourceCoords, vehicle.id]);

    useEffect(() => {
        if (!mapRef.current) return;
        if (!leafletMapRef.current) {
            const map = L.map(mapRef.current, { center: [16.5062, 80.6480], zoom: 13, zoomControl: false });
            L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', { attribution: '&copy; OpenStreetMap', className: 'map-tiles' }).addTo(map);
            leafletMapRef.current = map;
        }

        markersRef.current.forEach(m => m.remove());
        markersRef.current = [];

        nearbyDrivers.forEach(driver => {
            const marker = L.circleMarker([driver.latitude || 16.5, driver.longitude || 80.6], { radius: 5, color: '#ff003c', fillColor: '#ff003c', fillOpacity: 1 })
                .bindTooltip(`Driver: ${driver.name}`)
                .addTo(leafletMapRef.current!);
            markersRef.current.push(marker);
        });
    }, [nearbyDrivers]);

    const validateBookingForm = (): string | null => {
        if (!source.trim() || !destination.trim()) {
            return 'Pickup location and destination are required.';
        }
        if (source.trim().toLowerCase() === destination.trim().toLowerCase()) {
            return 'Pickup location and destination cannot be identical.';
        }
        const requiresSchedule = bookingTiming === 'SCHEDULED' || rideCategory === 'OUTSTATION';
        if (requiresSchedule && bookingTiming === 'SCHEDULED') {
            if (!pickupDate || !pickupTime) {
                return 'Please select both a pickup date and pickup time.';
            }
            const selected = new Date(`${pickupDate}T${pickupTime}:00`);
            if (isNaN(selected.getTime())) {
                return 'Invalid pickup date or time.';
            }
            if (selected.getTime() <= Date.now()) {
                return 'Scheduled pickup date and time must be in the future.';
            }
        }
        if (rideCategory === 'OUTSTATION' && tripType === 'ROUND_TRIP') {
            if (!returnDate) {
                return 'Return date is required for round-trip outstation bookings.';
            }
            const depDateStr = bookingTiming === 'SCHEDULED' ? pickupDate : getTodayDateStr();
            if (returnDate <= depDateStr) {
                return 'Return date must be strictly after the departure date.';
            }
        }
        return null;
    };

    const handleProceedToSummary = () => {
        setFormError(null);
        setBookingSuccessMsg(null);
        const err = validateBookingForm();
        if (err) {
            setFormError(err);
            return;
        }
        if (rideCategory === 'LOCAL' && bookingTiming === 'INSTANT') {
            handleConfirmBooking();
        } else {
            setStep(2);
        }
    };

    const handleConfirmBooking = async () => {
        setFormError(null);
        setBookingSuccessMsg(null);
        const uid = getCurrentUserId();

        // Standard Instant Local Ride (backward-compatible endpoint)
        if (rideCategory === 'LOCAL' && bookingTiming === 'INSTANT') {
            setIsSearching(true);
            setStep(4);
            try {
                const payload = {
                    userId: uid,
                    source: source.trim(),
                    destination: destination.trim(),
                    sourceLatitude: sourceCoords?.lat,
                    sourceLongitude: sourceCoords?.lon,
                    destinationLatitude: destCoords?.lat,
                    destinationLongitude: destCoords?.lon,
                    vehicleType: vehicle.id
                };
                const res: any = await apiService.bookRide(payload);
                setIsSearching(false);
                setStep(5);
                setTimeout(() => {
                    const acquiredRideId = res.data.ride?.rideId || res.data.rideId;
                    navigate(`/passenger/ride/${acquiredRideId}`);
                }, 2000);
            } catch (e: any) {
                setIsSearching(false);
                setStep(1);
                setFormError(e.response?.data?.error || 'Failed to book ride.');
            }
            return;
        }

        // Scheduled or Outstation Booking
        setIsSubmitting(true);
        try {
            const isoPickup = `${pickupDate}T${pickupTime}:00`;
            if (rideCategory === 'OUTSTATION') {
                const payload: any = {
                    userId: uid,
                    source: source.trim(),
                    destination: destination.trim(),
                    sourceLatitude: sourceCoords?.lat,
                    sourceLongitude: sourceCoords?.lon,
                    destinationLatitude: destCoords?.lat,
                    destinationLongitude: destCoords?.lon,
                    vehicleType: vehicle.id,
                    bookingType: bookingTiming,
                    tripType,
                    scheduledPickupTime: bookingTiming === 'SCHEDULED' ? isoPickup : new Date(Date.now() + 60000).toISOString().slice(0, 19),
                    returnDate: tripType === 'ROUND_TRIP' ? returnDate : null
                };
                const res: any = await apiService.bookOutstationRide(payload);
                const createdRide = res.data.ride;
                await fetchDashboardData();

                if (bookingTiming === 'INSTANT') {
                    setStep(5);
                    setTimeout(() => navigate(`/passenger/ride/${createdRide.rideId}`), 1500);
                } else {
                    setBookingSuccessMsg(`Outstation ride ${createdRide.rideId} scheduled! Est. Fare: ₹${createdRide.amount}`);
                    setStep(1);
                }
            } else {
                // Local Scheduled Ride
                const payload = {
                    userId: uid,
                    source: source.trim(),
                    destination: destination.trim(),
                    sourceLatitude: sourceCoords?.lat,
                    sourceLongitude: sourceCoords?.lon,
                    destinationLatitude: destCoords?.lat,
                    destinationLongitude: destCoords?.lon,
                    vehicleType: vehicle.id,
                    rideType: 'LOCAL',
                    scheduledPickupTime: isoPickup
                };
                const res: any = await apiService.bookScheduledRide(payload);
                const createdRide = res.data.ride;
                await fetchDashboardData();
                setBookingSuccessMsg(`Ride ${createdRide.rideId} scheduled for ${pickupDate} at ${pickupTime}! Est. Fare: ₹${createdRide.amount}`);
                setStep(1);
            }
        } catch (e: any) {
            setFormError(e.response?.data?.error || 'Booking failed. Please check your details.');
            setStep(1);
        } finally {
            setIsSubmitting(false);
        }
    };

    const getEstimatedFareDisplay = () => {
        if (rideCategory === 'OUTSTATION' && outstationEstimate) {
            return `₹${outstationEstimate.estimatedFare}`;
        }
        const dist = sourceCoords && destCoords ? calculateDistance() : 5;
        return `₹${Math.round((50 + dist * 15) * vehicle.multiplier)}`;
    };

    const getScheduledStatusLabel = (status: string) => {
        const s = String(status || '').toUpperCase();
        if (s === 'SCHEDULED') return 'Scheduled';
        if (s === 'ACCEPTED') return 'Driver Assigned';
        if (s === 'DRIVER_APPROACHING') return 'Driver Approaching';
        if (s === 'DRIVER_ARRIVED') return 'Driver Arrived';
        if (s === 'IN_PROGRESS') return 'In Progress';
        if (s === 'COMPLETED' || s === 'COMPLETED_PAID') return 'Completed';
        if (s === 'CANCELLED' || s === 'REJECTED') return 'Cancelled';
        return s;
    };

    return (
        <div className="space-y-8">
            {/* Passenger Ride Summary Cards */}
            <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
                <div className="glass-panel p-5 border border-white/10">
                    <span className="text-xs font-mono text-gray-400 uppercase">Total Rides</span>
                    <div className="text-3xl font-bold text-white mt-1">{rideSummary.totalRides}</div>
                </div>
                <div className="glass-panel p-5 border border-primary/20">
                    <span className="text-xs font-mono text-primary uppercase">Scheduled Rides</span>
                    <div className="text-3xl font-bold text-primary mt-1">{rideSummary.scheduledRides}</div>
                </div>
                <div className="glass-panel p-5 border border-yellow-500/20">
                    <span className="text-xs font-mono text-yellow-400 uppercase">Active Rides</span>
                    <div className="text-3xl font-bold text-yellow-400 mt-1">{rideSummary.activeRides}</div>
                </div>
                <div className="glass-panel p-5 border border-green-500/20">
                    <span className="text-xs font-mono text-green-400 uppercase">Completed Rides</span>
                    <div className="text-3xl font-bold text-green-400 mt-1">{rideSummary.completedRides}</div>
                </div>
            </div>

            {/* Live Active Ride Synchronization Panel */}
            {activeRidesList.length > 0 && (
                <div className="space-y-4">
                    {activeRidesList.map((r: any) => (
                        <div key={r.rideId} className="glass-panel p-6 border-2 border-primary/50 bg-primary/5 shadow-[0_0_25px_rgba(0,240,255,0.12)]">
                            <div className="flex flex-col md:flex-row justify-between md:items-center gap-3 border-b border-white/10 pb-3 mb-4">
                                <div>
                                    {r.status === 'ACCEPTED' ? (
                                        <div className="text-green-400 font-bold text-base flex items-center gap-2">
                                            <CheckCircle2 size={18} /> Your ride has been accepted! Your driver is assigned.
                                        </div>
                                    ) : (
                                        <div className="text-primary font-bold text-base flex items-center gap-2">
                                            <Navigation size={18} className="animate-pulse" /> Active Ride in Progress
                                        </div>
                                    )}
                                    <div className="text-xs font-mono text-gray-400 mt-1">Ride ID: {r.rideId} • Status: <span className="text-white font-bold">{r.status}</span></div>
                                </div>
                                <button
                                    onClick={() => navigate(`/passenger/ride/${r.rideId}`)}
                                    className="px-4 py-2 rounded-lg bg-primary text-black font-bold text-xs uppercase tracking-wider hover:bg-white transition-all self-start md:self-auto">
                                    Open Live Tracker
                                </button>
                            </div>

                            <div className="grid grid-cols-1 md:grid-cols-3 gap-4 text-sm">
                                <div className="bg-black/30 p-3 rounded-xl space-y-1">
                                    <div className="text-xs font-mono text-gray-400 uppercase">Route</div>
                                    <div className="text-gray-200"><span className="text-gray-400 text-xs">Pickup:</span> {r.source}</div>
                                    <div className="text-gray-200"><span className="text-gray-400 text-xs">Destination:</span> {r.destination}</div>
                                    {r.scheduledPickupTime && (
                                        <div className="text-xs text-primary pt-1">Scheduled: {r.scheduledPickupTime.replace('T', ' ').slice(0, 16)}</div>
                                    )}
                                </div>

                                <div className="bg-black/30 p-3 rounded-xl space-y-1">
                                    <div className="text-xs font-mono text-gray-400 uppercase">Assigned Driver</div>
                                    {r.driverId ? (
                                        <>
                                            <div className="text-white font-bold">{r.driverName || r.driverId} <span className="text-xs font-mono text-gray-400">({r.driverId})</span></div>
                                            <div className="text-xs text-gray-300">
                                                Vehicle: {r.driverVehicleType || r.vehicleType || 'CAR'}
                                                {r.driverVehicleNumber ? ` • ${r.driverVehicleNumber}` : ''}
                                            </div>
                                        </>
                                    ) : (
                                        <div className="text-yellow-300 text-xs">Searching for nearby drivers...</div>
                                    )}
                                </div>

                                <div className="bg-black/30 p-3 rounded-xl flex flex-col justify-between">
                                    <div className="text-xs font-mono text-gray-400 uppercase">Fare & Status</div>
                                    <div className="text-2xl font-bold text-green-400">₹{r.amount?.toFixed ? r.amount.toFixed(2) : r.amount}</div>
                                    <div className="text-xs text-gray-400">{r.rideType || 'LOCAL'} • {r.bookingType || 'INSTANT'}</div>
                                </div>
                            </div>
                        </div>
                    ))}
                </div>
            )}

            <div className="grid grid-cols-1 lg:grid-cols-3 gap-8">

                {/* Left Panel - Booking Flow */}
                <div className="lg:col-span-1 glass-panel p-6 flex flex-col min-h-[700px] relative overflow-hidden">

                    {step === 1 && (
                        <div className="space-y-4 flex-1 flex flex-col min-h-0">
                            <div className="border-b border-white/10 pb-3 shrink-0">
                                <h2 className="text-2xl font-bold font-sans text-white">Where to?</h2>
                                {/* Local vs Outstation Tabs */}
                                <div className="grid grid-cols-2 gap-2 mt-3">
                                    <button
                                        type="button"
                                        onClick={() => { setRideCategory('LOCAL'); setFormError(null); }}
                                        className={`py-2 px-3 rounded-lg text-xs font-bold uppercase tracking-wider flex items-center justify-center gap-1.5 transition-all border ${rideCategory === 'LOCAL' ? 'bg-primary/20 border-primary text-primary shadow-[0_0_12px_rgba(0,240,255,0.2)]' : 'bg-surface border-white/10 text-gray-400 hover:text-white'}`}>
                                        <Navigation size={14} /> Local Ride
                                    </button>
                                    <button
                                        type="button"
                                        onClick={() => { setRideCategory('OUTSTATION'); setBookingTiming('SCHEDULED'); setFormError(null); }}
                                        className={`py-2 px-3 rounded-lg text-xs font-bold uppercase tracking-wider flex items-center justify-center gap-1.5 transition-all border ${rideCategory === 'OUTSTATION' ? 'bg-secondary/20 border-secondary text-secondary shadow-[0_0_12px_rgba(168,85,247,0.2)]' : 'bg-surface border-white/10 text-gray-400 hover:text-white'}`}>
                                        <Compass size={14} /> Outstation
                                    </button>
                                </div>

                                {/* Book Now vs Schedule Ride Toggle */}
                                <div className="grid grid-cols-2 gap-2 mt-2">
                                    <button
                                        type="button"
                                        onClick={() => { setBookingTiming('INSTANT'); setFormError(null); }}
                                        className={`py-1.5 px-3 rounded-lg text-xs font-semibold flex items-center justify-center gap-1.5 transition-all border ${bookingTiming === 'INSTANT' ? 'bg-white/15 border-white/40 text-white' : 'bg-transparent border-white/5 text-gray-400 hover:text-white'}`}>
                                        ⚡ Book Now
                                    </button>
                                    <button
                                        type="button"
                                        onClick={() => { setBookingTiming('SCHEDULED'); setFormError(null); }}
                                        className={`py-1.5 px-3 rounded-lg text-xs font-semibold flex items-center justify-center gap-1.5 transition-all border ${bookingTiming === 'SCHEDULED' ? 'bg-primary/15 border-primary/50 text-primary' : 'bg-transparent border-white/5 text-gray-400 hover:text-white'}`}>
                                        <Calendar size={13} /> Schedule Ride
                                    </button>
                                </div>
                            </div>

                            {formError && (
                                <div className="p-3 rounded-lg bg-red-500/15 border border-red-500/40 text-red-300 text-xs flex items-start gap-2 shrink-0">
                                    <AlertCircle size={16} className="shrink-0 mt-0.5" />
                                    <span>{formError}</span>
                                </div>
                            )}

                            {bookingSuccessMsg && (
                                <div className="p-3 rounded-lg bg-green-500/15 border border-green-500/40 text-green-300 text-xs flex items-start gap-2 shrink-0">
                                    <CheckCircle2 size={16} className="shrink-0 mt-0.5" />
                                    <span>{bookingSuccessMsg}</span>
                                </div>
                            )}

                            {/* Pickup & Destination Inputs */}
                            <div className="relative shrink-0">
                                <div className="absolute left-4 top-9 bottom-9 w-0.5 bg-gray-600"></div>

                                <div className="relative flex items-center mb-4">
                                    <div className="w-8 h-8 rounded-full bg-surface border border-white/10 flex items-center justify-center z-10 shrink-0 shadow-[0_0_10px_rgba(0,0,0,0.5)]">
                                        <Crosshair size={14} className="text-primary" />
                                    </div>
                                    <div className="w-full relative ml-3">
                                        <input type="text" className="input-field w-full text-sm" placeholder={rideCategory === 'OUTSTATION' ? 'Pickup city / address' : 'Pickup location'} value={source} onChange={(e) => setSource(e.target.value)} onFocus={() => setIsSourceFocused(true)} onBlur={() => setTimeout(() => setIsSourceFocused(false), 200)} />
                                        {sourceSuggestions.length > 0 && isSourceFocused && (
                                            <div className="absolute top-full left-0 right-0 mt-1 bg-surface/95 backdrop-blur-xl border border-white/10 rounded-lg shadow-2xl z-50 overflow-hidden">
                                                {sourceSuggestions.map((s, i) => (
                                                    <div key={i} className="p-2.5 hover:bg-white/10 cursor-pointer text-xs font-sans text-gray-200 border-b border-white/5 last:border-0 truncate" onMouseDown={() => { setSource(s.name); setSourceCoords({ lat: s.lat, lon: s.lon }); setSourceSuggestions([]); setIsSourceFocused(false); }}>{s.name}</div>
                                                ))}
                                            </div>
                                        )}
                                    </div>
                                </div>

                                <div className="relative flex items-center">
                                    <div className="w-8 h-8 rounded-full bg-surface border border-white/10 flex items-center justify-center z-10 shrink-0">
                                        <MapPin size={14} className="text-accent" />
                                    </div>
                                    <div className="w-full relative ml-3">
                                        <input type="text" className="input-field w-full text-sm" placeholder={rideCategory === 'OUTSTATION' ? 'Destination city / location' : 'Destination point'} value={destination} onChange={(e) => setDestination(e.target.value)} onFocus={() => setIsDestFocused(true)} onBlur={() => setTimeout(() => setIsDestFocused(false), 200)} />
                                        {destSuggestions.length > 0 && isDestFocused && (
                                            <div className="absolute top-full left-0 right-0 mt-1 bg-surface/95 backdrop-blur-xl border border-white/10 rounded-lg shadow-2xl z-50 overflow-hidden">
                                                {destSuggestions.map((s, i) => (
                                                    <div key={i} className="p-2.5 hover:bg-white/10 cursor-pointer text-xs font-sans text-gray-200 border-b border-white/5 last:border-0 truncate" onMouseDown={() => { setDestination(s.name); setDestCoords({ lat: s.lat, lon: s.lon }); setDestSuggestions([]); setIsDestFocused(false); }}>{s.name}</div>
                                                ))}
                                            </div>
                                        )}
                                    </div>
                                </div>
                            </div>

                            {/* Outstation Trip Type (One Way / Round Trip) */}
                            {rideCategory === 'OUTSTATION' && (
                                <div className="p-3 rounded-xl bg-surface/60 border border-white/10 space-y-3 shrink-0">
                                    <div className="text-xs font-mono text-gray-400 uppercase flex items-center gap-1.5">
                                        <ArrowRightLeft size={13} className="text-secondary" /> Trip Type
                                    </div>
                                    <div className="grid grid-cols-2 gap-2">
                                        <button
                                            type="button"
                                            onClick={() => { setTripType('ONE_WAY'); setReturnDate(''); }}
                                            className={`py-2 px-3 rounded-lg text-xs font-bold border transition-all ${tripType === 'ONE_WAY' ? 'bg-secondary/20 border-secondary text-white' : 'border-white/10 text-gray-400 hover:text-white'}`}>
                                            One Way
                                        </button>
                                        <button
                                            type="button"
                                            onClick={() => setTripType('ROUND_TRIP')}
                                            className={`py-2 px-3 rounded-lg text-xs font-bold border transition-all ${tripType === 'ROUND_TRIP' ? 'bg-secondary/20 border-secondary text-white' : 'border-white/10 text-gray-400 hover:text-white'}`}>
                                            Round Trip
                                        </button>
                                    </div>
                                </div>
                            )}

                            {/* Date & Time Pickers (shown for Schedule Ride or Outstation) */}
                            {(bookingTiming === 'SCHEDULED' || rideCategory === 'OUTSTATION') && (
                                <div className="p-3 rounded-xl bg-surface/60 border border-white/10 space-y-2.5 shrink-0">
                                    <div className="grid grid-cols-2 gap-2">
                                        <div>
                                            <label className="text-[11px] font-mono text-gray-400 block mb-1">
                                                {rideCategory === 'OUTSTATION' ? 'TRAVEL DATE' : 'PICKUP DATE'}
                                            </label>
                                            <input
                                                type="date"
                                                min={getTodayDateStr()}
                                                value={pickupDate}
                                                onChange={(e) => setPickupDate(e.target.value)}
                                                className="input-field w-full text-xs py-2"
                                            />
                                        </div>
                                        <div>
                                            <label className="text-[11px] font-mono text-gray-400 block mb-1">PICKUP TIME</label>
                                            <input
                                                type="time"
                                                value={pickupTime}
                                                onChange={(e) => setPickupTime(e.target.value)}
                                                className="input-field w-full text-xs py-2"
                                            />
                                        </div>
                                    </div>

                                    {rideCategory === 'OUTSTATION' && tripType === 'ROUND_TRIP' && (
                                        <div>
                                            <label className="text-[11px] font-mono text-secondary block mb-1">RETURN DATE</label>
                                            <input
                                                type="date"
                                                min={pickupDate || getTodayDateStr()}
                                                value={returnDate}
                                                onChange={(e) => setReturnDate(e.target.value)}
                                                className="input-field w-full text-xs py-2 border-secondary/40"
                                            />
                                        </div>
                                    )}
                                </div>
                            )}

                            {/* Vehicle Selection */}
                            {((sourceCoords && destCoords) || bookingTiming === 'SCHEDULED' || rideCategory === 'OUTSTATION') && (
                                <div className="flex-1 overflow-y-auto pr-1 custom-scrollbar min-h-[140px]">
                                    <h3 className="text-xs font-mono text-gray-400 mb-2 tracking-wider">AVAILABLE MOBILITY NODES</h3>
                                    <div className="space-y-2">
                                        {VEHICLES.map(v => {
                                            const localDist = sourceCoords && destCoords ? calculateDistance() : 5;
                                            const estPrice = rideCategory === 'OUTSTATION' && outstationEstimate
                                                ? Math.round((outstationEstimate.baseFare + Math.max(50, outstationEstimate.estimatedDistanceKm) * outstationEstimate.ratePerKm) * v.multiplier * (tripType === 'ROUND_TRIP' ? outstationEstimate.roundTripMultiplier : 1))
                                                : Math.round((50 + localDist * 15) * v.multiplier);
                                            return (
                                                <div
                                                    key={v.id}
                                                    onClick={() => setVehicle(v)}
                                                    className={`p-3 rounded-xl border flex items-center gap-3 cursor-pointer transition-all ${vehicle.id === v.id ? 'border-primary bg-primary/10 shadow-[0_0_15px_rgba(0,240,255,0.15)]' : 'border-white/5 bg-surface hover:border-gray-500'}`}
                                                >
                                                    <span className="text-2xl">{v.icon}</span>
                                                    <div className="flex-1">
                                                        <div className="font-bold text-white text-sm flex justify-between">
                                                            <span>{v.name}</span>
                                                            <span className="text-primary text-xs">EST: ₹{estPrice}</span>
                                                        </div>
                                                        <div className="text-[11px] text-gray-400">
                                                            {rideCategory === 'OUTSTATION'
                                                                ? `${outstationEstimate?.estimatedDistanceKm || 120} km (${tripType === 'ROUND_TRIP' ? 'Round Trip' : 'One Way'})`
                                                                : `${v.time} away • ${localDist.toFixed(1)} km route`}
                                                        </div>
                                                    </div>
                                                </div>
                                            );
                                        })}
                                    </div>
                                </div>
                            )}

                            <div className="pt-3 border-t border-white/10 shrink-0 mt-auto">
                                <button
                                    disabled={!source || !destination}
                                    onClick={handleProceedToSummary}
                                    className="btn-primary w-full text-base shadow-[0_0_20px_rgba(0,240,255,0.3)] disabled:opacity-40">
                                    {bookingTiming === 'SCHEDULED' || rideCategory === 'OUTSTATION'
                                        ? 'Review Booking Summary'
                                        : 'Initialize Route'}
                                </button>
                            </div>
                        </div>
                    )}

                    {/* Step 2: Booking Summary Confirmation for Scheduled & Outstation */}
                    {step === 2 && (
                        <div className="flex-1 flex flex-col justify-between space-y-4">
                            <div className="space-y-4">
                                <h2 className="text-xl font-bold text-white border-b border-white/10 pb-3">Booking Summary</h2>
                                <div className="p-4 rounded-xl bg-surface/80 border border-white/10 space-y-3 text-sm">
                                    <div className="flex justify-between">
                                        <span className="text-gray-400">Category</span>
                                        <span className="font-bold text-primary">{rideCategory} ({bookingTiming})</span>
                                    </div>
                                    {rideCategory === 'OUTSTATION' && (
                                        <div className="flex justify-between">
                                            <span className="text-gray-400">Trip Type</span>
                                            <span className="font-bold text-secondary">{tripType === 'ROUND_TRIP' ? 'Round Trip' : 'One Way'}</span>
                                        </div>
                                    )}
                                    <div>
                                        <span className="text-gray-400 text-xs block">Pickup</span>
                                        <span className="font-semibold text-white">{source}</span>
                                    </div>
                                    <div>
                                        <span className="text-gray-400 text-xs block">Destination</span>
                                        <span className="font-semibold text-white">{destination}</span>
                                    </div>
                                    <div className="flex justify-between">
                                        <span className="text-gray-400">Travel Date & Time</span>
                                        <span className="font-mono text-white">{pickupDate} {pickupTime}</span>
                                    </div>
                                    {rideCategory === 'OUTSTATION' && tripType === 'ROUND_TRIP' && (
                                        <div className="flex justify-between">
                                            <span className="text-gray-400">Return Date</span>
                                            <span className="font-mono text-secondary">{returnDate}</span>
                                        </div>
                                    )}
                                    <div className="flex justify-between">
                                        <span className="text-gray-400">Vehicle</span>
                                        <span className="font-bold text-white">{vehicle.icon} {vehicle.name}</span>
                                    </div>
                                    {rideCategory === 'OUTSTATION' && outstationEstimate && (
                                        <div className="flex justify-between">
                                            <span className="text-gray-400">Est. Distance</span>
                                            <span className="text-gray-200">{outstationEstimate.estimatedDistanceKm} km</span>
                                        </div>
                                    )}
                                    <div className="pt-3 border-t border-white/10 flex justify-between items-center">
                                        <span className="text-gray-300 font-bold">Estimated Fare</span>
                                        <span className="text-2xl font-bold text-green-400">{getEstimatedFareDisplay()}</span>
                                    </div>
                                </div>
                            </div>

                            <div className="flex gap-3 pt-4 border-t border-white/10">
                                <button
                                    type="button"
                                    onClick={() => setStep(1)}
                                    disabled={isSubmitting}
                                    className="flex-1 py-3 rounded-lg border border-white/20 text-white hover:bg-white/5 transition-all">
                                    Back
                                </button>
                                <button
                                    type="button"
                                    onClick={handleConfirmBooking}
                                    disabled={isSubmitting}
                                    className="flex-1 py-3 rounded-lg bg-primary text-black font-bold shadow-[0_0_20px_rgba(0,240,255,0.3)] hover:bg-white transition-all">
                                    {isSubmitting ? 'Confirming...' : 'Confirm Booking'}
                                </button>
                            </div>
                        </div>
                    )}

                    {isSearching && (
                        <div className="flex-1 flex flex-col items-center justify-center text-center space-y-6">
                            <div className="relative w-32 h-32 flex items-center justify-center">
                                <div className="absolute inset-0 rounded-full border-4 border-primary border-t-transparent animate-spin"></div>
                                <div className="absolute inset-2 rounded-full border-4 border-secondary opacity-50 border-b-transparent animate-spin" style={{ animationDirection: 'reverse', animationDuration: '2s' }}></div>
                                <Navigation size={32} className="text-primary animate-pulse" />
                            </div>
                            <div>
                                <h2 className="text-xl font-bold text-white mb-2">Orchestrating Grid...</h2>
                                <p className="text-gray-400 text-sm">Locating nearest {vehicle.name} driver</p>
                            </div>
                        </div>
                    )}

                    {step === 5 && (
                        <div className="flex-1 flex flex-col items-center justify-center text-center space-y-6">
                            <div className="w-24 h-24 rounded-full bg-green-500/20 flex items-center justify-center shadow-[0_0_30px_rgba(34,197,94,0.3)]">
                                <ShieldAlert size={40} className="text-green-400" />
                            </div>
                            <div>
                                <h2 className="text-xl font-bold text-white mb-2">Node Secured</h2>
                                <p className="text-gray-400 text-sm">Transferring telemetry data...</p>
                            </div>
                        </div>
                    )}

                </div>

                {/* Right Panel - Map & Urban Pulse Visualization */}
                <div className="lg:col-span-2 space-y-6">
                    <div className="glass-panel h-[500px] relative flex shadow-2xl overflow-hidden group border border-white/10">
                        <div ref={mapRef} style={{ height: '100%', width: '100%', zIndex: 0, backgroundColor: '#0c0c0c' }}></div>
                        <div className="absolute top-4 left-4 z-[400] bg-black/80 backdrop-blur border border-white/10 p-3 rounded-lg flex items-center gap-3">
                            <div className="w-2 h-2 rounded-full bg-green-500 animate-pulse"></div>
                            <span className="text-xs font-mono text-gray-300">LIVE SATELLITE LINK</span>
                        </div>
                    </div>

                    <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
                        <div className="glass-panel p-4 flex flex-col justify-center">
                            <span className="text-xs font-mono text-gray-400 mb-1">NEARBY {vehicle.id}</span>
                            <div className="text-2xl font-bold text-primary">{nearbyDrivers.length}</div>
                        </div>
                        <div className="glass-panel p-4 flex flex-col justify-center">
                            <span className="text-xs font-mono text-gray-400 mb-1">YOUR ACTIVE</span>
                            <div className="text-2xl font-bold text-yellow-400">{rideSummary.activeRides}</div>
                        </div>
                        <div className="glass-panel p-4 flex flex-col justify-center">
                            <span className="text-xs font-mono text-gray-400 mb-1">YOUR SCHEDULED</span>
                            <div className="text-2xl font-bold text-secondary">{rideSummary.scheduledRides}</div>
                        </div>
                        <div className="glass-panel p-4 flex flex-col justify-center">
                            <span className="text-xs font-mono text-gray-400 mb-1">YOUR COMPLETED</span>
                            <div className="text-2xl font-bold text-green-400">{rideSummary.completedRides}</div>
                        </div>
                    </div>
                </div>
            </div>

            {/* My Scheduled & Outstation Rides Section */}
            <div className="glass-panel p-6 border border-white/10">
                <div className="flex flex-col sm:flex-row justify-between sm:items-center gap-3 mb-4 border-b border-white/10 pb-3">
                    <div>
                        <h3 className="text-xl font-bold text-white flex items-center gap-2">
                            <Calendar className="text-primary" size={20} /> Scheduled Rides
                        </h3>
                        <p className="text-xs text-gray-400 mt-1">Upcoming local & outstation bookings with live driver assignment updates</p>
                    </div>
                    <button
                        onClick={fetchDashboardData}
                        className="px-3 py-1.5 rounded-lg bg-surface border border-white/10 text-xs text-gray-300 hover:text-white flex items-center gap-1.5 self-start sm:self-auto">
                        <RefreshCw size={13} className={loadingDashboard ? 'animate-spin' : ''} /> Refresh
                    </button>
                </div>

                {scheduledRides.length === 0 ? (
                    <div className="text-center py-8 text-gray-400 text-sm">
                        No scheduled rides yet. Use <span className="text-primary font-semibold">Schedule Ride</span> or <span className="text-secondary font-semibold">Outstation</span> above to book in advance.
                    </div>
                ) : (
                    <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
                        {scheduledRides.map((r: any) => (
                            <div key={r.rideId} className="p-4 rounded-xl bg-surface/80 border border-white/10 flex flex-col justify-between space-y-3">
                                <div className="flex justify-between items-start gap-2">
                                    <div className="flex flex-wrap gap-1.5">
                                        <span className="text-[11px] font-mono px-2 py-0.5 rounded bg-primary/15 text-primary border border-primary/30">
                                            {r.rideType || 'LOCAL'}
                                        </span>
                                        {r.tripType && (
                                            <span className="text-[11px] font-mono px-2 py-0.5 rounded bg-secondary/15 text-secondary border border-secondary/30">
                                                {r.tripType === 'ROUND_TRIP' ? 'ROUND TRIP' : 'ONE WAY'}
                                            </span>
                                        )}
                                    </div>
                                    <span className={`text-[11px] font-bold px-2 py-0.5 rounded ${r.status === 'ACCEPTED' ? 'bg-green-500/20 text-green-400' : r.status === 'COMPLETED' ? 'bg-blue-500/20 text-blue-300' : 'bg-yellow-500/20 text-yellow-300'}`}>
                                        {getScheduledStatusLabel(r.status)}
                                    </span>
                                </div>

                                <div className="space-y-1 text-sm">
                                    <div className="text-gray-200 truncate"><span className="text-gray-400 text-xs">Pickup:</span> {r.source}</div>
                                    <div className="text-gray-200 truncate"><span className="text-gray-400 text-xs">Destination:</span> {r.destination}</div>
                                </div>

                                <div className="text-xs text-gray-400 space-y-1.5 bg-black/30 p-3 rounded-lg">
                                    <div className="flex items-center justify-between">
                                        <span className="flex items-center gap-1.5">
                                            <Clock size={12} className="text-primary" />
                                            {r.scheduledPickupTime ? r.scheduledPickupTime.split('T')[0] : 'N/A'}
                                        </span>
                                        <span className="font-mono text-gray-300">
                                            {r.scheduledPickupTime ? r.scheduledPickupTime.split('T')[1]?.slice(0, 5) : ''}
                                        </span>
                                    </div>
                                    {r.returnDate && (
                                        <div>Return Date: {r.returnDate}</div>
                                    )}
                                    {r.driverId ? (
                                        <div className="pt-1 border-t border-white/10 space-y-0.5">
                                            <div className="flex items-center gap-1 text-green-400 font-semibold">
                                                <UserCheck size={12} /> Driver: {r.driverName || r.driverId} ({r.driverId})
                                            </div>
                                            <div className="text-gray-300">
                                                Vehicle: {r.driverVehicleType || r.vehicleType || 'CAR'}
                                                {r.driverVehicleNumber ? ` • ${r.driverVehicleNumber}` : ''}
                                            </div>
                                        </div>
                                    ) : (
                                        <div className="pt-1 border-t border-white/10 text-yellow-300/90">
                                            Waiting for a driver to accept your scheduled ride.
                                        </div>
                                    )}
                                    <div className="flex items-center justify-between pt-1">
                                        <span>Estimated Fare</span>
                                        <span className="font-bold text-green-400">₹{r.amount?.toFixed ? r.amount.toFixed(2) : r.amount}</span>
                                    </div>
                                </div>

                                <button
                                    onClick={() => navigate(`/passenger/ride/${r.rideId}`)}
                                    className="w-full py-2 rounded-lg bg-white/5 hover:bg-primary/20 border border-white/10 hover:border-primary/40 text-xs font-semibold text-white transition-all">
                                    View Full Details
                                </button>
                            </div>
                        ))}
                    </div>
                )}
            </div>

            {/* Completed Rides Section */}
            <div className="glass-panel p-6 border border-white/10">
                <div className="flex flex-col sm:flex-row justify-between sm:items-center gap-3 mb-4 border-b border-white/10 pb-3">
                    <div>
                        <h3 className="text-xl font-bold text-white flex items-center gap-2">
                            <CheckCircle2 className="text-green-400" size={20} /> Completed Rides ({rideSummary.completedRides})
                        </h3>
                        <p className="text-xs text-gray-400 mt-1">History of your completed trips, fares, and payment status</p>
                    </div>
                </div>

                {completedRides.length === 0 ? (
                    <div className="text-center py-8 text-gray-400 text-sm">
                        You haven't completed any rides yet.
                    </div>
                ) : (
                    <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-4">
                        {completedRides.map((r: any) => (
                            <div key={r.rideId} className="p-4 rounded-xl bg-surface/80 border border-green-500/20 flex flex-col justify-between space-y-3">
                                <div className="flex justify-between items-center">
                                    <span className="text-xs font-mono text-gray-400">{r.rideId}</span>
                                    <span className="text-[11px] font-bold px-2 py-0.5 rounded bg-green-500/20 text-green-400">
                                        {r.paymentStatus || 'PAID'}
                                    </span>
                                </div>
                                <div className="space-y-1 text-sm">
                                    <div className="text-gray-200 truncate"><span className="text-gray-400 text-xs">Pickup:</span> {r.source}</div>
                                    <div className="text-gray-200 truncate"><span className="text-gray-400 text-xs">Destination:</span> {r.destination}</div>
                                </div>
                                <div className="text-xs text-gray-400 space-y-1 bg-black/30 p-3 rounded-lg">
                                    <div className="text-gray-200 font-semibold">
                                        Driver: {r.driverName || r.driverId || 'N/A'}
                                    </div>
                                    <div>
                                        Vehicle: {r.driverVehicleType || r.vehicleType || 'CAR'}
                                        {r.driverVehicleNumber ? ` • ${r.driverVehicleNumber}` : ''}
                                    </div>
                                    <div className="flex justify-between pt-1">
                                        <span>Date: {r.completedAt ? r.completedAt.split('T')[0] : (r.scheduledPickupTime ? r.scheduledPickupTime.split('T')[0] : 'Recent')}</span>
                                        <span className="font-bold text-green-400">₹{r.amount?.toFixed ? r.amount.toFixed(2) : r.amount}</span>
                                    </div>
                                </div>
                                <button
                                    onClick={() => navigate(`/passenger/ride/${r.rideId}`)}
                                    className="w-full py-2 rounded-lg bg-white/5 hover:bg-green-500/20 border border-white/10 text-xs font-semibold text-white transition-all">
                                    View Receipt & Details
                                </button>
                            </div>
                        ))}
                    </div>
                )}
            </div>
        </div>
    );
}
