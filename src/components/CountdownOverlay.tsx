import React from 'react';
import { FastForward, X } from 'lucide-react';
import { t } from '../utils/i18n';

interface CountdownOverlayProps {
  value: number;
  progress: number; // 0..1
  appLanguage: string;
  onSkip: () => void;
  onCancel: () => void;
}

export const CountdownOverlay: React.FC<CountdownOverlayProps> = ({
  value,
  progress,
  appLanguage,
  onSkip,
  onCancel,
}) => {
  const size = 196;
  const strokeWidth = 8;
  const radius = (size - strokeWidth) / 2;
  const circumference = 2 * Math.PI * radius;
  const dashOffset = circumference * Math.min(1, Math.max(0, progress));

  return (
    <div className="fixed inset-0 z-50 flex flex-col items-center justify-center bg-black/50 backdrop-blur-sm select-none">
      <div className="relative flex items-center justify-center" style={{ width: size, height: size }}>
        {/* Dark circular disc */}
        <div
          className="absolute inset-2 rounded-full shadow-2xl flex flex-col items-center justify-center"
          style={{ backgroundColor: 'rgba(24, 24, 27, 0.92)' }}
        >
          <span className="tabular-nums text-6xl font-bold text-white leading-none">
            {value}
          </span>
        </div>

        {/* SVG Circular progress indicator */}
        <svg width={size} height={size} className="-rotate-90 pointer-events-none">
          <circle
            cx={size / 2}
            cy={size / 2}
            r={radius}
            fill="none"
            stroke="rgba(255,255,255,0.14)"
            strokeWidth={strokeWidth}
          />
          <circle
            cx={size / 2}
            cy={size / 2}
            r={radius}
            fill="none"
            stroke="var(--m3-primary)"
            strokeWidth={strokeWidth}
            strokeLinecap="round"
            strokeDasharray={circumference}
            strokeDashoffset={dashOffset}
            style={{ transition: 'stroke-dashoffset 40ms linear' }}
          />
        </svg>
      </div>

      {/* Skip & Cancel buttons */}
      <div className="mt-8 flex items-center gap-3">
        <button
          type="button"
          onClick={onSkip}
          className="inline-flex items-center gap-2 px-6 py-3 rounded-full text-sm font-semibold shadow-lg transition-transform active:scale-95"
          style={{
            backgroundColor: 'var(--m3-primary)',
            color: 'var(--m3-on-primary)',
          }}
        >
          <FastForward className="w-4 h-4" />
          <span>{t(appLanguage, 'skipTimer')}</span>
        </button>

        <button
          type="button"
          onClick={onCancel}
          className="inline-flex items-center gap-1.5 px-5 py-3 rounded-full text-sm font-medium bg-white/15 text-white hover:bg-white/25 transition-colors active:scale-95"
        >
          <X className="w-4 h-4" />
          <span>{t(appLanguage, 'cancel')}</span>
        </button>
      </div>
    </div>
  );
};
