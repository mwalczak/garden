import { createContext, type ReactNode, useCallback, useContext, useEffect, useRef, useState } from 'react'

const ToastContext = createContext<(message: string) => void>(() => {})

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toast, setToast] = useState<{ message: string; id: number } | null>(null)
  const show = useCallback((message: string) => setToast((t) => ({ message, id: (t?.id ?? 0) + 1 })), [])
  useEffect(() => {
    if (!toast) return
    const timer = setTimeout(() => setToast(null), 6000)
    return () => clearTimeout(timer)
  }, [toast])
  return (
    <ToastContext value={show}>
      {children}
      <div className="toasts" role="status">
        {toast && (
          <div className="toast" key={toast.id}>
            {toast.message}
            <button className="icon" aria-label="Zamknij" onClick={() => setToast(null)}>✕</button>
          </div>
        )}
      </div>
    </ToastContext>
  )
}
export const useToast = () => useContext(ToastContext)

/** Runs an action, showing its error; `busy` while it runs. */
export function useAction() {
  const toast = useToast()
  const [busy, setBusy] = useState(false)
  const run = async (action: () => Promise<unknown>): Promise<boolean> => {
    setBusy(true)
    try {
      await action()
      return true
    } catch (e) {
      toast(e instanceof Error ? e.message : String(e))
      return false
    } finally {
      setBusy(false)
    }
  }
  return { busy, run }
}

/** A button for something that can't be undone: the first press asks, the second does it. */
export function ConfirmButton({ children, confirm, onConfirm, disabled }: {
  children: ReactNode
  confirm: string
  onConfirm: () => void
  disabled?: boolean
}) {
  const [asking, setAsking] = useState(false)
  return (
    <button
      type="button"
      className={asking ? 'danger solid' : 'danger'}
      disabled={disabled}
      onBlur={() => setAsking(false)}
      onClick={() => {
        if (asking) onConfirm()
        setAsking(!asking)
      }}
    >
      {asking ? confirm : children}
    </button>
  )
}

export function Dialog({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const dialog = ref.current
    dialog?.showModal()
    return () => dialog?.close()
  }, [])
  return (
    <dialog
      ref={ref}
      aria-label={title}
      onCancel={(e) => {
        e.preventDefault()
        onClose()
      }}
      onMouseDown={(e) => e.target === ref.current && onClose()}
    >
      <div className="dialog-body">
        <header>
          <h2>{title}</h2>
          <button type="button" className="icon" aria-label="Zamknij" onClick={onClose}>✕</button>
        </header>
        {children}
      </div>
    </dialog>
  )
}

export function Field({ label, children }: { label: string; children: ReactNode }) {
  return (
    <label className="field">
      <span>{label}</span>
      {children}
    </label>
  )
}

export function Loading() {
  return <p className="loading" role="status">Wczytuję…</p>
}

export function Failed({ message, retry }: { message: string; retry: () => void }) {
  return (
    <div className="empty">
      <p>{message}</p>
      <button onClick={retry}>Spróbuj ponownie</button>
    </div>
  )
}
