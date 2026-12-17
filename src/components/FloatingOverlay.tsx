import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  Camera,
  Mic,
  MicOff,
  Pause,
  PenTool,
  Play,
  Square,
  X,
} from 'lucide-react';
import { OverlayMode, RecorderConfig } from '../types/recorder';
import { t } from '../utils/i18n';
import {
  calculateReleaseSnapX,
  calculateSatelliteOffset,
  clampX,
  clampY,
} from '../utils/overlayMath';
import { formatDurationMs } from '../utils/videoStore';

interface FloatingOverlayProps {
  config: RecorderConfig;
  overlayMode: OverlayMode;
  elapsedMs: number;
  isMuted: boolean;
  isCameraActive: boolean;
  isDrawActive: boolean;
  onStartRecording: () => void;
  onStopRecording: () => void;
  onTogglePause: () => void;
  onToggleMute: () => void;
  onToggleCamera: () => void;
  onToggleDraw: () => void;
  onDismissFloatingBar: () => void;
}

export const FloatingOverlay: React.FC<FloatingOverlayProps> = ({
  config,
  overlayMode,
  elapsedMs,
  isMuted,
  isCameraActive,
  isDrawActive,
  onStartRecording,
  onStopRecording,
  onTogglePause,
  onToggleMute,
  onToggleCamera,
  onToggleDraw,
  onDismissFloatingBar,
}) => {
  const isIdle = overlayMode === 'IDLE_READY';
  const isActiveRecording = overlayMode === 'RECORDING' || overlayMode === 'PAUSED';
  const isPaused = overlayMode === 'PAUSED';

  const shouldRender =
    (isIdle && config.alwaysShowFloatingBar) ||
    (isActiveRecording && config.recordingOverlayEnabled);

  const [pos, setPos] = useState<{ x: number; y: number }>(() => ({
    x: Math.max(12, window.innerWidth - 76),
    y: 120,
  }));
  const [isExpanded, setIsExpanded] = useState(false);
  const [isDimmed, setIsDimmed] = useState(false);
  const [isDragging, setIsDragging] = useState(false);
  const [isInDismissZone, setIsInDismissZone] = useState(false);

  const collapseTimerRef = useRef<number | null>(null);
  const dimTimerRef = useRef<number | null>(null);

  const bumpActivity = useCallback(() => {
    setIsDimmed(false);
    if (dimTimerRef.current !== null) window.clearTimeout(dimTimerRef.current);
    dimTimerRef.current = window.setTimeout(() => {
      setIsDimmed(true);
    }, 3000);
  }, []);

  const scheduleAutoCollapse = useCallback(() => {
    if (collapseTimerRef.current !== null) window.clearTimeout(collapseTimerRef.current);
    collapseTimerRef.current = window.setTimeout(() => {
      setIsExpanded(false);
    }, 3500);
  }, []);

  useEffect(() => {
    if (!shouldRender) {
      setIsExpanded(false);
      return;
    }
    bumpActivity();
    return () => {
      if (dimTimerRef.current !== null) window.clearTimeout(dimTimerRef.current);
      if (collapseTimerRef.current !== null) window.clearTimeout(collapseTimerRef.current);
    };
  }, [shouldRender, bumpActivity]);

  // Collapse when switching between idle and recording
  useEffect(() => {
    setIsExpanded(false);
  }, [overlayMode]);

  const dragRef = useRef<{
    active: boolean;
    moved: boolean;
    startX: number;
    startY: number;
    origX: number;
    origY: number;
  }>({ active: false, moved: false, startX: 0, startY: 0, origX: 0, origY: 0 });

  const pillWidth = isIdle ? 52 : config.overlayStyle === 'radial' ? 68 : isExpanded ? 264 : 100;
  const pillHeight = isIdle ? 52 : config.overlayStyle === 'radial' ? 68 : 48;

  const checkDismissZone = (clientX: number, clientY: number): boolean => {
    if (!isIdle) return false;
    const sw = window.innerWidth;
    const sh = window.innerHeight;
    return Math.abs(clientX - sw / 2) < 96 && clientY > sh - 135;
  };

  const handlePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if ((e.target as HTMLElement).closest('button[data-action]')) return;
    e.currentTarget.setPointerCapture(e.pointerId);
    bumpActivity();
    dragRef.current = {
      active: true,
      moved: false,
      startX: e.clientX,
      startY: e.clientY,
      origX: pos.x,
      origY: pos.y,
    };
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!dragRef.current.active) return;
    const dx = e.clientX - dragRef.current.startX;
    const dy = e.clientY - dragRef.current.startY;
    if (Math.abs(dx) > 6 || Math.abs(dy) > 6) {
      dragRef.current.moved = true;
      setIsDragging(true);
    }
    if (dragRef.current.moved) {
      const nextX = clampX(dragRef.current.origX + dx, pillWidth, window.innerWidth, 8);
      const nextY = clampY(dragRef.current.origY + dy, pillHeight, window.innerHeight, 12, 12);
      setPos({ x: nextX, y: nextY });
      setIsInDismissZone(checkDismissZone(e.clientX, e.clientY));
    }
  };

  const handlePointerUp = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!dragRef.current.active) return;
    const wasMoved = dragRef.current.moved;
    dragRef.current.active = false;
    setIsDragging(false);

    if (wasMoved) {
      if (isIdle && checkDismissZone(e.clientX, e.clientY)) {
        setIsInDismissZone(false);
        onDismissFloatingBar();
        return;
      }
      setIsInDismissZone(false);
      // Edge snap horizontally for horizontal or idle mode
      if (isIdle || config.overlayStyle === 'horizontal') {
        setPos((prev) => ({
          ...prev,
          x: calculateReleaseSnapX(prev.x, pillWidth, window.innerWidth, 12, 48),
        }));
      }
      bumpActivity();
    } else {
      bumpActivity();
      if (isIdle) {
        onStartRecording();
      } else {
        setIsExpanded((prev) => {
          const next = !prev;
          if (next) scheduleAutoCollapse();
          return next;
        });
      }
    }
  };

  if (!shouldRender) return null;

  interface OverlayAction {
    key: string;
    title: string;
    onClick: () => void;
    active: boolean;
    danger: boolean;
    icon: React.ReactNode;
  }

  const rawActions: (OverlayAction | false)[] = [
    config.overlayShowPause && {
      key: 'pause',
      title: isPaused ? 'Resume' : 'Pause',
      onClick: () => {
        onTogglePause();
        scheduleAutoCollapse();
      },
      active: isPaused,
      danger: false,
      icon: isPaused ? <Play className="w-4 h-4 fill-current" /> : <Pause className="w-4 h-4" />,
    },
    config.overlayShowMute && {
      key: 'mute',
      title: isMuted ? 'Unmute' : 'Mute',
      onClick: () => {
        onToggleMute();
        scheduleAutoCollapse();
      },
      active: isMuted,
      danger: false,
      icon: isMuted ? <MicOff className="w-4 h-4" /> : <Mic className="w-4 h-4" />,
    },
    config.overlayShowCamera && {
      key: 'camera',
      title: 'Camera',
      onClick: () => {
        onToggleCamera();
        scheduleAutoCollapse();
      },
      active: isCameraActive,
      danger: false,
      icon: <Camera className="w-4 h-4" />,
    },
    config.overlayShowDraw && {
      key: 'draw',
      title: 'Draw',
      onClick: () => {
        onToggleDraw();
        scheduleAutoCollapse();
      },
      active: isDrawActive,
      danger: false,
      icon: <PenTool className="w-4 h-4" />,
    },
    config.overlayShowStop && {
      key: 'stop',
      title: 'Stop',
      onClick: () => {
        onStopRecording();
      },
      active: false,
      danger: true,
      icon: <Square className="w-3.5 h-3.5 fill-current" />,
    },
  ];

  const actionButtons = rawActions.filter((item): item is OverlayAction => Boolean(item));

  const onRightHalf = pos.x + pillWidth / 2 > window.innerWidth / 2;

  return (
    <>
      {/* Bottom dismiss target shown when dragging idle floating bubble */}
      {isIdle && isDragging && (
        <div className="fixed inset-x-0 bottom-7 z-40 flex flex-col items-center pointer-events-none">
          <div
            className={`flex items-center gap-2 px-5 py-3 rounded-full shadow-xl border transition-transform duration-150 ${
              isInDismissZone ? 'scale-115 bg-red-600 text-white border-red-400' : 'bg-zinc-900/90 text-white border-white/15'
            }`}
          >
            <X className="w-4 h-4" />
            <span className="text-xs font-medium">{t(config.appLanguage, 'dragToHide')}</span>
          </div>
        </div>
      )}

      {/* IDLE_READY single floating record bubble */}
      {isIdle && (
        <div
          style={{
            left: pos.x,
            top: pos.y,
            opacity: isDragging ? 1 : isDimmed ? 0.55 : 1,
          }}
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={handlePointerUp}
          title={t(config.appLanguage, 'recordStart')}
          className="fixed z-45 w-[52px] h-[52px] rounded-full flex items-center justify-center shadow-2xl border-2 border-white/80 select-none touch-none cursor-grab active:cursor-grabbing transition-opacity duration-200"
        >
          <div
            className="w-full h-full rounded-full flex items-center justify-center"
            style={{ backgroundColor: 'var(--m3-primary)' }}
          >
            <div className="w-4 h-4 rounded-full bg-white shadow-sm" />
          </div>
        </div>
      )}

      {/* RECORDING / PAUSED: Horizontal Bar */}
      {isActiveRecording && config.overlayStyle === 'horizontal' && (
        <div
          style={{
            left: Math.min(pos.x, Math.max(8, window.innerWidth - (isExpanded ? 290 : 108))),
            top: pos.y,
            opacity: isExpanded || isDragging ? 1 : isDimmed ? 0.6 : 0.96,
            backgroundColor: 'var(--m3-surface-container-high)',
            color: 'var(--m3-on-surface)',
          }}
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={handlePointerUp}
          className={`fixed z-45 h-12 px-3 rounded-full shadow-2xl border border-[var(--m3-outline-variant)]/60 flex items-center gap-2 select-none touch-none cursor-grab active:cursor-grabbing transition-opacity duration-200 ${
            onRightHalf ? 'flex-row-reverse' : 'flex-row'
          }`}
        >
          {/* Status dot + tabular timer */}
          <div className="flex items-center gap-2 px-1.5">
            <span
              className={`w-2.5 h-2.5 rounded-full shrink-0 ${
                isPaused ? 'bg-amber-500' : 'bg-[#F04E3E] animate-rec-dot'
              }`}
            />
            <span className="tabular-nums text-xs font-bold tracking-tight">
              {formatDurationMs(elapsedMs)}
            </span>
          </div>

          {isExpanded && (
            <div className="flex items-center gap-1">
              {actionButtons.map((btn) => (
                <button
                  key={btn.key}
                  data-action={btn.key}
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    bumpActivity();
                    btn.onClick();
                  }}
                  title={btn.title}
                  className="w-8 h-8 rounded-full flex items-center justify-center transition-transform active:scale-90"
                  style={{
                    backgroundColor: btn.danger
                      ? '#F04E3E'
                      : btn.active
                      ? 'var(--m3-primary)'
                      : 'var(--m3-secondary-container)',
                    color: btn.danger || btn.active
                      ? '#FFFFFF'
                      : 'var(--m3-on-secondary-container)',
                  }}
                >
                  {btn.icon}
                </button>
              ))}
            </div>
          )}
        </div>
      )}

      {/* RECORDING / PAUSED: Radial Orbital Bubble */}
      {isActiveRecording && config.overlayStyle === 'radial' && (
        <div
          style={{
            left: pos.x,
            top: pos.y,
            opacity: isExpanded || isDragging ? 1 : isDimmed ? 0.6 : 0.96,
          }}
          onPointerDown={handlePointerDown}
          onPointerMove={handlePointerMove}
          onPointerUp={handlePointerUp}
          className="fixed z-45 select-none touch-none"
        >
          {/* Central Timer Disc */}
          <div
            className="w-16 h-16 rounded-full shadow-2xl border border-[var(--m3-outline-variant)]/60 flex flex-col items-center justify-center cursor-grab active:cursor-grabbing"
            style={{
              backgroundColor: 'var(--m3-surface-container-high)',
              color: 'var(--m3-on-surface)',
            }}
          >
            <span
              className={`w-2 h-2 rounded-full mb-1 ${
                isPaused ? 'bg-amber-500' : 'bg-[#F04E3E] animate-rec-dot'
              }`}
            />
            <span className="tabular-nums text-[11px] font-bold leading-none">
              {formatDurationMs(elapsedMs)}
            </span>
          </div>

          {/* Orbital Satellites */}
          {isExpanded &&
            actionButtons.map((btn, idx) => {
              const offset = calculateSatelliteOffset(idx, actionButtons.length, 64);
              const absX = clampX(pos.x + 32 + offset.x - 20, 40, window.innerWidth, 6);
              const absY = clampY(pos.y + 32 + offset.y - 20, 40, window.innerHeight, 6, 6);
              return (
                <button
                  key={btn.key}
                  data-action={btn.key}
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    bumpActivity();
                    btn.onClick();
                  }}
                  title={btn.title}
                  style={{
                    left: absX - pos.x,
                    top: absY - pos.y,
                    backgroundColor: btn.danger
                      ? '#F04E3E'
                      : btn.active
                      ? 'var(--m3-primary)'
                      : 'var(--m3-secondary-container)',
                    color: btn.danger || btn.active
                      ? '#FFFFFF'
                      : 'var(--m3-on-secondary-container)',
                  }}
                  className="absolute w-10 h-10 rounded-full shadow-lg flex items-center justify-center transition-transform active:scale-90"
                >
                  {btn.icon}
                </button>
              );
            })}
        </div>
      )}
    </>
  );
};
