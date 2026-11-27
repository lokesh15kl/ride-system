import React, { useState, useEffect } from 'react';
import { Users, Truck, Activity, DollarSign, RefreshCw, Filter, CreditCard } from 'lucide-react';
import { apiService } from '../services/api';

export default function AdminDashboard() {
    const [realUsers, setRealUsers] = useState<any[]>([]);
    const [realDrivers, setRealDrivers] = useState<any[]>([]);
    const [realRides, setRealRides] = useState<any[]>([]);
    const [realPayments, setRealPayments] = useState<any[]>([]);
    const [totalRevenue, setTotalRevenue] = useState(0);
    const [isLoading, setIsLoading] = useState(true);
    const [errorMsg, setErrorMsg] = useState<string | null>(null);
    const [segmentFilter, setSegmentFilter] = useState('ALL');
    const [rideFilter, setRideFilter] = useState('ALL');
    const [pendingVehicles, setPendingVehicles] = useState<Record<string, string>>({});

    const fetchData = async () => {
        setIsLoading(true);
        setErrorMsg(null);
        try {
            const [usersRes, drvRes, ridesRes, payRes] = await Promise.all([
                apiService.getAllUsers(),
                apiService.getAllDrivers(),
                apiService.getAllRides(),
                apiService.getAllPayments().catch(() => ({ data: [] }))
            ]);
            setRealUsers(usersRes.data || []);
            setRealDrivers(drvRes.data || []);
            const rides = ridesRes.data || [];
            setRealRides(rides);
            const payments = payRes.data || [];
            setRealPayments(payments);

            const revenue = payments.length > 0
                ? payments.filter((p: any) => p.status === 'PAID').reduce((sum: number, p: any) => sum + Number(p.amount || 0), 0)
                : rides.filter((r: any) => r.status === 'COMPLETED' || r.status === 'COMPLETED_PAID' || r.paymentStatus === 'PAID')
                    .reduce((sum: number, r: any) => sum + Number(r.amount || 0), 0);
            setTotalRevenue(revenue);
        } catch (e: any) {
            console.error('Failed to fetch admin data', e);
            setErrorMsg(e.response?.data?.message || 'Failed to load platform data from backend.');
        } finally {
            setIsLoading(false);
        }
    };

    useEffect(() => {
        fetchData();
        const interval = setInterval(fetchData, 10000);
        return () => clearInterval(interval);
    }, []);

    const filteredDrivers = segmentFilter === 'ALL'
        ? realDrivers
        : realDrivers.filter(d => String(d.vehicleType || '').toUpperCase() === segmentFilter);

    const filteredRides = rideFilter === 'ALL'
        ? realRides
        : rideFilter === 'SCHEDULED'
            ? realRides.filter(r => r.bookingType === 'SCHEDULED')
            : rideFilter === 'OUTSTATION'
                ? realRides.filter(r => r.rideType === 'OUTSTATION')
                : realRides.filter(r => String(r.vehicleType || '').toUpperCase() === rideFilter);

    return (
        <div className="space-y-6">

            {/* Header */}
            <div className="flex flex-col sm:flex-row justify-between sm:items-center gap-4 mb-6">
                <div>
                    <h2 className="text-3xl font-bold font-sans">Operations Center</h2>
                    <p className="text-gray-400">Live Platform Overview (PostgreSQL Synchronized)</p>
                </div>
                <button onClick={fetchData} className="flex items-center gap-2 px-4 py-2 bg-surface border border-white/10 rounded-lg hover:bg-white/5 transition-colors self-start sm:self-auto">
                    <RefreshCw size={16} className={isLoading ? 'animate-spin' : ''} /> Sync Telemetry
                </button>
            </div>

            {errorMsg && (
                <div className="p-4 rounded-xl bg-red-500/15 border border-red-500/40 text-red-300 text-sm">
                    {errorMsg}
                </div>
            )}

            {/* KPI Cards */}
            <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-4">
                {[
                    { label: 'REGISTERED DRIVERS', value: realDrivers.length.toString(), icon: Truck, color: 'text-primary' },
                    { label: 'REGISTERED USERS', value: realUsers.length.toString(), icon: Users, color: 'text-secondary' },
                    { label: 'TOTAL RIDES', value: realRides.length.toString(), icon: Activity, color: 'text-accent' },
                    { label: 'TOTAL REVENUE', value: `₹${totalRevenue.toFixed(2)}`, icon: DollarSign, color: 'text-green-400' },
                ].map(kpi => (
                    <div key={kpi.label} className="glass-panel p-6">
                        <div className="flex justify-between items-start mb-4">
                            <span className="text-xs font-mono text-gray-400">{kpi.label}</span>
                            <kpi.icon size={20} className={kpi.color} />
                        </div>
                        <div className="text-3xl font-bold">{kpi.value}</div>
                    </div>
                ))}
            </div>

            {/* Drivers & Users Row */}
            <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">

                {/* Drivers Directory */}
                <div className="lg:col-span-2 glass-panel p-6 h-[420px] flex flex-col">
                    <div className="flex justify-between items-center mb-6">
                        <h3 className="text-sm font-mono text-gray-400 uppercase tracking-wider">Driver Fleet & KYC</h3>

                        <div className="flex items-center gap-2 bg-black/50 border border-white/10 rounded-md p-1">
                            <Filter size={14} className="text-gray-500 ml-2" />
                            <select
                                className="bg-transparent border-none text-xs text-white uppercase focus:ring-0 cursor-pointer outline-none pl-1"
                                value={segmentFilter}
                                onChange={(e) => setSegmentFilter(e.target.value)}
                            >
                                <option value="ALL">ALL VEHICLES</option>
                                <option value="BIKE">BIKE</option>
                                <option value="AUTO">AUTO</option>
                                <option value="CAR">CAR</option>
                                <option value="PREMIUM_CAR">PREMIUM_CAR</option>
                                <option value="E_RIKSHAW">E_RIKSHAW</option>
                            </select>
                        </div>
                    </div>

                    <div className="flex-1 overflow-y-auto pr-2 custom-scrollbar">
                        <table className="w-full text-left text-sm whitespace-nowrap">
                            <thead className="text-gray-500 font-mono text-xs uppercase sticky top-0 bg-surface z-10">
                                <tr>
                                    <th className="pb-3 border-b border-white/10 font-normal">Driver ID</th>
                                    <th className="pb-3 border-b border-white/10 font-normal">Name</th>
                                    <th className="pb-3 border-b border-white/10 font-normal">Vehicle Type</th>
                                    <th className="pb-3 border-b border-white/10 font-normal">Vehicle #</th>
                                    <th className="pb-3 border-b border-white/10 font-normal">KYC / Status</th>
                                </tr>
                            </thead>
                            <tbody className="divide-y divide-white/5">
                                {filteredDrivers.length === 0 ? (
                                    <tr><td colSpan={5} className="py-8 text-center text-gray-400">No drivers found.</td></tr>
                                ) : (
                                    filteredDrivers.map(d => (
                                        <tr key={d.driverId} className="hover:bg-white/5 transition-colors">
                                            <td className="py-3 font-mono text-gray-300">{d.driverId}</td>
                                            <td className="py-3 text-white font-medium">{d.name}</td>
                                            <td className="py-3"><span className="px-2 py-1 bg-white/5 rounded-md text-xs text-primary">{d.vehicleType}</span></td>
                                            <td className="py-3 font-mono text-gray-300">
                                                {d.verificationStatus === 'PENDING' ? (
                                                    <input
                                                        type="text"
                                                        placeholder="VEHICLE NUMBER"
                                                        className="bg-black/50 border border-white/20 rounded p-1 text-xs outline-none focus:border-primary uppercase"
                                                        value={pendingVehicles[d.driverId] || ''}
                                                        onChange={e => setPendingVehicles({ ...pendingVehicles, [d.driverId]: e.target.value })}
                                                    />
                                                ) : (d.vehicleNumber || 'N/A')}
                                            </td>
                                            <td className="py-3 text-xs font-mono">
                                                {d.verificationStatus === 'PENDING' ? (
                                                    <div className="flex gap-2">
                                                        <button
                                                            disabled={!pendingVehicles[d.driverId]}
                                                            onClick={async () => {
                                                                if (!pendingVehicles[d.driverId]) return;
                                                                await apiService.approveDriver(d.driverId, pendingVehicles[d.driverId]);
                                                                fetchData();
                                                            }}
                                                            className={`px-3 py-1 rounded border transition ${!pendingVehicles[d.driverId] ? 'bg-gray-500/20 text-gray-500 border-gray-500/40 cursor-not-allowed' : 'bg-yellow-500/20 text-yellow-500 border-yellow-500/40 hover:bg-yellow-500/30'}`}>
                                                            APPROVE
                                                        </button>
                                                        <button onClick={async () => { await apiService.rejectDriver(d.driverId); fetchData(); }} className="px-3 py-1 bg-red-500/20 text-red-500 rounded border border-red-500/40 hover:bg-red-500/30 transition">REJECT</button>
                                                    </div>
                                                ) : (
                                                    <span className={d.verificationStatus === 'REJECTED' ? 'text-red-500' : 'text-green-400'}>
                                                        {d.verificationStatus} ({d.status})
                                                    </span>
                                                )}
                                            </td>
                                        </tr>
                                    ))
                                )}
                            </tbody>
                        </table>
                    </div>
                </div>

                {/* Registered Users (Sanitized - No Passwords) */}
                <div className="glass-panel p-6 flex flex-col h-[420px]">
                    <h3 className="text-sm font-mono text-gray-400 mb-6 uppercase tracking-wider">Registered Accounts ({realUsers.length})</h3>
                    <div className="flex-1 overflow-y-auto pr-2 space-y-3 custom-scrollbar">
                        {realUsers.length === 0 ? (
                            <div className="text-center text-sm text-gray-400 pt-10">No users found.</div>
                        ) : (
                            realUsers.map((u) => (
                                <div key={u.id || u.username} className="flex justify-between items-center p-3 rounded-lg bg-black/40 border border-white/5">
                                    <div>
                                        <div className="text-sm font-bold text-white">{u.username}</div>
                                        <div className="text-xs text-gray-500 font-mono">ID: {u.id}</div>
                                    </div>
                                    <span className={`text-xs font-mono px-2 py-0.5 rounded ${u.role === 'ADMIN' ? 'bg-red-500/20 text-red-400' : u.role === 'DRIVER' ? 'bg-secondary/20 text-secondary' : 'bg-primary/20 text-primary'}`}>
                                        {u.role}
                                    </span>
                                </div>
                            ))
                        )}
                    </div>
                </div>

            </div>

            {/* Platform Rides Directory */}
            <div className="glass-panel p-6 flex flex-col">
                <div className="flex flex-col sm:flex-row justify-between sm:items-center gap-3 mb-4">
                    <h3 className="text-sm font-mono text-gray-400 uppercase tracking-wider">Platform Rides ({filteredRides.length})</h3>
                    <div className="flex items-center gap-2 bg-black/50 border border-white/10 rounded-md p-1 self-start sm:self-auto">
                        <Filter size={14} className="text-gray-500 ml-2" />
                        <select
                            className="bg-transparent border-none text-xs text-white uppercase focus:ring-0 cursor-pointer outline-none pl-1"
                            value={rideFilter}
                            onChange={(e) => setRideFilter(e.target.value)}
                        >
                            <option value="ALL">ALL RIDES</option>
                            <option value="BIKE">BIKE</option>
                            <option value="AUTO">AUTO</option>
                            <option value="CAR">CAR</option>
                            <option value="SCHEDULED">SCHEDULED</option>
                            <option value="OUTSTATION">OUTSTATION</option>
                        </select>
                    </div>
                </div>

                <div className="overflow-x-auto max-h-[360px] overflow-y-auto custom-scrollbar">
                    <table className="w-full text-left text-xs whitespace-nowrap">
                        <thead className="text-gray-500 font-mono uppercase sticky top-0 bg-surface z-10">
                            <tr>
                                <th className="pb-3 border-b border-white/10">Ride ID</th>
                                <th className="pb-3 border-b border-white/10">Passenger</th>
                                <th className="pb-3 border-b border-white/10">Driver</th>
                                <th className="pb-3 border-b border-white/10">Vehicle</th>
                                <th className="pb-3 border-b border-white/10">Category</th>
                                <th className="pb-3 border-b border-white/10">Status</th>
                                <th className="pb-3 border-b border-white/10">Fare</th>
                                <th className="pb-3 border-b border-white/10">Payment</th>
                            </tr>
                        </thead>
                        <tbody className="divide-y divide-white/5">
                            {filteredRides.length === 0 ? (
                                <tr><td colSpan={8} className="py-8 text-center text-gray-400">No rides available.</td></tr>
                            ) : (
                                filteredRides.map((r: any) => (
                                    <tr key={r.rideId} className="hover:bg-white/5">
                                        <td className="py-3 font-mono text-gray-300">{r.rideId}</td>
                                        <td className="py-3 text-white">{r.userId}</td>
                                        <td className="py-3 text-gray-300">{r.driverId || 'Unassigned'}</td>
                                        <td className="py-3 text-primary font-mono">{r.vehicleType}</td>
                                        <td className="py-3 text-gray-300">{r.rideType || 'LOCAL'} • {r.bookingType || 'INSTANT'}</td>
                                        <td className="py-3 font-bold text-yellow-300">{r.status}</td>
                                        <td className="py-3 font-bold text-green-400">₹{Number(r.amount || 0).toFixed(2)}</td>
                                        <td className="py-3 font-mono text-gray-300">{r.paymentStatus || (r.status === 'COMPLETED' ? 'PAID' : 'PENDING')}</td>
                                    </tr>
                                ))
                            )}
                        </tbody>
                    </table>
                </div>
            </div>

            {/* Payment Records */}
            <div className="glass-panel p-6 flex flex-col">
                <h3 className="text-sm font-mono text-gray-400 uppercase tracking-wider mb-4 flex items-center gap-2">
                    <CreditCard size={15} className="text-green-400" /> Payment Records ({realPayments.length})
                </h3>
                <div className="overflow-x-auto max-h-[260px] overflow-y-auto custom-scrollbar">
                    <table className="w-full text-left text-xs whitespace-nowrap">
                        <thead className="text-gray-500 font-mono uppercase sticky top-0 bg-surface z-10">
                            <tr>
                                <th className="pb-3 border-b border-white/10">Payment ID</th>
                                <th className="pb-3 border-b border-white/10">Ride ID</th>
                                <th className="pb-3 border-b border-white/10">Amount</th>
                                <th className="pb-3 border-b border-white/10">Status</th>
                            </tr>
                        </thead>
                        <tbody className="divide-y divide-white/5">
                            {realPayments.length === 0 ? (
                                <tr><td colSpan={4} className="py-6 text-center text-gray-400">No payment records found.</td></tr>
                            ) : (
                                realPayments.map((p: any) => (
                                    <tr key={p.id || p.rideId} className="hover:bg-white/5">
                                        <td className="py-2.5 font-mono text-gray-400">{p.id}</td>
                                        <td className="py-2.5 font-mono text-gray-200">{p.rideId}</td>
                                        <td className="py-2.5 font-bold text-green-400">₹{Number(p.amount || 0).toFixed(2)}</td>
                                        <td className="py-2.5 font-bold text-green-400">{p.status}</td>
                                    </tr>
                                ))
                            )}
                        </tbody>
                    </table>
                </div>
            </div>

        </div>
    );
}
