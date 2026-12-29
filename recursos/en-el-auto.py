#!/usr/bin/env python3
"""Pega una captura de Tablero en la foto de la pantalla de la Rampage: en-el-auto.py captura.png [salida.png]"""
import os, sys
from PIL import Image
f = Image.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "pantalla-rampage.jpg")).convert("RGB")
x0, y0, x1, y1 = (round(v * f.width / 1999) for v in (572, 345, 1355, 795))
f.paste(Image.open(sys.argv[1]).convert("RGB").resize((x1 - x0, y1 - y0)), (x0, y0))
f.save(sys.argv[2] if len(sys.argv) > 2 else "en-el-auto.png")
