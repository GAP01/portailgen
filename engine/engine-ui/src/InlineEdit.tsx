import { useState } from 'react';

export interface InlineEditProps {
  label: string;
  initial: string;
  /** Texte vide → null (retour au libellé détecté). Résout true si enregistré. */
  onCommit: (value: string | null) => Promise<boolean>;
  onCancel: () => void;
}

/** Saisie sur place : Entrée valide (un libellé inchangé annule), Échap annule. Reste ouvert si l'enregistrement échoue. */
export function InlineEdit({ label, initial, onCommit, onCancel }: InlineEditProps) {
  const [value, setValue] = useState(initial);
  const [busy, setBusy] = useState(false);
  const commit = async () => {
    if (busy) return;
    setBusy(true);
    try {
      const v = value.trim();
      if (v === initial.trim()) { onCancel(); return; }
      await onCommit(v === '' ? null : v);
    } finally {
      setBusy(false);
    }
  };
  return (
    <input
      className="pg-inline-edit"
      aria-label={label}
      value={value}
      autoFocus
      onChange={(e) => setValue(e.target.value)}
      onKeyDown={(e) => {
        if (e.key === 'Enter') { e.preventDefault(); void commit(); }
        else if (e.key === 'Escape') { e.preventDefault(); onCancel(); }
      }}
    />
  );
}
