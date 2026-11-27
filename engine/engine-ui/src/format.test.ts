import { expect, test } from 'vitest';
import { formatBadge, formatCount } from './format';

test('formatBadge substitue la date formatée', () => {
  expect(formatBadge({ text: 'Décédé le {value}', value: '2019-06-11', type: 'DATE' })).toBe('Décédé le 11/06/2019');
});

test('formatCount', () => {
  expect(formatCount(412345)).toBe('412 k');
  expect(formatCount(10000)).toBe('10 000');
  expect(formatCount(0)).toBe('0');
});
