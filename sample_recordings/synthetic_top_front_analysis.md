# Analysis of synthetic_top_front.csv (as recorded on device)

## Metadata

| key | value |
|---|---|
| session | synthetic |
| mount | flat, top toward front |
| device | simulator |

## Data quality

- Rows: 8500 over 85.0 s (100.0 rows/s; each accelerometer or gyroscope event is one row, so the per-sensor rate is roughly half of this)
- Largest gap between rows: 10 ms; gaps > 100 ms: 0; rows with identical timestamp: 0; time going backwards: 0
- Markers: 4

## Raw sensors

| Signal | mean | std | min | max |
|---|---|---|---|---|
| accel x (m/s^2) | -0.000 | 1.003 | -3.052 | 3.054 |
| accel y (m/s^2) | -0.005 | 0.625 | -3.048 | 2.069 |
| accel z (m/s^2) | 9.807 | 0.020 | 9.727 | 9.885 |
| accel magnitude | 9.877 | 0.153 | 9.727 | 10.323 |
| gyro x (rad/s) | -0.000 | 0.002 | -0.009 | 0.007 |
| gyro y (rad/s) | 0.000 | 0.002 | -0.008 | 0.007 |
| gyro z (rad/s) | 0.000 | 0.100 | -0.306 | 0.306 |
| gyro magnitude | 0.038 | 0.093 | 0.000 | 0.306 |

## Engine output

| Signal | mean | std | min | max |
|---|---|---|---|---|
| forward accel (m/s^2) | -0.058 | 0.593 | -1.975 | 3.076 |
| lateral accel (m/s^2) | -0.010 | 0.954 | -2.975 | 3.079 |
| felt forward | 0.056 | 0.509 | -2.267 | 1.665 |
| felt lateral | 0.003 | 0.751 | -2.294 | 2.256 |
| handling confidence | 0.019 | 0.046 | 0.000 | 0.152 |

- Peak felt forward: -2.267; peak felt lateral: -2.294
- Output non-zero: 57.3% of rows; |felt| > 0.5: 24.8% of rows

## Phone-to-vehicle axis estimate (heuristic)

- Samples used: 2634
- Principal axis of straight-line horizontal acceleration is -0.1 deg from the engine's forward axis (0 = aligned with engine forward, +-90 = aligned with engine lateral).
- Axis sharpness (smaller eigenvalue / larger): 0.016 (near 0 = clear single direction; near 1 = no dominant direction)
- Sign (forward vs backward) cannot be determined from this alone; use the ACCEL/BRAKE markers below.

## Markers

Window: 4 s after each marker. Convention under test: ACCEL -> forward accel > 0, BRAKE -> < 0, LEFT -> lateral accel < 0, RIGHT -> > 0.

| Time (s) | Label | mean fwd accel | mean lat accel | peak felt F | peak felt L | sign check |
|---|---|---|---|---|---|---|
| 25.0 | ACCEL | -1.334 | -0.000 | 1.665 | 0.000 | MISMATCH (opposite sign) |
| 40.0 | BRAKE | 1.453 | -0.000 | -2.267 | 0.000 | MISMATCH (opposite sign) |
| 50.0 | LEFT | -0.270 | -2.506 | 0.330 | 2.256 | match |
| 62.0 | RIGHT | -0.177 | 2.574 | 0.219 | -2.294 | match |

## Warnings

- Marker 'ACCEL' at 25.0 s: engine sign convention does not match the real vehicle motion.
- Marker 'BRAKE' at 40.0 s: engine sign convention does not match the real vehicle motion.


---

# Analysis of synthetic_top_front.csv (replayed with CURRENT engine code)

## Metadata

| key | value |
|---|---|
| session | synthetic |
| mount | flat, top toward front |
| device | simulator |
| replayed_with_current_engine | true |

## Data quality

- Rows: 8500 over 85.0 s (100.0 rows/s; each accelerometer or gyroscope event is one row, so the per-sensor rate is roughly half of this)
- Largest gap between rows: 10 ms; gaps > 100 ms: 0; rows with identical timestamp: 0; time going backwards: 0
- Markers: 4

## Raw sensors

| Signal | mean | std | min | max |
|---|---|---|---|---|
| accel x (m/s^2) | -0.000 | 1.003 | -3.052 | 3.054 |
| accel y (m/s^2) | -0.005 | 0.625 | -3.048 | 2.069 |
| accel z (m/s^2) | 9.807 | 0.020 | 9.727 | 9.885 |
| accel magnitude | 9.877 | 0.153 | 9.727 | 10.323 |
| gyro x (rad/s) | -0.000 | 0.002 | -0.009 | 0.007 |
| gyro y (rad/s) | 0.000 | 0.002 | -0.008 | 0.007 |
| gyro z (rad/s) | 0.000 | 0.100 | -0.306 | 0.306 |
| gyro magnitude | 0.038 | 0.093 | 0.000 | 0.306 |

## Engine output

| Signal | mean | std | min | max |
|---|---|---|---|---|
| forward accel (m/s^2) | -0.058 | 0.593 | -1.975 | 3.076 |
| lateral accel (m/s^2) | -0.010 | 0.954 | -2.975 | 3.079 |
| felt forward | 0.056 | 0.509 | -2.267 | 1.665 |
| felt lateral | 0.003 | 0.751 | -2.294 | 2.256 |
| handling confidence | 0.019 | 0.046 | 0.000 | 0.152 |

- Peak felt forward: -2.267; peak felt lateral: -2.294
- Output non-zero: 57.3% of rows; |felt| > 0.5: 24.8% of rows

## Phone-to-vehicle axis estimate (heuristic)

- Samples used: 2634
- Principal axis of straight-line horizontal acceleration is -0.1 deg from the engine's forward axis (0 = aligned with engine forward, +-90 = aligned with engine lateral).
- Axis sharpness (smaller eigenvalue / larger): 0.016 (near 0 = clear single direction; near 1 = no dominant direction)
- Sign (forward vs backward) cannot be determined from this alone; use the ACCEL/BRAKE markers below.

## Markers

Window: 4 s after each marker. Convention under test: ACCEL -> forward accel > 0, BRAKE -> < 0, LEFT -> lateral accel < 0, RIGHT -> > 0.

| Time (s) | Label | mean fwd accel | mean lat accel | peak felt F | peak felt L | sign check |
|---|---|---|---|---|---|---|
| 25.0 | ACCEL | -1.334 | -0.000 | 1.665 | 0.000 | MISMATCH (opposite sign) |
| 40.0 | BRAKE | 1.453 | -0.000 | -2.267 | 0.000 | MISMATCH (opposite sign) |
| 50.0 | LEFT | -0.270 | -2.506 | 0.330 | 2.256 | match |
| 62.0 | RIGHT | -0.177 | 2.574 | 0.219 | -2.294 | match |

## Warnings

- Marker 'ACCEL' at 25.0 s: engine sign convention does not match the real vehicle motion.
- Marker 'BRAKE' at 40.0 s: engine sign convention does not match the real vehicle motion.


