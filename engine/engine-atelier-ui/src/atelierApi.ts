import type { Correction, EditColumn } from '@portailgen/engine-ui';

export interface Source {
  type: 'ddl' | 'mcd' | 'jdbc';
  path?: string;
  jdbcUrl?: string;
  user?: string;
  schema?: string;
}

export interface Bilan {
  tables: number;
  columns: number;
  links: number;
  centralTable: string | null;
  warnings: string[];
}

export interface ProjectInfo {
  nom: string | null;
  source: Source | null;
  base: string | null;
  schema: string | null;
  etat: 'analyse' | 'metamodele' | 'vide';
  bilan: Bilan | null;
}

export interface Change {
  table: string;
  colonne: string | null;
  avant: string | null;
  apres: string | null;
}

export interface ImportPreview {
  lignes: number;
  changements: Change[];
  rejetees: string[];
}

export type SeedState = 'IDLE' | 'RUNNING' | 'DONE' | 'FAILED' | 'REFUSED';

export interface SeedStatus {
  state: SeedState;
  message: string | null;
  warnings: string[];
}

export interface SeedRequest {
  rows?: number;
  seed?: number;
  force?: boolean;
}

export interface AtelierApi {
  projet(): Promise<ProjectInfo>;
  analyse(source: Source, password?: string): Promise<Bilan>;
  apply(c: Correction): Promise<string[]>;
  previewCsv(text: string): Promise<ImportPreview>;
  importCsv(text: string): Promise<string[]>;
  columns(table: string): Promise<EditColumn[]>;
  values(table: string, column: string): Promise<{ value: string; count: number }[]>;
  seed(req: SeedRequest): Promise<SeedStatus>;
  seedState(): Promise<SeedStatus>;
}

export function createAtelierApi(base = '/atelier/api'): AtelierApi {
  async function call<T>(method: string, path: string, body?: string, contentType = 'application/json'): Promise<T> {
    let res: Response;
    try {
      res = await fetch(base + path, {
        method,
        headers: body === undefined ? undefined : { 'Content-Type': contentType },
        body,
      });
    } catch {
      throw new Error("L'atelier ne répond pas.");
    }
    if (!res.ok) {
      let message = `Erreur ${res.status}`;
      try {
        const j = await res.json();
        if (j && typeof j.message === 'string') message = j.message;
      } catch { /* corps non JSON : message par défaut */ }
      throw new Error(message);
    }
    return (await res.json()) as T;
  }
  const json = (o: unknown) => JSON.stringify(o);
  const seg = encodeURIComponent;
  return {
    projet: () => call('GET', '/projet'),
    analyse: (source, password) => call('POST', '/analyse', json({ source, password })),
    apply: async (c) => (await call<{ warnings: string[] }>('PUT', '/corrections', json(c))).warnings,
    previewCsv: (text) => call('POST', '/import/apercu', text, 'text/csv; charset=utf-8'),
    importCsv: async (text) => (await call<{ warnings: string[] }>('POST', '/import', text, 'text/csv; charset=utf-8')).warnings,
    columns: (t) => call('GET', `/tables/${seg(t)}`),
    values: (t, c) => call('GET', `/tables/${seg(t)}/colonnes/${seg(c)}/valeurs`),
    seed: (req) => call('POST', '/seed', json(req)),
    seedState: () => call('GET', '/seed'),
  };
}
