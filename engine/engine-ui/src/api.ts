export type FieldType = 'STRING' | 'TEXT' | 'INTEGER' | 'DECIMAL' | 'DATE' | 'TIMESTAMP' | 'BOOLEAN' | 'OTHER';

export interface ObjetInfo { name: string; label: string; central: boolean; openable: boolean }
export interface RowSummary { id: string | null; display: string }
export interface Page<T> { items: T[]; page: number; size: number; total: number }
export interface FieldData {
  name: string;
  label: string;
  type: FieldType;
  value: string | number | boolean | null;
  link: { table: string; id: string } | null;
}
export interface FicheData { table: string; tableLabel: string; id: string; display: string; fields: FieldData[] }
export interface RelationInfo {
  linkId: string;
  direction: 'PARENT' | 'CHILDREN';
  table: string;
  label: string;
  kind: string;
  count: number;
  /** PARENT : id de la ligne cible, null si absente ou valeur nulle. */
  id: string | null;
}

export class NotFoundError extends Error {
  constructor(message = 'Élément introuvable') {
    super(message);
    this.name = 'NotFoundError';
  }
}

export const PAGE_SIZE = 20;

export interface Api {
  objets(): Promise<ObjetInfo[]>;
  page(table: string, page: number): Promise<Page<RowSummary>>;
  fiche(table: string, id: string): Promise<FicheData>;
  relations(table: string, id: string): Promise<RelationInfo[]>;
  children(table: string, id: string, linkId: string, page: number): Promise<Page<RowSummary>>;
}

export function createApi(baseUrl: string): Api {
  const base = baseUrl.replace(/\/+$/, '');
  const enc = encodeURIComponent;
  async function get<T>(path: string): Promise<T> {
    const res = await fetch(base + path);
    if (res.status === 404) throw new NotFoundError();
    if (!res.ok) throw new Error(`Erreur ${res.status}`);
    return (await res.json()) as T;
  }
  const paging = (page: number) => `?page=${page}&size=${PAGE_SIZE}`;
  return {
    objets: () => get('/objets'),
    page: (table, page) => get(`/objets/${enc(table)}${paging(page)}`),
    fiche: (table, id) => get(`/objets/${enc(table)}/${enc(id)}`),
    relations: (table, id) => get(`/objets/${enc(table)}/${enc(id)}/relations`),
    children: (table, id, linkId, page) =>
      get(`/objets/${enc(table)}/${enc(id)}/relations/${enc(linkId)}${paging(page)}`),
  };
}
