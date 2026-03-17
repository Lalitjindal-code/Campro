# Campro 📸

A high-performance, professional-grade Android camera application built for manual control and high-quality video recording.

[![Platform](https://img.shields.io/badge/platform-Android-green.svg)](https://www.android.com)
[![Kotlin](https://img.shields.io/badge/language-Kotlin-blue.svg)](https://kotlinlang.org)
[![License](https://img.shields.io/badge/license-MIT-lightgrey.svg)](LICENSE)

## 🚀 Overview
Campro is designed for creators who need full manual control over their camera hardware. It bypasses high-level abstractions like CameraX to provide direct access to the **Camera2 API**, utilizing **OpenGL ES** for real-time frame processing and **MediaCodec** for hardware-accelerated encoding.

---

## ✨ Key Features

### 🎛️ Pro Manual Controls
- **Manual Exposure**: Direct control over ISO and Shutter Speed (up to 1s).
- **Manual Focus**: Precise diopter control with infinity focus support.
- **White Balance**: Manual Kelvin adjustment (2000K - 10000K) + presets.
- **Exposure Compensation**: Fine-tune brightness in auto modes.
- **FPS Selection**: Support for 24, 30, and 60 FPS recording.

### 🎥 Video Recording Pipeline
- **4K Ultra HD**: High-resolution recording where supported by hardware.
- **Hardware Acceleration**: Zero-copy pipeline using OpenGL ES and MediaCodec.
- **Video Stabilization**: Digital (EIS) and Optical (OIS) stabilization toggles.
- **Audio Sync**: Perfect AV sync using monotonic hardware timestamps.
- **Real-time Processing**: Frame distribution via GL for zero-latency preview and recording.

---

## 🏗️ Architecture

Campro follows a modular clean architecture:

```mermaid
graph TD
    A[UI Layer: CameraFragment] -->|Orchestrates| B[Pipeline Layer: CameraPipeline]
    B -->|Direct Control| C[Camera Layer: Camera2]
    B -->|Frame Flow| D[Processing Layer: OpenGL ES]
    D -->|Zero-Copy| E[Encoding Layer: MediaCodec]
    D -->|Render| F[Preview Surface]
    E -->|Muxing| G[MediaMuxer -> MP4]
```

### Core Components
- **Camera Layer**: Manual request building and device capability detection.
- **GlRenderer**: Dedicated GL thread for distributing OES textures to multiple targets.
- **Encoding Engine**: Asynchronous MediaCodec handling for H.264 video and AAC audio.

---

## 🛠️ Tech Stack
- **Language**: Kotlin
- **API**: Camera2 API (Manual Control)
- **Graphics**: OpenGL ES 2.0 / EGL 1.4
- **Encoding**: MediaCodec (Asynchronous Mode)
- **Audio**: AudioRecord API
- **UI**: ViewBinding + Custom Material Design

---

## 📥 Installation

1. Clone the repository:
   ```bash
   git clone https://github.com/Lalitjindal-code/Campro.git
   ```
2. Open the project in **Android Studio Hedgehog** or newer.
3. Connect a physical Android device (minSDK 24).
4. Build and Run.

---

## 📋 Roadmap
- [x] Manual Camera2 Controls
- [x] OpenGL ES Frame Distribution
- [x] MediaCodec Video Recording
- [ ] TensorFLow Lite AI Filter Layer
- [ ] Histogram & Focus Peaking
- [ ] RAW Image Capture

---

## 📄 License
This project is licensed under the MIT License - see the LICENSE file for details.
