const BASE_CONTROL =
  'w-full rounded-md border border-zinc-800 bg-zinc-950 px-3 py-2 text-sm text-zinc-100 placeholder:text-zinc-500 transition-colors duration-150 focus:outline-none focus:border-zinc-500 focus:ring-1 focus:ring-zinc-500 disabled:cursor-not-allowed disabled:opacity-50';

export function Label({ children, htmlFor, className = '' }) {
  return (
    <label htmlFor={htmlFor} className={`block text-xs font-medium text-zinc-300 ${className}`}>
      {children}
    </label>
  );
}

export function Input({ className = '', ...props }) {
  return <input className={`${BASE_CONTROL} ${className}`} {...props} />;
}

export function Textarea({ className = '', rows = 3, ...props }) {
  return <textarea rows={rows} className={`${BASE_CONTROL} resize-y ${className}`} {...props} />;
}

export function Select({ children, className = '', ...props }) {
  return (
    <select className={`${BASE_CONTROL} ${className}`} {...props}>
      {children}
    </select>
  );
}

export function Field({ label, hint, children, className = '' }) {
  return (
    <div className={`space-y-1.5 ${className}`}>
      {label && <Label>{label}</Label>}
      {children}
      {hint && <p className="text-[11px] text-zinc-500 leading-relaxed">{hint}</p>}
    </div>
  );
}
