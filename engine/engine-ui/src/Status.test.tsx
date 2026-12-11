import { afterEach, expect, test, vi } from 'vitest';
import { act, cleanup, render, screen } from '@testing-library/react';
import { ErrorMessage, Loading } from './Status';

afterEach(() => { cleanup(); vi.useRealTimers(); });

test('Loading n apparaît qu après 200 ms', () => {
  vi.useFakeTimers();
  render(<Loading />);
  expect(screen.queryByText('Chargement…')).toBeNull();
  act(() => { vi.advanceTimersByTime(199); });
  expect(screen.queryByText('Chargement…')).toBeNull();
  act(() => { vi.advanceTimersByTime(2); });
  expect(screen.getByText('Chargement…')).toBeTruthy();
});

test('ErrorMessage est annoncé comme alerte', () => {
  render(<ErrorMessage message="Oups" />);
  expect(screen.getByRole('alert').textContent).toBe('Oups');
});
