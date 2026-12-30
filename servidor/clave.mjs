// Prepara la contraseña del panel para el .env: guarda una huella, de la que no se puede volver atrás.
//   node clave.mjs usuario   (la contraseña se escribe después, y no queda en el historial)
import { randomBytes, scryptSync } from 'node:crypto';
let c = ''; if (process.stdin.isTTY) process.stderr.write('Contraseña: '); for await (const x of process.stdin) { c += x; if (process.stdin.isTTY && c.includes('\n')) break; }
c = c.replace(/\r?\n$/, ''); const s = randomBytes(16); if (!process.argv[2] || c.length < 8) { console.error('Falta el usuario, o la contraseña tiene menos de 8 caracteres.'); process.exit(1); }
console.log(`PANEL_USUARIO=${process.argv[2]}\nPANEL_CLAVE=${s.toString('hex')}.${scryptSync(c, s, 32).toString('hex')}`); process.exit(0);
