import { useEffect, useState } from 'react';

/** Vrai seulement quand `active` dure depuis plus de `ms` (évite les clignotements de chargement). */
export function useDelayed(active: boolean, ms = 200): boolean {
  const [elapsed, setElapsed] = useState(false);
  useEffect(() => {
    if (!active) { setElapsed(false); return; }
    const t = setTimeout(() => setElapsed(true), ms);
    return () => clearTimeout(t);
  }, [active, ms]);
  return active && elapsed;
}
