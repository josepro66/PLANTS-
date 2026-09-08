#!/usr/bin/env python3
"""
Simulador del nodo ESP32-S3 y de la camara del smartphone.

Permite levantar el sistema COMPLETO sin hardware: util para desarrollar el
dashboard, validar la logica agronomica y hacer una demo. Emula:

  * El servidor HTTP del firmware (`/api/estado`, `/api/comando`, `/api/ping`).
  * Un endpoint `/shot.jpg` que genera una bandeja sintetica cuyas plantulas
    crecen con el tiempo (y que puede contaminarse con moho a demanda).
  * Un modelo termico de primer orden: el calefactor calienta el sustrato con
    inercia y este pierde calor hacia el ambiente, de forma que se ve trabajar
    de verdad la histeresis del lazo de control.

Uso:
    python tools/simulador_esp32.py --puerto 8090 --velocidad 60

    # En otra terminal, apuntando el servidor al simulador:
    CAMARA_URL=http://127.0.0.1:8090/shot.jpg \
    ESP32_HOST=127.0.0.1:8090 TRANSPORTE=http \
    uvicorn app.main:app --port 8000
"""

from __future__ import annotations

import argparse
import json
import math
import random
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import cv2
import numpy as np


class NodoSimulado:
    """Modelo dinamico del germinador: clima, sustrato y crecimiento."""

    def __init__(self, velocidad: float = 60.0, con_moho: bool = False) -> None:
        #: Factor de aceleracion del tiempo (60 = un minuto real es una hora).
        self.velocidad = velocidad
        self.con_moho = con_moho
        self.t0 = time.time()
        self.lock = threading.Lock()

        # --- Estado fisico ---
        self.temp_aire = 22.0
        self.temp_sustrato = 22.0
        self.humedad_rel = 65.0
        self.humedad_suelo = 55.0

        # --- Actuadores ---
        self.pwm_calefactor = 0
        self.pwm_ventilador = 0
        self.pwm_led = 0
        self.rele_luz = False
        self.bomba_hasta = 0.0

        # --- Consignas y modo ---
        self.modo = "FAILSAFE"
        self.setpoint = 25.5
        self.histeresis = 0.5
        self.ultimo_comando = 0.0

        threading.Thread(target=self._bucle_fisico, daemon=True).start()

    # ------------------------------------------------------------------
    @property
    def horas_simuladas(self) -> float:
        return (time.time() - self.t0) * self.velocidad / 3600.0

    def _bucle_fisico(self) -> None:
        """Integra el modelo cada 500 ms."""
        dt = 0.5
        while True:
            with self.lock:
                # --- Watchdog de enlace, igual que el firmware real ---
                if self.ultimo_comando and (time.time() - self.ultimo_comando) > 300:
                    self.modo = "FAILSAFE"

                # --- Lazo termico local por histeresis ---
                if self.modo == "FAILSAFE":
                    if self.temp_sustrato < 24.0:
                        self.pwm_calefactor = 45
                    elif self.temp_sustrato > 27.0:
                        self.pwm_calefactor = 0
                elif self.modo == "AUTO":
                    if self.temp_sustrato < self.setpoint - self.histeresis:
                        self.pwm_calefactor = 45
                    elif self.temp_sustrato > self.setpoint + self.histeresis:
                        self.pwm_calefactor = 0

                # --- Modelo termico de primer orden ---
                # El sustrato gana calor del calefactor y lo pierde hacia el
                # aire; el ventilador acelera esa perdida.
                aporte = self.pwm_calefactor / 100.0 * 0.09
                perdida = (self.temp_sustrato - self.temp_aire) * 0.010
                perdida += self.pwm_ventilador / 100.0 * 0.020
                self.temp_sustrato += (aporte - perdida) * dt * self.velocidad / 60.0

                # El aire sigue al sustrato y al ambiente exterior (20 C).
                self.temp_aire += (
                    (self.temp_sustrato - self.temp_aire) * 0.004
                    + (20.0 - self.temp_aire) * 0.003
                ) * dt * self.velocidad / 60.0

                # --- Humedad: sube por evaporacion, baja al ventilar ---
                self.humedad_rel += (
                    self.humedad_suelo * 0.0016
                    - self.pwm_ventilador / 100.0 * 0.09
                    - 0.02
                ) * dt * self.velocidad / 60.0
                self.humedad_rel = max(25.0, min(99.0, self.humedad_rel))

                # --- Humedad de suelo: se seca; la bomba la repone ---
                secado = (0.006 + self.pwm_calefactor / 100.0 * 0.010) \
                    * dt * self.velocidad / 60.0
                self.humedad_suelo = max(0.0, self.humedad_suelo - secado)
                if time.time() < self.bomba_hasta:
                    self.humedad_suelo = min(100.0, self.humedad_suelo + 0.8 * dt)

                # Ruido de sensor, para que no parezcan datos de laboratorio.
                self.temp_aire += random.gauss(0, 0.01)
                self.humedad_rel += random.gauss(0, 0.05)

            time.sleep(dt)

    # ------------------------------------------------------------------
    def estado(self) -> dict:
        with self.lock:
            return {
                "device_id": "germinador-sim",
                "fw": "1.0.0-sim",
                "modo": self.modo,
                "uptime_s": int(time.time() - self.t0),
                "sensores": {
                    "temp_aire_c": round(self.temp_aire, 2),
                    "humedad_rel_pct": round(self.humedad_rel, 1),
                    "presion_hpa": 1013.2,
                    "temp_sustrato_c": round(self.temp_sustrato, 2),
                    "vpd_kpa": round(self._vpd(), 3),
                    "humedad_suelo_pct": round(self.humedad_suelo, 1),
                    "humedad_suelo_zonas": [
                        round(self.humedad_suelo + random.gauss(0, 1.5), 1)
                        for _ in range(3)
                    ],
                    "deposito_ok": True,
                    "bme280_ok": True,
                    "ds18b20_ok": True,
                },
                "actuadores": {
                    "pwm_calefactor": self.pwm_calefactor,
                    "pwm_ventilador": self.pwm_ventilador,
                    "pwm_led": self.pwm_led,
                    "rele_luz": self.rele_luz,
                    "bomba_activa": time.time() < self.bomba_hasta,
                },
                "consignas": {
                    "setpoint_temp_c": self.setpoint,
                    "histeresis_c": self.histeresis,
                },
                "diag": {
                    "rssi_dbm": -55, "wifi_ok": True, "mqtt_ok": False,
                    "heap_libre": 210000, "horas_simuladas": round(self.horas_simuladas, 2),
                },
            }

    def _vpd(self) -> float:
        svp = 0.6108 * math.exp((17.27 * self.temp_aire) / (self.temp_aire + 237.3))
        return max(0.0, svp - svp * self.humedad_rel / 100.0)

    def aplicar_comando(self, cmd: dict) -> dict:
        with self.lock:
            self.ultimo_comando = time.time()
            if "modo" in cmd:
                self.modo = cmd["modo"]
            elif self.modo == "FAILSAFE":
                self.modo = "AUTO"
            if "pwm_ventilador" in cmd:
                self.pwm_ventilador = max(0, min(100, int(cmd["pwm_ventilador"])))
            if "pwm_calefactor" in cmd:
                self.pwm_calefactor = max(0, min(90, int(cmd["pwm_calefactor"])))
            if "pwm_led" in cmd:
                self.pwm_led = max(0, min(100, int(cmd["pwm_led"])))
            if "estado_rele_luz" in cmd:
                self.rele_luz = bool(cmd["estado_rele_luz"])
            if "setpoint_temp" in cmd:
                self.setpoint = float(cmd["setpoint_temp"])
            if "histeresis" in cmd:
                self.histeresis = float(cmd["histeresis"])
            if cmd.get("pulso_riego_ms"):
                ms = min(15000, int(cmd["pulso_riego_ms"]))
                self.bomba_hasta = time.time() + ms / 1000.0
            return {"ok": True}

    # ------------------------------------------------------------------
    def generar_frame(self) -> bytes:
        """
        Bandeja sintetica: 48 alveolos cuyas plantulas crecen con el tiempo.

        El radio de cada plantula sigue una sigmoide en las horas simuladas,
        asi el servidor ve una curva de crecimiento realista y la maquina de
        estados recorre PREGERMINACION -> GERMINACION -> PLANTULA -> VEGETATIVO.
        """
        alto, ancho = 720, 1280
        rng = np.random.default_rng(42)

        # Sustrato con grano
        img = np.clip(
            np.full((alto, ancho, 3), (48, 58, 68), dtype=int)
            + rng.integers(-14, 14, (alto, ancho, 3)), 0, 255
        ).astype(np.uint8)

        # Rejilla de la bandeja
        filas, cols = 6, 8
        paso_x, paso_y = ancho // cols, alto // filas
        for i in range(1, cols):
            cv2.line(img, (i * paso_x, 0), (i * paso_x, alto), (35, 42, 50), 2)
        for j in range(1, filas):
            cv2.line(img, (0, j * paso_y), (ancho, j * paso_y), (35, 42, 50), 2)

        # Crecimiento sigmoide: nada las primeras horas, luego despega.
        h = self.horas_simuladas
        radio = 22.0 / (1.0 + math.exp(-(h - 8.0) / 3.0))

        if radio > 1.5:
            for j in range(filas):
                for i in range(cols):
                    # Cada alveolo germina en un momento ligeramente distinto.
                    desfase = ((i * 7 + j * 13) % 11) * 0.35
                    r = radio - desfase
                    if r < 1.5:
                        continue
                    cx = int(i * paso_x + paso_x / 2 + rng.integers(-6, 6))
                    cy = int(j * paso_y + paso_y / 2 + rng.integers(-6, 6))
                    verde = (int(55 + rng.integers(0, 20)),
                             int(150 + rng.integers(0, 60)),
                             int(60 + rng.integers(0, 25)))
                    # Dos cotiledones opuestos, como una plantula real.
                    cv2.ellipse(img, (cx - int(r * 0.5), cy), (int(r), int(r * 0.6)),
                                20, 0, 360, verde, -1)
                    cv2.ellipse(img, (cx + int(r * 0.5), cy), (int(r), int(r * 0.6)),
                                -20, 0, 360, verde, -1)

        # Foco de moho opcional
        if self.con_moho:
            cx, cy, r = 300, 500, 34
            lado = 2 * r + 6
            parche = np.clip(
                np.full((lado, lado, 3), 212, dtype=int)
                + rng.integers(-45, 45, (lado, lado, 3)), 0, 255
            ).astype(np.uint8)
            m = np.zeros((lado, lado), np.uint8)
            # Contorno irregular: el micelio no es un circulo perfecto.
            puntos = np.array([[
                [int(r + 3 + (r + rng.integers(-8, 8)) * math.cos(a)),
                 int(r + 3 + (r + rng.integers(-8, 8)) * math.sin(a))]
                for a in np.linspace(0, 2 * math.pi, 18, endpoint=False)
            ]], dtype=np.int32)
            cv2.fillPoly(m, puntos, 255)
            region = img[cy - r - 3:cy + r + 3, cx - r - 3:cx + r + 3]
            img[cy - r - 3:cy + r + 3, cx - r - 3:cx + r + 3] = np.where(
                m[..., None] > 0, parche, region)

        # Si la lampara esta encendida, la escena se ve mas iluminada.
        with self.lock:
            if self.rele_luz:
                img = np.clip(img.astype(int) + 28, 0, 255).astype(np.uint8)

        ok, buf = cv2.imencode(".jpg", img, [cv2.IMWRITE_JPEG_QUALITY, 85])
        if not ok:
            raise RuntimeError("No se pudo codificar el frame simulado")
        return buf.tobytes()


class Manejador(BaseHTTPRequestHandler):
    """Rutas HTTP del simulador (firmware + camara)."""

    nodo: NodoSimulado = None  # Inyectado en main()

    def _responder(self, codigo: int, cuerpo: bytes, tipo: str) -> None:
        self.send_response(codigo)
        self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(len(cuerpo)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        self.wfile.write(cuerpo)

    def do_GET(self):  # noqa: N802 - nombre impuesto por la libreria
        if self.path.startswith("/shot.jpg"):
            self._responder(200, self.nodo.generar_frame(), "image/jpeg")
        elif self.path.startswith("/api/estado"):
            self._responder(200, json.dumps(self.nodo.estado()).encode(),
                            "application/json")
        elif self.path.startswith("/api/ping"):
            self.nodo.ultimo_comando = time.time()
            self._responder(200, b'{"pong":true}', "application/json")
        else:
            self._responder(404, b'{"error":"ruta desconocida"}', "application/json")

    def do_POST(self):  # noqa: N802
        if not self.path.startswith("/api/comando"):
            self._responder(404, b'{"error":"ruta desconocida"}', "application/json")
            return
        largo = int(self.headers.get("Content-Length", 0))
        try:
            cmd = json.loads(self.rfile.read(largo) or b"{}")
        except json.JSONDecodeError:
            self._responder(400, b'{"ok":false,"error":"JSON invalido"}',
                            "application/json")
            return
        resp = self.nodo.aplicar_comando(cmd)
        self._responder(200, json.dumps(resp).encode(), "application/json")

    def log_message(self, formato, *args):
        pass  # Silencio: el log del simulador ensuciaria la consola


def main() -> None:
    ap = argparse.ArgumentParser(description="Simulador del nodo ESP32-S3")
    ap.add_argument("--puerto", type=int, default=8090)
    ap.add_argument("--velocidad", type=float, default=60.0,
                    help="Aceleracion del tiempo (60 = 1 min real es 1 h)")
    ap.add_argument("--con-moho", action="store_true",
                    help="Anade un foco de moho a la bandeja")
    args = ap.parse_args()

    Manejador.nodo = NodoSimulado(velocidad=args.velocidad, con_moho=args.con_moho)
    servidor = ThreadingHTTPServer(("0.0.0.0", args.puerto), Manejador)

    print(f"Simulador escuchando en http://127.0.0.1:{args.puerto}")
    print(f"  Camara : http://127.0.0.1:{args.puerto}/shot.jpg")
    print(f"  Nodo   : http://127.0.0.1:{args.puerto}/api/estado")
    print(f"  Tiempo acelerado x{args.velocidad:g}")
    try:
        servidor.serve_forever()
    except KeyboardInterrupt:
        print("\nSimulador detenido")


if __name__ == "__main__":
    main()
