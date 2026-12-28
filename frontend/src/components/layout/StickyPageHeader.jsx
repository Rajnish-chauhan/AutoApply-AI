import { Save } from 'lucide-react';
import { Button } from '../ui/Button';

export function StickyPageHeader({
  title,
  icon: Icon,
  meta,
  saveLabel = 'Save Changes',
  saving = false,
  dirty = false,
}) {
  return (
    <div className="sticky top-14 z-10 -mx-4 md:-mx-6 px-4 md:px-6 py-3 bg-slate-50/95 dark:bg-[#09090b]/95 backdrop-blur-sm border-b border-zinc-200 dark:border-zinc-800/70 flex flex-wrap items-center justify-between gap-3">
      <div>
        <h1 className="text-xl font-semibold tracking-tight text-zinc-950 dark:text-zinc-50 inline-flex items-center gap-2.5">
          {Icon && <Icon className="w-5 h-5 text-zinc-500 dark:text-zinc-400 shrink-0" />}
          <span>{title}</span>
        </h1>
        {meta && <div className="mt-0.5">{meta}</div>}
      </div>

      <div className="flex items-center gap-3 shrink-0">
        <span
          aria-hidden={!dirty}
          className={`text-xs transition-opacity duration-150 ${
            dirty ? 'text-amber-600 dark:text-amber-400 opacity-100' : 'opacity-0 pointer-events-none select-none'
          }`}
        >
          Unsaved changes
        </span>
        <Button type="submit" icon={Save} loading={saving} className="min-w-[148px]">
          {saving ? 'Saving...' : saveLabel}
        </Button>
      </div>
    </div>
  );
}
