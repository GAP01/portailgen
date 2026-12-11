import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { Pager } from './Pager';

afterEach(cleanup);

test('Pager affiche "1–20 sur 10 000" et désactive Précédent en page 0', () => {
  const onPage = vi.fn();
  render(<Pager page={0} size={20} total={10000} onPage={onPage} />);
  expect(screen.getByText(/^1–20 sur 10\s000$/u)).toBeTruthy();
  expect((screen.getByRole('button', { name: 'Précédent' }) as HTMLButtonElement).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Suivant' }));
  expect(onPage).toHaveBeenCalledWith(1);
  fireEvent.click(screen.getByRole('button', { name: 'Page 500' }));
  expect(onPage).toHaveBeenCalledWith(499);
  expect(screen.queryByRole('button', { name: 'Page 4' })).toBeNull();
});

test('Pager : dernière page, Suivant désactivé et borne haute exacte', () => {
  render(<Pager page={1} size={20} total={25} onPage={() => {}} />);
  expect(screen.getByText('21–25 sur 25')).toBeTruthy();
  expect((screen.getByRole('button', { name: 'Suivant' }) as HTMLButtonElement).disabled).toBe(true);
});
