import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { PortailApp } from '@portailgen/engine-ui';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <PortailApp apiBaseUrl="/api/v1" />
  </StrictMode>,
);
