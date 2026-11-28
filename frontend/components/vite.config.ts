import { defineConfig } from 'vite';

export default defineConfig({
  build: {
    lib: { entry: 'src/index.ts', formats: ['es'], fileName: () => 'index.js' },
    rollupOptions: { external: [/^lit/, /^chart\.js/] },
    sourcemap: true
  },
  test: { environment: 'happy-dom' }
} as any);
