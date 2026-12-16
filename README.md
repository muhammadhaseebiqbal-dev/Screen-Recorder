# Screen Recorder (Web Edition)

A clean, privacy-focused **React + TypeScript + Vite** Screen Recorder web application featuring a pure white & coral-red (`#F04E3E`) interface with Material 3 Expressive segmented cards, Dark Mode, Dynamic Colors, and 12-language localization (including RTL).

## Features

- **Screen & Workspace Recording**: Powered by `MediaDevices.getDisplayMedia` and `MediaRecorder` with optional Workspace Canvas fallback when display capture is unavailable.
- **Audio Mixing**: Captures and mixes microphone input (with live mute/unmute) and system/tab audio via the Web Audio API.
- **4 Quick-Action Controls**: Instant top-bar shortcuts for **Floating Bar**, **Screenshot** (saved as PNG), **Brush** (on-screen annotations), and **Camera** (floating webcam overlay).
- **4-Tab Navigation**:
  - **Video**: Local recordings library stored in IndexedDB with thumbnails, duration, file size, inline player, rename, share/download, and delete.
  - **Image**: Captured PNG screenshots gallery with full preview, download, and delete.
  - **Tools**: Quick-launch studio for screenshot capture, drawing canvas, floating camera, countdown, and touch indicator toggles.
  - **Settings**: Comprehensive configuration for Appearance (Light/Dark/System, Dynamic Colors, 12 languages), Video (Quality, FPS, Bitrate, Encoder H.264/HEVC/AV1, Orientation), Audio, Floating Controls (Horizontal & Radial orbital styles), Lock Screen auto-pause, Storage folder selection, and About screen.
- **Interactive Overlays**:
  - **Countdown Timer**: Circular SVG progress ring with Skip and Cancel buttons.
  - **Floating Bar**: Draggable Horizontal pill or Radial orbital bubble with edge snapping, auto-dim, and drag-to-dismiss target.
  - **Drawing Canvas**: Pen, Arrow, Rectangle, Circle, Eraser, 5 stroke widths, 10-color palette, Undo/Redo/Clear, and Touch-Through mode.
  - **Floating Camera**: Draggable, continuously resizable webcam preview with quadrant-aware controls and front/back toggle.

## Development

```bash
npm install
npm run dev
```

Build for production:

```bash
npm run build
```
