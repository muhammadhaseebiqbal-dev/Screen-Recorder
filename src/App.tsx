import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  Camera,
  CircleDot,
  Film,
  Image as ImageIcon,
  PenTool,
  Scissors,
  Settings,
  Square,
  Wrench,
} from 'lucide-react';
import { AboutView } from './components/AboutView';
import { CameraOverlay } from './components/CameraOverlay';
import { CountdownOverlay } from './components/CountdownOverlay';
import { DrawOverlay } from './components/DrawOverlay';
import { FloatingOverlay } from './components/FloatingOverlay';
import { ScreenRecordIcon } from './components/Icons';
import { ImageList } from './components/ImageList';
import { SettingsView } from './components/SettingsView';
import { ToolsView } from './components/ToolsView';
import { VideoList } from './components/VideoList';
import { useScreenRecorder } from './hooks/useScreenRecorder';
import { MainTab, RecorderConfig, ScreenshotFile, VideoFile } from './types/recorder';
import { loadConfig, saveConfig } from './utils/configManager';
import { isRtlLanguage, resolveLanguageCode, t } from './utils/i18n';
import { captureAndSaveScreenshot } from './utils/screenshotCapture';
import {
  deleteScreenshot,
  deleteVideo,
  formatDurationMs,
  listScreenshots,
  listVideos,
  renameVideo,
} from './utils/videoStore';

interface TouchRipple {
  id: number;
  x: number;
  y: number;
}

export function App() {
  const [config, setConfig] = useState<RecorderConfig>(() => loadConfig());
  const [activeTab, setActiveTab] = useState<MainTab>('video');
  const [videos, setVideos] = useState<VideoFile[]>([]);
  const [screenshots, setScreenshots] = useState<ScreenshotFile[]>([]);
  const [aboutOpen, setAboutOpen] = useState(false);
  const [toastMsg, setToastMsg] = useState<string | null>(null);
  const [customDirHandle, setCustomDirHandle] = useState<FileSystemDirectoryHandle | null>(null);
  const [workspacePromptOpen, setWorkspacePromptOpen] = useState(false);
  const [touchRipples, setTouchRipples] = useState<TouchRipple[]>([]);

  const toastTimerRef = useRef<number | null>(null);
  const fallbackResolverRef = useRef<((accepted: boolean) => void) | null>(null);
  const rippleIdRef = useRef(0);

  const showToast = useCallback((message: string) => {
    setToastMsg(message);
    if (toastTimerRef.current !== null) window.clearTimeout(toastTimerRef.current);
    toastTimerRef.current = window.setTimeout(() => setToastMsg(null), 2600);
  }, []);

  const updateConfig = useCallback((patch: Partial<RecorderConfig>) => {
    setConfig((prev) => {
      const next = { ...prev, ...patch };
      saveConfig(next);
      return next;
    });
  }, []);

  // Theme & Dynamic Colors & RTL document attributes
  useEffect(() => {
    const applyTheme = () => {
      const prefersDark = window.matchMedia?.('(prefers-color-scheme: dark)').matches;
      const shouldBeDark =
        config.themeMode === 'dark' || (config.themeMode === 'system' && prefersDark);
      document.documentElement.classList.toggle('dark', shouldBeDark);
      document.documentElement.setAttribute(
        'data-dynamic',
        config.dynamicColorsEnabled ? 'true' : 'false'
      );
    };

    applyTheme();
    const mq = window.matchMedia?.('(prefers-color-scheme: dark)');
    mq?.addEventListener?.('change', applyTheme);
    return () => mq?.removeEventListener?.('change', applyTheme);
  }, [config.themeMode, config.dynamicColorsEnabled]);

  useEffect(() => {
    const langCode = resolveLanguageCode(config.appLanguage);
    document.documentElement.lang = langCode;
    document.documentElement.dir = isRtlLanguage(config.appLanguage) ? 'rtl' : 'ltr';
  }, [config.appLanguage]);

  // Initial library load
  const refreshLibrary = useCallback(async () => {
    const [vids, imgs] = await Promise.all([listVideos(), listScreenshots()]);
    setVideos(vids);
    setScreenshots(imgs);
  }, []);

  useEffect(() => {
    refreshLibrary();
  }, [refreshLibrary]);

  const requestWorkspaceFallback = useCallback((): Promise<boolean> => {
    return new Promise((resolve) => {
      fallbackResolverRef.current = resolve;
      setWorkspacePromptOpen(true);
    });
  }, []);

  const handleWorkspacePromptResponse = (accepted: boolean) => {
    setWorkspacePromptOpen(false);
    fallbackResolverRef.current?.(accepted);
    fallbackResolverRef.current = null;
  };

  const recorder = useScreenRecorder({
    config,
    customDirHandle,
    onVideoSaved: (saved) => {
      setVideos((prev) => [saved, ...prev.filter((v) => v.id !== saved.id)]);
    },
    onToast: showToast,
    onRequestWorkspaceFallback: requestWorkspaceFallback,
  });

  // Visual touch ripples during recording when shizukuShowTouches is enabled
  useEffect(() => {
    if (!recorder.isRecording || !config.shizukuShowTouches) return;
    const handlePointer = (e: PointerEvent) => {
      const id = ++rippleIdRef.current;
      setTouchRipples((prev) => [...prev.slice(-6), { id, x: e.clientX, y: e.clientY }]);
      window.setTimeout(() => {
        setTouchRipples((prev) => prev.filter((r) => r.id !== id));
      }, 420);
    };
    window.addEventListener('pointerdown', handlePointer, { passive: true });
    return () => window.removeEventListener('pointerdown', handlePointer);
  }, [recorder.isRecording, config.shizukuShowTouches]);

  const handleCaptureScreenshot = async () => {
    const shot = await captureAndSaveScreenshot(requestWorkspaceFallback);
    if (shot) {
      setScreenshots((prev) => [shot, ...prev]);
      showToast(t(config.appLanguage, 'screenshotSavedToast'));
    }
  };

  const handleToggleFloatingBar = () => {
    const next = !config.alwaysShowFloatingBar;
    updateConfig({ alwaysShowFloatingBar: next });
    showToast(
      next
        ? t(config.appLanguage, 'floatingBarActive')
        : t(config.appLanguage, 'floatingBarHidden')
    );
  };

  const handlePickFolder = async () => {
    const picker = (
      window as unknown as {
        showDirectoryPicker?: () => Promise<FileSystemDirectoryHandle>;
      }
    ).showDirectoryPicker;
    if (!picker) return;
    try {
      const handle = await picker();
      setCustomDirHandle(handle);
      updateConfig({ customStorageName: handle.name });
    } catch {
      // Cancelled
    }
  };

  const handleResetFolder = () => {
    setCustomDirHandle(null);
    updateConfig({ customStorageName: null });
  };

  const handleRenameVideo = async (id: string, newTitle: string) => {
    const ok = await renameVideo(id, newTitle);
    if (ok) {
      await refreshLibrary();
    }
  };

  const handleDeleteVideo = async (id: string) => {
    const ok = await deleteVideo(id);
    if (ok) {
      setVideos((prev) => prev.filter((v) => v.id !== id));
    }
  };

  const handleDeleteScreenshot = async (id: string) => {
    const ok = await deleteScreenshot(id);
    if (ok) {
      setScreenshots((prev) => prev.filter((s) => s.id !== id));
    }
  };

  const lang = config.appLanguage;

  const quickActions = [
    {
      id: 'floating',
      label: t(lang, 'quickFloatingBar'),
      icon: CircleDot,
      active: config.alwaysShowFloatingBar,
      onClick: handleToggleFloatingBar,
    },
    {
      id: 'screenshot',
      label: t(lang, 'quickScreenshot'),
      icon: Scissors,
      active: false,
      onClick: handleCaptureScreenshot,
    },
    {
      id: 'brush',
      label: t(lang, 'quickBrush'),
      icon: PenTool,
      active: recorder.isDrawActive,
      onClick: recorder.toggleDraw,
    },
    {
      id: 'camera',
      label: t(lang, 'quickCamera'),
      icon: Camera,
      active: recorder.isCameraActive,
      onClick: recorder.toggleCamera,
    },
  ];

  const navTabs: { id: MainTab; label: string; icon: React.ComponentType<{ className?: string }> }[] = [
    { id: 'video', label: t(lang, 'tabVideo'), icon: Film },
    { id: 'image', label: t(lang, 'tabImage'), icon: ImageIcon },
    { id: 'tools', label: t(lang, 'tabTools'), icon: Wrench },
    { id: 'settings', label: t(lang, 'tabSettings'), icon: Settings },
  ];

  return (
    <div
      className="min-h-screen flex flex-col"
      style={{ backgroundColor: 'var(--m3-surface)', color: 'var(--m3-on-surface)' }}
    >
      {/* Top App Bar */}
      <header
        className="sticky top-0 z-20 border-b border-[var(--m3-outline-variant)]/50 backdrop-blur-md"
        style={{ backgroundColor: 'var(--m3-surface)' }}
      >
        <div className="max-w-2xl mx-auto px-4 py-3.5 flex items-center justify-between">
          <div className="flex items-center gap-2.5">
            <img
              src="/logo.png"
              alt={t(lang, 'appName')}
              className="w-8 h-8 rounded-xl object-cover shadow-xs"
            />
            <h1 className="text-xl font-bold font-display tracking-tight">
              {t(lang, 'appName')}
            </h1>
          </div>

          <button
            type="button"
            onClick={() => setActiveTab('settings')}
            title={t(lang, 'settings')}
            className="w-10 h-10 rounded-full flex items-center justify-center transition-colors hover:brightness-95"
            style={{
              backgroundColor:
                activeTab === 'settings'
                  ? 'var(--m3-primary-container)'
                  : 'var(--m3-surface-container)',
              color:
                activeTab === 'settings'
                  ? 'var(--m3-primary)'
                  : 'var(--m3-on-surface)',
            }}
          >
            <Settings className="w-5 h-5" />
          </button>
        </div>
      </header>

      {/* Main Scrollable Content */}
      <main className="flex-1 w-full max-w-2xl mx-auto px-4 pt-4 pb-36">
        {/* 4 Circular Quick Action Buttons (Shown on Video & Image tabs) */}
        {(activeTab === 'video' || activeTab === 'image') && (
          <section className="mb-6">
            <div className="grid grid-cols-4 gap-2">
              {quickActions.map((item) => {
                const Icon = item.icon;
                return (
                  <button
                    key={item.id}
                    type="button"
                    onClick={item.onClick}
                    className="flex flex-col items-center gap-2 py-2 rounded-2xl transition-transform active:scale-95"
                  >
                    <span
                      className="w-14 h-14 rounded-full flex items-center justify-center shadow-xs border transition-colors"
                      style={{
                        backgroundColor: item.active
                          ? 'var(--m3-primary)'
                          : 'var(--m3-primary-container)',
                        borderColor: item.active
                          ? 'var(--m3-primary)'
                          : 'var(--m3-outline-variant)',
                        color: item.active ? 'var(--m3-on-primary)' : 'var(--m3-primary)',
                      }}
                    >
                      <Icon className="w-6 h-6" />
                    </span>
                    <span
                      className="text-xs font-medium text-center leading-tight line-clamp-1"
                      style={{
                        color: item.active ? 'var(--m3-primary)' : 'var(--m3-on-surface)',
                      }}
                    >
                      {item.label}
                    </span>
                  </button>
                );
              })}
            </div>
          </section>
        )}

        {/* Active Tab Body */}
        {activeTab === 'video' && (
          <section>
            <div className="flex items-center justify-between px-1 mb-3">
              <h2 className="text-base font-bold font-display">{t(lang, 'videosSection')}</h2>
              {videos.length > 0 && (
                <span
                  className="text-xs font-semibold px-2.5 py-0.5 rounded-full tabular-nums"
                  style={{
                    backgroundColor: 'var(--m3-primary-container)',
                    color: 'var(--m3-primary)',
                  }}
                >
                  {videos.length}
                </span>
              )}
            </div>
            <VideoList
              videos={videos}
              appLanguage={lang}
              onRename={handleRenameVideo}
              onDelete={handleDeleteVideo}
              onToast={showToast}
            />
          </section>
        )}

        {activeTab === 'image' && (
          <section>
            <div className="flex items-center justify-between px-1 mb-3">
              <h2 className="text-base font-bold font-display">{t(lang, 'screenshotsSection')}</h2>
              {screenshots.length > 0 && (
                <span
                  className="text-xs font-semibold px-2.5 py-0.5 rounded-full tabular-nums"
                  style={{
                    backgroundColor: 'var(--m3-primary-container)',
                    color: 'var(--m3-primary)',
                  }}
                >
                  {screenshots.length}
                </span>
              )}
            </div>
            <ImageList
              screenshots={screenshots}
              appLanguage={lang}
              onDelete={handleDeleteScreenshot}
            />
          </section>
        )}

        {activeTab === 'tools' && (
          <ToolsView
            config={config}
            isCameraActive={recorder.isCameraActive}
            isDrawActive={recorder.isDrawActive}
            onToggleFloatingBar={handleToggleFloatingBar}
            onCaptureScreenshot={handleCaptureScreenshot}
            onToggleDraw={recorder.toggleDraw}
            onToggleCamera={recorder.toggleCamera}
            onUpdateConfig={updateConfig}
          />
        )}

        {activeTab === 'settings' && (
          <SettingsView
            config={config}
            onUpdateConfig={updateConfig}
            onPickFolder={handlePickFolder}
            onResetFolder={handleResetFolder}
            onOpenAbout={() => setAboutOpen(true)}
            embedded
          />
        )}
      </main>

      {/* Floating Record Extended FAB */}
      <div className="fixed bottom-20 inset-x-0 z-30 pointer-events-none">
        <div className="max-w-2xl mx-auto px-4 flex justify-end">
          <button
            type="button"
            onClick={recorder.isRecording ? recorder.stopRecording : recorder.startRecording}
            disabled={recorder.isStarting || recorder.isCountingDown}
            className="pointer-events-auto inline-flex items-center gap-2.5 px-5 py-3.5 rounded-full shadow-xl font-semibold text-sm transition-transform active:scale-95 disabled:opacity-60"
            style={{
              backgroundColor: 'var(--m3-primary)',
              color: 'var(--m3-on-primary)',
            }}
          >
            {recorder.isRecording ? (
              <>
                <Square className="w-4 h-4 fill-current" />
                <span className="tabular-nums">
                  {t(lang, 'recordStop')} · {formatDurationMs(recorder.elapsedMs)}
                </span>
              </>
            ) : (
              <>
                <ScreenRecordIcon className="w-5 h-5" />
                <span>{t(lang, 'recordStart')}</span>
              </>
            )}
          </button>
        </div>
      </div>

      {/* Bottom Navigation Bar (4 Tabs: Video, Image, Tools, Settings) */}
      <nav
        className="fixed bottom-0 inset-x-0 z-30 border-t border-[var(--m3-outline-variant)]/60 backdrop-blur-md"
        style={{ backgroundColor: 'var(--m3-surface)' }}
      >
        <div className="max-w-2xl mx-auto grid grid-cols-4 h-16">
          {navTabs.map((tab) => {
            const Icon = tab.icon;
            const selected = activeTab === tab.id;
            return (
              <button
                key={tab.id}
                type="button"
                onClick={() => setActiveTab(tab.id)}
                className="flex flex-col items-center justify-center gap-1 transition-colors"
              >
                <span
                  className="px-4 py-1 rounded-full transition-colors flex items-center justify-center"
                  style={{
                    backgroundColor: selected ? 'var(--m3-primary-container)' : 'transparent',
                    color: selected ? 'var(--m3-primary)' : 'var(--m3-on-surface-variant)',
                  }}
                >
                  <Icon className="w-5 h-5" />
                </span>
                <span
                  className="text-[11px] font-semibold"
                  style={{
                    color: selected ? 'var(--m3-primary)' : 'var(--m3-on-surface-variant)',
                  }}
                >
                  {tab.label}
                </span>
              </button>
            );
          })}
        </div>
      </nav>

      {/* Visual Touch Pointer Overlay during Recording */}
      {touchRipples.map((r) => (
        <div
          key={r.id}
          style={{ left: r.x - 18, top: r.y - 18, borderColor: 'var(--m3-primary)' }}
          className="fixed z-50 w-9 h-9 rounded-full border-2 bg-[var(--m3-primary)]/20 pointer-events-none animate-ping"
        />
      ))}

      {/* Floating Recording / Idle Overlay */}
      <FloatingOverlay
        config={config}
        overlayMode={recorder.overlayMode}
        elapsedMs={recorder.elapsedMs}
        isMuted={recorder.isMuted}
        isCameraActive={recorder.isCameraActive}
        isDrawActive={recorder.isDrawActive}
        onStartRecording={recorder.startRecording}
        onStopRecording={recorder.stopRecording}
        onTogglePause={recorder.togglePause}
        onToggleMute={recorder.toggleMute}
        onToggleCamera={recorder.toggleCamera}
        onToggleDraw={recorder.toggleDraw}
        onDismissFloatingBar={() => {
          updateConfig({ alwaysShowFloatingBar: false });
          showToast(t(lang, 'floatingBarHidden'));
        }}
      />

      {/* Countdown Overlay */}
      {recorder.isCountingDown && (
        <CountdownOverlay
          value={recorder.countdownValue}
          progress={recorder.countdownProgress}
          appLanguage={lang}
          onSkip={recorder.skipCountdown}
          onCancel={recorder.cancelCountdown}
        />
      )}

      {/* Floating Camera Preview Overlay */}
      {recorder.isCameraActive && (
        <CameraOverlay
          useFrontCamera={config.useFrontCamera}
          onToggleFrontCamera={() => updateConfig({ useFrontCamera: !config.useFrontCamera })}
          onClose={() => recorder.setIsCameraActive(false)}
          onError={(msg) => {
            recorder.setIsCameraActive(false);
            showToast(msg || t(lang, 'cameraUnavailable'));
          }}
        />
      )}

      {/* Fullscreen Drawing Overlay + Floating Toolbar */}
      {recorder.isDrawActive && <DrawOverlay onClose={() => recorder.setIsDrawActive(false)} />}

      {/* About View */}
      {aboutOpen && (
        <AboutView
          appLanguage={lang}
          onBack={() => setAboutOpen(false)}
          onToast={showToast}
        />
      )}

      {/* Workspace Capture Fallback Modal (when DisplayMedia is blocked in iframe) */}
      {workspacePromptOpen && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
          <div
            className="w-full max-w-sm rounded-[28px] p-6 shadow-2xl border border-[var(--m3-outline-variant)]"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <h3 className="text-lg font-bold font-display">Workspace Capture</h3>
            <p className="mt-2 text-sm" style={{ color: 'var(--m3-on-surface-variant)' }}>
              Screen capture permission was declined or blocked by the browser environment. Would you
              like to capture the interactive app workspace (including drawings and camera preview)
              instead?
            </p>
            <div className="mt-6 flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => handleWorkspacePromptResponse(false)}
                className="px-4 py-2 rounded-full text-sm font-medium hover:bg-black/5 dark:hover:bg-white/10"
              >
                {t(lang, 'cancel')}
              </button>
              <button
                type="button"
                onClick={() => handleWorkspacePromptResponse(true)}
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

      {/* Toast Banner */}
      {toastMsg && (
        <div className="fixed bottom-24 inset-x-0 z-50 flex justify-center px-4 pointer-events-none">
          <div className="px-4 py-2.5 rounded-full bg-zinc-900 text-white text-xs font-medium shadow-xl">
            {toastMsg}
          </div>
        </div>
      )}
    </div>
  );
}

export default App;
