"""Find a Google TV on the local network. Never scans public addresses."""

from __future__ import annotations

import json
import socket
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import dataclass

PRIVATE_PORTS = (8008, 8009, 5555)


@dataclass(frozen=True)
class Found:
    ip: str
    name: str | None = None
    model: str | None = None
    adb_port: int | None = None
    cast_port: int | None = None
    source: str = "scan"


def is_private_ip(ip: str) -> bool:
    try:
        parts = [int(piece) for piece in ip.split(".")]
    except ValueError:
        return False
    if len(parts) != 4 or any(part < 0 or part > 255 for part in parts):
        return False
    if parts[0] == 10:
        return True
    if parts[0] == 192 and parts[1] == 168:
        return True
    if parts[0] == 172 and 16 <= parts[1] <= 31:
        return True
    return False


def scan_targets(local_ip: str) -> list[str]:
    """Hosts in the /24 of a private address, excluding the address itself.

    Larger subnets are narrowed to that /24 so this cannot wander into a
    datacenter range. Public addresses return an empty list.
    """
    if not is_private_ip(local_ip):
        return []
    octets = local_ip.split(".")
    base = ".".join(octets[:3])
    return [f"{base}.{i}" for i in range(1, 255) if f"{base}.{i}" != local_ip]


def local_ipv4() -> str | None:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.connect(("192.168.1.1", 80))
        ip = sock.getsockname()[0]
    except OSError:
        return None
    finally:
        sock.close()
    if ip.startswith("127.") or not is_private_ip(ip):
        return None
    return ip


def port_open(ip: str, port: int, timeout: float = 0.35) -> bool:
    if not is_private_ip(ip):
        return False
    sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    sock.settimeout(timeout)
    try:
        sock.connect((ip, port))
        return True
    except OSError:
        return False
    finally:
        sock.close()


def eureka_info(ip: str, timeout: float = 1.2) -> tuple[str | None, str | None]:
    if not is_private_ip(ip):
        return None, None
    request = urllib.request.Request(
        f"http://{ip}:8008/setup/eureka_info",
        headers={"User-Agent": "quiet-tv"},
    )
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            payload = json.loads(response.read().decode("utf-8", "replace"))
    except (OSError, ValueError, json.JSONDecodeError):
        return None, None
    if not isinstance(payload, dict):
        return None, None
    name = payload.get("name")
    model = payload.get("model_name") or payload.get("model")
    return (str(name) if name else None, str(model) if model else None)


def discover(local_ip: str | None = None, probe=port_open) -> list[Found]:
    ip = local_ip if local_ip is not None else local_ipv4()
    if not ip:
        return []
    targets = scan_targets(ip)
    if not targets:
        return []
    open_ports: dict[str, set[int]] = {}
    with ThreadPoolExecutor(max_workers=64) as pool:
        futures = {
            pool.submit(probe, host, port): (host, port)
            for host in targets
            for port in PRIVATE_PORTS
        }
        for future in as_completed(futures):
            host, port = futures[future]
            try:
                opened = future.result()
            except OSError:
                opened = False
            if opened:
                open_ports.setdefault(host, set()).add(port)
    found = []
    for host, ports in sorted(open_ports.items()):
        name, model = (None, None)
        cast = 8008 if 8008 in ports else (8009 if 8009 in ports else None)
        if cast == 8008:
            name, model = eureka_info(host)
        found.append(
            Found(
                ip=host,
                name=name,
                model=model,
                adb_port=5555 if 5555 in ports else None,
                cast_port=cast,
                source="scan",
            )
        )
    return found
