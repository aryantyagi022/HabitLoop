import { defineConfig } from 'vite';

// Library mode: emits a single ESM bundle; lit and chart.js stay external so the
// consuming app dedupes them (one Lit runtime, one Chart.js registry).
export default defineConfig({
  build: {
    lib: { entry: 'src/index.ts', formats: ['es'], fileName: () => 'index.js' },
    rollupOptions: { external: [/^lit/, /^chart\.js/] },
    sourcemap: true
  },
  test: { environment: 'happy-dom' }
} as any);
