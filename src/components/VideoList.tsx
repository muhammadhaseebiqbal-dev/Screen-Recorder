import React, { useEffect, useState } from 'react';
import {
  Download,
  Edit3,
  Film,
  MoreVertical,
  Play,
  Share2,
  Trash2,
  X,
} from 'lucide-react';
import { VideoFile } from '../types/recorder';
import { t } from '../utils/i18n';
import { formatDurationMs, getVideoBlob } from '../utils/videoStore';

interface VideoListProps {
  videos: VideoFile[];
  appLanguage: string;
  onRename: (id: string, newTitle: string) => Promise<void>;
  onDelete: (id: string) => Promise<void>;
  onToast: (message: string) => void;
}

export const VideoList: React.FC<VideoListProps> = ({
  videos,
  appLanguage,
  onRename,
  onDelete,
  onToast,
}) => {
  const [menuOpenId, setMenuOpenId] = useState<string | null>(null);
  const [playingVideo, setPlayingVideo] = useState<{ file: VideoFile; url: string } | null>(null);
  const [renameTarget, setRenameTarget] = useState<VideoFile | null>(null);
  const [renameInput, setRenameInput] = useState('');
  const [deleteTarget, setDeleteTarget] = useState<VideoFile | null>(null);

  useEffect(() => {
    const closeMenu = () => setMenuOpenId(null);
    if (menuOpenId) {
      window.addEventListener('click', closeMenu);
      return () => window.removeEventListener('click', closeMenu);
    }
  }, [menuOpenId]);

  useEffect(() => {
    return () => {
      if (playingVideo?.url) {
        URL.revokeObjectURL(playingVideo.url);
      }
    };
  }, [playingVideo]);

  const handlePlay = async (video: VideoFile) => {
    const blob = await getVideoBlob(video.id);
    if (!blob) {
      onToast('Video file could not be loaded');
      return;
    }
    const url = URL.createObjectURL(blob);
    setPlayingVideo({ file: video, url });
  };

  const handleShareOrDownload = async (video: VideoFile) => {
    const blob = await getVideoBlob(video.id);
    if (!blob) {
      onToast('Video file unavailable');
      return;
    }

    const file = new File([blob], video.name, { type: video.mimeType || 'video/webm' });
    if (navigator.canShare && navigator.canShare({ files: [file] }) && navigator.share) {
      try {
        await navigator.share({ files: [file], title: video.name });
        return;
      } catch {
        // Fallback to direct download if share dismissed/unsupported
      }
    }

    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = video.name;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  if (videos.length === 0) {
    return (
      <div className="flex flex-col items-center justify-center py-14 px-6 text-center">
        <div
          className="w-16 h-16 rounded-2xl flex items-center justify-center mb-4"
          style={{
            backgroundColor: 'var(--m3-primary-container)',
            color: 'var(--m3-primary)',
          }}
        >
          <Film className="w-8 h-8" />
        </div>
        <p className="text-base font-semibold font-display">{t(appLanguage, 'emptyTitle')}</p>
        <p className="mt-1 text-sm" style={{ color: 'var(--m3-on-surface-variant)' }}>
          {t(appLanguage, 'emptySubtitle')}
        </p>
      </div>
    );
  }

  return (
    <>
      <div className="space-y-0.5">
        {videos.map((video, idx) => {
          const shapeClass =
            videos.length === 1
              ? 'm3-card-single'
              : idx === 0
              ? 'm3-card-first'
              : idx === videos.length - 1
              ? 'm3-card-last'
              : 'm3-card-middle';
          const cleanTitle = video.name.replace(/\.(mp4|webm)$/i, '');
          const sizeMb = (video.size / (1024 * 1024)).toFixed(1);
          const dateStr = new Date(video.dateAdded * 1000).toLocaleDateString(undefined, {
            month: 'short',
            day: 'numeric',
          });

          return (
            <div
              key={video.id}
              onClick={() => handlePlay(video)}
              className={`${shapeClass} relative p-3 border border-[var(--m3-outline-variant)]/50 flex items-center gap-3.5 cursor-pointer hover:brightness-98 transition-all`}
              style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
            >
              {/* Thumbnail 72x56 */}
              <div className="relative w-[76px] h-[56px] rounded-[14px] overflow-hidden bg-zinc-900 shrink-0 flex items-center justify-center">
                {video.thumbnailDataUrl ? (
                  <img
                    src={video.thumbnailDataUrl}
                    alt={cleanTitle}
                    className="w-full h-full object-cover"
                  />
                ) : (
                  <Film className="w-6 h-6 text-white/50" />
                )}
                <div className="absolute inset-0 bg-black/20 flex items-center justify-center">
                  <div className="w-7 h-7 rounded-full bg-black/55 text-white flex items-center justify-center backdrop-blur-xs">
                    <Play className="w-3.5 h-3.5 fill-current ms-0.5" />
                  </div>
                </div>
                <span className="absolute bottom-1 end-1 px-1.5 py-0.5 rounded bg-black/75 text-[10px] font-semibold text-white tabular-nums leading-none">
                  {formatDurationMs(video.duration)}
                </span>
              </div>

              {/* Info */}
              <div className="flex-1 min-w-0">
                <p className="font-semibold text-sm truncate">{cleanTitle}</p>
                <div
                  className="mt-1 flex flex-wrap items-center gap-x-2 gap-y-0.5 text-xs"
                  style={{ color: 'var(--m3-on-surface-variant)' }}
                >
                  <span>{dateStr}</span>
                  <span>•</span>
                  <span className="tabular-nums">{sizeMb} MB</span>
                  {video.qualityFps && (
                    <>
                      <span>•</span>
                      <span
                        className="px-1.5 py-0.5 rounded-md text-[11px] font-medium"
                        style={{
                          backgroundColor: 'var(--m3-surface-container-high)',
                          color: 'var(--m3-on-surface)',
                        }}
                      >
                        {video.qualityFps}
                      </span>
                    </>
                  )}
                </div>
              </div>

              {/* 3-dot Menu */}
              <div className="relative shrink-0" onClick={(e) => e.stopPropagation()}>
                <button
                  type="button"
                  onClick={() => setMenuOpenId((prev) => (prev === video.id ? null : video.id))}
                  aria-label="Options"
                  className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10"
                  style={{ color: 'var(--m3-on-surface-variant)' }}
                >
                  <MoreVertical className="w-4 h-4" />
                </button>

                {menuOpenId === video.id && (
                  <div
                    className="absolute end-0 top-10 z-30 w-44 rounded-2xl shadow-xl border border-[var(--m3-outline-variant)] py-1.5 overflow-hidden"
                    style={{ backgroundColor: 'var(--m3-surface-container)' }}
                  >
                    <button
                      type="button"
                      onClick={() => {
                        setMenuOpenId(null);
                        setRenameInput(cleanTitle);
                        setRenameTarget(video);
                      }}
                      className="w-full px-3.5 py-2.5 text-start text-sm flex items-center gap-2.5 hover:bg-black/5 dark:hover:bg-white/10"
                    >
                      <Edit3 className="w-4 h-4" />
                      <span>{t(appLanguage, 'rename')}</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setMenuOpenId(null);
                        handleShareOrDownload(video);
                      }}
                      className="w-full px-3.5 py-2.5 text-start text-sm flex items-center gap-2.5 hover:bg-black/5 dark:hover:bg-white/10"
                    >
                      <Share2 className="w-4 h-4" />
                      <span>{t(appLanguage, 'share')}</span>
                    </button>
                    <button
                      type="button"
                      onClick={() => {
                        setMenuOpenId(null);
                        setDeleteTarget(video);
                      }}
                      className="w-full px-3.5 py-2.5 text-start text-sm flex items-center gap-2.5 hover:bg-black/5 dark:hover:bg-white/10 text-red-600 dark:text-red-400"
                    >
                      <Trash2 className="w-4 h-4" />
                      <span>{t(appLanguage, 'delete')}</span>
                    </button>
                  </div>
                )}
              </div>
            </div>
          );
        })}
      </div>

      {/* Inline Video Player Modal */}
      {playingVideo && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4 backdrop-blur-xs"
          onClick={() => setPlayingVideo(null)}
        >
          <div
            className="w-full max-w-3xl rounded-[24px] overflow-hidden shadow-2xl border border-white/15 bg-zinc-950"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between px-4 py-3 text-white border-b border-white/10">
              <p className="text-sm font-semibold truncate">{playingVideo.file.name}</p>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => handleShareOrDownload(playingVideo.file)}
                  title={t(appLanguage, 'download')}
                  className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-white/10"
                >
                  <Download className="w-4 h-4" />
                </button>
                <button
                  type="button"
                  onClick={() => setPlayingVideo(null)}
                  title={t(appLanguage, 'close')}
                  className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-white/10"
                >
                  <X className="w-4 h-4" />
                </button>
              </div>
            </div>
            <video
              src={playingVideo.url}
              controls
              autoPlay
              playsInline
              className="w-full max-h-[75vh] bg-black"
            />
          </div>
        </div>
      )}

      {/* Rename Modal */}
      {renameTarget && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
          <div
            className="w-full max-w-sm rounded-[28px] p-6 shadow-2xl border border-[var(--m3-outline-variant)]"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <h3 className="text-lg font-bold font-display">{t(appLanguage, 'renameTitle')}</h3>
            <label
              className="block mt-3 text-xs font-medium mb-1.5"
              style={{ color: 'var(--m3-on-surface-variant)' }}
            >
              {t(appLanguage, 'renameLabel')}
            </label>
            <input
              type="text"
              value={renameInput}
              onChange={(e) => setRenameInput(e.target.value)}
              autoFocus
              className="w-full px-3.5 py-2.5 rounded-xl border border-[var(--m3-outline)] bg-transparent text-sm focus:outline-none focus:border-[var(--m3-primary)]"
            />
            <div className="mt-6 flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setRenameTarget(null)}
                className="px-4 py-2 rounded-full text-sm font-medium hover:bg-black/5 dark:hover:bg-white/10"
              >
                {t(appLanguage, 'cancel')}
              </button>
              <button
                type="button"
                onClick={async () => {
                  const trimmed = renameInput.trim();
                  if (trimmed) {
                    await onRename(renameTarget.id, trimmed);
                  }
                  setRenameTarget(null);
                }}
                className="px-5 py-2 rounded-full text-sm font-semibold"
                style={{
                  backgroundColor: 'var(--m3-primary)',
                  color: 'var(--m3-on-primary)',
                }}
              >
                {t(appLanguage, 'ok')}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Delete Confirmation Modal */}
      {deleteTarget && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
          <div
            className="w-full max-w-sm rounded-[28px] p-6 shadow-2xl border border-[var(--m3-outline-variant)]"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <h3 className="text-lg font-bold font-display">{t(appLanguage, 'deleteTitle')}</h3>
            <p className="mt-2 text-sm" style={{ color: 'var(--m3-on-surface-variant)' }}>
              {t(appLanguage, 'deleteMsg')}
            </p>
            <div className="mt-6 flex items-center justify-end gap-2">
              <button
                type="button"
                onClick={() => setDeleteTarget(null)}
                className="px-4 py-2 rounded-full text-sm font-medium hover:bg-black/5 dark:hover:bg-white/10"
              >
                {t(appLanguage, 'cancel')}
              </button>
              <button
                type="button"
                onClick={async () => {
                  await onDelete(deleteTarget.id);
                  setDeleteTarget(null);
                }}
                className="px-5 py-2 rounded-full text-sm font-semibold bg-red-600 text-white hover:bg-red-700"
              >
                {t(appLanguage, 'delete')}
              </button>
            </div>
          </div>
        </div>
      )}
    </>
  );
};
