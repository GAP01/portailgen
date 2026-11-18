import { afterEach, expect, test, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { ObjectList } from './ObjectList';
import { createApi } from './api';
import { stubFetch } from './testUtils';

afterEach(() => { cleanup(); vi.unstubAllGlobals(); });
const api = createApi('/api/v1');

test('ObjectList : ligne sans id non cliquable', async () => {
  stubFetch({
    '/objets/HISTO?page=0&size=20': {
      items: [{ id: null, display: 'Ligne orpheline' }, { id: '1', display: 'Ligne ouvrable' }],
      page: 0, size: 20, total: 2,
    },
  });
  const onOpen = vi.fn();
  render(<ObjectList table="HISTO" page={(p) => api.page("HISTO", p)} onOpen={onOpen} />);
  expect(await screen.findByText('Ligne orpheline')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Ligne orpheline' })).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Ligne ouvrable' }));
  expect(onOpen).toHaveBeenCalledWith('HISTO', '1');
});
