export function Warnings({ items }: { items: string[] }) {
  if (items.length === 0) return null;
  return (
    <details className="atelier-warnings">
      <summary>Avertissements ({items.length})</summary>
      <ul>{items.map((w, i) => <li key={i}>{w}</li>)}</ul>
    </details>
  );
}
