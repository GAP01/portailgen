import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { decodeCsv, ImportCsv } from './ImportCsv';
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
    const bytes = new TextEncoder().encode(csv);
    Object.defineProperty(file, 'arrayBuffer', { value: () => Promise.resolve(bytes.buffer) });
    fireEvent.change(screen.getByLabelText('Fichier CSV de libellés'), { target: { files: [file] } });
    expect(await screen.findByText('Patronyme')).toBeTruthy();
    expect(previewCsv).toHaveBeenCalledWith(csv);
    fireEvent.click(screen.getByRole('button', { name: 'Appliquer' }));
    expect(await screen.findByText('Libellés appliqués.')).toBeTruthy();
    expect(importCsv).toHaveBeenCalledWith(csv);
  });

  it('CSV Excel (Windows-1252) : « libellé » et accents décodés', async () => {
    const latin1 = 'table;colonne;libellé\nPEPERSON;NOM;Prénom usuel\n';
    const bytes = Uint8Array.from([...latin1].map((ch) => ch.charCodeAt(0)));
    expect(bytes).toContain(0xe9);
    expect(decodeCsv(bytes.buffer)).toBe(latin1);

    const previewCsv = vi.fn().mockResolvedValue({ lignes: 0, rejetees: [], changements: [] });
    render(<ImportCsv api={fakeApi({ previewCsv })} />);
    const file = new File([bytes], 'libelles.csv', { type: 'text/csv' });
    Object.defineProperty(file, 'arrayBuffer', { value: () => Promise.resolve(bytes.buffer) });
    fireEvent.change(screen.getByLabelText('Fichier CSV de libellés'), { target: { files: [file] } });
    await waitFor(() => expect(previewCsv).toHaveBeenCalledWith(latin1));
  });

  it('CSV UTF-8 (avec ou sans BOM) inchangé', () => {
    const utf8 = 'table;colonne;libellé\nPEPERSON;NOM;Œuvre €\n';
    const bytes = new TextEncoder().encode(utf8);
    expect(decodeCsv(bytes.buffer)).toBe(utf8);
    const bom = new Uint8Array([0xef, 0xbb, 0xbf, ...bytes]);
    expect(decodeCsv(bom.buffer)).toBe(utf8);
  });
});
