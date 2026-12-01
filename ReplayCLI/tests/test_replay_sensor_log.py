import io
import sys
import tempfile
import time
import unittest
from contextlib import redirect_stderr
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

# Allow this file to run directly from ReplayCLI/tests as well as via unittest
# discovery from the repository root.
PROJECT_ROOT = Path(__file__).resolve().parents[2]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from google.protobuf.empty_pb2 import Empty
from ReplayCLI.proto import sensor_log_pb2
from ReplayCLI.replay_sensor_log import (
    Entry,
    ReplayError,
    build_sensor_request,
    decode_stream,
    load_entries,
    replay,
)


class FakeSensorValue:
    ACCELERATION = 0
    GYROSCOPE = 1
    MAGNETIC_FIELD = 2

    def __init__(self, target):
        self.target = target
        self.value = SimpleNamespace(data=[])


FAKE_CONTROLLER_PB2 = SimpleNamespace(SensorValue=FakeSensorValue)


def wrapped_log(records):
    log_file = sensor_log_pb2.SensorLogFile()
    log_file.header.schema_version = 1
    sensor = next(
        (sensor for kind, sensor, _, _ in records if kind == "entry"), 0
    )
    log_file.header.sensor = sensor
    for kind, sensor, values, timestamp in records:
        if kind == "header":
            log_file.header.schema_version = 1
            continue
        record = log_file.entries.add()
        record.values.extend(values)
        record.timestamp = timestamp
    return log_file.SerializeToString()


class DecodeTests(unittest.TestCase):
    def test_decodes_wrapped_records_for_all_streamed_sensors(self):
        for sensor in (1, 2, 3):
            data = wrapped_log(
                [
                    ("header", sensor, (), 0),
                    ("entry", sensor, (1.25, -2.0, 3.5), 100),
                    ("entry", sensor, (4.0, 5.0, 6.0), 200),
                ]
            )
            with self.subTest(sensor=sensor):
                self.assertEqual(
                    decode_stream(io.BytesIO(data), "memory"),
                    [
                        Entry(sensor, (1.25, -2.0, 3.5), 100),
                        Entry(sensor, (4.0, 5.0, 6.0), 200),
                    ],
                )

    def test_rejects_empty_malformed_and_unknown_sensor_logs(self):
        unsupported = wrapped_log([("entry", 0, (1.0, 2.0, 3.0), 100)])
        for data in (b"", b"\x0a\x05\x0a", unsupported):
            with self.subTest(data=data), self.assertRaises(ReplayError):
                decode_stream(io.BytesIO(data), "broken")

    def test_rejects_missing_header_unsupported_header_and_empty_entries(self):
        missing_header = sensor_log_pb2.SensorLogFile().SerializeToString()
        bad_sensor = sensor_log_pb2.SensorLogFile()
        bad_sensor.header.sensor = 99
        bad_sensor.entries.add(values=(1.0, 2.0, 3.0), timestamp=1)
        empty_entries = sensor_log_pb2.SensorLogFile()
        empty_entries.header.sensor = 1
        for data in (
            missing_header,
            bad_sensor.SerializeToString(),
            empty_entries.SerializeToString(),
        ):
            with self.subTest(data=data), self.assertRaises(ReplayError):
                decode_stream(io.BytesIO(data), "invalid")

    def test_rejects_invalid_entry_axes(self):
        for values in (
            (1.0, 2.0),
            (1.0, 2.0, 3.0, 4.0),
            (1.0, float("inf"), 3.0),
        ):
            data = wrapped_log([("entry", 1, values, 10)])
            with self.subTest(values=values), self.assertRaises(ReplayError):
                decode_stream(io.BytesIO(data), "invalid-axis")

    def test_load_entries_merges_sensor_files_by_timestamp(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            acceleration = Path(temp_dir) / "acceleration.pb"
            gyroscope = Path(temp_dir) / "gyroscope.pb"
            acceleration.write_bytes(
                wrapped_log(
                    [
                        ("entry", 1, (1.0, 2.0, 3.0), 30),
                        ("entry", 1, (4.0, 5.0, 6.0), 10),
                    ]
                )
            )
            gyroscope.write_bytes(
                wrapped_log(
                    [
                        ("entry", 2, (7.0, 8.0, 9.0), 20),
                    ]
                )
            )
            self.assertEqual(
                [
                    entry.timestamp
                    for entry in load_entries([acceleration, gyroscope])
                ],
                [10, 20, 30],
            )

    def test_generated_schema_keeps_sensor_in_header_only(self):
        self.assertIsNotNone(
            sensor_log_pb2.SensorLogHeader.DESCRIPTOR.fields_by_name.get(
                "sensor"
            )
        )
        self.assertNotIn(
            "sensor", sensor_log_pb2.SensorLogEntry.DESCRIPTOR.fields_by_name
        )
        self.assertIn(
            "entries", sensor_log_pb2.SensorLogFile.DESCRIPTOR.fields_by_name
        )


class SensorRequestTests(unittest.TestCase):
    def test_maps_sensor_types_and_float_values(self):
        expected_targets = {
            1: FakeSensorValue.ACCELERATION,
            2: FakeSensorValue.GYROSCOPE,
            3: FakeSensorValue.MAGNETIC_FIELD,
        }
        for sensor, target in expected_targets.items():
            with self.subTest(sensor=sensor):
                request = build_sensor_request(
                    Entry(sensor, (1, 2.5, -3), 10), FAKE_CONTROLLER_PB2
                )
                self.assertEqual(request.target, target)
                self.assertEqual(list(request.value.data), [1.0, 2.5, -3.0])

    def test_rejects_non_three_axis_or_non_finite_values(self):
        for values in (
            (1.0, 2.0),
            (1.0, 2.0, 3.0, 4.0),
            (1.0, float("nan"), 3.0),
        ):
            with self.subTest(values=values), self.assertRaises(ReplayError):
                build_sensor_request(Entry(1, values, 10), FAKE_CONTROLLER_PB2)


class FakeRpcError(Exception):
    def __init__(self, code="UNAVAILABLE", details="emulator unavailable"):
        super().__init__(details)
        self._code = SimpleNamespace(name=code)
        self._details = details

    def code(self):
        return self._code

    def details(self):
        return self._details


class FakeChannel:
    def __init__(self):
        self.closed = False

    def close(self):
        self.closed = True


class FakeStub:
    def __init__(self, fail_status=False, fail_after=None):
        self.status_calls = []
        self.sensor_calls = []
        self.call_times = []
        self.fail_status = fail_status
        self.fail_after = fail_after

    def getStatus(self, request, timeout):
        self.status_calls.append((request, timeout))
        if self.fail_status:
            raise FakeRpcError("UNAVAILABLE", "gRPC endpoint is unreachable")
        return SimpleNamespace()

    def setSensor(self, request, timeout):
        if (
            self.fail_after is not None
            and len(self.sensor_calls) >= self.fail_after
        ):
            raise FakeRpcError("DEADLINE_EXCEEDED", "sensor RPC timed out")
        self.sensor_calls.append((request, timeout))
        self.call_times.append(time.monotonic())
        return None


class FakeEmulator:
    def __init__(self, serial="emulator-5554", pid=1234):
        self.serial = serial
        self.process_id = pid
        self.channel = FakeChannel()
        self.channel_arguments = None

    def name(self):
        return self.serial

    def pid(self):
        return self.process_id

    def get_grpc_channel(self, arguments):
        self.channel_arguments = arguments
        return self.channel


class FakeDiscovery:
    emulators_found = []

    def emulators(self):
        return set(self.emulators_found)


class ReplayTests(unittest.TestCase):
    def test_emulator_selection_requires_explicit_choice_when_ambiguous(self):
        from ReplayCLI.replay_sensor_log import _select_emulator

        first = FakeEmulator("emulator-5554", 111)
        second = FakeEmulator("emulator-5556", 222)
        FakeDiscovery.emulators_found = [first, second]
        with self.assertRaisesRegex(ReplayError, "Multiple emulators"):
            _select_emulator(FakeDiscovery(), None)
        self.assertIs(_select_emulator(FakeDiscovery(), "222"), second)
        self.assertIs(_select_emulator(FakeDiscovery(), "emulator-5554"), first)

    def test_checks_status_then_replays_chronological_typed_requests(self):
        stub = FakeStub()
        emulator = FakeEmulator()
        FakeDiscovery.emulators_found = [emulator]
        fake_grpc = SimpleNamespace(
            RpcError=FakeRpcError,
        )
        with patch(
            "ReplayCLI.replay_sensor_log._load_aemu_components",
            return_value=(
                fake_grpc,
                FakeDiscovery,
                FAKE_CONTROLLER_PB2,
                lambda _: stub,
            ),
        ), redirect_stderr(io.StringIO()) as progress_output:
            count = replay(
                [
                    Entry(2, (4.0, 5.0, 6.0), 2_000_000_000),
                    Entry(1, (1.0, 2.0, 3.0), 1_000_000_000),
                ],
                speed=1_000_000_000,
                timeout=1.5,
            )

        self.assertEqual(count, 2)
        self.assertEqual(len(stub.status_calls), 1)
        self.assertIsInstance(stub.status_calls[0][0], Empty)
        self.assertEqual(stub.status_calls[0][1], 1.5)
        self.assertEqual([call[0].target for call in stub.sensor_calls], [0, 1])
        self.assertEqual([call[1] for call in stub.sensor_calls], [1.5, 1.5])
        self.assertIn("Actual replay time", progress_output.getvalue())
        self.assertIn("2 sensor commands accepted", progress_output.getvalue())
        self.assertIn("0 command(s) dropped", progress_output.getvalue())
        self.assertEqual(
            emulator.channel_arguments, [("grpc.enable_retries", 0)]
        )
        self.assertTrue(emulator.channel.closed)

    def test_preserves_inter_entry_timing(self):
        stub = FakeStub()
        emulator = FakeEmulator()
        FakeDiscovery.emulators_found = [emulator]
        fake_grpc = SimpleNamespace(
            RpcError=FakeRpcError,
        )
        with patch(
            "ReplayCLI.replay_sensor_log._load_aemu_components",
            return_value=(
                fake_grpc,
                FakeDiscovery,
                FAKE_CONTROLLER_PB2,
                lambda _: stub,
            ),
        ), redirect_stderr(io.StringIO()):
            replay(
                [
                    Entry(1, (1.0, 2.0, 3.0), 1_000_000_000),
                    Entry(1, (2.0, 3.0, 4.0), 1_080_000_000),
                ],
                speed=2.0,
            )
        gap = stub.call_times[1] - stub.call_times[0]
        self.assertGreaterEqual(gap, 0.025)
        self.assertLess(gap, 0.2)
        self.assertTrue(emulator.channel.closed)

    def test_reports_preflight_and_mid_replay_rpc_failures(self):
        for stub, expected in (
            (FakeStub(fail_status=True), "status check failed: UNAVAILABLE"),
            (
                FakeStub(fail_after=1),
                "failed after 1/2 entries: DEADLINE_EXCEEDED",
            ),
        ):
            emulator = FakeEmulator()
            FakeDiscovery.emulators_found = [emulator]
            fake_grpc = SimpleNamespace(
                RpcError=FakeRpcError,
            )
            entries = [
                Entry(1, (1.0, 2.0, 3.0), 1),
                Entry(1, (2.0, 3.0, 4.0), 2),
            ]
            with patch(
                "ReplayCLI.replay_sensor_log._load_aemu_components",
                return_value=(
                    fake_grpc,
                    FakeDiscovery,
                    FAKE_CONTROLLER_PB2,
                    lambda _: stub,
                ),
            ), redirect_stderr(
                io.StringIO()
            ) as summary, self.assertRaisesRegex(
                ReplayError, expected
            ):
                replay(entries, speed=1_000_000_000)
            if stub.fail_after is not None:
                self.assertIn("1 command(s) dropped", summary.getvalue())
                self.assertIn("0 not attempted", summary.getvalue())
            self.assertTrue(emulator.channel.closed)


if __name__ == "__main__":
    unittest.main()
