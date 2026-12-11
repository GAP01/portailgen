import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { SearchBox } from './SearchBox';

afterEach(cleanup);

test('SearchBox soumet la saisie trimée et ignore une saisie vide', () => {
  const onSubmit = vi.fn();
  render(<SearchBox onSubmit={onSubmit} />);
  const input = screen.getByLabelText('Rechercher un nom, un n° de contrat…');
  expect(screen.getByRole('search')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Rechercher' }));
  fireEvent.change(input, { target: { value: '   ' } });
  fireEvent.submit(screen.getByRole('search'));
  expect(onSubmit).not.toHaveBeenCalled();
  fireEvent.change(input, { target: { value: '  dupont  ' } });
  fireEvent.click(screen.getByRole('button', { name: 'Rechercher' }));
  expect(onSubmit).toHaveBeenCalledWith('dupont');
});

test('SearchBox préremplit la saisie initiale', () => {
  render(<SearchBox initial="durand" onSubmit={() => {}} />);
  expect((screen.getByRole('searchbox') as HTMLInputElement).value).toBe('durand');
});
