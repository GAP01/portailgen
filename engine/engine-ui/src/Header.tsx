import { SearchBox } from './SearchBox';

export interface HeaderProps {
  title: string;
  logoUrl?: string;
  onHome: () => void;
  onSearch: (q: string) => void;
  initialQuery?: string;
}

export function Header({ title, logoUrl, onHome, onSearch, initialQuery }: HeaderProps) {
  return (
    <header className="pg-header">
      <button type="button" className="pg-logo" onClick={onHome}>
        {logoUrl && <img src={logoUrl} alt="" />}
        <span>{title}</span>
      </button>
      <SearchBox key={initialQuery ?? ''} initial={initialQuery} onSubmit={onSearch} />
    </header>
  );
}
