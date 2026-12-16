import {
  RecorderConfig,
  VideoEncoder,
  VideoQuality,
} from '../types/recorder';

const STORAGE_KEY = 'recorder_prefs_v1';

export const DEFAULT_CONFIG: RecorderConfig = {
  micEnabled: true,
  systemAudioEnabled: true,
  videoQuality: 'max',
  videoFps: 60,
  videoBitrate: 0,
  videoEncoder: 'h264',
  videoOrientation: 'auto',
  customStorageName: null,
  themeMode: 'light',
  dynamicColorsEnabled: false,
  appLanguage: 'auto',
  useFrontCamera: true,
  countdownSeconds: 3,
  recordingOverlayEnabled: true,
  alwaysShowFloatingBar: false,
  overlayStyle: 'horizontal',
  overlayShowPause: true,
  overlayShowStop: true,
  overlayShowMute: true,
  overlayShowCamera: true,
  overlayShowDraw: true,
  pauseOnScreenOff: false,
  privilegedBackend: 'shizuku',
  shizukuShowTouches: true,
  shizukuDirectRecording: true,
  shizukuHideSystemBars: false,
  shizukuEnhancedAudio: true,
};

export function loadConfig(): RecorderConfig {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (!raw) return { ...DEFAULT_CONFIG };
    const parsed = JSON.parse(raw) as Partial<RecorderConfig>;
    return normalizeConfig({ ...DEFAULT_CONFIG, ...parsed });
  } catch {
    return { ...DEFAULT_CONFIG };
  }
}

export function saveConfig(config: RecorderConfig): void {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify(config));
  } catch {
    // Ignore storage quota errors
  }
}

export function getMaxSupportedResolution(): { width: number; height: number } {
  const dpr = window.devicePixelRatio || 1;
  let w = Math.round(window.screen.width * dpr);
  let h = Math.round(window.screen.height * dpr);
  if (w < 640 || h < 480) {
    w = 1920;
    h = 1080;
  }
  if (w % 2 !== 0) w--;
  if (h % 2 !== 0) h--;
  return { width: w, height: h };
}

export function getScaledResolution(config: RecorderConfig): { width: number; height: number } {
  const maxRes = getMaxSupportedResolution();
  const physicalWidth = maxRes.width;
  const physicalHeight = maxRes.height;

  const targetShortSide = (() => {
    switch (config.videoQuality) {
      case '4k': return 2160;
      case '2k': return 1440;
      case '1080p': return 1080;
      case '720p': return 720;
      case '480p': return 480;
      case '360p': return 360;
      case '240p': return 240;
      default: return -1;
    }
  })();

  let baseWidth = physicalWidth;
  let baseHeight = physicalHeight;

  if (targetShortSide > 0) {
    const physicalShortSide = Math.min(physicalWidth, physicalHeight);
    if (targetShortSide < physicalShortSide) {
      const scaleRatio = targetShortSide / physicalShortSide;
      baseWidth = Math.round(physicalWidth * scaleRatio);
      baseHeight = Math.round(physicalHeight * scaleRatio);
    }
  }

  let finalWidth = baseWidth;
  let finalHeight = baseHeight;

  if (config.videoOrientation === 'portrait') {
    if (finalWidth > finalHeight) {
      finalWidth = baseHeight;
      finalHeight = baseWidth;
    }
  } else if (config.videoOrientation === 'landscape') {
    if (finalWidth < finalHeight) {
      finalWidth = baseHeight;
      finalHeight = baseWidth;
    }
  }

  if (finalWidth % 2 !== 0) finalWidth--;
  if (finalHeight % 2 !== 0) finalHeight--;

  return { width: finalWidth, height: finalHeight };
}

export function getAvailableQualityOptions(): VideoQuality[] {
  const maxRes = getMaxSupportedResolution();
  const minSide = Math.min(maxRes.width, maxRes.height);
  const list: VideoQuality[] = ['max'];
  if (minSide > 2160) list.push('4k');
  if (minSide > 1440) list.push('2k');
  if (minSide > 1080) list.push('1080p');
  if (minSide > 720) list.push('720p');
  if (minSide > 480) list.push('480p');
  if (minSide > 360) list.push('360p');
  list.push('240p');
  return list;
}

export function getMaxQualityLabelShort(): string {
  const maxRes = getMaxSupportedResolution();
  const minSide = Math.min(maxRes.width, maxRes.height);
  if (minSide >= 2160) return '4K';
  if (minSide >= 1440) return '2K';
  if (minSide >= 1080) return '1080p';
  if (minSide >= 720) return '720p';
  if (minSide >= 480) return '480p';
  if (minSide >= 360) return '360p';
  return '240p';
}

export function getAvailableFpsOptions(): number[] {
  return [120, 90, 60, 30, 24, 15];
}

export function getAutoVideoBitrate(config: RecorderConfig): number {
  const res = getScaledResolution(config);
  const pixels = res.width * res.height;
  if (pixels >= 3840 * 2160) return 24_000_000;
  if (pixels >= 2560 * 1440) return 16_000_000;
  if (pixels >= 1920 * 1080) return 12_000_000;
  if (pixels >= 1280 * 720) return 8_000_000;
  if (pixels >= 854 * 480) return 5_000_000;
  if (pixels >= 640 * 360) return 2_500_000;
  return 1_500_000;
}

export function getOptimalVideoBitrate(config: RecorderConfig): number {
  return config.videoBitrate > 0 ? config.videoBitrate : getAutoVideoBitrate(config);
}

export function isEncoderSupported(encoder: VideoEncoder): boolean {
  if (typeof MediaRecorder === 'undefined' || !MediaRecorder.isTypeSupported) {
    return encoder === 'h264';
  }
  switch (encoder) {
    case 'h264':
      return true;
    case 'hevc':
      return (
        MediaRecorder.isTypeSupported('video/mp4;codecs=hvc1') ||
        MediaRecorder.isTypeSupported('video/mp4;codecs=hev1') ||
        MediaRecorder.isTypeSupported('video/webm;codecs=h265')
      );
    case 'av1':
      return (
        MediaRecorder.isTypeSupported('video/webm;codecs=av01') ||
        MediaRecorder.isTypeSupported('video/mp4;codecs=av01')
      );
  }
}

export function pickRecorderMimeType(encoder: VideoEncoder): string {
  if (typeof MediaRecorder === 'undefined' || !MediaRecorder.isTypeSupported) {
    return 'video/webm';
  }
  const candidatesByEncoder: Record<VideoEncoder, string[]> = {
    av1: [
      'video/mp4;codecs=av01,mp4a.40.2',
      'video/webm;codecs=av01,opus',
      'video/webm;codecs=av01',
    ],
    hevc: [
      'video/mp4;codecs=hvc1,mp4a.40.2',
      'video/mp4;codecs=hev1,mp4a.40.2',
      'video/webm;codecs=h265,opus',
    ],
    h264: [
      'video/mp4;codecs=avc1.42E01E,mp4a.40.2',
      'video/webm;codecs=h264,opus',
      'video/webm;codecs=vp9,opus',
      'video/webm;codecs=vp8,opus',
      'video/webm',
      'video/mp4',
    ],
  };

  const candidates = [
    ...candidatesByEncoder[encoder],
    ...candidatesByEncoder.h264,
  ];
  for (const mime of candidates) {
    if (MediaRecorder.isTypeSupported(mime)) return mime;
  }
  return '';
}

export function normalizeConfig(config: RecorderConfig): RecorderConfig {
  const next = { ...config };
  const supportedQualities = getAvailableQualityOptions();
  if (!supportedQualities.includes(next.videoQuality)) {
    next.videoQuality = supportedQualities[0] ?? 'max';
  }
  const supportedFps = getAvailableFpsOptions();
  if (!supportedFps.includes(next.videoFps)) {
    next.videoFps = 60;
  }
  if (!isEncoderSupported(next.videoEncoder)) {
    next.videoEncoder = 'h264';
  }
  return next;
}
