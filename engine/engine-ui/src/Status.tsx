import type { ReactNode } from 'react';
import { useDelayed } from './useDelayed';

export function Loading() {
  const show = useDelayed(true, 200);
  return show ? <p className="pg-status" role="status">Chargement…</p> : null;
}

export function Empty({ children = 'Aucun élément' }: { children?: ReactNode }) {
  return <p className="pg-status pg-empty">{children}</p>;
}

export function ErrorMessage({ message }: { message: string }) {
  return <p className="pg-status pg-error" role="alert">{message}</p>;
}
