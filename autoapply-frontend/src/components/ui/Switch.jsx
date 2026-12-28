export function Switch({ checked = false, onChange, label, description, disabled = false }) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      disabled={disabled}
      onClick={() => onChange && onChange(!checked)}
      className="flex items-start justify-between gap-4 w-full text-left cursor-pointer disabled:cursor-not-allowed disabled:opacity-50 group"
    >
      <div className="space-y-0.5">
        {label && (
          <span className="block text-sm font-medium text-zinc-800 group-hover:text-zinc-950 dark:text-zinc-200 dark:group-hover:text-zinc-50">
            {label}
          </span>
        )}
        {description && (
          <span className="block text-xs text-zinc-500 dark:text-zinc-400 leading-relaxed">{description}</span>
        )}
      </div>
      <span
        className={`relative inline-flex h-5 w-9 shrink-0 items-center rounded-full border transition-colors duration-150 ${
          checked
            ? 'bg-zinc-900 border-zinc-900 dark:bg-zinc-50 dark:border-zinc-50'
            : 'bg-zinc-200 border-zinc-300 dark:bg-zinc-800 dark:border-zinc-700'
        }`}
      >
        <span
          className={`inline-block h-3.5 w-3.5 rounded-full transition-transform duration-150 ${
            checked
              ? 'translate-x-4 bg-white dark:bg-zinc-950'
              : 'translate-x-0.5 bg-zinc-500 dark:bg-zinc-300'
          }`}
        />
      </span>
    </button>
  );
}
