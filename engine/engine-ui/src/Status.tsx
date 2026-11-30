import type { ReactNode } from 'react';
import { navigate } from './router';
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

/** Élément introuvable (ligne ou lien inconnu) avec retour à l'accueil. */
export function NotFound() {
  return (
    <div className="pg-status pg-error" role="alert">
      <p>Élément introuvable</p>
      <button type="button" className="pg-link" onClick={() => navigate({ kind: 'home' })}>Retour à l’accueil</button>
    </div>
  );
}
