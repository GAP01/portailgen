import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { Console } from './Console';
import { fakeApi } from './testApi';

afterEach(() => { cleanup(); vi.restoreAllMocks(); });

describe('Console', () => {
  it('analyse affiche le bilan', async () => {
    const analyse = vi.fn().mockResolvedValue({ tables: 15, columns: 212, links: 18, centralTable: 'PEPERSON', warnings: ['a', 'b', 'c'] });
    render(<Console api={fakeApi({ analyse })} />);
    fireEvent.change(screen.getByLabelText('Chemin du fichier'), { target: { value: 'x.json' } });
    fireEvent.click(screen.getByRole('button', { name: 'Analyser' }));
    expect(await screen.findByText(/15 tables/)).toBeTruthy();
    expect(analyse).toHaveBeenCalledWith({ type: 'ddl', path: 'x.json' }, undefined);
  });

  it('seed refusé propose l\'écrasement', async () => {
    const seed = vi.fn()
      .mockResolvedValueOnce({ state: 'REFUSED', message: 'Base non créée par un seed', warnings: [] })
      .mockResolvedValueOnce({ state: 'DONE', message: 'Base remplie', warnings: [] });
    const confirm = vi.spyOn(window, 'confirm').mockReturnValue(true);
    render(<Console api={fakeApi({ seed })} />);
    fireEvent.click(screen.getByRole('button', { name: 'Générer les données' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Écraser quand même' }));
    await waitFor(() => expect(seed).toHaveBeenCalledTimes(2));
    expect(confirm).toHaveBeenCalledOnce();
    expect(seed).toHaveBeenLastCalledWith({ rows: 10000, force: true });
    expect(await screen.findByText('Base remplie')).toBeTruthy();
  });

  it('écraser est annulé si la confirmation est refusée', async () => {
    const seed = vi.fn().mockResolvedValue({ state: 'REFUSED', message: 'Refusé', warnings: [] });
    vi.spyOn(window, 'confirm').mockReturnValue(false);
    render(<Console api={fakeApi({ seed })} />);
    fireEvent.click(screen.getByRole('button', { name: 'Générer les données' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Écraser quand même' }));
    expect(seed).toHaveBeenCalledTimes(1);
  });

  it('nombre de personnes : espaces (insécables compris) acceptés', async () => {
    const seed = vi.fn().mockResolvedValue({ state: 'DONE', message: 'ok', warnings: [] });
    render(<Console api={fakeApi({ seed })} />);
    for (const [typed, rows] of [['10 000', 10000], ['2\u00a0500', 2500], ['1\u202f000', 1000]] as const) {
      seed.mockClear();
      fireEvent.change(screen.getByLabelText('Nombre de personnes'), { target: { value: typed } });
      fireEvent.click(screen.getByRole('button', { name: 'Générer les données' }));
      await waitFor(() => expect(seed).toHaveBeenCalledWith({ rows, force: false }));
    }
  });

  it('nombre de personnes invalide : erreur en français, rien n\'est lancé', async () => {
    const seed = vi.fn();
    render(<Console api={fakeApi({ seed })} />);
    for (const typed of ['dix', '0', '', '-5', '1,5']) {
      fireEvent.change(screen.getByLabelText('Nombre de personnes'), { target: { value: typed } });
      fireEvent.click(screen.getByRole('button', { name: 'Générer les données' }));
      expect((await screen.findByRole('alert')).textContent).toMatch(/Nombre de personnes invalide/);
    }
    expect(seed).not.toHaveBeenCalled();
  });

  it('vide le mot de passe après l\'analyse', async () => {
    const analyse = vi.fn().mockResolvedValue({ tables: 1, columns: 1, links: 0, centralTable: null, warnings: [] });
    render(<Console api={fakeApi({ analyse })} />);
    fireEvent.click(screen.getByLabelText('Base PostgreSQL'));
    fireEvent.change(screen.getByLabelText('Mot de passe'), { target: { value: 'secret' } });
    fireEvent.click(screen.getByRole('button', { name: 'Analyser' }));
    await screen.findByText(/1 tables/);
    expect(analyse.mock.calls[0][1]).toBe('secret');
    expect((screen.getByLabelText('Mot de passe') as HTMLInputElement).value).toBe('');
  });
});

describe('Warnings', () => {
  it('replie la liste des avertissements dans un details', async () => {
    const { Warnings } = await import('./Warnings');
    const { container } = render(<Warnings items={['a', 'b']} />);
    const d = container.querySelector('details');
    expect(d).not.toBeNull();
    expect(d!.open).toBe(false);
    expect(d!.querySelector('summary')!.textContent).toBe('Avertissements (2)');
  });
});
