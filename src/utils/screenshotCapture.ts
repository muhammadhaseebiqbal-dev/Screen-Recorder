import { ScreenshotFile } from '../types/recorder';
import { formatTimestampFilename, saveScreenshot } from './videoStore';

function captureAppWorkspaceFallback(): Promise<{ dataUrl: string; width: number; height: number; size: number }> {
  return new Promise((resolve) => {
    const w = Math.min(window.innerWidth || 1280, 1440);
    const h = Math.min(window.innerHeight || 720, 900);
    const canvas = document.createElement('canvas');
    canvas.width = w;
    canvas.height = h;
    const ctx = canvas.getContext('2d')!;

    const isDark = document.documentElement.classList.contains('dark');
    ctx.fillStyle = isDark ? '#121214' : '#FFFFFF';
    ctx.fillRect(0, 0, w, h);

    // Header accent bar
    ctx.fillStyle = '#F04E3E';
    ctx.fillRect(0, 0, w, 6);

    ctx.fillStyle = isDark ? '#F3F4F6' : '#1A1A1A';
    ctx.font = '700 24px "Plus Jakarta Sans", system-ui, sans-serif';
    ctx.fillText('Screen Recorder · Snapshot', 32, 58);

    ctx.fillStyle = isDark ? '#9CA3AF' : '#6B7280';
    ctx.font = '14px "DM Sans", system-ui, sans-serif';
    ctx.fillText(`${new Date().toLocaleString()} · ${w}×${h}`, 32, 86);

    const drawEl = document.getElementById('screen-recorder-draw-canvas') as HTMLCanvasElement | null;
    if (drawEl) {
      ctx.drawImage(drawEl, 0, 0, w, h);
    }

    const camEl = document.getElementById('screen-recorder-camera-video') as HTMLVideoElement | null;
    if (camEl && camEl.readyState >= 2) {
      const cw = 180;
      const ch = 238;
      const cx = w - cw - 24;
      const cy = h - ch - 24;
      ctx.save();
      ctx.beginPath();
      ctx.roundRect(cx, cy, cw, ch, 24);
      ctx.clip();
      ctx.drawImage(camEl, cx, cy, cw, ch);
      ctx.restore();
    }

    const dataUrl = canvas.toDataURL('image/png');
    const approxSize = Math.round((dataUrl.length * 3) / 4);
    resolve({ dataUrl, width: w, height: h, size: approxSize });
  });
}

export async function captureAndSaveScreenshot(
  onRequestWorkspaceFallback: () => Promise<boolean>
): Promise<ScreenshotFile | null> {
  let stream: MediaStream | null = null;
  try {
    if (navigator.mediaDevices && typeof navigator.mediaDevices.getDisplayMedia === 'function') {
      stream = await navigator.mediaDevices.getDisplayMedia({
        video: true,
        audio: false,
      });
    }
  } catch {
    const useFallback = await onRequestWorkspaceFallback();
    if (!useFallback) return null;
  }

  let dataUrl: string;
  let width: number;
  let height: number;
  let size: number;

  if (stream) {
    try {
      const video = document.createElement('video');
      video.muted = true;
      video.playsInline = true;
      video.srcObject = stream;
      await video.play();
      await new Promise((r) => setTimeout(r, 120));
      width = video.videoWidth || 1280;
      height = video.videoHeight || 720;
      const canvas = document.createElement('canvas');
      canvas.width = width;
      canvas.height = height;
      const ctx = canvas.getContext('2d')!;
      ctx.drawImage(video, 0, 0, width, height);
      dataUrl = canvas.toDataURL('image/png');
      size = Math.round((dataUrl.length * 3) / 4);
    } finally {
      stream.getTracks().forEach((t) => t.stop());
    }
  } else {
    const snap = await captureAppWorkspaceFallback();
    dataUrl = snap.dataUrl;
    width = snap.width;
    height = snap.height;
    size = snap.size;
  }

  const record: ScreenshotFile = {
    id: `img_${Date.now()}_${Math.random().toString(36).slice(2, 7)}`,
    name: formatTimestampFilename(new Date(), 'png', 'Screenshot'),
    width,
    height,
    size,
    dateAdded: Math.floor(Date.now() / 1000),
    dataUrl,
  };
  return saveScreenshot(record);
}
