import React, { useState } from 'react';
import { Download, Image as ImageIcon, Trash2, X } from 'lucide-react';
import { ScreenshotFile } from '../types/recorder';
import { t } from '../utils/i18n';

interface ImageListProps {
  screenshots: ScreenshotFile[];
  appLanguage: string;
  onDelete: (id: string) => Promise<void>;
}

export const ImageList: React.FC<ImageListProps> = ({
  screenshots,
  appLanguage,
  onDelete,
}) => {
  const [previewItem, setPreviewItem] = useState<ScreenshotFile | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<ScreenshotFile | null>(null);

  const handleDownload = (item: ScreenshotFile) => {
    const a = document.createElement('a');
    a.href = item.dataUrl;
    a.download = item.name;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
  };

  if (screenshots.length === 0) {
    return (
      <div className="flex flex-col items-center justify-center py-14 px-6 text-center">
        <div
          className="w-16 h-16 rounded-2xl flex items-center justify-center mb-4"
          style={{
            backgroundColor: 'var(--m3-primary-container)',
            color: 'var(--m3-primary)',
          }}
        >
          <ImageIcon className="w-8 h-8" />
        </div>
        <p className="text-base font-semibold font-display">{t(appLanguage, 'emptyImagesTitle')}</p>
        <p className="mt-1 text-sm" style={{ color: 'var(--m3-on-surface-variant)' }}>
          {t(appLanguage, 'emptyImagesSubtitle')}
        </p>
      </div>
    );
  }

  return (
    <>
      <div className="grid grid-cols-2 sm:grid-cols-3 gap-3">
        {screenshots.map((shot) => {
          const kb = Math.max(1, Math.round(shot.size / 1024));
          return (
            <div
              key={shot.id}
              onClick={() => setPreviewItem(shot)}
              className="group rounded-[20px] overflow-hidden border border-[var(--m3-outline-variant)]/60 cursor-pointer transition-transform active:scale-[0.99]"
              style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
            >
              <div className="relative aspect-video bg-zinc-900 overflow-hidden">
                <img
                  src={shot.dataUrl}
                  alt={shot.name}
                  className="w-full h-full object-cover"
                />
              </div>
              <div className="p-2.5 flex items-center justify-between gap-2">
                <div className="min-w-0">
                  <p className="text-xs font-semibold truncate">
                    {shot.name.replace(/\.png$/i, '')}
                  </p>
                  <p className="text-[11px]" style={{ color: 'var(--m3-on-surface-variant)' }}>
                    {shot.width}×{shot.height} · {kb} KB
                  </p>
                </div>
                <div className="flex items-center gap-0.5 shrink-0" onClick={(e) => e.stopPropagation()}>
                  <button
                    type="button"
                    onClick={() => handleDownload(shot)}
                    title={t(appLanguage, 'download')}
                    className="w-7 h-7 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10"
                    style={{ color: 'var(--m3-on-surface-variant)' }}
                  >
                    <Download className="w-3.5 h-3.5" />
                  </button>
                  <button
                    type="button"
                    onClick={() => setDeleteTarget(shot)}
                    title={t(appLanguage, 'delete')}
                    className="w-7 h-7 rounded-full flex items-center justify-center hover:bg-black/5 dark:hover:bg-white/10 text-red-600 dark:text-red-400"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                  </button>
                </div>
              </div>
            </div>
          );
        })}
      </div>

      {/* Preview Modal */}
      {previewItem && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/80 p-4 backdrop-blur-xs"
          onClick={() => setPreviewItem(null)}
        >
          <div
            className="w-full max-w-3xl rounded-[24px] overflow-hidden shadow-2xl border border-white/15 bg-zinc-950"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between px-4 py-3 text-white border-b border-white/10">
              <p className="text-sm font-semibold truncate">{previewItem.name}</p>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  onClick={() => handleDownload(previewItem)}
                  className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-white/10"
                >
                  <Download className="w-4 h-4" />
                </button>
                <button
                  type="button"
                  onClick={() => setPreviewItem(null)}
                  className="w-9 h-9 rounded-full flex items-center justify-center hover:bg-white/10"
                >
                  <X className="w-4 h-4" />
                </button>
              </div>
            </div>
            <img
              src={previewItem.dataUrl}
              alt={previewItem.name}
              className="w-full max-h-[75vh] object-contain bg-black"
            />
          </div>
        </div>
      )}

      {/* Delete Confirmation */}
      {deleteTarget && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
          <div
            className="w-full max-w-sm rounded-[28px] p-6 shadow-2xl border border-[var(--m3-outline-variant)]"
            style={{ backgroundColor: 'var(--m3-surface-container-low)' }}
          >
            <h3 className="text-lg font-bold font-display">
              {t(appLanguage, 'deleteScreenshotTitle')}
            </h3>
            <p className="mt-2 text-sm" style={{ color: 'var(--m3-on-surface-variant)' }}>
              {t(appLanguage, 'deleteScreenshotMsg')}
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
