import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import patch

from ReplayCLI.netsim_control import (
    NetsimControlError,
    _select_device,
    build_radio_patch,
    netsim_address,
    set_radio_states,
)


class FakeChip:
    def __init__(self, kind=0):
        self.kind = kind
        self.wifi = SimpleNamespace(state=None)
        self.bt = SimpleNamespace(
            low_energy=SimpleNamespace(state=None),
            classic=SimpleNamespace(state=None),
        )

    def CopyFrom(self, other):
        self.kind = other.kind
        self.wifi = other.wifi
        self.bt = other.bt


class FakeRepeatedChips(list):
    def add(self):
        chip = FakeChip()
        self.append(chip)
        return chip


class FakePatchRequest:
    def __init__(self):
        self.device = SimpleNamespace(name="", chips=FakeRepeatedChips())

    @staticmethod
    def SerializeToString(_request):
        return b""


class FakeModel:
    Chip = FakeChip


class FakeFrontend:
    PatchDeviceRequest = FakePatchRequest

    class ListDeviceResponse:
        @staticmethod
        def FromString(_payload):
            return SimpleNamespace(devices=[])


class FakeCommon:
    BLUETOOTH = 1
    WIFI = 2


class NetsimControlTests(unittest.TestCase):
    def test_reads_grpc_endpoint_from_netsimd_ini(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            ini = Path(temp_dir) / "netsimd.ini"
            ini.write_text("# netsim endpoint\ngrpc.port=54321\n", encoding="utf-8")
            self.assertEqual(netsim_address(ini), "localhost:54321")
            ini.write_text("grpc.port=127.0.0.1:54321\n", encoding="utf-8")
            self.assertEqual(netsim_address(ini), "127.0.0.1:54321")

    def test_rejects_missing_or_invalid_endpoint(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            ini = Path(temp_dir) / "netsimd.ini"
            with self.assertRaisesRegex(NetsimControlError, "not found"):
                netsim_address(ini)
            ini.write_text("grpc.port=bad\n", encoding="utf-8")
            with self.assertRaisesRegex(NetsimControlError, "Invalid gRPC port"):
                netsim_address(ini)

    def test_requires_device_when_netsim_has_multiple_devices(self):
        devices = [SimpleNamespace(name="emulator-5554"), SimpleNamespace(name="emulator-5556")]
        with self.assertRaisesRegex(NetsimControlError, "Multiple netsim devices"):
            _select_device(devices, None)
        self.assertIs(_select_device(devices, "emulator-5556"), devices[1])

    def test_builds_wifi_and_bluetooth_state_patch(self):
        device = SimpleNamespace(
            name="emulator-5554",
            chips=[SimpleNamespace(kind=FakeCommon.WIFI), SimpleNamespace(kind=FakeCommon.BLUETOOTH)],
        )
        request = build_radio_patch(
            device, False, True, FakeCommon, FakeFrontend, FakeModel
        )
        self.assertEqual(request.device.name, "emulator-5554")
        wifi_chip, bluetooth_chip = request.device.chips
        self.assertEqual(wifi_chip.kind, FakeCommon.WIFI)
        self.assertIs(wifi_chip.wifi.state, False)
        self.assertEqual(bluetooth_chip.kind, FakeCommon.BLUETOOTH)
        self.assertIs(bluetooth_chip.bt.low_energy.state, True)
        self.assertIs(bluetooth_chip.bt.classic.state, True)

    def test_rejects_radio_missing_from_selected_device(self):
        device = SimpleNamespace(name="emulator-5554", chips=[])
        with self.assertRaisesRegex(NetsimControlError, "no netsim Wi-Fi radio"):
            build_radio_patch(
                device, False, None, FakeCommon, FakeFrontend, FakeModel
            )

    def test_calls_list_and_patch_on_netsim_frontend(self):
        class FakeRpcError(Exception):
            pass

        class FakeChannel:
            def __init__(self):
                self.closed = False
                self.paths = []
                self.patch_request = None

            def unary_unary(self, path, **_kwargs):
                self.paths.append(path)
                if path.endswith("/ListDevice"):
                    return lambda _request, timeout: SimpleNamespace(devices=[device])

                def patch(request, timeout):
                    self.patch_request = request
                    return None

                return patch

            def close(self):
                self.closed = True

        device = SimpleNamespace(
            name="emulator-5554",
            chips=[SimpleNamespace(kind=FakeCommon.WIFI)],
        )
        channel = FakeChannel()
        fake_grpc = SimpleNamespace(
            RpcError=FakeRpcError,
            insecure_channel=lambda address, options: channel,
        )
        fake_modules = (fake_grpc, FakeCommon, FakeFrontend, FakeModel)
        with tempfile.TemporaryDirectory() as temp_dir:
            ini = Path(temp_dir) / "netsimd.ini"
            ini.write_text("grpc.port=6500\n", encoding="utf-8")
            with patch(
                "ReplayCLI.netsim_control._load_components",
                return_value=fake_modules,
            ):
                selected = set_radio_states(
                    wifi=False, device_name=device.name, ini_path=ini
                )

        self.assertEqual(selected, "emulator-5554")
        self.assertEqual(channel.paths, [
            "/netsim.frontend.FrontendService/ListDevice",
            "/netsim.frontend.FrontendService/PatchDevice",
        ])
        self.assertIs(channel.patch_request.device.chips[0].wifi.state, False)
        self.assertTrue(channel.closed)


if __name__ == "__main__":
    unittest.main()
