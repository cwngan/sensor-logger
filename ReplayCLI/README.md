# ReplayCLI

Replay one or more SensorLogger exports to a locally running Android Emulator.
ReplayCLI uses `aemu-grpc` to discover the emulator and configure the authenticated
gRPC connection from the emulator's discovery metadata.

Install the dependencies:

```bash
python3 -m pip install -r requirements.txt
```

`aemu-grpc` is currently maintained in the Android Emulator source tree and is
not published on PyPI. Install it from an AOSP checkout containing
`platform/external/qemu`:

```bash
python3 -m pip install /path/to/qemu/android/android-grpc/python/aemu-grpc
```

Start the emulator with its gRPC endpoint enabled:

```bash
emulator @Your_AVD_Name
```

Then replay the exported sensor logs:

```bash
python3 replay_sensor_log.py --speed 1.0 acceleration.bin gyroscope.bin magnetic_field.bin
```

If more than one emulator is running, select one by its ADB serial (for example
`emulator-5554`) or process ID with `--emulator`.

The progress bar reports entries sent, entries remaining, elapsed time, and
estimated time remaining. `--timeout` sets the deadline for each gRPC call.
The endpoint uses local plaintext transport; keep it bound to host loopback.

## Compare Telnet and gRPC response time

The benchmark reuses the same protobuf decoder, timestamp ordering, and
timestamp-based pacing for either transport. It reports average per-entry
response time and total elapsed time. gRPC response time measures each
`setSensor` RPC; Telnet response time measures sending one `sensor set`
command and receiving its `OK` response. Run the two transports separately
against the same export files and emulator configuration:

```bash
python3 benchmark_sensor_replay.py --transport grpc acceleration.bin gyroscope.bin
SENSORLOGGER_AUTH_TOKEN=your-token python3 benchmark_sensor_replay.py --transport telnet acceleration.bin gyroscope.bin
```

Telnet can also take `--host`, `--port`, and `--token`; gRPC can take
`--emulator`. Both support `--speed` and `--timeout`.

## Toggle emulator radios

Use the netsim frontend to enable or disable a device's virtual radios. The
default netsim endpoint is read from `$TMPDIR/netsimd.ini`; the CLI also checks
the standard `$TMPDIR/netsim.ini` location. You can pass a specific file with
`--netsim-ini`.

```bash
python3 replay_sensor_log.py --wifi off --device emulator-5554
python3 replay_sensor_log.py --bluetooth on --device emulator-5554
python3 replay_sensor_log.py --wifi on --bluetooth off --device emulator-5554
```

If only one netsim device is connected, `--device` can be omitted. If multiple
devices are connected, specify the exact device name. Bluetooth controls both
the Bluetooth LE and Classic radios together. The radio controls are mutually
exclusive with sensor log replay.

