import { createContext, useContext } from 'react';

export const THEME_STORAGE_KEY = 'autoapply-theme';

export const ThemeContext = createContext({
  theme: 'dark',
  resolvedTheme: 'dark',
  setTheme: () => {},
});

export function useTheme() {
  return useContext(ThemeContext);
}
