"""
Captura del frame cenital desde el smartphone.

El telefono corre IP Webcam (Android) o DroidCam y expone un JPEG en
`http://<IP>:8080/shot.jpg`. Es un endpoint sencillo pero fragil: el telefono
se duerme, cambia de IP por DHCP o devuelve un JPEG truncado si la camara
esta reenfocando. Esta clase absorbe todo eso.
"""

from __future__ import annotations

import logging
import time
from pathlib import Path

import cv2
import httpx
import numpy as np

log = logging.getLogger(__name__)


class CapturaError(RuntimeError):
    """No se pudo obtener un frame utilizable de la camara."""


class CapturaCamara:
    """Cliente HTTP con reintentos para la camara IP del smartphone."""

    def __init__(
        self,
        url: str,
        timeout_s: float = 8.0,
        usuario: str | None = None,
        password: str | None = None,
        reintentos: int = 3,
    ) -> None:
        self.url = url
        self.timeout_s = timeout_s
        self.reintentos = reintentos
        self._auth = (
            httpx.BasicAuth(usuario, password) if usuario and password else None
        )
        self._ultimo_error: str | None = None
        self._frames_ok = 0
        self._frames_fallidos = 0

    # -- Metricas expuestas al dashboard ---------------------------------
    @property
    def estadisticas(self) -> dict[str, object]:
        return {
            "url": self.url,
            "frames_ok": self._frames_ok,
            "frames_fallidos": self._frames_fallidos,
            "ultimo_error": self._ultimo_error,
        }

    # -- Captura ----------------------------------------------------------
    def obtener_frame(self) -> np.ndarray:
        """
        Descarga y decodifica un frame BGR.

        Reintenta con espera creciente porque el fallo tipico (el telefono
        acaba de despertar) se resuelve solo en uno o dos segundos.

        :raises CapturaError: si tras todos los reintentos no hay frame.
        """
        ultimo_fallo = "sin intentos"

        for intento in range(1, self.reintentos + 1):
            try:
                with httpx.Client(timeout=self.timeout_s, auth=self._auth) as cli:
                    resp = cli.get(self.url)
                    resp.raise_for_status()
                    datos = resp.content

                if len(datos) < 1024:
                    raise CapturaError(f"respuesta demasiado corta ({len(datos)} B)")

                buffer = np.frombuffer(datos, dtype=np.uint8)
                frame = cv2.imdecode(buffer, cv2.IMREAD_COLOR)
                if frame is None or frame.size == 0:
                    raise CapturaError("JPEG corrupto o truncado")

                self._frames_ok += 1
                self._ultimo_error = None
                return frame

            except Exception as exc:  # noqa: BLE001 - se reporta, no se traga
                ultimo_fallo = f"{type(exc).__name__}: {exc}"
                log.warning(
                    "Captura fallida (intento %d/%d): %s",
                    intento, self.reintentos, ultimo_fallo,
                )
                if intento < self.reintentos:
                    time.sleep(0.5 * intento)  # Espera creciente

        self._frames_fallidos += 1
        self._ultimo_error = ultimo_fallo
        raise CapturaError(f"No se pudo capturar de {self.url}: {ultimo_fallo}")

    # -- Utilidades -------------------------------------------------------
    @staticmethod
    def guardar(frame: np.ndarray, destino: Path, calidad: int = 85) -> Path:
        """
        Guarda un frame como JPEG de forma atomica.

        Se codifica en memoria con `imencode` y se vuelcan los bytes al fichero
        temporal, en vez de dejar que `imwrite` deduzca el formato: el temporal
        acaba en `.tmp` y OpenCV no sabria que codec usar con esa extension.
        El renombrado final es atomico, asi que el servidor web nunca sirve un
        JPEG a medio escribir.
        """
        destino.parent.mkdir(parents=True, exist_ok=True)
        ok, buffer = cv2.imencode(".jpg", frame, [cv2.IMWRITE_JPEG_QUALITY, calidad])
        if not ok:
            raise CapturaError(f"No se pudo codificar el frame para {destino}")
        temporal = destino.with_suffix(destino.suffix + ".tmp")
        temporal.write_bytes(buffer.tobytes())
        temporal.replace(destino)
        return destino

    @staticmethod
    def recortar_roi(
        frame: np.ndarray,
        x0: float, y0: float, x1: float, y1: float,
    ) -> np.ndarray:
        """
        Recorta la region de interes expresada en fracciones (0..1).

        Trabajar en fracciones y no en pixeles hace que la ROI siga siendo
        valida si se cambia la resolucion de la camara del telefono.
        """
        alto, ancho = frame.shape[:2]
        px0 = max(0, min(ancho - 1, int(x0 * ancho)))
        py0 = max(0, min(alto - 1, int(y0 * alto)))
        px1 = max(px0 + 1, min(ancho, int(x1 * ancho)))
        py1 = max(py0 + 1, min(alto, int(y1 * alto)))
        return frame[py0:py1, px0:px1]
