import { createContext, useContext } from 'react';

export const ToastContext = createContext({
  toast: {
    success: () => {},
    warning: () => {},
    error: () => {},
    info: () => {},
  },
});

export function useToast() {
  return useContext(ToastContext).toast;
}
