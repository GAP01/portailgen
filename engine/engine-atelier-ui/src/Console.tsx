import { useEffect, useRef, useState } from 'react';
import type { AtelierApi, Bilan, ProjectInfo, SeedStatus, Source } from './atelierApi';
import { ImportCsv } from './ImportCsv';
import { Warnings } from './Warnings';
import './atelier.css';

const SEED_POLL_MS = 2000;

export function Console({ api, onOpenPortal }: { api: AtelierApi; onOpenPortal?: () => void }) {
  const [projet, setProjet] = useState<ProjectInfo | null>(null);
  const [type, setType] = useState<Source['type']>('ddl');
  const [path, setPath] = useState('');
  const [jdbcUrl, setJdbcUrl] = useState('');
  const [user, setUser] = useState('');
  const [schema, setSchema] = useState('');
  const [password, setPassword] = useState('');
  const [bilan, setBilan] = useState<Bilan | null>(null);
  const [analyseError, setAnalyseError] = useState<string | null>(null);
  const [analysing, setAnalysing] = useState(false);
  const [rows, setRows] = useState('10000');
  const [seed, setSeed] = useState<SeedStatus | null>(null);
  const [seedError, setSeedError] = useState<string | null>(null);
  const alive = useRef(true);

  useEffect(() => {
    alive.current = true;
    api.projet().then((p) => {
      if (!alive.current) return;
      setProjet(p);
      if (p.bilan) setBilan(p.bilan);
      if (p.source) {
        setType(p.source.type);
        setPath(p.source.path ?? '');
        setJdbcUrl(p.source.jdbcUrl ?? '');
        setUser(p.source.user ?? '');
        setSchema(p.source.schema ?? '');
      }
    }).catch(() => { /* projet facultatif à l'affichage */ });
    api.seedState().then((s) => { if (alive.current && s.state === 'RUNNING') setSeed(s); }).catch(() => {});
    return () => { alive.current = false; };
  }, [api]);

  // Interroge l'état de la génération toutes les 2 s tant qu'elle tourne.
  const running = seed?.state === 'RUNNING';
  useEffect(() => {
    if (!running) return;
    const id = setInterval(() => {
      api.seedState().then((s) => { if (alive.current) setSeed(s); })
        .catch((e: Error) => { if (alive.current) { setSeedError(e.message); setSeed(null); } });
    }, SEED_POLL_MS);
    return () => clearInterval(id);
  }, [api, running]);

  async function analyse() {
    setAnalysing(true);
    setAnalyseError(null);
    const source: Source = type === 'jdbc'
      ? { type, jdbcUrl, user, schema }
      : { type, path };
    try {
      setBilan(await api.analyse(source, type === 'jdbc' ? password : undefined));
    } catch (e) {
      setAnalyseError((e as Error).message);
    } finally {
      setPassword(''); // le mot de passe n'est jamais conservé
      setAnalysing(false);
    }
  }

  async function startSeed(force: boolean) {
    setSeedError(null);
    // « 10 000 » : espaces, insécables et fines insécables (séparateurs de milliers français) ignorés.
    const digits = rows.replace(/[\s\u00a0\u202f]/g, '');
    const n = /^\d+$/.test(digits) ? Number(digits) : NaN;
    if (!Number.isSafeInteger(n) || n < 1) {
      setSeedError(`Nombre de personnes invalide : « ${rows} » (nombre entier, au moins 1).`);
      return;
    }
    try {
      setSeed(await api.seed({ rows: n, force }));
    } catch (e) {
      setSeedError((e as Error).message);
    }
  }

  function overwrite() {
    if (window.confirm('Les données existantes de la base de démonstration seront remplacées. Continuer ?')) {
      void startSeed(true);
    }
  }

  return (
    <div className="pg-app atelier-console">
      <header className="atelier-bar">
        <h1>Atelier PortailGen</h1>
        {projet?.nom && <span className="atelier-project">{projet.nom}</span>}
      </header>
      <main className="atelier-page"><div className="atelier-grid">

      <section className="atelier-card">
        <h2>① Source</h2>
        <fieldset>
          <legend>Type de source</legend>
          <label><input type="radio" name="type" checked={type === 'ddl'} onChange={() => setType('ddl')} /> Script DDL Oracle</label>
          <label><input type="radio" name="type" checked={type === 'mcd'} onChange={() => setType('mcd')} /> MCD NatStar</label>
          <label><input type="radio" name="type" checked={type === 'jdbc'} onChange={() => setType('jdbc')} /> Base PostgreSQL</label>
        </fieldset>
        {type === 'jdbc' ? (
          <div>
            <label>URL JDBC <input value={jdbcUrl} onChange={(e) => setJdbcUrl(e.target.value)} /></label>
            <label>Utilisateur <input value={user} onChange={(e) => setUser(e.target.value)} /></label>
            <label>Schéma <input value={schema} onChange={(e) => setSchema(e.target.value)} /></label>
            <label>Mot de passe <input type="password" autoComplete="off" value={password} onChange={(e) => setPassword(e.target.value)} /></label>
          </div>
        ) : (
          <label>Chemin du fichier <input value={path} onChange={(e) => setPath(e.target.value)} /></label>
        )}
        <button type="button" disabled={analysing} onClick={() => void analyse()}>Analyser</button>
        {analyseError && <p role="alert" className="atelier-error">{analyseError}</p>}
        {bilan && (
          <div>
            <p className="atelier-summary">✔ {bilan.tables} tables · {bilan.columns} colonnes · {bilan.links} liens détectés · {bilan.warnings.length} avertissements</p>
            <Warnings items={bilan.warnings} />
          </div>
        )}
      </section>

      <section className="atelier-card">
        <h2>② Données de démonstration</h2>
        {projet?.base && <p>Base : {projet.base}{projet.schema ? ` / ${projet.schema}` : ''}</p>}
        <label>Nombre de personnes <input inputMode="numeric" value={rows} onChange={(e) => setRows(e.target.value)} /></label>
        <button type="button" disabled={running} onClick={() => void startSeed(false)}>Générer les données</button>
        <p className="atelier-hint">Facultatif si la base contient déjà les données.</p>
        {seedError && <p role="alert" className="atelier-error">{seedError}</p>}
        {seed?.state === 'RUNNING' && <p role="status">Génération en cours…</p>}
        {seed?.state === 'DONE' && <p role="status">{seed.message}</p>}
        {seed?.state === 'FAILED' && <p role="alert" className="atelier-error">{seed.message}</p>}
        {seed?.state === 'REFUSED' && (
          <div role="alert">
            <p>{seed.message}</p>
            <button type="button" className="atelier-secondary" onClick={overwrite}>Écraser quand même</button>
          </div>
        )}
        {seed && <Warnings items={seed.warnings} />}
      </section>

      <section className="atelier-card">
        <h2>③ Libellés</h2>
        <ImportCsv api={api} />
      </section>

      <section className="atelier-card">
        <h2>④ Portail</h2>
        <button type="button" onClick={onOpenPortal ?? (() => { window.location.hash = '#/'; })}>Ouvrir le portail en mode édition →</button>
      </section>
      </div></main>
    </div>
  );
}
