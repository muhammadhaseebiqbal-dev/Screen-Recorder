import React, { useState } from 'react';
import {
  Camera,
  Check,
  ChevronRight,
  CircleDot,
  Cpu,
  Eye,
  Folder,
  Globe,
  Info,
  Lock,
  Mic,
  MicOff,
  Monitor,
  Palette,
  Pause,
  PenTool,
  Radio,
  Shield,
  Sliders,
  Smartphone,
  Square,
  Timer,
  Volume2,
  X,
} from 'lucide-react';
import {
  OverlayStyle,
  PrivilegedBackend,
  RecorderConfig,
  ThemeMode,
  VideoEncoder,
  VideoOrientation,
  VideoQuality,
} from '../types/recorder';
import {
  getAutoVideoBitrate,
  getAvailableFpsOptions,
  getAvailableQualityOptions,
  getMaxQualityLabelShort,
  isEncoderSupported,
} from '../utils/configManager';
import {
  getCurrentLanguageDisplayName,
  SUPPORTED_LANGUAGES,
  t,
} from '../utils/i18n';

interface SettingsViewProps {
  config: RecorderConfig;
  onUpdateConfig: (patch: Partial<RecorderConfig>) => void;
  onPickFolder: () => Promise<void>;
  onResetFolder: () => void;
  onOpenAbout: () => void;
  onClose?: () => void;
  embedded?: boolean;
}

const SwitchToggle: React.FC<{ checked: boolean; onChange: (next: boolean) => void }> = ({
  checked,
  onChange,
}) => (
  <button
    type="button"
    role="switch"
    aria-checked={checked}
    onClick={() => onChange(!checked)}
    className="relative w-12 h-7 rounded-full transition-colors shrink-0 p-1"
    style={{
      backgroundColor: checked ? 'var(--m3-primary)' : 'var(--m3-surface-container-highest)',
    }}
  >
    <span
      className={`block w-5 h-5 rounded-full bg-white shadow transition-transform duration-150 ${
        checked ? 'ltr:translate-x-5 rtl:-translate-x-5' : 'translate-x-0'
      }`}
    />
  </button>
);

const SegmentedPills = <T extends string | number>({
  options,
  value,
  onChange,
}: {
  options: { value: T; label: string; disabled?: boolean }[];
  value: T;
  onChange: (val: T) => void;
}) => (
  <div className="flex flex-wrap gap-1.5 mt-3">
    {options.map((opt) => {
      const selected = opt.value === value;
      return (
        <button
          key={String(opt.value)}
          type="button"
          disabled={opt.disabled}
          onClick={() => onChange(opt.value)}
          className="px-3.5 py-1.5 rounded-full text-xs font-semibold transition-all disabled:opacity-40"
          style={{
            backgroundColor: selected
              ? 'var(--m3-primary)'
              : 'var(--m3-surface-container-high)',
            color: selected ? 'var(--m3-on-primary)' : 'var(--m3-on-surface)',
          }}
        >
          {opt.label}
        </button>
      );
    })}
  </div>
);

export const SettingsView: React.FC<SettingsViewProps> = ({
  config,
  onUpdateConfig,
  onPickFolder,
  onResetFolder,
  onOpenAbout,
  onClose,
  embedded = true,
}) => {
  const [langModalOpen, setLangModalOpen] = useState(false);
  const [pendingLang, setPendingLang] = useState(config.appLanguage);
  const lang = config.appLanguage;

  const qualityOptions = getAvailableQualityOptions().map((q: VideoQuality) => ({
    value: q,
    label:
      q === 'max'
        ? t(lang, 'qualityMaxWithLabel', { label: getMaxQualityLabelShort() })
        : q.toUpperCase(),
  }));

  const fpsOptions = getAvailableFpsOptions().map((fps) => ({
    value: fps,
    label: `${fps}`,
  }));

  const autoBitrate = getAutoVideoBitrate(config);
  const autoMbps = Math.round(autoBitrate / 1_000_000);
  const bitrateCandidates = [20_000_000, 16_000_000, 12_000_000, 8_000_000, 5_000_000, 2_500_000, 1_000_000];
  const bitrateOptions = [
    { value: 0, label: t(lang, 'bitrateAutoVal', { mbps: autoMbps }) },
    ...bitrateCandidates
      .filter((b) => b < autoBitrate)
      .map((b) => ({
        value: b,
        label: b >= 1_000_000 ? `${b / 1_000_000} Mbps` : `${b / 1000} Kbps`,
      })),
  ];

  const encoderOptions: { value: VideoEncoder; label: string; disabled?: boolean }[] = [
    { value: 'h264', label: 'H.264' },
    { value: 'hevc', label: 'HEVC', disabled: !isEncoderSupported('hevc') },
    { value: 'av1', label: 'AV1', disabled: !isEncoderSupported('av1') },
  ];

  const orientationOptions: { value: VideoOrientation; label: string }[] = [
    { value: 'auto', label: t(lang, 'orientationAuto') },
    { value: 'portrait', label: t(lang, 'orientationPortrait') },
    { value: 'landscape', label: t(lang, 'orientationLandscape') },
  ];

  const countdownOptions = [
    { value: 0, label: t(lang, 'countdownOff') },
    { value: 3, label: '3s' },
    { value: 5, label: '5s' },
    { value: 10, label: '10s' },
  ];

  const canPickDirectory = typeof (window as unknown as { showDirectoryPicker?: unknown }).showDirectoryPicker === 'function';

  const content = (
    <div className="space-y-6 pb-8">
      {/* Section: Appearance */}
      <section>
        <h3 className="text-xs font-bold uppercase tracking-wider px-1 mb-2" style={{ color: 'var(--m3-primary)' }}>
          {t(lang, 'appearanceHeader')}
        </h3>
        <div className="space-y-0.5">
          {/* App Theme */}
          <div
            className="m3-card-first p-4 border border-[var(--m3-outline-variant)]/50"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3">
              <Palette className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div>
                <p className="text-sm font-semibold">{t(lang, 'themeTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'themeSummary')}
                </p>
              </div>
            </div>
            <SegmentedPills<ThemeMode>
              value={config.themeMode}
              onChange={(themeMode) => onUpdateConfig({ themeMode })}
              options={[
                { value: 'light', label: t(lang, 'themeLight') },
                { value: 'dark', label: t(lang, 'themeDark') },
                { value: 'system', label: t(lang, 'themeSystem') },
              ]}
            />
          </div>

          {/* Dynamic Colors */}
          <div
            className="m3-card-middle p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3 min-w-0">
              <CircleDot className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div className="min-w-0">
                <p className="text-sm font-semibold">{t(lang, 'dynamicColorsTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'dynamicColorsSummary')}
                </p>
              </div>
            </div>
            <SwitchToggle
              checked={config.dynamicColorsEnabled}
              onChange={(dynamicColorsEnabled) => onUpdateConfig({ dynamicColorsEnabled })}
            />
          </div>

          {/* Language */}
          <button
            type="button"
            onClick={() => {
              setPendingLang(config.appLanguage);
              setLangModalOpen(true);
            }}
            className="m3-card-last w-full p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3 text-start hover:brightness-98 transition-all"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3 min-w-0">
              <Globe className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div className="min-w-0">
                <p className="text-sm font-semibold">{t(lang, 'languageTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {getCurrentLanguageDisplayName(config.appLanguage)}
                </p>
              </div>
            </div>
            <ChevronRight className="w-4 h-4 shrink-0 rtl:rotate-180" style={{ color: 'var(--m3-on-surface-variant)' }} />
          </button>
        </div>
      </section>

      {/* Section: Video */}
      <section>
        <h3 className="text-xs font-bold uppercase tracking-wider px-1 mb-2" style={{ color: 'var(--m3-primary)' }}>
          {t(lang, 'videoHeader')}
        </h3>
        <div className="space-y-0.5">
          <div
            className="m3-card-first p-4 border border-[var(--m3-outline-variant)]/50"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3">
              <Monitor className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div>
                <p className="text-sm font-semibold">{t(lang, 'qualityTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'qualitySummary')}
                </p>
              </div>
            </div>
            <SegmentedPills<VideoQuality>
              value={config.videoQuality}
              onChange={(videoQuality) => onUpdateConfig({ videoQuality, videoBitrate: 0 })}
              options={qualityOptions}
            />
          </div>

          <div
            className="m3-card-middle p-4 border border-[var(--m3-outline-variant)]/50"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3">
              <Sliders className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div>
                <p className="text-sm font-semibold">{t(lang, 'fpsTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'fpsSummary')}
                </p>
              </div>
            </div>
            <SegmentedPills<number>
              value={config.videoFps}
              onChange={(videoFps) => onUpdateConfig({ videoFps })}
              options={fpsOptions}
            />
          </div>

          <div
            className="m3-card-middle p-4 border border-[var(--m3-outline-variant)]/50"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3">
              <Radio className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div>
                <p className="text-sm font-semibold">{t(lang, 'bitrateTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'bitrateSummary')}
                </p>
              </div>
            </div>
            <SegmentedPills<number>
              value={bitrateOptions.some((b) => b.value === config.videoBitrate) ? config.videoBitrate : 0}
              onChange={(videoBitrate) => onUpdateConfig({ videoBitrate })}
              options={bitrateOptions}
            />
          </div>

          <div
            className="m3-card-middle p-4 border border-[var(--m3-outline-variant)]/50"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3">
              <Cpu className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div>
                <p className="text-sm font-semibold">{t(lang, 'encoderTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'encoderSummary')}
                </p>
              </div>
            </div>
            <SegmentedPills<VideoEncoder>
              value={config.videoEncoder}
              onChange={(videoEncoder) => onUpdateConfig({ videoEncoder })}
              options={encoderOptions}
            />
          </div>

          <div
            className="m3-card-last p-4 border border-[var(--m3-outline-variant)]/50"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3">
              <Smartphone className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div>
                <p className="text-sm font-semibold">{t(lang, 'orientationTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'orientationSummary')}
                </p>
              </div>
            </div>
            <SegmentedPills<VideoOrientation>
              value={config.videoOrientation}
              onChange={(videoOrientation) => onUpdateConfig({ videoOrientation })}
              options={orientationOptions}
            />
          </div>
        </div>
      </section>

      {/* Section: Audio */}
      <section>
        <h3 className="text-xs font-bold uppercase tracking-wider px-1 mb-2" style={{ color: 'var(--m3-primary)' }}>
          {t(lang, 'audioHeader')}
        </h3>
        <div className="space-y-0.5">
          <div
            className="m3-card-first p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3 min-w-0">
              <Mic className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div className="min-w-0">
                <p className="text-sm font-semibold">{t(lang, 'micTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'micSummary')}
                </p>
              </div>
            </div>
            <SwitchToggle
              checked={config.micEnabled}
              onChange={(micEnabled) => onUpdateConfig({ micEnabled })}
            />
          </div>

          <div
            className="m3-card-last p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3 min-w-0">
              <Volume2 className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div className="min-w-0">
                <p className="text-sm font-semibold">{t(lang, 'systemAudioTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'systemAudioSummary')}
                </p>
              </div>
            </div>
            <SwitchToggle
              checked={config.systemAudioEnabled}
              onChange={(systemAudioEnabled) => onUpdateConfig({ systemAudioEnabled })}
            />
          </div>
        </div>
      </section>

      {/* Section: Controls */}
      <section>
        <h3 className="text-xs font-bold uppercase tracking-wider px-1 mb-2" style={{ color: 'var(--m3-primary)' }}>
          {t(lang, 'controlsHeader')}
        </h3>
        <div className="space-y-0.5">
          <div
            className="m3-card-first p-4 border border-[var(--m3-outline-variant)]/50"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3">
              <Timer className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div>
                <p className="text-sm font-semibold">{t(lang, 'countdownTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'countdownSummary')}
                </p>
              </div>
            </div>
            <SegmentedPills<number>
              value={config.countdownSeconds}
              onChange={(countdownSeconds) => onUpdateConfig({ countdownSeconds })}
              options={countdownOptions}
            />
          </div>

          <div
            className="m3-card-middle p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="min-w-0">
              <p className="text-sm font-semibold">{t(lang, 'recordingOverlayTitle')}</p>
              <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                {t(lang, 'recordingOverlaySummary')}
              </p>
            </div>
            <SwitchToggle
              checked={config.recordingOverlayEnabled}
              onChange={(recordingOverlayEnabled) => onUpdateConfig({ recordingOverlayEnabled })}
            />
          </div>

          <div
            className="m3-card-middle p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="min-w-0">
              <p className="text-sm font-semibold">{t(lang, 'alwaysFloatingTitle')}</p>
              <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                {t(lang, 'alwaysFloatingSummary')}
              </p>
            </div>
            <SwitchToggle
              checked={config.alwaysShowFloatingBar}
              onChange={(alwaysShowFloatingBar) => onUpdateConfig({ alwaysShowFloatingBar })}
            />
          </div>

          <div
            className="m3-card-middle p-4 border border-[var(--m3-outline-variant)]/50"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <p className="text-sm font-semibold">{t(lang, 'overlayStyleTitle')}</p>
            <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
              {t(lang, 'overlayStyleSummary')}
            </p>
            <SegmentedPills<OverlayStyle>
              value={config.overlayStyle}
              onChange={(overlayStyle) => onUpdateConfig({ overlayStyle })}
              options={[
                { value: 'horizontal', label: t(lang, 'overlayStyleHorizontal') },
                { value: 'radial', label: t(lang, 'overlayStyleRadial') },
              ]}
            />
          </div>

          {[
            {
              key: 'overlayShowPause' as const,
              icon: Pause,
              title: t(lang, 'showPauseTitle'),
              summary: t(lang, 'showPauseSummary'),
              checked: config.overlayShowPause,
            },
            {
              key: 'overlayShowStop' as const,
              icon: Square,
              title: t(lang, 'showStopTitle'),
              summary: t(lang, 'showStopSummary'),
              checked: config.overlayShowStop,
            },
            {
              key: 'overlayShowMute' as const,
              icon: MicOff,
              title: t(lang, 'showMuteTitle'),
              summary: t(lang, 'showMuteSummary'),
              checked: config.overlayShowMute,
            },
            {
              key: 'overlayShowCamera' as const,
              icon: Camera,
              title: t(lang, 'showCameraTitle'),
              summary: t(lang, 'showCameraSummary'),
              checked: config.overlayShowCamera,
            },
            {
              key: 'overlayShowDraw' as const,
              icon: PenTool,
              title: t(lang, 'showDrawTitle'),
              summary: t(lang, 'showDrawSummary'),
              checked: config.overlayShowDraw,
              last: true,
            },
          ].map((item) => {
            const Icon = item.icon;
            return (
              <div
                key={item.key}
                className={`${item.last ? 'm3-card-last' : 'm3-card-middle'} p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3`}
                style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
              >
                <div className="flex items-center gap-3 min-w-0">
                  <Icon className="w-4 h-4 shrink-0" style={{ color: 'var(--m3-on-surface-variant)' }} />
                  <div className="min-w-0">
                    <p className="text-sm font-semibold">{item.title}</p>
                    <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                      {item.summary}
                    </p>
                  </div>
                </div>
                <SwitchToggle
                  checked={item.checked}
                  onChange={(val) => onUpdateConfig({ [item.key]: val })}
                />
              </div>
            );
          })}
        </div>
      </section>

      {/* Section: Lock Screen */}
      <section>
        <h3 className="text-xs font-bold uppercase tracking-wider px-1 mb-2" style={{ color: 'var(--m3-primary)' }}>
          {t(lang, 'lockScreenHeader')}
        </h3>
        <div
          className="m3-card-single p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3"
          style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
        >
          <div className="flex items-center gap-3 min-w-0">
            <Lock className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
            <div className="min-w-0">
              <p className="text-sm font-semibold">{t(lang, 'pauseOnScreenOffTitle')}</p>
              <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                {config.pauseOnScreenOff
                  ? t(lang, 'pauseOnScreenOffEnabled')
                  : t(lang, 'pauseOnScreenOffDisabled')}
              </p>
            </div>
          </div>
          <SwitchToggle
            checked={config.pauseOnScreenOff}
            onChange={(pauseOnScreenOff) => onUpdateConfig({ pauseOnScreenOff })}
          />
        </div>
      </section>

      {/* Section: Advanced Recording Controls */}
      <section>
        <h3 className="text-xs font-bold uppercase tracking-wider px-1 mb-1" style={{ color: 'var(--m3-primary)' }}>
          {t(lang, 'privilegedHeader')}
        </h3>
        <p className="text-xs px-1 mb-2.5" style={{ color: 'var(--m3-on-surface-variant)' }}>
          {t(lang, 'privilegedSummary')}
        </p>
        <div className="space-y-0.5">
          <div
            className="m3-card-first p-4 border border-[var(--m3-outline-variant)]/50"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3">
              <Shield className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div>
                <p className="text-sm font-semibold">{t(lang, 'accessStatusTitle')}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {t(lang, 'browserModeActive')}
                </p>
              </div>
            </div>
            <SegmentedPills<PrivilegedBackend>
              value={config.privilegedBackend}
              onChange={(privilegedBackend) => onUpdateConfig({ privilegedBackend })}
              options={[
                { value: 'shizuku', label: 'Shizuku' },
                { value: 'dhizuku', label: 'Dhizuku' },
                { value: 'root', label: 'Root' },
              ]}
            />
          </div>

          {[
            {
              key: 'shizukuDirectRecording' as const,
              title: t(lang, 'directRecordingTitle'),
              summary: t(lang, 'directRecordingSummary'),
              checked: config.shizukuDirectRecording,
            },
            {
              key: 'shizukuShowTouches' as const,
              icon: Eye,
              title: t(lang, 'showTouchesTitle'),
              summary: t(lang, 'showTouchesSummary'),
              checked: config.shizukuShowTouches,
            },
            {
              key: 'shizukuHideSystemBars' as const,
              title: t(lang, 'hideSystemBarsTitle'),
              summary: t(lang, 'hideSystemBarsSummary'),
              checked: config.shizukuHideSystemBars,
            },
            {
              key: 'shizukuEnhancedAudio' as const,
              title: t(lang, 'enhancedAudioTitle'),
              summary: t(lang, 'enhancedAudioSummary'),
              checked: config.shizukuEnhancedAudio,
              last: true,
            },
          ].map((item) => (
            <div
              key={item.key}
              className={`${item.last ? 'm3-card-last' : 'm3-card-middle'} p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3`}
              style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
            >
              <div className="min-w-0">
                <p className="text-sm font-semibold">{item.title}</p>
                <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {item.summary}
                </p>
              </div>
              <SwitchToggle
                checked={item.checked}
                onChange={(val) => onUpdateConfig({ [item.key]: val })}
              />
            </div>
          ))}
        </div>
      </section>

      {/* Section: Storage */}
      <section>
        <h3 className="text-xs font-bold uppercase tracking-wider px-1 mb-2" style={{ color: 'var(--m3-primary)' }}>
          {t(lang, 'storageHeader')}
        </h3>
        <div
          className="m3-card-single p-4 border border-[var(--m3-outline-variant)]/50"
          style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
        >
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-3 min-w-0">
              <Folder className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
              <div className="min-w-0">
                <p className="text-sm font-semibold">{t(lang, 'saveLocationTitle')}</p>
                <p className="text-xs truncate" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  {config.customStorageName
                    ? t(lang, 'storageCustom', { name: config.customStorageName })
                    : t(lang, 'storageDefault')}
                </p>
              </div>
            </div>
            <div className="flex items-center gap-2 shrink-0">
              {canPickDirectory && (
                <button
                  type="button"
                  onClick={onPickFolder}
                  className="px-3.5 py-1.5 rounded-full text-xs font-semibold"
                  style={{
                    backgroundColor: 'var(--m3-primary-container)',
                    color: 'var(--m3-on-primary-container)',
                  }}
                >
                  {t(lang, 'change')}
                </button>
              )}
              {config.customStorageName && (
                <button
                  type="button"
                  onClick={onResetFolder}
                  className="px-3 py-1.5 rounded-full text-xs font-medium hover:bg-black/5 dark:hover:bg-white/10"
                >
                  {t(lang, 'resetToDefault')}
                </button>
              )}
            </div>
          </div>
        </div>
      </section>

      {/* Section: Information */}
      <section>
        <h3 className="text-xs font-bold uppercase tracking-wider px-1 mb-2" style={{ color: 'var(--m3-primary)' }}>
          {t(lang, 'infoHeader')}
        </h3>
        <button
          type="button"
          onClick={onOpenAbout}
          className="m3-card-single w-full p-4 border border-[var(--m3-outline-variant)]/50 flex items-center justify-between gap-3 text-start hover:brightness-98 transition-all"
          style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
        >
          <div className="flex items-center gap-3 min-w-0">
            <Info className="w-5 h-5 shrink-0" style={{ color: 'var(--m3-primary)' }} />
            <div className="min-w-0">
              <p className="text-sm font-semibold">{t(lang, 'aboutApp')}</p>
              <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
                {t(lang, 'aboutAppSummary')}
              </p>
            </div>
          </div>
          <ChevronRight className="w-4 h-4 shrink-0 rtl:rotate-180" style={{ color: 'var(--m3-on-surface-variant)' }} />
        </button>
      </section>

      {/* Language Picker Dialog */}
      {langModalOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
          <div
            className="w-full max-w-sm rounded-[28px] p-6 shadow-2xl border border-[var(--m3-outline-variant)]"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <h3 className="text-lg font-bold font-display">{t(lang, 'languageDialogTitle')}</h3>
            <div className="mt-4 max-h-72 overflow-y-auto space-y-1">
              {[
                { code: 'auto', displayName: t(lang, 'systemLanguage') },
                ...SUPPORTED_LANGUAGES,
              ].map((item) => {
                const selected = pendingLang === item.code;
                return (
                  <button
                    key={item.code}
                    type="button"
                    onClick={() => setPendingLang(item.code)}
                    className="w-full px-3.5 py-2.5 rounded-xl flex items-center justify-between text-sm hover:bg-black/5 dark:hover:bg-white/10"
                  >
                    <span className={selected ? 'font-semibold' : ''}>{item.displayName}</span>
                    {selected && <Check className="w-4 h-4" style={{ color: 'var(--m3-primary)' }} />}
                  </button>
                );
              })}
            </div>
            <div className="mt-5 flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setLangModalOpen(false)}
                className="px-4 py-2 rounded-full text-sm font-medium hover:bg-black/5 dark:hover:bg-white/10"
              >
                {t(lang, 'cancel')}
              </button>
              <button
                type="button"
                onClick={() => {
                  onUpdateConfig({ appLanguage: pendingLang });
                  setLangModalOpen(false);
                }}
                className="px-5 py-2 rounded-full text-sm font-semibold"
                style={{
                  backgroundColor: 'var(--m3-primary)',
                  color: 'var(--m3-on-primary)',
                }}
              >
                {t(lang, 'ok')}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );

  if (embedded) {
    return content;
  }

  return (
    <div
      className="fixed inset-0 z-50 flex items-end sm:items-center justify-center bg-black/45 backdrop-blur-xs"
      onClick={onClose}
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-2xl max-h-[88vh] rounded-t-[28px] sm:rounded-[28px] flex flex-col shadow-2xl border border-[var(--m3-outline-variant)]/50 overflow-hidden"
        style={{ backgroundColor: 'var(--m3-surface)', color: 'var(--m3-on-surface)' }}
      >
        <div className="flex items-center justify-between px-5 py-4 border-b border-[var(--m3-outline-variant)]/40">
          <h2 className="text-lg font-bold font-display">{t(lang, 'recordingSettings')}</h2>
          {onClose && (
            <button
              type="button"
              onClick={onClose}
              className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10"
            >
              <X className="w-5 h-5" />
            </button>
          )}
        </div>
        <div className="overflow-y-auto px-4 pt-4">{content}</div>
      </div>
    </div>
  );
};
