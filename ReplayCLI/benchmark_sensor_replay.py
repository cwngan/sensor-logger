#!/usr/bin/env python3
"""Compare per-entry Telnet and gRPC sensor replay response times."""

from __future__ import annotations

import argparse
import logging
import os
import socket
import sys
import time
from pathlib import Path

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from google.protobuf.empty_pb2 import Empty
from tqdm import tqdm

from ReplayCLI.replay_sensor_log import (
    ReplayError,
    _load_aemu_components,
    _select_emulator,
    build_sensor_request,
    load_entries,
)

TELNET_SENSOR_NAMES = {
    1: "acceleration",
    2: "gyroscope",
    3: "magnetic-field",
}


class BenchmarkError(RuntimeError):
    """Connection or protocol error during a benchmark run."""


class TelnetSensorClient:
    def __init__(self, host: str, port: int, token: str, timeout: float):
        self.host = host
        self.port = port
        self.token = token
        self.timeout = timeout
        self.socket: socket.socket | None = None
        self.reader = None

    def connect(self) -> None:
        try:
            self.socket = socket.create_connection(
                (self.host, self.port), timeout=self.timeout
            )
            self.socket.settimeout(self.timeout)
            self.reader = self.socket.makefile("rb")
            greeting = self._read_ok_response("server greeting")
            logging.info("Telnet greeting: %s", greeting or "OK")
            self.command(f"auth {self.token}")
        except (OSError, TimeoutError) as exc:
            self.close()
            raise BenchmarkError(
                f"Telnet connection/authentication failed: {exc}"
            ) from exc

    def command(self, command: str) -> float:
        if self.socket is None:
            raise BenchmarkError("Telnet client is not connected")
        safe_command = (
            "auth <redacted>" if command.startswith("auth ") else command
        )
        logging.info("Sending Telnet command: %s", safe_command)
        started = time.perf_counter()
        try:
            self.socket.sendall(
                (command.rstrip("\r\n") + "\r\n").encode("utf-8")
            )
            response = self._read_ok_response("command response")
        except (OSError, TimeoutError) as exc:
            raise BenchmarkError(f"Telnet command failed: {exc}") from exc
        if not response.endswith("OK"):
            raise BenchmarkError(
                f"Telnet response did not end with OK: {response!r}"
            )
        return time.perf_counter() - started

    def _read_ok_response(self, response_name: str) -> str:
        if self.reader is None:
            raise BenchmarkError("Telnet response stream is unavailable")
        chunks: list[str] = []
        while True:
            line = self.reader.readline()
            if not line:
                partial = "\n".join(chunks)
                logging.error(
                    "Telnet connection closed before %s ended with OK; partial response: %r",
                    response_name,
                    partial,
                )
                raise BenchmarkError(
                    f"server closed connection before {response_name} ended with OK"
                    + (
                        f" (partial response: {partial!r})"
                        if partial
                        else " (no response bytes)"
                    )
                )
            decoded = line.decode("utf-8", errors="replace").rstrip("\r\n")
            logging.info("Telnet response line: %r", decoded)
            if decoded == "OK":
                response = "\n".join(chunks + ["OK"])
                logging.info("Completed Telnet response: %r", response)
                return response
            chunks.append(decoded)

    def close(self) -> None:
        if self.reader is not None:
            self.reader.close()
            self.reader = None
        if self.socket is not None:
            self.socket.close()
            self.socket = None


def telnet_command(entry) -> str:
    name = TELNET_SENSOR_NAMES.get(entry.sensor)
    if name is None:
        raise ReplayError(f"Unsupported sensor enum: {entry.sensor}")
    values = ":".join(str(value) for value in entry.values)
    return f"sensor set {name} {values}"


def benchmark_grpc(
    entries, speed: float, timeout: float, emulator_selector: str | None
):
    grpc, discovery_type, controller_pb2, stub_type = _load_aemu_components()
    emulator = _select_emulator(discovery_type(), emulator_selector)
    channel = emulator.get_grpc_channel([("grpc.enable_retries", 0)])
    stub = stub_type(channel)
    latencies = []
    started_all = time.perf_counter()
    replay_start = time.monotonic()
    base_timestamp = entries[0].timestamp
    try:
        stub.getStatus(Empty(), timeout=timeout)
        with tqdm(
            total=len(entries),
            desc="Benchmarking gRPC",
            unit="entry",
            bar_format="{l_bar}{bar}| {n_fmt}/{total_fmt} [elapsed={elapsed} remaining={remaining}]{postfix}",
        ) as progress:
            for entry in entries:
                due = (
                    replay_start
                    + max(0, entry.timestamp - base_timestamp) / 1e9 / speed
                )
                delay = due - time.monotonic()
                if delay > 0:
                    time.sleep(delay)
                started = time.perf_counter()
                stub.setSensor(
                    build_sensor_request(entry, controller_pb2), timeout=timeout
                )
                latencies.append(time.perf_counter() - started)
                progress.update(1)
                progress.set_postfix_str(
                    f"{len(entries) - len(latencies)} left"
                )
    except grpc.RpcError as exc:
        code = getattr(exc.code(), "name", str(exc.code()))
        detail = exc.details()
        raise BenchmarkError(
            f"gRPC failed after {len(latencies)}/{len(entries)} entries: {code}: {detail}"
        ) from exc
    finally:
        channel.close()
    return latencies, time.perf_counter() - started_all


def benchmark_telnet(
    entries, speed: float, host: str, port: int, token: str, timeout: float
):
    client = TelnetSensorClient(host, port, token, timeout)
    latencies = []
    started_all = time.perf_counter()
    replay_start = time.monotonic()
    base_timestamp = entries[0].timestamp
    try:
        client.connect()
        with tqdm(
            total=len(entries),
            desc="Benchmarking Telnet",
            unit="entry",
            bar_format="{l_bar}{bar}| {n_fmt}/{total_fmt} [elapsed={elapsed} remaining={remaining}]{postfix}",
        ) as progress:
            for entry in entries:
                due = (
                    replay_start
                    + max(0, entry.timestamp - base_timestamp) / 1e9 / speed
                )
                delay = due - time.monotonic()
                if delay > 0:
                    time.sleep(delay)
                latencies.append(client.command(telnet_command(entry)))
                progress.update(1)
                progress.set_postfix_str(
                    f"{len(entries) - len(latencies)} left"
                )
    finally:
        client.close()
    return latencies, time.perf_counter() - started_all


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "files", nargs="+", type=Path, help="sensor protobuf export files"
    )
    parser.add_argument(
        "--transport", choices=("grpc", "telnet"), required=True
    )
    parser.add_argument(
        "--speed", type=float, default=1.0, help="timestamp playback multiplier"
    )
    parser.add_argument(
        "--timeout",
        type=float,
        default=5.0,
        help="per-request timeout in seconds",
    )
    parser.add_argument(
        "--emulator", help="aemu-grpc emulator name or PID (gRPC only)"
    )
    parser.add_argument("--host", default="localhost", help="Telnet host")
    parser.add_argument("--port", type=int, default=12345, help="Telnet port")
    parser.add_argument(
        "--token",
        default=os.environ.get("SENSORLOGGER_AUTH_TOKEN"),
        help="Telnet auth token (or SENSORLOGGER_AUTH_TOKEN)",
    )
    parser.add_argument(
        "--verbose",
        action="store_true",
        help="log Telnet response lines and connection details",
    )
    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    logging.basicConfig(
        level=logging.INFO if args.verbose else logging.WARNING,
        format="%(asctime)s %(levelname)s %(message)s",
    )
    if args.speed <= 0 or args.timeout <= 0:
        parser.error("--speed and --timeout must be greater than zero")
    if args.transport == "telnet" and not args.token:
        parser.error("Telnet requires --token or SENSORLOGGER_AUTH_TOKEN")
    if args.transport == "telnet" and not 1 <= args.port <= 65535:
        parser.error("--port must be between 1 and 65535")
    try:
        entries = load_entries(args.files)
        if args.transport == "grpc":
            latencies, elapsed = benchmark_grpc(
                entries, args.speed, args.timeout, args.emulator
            )
        else:
            if args.emulator:
                parser.error("--emulator applies only to gRPC")
            latencies, elapsed = benchmark_telnet(
                entries,
                args.speed,
                args.host,
                args.port,
                args.token,
                args.timeout,
            )
    except (ReplayError, BenchmarkError, OSError) as exc:
        print(f"benchmark_sensor_replay: {exc}", file=sys.stderr)
        return 1

    average_ms = sum(latencies) / len(latencies) * 1000
    print(f"Transport: {args.transport}")
    print(f"Entries acknowledged: {len(latencies)}/{len(entries)}")
    print(f"Average response time: {average_ms:.3f} ms/entry")
    print(f"Total elapsed time: {elapsed:.3f} s")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
