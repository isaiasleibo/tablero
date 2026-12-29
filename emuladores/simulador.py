#!/usr/bin/env python3
"""Emulador de Android Auto para probar Tablero: maneja el DHU y, si se pide, un OBD2 (ELM327) simulado.

Uso: simulador.py [--marcha] [--obd] [--caudal] -- ./desktop-head-unit ...
Comandos mientras corre: pausa | seguir | vel 60 | cargar 30 | obd si | obd no | y los del emulador (help, night, day...)
"""
import argparse, json, math, os, pty, random, select, signal, socket, subprocess, sys, termios, threading, time

AQUI = os.path.dirname(os.path.abspath(__file__))
CACHE = os.path.expanduser("~/.cache")
PUERTO = 35000
TANQUE = 55.0  # litros, como la Rampage

def dist(a, b):
    k = math.cos(math.radians((a[0] + b[0]) / 2))
    return 6371000 * math.hypot(math.radians(b[0] - a[0]), math.radians(b[1] - a[1]) * k)

def rumbo(a, b):
    k = math.cos(math.radians((a[0] + b[0]) / 2))
    return math.degrees(math.atan2((b[1] - a[1]) * k, b[0] - a[0])) % 360

class Ruta:
    """El recorrido de siempre, de ida y de vuelta sin parar: así el auto nunca salta de un lugar a otro."""
    def __init__(self, vmax, semaforos=True):
        r = json.load(open(os.path.join(AQUI, "ruta.json")))["routes"][0]
        ida = [(la, lo) for lo, la in r["geometry"]["coordinates"]]
        pts = [ida[0]]
        for q in ida[1:] + ida[-2::-1]:
            if dist(pts[-1], q) > 0.5: pts.append(q)
        self.p, self.vmax, self.s = pts, vmax, [0.0]
        for a, b in zip(pts, pts[1:]): self.s.append(self.s[-1] + dist(a, b))
        self.total, self.i, self.pos, self.vel, self.espera = self.s[-1], 0, 0.0, 0.0, 0.0
        self.frenos = [(0.0, 0.0)]
        for i in range(1, len(pts) - 1):
            g = abs((rumbo(pts[i], pts[i+1]) - rumbo(pts[i-1], pts[i]) + 180) % 360 - 180)
            if g > 20: self.frenos.append((self.s[i], 1.5 if g > 120 else 4.0 if g > 60 else 7.0 if g > 40 else 11.0))
        az, x, self.luces = random.Random(7), 0, []
        while semaforos and (x := x + az.uniform(900, 1900)) < self.total - 150: self.luces.append((x, az.randint(6, 14)))
        self.pend = list(self.luces)

    def altura(self, s):
        """Lomas inventadas: el recorrido real es llano y así no se podría probar el altímetro."""
        f = 2 * math.pi * s / self.total
        return 60 + 45 * (1 - math.cos(2 * f)) / 2 + 12 * (1 - math.cos(6 * f)) / 2

    def pendiente(self): return (self.altura(self.pos + 10) - self.altura(self.pos - 10)) / 20

    def paso(self, dt):
        antes = self.vel
        if self.espera > 0:
            self.espera -= dt; self.vel = 0.0
            return 0.0
        lim = self.vmax
        cerca = [(s, v) for s, v in self.frenos if self.pos < s < self.pos + 400]
        for s, v in cerca + [(s, 0.0) for s, _ in self.pend[:1]]:
            lim = min(lim, math.sqrt(v * v + 4 * max(0, s - self.pos - self.vel * dt / 2)))
        self.vel = max(0.0, max(self.vel - 3.5 * dt, min(self.vel + 1.6 * dt, lim)))
        if self.vel < 0.5 and not (self.pend and self.pend[0][0] - self.pos < 4): self.vel = 1.0
        self.pos += self.vel * dt
        if self.pend and self.pend[0][0] - self.pos < 2.5: self.espera = self.pend.pop(0)[1]; self.vel = 0.0
        if self.pos >= self.total: self.pos -= self.total; self.i = 0; self.pend = list(self.luces)
        while self.s[self.i + 1] <= self.pos: self.i += 1
        return (self.vel - antes) / dt

    def lugar(self):
        a, b = self.p[self.i], self.p[self.i + 1]
        f = (self.pos - self.s[self.i]) / (self.s[self.i + 1] - self.s[self.i])
        return a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, rumbo(a, b)

class Auto:
    """Un 2.0 turbo naftero de unos 1900 kg: todo sale de la velocidad, la aceleración y la pendiente."""
    def __init__(self, nivel=68.4): self.rpm, self.lh, self.kw, self.agua, self.aceite, self.odo, self.inicial, self.litros, self.map, self.seg = 780, 1.1, 0, 62.0, 48.0, 18432.0, nivel, 0.0, 34.0, 0; self.nivel = nivel
    def paso(self, v, a, pend, dt):
        f = 1900 * a + 1900 * 9.81 * (pend + (0.012 if v > 0.1 else 0)) + 0.5 * 1.2 * 1.15 * v * v
        self.kw = f * v / 1000 / 0.85
        corte = self.kw < -1 and v > 6
        self.lh = 0.0 if corte else 1.1 + max(0, self.kw) * 3600 / (32200 * 0.30)
        kmh = v * 3.6
        if kmh < 6: r = 780 + random.uniform(-12, 12) + kmh * 60
        else:
            r = next((x for x in (kmh * k for k in (118, 72, 48, 36, 28, 23, 19.5, 17)) if x < 2300 + max(0, self.kw) * 28), kmh * 17)
            r = max(r, 1050)
        self.rpm += (r - self.rpm) * min(1, dt * 1.5)
        self.map = max(24, min(230, 30 + max(0, self.kw) * 1000 * 1.35 / max(self.rpm, 700))) if not corte else 24
        self.agua += (91 - self.agua) * dt / 150; self.aceite += (96 - self.aceite) * dt / 260
        self.odo += v * dt / 1000; self.litros += self.lh * dt / 3600; self.seg += dt
        self.nivel = max(0, self.inicial - self.litros / TANQUE * 100)

class Obd(threading.Thread):
    """Un ELM327 v1.5 por TCP. Llega al celu por el cable, con `adb reverse`."""
    def __init__(self, auto, ruta, caudal):
        super().__init__(daemon=True); self.a, self.r, self.activo, self.con = auto, ruta, True, None
        self.pids = {
            0x0C: lambda: self.n(self.a.rpm * 4, 2), 0x0D: lambda: self.n(self.r.vel * 3.6, 1), 0x0B: lambda: self.n(self.a.map, 1), 0x04: lambda: self.n(min(100, 18 + max(0, self.a.kw) * 1.1) * 2.55, 1),
            0x11: lambda: self.n(min(100, 14 + max(0, self.a.kw)) * 2.55, 1), 0x05: lambda: self.n(self.a.agua + 40, 1), 0x5C: lambda: self.n(self.a.aceite + 40, 1), 0x0F: lambda: self.n(72, 1), 0x46: lambda: self.n(67, 1),
            0x33: lambda: self.n(100, 1), 0x0E: lambda: self.n((14 + 64) * 2, 1), 0x06: lambda: self.n(129, 1), 0x07: lambda: self.n(131, 1), 0x42: lambda: self.n(14100 + random.randint(-60, 60), 2),
            0x1F: lambda: self.n(self.a.seg, 2), 0x31: lambda: self.n(6120, 2), 0x21: lambda: self.n(0, 2), 0x2F: lambda: self.n(self.a.nivel * 2.55, 1), 0x3C: lambda: self.n((430 + 40) * 10, 2), 0x51: lambda: self.n(1, 1),
            0xA6: lambda: self.n(self.a.odo * 10, 4), 0x23: lambda: self.n(9000, 2), 0x03: lambda: self.n(0x0200, 2), 0x44: lambda: self.n((1.99 if self.a.lh == 0 else 1.0) * 32768, 2)}
        if caudal: self.pids[0x5E] = lambda: self.n(self.a.lh * 20, 2)
        else: self.pids[0x10] = lambda: self.n((self.a.lh * 14.1 * 745 / 3600 if self.a.lh else 3) * 100, 2)
    @staticmethod
    def n(v, b): return f"{max(0, min(256**b - 1, round(v))):0{b*2}X}"
    def mascara(self, base):
        m = 0
        for p in self.pids:
            if base < p <= base + 32: m |= 1 << (32 - (p - base))
        if any(p > base + 32 for p in self.pids): m |= 1
        return f"{m:08X}"
    def responder(self, c):
        c = c.replace(" ", "").upper()
        if c == "ATZ": return "\rELM327 v1.5"
        if c == "ATRV": return "14.1V"
        if c == "ATDP": return "AUTO, ISO 15765-4 (CAN 11/500)"
        if c.startswith("AT"): return "OK"
        if c == "0902": return "014\r0:49020153494D\r1:554C41444F5441\r2:424C45524F3031"
        if c.startswith("01") and len(c) >= 4:
            p = int(c[2:4], 16)
            if p % 32 == 0: return f"41{p:02X}{self.mascara(p)}"
            if p in self.pids: return f"41{p:02X}{self.pids[p]()}"
        return "NO DATA"
    def poner(self, si):
        self.activo = si
        if not si and self.con:
            try: self.con.shutdown(socket.SHUT_RDWR)
            except OSError: pass
    def run(self):
        s = socket.socket(); s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1); s.bind(("127.0.0.1", PUERTO)); s.listen(4)
        while True:
            con, _ = s.accept()
            if not self.activo: con.close(); continue
            self.con = con; threading.Thread(target=self.atender, args=(con,), daemon=True).start()
    def atender(self, con):
        b = b""
        try:
            while self.activo and (d := con.recv(256)):
                b += d
                while b"\r" in b:
                    c, b = b.split(b"\r", 1); time.sleep(0.02)
                    con.sendall((self.responder(c.decode(errors="ignore").strip()) + "\r\r>").encode())
        except OSError: pass
        con.close()

def puente():
    """El cambio a modo auto reinicia el USB y borra el `adb reverse`: se vuelve a poner cuando falta."""
    while True:
        try:
            l = subprocess.run(["adb", "-d", "reverse", "--list"], capture_output=True, text=True, timeout=5).stdout
            if str(PUERTO) not in l: subprocess.run(["adb", "-d", "reverse", f"tcp:{PUERTO}", f"tcp:{PUERTO}"], capture_output=True, timeout=5)
        except (subprocess.TimeoutExpired, OSError): pass
        time.sleep(3)

def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--marcha", action="store_true"); ap.add_argument("--obd", action="store_true")
    ap.add_argument("--nivel", type=float, default=68.4, help="con cuánto tanque arranca, en %%")
    ap.add_argument("--caudal", action="store_true", help="el OBD2 informa el caudal de combustible en vez del de aire")
    ap.add_argument("--puente", action="store_true", help="sin emulador: pasa el OBD2 de la PC al celu por adb"); ap.add_argument("--sin-semaforos", action="store_true"); ap.add_argument("--vel-max", type=float, default=80)
    c = sys.argv.index("--"); o, cmd = ap.parse_args(sys.argv[1:c]), sys.argv[c + 1:]
    ruta, auto = Ruta(o.vel_max / 3.6, not o.sin_semaforos), Auto(o.nivel); obd = None
    if o.obd: obd = Obd(auto, ruta, o.caudal); obd.start()
    if o.obd and o.puente: threading.Thread(target=puente, daemon=True).start()
    print("El auto " + ("arranca solo" if o.marcha else "queda detenido") + (", con OBD2 simulado (elegilo en Tablero: Ajustes, OBD2, Simulado)." if o.obd else ", sin OBD2."))
    print("Comandos: pausa | seguir | vel 60 | cargar 30 (litros) | " + ("obd no | obd si | " if o.obd else "") + "y los del emulador (help, night, day)\n", flush=True)
    pid, fd = pty.fork()
    if pid == 0: os.execvp(cmd[0], cmd)
    t = termios.tcgetattr(fd); t[3] &= ~termios.ECHO; termios.tcsetattr(fd, termios.TCSANOW, t)
    for s in (signal.SIGTERM, signal.SIGHUP): signal.signal(s, lambda *_: os.kill(pid, signal.SIGTERM))
    log = open(os.path.join(CACHE, "tablero-emulador.log"), "w", buffering=1)
    entradas, cola, buf, estado, silencio, listo, prox, cuenta = [fd, 0], "", "", "espera", 0, None, 0, 0
    def mandar(*l):
        nonlocal silencio
        silencio = time.monotonic() + 0.3
        os.write(fd, ("\n".join(l) + "\n").encode())
    def quieto(): mandar("speed 0", "restrict none")
    def andando(): mandar("restrict all")
    try:
        while True:
            for f in select.select(entradas, [], [], 0.05)[0]:
                if f == fd:
                    try: d = os.read(fd, 65536)
                    except OSError: d = b""
                    if not d: raise EOFError
                    s = d.decode(errors="replace"); log.write(s)
                    if estado == "espera":
                        cola = (cola + s)[-4000:]
                        if "Verify returned: ok" in cola: estado, listo = "conectado", time.monotonic() + 6
                    if time.monotonic() > silencio: sys.stdout.write(s); sys.stdout.flush()
                    continue
                d = os.read(0, 4096)
                if not d: entradas.remove(0); continue
                buf += d.decode(errors="replace")
                while "\n" in buf:
                    l, buf = buf.split("\n", 1); w = l.split()
                    if w == ["pausa"] and estado == "viaje": estado = "quieto"; ruta.vel = 0.0; quieto(); print("Detenido.")
                    elif w == ["seguir"] and estado == "quieto": estado = "viaje"; andando(); print("En marcha.")
                    elif len(w) == 2 and w[0] == "vel" and w[1].isdigit() and int(w[1]) > 0: ruta.vmax = int(w[1]) / 3.6; print(f"Máxima: {w[1]} km/h")
                    elif len(w) == 2 and w[0] == "cargar" and w[1].isdigit(): auto.litros -= min(int(w[1]), TANQUE * (100 - auto.nivel) / 100); auto.nivel = auto.inicial - auto.litros / TANQUE * 100; print(f"Cargaste {w[1]} litros: {auto.nivel:.0f} %")
                    elif len(w) == 2 and w[0] == "obd" and obd: obd.poner(w[1] == "si"); mandar("tollcard " + ("insert" if w[1] == "si" else "remove")); print("OBD2 " + ("encendido." if w[1] == "si" else "desenchufado."))
                    else: os.write(fd, (l + "\n").encode())
            ya = time.monotonic()
            if estado == "conectado" and ya > listo:
                estado, prox = ("viaje" if o.marcha else "quieto"), ya; andando() if o.marcha else quieto()
                # Así sabe la app que este emulador trae OBD2: el simulado corre adentro de ella.
                if o.obd: mandar("tollcard insert")
            if estado in ("viaje", "quieto") and ya >= prox:
                prox = max(prox + 1, ya); a = 0.0
                if estado == "viaje": a = ruta.paso(1.0)
                auto.paso(ruta.vel, a, ruta.pendiente() if ruta.vel > 0 else 0, 1.0)
                la, lo, r = ruta.lugar(); alt = ruta.altura(ruta.pos)
                m = [f"location {la:.6f} {lo:.6f} 4 {alt:.1f} {ruta.vel:.2f} {r:.1f}", f"speed {ruta.vel:.2f}", # A la interfaz táctil Android Auto sólo le pasa la brújula: el lugar va en los dos campos que sobran y el OBD2, en los decimales (ver Sentidos.kt).
                     f"compass {math.floor(r) % 360 + (0.25 if obd and obd.activo else 0):.2f} {la:.6f} {lo:.6f}"]
                if cuenta % 5 == 0: m += [f"fuel {round(auto.nivel)}", f"range {round(auto.nivel / 100 * TANQUE / 10.5 * 100)}", f"odometer {round(auto.odo)}", "lowfuel " + ("on" if auto.nivel < 12 else "off")]
                # Se repite: Android Auto no le cuenta a una app recién abierta lo que se avisó antes.
                if cuenta % 5 == 2 and obd and obd.activo: m.append("tollcard insert")
                cuenta += 1; mandar(*m)
                json.dump(dict(vel=ruta.vel * 3.6, rpm=auto.rpm, lh=auto.lh, litros=auto.litros, nivel=auto.nivel, odo=auto.odo, km=auto.odo - 18432, alt=alt, pend=ruta.pendiente() * 100, rumbo=r, lat=la, lon=lo, agua=auto.agua, map=auto.map, seg=auto.seg),
                          open(os.path.join(CACHE, "tablero-emulador.json"), "w"))
                print(f"\r  {ruta.vel*3.6:3.0f} km/h  {auto.rpm:4.0f} rpm  {auto.odo-18432:6.2f} km  {auto.nivel:4.1f} %  {alt:3.0f} m   ", end="", flush=True)
    except (EOFError, KeyboardInterrupt): pass
    finally:
        for f in (lambda: os.kill(pid, signal.SIGTERM), lambda: os.waitpid(pid, 0)):
            try: f()
            except (ProcessLookupError, ChildProcessError): pass
        if "desktop-head-unit" in cmd[0]: subprocess.run([sys.executable, os.path.join(AQUI, "destrabar.py")])
        if o.puente: subprocess.run(["adb", "-d", "reverse", "--remove", f"tcp:{PUERTO}"], capture_output=True)

if __name__ == "__main__": main()
