import { useEffect, useMemo, useState } from 'react';
import { PortailApp, type Edition } from '@portailgen/engine-ui';
import { createAtelierApi } from './atelierApi';
import { Console } from './Console';
import './atelier.css';

function useHash(): string {
  const [hash, setHash] = useState(window.location.hash);
  useEffect(() => {
    const on = () => setHash(window.location.hash);
    window.addEventListener('hashchange', on);
    return () => window.removeEventListener('hashchange', on);
  }, []);
  return hash;
}

export function AtelierApp() {
  const api = useMemo(() => createAtelierApi(), []);
  const edition = useMemo<Edition>(
    () => ({ apply: api.apply, columns: api.columns, values: api.values }),
    [api],
  );
  const [title, setTitle] = useState('Portail');
  const hash = useHash();
  const onConsole = hash === '#/atelier';

  useEffect(() => {
    api.projet().then((p) => setTitle(p.nom || 'Portail')).catch(() => {});
  }, [api, onConsole]);

  if (onConsole) return <Console api={api} onOpenPortal={() => { window.location.hash = '#/'; }} />;
  return (
    <>
      <div role="status" className="atelier-banner">
        <span>Mode édition — vos corrections sont enregistrées dans overrides.json</span>
        <a href="#/atelier">Retour à la console</a>
      </div>
      <PortailApp apiBaseUrl="/api/v1" title={title} edition={edition} />
    </>
  );
}
