import { useState } from 'react';
import { X } from 'lucide-react';

export function TagChipInput({ label, items = [], onChange, placeholder = 'Type and press Enter or comma...' }) {
  const [inputValue, setInputValue] = useState('');

  const addItem = (raw) => {
    const val = raw.replace(/,/g, '').trim();
    if (val && !items.includes(val)) {
      onChange([...items, val]);
    }
    setInputValue('');
  };

  const handleKeyDown = (e) => {
    if (e.key === 'Enter' || e.key === ',') {
      e.preventDefault();
      addItem(inputValue);
    }
  };

  const removeItem = (target) => {
    onChange(items.filter((item) => item !== target));
  };

  return (
    <div className="space-y-2">
      {label && <label className="block text-xs font-semibold text-slate-400">{label}</label>}
      <div className="flex flex-wrap gap-2 min-h-[34px]">
        {items.map((item) => (
          <button
            key={item}
            type="button"
            onClick={() => removeItem(item)}
            className="inline-flex items-center gap-1.5 px-3 py-1 rounded-full text-xs font-semibold bg-indigo-950/90 text-indigo-200 border border-indigo-500/30 hover:bg-rose-600 hover:text-white hover:border-rose-500 transition cursor-pointer"
          >
            <span>{item}</span>
            <X className="w-3 h-3" />
          </button>
        ))}
      </div>
      <input
        type="text"
        value={inputValue}
        onChange={(e) => setInputValue(e.target.value)}
        onKeyDown={handleKeyDown}
        placeholder={placeholder}
        className="w-full rounded-lg bg-[#0c1220] border border-slate-800 px-3.5 py-2 text-sm text-slate-100 placeholder-slate-500 focus:outline-none focus:border-indigo-500"
      />
    </div>
  );
}
