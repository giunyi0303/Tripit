import { readFileSync } from 'node:fs';

// A placeholder must never become a published login/API destination.
if (process.env.VERCEL === '1') {
  const config = JSON.parse(readFileSync(new URL('../vercel.json', import.meta.url), 'utf8'));
  if (config.rewrites.some(route => new URL(route.destination).hostname.endsWith('.invalid'))) {
    throw new Error('Set the Railway backend URL first: npm run configure:deploy -- https://YOUR-BACKEND.up.railway.app');
  }
  const transport = process.env.VITE_REALTIME_TRANSPORT;
  if (transport && transport !== 'polling') {
    throw new Error('This Vercel configuration uses HTTP polling. Set VITE_REALTIME_TRANSPORT=polling or leave it unset.');
  }
}
