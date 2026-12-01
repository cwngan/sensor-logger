#!/usr/bin/env python3
"""Replay SensorLogger protobuf exports into Android Emulator sensors."""

from __future__ import annotations

import argparse
import math
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import BinaryIO, Iterable

from google.protobuf.empty_pb2 import Empty
from google.protobuf.message import DecodeError
from tqdm import tqdm

try:
    from .netsim_control import NetsimControlError, set_radio_states
except ImportError:  # Support running this file directly as a CLI.
    from netsim_control import NetsimControlError, set_radio_states

try:
    from .proto import sensor_log_pb2
except ImportError:  # Support running this file directly as a CLI.
    from proto import sensor_log_pb2

SENSOR_TARGETS = {
    1: "ACCELERATION",
    2: "GYROSCOPE",
    3: "MAGNETIC_FIELD",
}
SENSOR_NAMES = {
    1: "acceleration",
    2: "gyroscope",
    3: "magnetic field",
}


class ReplayError(ValueError):
    """Invalid log data or replay configuration."""


@dataclass(frozen=True)
class Entry:
    sensor: int
    values: tuple[float, ...]
    timestamp: int


def _entry_from_record(
    entry: sensor_log_pb2.SensorLogEntry, sensor: int
) -> Entry:
    if sensor not in SENSOR_TARGETS:
        raise ReplayError(f"Unsupported or missing sensor enum: {sensor}")
    if len(entry.values) != 3:
        raise ReplayError(
            f"{SENSOR_NAMES[sensor]} entry must contain exactly three axis values"
        )
    if any(not math.isfinite(value) for value in entry.values):
        raise ReplayError("SensorLogEntry contains a non-finite value")
    return Entry(sensor, tuple(entry.values), entry.timestamp)


def build_sensor_request(entry: Entry, controller_pb2):
    """Map a log entry to the request type bundled with aemu-grpc."""
    target_name = SENSOR_TARGETS.get(entry.sensor)
    if target_name is None:
        raise ReplayError(f"Unsupported sensor enum: {entry.sensor}")
    if len(entry.values) != 3:
        raise ReplayError(
            f"{SENSOR_NAMES[entry.sensor]} entry must contain exactly three axis values"
        )
    if any(not math.isfinite(value) for value in entry.values):
        raise ReplayError("SensorLogEntry contains a non-finite value")

    request_type = controller_pb2.SensorValue
    request = request_type(target=getattr(request_type, target_name))
    request.value.data.extend(float(value) for value in entry.values)
    return request


def decode_stream(stream: BinaryIO, source: str = "input") -> list[Entry]:
    """Parse a SensorLogFile containing one header and repeated entries."""
    data = stream.read()
    if not data:
        raise ReplayError(f"{source}: file is empty")

    sensor_log_file = sensor_log_pb2.SensorLogFile()
    try:
        sensor_log_file.ParseFromString(data)
    except DecodeError as exc:
        raise ReplayError(
            f"{source}: malformed SensorLogFile protobuf: {exc}"
        ) from exc

    entries: list[Entry] = []
    try:
        if not sensor_log_file.HasField("header"):
            raise ReplayError("SensorLogFile has no header")
        sensor = sensor_log_file.header.sensor
        if sensor not in SENSOR_TARGETS:
            raise ReplayError(
                f"Unsupported or missing sensor enum in header: {sensor}"
            )
        for record in sensor_log_file.entries:
            entries.append(_entry_from_record(record, sensor))
    except ReplayError as exc:
        raise ReplayError(f"{source}: {exc}") from exc

    if entries:
        return entries
    raise ReplayError(f"{source}: no sensor entries found")


def load_entries(paths: Iterable[Path]) -> list[Entry]:
    entries: list[Entry] = []
    for path in paths:
        try:
            with path.open("rb") as stream:
                entries.extend(decode_stream(stream, str(path)))
        except OSError as exc:
            raise ReplayError(f"{path}: {exc}") from exc
    return sorted(entries, key=lambda item: item.timestamp)


def _load_aemu_components():
    try:
        import grpc
        from aemu.discovery.emulator_discovery import EmulatorDiscovery
        from aemu.proto import emulator_controller_pb2
        from aemu.proto.emulator_controller_pb2_grpc import (
            EmulatorControllerStub,
        )
    except ImportError as exc:
        raise ReplayError(
            "aemu-grpc dependencies are missing; install them with "
            "`python -m pip install -r requirements.txt`"
        ) from exc
    return (
        grpc,
        EmulatorDiscovery,
        emulator_controller_pb2,
        EmulatorControllerStub,
    )


def _select_emulator(discovery, selector: str | None):
    emulators = list(discovery.emulators())
    if selector:
        for emulator in emulators:
            if emulator.name() == selector or str(emulator.pid()) == selector:
                return emulator
        available = (
            ", ".join(sorted(emulator.name() for emulator in emulators))
            or "none"
        )
        raise ReplayError(
            f"Emulator {selector!r} was not discovered (available: {available})"
        )
    if not emulators:
        raise ReplayError("No running Android emulators were discovered")
    if len(emulators) > 1:
        available = ", ".join(sorted(emulator.name() for emulator in emulators))
        raise ReplayError(
            f"Multiple emulators found; select one with --emulator (available: {available})"
        )
    return emulators[0]


def replay(
    entries: list[Entry],
    speed: float = 1.0,
    timeout: float = 5.0,
    emulator_selector: str | None = None,
) -> int:
    if not entries:
        raise ReplayError("No sensor entries to replay")
    entries = sorted(entries, key=lambda item: item.timestamp)
    if speed <= 0 or not math.isfinite(speed):
        raise ReplayError(
            "Replay speed must be a finite number greater than zero"
        )

    if not math.isfinite(timeout) or timeout <= 0:
        raise ReplayError(
            "RPC timeout must be a finite number greater than zero"
        )

    grpc, EmulatorDiscovery, controller_pb2, EmulatorControllerStub = (
        _load_aemu_components()
    )
    emulator = _select_emulator(EmulatorDiscovery(), emulator_selector)
    channel = emulator.get_grpc_channel([("grpc.enable_retries", 0)])
    stub = EmulatorControllerStub(channel)
    try:
        try:
            stub.getStatus(Empty(), timeout=timeout)
        except grpc.RpcError as exc:
            raise ReplayError(
                f"Emulator status check failed: {_grpc_error(exc)}"
            ) from exc

        replay_started = time.monotonic()
        first_timestamp = entries[0].timestamp
        completed = 0
        dropped = 0
        try:
            with tqdm(
                total=len(entries),
                desc="Replaying",
                unit="entry",
                bar_format="{l_bar}{bar}| {n_fmt}/{total_fmt} "
                "[elapsed={elapsed} remaining={remaining}]{postfix}",
            ) as progress:
                progress.set_postfix_str(f"{len(entries)} left")
                for entry in entries:
                    delay = max(
                        0.0,
                        (entry.timestamp - first_timestamp)
                        / 1_000_000_000
                        / speed,
                    )
                    wait_seconds = replay_started + delay - time.monotonic()
                    if wait_seconds > 0:
                        time.sleep(wait_seconds)
                    try:
                        stub.setSensor(
                            build_sensor_request(entry, controller_pb2),
                            timeout=timeout,
                        )
                    except grpc.RpcError as exc:
                        # Replay stops at the first failed unary RPC. Count the
                        # attempted update as not accepted by the service.
                        dropped += 1
                        raise ReplayError(
                            f"setSensor failed after {completed}/{len(entries)} entries: "
                            f"{_grpc_error(exc)}"
                        ) from exc
                    completed += 1
                    progress.update(1)
                    progress.set_postfix_str(f"{len(entries) - completed} left")
        finally:
            actual_replay_time = time.monotonic() - replay_started
            print(
                f"Actual replay time {actual_replay_time:.2f}s. "
                f"Replay summary: {completed} sensor commands accepted, "
                f"{dropped} command(s) dropped, "
                f"{len(entries) - completed - dropped} not attempted.",
                file=sys.stderr,
            )
    finally:
        channel.close()
    return len(entries)


def _grpc_error(error: Exception) -> str:
    code = error.code()
    name = getattr(code, "name", str(code))
    details = error.details()
    return f"{name}: {details}" if details else name


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Replay SensorLogger protobuf exports to Android Emulator sensors."
    )
    parser.add_argument(
        "files", nargs="*", type=Path, help="one or more sensor export files"
    )
    parser.add_argument(
        "--emulator",
        help="discovered emulator to use (ADB serial such as emulator-5554 or PID)",
    )
    parser.add_argument(
        "--speed",
        type=float,
        default=1.0,
        help="replay speed multiplier; 1.0 preserves recorded timing (default: 1.0)",
    )
    parser.add_argument(
        "--timeout",
        type=float,
        default=5.0,
        help="deadline for each gRPC call in seconds",
    )
    parser.add_argument(
        "--wifi",
        choices=("on", "off"),
        help="turn the selected device's netsim Wi-Fi radio on or off",
    )
    parser.add_argument(
        "--bluetooth",
        choices=("on", "off"),
        help="turn both Bluetooth LE and Classic radios on or off",
    )
    parser.add_argument(
        "--device",
        help="netsim device name (for example emulator-5554); required if ambiguous",
    )
    parser.add_argument(
        "--netsim-ini",
        type=Path,
        help="netsimd.ini path (default: $TMPDIR/netsimd.ini, with standard netsim fallbacks)",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    radio_control = args.wifi is not None or args.bluetooth is not None
    if radio_control:
        if args.files:
            parser.error(
                "sensor log files cannot be combined with radio controls"
            )
        if args.emulator:
            parser.error(
                "--emulator applies to sensor replay; use --device for radio controls"
            )
        try:
            device_name = set_radio_states(
                wifi=None if args.wifi is None else args.wifi == "on",
                bluetooth=(
                    None if args.bluetooth is None else args.bluetooth == "on"
                ),
                device_name=args.device,
                ini_path=args.netsim_ini,
            )
        except NetsimControlError as exc:
            print(f"replay_sensor_log: {exc}", file=sys.stderr)
            return 1
        changes = []
        if args.wifi is not None:
            changes.append(f"Wi-Fi {args.wifi}")
        if args.bluetooth is not None:
            changes.append(f"Bluetooth {args.bluetooth}")
        print(f"Set {' and '.join(changes)} for {device_name}")
        return 0
    if args.device or args.netsim_ini:
        parser.error(
            "--device and --netsim-ini require --wifi and/or --bluetooth"
        )
    if not args.files:
        parser.error(
            "provide sensor log files or use --wifi/--bluetooth radio controls"
        )
    try:
        entries = load_entries(args.files)
        print(
            f"Captured time: {(entries[-1].timestamp - entries[0].timestamp)/1_000_000_000}"
        )
        count = replay(
            entries,
            speed=args.speed,
            timeout=args.timeout,
            emulator_selector=args.emulator,
        )
    except (ReplayError, OSError) as exc:
        print(f"replay_sensor_log: {exc}", file=sys.stderr)
        return 1
    destination = args.emulator or "discovered emulator"
    print(f"Replayed {count} sensor entries to {destination}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
