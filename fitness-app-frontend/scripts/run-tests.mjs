import { build } from 'esbuild';
import { mkdtemp, rm } from 'node:fs/promises';
import { join, resolve } from 'node:path';
import { spawnSync } from 'node:child_process';

const rootDir = resolve(import.meta.dirname, '..');
const entryFile = join(rootDir, 'src', '__tests__', 'frontend.test.jsx');
const tempDir = await mkdtemp(join(rootDir, '.test-bundle-'));
const outFile = join(tempDir, 'frontend.test.mjs');

try {
  await build({
    entryPoints: [entryFile],
    outfile: outFile,
    bundle: true,
    format: 'esm',
    platform: 'node',
    packages: 'external',
    loader: { '.jsx': 'jsx', '.js': 'js' },
    define: {
      'import.meta.env.VITE_API_BASE_URL': JSON.stringify('http://localhost:8080/api'),
      'import.meta.env.VITE_KEYCLOAK_URL': JSON.stringify('http://localhost:8181'),
      'import.meta.env.VITE_KEYCLOAK_REALM': JSON.stringify('fitness-oauth2'),
      'import.meta.env.VITE_KEYCLOAK_CLIENT_ID': JSON.stringify('oauth2-pkce-client'),
      'import.meta.env.VITE_REDIRECT_URI': JSON.stringify('http://localhost:5173'),
    },
  });

  const result = spawnSync(process.execPath, ['--test', outFile], {
    stdio: 'inherit',
  });

  process.exitCode = result.status ?? 1;
} finally {
  await rm(tempDir, { recursive: true, force: true });
}
