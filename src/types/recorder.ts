export type VideoQuality = 'max' | '4k' | '2k' | '1080p' | '720p' | '480p' | '360p' | '240p';
export type VideoEncoder = 'h264' | 'hevc' | 'av1';
export type VideoOrientation = 'auto' | 'portrait' | 'landscape';
export type ThemeMode = 'system' | 'light' | 'dark';
export type OverlayStyle = 'horizontal' | 'radial';
export type PrivilegedBackend = 'shizuku' | 'dhizuku' | 'root';
export type DrawTool = 'PEN' | 'ARROW' | 'RECTANGLE' | 'CIRCLE' | 'ERASER';

export type OverlayMode = 'IDLE_READY' | 'COUNTDOWN' | 'STARTING' | 'RECORDING' | 'PAUSED';

export interface RecorderConfig {
  micEnabled: boolean;
  systemAudioEnabled: boolean;
  videoQuality: VideoQuality;
  videoFps: number;
  videoBitrate: number; // 0 = auto
  videoEncoder: VideoEncoder;
  videoOrientation: VideoOrientation;
  customStorageName: string | null;
  themeMode: ThemeMode;
  dynamicColorsEnabled: boolean;
  appLanguage: string;
  useFrontCamera: boolean;
  countdownSeconds: number; // 0, 3, 5, 10
  recordingOverlayEnabled: boolean;
  alwaysShowFloatingBar: boolean;
  overlayStyle: OverlayStyle;
  overlayShowPause: boolean;
  overlayShowStop: boolean;
  overlayShowMute: boolean;
  overlayShowCamera: boolean;
  overlayShowDraw: boolean;
  pauseOnScreenOff: boolean;
  privilegedBackend: PrivilegedBackend;
  shizukuShowTouches: boolean;
  shizukuDirectRecording: boolean;
  shizukuHideSystemBars: boolean;
  shizukuEnhancedAudio: boolean;
}

export interface VideoFile {
  id: string;
  name: string;
  duration: number; // milliseconds
  size: number; // bytes
  dateAdded: number; // unix seconds
  qualityFps: string | null;
  mimeType: string;
  thumbnailDataUrl?: string | null;
}

export interface ScreenshotFile {
  id: string;
  name: string;
  width: number;
  height: number;
  size: number; // bytes
  dateAdded: number; // unix seconds
  dataUrl: string;
}

export type MainTab = 'video' | 'image' | 'tools' | 'settings';

export interface DrawPoint {
  x: number;
  y: number;
}

export type DrawAction =
  | {
      type: 'FREEHAND';
      points: DrawPoint[];
      color: string;
      strokeWidth: number;
      isEraser: boolean;
    }
  | {
      type: 'ARROW';
      startX: number;
      startY: number;
      endX: number;
      endY: number;
      color: string;
      strokeWidth: number;
    }
  | {
      type: 'RECTANGLE';
      left: number;
      top: number;
      right: number;
      bottom: number;
      color: string;
      strokeWidth: number;
    }
  | {
      type: 'CIRCLE';
      centerX: number;
      centerY: number;
      radius: number;
      color: string;
      strokeWidth: number;
    };

export const DRAW_PALETTE: { id: string; hex: string; name: string }[] = [
  { id: 'red', hex: '#F44336', name: 'Red' },
  { id: 'pink', hex: '#E91E63', name: 'Pink' },
  { id: 'orange', hex: '#FF9800', name: 'Orange' },
  { id: 'yellow', hex: '#FFEB3B', name: 'Yellow' },
  { id: 'green', hex: '#4CAF50', name: 'Green' },
  { id: 'cyan', hex: '#00BCD4', name: 'Cyan' },
  { id: 'blue', hex: '#2196F3', name: 'Blue' },
  { id: 'purple', hex: '#9C27B0', name: 'Purple' },
  { id: 'white', hex: '#FFFFFF', name: 'White' },
  { id: 'black', hex: '#212121', name: 'Black' },
];

export const STROKE_SIZES = [4, 8, 16, 26, 40] as const;
