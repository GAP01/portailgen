import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { ImportCsv } from './ImportCsv';
import { fakeApi } from './testApi';

afterEach(cleanup);

describe('ImportCsv', () => {
  it('aperçu puis application', async () => {
    const previewCsv = vi.fn().mockResolvedValue({
      lignes: 1, rejetees: [],
      changements: [{ table: 'PEPERSON', colonne: 'NOM', avant: 'Nom', apres: 'Patronyme' }],
    });
    const importCsv = vi.fn().mockResolvedValue([]);
    render(<ImportCsv api={fakeApi({ previewCsv, importCsv })} />);
    const csv = 'table;colonne;libelle\nPEPERSON;NOM;Patronyme\n';
    const file = new File([csv], 'libelles.csv', { type: 'text/csv' });
    Object.defineProperty(file, 'text', { value: () => Promise.resolve(csv) });
    fireEvent.change(screen.getByLabelText('Fichier CSV de libellés'), { target: { files: [file] } });
    expect(await screen.findByText('Patronyme')).toBeTruthy();
    expect(previewCsv).toHaveBeenCalledWith(csv);
    fireEvent.click(screen.getByRole('button', { name: 'Appliquer' }));
    expect(await screen.findByText('Libellés appliqués.')).toBeTruthy();
    expect(importCsv).toHaveBeenCalledWith(csv);
  });
});
