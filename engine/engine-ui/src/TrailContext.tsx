import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';

export interface TrailEntry { table: string; id: string; display: string }

const STORAGE_KEY = 'portailgen.trail';

function load(): TrailEntry[] {
  try {
    const raw = sessionStorage.getItem(STORAGE_KEY);
    const parsed: unknown = raw ? JSON.parse(raw) : [];
    return Array.isArray(parsed) ? (parsed as TrailEntry[]) : [];
  } catch {
    return [];
  }
}

function save(trail: TrailEntry[]) {
  try {
    sessionStorage.setItem(STORAGE_KEY, JSON.stringify(trail));
  } catch {
    /* stockage indisponible : le fil reste en mémoire */
  }
}

/** Règle unique : un élément déjà présent tronque le fil jusqu'à lui, sinon il est ajouté en fin. */
export function visit(trail: TrailEntry[], entry: TrailEntry): TrailEntry[] {
  const i = trail.findIndex((e) => e.table === entry.table && e.id === entry.id);
  return i >= 0 ? [...trail.slice(0, i), entry] : [...trail, entry];
}

export interface TrailValue {
  trail: TrailEntry[];
  visit: (entry: TrailEntry) => void;
  /** Tronque le fil après l'entrée d'index donné. */
  truncateTo: (index: number) => void;
  clear: () => void;
}

const Ctx = createContext<TrailValue | null>(null);

export function TrailProvider({ children }: { children: ReactNode }) {
  const [trail, setTrail] = useState<TrailEntry[]>(load);
  const update = useCallback((fn: (t: TrailEntry[]) => TrailEntry[]) => {
    setTrail((t) => {
      const next = fn(t);
      save(next);
      return next;
    });
  }, []);
  const visitEntry = useCallback((entry: TrailEntry) => update((t) => visit(t, entry)), [update]);
  const truncateTo = useCallback((index: number) => update((t) => t.slice(0, index + 1)), [update]);
  const clear = useCallback(() => update((t) => (t.length ? [] : t)), [update]);
  const value = useMemo<TrailValue>(
    () => ({ trail, visit: visitEntry, truncateTo, clear }),
    [trail, visitEntry, truncateTo, clear],
  );
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useTrail(): TrailValue {
  const v = useContext(Ctx);
  if (!v) throw new Error('useTrail doit être utilisé dans un TrailProvider');
  return v;
}
