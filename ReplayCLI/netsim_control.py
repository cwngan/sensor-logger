"""Control emulator radios through the local Android netsim frontend."""

from __future__ import annotations

import os
import sys
import tempfile
from pathlib import Path

from google.protobuf.empty_pb2 import Empty


class NetsimControlError(ValueError):
    """Invalid netsim configuration or radio-control request."""


def find_netsim_ini(path: Path | None = None) -> Path:
    if path is not None:
        if path.is_file():
            return path
        raise NetsimControlError(f"Netsim INI file not found: {path}")

    temp_dir = Path(os.environ.get("TMPDIR") or tempfile.gettempdir())
    candidates = (
        temp_dir / "netsimd.ini",
        temp_dir / "avd" / "running" / "netsim.ini",
        temp_dir / "netsim.ini",
    )
    for candidate in candidates:
        if candidate.is_file():
            return candidate
    raise NetsimControlError(
        "Could not find netsimd.ini in TMPDIR (or netsim.ini in the standard "
        "netsim discovery locations). Start the emulator/netsim or pass --netsim-ini."
    )


def netsim_address(ini_path: Path | None = None) -> str:
    ini = find_netsim_ini(ini_path)
    values = {}
    try:
        lines = ini.read_text(encoding="utf-8").splitlines()
    except OSError as exc:
        raise NetsimControlError(f"Cannot read {ini}: {exc}") from exc

    for line in lines:
        line = line.strip()
        if not line or line.startswith(("#", ";")) or "=" not in line:
            continue
        key, value = line.split("=", 1)
        values[key.strip().lower()] = value.strip()

    address = values.get("grpc.address") or values.get("grpc_addr")
    if address:
        return address

    port = values.get("grpc.port") or values.get("grpc_port")
    if not port:
        raise NetsimControlError(f"{ini} does not contain a grpc.port value")
    if ":" in port:
        return port
    try:
        port_number = int(port)
    except ValueError as exc:
        raise NetsimControlError(f"Invalid gRPC port in {ini}: {port!r}") from exc
    if not 1 <= port_number <= 65535:
        raise NetsimControlError(f"Invalid gRPC port in {ini}: {port_number}")
    return f"localhost:{port_number}"


def _load_components():
    try:
        import grpc
        proto_root = Path(__file__).resolve().parent / "proto"
        if str(proto_root) not in sys.path:
            sys.path.insert(0, str(proto_root))
        from netsim import common_pb2, frontend_pb2, model_pb2
    except (ImportError, ModuleNotFoundError) as exc:
        raise NetsimControlError(
            "Netsim protobuf/gRPC dependencies are unavailable. Install the "
            "ReplayCLI requirements and ensure its rootcanal protobuf dependency is present."
        ) from exc
    return grpc, common_pb2, frontend_pb2, model_pb2


def _frontend_stub(channel, frontend_pb2):
    list_device = channel.unary_unary(
        "/netsim.frontend.FrontendService/ListDevice",
        request_serializer=Empty.SerializeToString,
        response_deserializer=frontend_pb2.ListDeviceResponse.FromString,
    )
    patch_device = channel.unary_unary(
        "/netsim.frontend.FrontendService/PatchDevice",
        request_serializer=frontend_pb2.PatchDeviceRequest.SerializeToString,
        response_deserializer=Empty.FromString,
    )
    return list_device, patch_device


def _select_device(devices, name: str | None):
    if name:
        matches = [device for device in devices if device.name == name]
        if len(matches) == 1:
            return matches[0]
        available = ", ".join(sorted(device.name for device in devices)) or "none"
        raise NetsimControlError(
            f"Netsim device {name!r} not found (available: {available})"
        )
    if len(devices) == 1:
        return devices[0]
    if not devices:
        raise NetsimControlError("Netsim reported no connected devices")
    available = ", ".join(sorted(device.name for device in devices))
    raise NetsimControlError(
        f"Multiple netsim devices found; choose one with --device (available: {available})"
    )


def build_radio_patch(
    device,
    wifi: bool | None,
    bluetooth: bool | None,
    common_pb2,
    frontend_pb2,
    model_pb2,
):
    """Create a PatchDevice request that changes only the requested radios."""
    request = frontend_pb2.PatchDeviceRequest()
    request.device.name = device.name

    if wifi is not None:
        if not any(int(chip.kind) == common_pb2.WIFI for chip in device.chips):
            raise NetsimControlError(
                f"Device {device.name!r} has no netsim Wi-Fi radio"
            )
        wifi_chip = model_pb2.Chip(kind=common_pb2.WIFI)
        wifi_chip.wifi.state = wifi
        request.device.chips.add().CopyFrom(wifi_chip)

    if bluetooth is not None:
        if not any(int(chip.kind) == common_pb2.BLUETOOTH for chip in device.chips):
            raise NetsimControlError(
                f"Device {device.name!r} has no netsim Bluetooth radio"
            )
        bluetooth_chip = model_pb2.Chip(kind=common_pb2.BLUETOOTH)
        bluetooth_chip.bt.low_energy.state = bluetooth
        bluetooth_chip.bt.classic.state = bluetooth
        request.device.chips.add().CopyFrom(bluetooth_chip)

    if wifi is None and bluetooth is None:
        raise NetsimControlError("Select at least one radio to change")
    return request


def set_radio_states(
    *,
    wifi: bool | None = None,
    bluetooth: bool | None = None,
    device_name: str | None = None,
    ini_path: Path | None = None,
) -> str:
    grpc, common_pb2, frontend_pb2, model_pb2 = _load_components()
    address = netsim_address(ini_path)
    channel = grpc.insecure_channel(address, options=(("grpc.enable_retries", 0),))
    try:
        list_device, patch_device = _frontend_stub(channel, frontend_pb2)
        devices = list_device(Empty(), timeout=5.0).devices
        device = _select_device(devices, device_name)
        request = build_radio_patch(
            device, wifi, bluetooth, common_pb2, frontend_pb2, model_pb2
        )
        patch_device(request, timeout=5.0)
        return device.name
    except grpc.RpcError as exc:
        code = getattr(exc.code(), "name", str(exc.code()))
        detail = exc.details()
        raise NetsimControlError(
            f"Netsim gRPC request failed: {code}{': ' + detail if detail else ''}"
        ) from exc
    finally:
        channel.close()
