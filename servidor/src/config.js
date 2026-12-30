import { existsSync } from 'node:fs';
if (existsSync('.env')) process.loadEnvFile('.env');
const e = process.env, prueba = e.NODE_ENV === 'test';
export const config = {
  prueba, puerto: Number(e.PUERTO ?? 4300), datos: e.DATOS ?? './datos', google: (e.GOOGLE_CLIENTE ?? '').trim(),
  // La dirección propia del panel. Sin ella, está en /admin/.
  panel: (e.PANEL ?? '').trim().toLowerCase(),
  admins: (e.ADMINS ?? '').toLowerCase().split(',').map((x) => x.trim()).filter(Boolean), maxCuentas: Number(e.MAX_CUENTAS ?? 1000),
};
