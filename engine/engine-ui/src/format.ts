import type { BadgeValue, FieldData } from './api';

export const EMPTY = '—';

const dateFmt = new Intl.DateTimeFormat('fr-FR');
const dateTimeFmt = new Intl.DateTimeFormat('fr-FR', { dateStyle: 'short', timeStyle: 'medium' });
const decimalFmt = new Intl.NumberFormat('fr-FR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

/** Parses ISO date / timestamp as local time to avoid timezone shifts. */
function parseLocal(s: string): Date | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2}))?)?/.exec(s);
  if (!m) return null;
  return new Date(+m[1], +m[2] - 1, +m[3], +(m[4] ?? 0), +(m[5] ?? 0), +(m[6] ?? 0));
}

export function formatValue(f: Pick<FieldData, 'type' | 'value'>): string {
  const v = f.value;
  if (v === null || v === undefined || v === '') return EMPTY;
  switch (f.type) {
    case 'DATE': {
      const d = parseLocal(String(v));
      return d ? dateFmt.format(d) : String(v);
    }
    case 'TIMESTAMP': {
      const d = parseLocal(String(v));
      return d ? dateTimeFmt.format(d) : String(v);
    }
    case 'DECIMAL': {
      const t = String(v).trim();
      return /^-?\d+(\.\d+)?$/.test(t) ? decimalFmt.format(t as Intl.StringNumericLiteral) : String(v);
    }
    case 'BOOLEAN':
      return v === true || v === 'true' ? 'Oui' : v === false || v === 'false' ? 'Non' : String(v);
    default:
      return String(v);
  }
}

/** Libellé de code s'il existe (la valeur brute est alors exposée en infobulle), sinon formatage du type. */
export function formatCell(type: FieldData['type'], value: FieldData['value'], text?: string | null): string {
  return text ? text : formatValue({ type, value });
}

export function formatBadge(b: BadgeValue): string {
  return b.text.replace('{value}', formatValue({ type: b.type, value: b.value }));
}

const countFmt = new Intl.NumberFormat('fr-FR');

/** 10 000 ; au-delà de 100 000, arrondi au millier avec suffixe « k » (412 k). */
export function formatCount(n: number): string {
  return n > 100000 ? `${countFmt.format(Math.round(n / 1000))} k` : countFmt.format(n);
}
