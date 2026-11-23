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

