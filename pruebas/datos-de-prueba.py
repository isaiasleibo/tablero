#!/usr/bin/env python3
"""Arma una base de Tablero llena de viajes de mentira por rutas de verdad (OSRM) con su altura (OpenTopoData).
Uso: datos-de-prueba.py salida.db   Para ponerla: ver cerebro-tablero/trabajar/probar.md. Sólo entra en la versión debug."""
import json, math, os, random, sqlite3, sys, time, urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta
random.seed(7); CACHE = os.path.expanduser('~/.cache/tablero-pruebas/rutas'); os.makedirs(CACHE, exist_ok=True)
L = dict(parque=(-31.4290,-64.1770), centro=(-31.4167,-64.1836), uni=(-31.4370,-64.1930), aero=(-31.3155,-64.2130), shop=(-31.3640,-64.2190), estadio=(-31.3690,-64.2460), paz=(-31.4241,-64.4978), gracia=(-31.6540,-64.4290),
  cumbrecita=(-31.8990,-64.7750), mina=(-31.7210,-65.0060), falda=(-31.0890,-64.4890), capilla=(-30.8550,-64.5250), belgrano=(-31.9790,-64.5600), rio4=(-33.1230,-64.3490), villamaria=(-32.4100,-63.2400), rosario=(-32.9500,-60.6600), baires=(-34.6037,-58.3816), jesus=(-30.9800,-64.0940))
def bajar(u):
    for i in range(4):
        try: return json.load(urllib.request.urlopen(urllib.request.Request(u, headers={'User-Agent': 'datos-de-prueba'}), timeout=25))
        except Exception as e: err = e; time.sleep(1.5 * (i + 1))
    raise err
def dist(a, b): return math.hypot(math.radians(b[1]-a[1])*math.cos(math.radians((a[0]+b[0])/2)), math.radians(b[0]-a[0]))*6371
def ruta(k):
    f = f'{CACHE}/{k[0]}-{k[1]}.json'
    if not os.path.exists(f):
        a, b = L[k[0]], L[k[1]]; r = bajar(f'https://router.project-osrm.org/route/v1/driving/{a[1]},{a[0]};{b[1]},{b[0]}?overview=full&geometries=geojson&annotations=speed')['routes'][0]
        json.dump(dict(p=[(y, x) for x, y in r['geometry']['coordinates']], v=[s*3.6 for s in r['legs'][0]['annotation']['speed']]), open(f, 'w'))
    return json.load(open(f))
def alturas(k, r):
    if 'h' in r: return
    p = r['p']; ac = [0]
    for i in range(1, len(p)): ac.append(ac[-1] + dist(p[i-1], p[i]))
    n = min(100, max(12, int(ac[-1] / 0.4))); q = []; j = 0
    for i in range(n):
        while j < len(p) - 1 and ac[j] < ac[-1] * i / (n - 1): j += 1
        q.append(j)
    d = bajar('https://api.opentopodata.org/v1/srtm90m?locations=' + '|'.join(f'{p[j][0]:.5f},{p[j][1]:.5f}' for j in q)); time.sleep(1.05)
    r['h'] = [(ac[-1] * i / (n - 1), x['elevation'] or 0) for i, x in enumerate(d['results'])]; json.dump(r, open(f'{CACHE}/{k[0]}-{k[1]}.json', 'w'))
# Días hacia atrás: (hace cuántos días, [(hora, desde, hasta)…])
D = [(0, [('08:12','parque','centro'),('09:40','centro','uni'),('12:55','uni','shop'),('15:20','shop','parque')]), (1, [('09:05','parque','paz'),('12:30','paz','falda'),('15:10','falda','capilla'),('18:20','capilla','parque')]),
  (3, [('10:10','parque','aero'),('11:25','aero','parque')]), (4, [('08:20','parque','uni'),('13:05','uni','parque'),('20:30','parque','estadio'),('23:15','estadio','parque')]), (6, [('17:40','parque','shop'),('20:10','shop','parque')]),
  (8, [('08:30','parque','mina'),('17:15','mina','parque')]), (10, [('08:15','parque','centro'),('12:40','centro','parque')]), (12, [('09:30','parque','jesus'),('14:20','jesus','parque')]), (15, [('19:05','parque','estadio'),('22:40','estadio','parque')]),
  (18, [('06:10','baires','rosario'),('10:25','rosario','villamaria'),('14:05','villamaria','parque')]), (21, [('11:15','baires','aero')][:0] or [('06:30','parque','villamaria'),('08:50','villamaria','rosario'),('12:55','rosario','baires')]),
  (24, [('08:10','parque','uni'),('12:50','uni','parque')]), (27, [('10:00','parque','gracia'),('13:10','gracia','belgrano'),('17:30','belgrano','parque')]), (31, [('18:20','parque','shop'),('21:00','shop','parque')]), (34, [('09:20','parque','cumbrecita'),('16:45','cumbrecita','parque')]),
  (38, [('08:05','parque','centro'),('09:30','centro','aero'),('11:00','aero','parque')]), (43, [('07:40','parque','rio4'),('16:10','rio4','parque')]), (47, [('10:30','parque','paz'),('19:20','paz','parque')]), (52, [('08:20','parque','uni'),('13:00','uni','centro'),('18:15','centro','parque')]),
  (58, [('09:10','parque','capilla'),('17:00','capilla','parque')]), (65, [('19:00','parque','estadio'),('23:05','estadio','parque')]), (72, [('10:20','parque','gracia'),('16:30','gracia','parque')]), (81, [('08:15','parque','jesus'),('12:10','jesus','parque')])]
ks = sorted({(a, b) for _, v in D for _, a, b in v})
with ThreadPoolExecutor(3) as e: R = dict(zip(ks, e.map(ruta, ks)))
for k in ks: alturas(k, R[k])
def rumbo(a, b): return (math.degrees(math.atan2((b[1]-a[1])*math.cos(math.radians(a[0])), b[0]-a[0])) + 360) % 360
def mover(k, t0):
    """Anda la ruta en el tiempo: frena en las curvas lentas, arranca y llega de a poco, y para en algún semáforo."""
    r = R[k]; p, v, h = r['p'], r['v'], r['h']; ac = [0]
    for i in range(1, len(p)): ac.append(ac[-1] + dist(p[i-1], p[i]))
    tot = ac[-1]; ciudad = tot < 25; f = random.uniform(.88, 1.06); paso = 3 if tot < 60 else 6; sem = sorted(random.uniform(.5, tot - .3) for _ in range(int(min(tot, 12) * .5))) if tot > 1.2 else []
    km = 0; vel = 0; t = 0; i = 0; o = []; j = 0; hh = None
    while km < tot - .004 and t < 40000:
        while i < len(v) - 1 and ac[i+1] < km: i += 1
        meta = min(v[i] * f + 5 * math.sin(t / 47), 118); meta = min(meta, 12 + math.sqrt(max(tot - km, 0)) * 95)
        if sem and km >= sem[0]:
            sem.pop(0); q = random.randint(4, 14)
            for _ in range(q): t += paso; o.append([t, o[-1][1], o[-1][2], 0.0, o[-1][4], o[-1][5], km])
            vel = 0; continue
        vel += max(-14 * paso / 3, min(9 * paso / 3, meta - vel)); vel = max(vel, 7); km = min(km + vel / 3600 * paso, tot)
        while i < len(v) - 1 and ac[i+1] < km: i += 1
        x = (km - ac[i]) / max(ac[i+1] - ac[i], 1e-9); la = p[i][0] + (p[i+1][0] - p[i][0]) * min(x, 1); lo = p[i][1] + (p[i+1][1] - p[i][1]) * min(x, 1)
        while j < len(h) - 2 and h[j+1][0] < km: j += 1
        a = h[j][1] + (h[j+1][1] - h[j][1]) * min(max((km - h[j][0]) / max(h[j+1][0] - h[j][0], 1e-9), 0), 1); hh = a if hh is None else hh + (a - hh) * .35
        t += paso; o.append([t, la, lo, vel, hh, rumbo(p[i], p[i+1]), km])
    return o
db = sqlite3.connect(sys.argv[1]); c = db.cursor(); src = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '../android/app/src/main/java/com/tablero/app/datos/Base.kt')).read()
import re
for s in re.findall(r'execSQL\("""(.*?)"""\)|execSQL\("(CREATE .*?)"\)', src, re.S): c.execute(s[0] or s[1])
c.execute('CREATE TABLE android_metadata(locale TEXT)'); c.execute("INSERT INTO android_metadata VALUES('es_AR')"); c.execute('PRAGMA user_version=' + re.search(r'"tablero.db", null, (\d+)', src)[1])
# Con --vieja sale como la dejaba la 2.8.3: sirve para probar que se actualiza sin perder nada.
if '--vieja' in sys.argv: [c.execute('ALTER TABLE viaje DROP COLUMN ' + x) for x in ('paradas', 'origen', 'duda')]; c.execute('PRAGMA user_version=1')
c.execute("INSERT INTO auto(id,nombre,marca,modelo,anio,combustible,tanque,cilindrada) VALUES(1,'Ram Rampage Rebel','Ram','Rampage Rebel',2024,'nafta',55,2.0)")
hoy = datetime.now().replace(hour=0, minute=0, second=0, microsecond=0); tanque = 41.0; odo = 15210.0; gastado = 0.0; ncar = 0; ntot = 0; kmt = 0
for dias, vs in sorted(D, reverse=True):
    libre = None
    for hh, a, b in vs:
        H, M = map(int, hh.split(':')); ini = hoy - timedelta(days=dias) + timedelta(hours=H, minutes=M, seconds=random.randint(0, 59)); o = mover((a, b), 0)
        if libre and ini < libre: ini = libre + timedelta(minutes=random.randint(18, 40))
        fin = ini + timedelta(seconds=o[-1][0]); libre = fin
        if fin > datetime.now(): continue
        precio = round(1690 + (90 - dias) * 2.4); km = o[-1][6]; mov = sum(1 for x in o if x[3] > 3) * (o[1][0] - o[0][0]); alt = [x[4] for x in o]; sube = sum(max(y - x, 0) for x, y in zip(alt, alt[1:])); baja = sum(max(x - y, 0) for x, y in zip(alt, alt[1:])); media = km / mov * 3600
        l100 = 8.6 + 90 / max(media, 14) + (sube - baja * .55) / km * .085 + random.uniform(-.4, .5); l100 = max(6.8, min(l100, 17)); lit = km * l100 / 100
        if tanque - lit < 8:
            lleno = ncar != 3; q = (55 - tanque) if lleno else 20.0; t = ini - timedelta(minutes=9); n0 = tanque; tanque = tanque + q; ncar += 1
            c.execute('INSERT INTO carga(auto,t,litros,precio,lleno,odometro,antes,despues) VALUES(1,?,?,?,?,?,?,?)', (int(t.timestamp()*1000), round(q, 2), round(q * precio), int(lleno), round(odo), round(n0/.55, 1), round(tanque/.55, 1)))
        i0 = int(ini.timestamp() * 1000); f0 = i0 + o[-1][0] * 1000
        c.execute('INSERT INTO viaje(auto,inicio,fin,km,segMov,velMax,litros,litrosObd,kmObd,medido,fuente,precio,altMin,altMax,subida,bajada,rpmMax,tempMax,simulado) VALUES(1,?,?,?,?,?,?,?,?,0,?,?,?,?,?,?,?,?,0)', (i0, f0, km, mov, max(x[3] for x in o), lit, lit, km, 'OBD2, presión de admisión', precio, min(alt), max(alt), sube, baja, random.randint(2900, 4600), random.randint(92, 99))); vid = c.lastrowid
        c.executemany('INSERT INTO punto(viaje,t,lat,lon,vel,altura,nivel,rumbo,pendiente) VALUES(?,?,?,?,?,?,?,?,?)', [(vid, i0 + x[0]*1000, x[1], x[2], x[3], x[4], (tanque - lit * x[6] / km) / .55, x[5], None) for x in o])
        antes = 0
        for k, x in enumerate(o):
            if x[0] % 60 < (o[1][0]-o[0][0]) or k == len(o) - 1: d = x[6] - antes; antes = x[6]; c.execute('INSERT INTO andado VALUES(1,?,?,?,?)', (i0 + x[0]*1000, d, d, d * l100 / 100))
        tanque -= lit; odo += km; ntot += 1; kmt += km
db.commit(); print(f'{ntot} viajes, {len({d for d, _ in D})} días, {kmt:.0f} km, {ncar} cargas, {c.execute("select count(*) from punto").fetchone()[0]} puntos, quedan {tanque:.0f} L')
for r in c.execute("select date(inicio/1000,'unixepoch','localtime'), count(*), round(sum(km),1), round(sum(litros)/sum(km)*100,1), round(max(velMax)), round(min(altMin)), round(max(altMax)) from viaje group by 1 order by 1 desc limit 12"): print(r)
db.close()
