import { createContext, useContext } from 'react';

export type Correction =
  | { type: 'entryPoint'; table: string; active: boolean; position?: number }
  | { type: 'tableLabel'; table: string; label: string | null }
  | { type: 'columnLabel'; table: string; column: string; label: string | null }
  | { type: 'columnHidden'; table: string; column: string; hidden: boolean }
  | { type: 'columnCodes'; table: string; column: string; codes: Record<string, string> }
  | { type: 'openColumns'; table: string; columns: string[] };

export interface EditColumn {
  name: string;
  label: string;
  detectedLabel: string;
  hidden: boolean;
  codes: Record<string, string>;
  /** Même règle que `ColumnInfo.opens` de l'API (colonnes d'affichage, sinon la première colonne de la liste). */
  opens: boolean;
  /** Rang parmi les colonnes d'affichage (ordre du titre des fiches) ; null si la colonne n'ouvre pas. */
  opensRank: number | null;
}

/** Accès à l'atelier : injecté dans `PortailApp` pour activer le mode édition. */
export interface Edition {
  /** Enregistre une correction ; renvoie les avertissements. */
  apply(c: Correction): Promise<string[]>;
  columns(table: string): Promise<EditColumn[]>;
  values(table: string, column: string): Promise<{ value: string; count: number }[]>;
}

export interface EditionState {
  edition: Edition;
  /** Applique, signale l'erreur (à `onError` si fourni, sinon en tête de page) et rafraîchit l'écran ; true si la correction est enregistrée. */
  correct(c: Correction, onError?: (message: string) => void): Promise<boolean>;
  /** Affiche une erreur survenue hors d'une correction (lecture des colonnes…). */
  fail(e: unknown): void;
}

export const EditionContext = createContext<EditionState | null>(null);

/** null hors mode édition : aucun contrôle n'est alors affiché. */
export function useEdition(): EditionState | null {
  return useContext(EditionContext);
}
