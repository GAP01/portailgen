import { useId, useState, type FormEvent } from 'react';

export interface SearchBoxProps {
  initial?: string;
  big?: boolean;
  autoFocus?: boolean;
  onSubmit: (q: string) => void;
}

export function SearchBox({ initial = '', big, autoFocus, onSubmit }: SearchBoxProps) {
  const [value, setValue] = useState(initial);
  const id = useId();
  const submit = (e: FormEvent) => {
    e.preventDefault();
    const q = value.trim();
    if (q) onSubmit(q);
  };
  return (
    <form role="search" className={big ? 'pg-search pg-search-big' : 'pg-search'} onSubmit={submit}>
      <label htmlFor={id} className="pg-sr-only">Rechercher un nom, un n° de contrat…</label>
      <input
        id={id}
        type="search"
        value={value}
        autoFocus={autoFocus}
        placeholder="Rechercher un nom, un n° de contrat…"
        onChange={(e) => setValue(e.target.value)}
      />
      <button type="submit">Rechercher</button>
    </form>
  );
}
