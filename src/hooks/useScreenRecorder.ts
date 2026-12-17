import { useCallback, useEffect, useRef, useState } from 'react';
import { OverlayMode, RecorderConfig, VideoFile } from '../types/recorder';
import {
  getOptimalVideoBitrate,
  getScaledResolution,
  pickRecorderMimeType,
} from '../utils/configManager';
import { formatTimestampFilename, saveVideo } from '../utils/videoStore';

interface UseScreenRecorderOptions {
  config: RecorderConfig;
  customDirHandle: FileSystemDirectoryHandle | null;
  onVideoSaved: (video: VideoFile) => void;
  onToast: (message: string) => void;
  onRequestWorkspaceFallback: () => Promise<boolean>;
}

export function useScreenRecorder({
  config,
  customDirHandle,
  onVideoSaved,
  onToast,
  onRequestWorkspaceFallback,
}: UseScreenRecorderOptions) {
  const [isRecording, setIsRecording] = useState(false);
  const [isPaused, setIsPaused] = useState(false);
  const [isCountingDown, setIsCountingDown] = useState(false);
  const [isStarting, setIsStarting] = useState(false);
  const [countdownValue, setCountdownValue] = useState(3);
  const [countdownProgress, setCountdownProgress] = useState(0);
  const [isMuted, setIsMuted] = useState(!config.micEnabled);
  const [elapsedMs, setElapsedMs] = useState(0);
  const [isCameraActive, setIsCameraActive] = useState(false);
  const [isDrawActive, setIsDrawActive] = useState(false);

  const mediaRecorderRef = useRef<MediaRecorder | null>(null);
  const chunksRef = useRef<Blob[]>([]);
  const displayStreamRef = useRef<MediaStream | null>(null);
  const micStreamRef = useRef<MediaStream | null>(null);
  const audioContextRef = useRef<AudioContext | null>(null);
  const micGainRef = useRef<GainNode | null>(null);
  const compositorRafRef = useRef<number | null>(null);

  const startTimeRef = useRef<number>(0);
  const pauseStartRef = useRef<number>(0);
  const totalPausedRef = useRef<number>(0);
  const isPausedRef = useRef<boolean>(false);
  const isRecordingRef = useRef<boolean>(false);
  const autoPausedByVisibilityRef = useRef<boolean>(false);

  const countdownTimerRef = useRef<number | null>(null);
  const countdownResolverRef = useRef<((proceed: boolean) => void) | null>(null);
  const configRef = useRef(config);
  configRef.current = config;

  // Keep chronometer ticking smoothly while recording
  useEffect(() => {
    if (!isRecording) {
      setElapsedMs(0);
      return;
    }
    const update = () => {
      if (isPausedRef.current) {
        setElapsedMs(Math.max(0, pauseStartRef.current - startTimeRef.current - totalPausedRef.current));
      } else {
        setElapsedMs(Math.max(0, performance.now() - startTimeRef.current - totalPausedRef.current));
      }
    };
    update();
    const id = window.setInterval(update, 200);
    return () => window.clearInterval(id);
  }, [isRecording, isPaused]);

  const cleanupStreams = useCallback(() => {
    if (compositorRafRef.current !== null) {
      cancelAnimationFrame(compositorRafRef.current);
      compositorRafRef.current = null;
    }
    displayStreamRef.current?.getTracks().forEach((t) => t.stop());
    displayStreamRef.current = null;
    micStreamRef.current?.getTracks().forEach((t) => t.stop());
    micStreamRef.current = null;
    micGainRef.current = null;
    if (audioContextRef.current) {
      audioContextRef.current.close().catch(() => {});
      audioContextRef.current = null;
    }
  }, []);

  const stopRecording = useCallback(() => {
    const rec = mediaRecorderRef.current;
    if (rec && rec.state !== 'inactive') {
      try {
        rec.stop();
      } catch {
        cleanupStreams();
      }
    } else {
      cleanupStreams();
    }
    isRecordingRef.current = false;
    isPausedRef.current = false;
    setIsRecording(false);
    setIsPaused(false);
    setIsCameraActive(false);
    setIsDrawActive(false);
  }, [cleanupStreams]);

  const pauseRecording = useCallback(() => {
    const rec = mediaRecorderRef.current;
    if (!isRecordingRef.current || isPausedRef.current || !rec) return;
    if (rec.state === 'recording' && typeof rec.pause === 'function') {
      try {
        rec.pause();
      } catch {
        // Ignore if unsupported
      }
    }
    isPausedRef.current = true;
    pauseStartRef.current = performance.now();
    setIsPaused(true);
  }, []);

  const resumeRecording = useCallback(() => {
    const rec = mediaRecorderRef.current;
    if (!isRecordingRef.current || !isPausedRef.current || !rec) return;
    if (rec.state === 'paused' && typeof rec.resume === 'function') {
      try {
        rec.resume();
      } catch {
        // Ignore
      }
    }
    totalPausedRef.current += Math.max(0, performance.now() - pauseStartRef.current);
    pauseStartRef.current = 0;
    isPausedRef.current = false;
    setIsPaused(false);
  }, []);

  const togglePause = useCallback(() => {
    if (isPausedRef.current) {
      resumeRecording();
    } else {
      pauseRecording();
    }
  }, [pauseRecording, resumeRecording]);

  const toggleMute = useCallback(() => {
    setIsMuted((prev) => {
      const next = !prev;
      if (micGainRef.current) {
        micGainRef.current.gain.value = next ? 0 : 1;
      }
      micStreamRef.current?.getAudioTracks().forEach((track) => {
        track.enabled = !next;
      });
      return next;
    });
  }, []);

  const toggleCamera = useCallback(() => {
    setIsCameraActive((prev) => !prev);
  }, []);

  const toggleDraw = useCallback(() => {
    setIsDrawActive((prev) => !prev);
  }, []);

  // Pause on Screen Off (Visibility change)
  useEffect(() => {
    const handleVisibility = () => {
      if (!configRef.current.pauseOnScreenOff || !isRecordingRef.current) return;
      if (document.hidden && !isPausedRef.current) {
        autoPausedByVisibilityRef.current = true;
        pauseRecording();
      } else if (!document.hidden && autoPausedByVisibilityRef.current && isPausedRef.current) {
        autoPausedByVisibilityRef.current = false;
        resumeRecording();
      }
    };
    document.addEventListener('visibilitychange', handleVisibility);
    return () => document.removeEventListener('visibilitychange', handleVisibility);
  }, [pauseRecording, resumeRecording]);

  const runCountdown = useCallback((seconds: number): Promise<boolean> => {
    if (seconds <= 0) return Promise.resolve(true);
    return new Promise((resolve) => {
      countdownResolverRef.current = resolve;
      setIsCountingDown(true);
      setCountdownValue(seconds);
      setCountdownProgress(0);
      const totalMs = seconds * 1000;
      const started = performance.now();

      const tick = () => {
        const elapsed = performance.now() - started;
        const progress = Math.min(1, elapsed / totalMs);
        const remaining = Math.max(1, Math.ceil((totalMs - elapsed) / 1000));
        setCountdownProgress(progress);
        setCountdownValue(remaining);
        if (elapsed >= totalMs) {
          if (countdownTimerRef.current !== null) {
            window.clearInterval(countdownTimerRef.current);
            countdownTimerRef.current = null;
          }
          setIsCountingDown(false);
          countdownResolverRef.current = null;
          resolve(true);
        }
      };

      countdownTimerRef.current = window.setInterval(tick, 40);
    });
  }, []);

  const skipCountdown = useCallback(() => {
    if (countdownTimerRef.current !== null) {
      window.clearInterval(countdownTimerRef.current);
      countdownTimerRef.current = null;
    }
    setIsCountingDown(false);
    countdownResolverRef.current?.(true);
    countdownResolverRef.current = null;
  }, []);

  const cancelCountdown = useCallback(() => {
    if (countdownTimerRef.current !== null) {
      window.clearInterval(countdownTimerRef.current);
      countdownTimerRef.current = null;
    }
    setIsCountingDown(false);
    countdownResolverRef.current?.(false);
    countdownResolverRef.current = null;
  }, []);

  const buildWorkspaceCaptureStream = useCallback((fps: number, width: number, height: number): MediaStream => {
    const canvas = document.createElement('canvas');
    canvas.width = Math.min(width, 1280);
    canvas.height = Math.min(height, 720);
    const ctx = canvas.getContext('2d')!;
    let frame = 0;

    const renderLoop = () => {
      frame++;
      const w = canvas.width;
      const h = canvas.height;
      const grad = ctx.createLinearGradient(0, 0, w, h);
      grad.addColorStop(0, '#1A110E');
      grad.addColorStop(1, '#381D14');
      ctx.fillStyle = grad;
      ctx.fillRect(0, 0, w, h);

      // Subtle motion grid & live recording waveform representation
      ctx.strokeStyle = 'rgba(255, 181, 154, 0.14)';
      ctx.lineWidth = 1;
      const step = 48;
      const offset = (frame * 0.6) % step;
      for (let x = offset; x < w; x += step) {
        ctx.beginPath();
        ctx.moveTo(x, 0);
        ctx.lineTo(x, h);
        ctx.stroke();
      }
      for (let y = offset; y < h; y += step) {
        ctx.beginPath();
        ctx.moveTo(0, y);
        ctx.lineTo(w, y);
        ctx.stroke();
      }

      // Draw any active on-screen drawing canvas overlay onto the recorded frame
      const drawEl = document.getElementById('screen-recorder-draw-canvas') as HTMLCanvasElement | null;
      if (drawEl) {
        ctx.drawImage(drawEl, 0, 0, w, h);
      }

      // Draw active camera preview video if open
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

      ctx.fillStyle = '#FFDBCF';
      ctx.font = '600 22px "Plus Jakarta Sans", system-ui, sans-serif';
      ctx.fillText('Screen Recorder · Workspace Capture', 36, 56);
      ctx.fillStyle = 'rgba(255, 219, 207, 0.72)';
      ctx.font = '15px "JetBrains Mono", monospace';
      ctx.fillText(`Frame ${frame} · ${w}×${h} @ ${fps} FPS`, 36, 86);

      compositorRafRef.current = requestAnimationFrame(renderLoop);
    };

    renderLoop();
    return canvas.captureStream(fps);
  }, []);

  const startRecording = useCallback(async () => {
    if (isRecordingRef.current || isCountingDown || isStarting) return;
    setIsStarting(true);

    const activeCfg = configRef.current;
    const scaled = getScaledResolution(activeCfg);

    let displayStream: MediaStream | null = null;
    try {
      if (navigator.mediaDevices && typeof navigator.mediaDevices.getDisplayMedia === 'function') {
        displayStream = await navigator.mediaDevices.getDisplayMedia({
          video: {
            frameRate: { ideal: activeCfg.videoFps },
            width: { ideal: scaled.width },
            height: { ideal: scaled.height },
          },
          audio: activeCfg.systemAudioEnabled,
        });
      }
    } catch (err) {
      const name = err instanceof DOMException ? err.name : '';
      if (name === 'NotAllowedError') {
        const useWorkspace = await onRequestWorkspaceFallback();
        if (!useWorkspace) {
          setIsStarting(false);
          return;
        }
      } else {
        const useWorkspace = await onRequestWorkspaceFallback();
        if (!useWorkspace) {
          setIsStarting(false);
          onToast('Screen capture unavailable in this browser context');
          return;
        }
      }
    }

    if (!displayStream) {
      displayStream = buildWorkspaceCaptureStream(activeCfg.videoFps, scaled.width, scaled.height);
    }
    displayStreamRef.current = displayStream;

    // Optional microphone capture
    let micStream: MediaStream | null = null;
    if (activeCfg.micEnabled && navigator.mediaDevices?.getUserMedia) {
      try {
        micStream = await navigator.mediaDevices.getUserMedia({
          audio: {
            echoCancellation: true,
            noiseSuppression: true,
            autoGainControl: true,
          },
        });
        micStreamRef.current = micStream;
      } catch {
        // Proceed without mic if user denies mic permission
      }
    }

    // Countdown after permissions are ready (matching Android MediaProjectionPermissionActivity -> Countdown)
    setIsStarting(false);
    const shouldProceed = await runCountdown(activeCfg.countdownSeconds);
    if (!shouldProceed) {
      cleanupStreams();
      return;
    }

    // Mix audio tracks cleanly via Web Audio API
    const finalStream = new MediaStream();
    displayStream.getVideoTracks().forEach((track) => finalStream.addTrack(track));

    const sysAudioTracks = displayStream.getAudioTracks();
    const micAudioTracks = micStream?.getAudioTracks() ?? [];

    if (sysAudioTracks.length > 0 || micAudioTracks.length > 0) {
      try {
        const audioCtx = new AudioContext();
        audioContextRef.current = audioCtx;
        const dest = audioCtx.createMediaStreamDestination();

        if (sysAudioTracks.length > 0 && activeCfg.systemAudioEnabled) {
          const sysSrc = audioCtx.createMediaStreamSource(new MediaStream(sysAudioTracks));
          sysSrc.connect(dest);
        }
        if (micAudioTracks.length > 0) {
          const micSrc = audioCtx.createMediaStreamSource(new MediaStream(micAudioTracks));
          const gain = audioCtx.createGain();
          gain.gain.value = 1;
          micGainRef.current = gain;
          micSrc.connect(gain);
          gain.connect(dest);
        }
        dest.stream.getAudioTracks().forEach((t) => finalStream.addTrack(t));
      } catch {
        sysAudioTracks.forEach((t) => finalStream.addTrack(t));
        micAudioTracks.forEach((t) => finalStream.addTrack(t));
      }
    }

    const mimeType = pickRecorderMimeType(activeCfg.videoEncoder);
    const bitrate = getOptimalVideoBitrate(activeCfg);

    let recorder: MediaRecorder;
    try {
      const options: MediaRecorderOptions = { videoBitsPerSecond: bitrate };
      if (mimeType) options.mimeType = mimeType;
      recorder = new MediaRecorder(finalStream, options);
    } catch {
      recorder = new MediaRecorder(finalStream);
    }

    chunksRef.current = [];
    mediaRecorderRef.current = recorder;

    // Handle user clicking browser's native "Stop sharing" button
    const videoTrack = displayStream.getVideoTracks()[0];
    if (videoTrack) {
      videoTrack.onended = () => {
        if (isRecordingRef.current) {
          stopRecording();
        }
      };
    }

    const startedAt = performance.now();
    startTimeRef.current = startedAt;
    pauseStartRef.current = 0;
    totalPausedRef.current = 0;
    isPausedRef.current = false;
    isRecordingRef.current = true;
    setIsMuted(!micStream);
    setIsPaused(false);
    setIsRecording(true);

    const trackSettings = videoTrack?.getSettings();
    const recordedHeight = trackSettings?.height || scaled.height;
    const recordedWidth = trackSettings?.width || scaled.width;
    const shortSide = Math.min(recordedWidth, recordedHeight);
    const recordedFps = Math.round(trackSettings?.frameRate || activeCfg.videoFps);
    const qualityFpsLabel = `${shortSide}p@${recordedFps}`;

    recorder.ondataavailable = (e) => {
      if (e.data && e.data.size > 0) {
        chunksRef.current.push(e.data);
      }
    };

    recorder.onstop = async () => {
      const finalDuration = Math.max(
        500,
        Math.round(
          (pauseStartRef.current > 0 ? pauseStartRef.current : performance.now()) -
            startTimeRef.current -
            totalPausedRef.current
        )
      );
      const actualMime = recorder.mimeType || mimeType || 'video/webm';
      const ext = actualMime.includes('mp4') ? 'mp4' : 'webm';
      const blob = new Blob(chunksRef.current, { type: actualMime });
      chunksRef.current = [];
      cleanupStreams();

      if (blob.size > 0) {
        const filename = formatTimestampFilename(new Date(), ext);
        const id = `${Date.now()}_${Math.random().toString(36).slice(2, 8)}`;
        try {
          const saved = await saveVideo({
            id,
            name: filename,
            duration: finalDuration,
            size: blob.size,
            dateAdded: Math.floor(Date.now() / 1000),
            qualityFps: qualityFpsLabel,
            mimeType: actualMime,
            blob,
          });
          if (customDirHandle) {
            try {
              const fileHandle = await customDirHandle.getFileHandle(filename, { create: true });
              const writable = await fileHandle.createWritable();
              await writable.write(blob);
              await writable.close();
            } catch {
              // Ignore if folder permission expired
            }
          }
          onVideoSaved(saved);
          onToast('Recording saved successfully');
        } catch {
          onToast('Failed to save recording');
        }
      }
    };

    recorder.start(500);
  }, [
    buildWorkspaceCaptureStream,
    cleanupStreams,
    customDirHandle,
    isCountingDown,
    isStarting,
    onRequestWorkspaceFallback,
    onToast,
    onVideoSaved,
    runCountdown,
    stopRecording,
  ]);

  const overlayMode: OverlayMode = isCountingDown
    ? 'COUNTDOWN'
    : isStarting
    ? 'STARTING'
    : isRecording
    ? isPaused
      ? 'PAUSED'
      : 'RECORDING'
    : 'IDLE_READY';

  return {
    isRecording,
    isPaused,
    isCountingDown,
    isStarting,
    countdownValue,
    countdownProgress,
    isMuted,
    elapsedMs,
    isCameraActive,
    isDrawActive,
    overlayMode,
    startRecording,
    stopRecording,
    togglePause,
    toggleMute,
    toggleCamera,
    toggleDraw,
    skipCountdown,
    cancelCountdown,
    setIsCameraActive,
    setIsDrawActive,
  };
}
