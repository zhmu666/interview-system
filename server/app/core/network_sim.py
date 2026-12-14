"""可控网络带宽限制与 RTT 延迟注入器，用于 Part B/C 弱网仿真实验。"""

import asyncio
from dataclasses import dataclass
from enum import Enum


class NetworkProfile(str, Enum):
    """预置四档网络仿真配置：无限制、Wi-Fi 20M、4G 5M、弱网 1M。"""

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
    """按选定档位模拟上行/下行链路带宽传输耗时与半程基础 RTT 延迟。"""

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
        ms = self.delay_ms(payload_bytes, half_rtt=half_rtt)
        if ms > 0:
            await asyncio.sleep(ms / 1000.0)
        return ms

    def delay_ms(self, payload_bytes: int, *, half_rtt: bool = True) -> float:
        c = self.constraint()
        delay_s = 0.0
        # 注入基础网络往返延迟（单向按半程 RTT 估算）
        if c.rtt_ms > 0:
            delay_s += (c.rtt_ms / 2.0 if half_rtt else c.rtt_ms) / 1000.0
        # 按载荷比特数与目标带宽（Mbps）估算串行传输耗时
        if c.bandwidth_mbps is not None and c.bandwidth_mbps > 0 and payload_bytes > 0:
            bits = payload_bytes * 8.0
            delay_s += bits / (c.bandwidth_mbps * 1_000_000.0)
        return delay_s * 1000.0
