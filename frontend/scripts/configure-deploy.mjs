import { readFileSync, writeFileSync } from 'node:fs';

const input = process.argv[2];
if (!input) throw new Error('Usage: npm run configure:deploy -- https://YOUR-BACKEND.up.railway.app');
const backend = new URL(input);
if (backend.protocol !== 'https:' || backend.username || backend.password
  || backend.pathname !== '/' || backend.search || backend.hash || backend.hostname.endsWith('.invalid')) {
  throw new Error('Provide the HTTPS backend origin only, without credentials, a path, or query parameters.');
}
const file = new URL('../vercel.json', import.meta.url);
const config = JSON.parse(readFileSync(file, 'utf8'));
for (const route of config.rewrites) {
  route.destination = backend.origin + new URL(route.destination).pathname;
}
writeFileSync(file, JSON.stringify(config, null, 2) + '\n');
console.log('Vercel API and OAuth rewrites configured for ' + backend.origin);
