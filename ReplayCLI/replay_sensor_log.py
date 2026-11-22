#!/usr/bin/env python3
"""Replay SensorLogger protobuf exports to its TCP text-command endpoint."""

from __future__ import annotations

import argparse
import math
import os
import socket
import sys
import time
from dataclasses import dataclass
from pathlib import Path
from typing import BinaryIO, Iterable

from google.protobuf.message import DecodeError
from tqdm import tqdm

try:
    from . import sensor_log_pb2
except ImportError:  # Support running this file directly as a CLI.
    import sensor_log_pb2


SENSOR_COMMANDS = {
    1: "acceleration",
    2: "gyroscope",
    3: "magnetic-field",
}
OK_LINE = b"OK"


class ReplayError(ValueError):
    """Invalid log data or replay configuration."""


@dataclass(frozen=True)
class Entry:
    sensor: int
    values: tuple[float, ...]
    timestamp: int

    @property
    def command(self) -> str:
        return SENSOR_COMMANDS[self.sensor]


def _entry_from_record(record: sensor_log_pb2.SensorLogRecord) -> Entry:
    entry = record.entry
    sensor = entry.sensor
    if sensor not in SENSOR_COMMANDS:
        raise ReplayError(f"Unsupported or missing sensor enum: {sensor}")
    if not entry.values:
        raise ReplayError("SensorLogEntry has no values")
    if any(not math.isfinite(value) for value in entry.values):
        raise ReplayError("SensorLogEntry contains a non-finite value")
    return Entry(sensor, tuple(entry.values), entry.timestamp)


def decode_stream(stream: BinaryIO, source: str = "input") -> list[Entry]:
    """Parse a SensorLogFile; fall back to the app's previous export format."""
    data = stream.read()
    if not data:
        raise ReplayError(f"{source}: file is empty")

    sensor_log_file = sensor_log_pb2.SensorLogFile()
    sensor_log_file.ParseFromString(data)

    entries: list[Entry] = []
    try:
        for record in sensor_log_file.records:
            kind = record.WhichOneof("record")
            if kind == "entry":
                entries.append(_entry_from_record(record))
            elif kind != "header":
                raise ReplayError(
                    "SensorLogFile contains a record with no oneof set"
                )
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


class ResponseReader:
    def __init__(self, sock: socket.socket):
        self.sock = sock
        self.buffer = bytearray()

    def read_ok(self, timeout: float, *, require_ok: bool) -> None:
        """Read through a line whose trimmed contents are OK, matching the app."""
        deadline = time.monotonic() + timeout
        other_lines = bytearray()
        while time.monotonic() < deadline:
            if b"\n" in self.buffer:
                line, _, tail = self.buffer.partition(b"\n")
                self.buffer = bytearray(tail)
                if line.strip(b"\r\t ") == OK_LINE:
                    return
                other_lines.extend(line + b"\n")
                continue
            self.sock.settimeout(max(0.001, deadline - time.monotonic()))
            try:
                chunk = self.sock.recv(4096)
            except socket.timeout:
                break
            if not chunk:
                break
            self.buffer.extend(chunk)
        if require_ok:
            detail = other_lines.decode("utf-8", errors="replace").strip()
            suffix = f": {detail}" if detail else ""
            raise ReplayError(
                f"Timed out waiting for server OK response{suffix}"
            )


def replay(
    entries: list[Entry],
    host: str,
    port: int,
    token: str,
    speed: float,
    timeout: float = 5.0,
) -> int:
    if not entries:
        raise ReplayError("No sensor entries to replay")
    entries = sorted(entries, key=lambda item: item.timestamp)
    if speed <= 0 or not math.isfinite(speed):
        raise ReplayError(
            "Replay speed must be a finite number greater than zero"
        )
    if not token:
        raise ReplayError(
            "An auth token is required (use --token or SENSOR_LOG_TOKEN)"
        )

    with socket.create_connection((host, port), timeout=timeout) as sock:
        sock.settimeout(timeout)
        responses = ResponseReader(sock)
        # The Android client drains an optional server greeting before auth.
        responses.read_ok(min(timeout, 0.25), require_ok=False)

        def send(command: str) -> None:
            sock.sendall(command.encode("utf-8") + b"\r\n")
            responses.read_ok(timeout, require_ok=True)

        send(f"auth {token}")
        replay_started = time.monotonic()
        first_timestamp = entries[0].timestamp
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
                    (entry.timestamp - first_timestamp) / 1_000_000_000 / speed,
                )
                remaining = replay_started + delay - time.monotonic()
                if remaining > 0:
                    time.sleep(remaining)
                values = ":".join(str(value) for value in entry.values)
                send(f"sensor set {entry.command} {values}")
                progress.update(1)
                progress.set_postfix_str(f"{len(entries) - progress.n} left")
        actual_replay_time = time.monotonic() - replay_started
        print(f"Actual replay time: {actual_replay_time:.2f}s", file=sys.stderr)
    return len(entries)


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Replay SensorLogger protobuf exports to its TCP sensor endpoint."
    )
    parser.add_argument(
        "files", nargs="+", type=Path, help="one or more sensor export files"
    )
    parser.add_argument(
        "--host", default="localhost", help="server host (default: localhost)"
    )
    parser.add_argument(
        "--port", type=int, default=12345, help="server port (default: 12345)"
    )
    parser.add_argument(
        "--token",
        default=os.environ.get("SENSOR_LOG_TOKEN", ""),
        help="authentication token (or set SENSOR_LOG_TOKEN)",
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
        help="connect/response timeout in seconds",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    if not 1 <= args.port <= 65535:
        parser.error("--port must be between 1 and 65535")
    if args.timeout <= 0 or not math.isfinite(args.timeout):
        parser.error("--timeout must be a finite number greater than zero")
    try:
        entries = load_entries(args.files)
        count = replay(
            entries, args.host, args.port, args.token, args.speed, args.timeout
        )
    except (ReplayError, OSError, socket.timeout) as exc:
        print(f"replay_sensor_log: {exc}", file=sys.stderr)
        return 1
    print(f"Replayed {count} sensor entries to {args.host}:{args.port}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
