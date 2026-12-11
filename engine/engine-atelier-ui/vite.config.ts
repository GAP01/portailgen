import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5190,
    strictPort: true,
    proxy: { '/api': 'http://localhost:8090', '/atelier': 'http://localhost:8090' },
  },
  test: { environment: 'jsdom', globals: false },
});
