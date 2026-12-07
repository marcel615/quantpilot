import { defineConfig } from 'vite';

export default defineConfig({
  server: {
    host: '127.0.0.1',
    proxy: {
      '/api/market': 'http://127.0.0.1:8080',
      '/api/analysis': 'http://127.0.0.1:8080',
      '/api/auth': 'http://127.0.0.1:8080',
      '/api/dev/analysis-demo': 'http://127.0.0.1:8080',
    },
  },
});
