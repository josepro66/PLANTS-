"""
Historico persistente en SQLite.

Se elige SQLite y no un TSDB porque el volumen es minusculo (un registro cada
pocos segundos), no requiere servidor aparte y el fichero se copia con un `cp`.

Todas las escrituras pasan por un lock: SQLite admite varios lectores pero un
solo escritor, y el servidor escribe desde el hilo de MQTT y desde los bucles
asincronos.
"""

from __future__ import annotations

import json
import logging
import sqlite3
import threading
from datetime import datetime, timedelta
from pathlib import Path
from typing import Any

from .schemas import Alerta, ResultadoAnalisis, Telemetria

log = logging.getLogger(__name__)

ESQUEMA = """
CREATE TABLE IF NOT EXISTS telemetria (
    id                INTEGER PRIMARY KEY AUTOINCREMENT,
    ts                TEXT    NOT NULL,
    temp_aire_c       REAL,
    humedad_rel_pct   REAL,
    presion_hpa       REAL,
    temp_sustrato_c   REAL,
    vpd_kpa           REAL,
    humedad_suelo_pct REAL,
    pwm_calefactor    INTEGER,
    pwm_ventilador    INTEGER,
    rele_luz          INTEGER,
    modo              TEXT
);
CREATE INDEX IF NOT EXISTS idx_telemetria_ts ON telemetria(ts);

CREATE TABLE IF NOT EXISTS analisis (
    id                  INTEGER PRIMARY KEY AUTOINCREMENT,
    ts                  TEXT    NOT NULL,
    cobertura_verde_pct REAL,
    n_brotes            INTEGER,
    cobertura_moho_pct  REAL,
    n_focos_moho        INTEGER,
    germinacion         INTEGER,
    riesgo_hongo        INTEGER,
    fase                TEXT,
    imagen              TEXT
);
CREATE INDEX IF NOT EXISTS idx_analisis_ts ON analisis(ts);

CREATE TABLE IF NOT EXISTS alertas (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    ts        TEXT NOT NULL,
    nivel     TEXT NOT NULL,
    codigo    TEXT NOT NULL,
    mensaje   TEXT NOT NULL,
    atendida  INTEGER DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_alertas_ts ON alertas(ts);

CREATE TABLE IF NOT EXISTS eventos (
    id      INTEGER PRIMARY KEY AUTOINCREMENT,
    ts      TEXT NOT NULL,
    codigo  TEXT NOT NULL,
    detalle TEXT
);
"""


class Historico:
    """Acceso al historico de telemetria, analisis y alertas."""

    def __init__(self, ruta: Path) -> None:
        self.ruta = Path(ruta)
        self.ruta.parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.Lock()
        # check_same_thread=False: la conexion se comparte entre el hilo MQTT
        # y el bucle asincrono, y el lock garantiza el acceso serializado.
        self._con = sqlite3.connect(str(self.ruta), check_same_thread=False)
        self._con.row_factory = sqlite3.Row
        # WAL permite leer mientras se escribe, que es justo el patron del
        # dashboard consultando mientras entra telemetria.
        self._con.execute("PRAGMA journal_mode=WAL")
        self._con.executescript(ESQUEMA)
        self._con.commit()
        log.info("Historico abierto en %s", self.ruta)

    # ------------------------------------------------------------------
    # Escritura
    # ------------------------------------------------------------------
    def guardar_telemetria(self, tel: Telemetria) -> None:
        s, a = tel.sensores, tel.actuadores
        with self._lock:
            self._con.execute(
                """INSERT INTO telemetria
                   (ts, temp_aire_c, humedad_rel_pct, presion_hpa,
                    temp_sustrato_c, vpd_kpa, humedad_suelo_pct,
                    pwm_calefactor, pwm_ventilador, rele_luz, modo)
                   VALUES (?,?,?,?,?,?,?,?,?,?,?)""",
                (tel.recibido_en.isoformat(), s.temp_aire_c, s.humedad_rel_pct,
                 s.presion_hpa, s.temp_sustrato_c, s.vpd_kpa, s.humedad_suelo_pct,
                 a.pwm_calefactor, a.pwm_ventilador, int(a.rele_luz), tel.modo),
            )
            self._con.commit()

    def guardar_analisis(
        self, res: ResultadoAnalisis, fase: str, imagen: str | None = None
    ) -> None:
        with self._lock:
            self._con.execute(
                """INSERT INTO analisis
                   (ts, cobertura_verde_pct, n_brotes, cobertura_moho_pct,
                    n_focos_moho, germinacion, riesgo_hongo, fase, imagen)
                   VALUES (?,?,?,?,?,?,?,?,?)""",
                (res.timestamp.isoformat(), res.cobertura_verde_pct, res.n_brotes,
                 res.cobertura_moho_pct, res.n_focos_moho,
                 int(res.germinacion_detectada), int(res.riesgo_hongo),
                 fase, imagen),
            )
            self._con.commit()

    def guardar_alerta(self, alerta: Alerta) -> None:
        with self._lock:
            self._con.execute(
                "INSERT INTO alertas (ts, nivel, codigo, mensaje) VALUES (?,?,?,?)",
                (alerta.timestamp.isoformat(), alerta.nivel.value,
                 alerta.codigo, alerta.mensaje),
            )
            self._con.commit()

    def guardar_evento(self, codigo: str, detalle: Any = None) -> None:
        with self._lock:
            self._con.execute(
                "INSERT INTO eventos (ts, codigo, detalle) VALUES (?,?,?)",
                (datetime.now().isoformat(), codigo,
                 json.dumps(detalle, default=str) if detalle is not None else None),
            )
            self._con.commit()

    # ------------------------------------------------------------------
    # Lectura
    # ------------------------------------------------------------------
    def serie_telemetria(self, horas: int = 24, maximo: int = 800) -> list[dict]:
        """
        Serie temporal para la grafica del dashboard.

        Se submuestrea en SQL (tomando 1 de cada N filas por su rowid) en vez
        de traer 20.000 puntos y adelgazarlos en el navegador.
        """
        desde = (datetime.now() - timedelta(hours=horas)).isoformat()
        with self._lock:
            total = self._con.execute(
                "SELECT COUNT(*) AS n FROM telemetria WHERE ts >= ?", (desde,)
            ).fetchone()["n"]
            paso = max(1, total // maximo)
            filas = self._con.execute(
                """SELECT * FROM telemetria
                   WHERE ts >= ? AND (id % ?) = 0
                   ORDER BY ts ASC""",
                (desde, paso),
            ).fetchall()
        return [dict(f) for f in filas]

    def serie_analisis(self, horas: int = 168, maximo: int = 500) -> list[dict]:
        """Historico de crecimiento (cobertura foliar frente al tiempo)."""
        desde = (datetime.now() - timedelta(hours=horas)).isoformat()
        with self._lock:
            filas = self._con.execute(
                "SELECT * FROM analisis WHERE ts >= ? ORDER BY ts ASC LIMIT ?",
                (desde, maximo),
            ).fetchall()
        return [dict(f) for f in filas]

    def alertas_recientes(self, limite: int = 50) -> list[dict]:
        with self._lock:
            filas = self._con.execute(
                "SELECT * FROM alertas ORDER BY id DESC LIMIT ?", (limite,)
            ).fetchall()
        return [dict(f) for f in filas]

    def marcar_alertas_atendidas(self) -> int:
        with self._lock:
            cur = self._con.execute(
                "UPDATE alertas SET atendida = 1 WHERE atendida = 0"
            )
            self._con.commit()
            return cur.rowcount

    # ------------------------------------------------------------------
    # Mantenimiento
    # ------------------------------------------------------------------
    def purgar(self, dias: int = 30) -> int:
        """Borra los registros mas viejos que `dias`. Devuelve las filas."""
        limite = (datetime.now() - timedelta(days=dias)).isoformat()
        with self._lock:
            n = 0
            for tabla in ("telemetria", "analisis", "alertas", "eventos"):
                n += self._con.execute(
                    f"DELETE FROM {tabla} WHERE ts < ?", (limite,)  # noqa: S608
                ).rowcount
            self._con.commit()
        if n:
            log.info("Purgados %d registros anteriores a %s", n, limite)
        return n

    def cerrar(self) -> None:
        with self._lock:
            self._con.close()
