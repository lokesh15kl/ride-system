import axios from 'axios';

// Replace with API Gateway URL from .env in production
const API_URL = import.meta.env.VITE_API_GATEWAY_URL || 'http://localhost:8080/api';
export const USE_MOCK = import.meta.env.VITE_USE_MOCK_DATA === 'true'; // Disabled by default

const apiClient = axios.create({
    baseURL: API_URL,
    headers: {
        'Content-Type': 'application/json'
    }
});

// Interceptor for JWT auth
apiClient.interceptors.request.use((config) => {
    const token = localStorage.getItem('token');
    if (token && config.headers) {
        config.headers.Authorization = `Bearer ${token}`;
    }
    return config;
});

// ----------- MOCK SERVICES -----------

export const mockRideService = {
    bookRide: async (payload: any) => {
        return new Promise((resolve) => setTimeout(() => resolve({
            data: {
                rideId: "UP-RIDE-" + Math.floor(Math.random() * 10000),
                status: "REQUESTED",
                amount: Math.floor(Math.random() * 150) + 50,
                ...payload
            }
        }), 1200));
    },
    getNearbyDrivers: async (lat: number, lng: number, type: string) => {
        return new Promise((resolve) => setTimeout(() => resolve({
            data: [
                { driverId: 'DRV-001', name: 'Alex M.', latitude: lat + 0.01, longitude: lng + 0.01, vehicleType: type, rating: 4.8 },
                { driverId: 'DRV-003', name: 'Sarah K.', latitude: lat - 0.01, longitude: lng - 0.005, vehicleType: type, rating: 4.9 }
            ]
        }), 800));
    },
    processPayment: async (rideId: string) => {
        return new Promise((resolve) => setTimeout(() => resolve({
            data: { status: "COMPLETED", message: "Mock Payment Successful for " + rideId }
        }), 1500));
    }
};

export const apiService = {
    login: (data: any) => apiClient.post('/auth/login', null, { params: data }),
    register: (data: any) => apiClient.post('/auth/register', null, { params: data }),
    bookRide: (data: any) => USE_MOCK ? mockRideService.bookRide(data) : apiClient.post('/rides/book', null, { params: data }),
    bookScheduledRide: (data: any) => apiClient.post('/rides/scheduled/book', data),
    getAvailableScheduledRides: () => apiClient.get('/rides/scheduled/available'),
    acceptScheduledRide: (rideId: string, driverId: string) => apiClient.post('/rides/scheduled/accept', null, { params: { rideId, driverId } }),
    getUserScheduledRides: (userId: string) => apiClient.get('/rides/scheduled/user', { params: { userId } }),
    getDriverScheduledRides: (driverId: string) => apiClient.get('/rides/scheduled/driver', { params: { driverId } }),
    getOutstationEstimate: (params: any) => apiClient.get('/rides/outstation/estimate', { params }),
    bookOutstationRide: (data: any) => apiClient.post('/rides/outstation/book', data),
    getRideDetails: (rideId: string) => apiClient.get(`/rides/details/${rideId}`),
    getUserRides: (userId?: string) => apiClient.get('/rides/user', { params: userId ? { userId } : undefined }),
    getUserSummary: (userId?: string) => apiClient.get('/rides/user/summary', { params: userId ? { userId } : undefined }),
    getUserScheduledDashboardRides: (userId?: string) => apiClient.get('/rides/user/scheduled', { params: userId ? { userId } : undefined }),
    getUserCompletedRides: (userId?: string) => apiClient.get('/rides/user/completed', { params: userId ? { userId } : undefined }),
    getNearbyDrivers: (lat: number, lng: number, type: string) => USE_MOCK ? mockRideService.getNearbyDrivers(lat, lng, type) : apiClient.get('/rides/nearby-drivers', { params: { latitude: lat, longitude: lng, vehicleType: type } }),
    payForRide: (rideId: string) => USE_MOCK ? mockRideService.processPayment(rideId) : apiClient.post('/rides/pay', null, { params: { rideId: rideId } }),
    getLiveTracker: (rideId: string) => apiClient.get(`/rides/track/${rideId}`), // Public endpoint (Ola/Rapido style)
    getAllRides: () => apiClient.get('/rides/all'),
    getRequestedRides: () => apiClient.get('/rides/requested'),
    getDriverRides: (driverId: string) => apiClient.get('/rides/driver', { params: { driverId } }),
    acceptRide: (rideId: string, driverId: string) => apiClient.post('/rides/accept', null, { params: { rideId, driverId } }),
    approachRide: (rideId: string) => apiClient.post('/rides/approach', null, { params: { rideId } }),
    arriveRide: (rideId: string) => apiClient.post('/rides/arrive', null, { params: { rideId } }),
    startRide: (rideId: string) => apiClient.post('/rides/start', null, { params: { rideId } }),
    completeRide: (rideId: string, driverId: string) => apiClient.post('/rides/complete', null, { params: { rideId, driverId } }),
    updateDriverLocation: (driverId: string, lat: number, lng: number) => apiClient.post('/drivers/location', null, { params: { driverId, latitude: lat, longitude: lng } }),

    // Auth & Users
    getAllUsers: () => apiClient.get('/auth/users'),

    // Payments
    getAllPayments: () => apiClient.get('/payments/all'),

    // Drivers
    registerDriver: (driverId: string, name: string, vehicleType: string) => apiClient.post('/drivers/register', null, { params: { driverId, name, vehicleType } }),
    getDriverStatus: (driverId: string) => apiClient.get('/drivers/status', { params: { driverId } }),
    approveDriver: (driverId: string, vehicleNumber: string) => apiClient.post('/drivers/approve', null, { params: { driverId, vehicleNumber } }),
    rejectDriver: (driverId: string) => apiClient.post('/drivers/reject', null, { params: { driverId } }),
    getAllDrivers: () => apiClient.get('/drivers/all'),
    submitFeedback: (rideId: string, rating: number, comment: string) => apiClient.post(`/rides/${rideId}/feedback`, { rating, comment })
};

export default apiClient;
