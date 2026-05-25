# LLMSuite

LLMSuite is a prototype coordinator for a distributed Android training lab. The
first target device class is four Lava Play Ultra-class Android phones: 6 GB
RAM, 5000 mAh battery, stable thermals, and low-cost availability.

The project goal is to contribute distributed work toward a billion-parameter
model. The practical first version does not train the full model on phones.
Phones receive bounded adapter, evaluation, or toy training tasks; the Windows
PC backend validates and aggregates the submitted updates.

## Current Prototype

- Flask backend and dashboard for Windows PC.
- JSON-backed local state in `data/state.json`.
- Device registration and heartbeat APIs.
- Task seeding, leasing, result submission, and round aggregation.
- Simulator for four Lava Play Ultra-class clients.
- Android app scaffold for a mobile worker client with a measured CPU workload.
- Task profiles for `quick`, `medium`, and `long` runs.

## Run The Backend

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
pip install -r requirements.txt
python -m app.main
```

Open `http://127.0.0.1:5000`.

To access the backend from Android devices on the same Wi-Fi network, run the
server on `0.0.0.0` as provided and use the Windows PC LAN IP address in the
Android app settings, for example `http://192.168.1.20:5000`.

## API Slice

- `POST /api/admin/seed`
- `POST /api/devices/register`
- `POST /api/devices/heartbeat`
- `GET /api/tasks/next`
- `POST /api/tasks/<task_id>/result`
- `POST /api/tasks/<task_id>/failed`
- `POST /api/rounds/<round_id>/aggregate`
- `GET /api/metrics`

## Simulate Four Phones

With the backend running:

```powershell
python scripts/run_client_simulator.py --devices 4
```

## Android App

The Android project lives in `android/LlmSuiteWorker`. It is a starter client:

- stores a backend URL and auth token;
- registers as a Lava Play Ultra-class worker;
- sends a heartbeat;
- requests a task;
- runs a small deterministic CPU training simulation;
- submits a measured numeric update with elapsed time, samples/second, loss,
  battery percentage, and thermal status.

This measured workload is intentionally dependency-free. It is not yet a real
LLM adapter task, but it gives the four-device lab a repeatable benchmark for
runtime, thermal behavior, battery drain, network reachability, and backend
aggregation.

Seeded tasks rotate through these profiles:

- `quick`: 30 seconds
- `medium`: 2 minutes
- `long`: 5 minutes

The Android app caps any assigned measured run at 10 minutes to avoid accidental
long-running tests during early lab work.

## Android Test Flow

1. Keep the Flask backend running on the Windows PC.
2. Use the PC LAN IP in the app, for example `http://192.168.1.20:5000`.
3. Tap `Register Device`.
4. Tap `Send Heartbeat`.
5. Tap `Request Task`.
6. Tap `Run Measured Task + Submit`.
7. Open the dashboard and check `Recent Results`.

The next Android step is replacing the measured CPU simulation with a real
bounded training or evaluation job using TensorFlow Lite, ONNX Runtime Mobile,
or another measured runtime.
