import React, { useState } from 'react';
import {
  ArrowLeft,
  ChevronRight,
  Coffee,
  ExternalLink,
  Mail,
  RefreshCw,
  Send,
  ShieldCheck,
} from 'lucide-react';
import { t } from '../utils/i18n';
import { GithubIcon } from './Icons';

interface AboutViewProps {
  appLanguage: string;
  onBack: () => void;
  onToast: (message: string) => void;
}

interface UpdateReleaseInfo {
  tagName: string;
  notes: string;
  url: string;
}

const APP_VERSION = '5.2';
const GITHUB_REPO_URL = 'https://github.com/muhammadhaseebiqbal-dev/Screen-Recorder';
const GITHUB_API_LATEST =
  'https://api.github.com/repos/muhammadhaseebiqbal-dev/Screen-Recorder/releases/latest';

function isNewerVersion(latestTag: string, current: string): boolean {
  const clean = (v: string) => v.replace(/^v/i, '').split('.').map((n) => parseInt(n, 10) || 0);
  const a = clean(latestTag);
  const b = clean(current);
  const len = Math.max(a.length, b.length);
  for (let i = 0; i < len; i++) {
    const x = a[i] ?? 0;
    const y = b[i] ?? 0;
    if (x > y) return true;
    if (x < y) return false;
  }
  return false;
}

const AvatarImage: React.FC<{ src: string; name: string }> = ({ src, name }) => {
  const [failed, setFailed] = useState(false);
  const initials = name
    .split(' ')
    .map((p) => p[0])
    .join('')
    .slice(0, 2)
    .toUpperCase();

  if (failed) {
    return (
      <div
        className="w-12 h-12 rounded-full flex items-center justify-center font-bold text-sm shrink-0"
        style={{
          backgroundColor: 'var(--m3-primary-container)',
          color: 'var(--m3-on-primary-container)',
        }}
      >
        {initials}
      </div>
    );
  }
  return (
    <img
      src={src}
      alt={name}
      onError={() => setFailed(true)}
      className="w-12 h-12 rounded-full object-cover shrink-0 border border-[var(--m3-outline-variant)]"
    />
  );
};

export const AboutView: React.FC<AboutViewProps> = ({ appLanguage, onBack, onToast }) => {
  const [checking, setChecking] = useState(false);
  const [updateInfo, setUpdateInfo] = useState<UpdateReleaseInfo | null>(null);

  const handleCheckUpdates = async () => {
    if (checking) return;
    setChecking(true);
    try {
      const res = await fetch(GITHUB_API_LATEST, {
        headers: { Accept: 'application/vnd.github+json' },
      });
      if (!res.ok) throw new Error('HTTP error');
      const data = (await res.json()) as {
        tag_name?: string;
        body?: string;
        html_url?: string;
      };
      const tag = data.tag_name || APP_VERSION;
      if (isNewerVersion(tag, APP_VERSION)) {
        setUpdateInfo({
          tagName: tag,
          notes: data.body || 'New release available on GitHub.',
          url: data.html_url || `${GITHUB_REPO_URL}/releases/latest`,
        });
      } else {
        onToast(t(appLanguage, 'latestVersion'));
      }
    } catch {
      onToast(t(appLanguage, 'updateError'));
    } finally {
      setChecking(false);
    }
  };

  const openSourceLibraries = [
    {
      name: 'React & Vite',
      description: 'Modern component architecture and fast web bundling',
      url: 'https://react.dev',
    },
    {
      name: 'Tailwind CSS',
      description: 'Utility-first styling and Material 3 color token system',
      url: 'https://tailwindcss.com',
    },
    {
      name: 'Lucide Icons',
      description: 'Crisp open-source vector iconography',
      url: 'https://lucide.dev',
    },
    {
      name: 'Web MediaRecorder & Canvas APIs',
      description: 'Display capture, Web Audio mixing, and on-screen drawing',
      url: 'https://developer.mozilla.org/docs/Web/API/MediaRecorder',
    },
  ];

  return (
    <div
      className="fixed inset-0 z-50 overflow-y-auto"
      style={{ backgroundColor: 'var(--m3-surface)', color: 'var(--m3-on-surface)' }}
    >
      {/* Sticky Top Toolbar */}
      <header
        className="sticky top-0 z-10 flex items-center gap-3 px-4 py-3.5 border-b border-[var(--m3-outline-variant)]/50 backdrop-blur-md"
        style={{ backgroundColor: 'var(--m3-surface)' }}
      >
        <button
          type="button"
          onClick={onBack}
          aria-label="Back"
          className="w-10 h-10 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10 transition-colors"
        >
          <ArrowLeft className="w-5 h-5 rtl:rotate-180" />
        </button>
        <h1 className="text-xl font-bold font-display">{t(appLanguage, 'about')}</h1>
      </header>

      <div className="max-w-2xl mx-auto px-4 py-5 space-y-6 pb-16">
        {/* App Overview Card */}
        <section
          className="m3-card-single p-5 border border-[var(--m3-outline-variant)]/50"
          style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
        >
          <div className="flex items-center gap-4">
            <img
              src="/logo.png"
              alt={t(appLanguage, 'appName')}
              className="w-16 h-16 rounded-[18px] object-cover shadow-sm border border-[var(--m3-outline-variant)]/40"
            />
            <div>
              <h2 className="text-xl font-bold font-display">{t(appLanguage, 'appName')}</h2>
              <p className="text-sm font-medium" style={{ color: 'var(--m3-primary)' }}>
                v{APP_VERSION}
              </p>
            </div>
          </div>

          <p className="mt-4 text-sm leading-relaxed" style={{ color: 'var(--m3-on-surface-variant)' }}>
            {t(appLanguage, 'aboutDescription')}
          </p>

          <div className="mt-4 flex flex-wrap gap-2">
            <span
              className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-medium"
              style={{
                backgroundColor: 'var(--m3-primary-container)',
                color: 'var(--m3-on-primary-container)',
              }}
            >
              <ShieldCheck className="w-3.5 h-3.5" />
              Privacy First
            </span>
            <span
              className="inline-flex items-center px-3 py-1 rounded-full text-xs font-medium"
              style={{
                backgroundColor: 'var(--m3-surface-container-high)',
                color: 'var(--m3-on-surface)',
              }}
            >
              GPL-3.0 Open Source
            </span>
          </div>

          <div className="mt-5 flex flex-wrap gap-2.5">
            <a
              href={GITHUB_REPO_URL}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-full text-sm font-semibold transition-opacity hover:opacity-90"
              style={{
                backgroundColor: 'var(--m3-primary)',
                color: 'var(--m3-on-primary)',
              }}
            >
              <GithubIcon className="w-4 h-4" />
              <span>GitHub</span>
              <ExternalLink className="w-3.5 h-3.5 opacity-80" />
            </a>

            <button
              type="button"
              onClick={handleCheckUpdates}
              disabled={checking}
              className="inline-flex items-center gap-2 px-4 py-2.5 rounded-full text-sm font-semibold border border-[var(--m3-outline-variant)] transition-colors hover:bg-black/5 dark:hover:bg-white/10 disabled:opacity-60"
              style={{
                backgroundColor: 'var(--m3-surface-container)',
                color: 'var(--m3-on-surface)',
              }}
            >
              <RefreshCw className={`w-4 h-4 ${checking ? 'animate-spin' : ''}`} />
              <span>{checking ? t(appLanguage, 'checkingUpdates') : 'Check for Updates'}</span>
            </button>
          </div>
        </section>

        {/* Maintainer */}
        <section>
          <div className="px-1 mb-2">
            <h3 className="text-sm font-bold" style={{ color: 'var(--m3-primary)' }}>
              {t(appLanguage, 'maintainerHeader')}
            </h3>
            <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
              {t(appLanguage, 'maintainerSub')}
            </p>
          </div>

          <div
            className="m3-card-single p-4 border border-[var(--m3-outline-variant)]/40 flex items-center justify-between gap-3"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3 min-w-0">
              <AvatarImage
                src="https://github.com/muhammadhaseebiqbal-dev.png"
                name="Haseeb Iqbal"
              />
              <div className="min-w-0">
                <p className="font-semibold text-sm truncate">Haseeb Iqbal</p>
                <p className="text-xs truncate" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  @muhammadhaseebiqbal-dev
                </p>
              </div>
            </div>
            <div className="flex items-center gap-1.5 shrink-0">
              <a
                href="https://buymeacoffee.com/haseebiqbal"
                target="_blank"
                rel="noopener noreferrer"
                title="Buy Me a Coffee"
                className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10"
                style={{ color: 'var(--m3-on-surface-variant)' }}
              >
                <Coffee className="w-4 h-4" />
              </a>
              <a
                href="https://github.com/muhammadhaseebiqbal-dev"
                target="_blank"
                rel="noopener noreferrer"
                title="GitHub"
                className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10"
                style={{ color: 'var(--m3-on-surface-variant)' }}
              >
                <GithubIcon className="w-4 h-4" />
              </a>
              <a
                href="mailto:contact@haseebiqbal.dev"
                title="Email"
                className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10"
                style={{ color: 'var(--m3-on-surface-variant)' }}
              >
                <Mail className="w-4 h-4" />
              </a>
            </div>
          </div>
        </section>

        {/* Contributors */}
        <section>
          <div className="px-1 mb-2">
            <h3 className="text-sm font-bold" style={{ color: 'var(--m3-primary)' }}>
              {t(appLanguage, 'contributorsHeader')}
            </h3>
            <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
              {t(appLanguage, 'contributorsSub')}
            </p>
          </div>

          <div
            className="m3-card-single p-4 border border-[var(--m3-outline-variant)]/40 flex items-center justify-between gap-3"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <div className="flex items-center gap-3 min-w-0">
              <AvatarImage
                src="https://github.com/ameermuawiya.png"
                name="Ameer Muawiya"
              />
              <div className="min-w-0">
                <p className="font-semibold text-sm truncate">Ameer Muawiya</p>
                <p className="text-xs truncate" style={{ color: 'var(--m3-on-surface-variant)' }}>
                  @ameermuawiya
                </p>
              </div>
            </div>
            <div className="flex items-center gap-1.5 shrink-0">
              <a
                href="https://buymeacoffee.com/ameermuawiya"
                target="_blank"
                rel="noopener noreferrer"
                title="Buy Me a Coffee"
                className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10"
                style={{ color: 'var(--m3-on-surface-variant)' }}
              >
                <Coffee className="w-4 h-4" />
              </a>
              <a
                href="https://github.com/ameermuawiya"
                target="_blank"
                rel="noopener noreferrer"
                title="GitHub"
                className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10"
                style={{ color: 'var(--m3-on-surface-variant)' }}
              >
                <GithubIcon className="w-4 h-4" />
              </a>
              <a
                href="https://t.me/ameermuawiya"
                target="_blank"
                rel="noopener noreferrer"
                title="Telegram"
                className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10"
                style={{ color: 'var(--m3-on-surface-variant)' }}
              >
                <Send className="w-4 h-4" />
              </a>
            </div>
          </div>
        </section>

        {/* Open Source Libraries */}
        <section>
          <div className="px-1 mb-2">
            <h3 className="text-sm font-bold" style={{ color: 'var(--m3-primary)' }}>
              {t(appLanguage, 'librariesHeader')}
            </h3>
            <p className="text-xs" style={{ color: 'var(--m3-on-surface-variant)' }}>
              {t(appLanguage, 'librariesSub')}
            </p>
          </div>

          <div className="space-y-0.5">
            {openSourceLibraries.map((lib, idx) => {
              const shapeClass =
                openSourceLibraries.length === 1
                  ? 'm3-card-single'
                  : idx === 0
                  ? 'm3-card-first'
                  : idx === openSourceLibraries.length - 1
                  ? 'm3-card-last'
                  : 'm3-card-middle';
              return (
                <a
                  key={lib.name}
                  href={lib.url}
                  target="_blank"
                  rel="noopener noreferrer"
                  className={`${shapeClass} p-4 flex items-center justify-between gap-3 border border-[var(--m3-outline-variant)]/40 hover:brightness-98 transition-all`}
                  style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
                >
                  <div className="min-w-0">
                    <p className="font-semibold text-sm">{lib.name}</p>
                    <p className="text-xs truncate" style={{ color: 'var(--m3-on-surface-variant)' }}>
                      {lib.description}
                    </p>
                  </div>
                  <ChevronRight className="w-4 h-4 shrink-0" style={{ color: 'var(--m3-on-surface-variant)' }} />
                </a>
              );
            })}
          </div>
        </section>
      </div>

      {/* Update Available Dialog */}
      {updateInfo && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
          <div
            className="w-full max-w-md rounded-[28px] p-6 shadow-2xl border border-[var(--m3-outline-variant)]"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <h3 className="text-lg font-bold font-display">
              {t(appLanguage, 'updateDialogTitle')} ({updateInfo.tagName})
            </h3>
            <p
              className="mt-3 text-sm whitespace-pre-wrap max-h-60 overflow-y-auto"
              style={{ color: 'var(--m3-on-surface-variant)' }}
            >
              {updateInfo.notes}
            </p>
            <div className="mt-6 flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setUpdateInfo(null)}
                className="px-4 py-2 rounded-full text-sm font-medium hover:bg-black/5 dark:hover:bg-white/10"
              >
                {t(appLanguage, 'close')}
              </button>
              <a
                href={updateInfo.url}
                target="_blank"
                rel="noopener noreferrer"
                className="px-5 py-2 rounded-full text-sm font-semibold"
                style={{
                  backgroundColor: 'var(--m3-primary)',
                  color: 'var(--m3-on-primary)',
                }}
              >
                {t(appLanguage, 'download')}
              </a>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
