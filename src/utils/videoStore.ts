import { ScreenshotFile, VideoFile } from '../types/recorder';

const DB_NAME = 'screen_recorder_db';
const DB_VERSION = 2;
const STORE_VIDEOS = 'videos';
const STORE_SCREENSHOTS = 'screenshots';

interface StoredVideoRecord {
  id: string;
  name: string;
  duration: number;
  size: number;
  dateAdded: number;
  qualityFps: string | null;
  mimeType: string;
  thumbnailDataUrl?: string | null;
  blob: Blob;
}

interface StoredScreenshotRecord {
  id: string;
  name: string;
  width: number;
  height: number;
  size: number;
  dateAdded: number;
  dataUrl: string;
}

function openDatabase(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_VIDEOS)) {
        db.createObjectStore(STORE_VIDEOS, { keyPath: 'id' });
      }
      if (!db.objectStoreNames.contains(STORE_SCREENSHOTS)) {
        db.createObjectStore(STORE_SCREENSHOTS, { keyPath: 'id' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}

export async function listVideos(): Promise<VideoFile[]> {
  try {
    const db = await openDatabase();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(STORE_VIDEOS, 'readonly');
      const store = tx.objectStore(STORE_VIDEOS);
      const req = store.getAll();
      req.onsuccess = () => {
        const rows = (req.result as StoredVideoRecord[]) || [];
        const list: VideoFile[] = rows
          .map((r) => ({
            id: r.id,
            name: r.name,
            duration: r.duration,
            size: r.size,
            dateAdded: r.dateAdded,
            qualityFps: r.qualityFps,
            mimeType: r.mimeType,
            thumbnailDataUrl: r.thumbnailDataUrl ?? null,
          }))
          .sort((a, b) => b.dateAdded - a.dateAdded);
        resolve(list);
      };
      req.onerror = () => reject(req.error);
    });
  } catch {
    return [];
  }
}

export async function saveVideo(
  record: Omit<StoredVideoRecord, 'thumbnailDataUrl'> & { thumbnailDataUrl?: string | null }
): Promise<VideoFile> {
  const thumb = record.thumbnailDataUrl ?? (await extractThumbnailFromBlob(record.blob));
  const fullRecord: StoredVideoRecord = {
    ...record,
    thumbnailDataUrl: thumb,
  };
  const db = await openDatabase();
  await new Promise<void>((resolve, reject) => {
    const tx = db.transaction(STORE_VIDEOS, 'readwrite');
    const store = tx.objectStore(STORE_VIDEOS);
    store.put(fullRecord);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
  return {
    id: fullRecord.id,
    name: fullRecord.name,
    duration: fullRecord.duration,
    size: fullRecord.size,
    dateAdded: fullRecord.dateAdded,
    qualityFps: fullRecord.qualityFps,
    mimeType: fullRecord.mimeType,
    thumbnailDataUrl: fullRecord.thumbnailDataUrl,
  };
}

export async function getVideoBlob(id: string): Promise<Blob | null> {
  try {
    const db = await openDatabase();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(STORE_VIDEOS, 'readonly');
      const store = tx.objectStore(STORE_VIDEOS);
      const req = store.get(id);
      req.onsuccess = () => {
        const row = req.result as StoredVideoRecord | undefined;
        resolve(row?.blob ?? null);
      };
      req.onerror = () => reject(req.error);
    });
  } catch {
    return null;
  }
}

export async function renameVideo(id: string, newName: string): Promise<boolean> {
  try {
    const db = await openDatabase();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(STORE_VIDEOS, 'readwrite');
      const store = tx.objectStore(STORE_VIDEOS);
      const getReq = store.get(id);
      getReq.onsuccess = () => {
        const existing = getReq.result as StoredVideoRecord | undefined;
        if (!existing) {
          resolve(false);
          return;
        }
        const ext = existing.name.includes('.') ? existing.name.slice(existing.name.lastIndexOf('.')) : '.mp4';
        const cleanBase = newName.replace(/\.(mp4|webm)$/i, '').trim();
        if (!cleanBase) {
          resolve(false);
          return;
        }
        existing.name = `${cleanBase}${ext}`;
        store.put(existing);
      };
      tx.oncomplete = () => resolve(true);
      tx.onerror = () => reject(tx.error);
    });
  } catch {
    return false;
  }
}

export async function deleteVideo(id: string): Promise<boolean> {
  try {
    const db = await openDatabase();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_VIDEOS, 'readwrite');
      tx.objectStore(STORE_VIDEOS).delete(id);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
    return true;
  } catch {
    return false;
  }
}

export async function listScreenshots(): Promise<ScreenshotFile[]> {
  try {
    const db = await openDatabase();
    return await new Promise((resolve, reject) => {
      const tx = db.transaction(STORE_SCREENSHOTS, 'readonly');
      const req = tx.objectStore(STORE_SCREENSHOTS).getAll();
      req.onsuccess = () => {
        const rows = (req.result as StoredScreenshotRecord[]) || [];
        resolve(rows.sort((a, b) => b.dateAdded - a.dateAdded));
      };
      req.onerror = () => reject(req.error);
    });
  } catch {
    return [];
  }
}

export async function saveScreenshot(record: ScreenshotFile): Promise<ScreenshotFile> {
  const db = await openDatabase();
  await new Promise<void>((resolve, reject) => {
    const tx = db.transaction(STORE_SCREENSHOTS, 'readwrite');
    tx.objectStore(STORE_SCREENSHOTS).put(record);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error);
  });
  return record;
}

export async function deleteScreenshot(id: string): Promise<boolean> {
  try {
    const db = await openDatabase();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_SCREENSHOTS, 'readwrite');
      tx.objectStore(STORE_SCREENSHOTS).delete(id);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
    return true;
  } catch {
    return false;
  }
}

export async function extractThumbnailFromBlob(blob: Blob): Promise<string | null> {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(blob);
    const video = document.createElement('video');
    video.muted = true;
    video.playsInline = true;
    video.preload = 'metadata';
    let settled = false;

    const finish = (dataUrl: string | null) => {
      if (settled) return;
      settled = true;
      URL.revokeObjectURL(url);
      resolve(dataUrl);
    };

    const timeout = window.setTimeout(() => finish(null), 3500);

    video.onloadeddata = () => {
      try {
        video.currentTime = Math.min(0.25, video.duration && isFinite(video.duration) ? video.duration / 4 : 0);
      } catch {
        captureFrame();
      }
    };

    const captureFrame = () => {
      window.clearTimeout(timeout);
      try {
        const w = video.videoWidth || 320;
        const h = video.videoHeight || 180;
        const scale = Math.min(1, 320 / Math.max(w, h));
        const canvas = document.createElement('canvas');
        canvas.width = Math.max(1, Math.round(w * scale));
        canvas.height = Math.max(1, Math.round(h * scale));
        const ctx = canvas.getContext('2d');
        if (ctx) {
          ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
          finish(canvas.toDataURL('image/jpeg', 0.78));
          return;
        }
      } catch {
        // Ignore frame capture errors
      }
      finish(null);
    };

    video.onseeked = captureFrame;
    video.onerror = () => {
      window.clearTimeout(timeout);
      finish(null);
    };
    video.src = url;
  });
}

export function formatDurationMs(durationMs: number): string {
  const totalSec = Math.max(0, Math.floor(durationMs / 1000));
  const mins = Math.floor(totalSec / 60);
  const secs = totalSec % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

export function formatTimestampFilename(date = new Date(), ext = 'mp4', prefix = 'ScreenRecord'): string {
  const pad = (n: number) => String(n).padStart(2, '0');
  const stamp = `${date.getFullYear()}${pad(date.getMonth() + 1)}${pad(date.getDate())}_${pad(date.getHours())}${pad(date.getMinutes())}${pad(date.getSeconds())}`;
  return `${prefix}_${stamp}.${ext}`;
}
