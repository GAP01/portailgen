import { useTrail } from './TrailContext';

export interface BreadcrumbProps {
  onHome: () => void;
  onOpen: (table: string, id: string) => void;
}

export function Breadcrumb({ onHome, onOpen }: BreadcrumbProps) {
  const { trail, truncateTo, clear } = useTrail();
  return (
    <nav aria-label="Fil d'Ariane" className="pg-breadcrumb">
      <ol>
        <li>
          <button type="button" onClick={() => { clear(); onHome(); }}>Accueil</button>
        </li>
        {trail.map((e, i) => (
          <li key={e.table + '/' + e.id}>
            {i === trail.length - 1 ? (
              <span aria-current="page">{e.display}</span>
            ) : (
              <button type="button" onClick={() => { truncateTo(i); onOpen(e.table, e.id); }}>{e.display}</button>
            )}
          </li>
        ))}
      </ol>
    </nav>
  );
}
