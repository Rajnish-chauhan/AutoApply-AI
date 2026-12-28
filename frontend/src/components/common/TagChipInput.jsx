import { useState } from 'react';
import { X } from 'lucide-react';
import { Input, Label } from '../ui/Input';

export function TagChipInput({
  label,
  hint,
  items = [],
  onChange,
  placeholder = 'Type a value and press Enter...',
}) {
  const [inputValue, setInputValue] = useState('');

  const addItem = (raw) => {
    const parts = raw
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);
    if (parts.length === 0) {
      setInputValue('');
      return;
    }
    const merged = [...items];
    for (const part of parts) {
      if (!merged.includes(part)) {
        merged.push(part);
      }
    }
    onChange(merged);
    setInputValue('');
  };

  const handleKeyDown = (e) => {
    if (e.key === 'Enter' || e.key === ',') {
      e.preventDefault();
      addItem(inputValue);
    } else if (e.key === 'Backspace' && !inputValue && items.length > 0) {
      onChange(items.slice(0, -1));
    }
  };

  const removeItem = (target) => {
    onChange(items.filter((item) => item !== target));
  };

  return (
    <div className="space-y-2">
      {label && <Label>{label}</Label>}
      {items.length > 0 && (
        <div className="flex flex-wrap gap-1.5">
          {items.map((item) => (
            <button
              key={item}
              type="button"
              onClick={() => removeItem(item)}
              title="Click to remove"
              className="inline-flex items-center gap-1 rounded-md border border-zinc-200 bg-zinc-100 px-2.5 py-1 text-xs font-medium text-zinc-800 transition-colors hover:border-rose-300 hover:bg-rose-50 hover:text-rose-700 dark:border-zinc-700/80 dark:bg-zinc-800/80 dark:text-zinc-200 dark:hover:border-rose-500/30 dark:hover:bg-rose-500/10 dark:hover:text-rose-300 cursor-pointer"
            >
              <span>{item}</span>
              <X className="w-3 h-3 text-zinc-500 dark:text-zinc-400" />
            </button>
          ))}
        </div>
      )}
      <Input
        type="text"
        value={inputValue}
        onChange={(e) => setInputValue(e.target.value)}
        onKeyDown={handleKeyDown}
        onBlur={() => {
          if (inputValue.trim()) addItem(inputValue);
        }}
        placeholder={placeholder}
      />
      {hint && <p className="text-[11px] text-zinc-500">{hint}</p>}
    </div>
  );
}
