import { vi } from 'vitest';
import type { AtelierApi } from './atelierApi';

export function fakeApi(over: Partial<AtelierApi> = {}): AtelierApi {
  return {
    projet: vi.fn().mockResolvedValue({ nom: 'sioucs', source: null, base: null, schema: null, etat: 'vide', bilan: null }),
    analyse: vi.fn(),
    apply: vi.fn().mockResolvedValue([]),
    previewCsv: vi.fn(),
    importCsv: vi.fn(),
    columns: vi.fn().mockResolvedValue([]),
    values: vi.fn().mockResolvedValue([]),
    seed: vi.fn(),
    seedState: vi.fn().mockResolvedValue({ state: 'IDLE', message: null, warnings: [] }),
    ...over,
  };
}
