import { createContext, useContext } from 'react';

export const ToastContext = createContext({
  toast: {
    success: () => {},
    error: () => {},
    info: () => {},
  },
});

export function useToast() {
  return useContext(ToastContext).toast;
}
