#!/usr/bin/env python3
"""Saca al celu del modo auto reiniciando su conexión USB desde la PC. No usa adb, así que anda aunque pida permiso."""
import errno, fcntl, glob, os, sys, time
USBDEVFS_RESET = ord("U") << 8 | 20

def trabado():
    for d in glob.glob("/sys/bus/usb/devices/*/idVendor"):
        b = os.path.dirname(d)
        try:
            if open(d).read().strip() == "18d1" and open(b + "/idProduct").read().strip() in ("2d00", "2d01"):
                return "/dev/bus/usb/%03d/%03d" % (int(open(b + "/busnum").read()), int(open(b + "/devnum").read()))
        except OSError: pass

for intento in range(4):
    n = trabado()
    if not n: sys.exit(0)
    try:
        f = os.open(n, os.O_WRONLY)
        try: fcntl.ioctl(f, USBDEVFS_RESET, 0)
        finally: os.close(f)
    except OSError as e:
        if e.errno != errno.ENODEV: print("Reinicio USB:", e)  # ENODEV es que ya se fue: justo lo que se busca
    for _ in range(12):
        time.sleep(0.5)
        if not trabado(): time.sleep(1.5); break
sys.exit(1 if trabado() else 0)
