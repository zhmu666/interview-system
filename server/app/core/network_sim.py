"""Controllable network bandwidth limiter and RTT delay injector."""

import asyncio
from dataclasses import dataclass
from enum import Enum


class NetworkProfile(str, Enum):
    UNLIMITED = "UNLIMITED"
    WIFI_20M = "WIFI_20M"
    MOBILE_4G_5M = "4G_5M"
    WEAK_1M = "WEAK_1M"


@dataclass(frozen=True)
class NetworkConstraint:
    bandwidth_mbps: float | None
    rtt_ms: float


PROFILE_CONSTRAINTS: dict[NetworkProfile, NetworkConstraint] = {
    NetworkProfile.UNLIMITED: NetworkConstraint(bandwidth_mbps=None, rtt_ms=0.0),
    NetworkProfile.WIFI_20M: NetworkConstraint(bandwidth_mbps=20.0, rtt_ms=10.0),
    NetworkProfile.MOBILE_4G_5M: NetworkConstraint(bandwidth_mbps=5.0, rtt_ms=40.0),
    NetworkProfile.WEAK_1M: NetworkConstraint(bandwidth_mbps=1.0, rtt_ms=120.0),
}


class NetworkSimulator:
    """Simulates uplink/downlink bandwidth cap and base RTT per profile."""

    def __init__(self, profile: NetworkProfile = NetworkProfile.UNLIMITED) -> None:
        self.profile = profile

    def set_profile(self, profile: NetworkProfile) -> None:
        self.profile = profile

    def constraint(self) -> NetworkConstraint:
        return PROFILE_CONSTRAINTS[self.profile]

    async def apply_uplink_delay(self, payload_bytes: int) -> float:
        return await self._delay_for(payload_bytes, half_rtt=True)

    async def apply_downlink_delay(self, payload_bytes: int) -> float:
        return await self._delay_for(payload_bytes, half_rtt=True)

    async def _delay_for(self, payload_bytes: int, *, half_rtt: bool) -> float:
        c = self.constraint()
        delay_s = 0.0
        if c.rtt_ms > 0:
            delay_s += (c.rtt_ms / 2.0 if half_rtt else c.rtt_ms) / 1000.0
        if c.bandwidth_mbps is not None and c.bandwidth_mbps > 0 and payload_bytes > 0:
            bits = payload_bytes * 8.0
            delay_s += bits / (c.bandwidth_mbps * 1_000_000.0)
        if delay_s > 0:
            await asyncio.sleep(delay_s)
        return delay_s * 1000.0
