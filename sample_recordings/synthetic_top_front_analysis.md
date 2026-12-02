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
| forward accel (m/s^2) | -0.007 | 0.623 | -3.047 | 2.057 |
| lateral accel (m/s^2) | 0.006 | 1.000 | -3.030 | 3.075 |
| felt forward | -0.004 | 0.506 | -1.750 | 2.289 |
| felt lateral | -0.002 | 0.770 | -2.300 | 2.281 |
| handling confidence | 0.019 | 0.046 | 0.000 | 0.152 |

- Peak felt forward: 2.289; peak felt lateral: -2.300
- Output non-zero: 21.6% of rows; |felt| > 0.5: 20.4% of rows

## Sensor convention self-check (gyro sign vs gravity)

Not enough hand rotation in this recording (0 qualifying rows; need >= 100 rows with tilting rotation > 0.3 rad/s while the accelerometer reads about 1 g). Next time, tilt/rotate the phone slowly by hand through about 90 degrees for ~10 s before mounting it.

## Phone-to-vehicle axis estimate (heuristic)

- Samples used: 671
- Principal axis of straight-line horizontal acceleration is 0.0 deg from the engine's forward axis (0 = aligned with engine forward, +-90 = aligned with engine lateral).
- Axis sharpness (smaller eigenvalue / larger): 0.001 (near 0 = clear single direction; near 1 = no dominant direction)
- Sign (forward vs backward) cannot be determined from this alone; use the ACCEL/BRAKE markers below.

## Markers

Window: 4 s after each marker. Convention under test: ACCEL -> forward accel > 0, BRAKE -> < 0, LEFT -> lateral accel < 0, RIGHT -> > 0.

| Time (s) | Label | mean fwd accel | mean lat accel | peak felt F | peak felt L | sign check |
|---|---|---|---|---|---|---|
| 25.0 | ACCEL | 1.680 | 0.007 | -1.750 | 0.000 | match |
| 40.0 | BRAKE | -1.786 | 0.004 | 2.289 | 0.000 | match |
| 50.0 | LEFT | -0.004 | -2.600 | 0.000 | 2.281 | match |
| 62.0 | RIGHT | -0.001 | 2.648 | 0.000 | -2.300 | match |

## Warnings

None.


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
| forward accel (m/s^2) | -0.007 | 0.623 | -3.047 | 2.057 |
| lateral accel (m/s^2) | 0.006 | 1.000 | -3.030 | 3.075 |
| felt forward | -0.004 | 0.506 | -1.750 | 2.289 |
| felt lateral | -0.002 | 0.770 | -2.300 | 2.281 |
| handling confidence | 0.019 | 0.046 | 0.000 | 0.152 |

- Peak felt forward: 2.289; peak felt lateral: -2.300
- Output non-zero: 21.6% of rows; |felt| > 0.5: 20.4% of rows

## Sensor convention self-check (gyro sign vs gravity)

Not enough hand rotation in this recording (0 qualifying rows; need >= 100 rows with tilting rotation > 0.3 rad/s while the accelerometer reads about 1 g). Next time, tilt/rotate the phone slowly by hand through about 90 degrees for ~10 s before mounting it.

## Phone-to-vehicle axis estimate (heuristic)

- Samples used: 671
- Principal axis of straight-line horizontal acceleration is 0.0 deg from the engine's forward axis (0 = aligned with engine forward, +-90 = aligned with engine lateral).
- Axis sharpness (smaller eigenvalue / larger): 0.001 (near 0 = clear single direction; near 1 = no dominant direction)
- Sign (forward vs backward) cannot be determined from this alone; use the ACCEL/BRAKE markers below.

## Markers

Window: 4 s after each marker. Convention under test: ACCEL -> forward accel > 0, BRAKE -> < 0, LEFT -> lateral accel < 0, RIGHT -> > 0.

| Time (s) | Label | mean fwd accel | mean lat accel | peak felt F | peak felt L | sign check |
|---|---|---|---|---|---|---|
| 25.0 | ACCEL | 1.680 | 0.007 | -1.750 | 0.000 | match |
| 40.0 | BRAKE | -1.786 | 0.004 | 2.289 | 0.000 | match |
| 50.0 | LEFT | -0.004 | -2.600 | 0.000 | 2.281 | match |
| 62.0 | RIGHT | -0.001 | 2.648 | 0.000 | -2.300 | match |

## Warnings

None.


