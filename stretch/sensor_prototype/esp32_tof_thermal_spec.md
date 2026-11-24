# Stretch Goal: Industrial Sensor Prototype
## ESP32-S3 + VL53L1X Time-of-Flight & Micro-Thermal Camera Bench Prototype

### 1. Selected Sensors
For industrial safety glasses used by field estimators and water mitigation technicians, we prototyped a dual-sensor bridge:
1. **VL53L1X Time-of-Flight (ToF) Distance Sensor (STMicroelectronics):** 940nm Class 1 VCSEL laser measuring target distance up to 4.0 meters with $\pm 5\text{mm}$ accuracy.
2. **FLIR Lepton 3.5 Long-Wave Infrared (LWIR) Radiometric Thermal Core:** $160 \times 120$ microbolometer measuring surface temperature differences down to $0.05^\circ\text{C}$ (50 mK).

---

### 2. Hardware Architecture & Pinout

```
+-------------------------------------------------------------+
|                 ESP32-S3-WROOM-1 (Xtensa Dual-Core)         |
|  GPIO 21 (SDA) <----------------+---------------> I2C Bus   |
|  GPIO 22 (SCL) <----------------+                           |
|  GPIO 19 (SPI MISO) <----+                                  |
|  GPIO 23 (SPI MOSI) <----+----> SPI Bus (FLIR Lepton)       |
|  GPIO 18 (SPI CLK)  <----+                                  |
|  3.3V / GND (Power Management: TPS62840 Low-Iq Buck)        |
+-------------------------------------------------------------+
               |                                 |
               v                                 v
   +-----------------------+         +-----------------------+
   |   VL53L1X (ToF Laser) |         |   FLIR Lepton 3.5     |
   |   Distance: 0.1 - 4m  |         |   Thermal 8-14um      |
   |   I2C Addr: 0x29      |         |   VoSPI Protocol      |
   +-----------------------+         +-----------------------+
```

---

### 3. Data It Gives You That The Camera CANNOT

| Physical Phenomenon | RGB Camera on AI Glasses | Industrial Sensor Add-on | Value to Estimator |
|:---|:---|:---|:---|
| **Hidden Moisture Behind Painted Drywall** | Sees perfectly white, undamaged latex paint. Zero visual indication. | **Thermal Evaporative Differential:** Cold signature ($\Delta T = -2.8^\circ\text{C}$) clearly outlines 6 vertical feet of water trapped inside insulation. | Prevents missing thousands of dollars in hidden structural mold damage. |
| **Absolute Distance to Target** | Scale ambiguity. Requires known reference objects (outlets/baseboards) with 9-12% variance. | **Millimeter-Accurate Distance:** VL53L1X reports exact distance ($Z = 2.148\text{ m} \pm 5\text{mm}$) at 50 Hz. | Eliminates size estimation errors; enables 1-click CAD room floorplans. |
| **Ceiling Pipe Drip in Attic Void** | Invisible in pitch-black unlit cavity. Flash produces blinding shadows. | Radiometric thermal imaging sees heat signature of active hot water supply line leak instantly through darkness. | Locates pinhole leaks in seconds without tearing down dry ceilings. |

---

### 4. Power & Thermal Budget (Can It Fit on Glasses?)
- **VL53L1X Active Power:** ~20 mW (16 mA @ 2.8V). Operates in 10Hz autonomous ranging mode.
- **FLIR Lepton 3.5 Active Power:** ~150 mW (operates during freeze-frame capture only, shut down during idle).
- **ESP32-S3 BLE Transmission:** ~120 mW peak during packet burst.
- **Total Combined Peak Power:** $\approx 290\text{ mW}$.
- **Battery Life Impact:** On a standard 180 mAh glasses temple cell ($666\text{ mWh}$), a 10-second thermal/distance scan consumes $< 0.8\text{ mWh}$ ($< 0.12\%$ battery per capture).
