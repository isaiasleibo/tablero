import { existsSync } from 'node:fs';
if (existsSync('.env')) process.loadEnvFile('.env');
const e = process.env, prueba = e.NODE_ENV === 'test';
export const config = {
  prueba, puerto: Number(e.PUERTO ?? 4300), datos: e.DATOS ?? './datos', google: (e.GOOGLE_CLIENTE ?? '').trim(),
  // La dirección propia del panel. Sin ella, está en /admin/.
  // Para entrar al panel sin Google. La clave es «sal.huella»: la prepara clave.mjs.
  usuario: (e.PANEL_USUARIO ?? '').trim().toLowerCase(), clave: (e.PANEL_CLAVE ?? '').trim(),
  panel: (e.PANEL ?? '').trim().toLowerCase(),
  admins: (e.ADMINS ?? '').toLowerCase().split(',').map((x) => x.trim()).filter(Boolean), maxCuentas: Number(e.MAX_CUENTAS ?? 1000),
};
