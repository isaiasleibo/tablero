import { DatabaseSync } from 'node:sqlite';
import { mkdirSync } from 'node:fs';
import { randomBytes } from 'node:crypto';
import { config } from './config.js';

mkdirSync(config.datos, { recursive: true, mode: 0o700 });
export const db = new DatabaseSync(`${config.datos}/tablero.db`);
db.exec('PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000; PRAGMA synchronous=NORMAL');
/*
 * Una cuenta de Tablero puede tener varias de Google. Todo lo que se sincroniza es un `objeto`: un auto, un viaje o una
 * carga, tal como lo mandó el celu. `rev` sube con cada cambio de la cuenta: cada celu pide lo posterior a lo último que vio.
 */
db.exec(`
CREATE TABLE IF NOT EXISTS cuenta(id TEXT PRIMARY KEY, creada INTEGER NOT NULL, rev INTEGER NOT NULL DEFAULT 0, comparte INTEGER NOT NULL DEFAULT 0);
CREATE TABLE IF NOT EXISTS google(sub TEXT PRIMARY KEY, cuenta TEXT NOT NULL REFERENCES cuenta(id) ON DELETE CASCADE, email TEXT NOT NULL, nombre TEXT, agregado INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS equipo(id TEXT PRIMARY KEY, cuenta TEXT NOT NULL REFERENCES cuenta(id) ON DELETE CASCADE, llave TEXT NOT NULL UNIQUE, nombre TEXT NOT NULL, version TEXT, creado INTEGER NOT NULL, visto INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS objeto(cuenta TEXT NOT NULL REFERENCES cuenta(id) ON DELETE CASCADE, tipo TEXT NOT NULL, uid TEXT NOT NULL, datos TEXT, borrado INTEGER NOT NULL DEFAULT 0, cambiado INTEGER NOT NULL, rev INTEGER NOT NULL, equipo TEXT, desde INTEGER, hasta INTEGER, PRIMARY KEY(cuenta, tipo, uid)) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS objeto_rev ON objeto(cuenta, rev);
CREATE TABLE IF NOT EXISTS archivo(cuenta TEXT NOT NULL REFERENCES cuenta(id) ON DELETE CASCADE, viaje TEXT NOT NULL, que TEXT NOT NULL, datos BLOB NOT NULL, subido INTEGER NOT NULL, PRIMARY KEY(cuenta, viaje, que)) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS suelto(cuenta TEXT NOT NULL REFERENCES cuenta(id) ON DELETE CASCADE, de TEXT NOT NULL, inicio INTEGER NOT NULL, motivo TEXT NOT NULL, equipo TEXT, datos BLOB NOT NULL, subido INTEGER NOT NULL, PRIMARY KEY(cuenta, de, inicio)) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS rastro(cuenta TEXT NOT NULL REFERENCES cuenta(id) ON DELETE CASCADE, equipo TEXT NOT NULL, dia INTEGER NOT NULL, nombre TEXT NOT NULL, datos BLOB NOT NULL, subido INTEGER NOT NULL, PRIMARY KEY(cuenta, equipo, dia)) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS sesion(id TEXT PRIMARY KEY, email TEXT NOT NULL, vence INTEGER NOT NULL);
`);
/* Si la persona aceptó sincronizar el rastro, y desde cuándo vale: lo de antes lo borró, y cada celu borra lo suyo al enterarse. */
for (const c of ['rastro', 'rastroDesde']) if (!db.prepare('SELECT 1 FROM pragma_table_info(?) WHERE name=?').get('cuenta', c)) db.exec(`ALTER TABLE cuenta ADD COLUMN ${c} INTEGER NOT NULL DEFAULT 0`);
export const uno = (s, ...p) => db.prepare(s).get(...p), todos = (s, ...p) => db.prepare(s).all(...p), hace = (s, ...p) => db.prepare(s).run(...p), azar = (n = 16) => randomBytes(n).toString('hex');
/** Todo o nada. */
export function junto(f) { db.exec('BEGIN IMMEDIATE'); try { const r = f(); db.exec('COMMIT'); return r; } catch (e) { db.exec('ROLLBACK'); throw e; } }
