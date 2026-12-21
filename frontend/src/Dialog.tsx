import { useEffect, useRef, type ReactNode } from 'react'
import { X } from 'lucide-react'

export function Dialog({ close, children }: { close: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const dialog = ref.current!
    dialog.showModal()
    return () => dialog.close()
  }, [])
  return (
    <dialog ref={ref} aria-labelledby="dialog-title" onCancel={close}
      onClick={event => { if (event.target === ref.current) close() }}>
      <div className="sheet">
        <button className="circle close" aria-label="Close" onClick={close}><X /></button>
        {children}
      </div>
    </dialog>
  )
}
