import React from 'react';
import {
  Camera,
  CircleDot,
  Eye,
  PenTool,
  RefreshCw,
  Scissors,
  Timer,
} from 'lucide-react';
import { OverlayStyle, RecorderConfig } from '../types/recorder';
import { t } from '../utils/i18n';

interface ToolsViewProps {
  config: RecorderConfig;
  isCameraActive: boolean;
  isDrawActive: boolean;
  onToggleFloatingBar: () => void;
  onCaptureScreenshot: () => void;
  onToggleDraw: () => void;
  onToggleCamera: () => void;
  onUpdateConfig: (patch: Partial<RecorderConfig>) => void;
}

export const ToolsView: React.FC<ToolsViewProps> = ({
  config,
  isCameraActive,
  isDrawActive,
  onToggleFloatingBar,
  onCaptureScreenshot,
  onToggleDraw,
  onToggleCamera,
  onUpdateConfig,
}) => {
  const lang = config.appLanguage;

  return (
    <div className="space-y-5 pb-8">
      <div>
        <h2 className="text-base font-bold font-display">{t(lang, 'toolsHeader')}</h2>
        <p className="text-xs mt-0.5" style={{ color: 'var(--m3-on-surface-variant)' }}>
          {t(lang, 'toolsSubtitle')}
        </p>
      </div>

      <div className="grid grid-cols-1 sm:grid-cols-2 gap-3">
        {/* Screenshot Capture */}
        <button
          type="button"
          onClick={onCaptureScreenshot}
          className="p-4 rounded-[20px] border border-[var(--m3-outline-variant)]/60 flex items-center gap-3.5 text-start hover:brightness-98 transition-all"
          style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
        >
          <div
            className="w-11 h-11 rounded-2xl flex items-center justify-center shrink-0"
            style={{
              backgroundColor: 'var(--m3-primary-container)',
              color: 'var(--m3-primary)',
            }}
          >
            <Scissors className="w-5 h-5" />
          </div>
          <div>
            <p className="text-sm font-semibold">{t(lang, 'takeScreenshotNow')}</p>
            <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
              PNG → {t(lang, 'tabImage')}
            </p>
          </div>
        </button>

        {/* Drawing Brush */}
        <button
          type="button"
          onClick={onToggleDraw}
          className="p-4 rounded-[20px] border border-[var(--m3-outline-variant)]/60 flex items-center gap-3.5 text-start hover:brightness-98 transition-all"
          style={{
            backgroundColor: isDrawActive
              ? 'var(--m3-primary-container)'
              : 'var(--m3-surface-container-low)',
          }}
        >
          <div
            className="w-11 h-11 rounded-2xl flex items-center justify-center shrink-0"
            style={{
              backgroundColor: isDrawActive ? 'var(--m3-primary)' : 'var(--m3-primary-container)',
              color: isDrawActive ? 'var(--m3-on-primary)' : 'var(--m3-primary)',
            }}
          >
            <PenTool className="w-5 h-5" />
          </div>
          <div>
            <p className="text-sm font-semibold">{t(lang, 'openDrawCanvas')}</p>
            <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
              Pen, Arrow, Shapes, Eraser
            </p>
          </div>
        </button>

        {/* Floating Camera */}
        <button
          type="button"
          onClick={onToggleCamera}
          className="p-4 rounded-[20px] border border-[var(--m3-outline-variant)]/60 flex items-center gap-3.5 text-start hover:brightness-98 transition-all"
          style={{
            backgroundColor: isCameraActive
              ? 'var(--m3-primary-container)'
              : 'var(--m3-surface-container-low)',
          }}
        >
          <div
            className="w-11 h-11 rounded-2xl flex items-center justify-center shrink-0"
            style={{
              backgroundColor: isCameraActive ? 'var(--m3-primary)' : 'var(--m3-primary-container)',
              color: isCameraActive ? 'var(--m3-on-primary)' : 'var(--m3-primary)',
            }}
          >
            <Camera className="w-5 h-5" />
          </div>
          <div>
            <p className="text-sm font-semibold">{t(lang, 'openCameraPreview')}</p>
            <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
              {config.useFrontCamera ? 'Front Facecam' : 'Rear Camera'}
            </p>
          </div>
        </button>

        {/* Floating Bubble Toggle */}
        <button
          type="button"
          onClick={onToggleFloatingBar}
          className="p-4 rounded-[20px] border border-[var(--m3-outline-variant)]/60 flex items-center gap-3.5 text-start hover:brightness-98 transition-all"
          style={{
            backgroundColor: config.alwaysShowFloatingBar
              ? 'var(--m3-primary-container)'
              : 'var(--m3-surface-container-low)',
          }}
        >
          <div
            className="w-11 h-11 rounded-2xl flex items-center justify-center shrink-0"
            style={{
              backgroundColor: config.alwaysShowFloatingBar
                ? 'var(--m3-primary)'
                : 'var(--m3-primary-container)',
              color: config.alwaysShowFloatingBar ? 'var(--m3-on-primary)' : 'var(--m3-primary)',
            }}
          >
            <CircleDot className="w-5 h-5" />
          </div>
          <div>
            <p className="text-sm font-semibold">{t(lang, 'quickFloatingBar')}</p>
            <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
              {config.alwaysShowFloatingBar
                ? t(lang, 'floatingBarActive')
                : t(lang, 'floatingBarHidden')}
            </p>
          </div>
        </button>
      </div>

      {/* Quick Config Strip */}
      <div className="space-y-0.5">
        <div
          className="m3-card-first p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
          style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
        >
          <div className="flex items-center gap-3">
            <CircleDot className="w-4 h-4" style={{ color: 'var(--m3-primary)' }} />
            <span className="text-sm font-semibold">{t(lang, 'overlayStyleTitle')}</span>
          </div>
          <div className="flex gap-1.5">
            {(['horizontal', 'radial'] as OverlayStyle[]).map((style) => (
              <button
                key={style}
                type="button"
                onClick={() => onUpdateConfig({ overlayStyle: style })}
                className="px-3 py-1 rounded-full text-xs font-semibold"
                style={{
                  backgroundColor:
                    config.overlayStyle === style
                      ? 'var(--m3-primary)'
                      : 'var(--m3-surface-container-high)',
                  color:
                    config.overlayStyle === style
                      ? 'var(--m3-on-primary)'
                      : 'var(--m3-on-surface)',
                }}
              >
                {style === 'horizontal'
                  ? t(lang, 'overlayStyleHorizontal')
                  : t(lang, 'overlayStyleRadial')}
              </button>
            ))}
          </div>
        </div>

        <div
          className="m3-card-middle p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
          style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
        >
          <div className="flex items-center gap-3">
            <Timer className="w-4 h-4" style={{ color: 'var(--m3-primary)' }} />
            <span className="text-sm font-semibold">{t(lang, 'countdownTitle')}</span>
          </div>
          <div className="flex gap-1.5">
            {[0, 3, 5, 10].map((sec) => (
              <button
                key={sec}
                type="button"
                onClick={() => onUpdateConfig({ countdownSeconds: sec })}
                className="px-2.5 py-1 rounded-full text-xs font-semibold"
                style={{
                  backgroundColor:
                    config.countdownSeconds === sec
                      ? 'var(--m3-primary)'
                      : 'var(--m3-surface-container-high)',
                  color:
                    config.countdownSeconds === sec
                      ? 'var(--m3-on-primary)'
                      : 'var(--m3-on-surface)',
                }}
              >
                {sec === 0 ? t(lang, 'countdownOff') : `${sec}s`}
              </button>
            ))}
          </div>
        </div>

        <div
          className="m3-card-middle p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
          style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
        >
          <div className="flex items-center gap-3">
            <RefreshCw className="w-4 h-4" style={{ color: 'var(--m3-primary)' }} />
            <span className="text-sm font-semibold">Camera Facing</span>
          </div>
          <button
            type="button"
            onClick={() => onUpdateConfig({ useFrontCamera: !config.useFrontCamera })}
            className="px-3.5 py-1 rounded-full text-xs font-semibold"
            style={{
              backgroundColor: 'var(--m3-primary-container)',
              color: 'var(--m3-on-primary-container)',
            }}
          >
            {config.useFrontCamera ? 'Front' : 'Back'}
          </button>
        </div>

        <div
          className="m3-card-last p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
          style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
        >
          <div className="flex items-center gap-3">
            <Eye className="w-4 h-4" style={{ color: 'var(--m3-primary)' }} />
            <span className="text-sm font-semibold">{t(lang, 'showTouchesTitle')}</span>
          </div>
          <button
            type="button"
            onClick={() => onUpdateConfig({ shizukuShowTouches: !config.shizukuShowTouches })}
            className="px-3.5 py-1 rounded-full text-xs font-semibold"
            style={{
              backgroundColor: config.shizukuShowTouches
                ? 'var(--m3-primary)'
                : 'var(--m3-surface-container-high)',
              color: config.shizukuShowTouches ? 'var(--m3-on-primary)' : 'var(--m3-on-surface)',
            }}
          >
            {config.shizukuShowTouches ? 'ON' : 'OFF'}
          </button>
        </div>
      </div>
    </div>
  );
};
