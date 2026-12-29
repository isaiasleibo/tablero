CREATE TABLE auto(id INTEGER PRIMARY KEY, nombre TEXT NOT NULL, marca TEXT, modelo TEXT, anio INTEGER, vin TEXT, combustible TEXT, tanque REAL, cilindrada REAL, factor REAL NOT NULL DEFAULT 1);
CREATE TABLE viaje(id INTEGER PRIMARY KEY, auto INTEGER REFERENCES auto(id) ON DELETE CASCADE, inicio INTEGER NOT NULL, fin INTEGER, km REAL DEFAULT 0, segMov REAL DEFAULT 0, velMax REAL, litros REAL, litrosObd REAL DEFAULT 0, kmObd REAL DEFAULT 0, medido INTEGER, fuente TEXT, precio REAL, altMin REAL, altMax REAL, subida REAL, bajada REAL, rpmMax REAL, tempMax REAL, simulado INTEGER DEFAULT 0);
CREATE TABLE punto(viaje INTEGER NOT NULL REFERENCES viaje(id) ON DELETE CASCADE, t INTEGER NOT NULL, lat REAL, lon REAL, vel REAL, altura REAL, rpm REAL, temp REAL, turbo REAL, carga REAL, lh REAL, nivel REAL, rumbo REAL, pendiente REAL);
CREATE INDEX punto_viaje ON punto(viaje, t);
CREATE TABLE carga(id INTEGER PRIMARY KEY, auto INTEGER REFERENCES auto(id) ON DELETE CASCADE, t INTEGER NOT NULL, litros REAL NOT NULL, precio REAL, lleno INTEGER NOT NULL, odometro REAL, antes REAL, despues REAL);
CREATE TABLE andado(auto INTEGER REFERENCES auto(id) ON DELETE CASCADE, t INTEGER NOT NULL, km REAL, kmObd REAL, litrosObd REAL);
CREATE INDEX andado_auto ON andado(auto, t);
