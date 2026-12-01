import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { PortailApp } from '@portailgen/engine-ui';
import '@portailgen/engine-ui/styles.css';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <PortailApp apiBaseUrl="/api/v1" title="SIOUCS — historique assurance vie" />
  </StrictMode>,
);
