export type FieldType = 'STRING' | 'TEXT' | 'INTEGER' | 'DECIMAL' | 'DATE' | 'TIMESTAMP' | 'BOOLEAN' | 'OTHER';

export interface ObjetInfo {
  name: string;
  label: string;
  central: boolean;
  /** Point d'entrée de l'accueil (l'API fournit déjà l'ordre d'affichage). */
  entryPoint: boolean;
  openable: boolean;
  /** null : comptage indisponible. */
  count: number | null;
}
export interface ColumnInfo {
  name: string;
  label: string;
  type: FieldType;
  /** true : la cellule de cette colonne ouvre la ligne. */
  opens: boolean;
}
export interface Cell {
  value: string | number | boolean | null;
  /** Libellé métier d'un code ; la valeur brute reste dans `value`. */
  text?: string | null;
  link: { table: string; id: string } | null;
}
export interface RowSummary { id: string | null; display: string; values: Cell[] }
export interface TablePage { columns: ColumnInfo[]; items: RowSummary[]; page: number; size: number; total: number }
export interface BadgeValue { text: string; value: string | number | boolean | null; type: FieldType }
export interface FieldData {
  name: string;
  label: string;
  type: FieldType;
  value: string | number | boolean | null;
  /** Libellé métier d'un code ; la valeur brute reste dans `value`. */
  text?: string | null;
  /** label : libellé d'affichage de la ligne cible, null si elle est absente. */
  link: { table: string; id: string; label?: string | null } | null;
}
export interface FicheData {
  table: string;
  tableLabel: string;
  id: string;
  display: string;
  fields: FieldData[];
  badge: BadgeValue | null;
}
export interface SearchGroup {
  table: string;
  label: string;
  total: number;
  /** true : interrogation échouée ou trop lente, total et items non fiables. */
  incomplete: boolean;
  columns: ColumnInfo[];
  items: RowSummary[];
}
export interface SearchResponse { q: string; groups: SearchGroup[]; direct: { table: string; id: string } | null }
export interface RelationInfo {
  linkId: string;
  direction: 'PARENT' | 'CHILDREN' | 'SHORTCUT';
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

/** Réponse 400 : le message du serveur est destiné à l'utilisateur. */
export class BadRequestError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'BadRequestError';
  }
}

export const PAGE_SIZE = 20;

export interface Api {
  objets(): Promise<ObjetInfo[]>;
  page(table: string, page: number, q?: string): Promise<TablePage>;
  fiche(table: string, id: string): Promise<FicheData>;
  relations(table: string, id: string): Promise<RelationInfo[]>;
  children(table: string, id: string, linkId: string, page: number, size?: number): Promise<TablePage>;
  search(q: string): Promise<SearchResponse>;
}

export function createApi(baseUrl: string): Api {
  const base = baseUrl.replace(/\/+$/, '');
  const enc = encodeURIComponent;
  async function get<T>(path: string): Promise<T> {
    const res = await fetch(base + path);
    if (res.status === 404) throw new NotFoundError();
    if (res.status === 400) {
      let message = 'Requête invalide';
      try { message = ((await res.json()) as { message?: string }).message ?? message; } catch { /* corps non JSON */ }
      throw new BadRequestError(message);
    }
    if (!res.ok) throw new Error(`Erreur ${res.status}`);
    return (await res.json()) as T;
  }
  const paging = (page: number, size = PAGE_SIZE) => `?page=${page}&size=${size}`;
  return {
    objets: () => get('/objets'),
    page: (table, page, q) =>
      get(`/objets/${enc(table)}${paging(page)}${q && q.trim() ? `&q=${enc(q.trim())}` : ''}`),
    fiche: (table, id) => get(`/objets/${enc(table)}/${enc(id)}`),
    relations: (table, id) => get(`/objets/${enc(table)}/${enc(id)}/relations`),
    children: (table, id, linkId, page, size = PAGE_SIZE) =>
      get(`/objets/${enc(table)}/${enc(id)}/relations/${enc(linkId)}${paging(page, size)}`),
    search: (q) => get(`/recherche?q=${enc(q)}`),
  };
}
