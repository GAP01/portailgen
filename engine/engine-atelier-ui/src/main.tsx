import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import '@portailgen/engine-ui/styles.css';
import { AtelierApp } from './AtelierApp';

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <AtelierApp />
  </StrictMode>,
);
