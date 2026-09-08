"""
Transporte hacia el controlador ESP32-S3.

Dos caminos intercambiables tras la misma interfaz:

  * MQTT (recomendado): el ESP32 publica telemetria en
    `cultivo/<id>/telemetria` y escucha comandos en `cultivo/<id>/comando`.
    Es push, tolera reconexiones y el Last Will avisa si el nodo desaparece.

  * HTTP REST: el servidor consulta `GET /api/estado` y envia
    `POST /api/comando` directamente contra el ESP32. No necesita broker,
    util para depurar o para instalaciones minimas.

La clase alterna a HTTP automaticamente si MQTT no esta disponible, de modo
que perder el broker degrada el sistema pero no lo detiene.
"""

from __future__ import annotations

import json
import logging
import threading
from collections.abc import Callable
from datetime import datetime

import httpx

from ..schemas import ComandoControl, Telemetria

log = logging.getLogger(__name__)

try:
    import paho.mqtt.client as mqtt
    MQTT_DISPONIBLE = True
except ImportError:  # pragma: no cover - depende del entorno
    MQTT_DISPONIBLE = False


class TransporteError(RuntimeError):
    """No se pudo entregar un comando al controlador."""


class TransporteESP32:
    """Cliente dual MQTT/HTTP hacia el nodo mecatronico."""

    def __init__(
        self,
        device_id: str,
        modo: str = "mqtt",
        mqtt_host: str = "127.0.0.1",
        mqtt_port: int = 1883,
        mqtt_user: str | None = None,
        mqtt_password: str | None = None,
        esp32_host: str = "192.168.1.60",
        timeout_s: float = 5.0,
        on_telemetria: Callable[[Telemetria], None] | None = None,
    ) -> None:
        self.device_id = device_id
        self.modo = modo.lower()
        self.esp32_host = esp32_host
        self.timeout_s = timeout_s
        self.on_telemetria = on_telemetria

        self.topic_telemetria = f"cultivo/{device_id}/telemetria"
        self.topic_comando = f"cultivo/{device_id}/comando"
        self.topic_estado = f"cultivo/{device_id}/estado"
        self.topic_ack = f"cultivo/{device_id}/ack"

        self.ultima_telemetria: Telemetria | None = None
        self.ultimo_ack: dict | None = None
        self.nodo_online = False
        self.mqtt_conectado = False
        self._lock = threading.Lock()

        self._mqtt_host = mqtt_host
        self._mqtt_port = mqtt_port
        self._cliente: "mqtt.Client | None" = None

        if self.modo == "mqtt" and MQTT_DISPONIBLE:
            self._iniciar_mqtt(mqtt_user, mqtt_password)
        elif self.modo == "mqtt":
            log.warning("paho-mqtt no instalado; se usara transporte HTTP")
            self.modo = "http"

    # ------------------------------------------------------------------
    # MQTT
    # ------------------------------------------------------------------
    def _iniciar_mqtt(self, usuario: str | None, password: str | None) -> None:
        # CallbackAPIVersion.VERSION2 es obligatorio en paho-mqtt 2.x.
        self._cliente = mqtt.Client(
            mqtt.CallbackAPIVersion.VERSION2,
            client_id=f"servidor-ia-{self.device_id}",
        )
        if usuario:
            self._cliente.username_pw_set(usuario, password or "")

        self._cliente.on_connect = self._on_connect
        self._cliente.on_message = self._on_message
        self._cliente.on_disconnect = self._on_disconnect
        # Reintento exponencial gestionado por la propia libreria.
        self._cliente.reconnect_delay_set(min_delay=1, max_delay=60)

        try:
            self._cliente.connect_async(self._mqtt_host, self._mqtt_port, keepalive=60)
            self._cliente.loop_start()   # Hilo propio, no bloquea el servidor
            log.info("Cliente MQTT arrancado hacia %s:%d",
                     self._mqtt_host, self._mqtt_port)
        except Exception as exc:  # noqa: BLE001
            log.error("No se pudo arrancar MQTT (%s); se cae a HTTP", exc)
            self.modo = "http"

    def _on_connect(self, client, userdata, flags, reason_code, properties=None):
        if reason_code == 0:
            self.mqtt_conectado = True
            client.subscribe([(self.topic_telemetria, 0),
                              (self.topic_estado, 1),
                              (self.topic_ack, 0)])
            log.info("MQTT conectado; suscrito a la telemetria de %s",
                     self.device_id)
        else:
            self.mqtt_conectado = False
            log.error("MQTT rechazo la conexion: %s", reason_code)

    def _on_disconnect(self, client, userdata, *args):
        self.mqtt_conectado = False
        log.warning("MQTT desconectado; la libreria reintentara sola")

    def _on_message(self, client, userdata, msg):
        try:
            payload = json.loads(msg.payload.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exc:
            log.warning("Mensaje MQTT ilegible en %s: %s", msg.topic, exc)
            return

        if msg.topic == self.topic_telemetria:
            self._procesar_telemetria(payload)
        elif msg.topic == self.topic_estado:
            # Publicado con retain por el firmware y por su Last Will.
            self.nodo_online = bool(payload.get("online", False))
            if not self.nodo_online:
                log.warning("El nodo %s se ha desconectado (Last Will)",
                            self.device_id)
        elif msg.topic == self.topic_ack:
            with self._lock:
                self.ultimo_ack = payload
            if not payload.get("ok", True):
                log.warning("El nodo rechazo un comando: %s", payload)

    def _procesar_telemetria(self, payload: dict) -> None:
        try:
            tel = Telemetria(**payload)
        except Exception as exc:  # noqa: BLE001
            log.warning("Telemetria con formato inesperado: %s", exc)
            return
        tel.recibido_en = datetime.now()
        with self._lock:
            self.ultima_telemetria = tel
            self.nodo_online = True
        if self.on_telemetria is not None:
            try:
                self.on_telemetria(tel)
            except Exception:  # noqa: BLE001
                log.exception("El callback de telemetria fallo")

    # ------------------------------------------------------------------
    # API publica
    # ------------------------------------------------------------------
    def enviar_comando(self, comando: ComandoControl) -> bool:
        """
        Envia un comando al nodo. Devuelve True si se entrego.

        Con MQTT conectado se publica con QoS 1 (entrega garantizada al
        broker); si no, se intenta el POST HTTP directo al ESP32.
        """
        payload = comando.payload()
        if not payload:
            return True   # Nada que enviar no es un fallo

        cuerpo = json.dumps(payload)

        if self.modo == "mqtt" and self._cliente is not None and self.mqtt_conectado:
            info = self._cliente.publish(self.topic_comando, cuerpo, qos=1)
            if info.rc == mqtt.MQTT_ERR_SUCCESS:
                log.debug("Comando publicado por MQTT: %s", cuerpo)
                return True
            log.warning("Publicacion MQTT fallida (rc=%s); se prueba HTTP", info.rc)

        return self._enviar_http(cuerpo)

    def _enviar_http(self, cuerpo: str) -> bool:
        url = f"http://{self.esp32_host}/api/comando"
        try:
            with httpx.Client(timeout=self.timeout_s) as cli:
                resp = cli.post(url, content=cuerpo,
                                headers={"Content-Type": "application/json"})
                resp.raise_for_status()
            log.debug("Comando entregado por HTTP a %s", url)
            return True
        except Exception as exc:  # noqa: BLE001
            log.error("No se pudo entregar el comando por HTTP: %s", exc)
            return False

    def leer_telemetria(self) -> Telemetria | None:
        """
        Devuelve la ultima telemetria conocida.

        En modo MQTT llega por push; en modo HTTP se sondea el ESP32 aqui.
        """
        if self.modo == "http" or not self.mqtt_conectado:
            self._sondear_http()
        with self._lock:
            return self.ultima_telemetria

    def _sondear_http(self) -> None:
        url = f"http://{self.esp32_host}/api/estado"
        try:
            with httpx.Client(timeout=self.timeout_s) as cli:
                resp = cli.get(url)
                resp.raise_for_status()
                self._procesar_telemetria(resp.json())
        except Exception as exc:  # noqa: BLE001
            log.debug("Sondeo HTTP del nodo fallido: %s", exc)
            with self._lock:
                self.nodo_online = False

    def latido(self) -> bool:
        """
        Mantiene vivo el watchdog de enlace del firmware.

        Debe llamarse mas a menudo que WATCHDOG_LINK_TIMEOUT_MS (5 min) o el
        nodo entrara en contingencia aunque todo funcione.
        """
        return self.enviar_comando(ComandoControl(modo="AUTO"))

    def estado(self) -> dict:
        """Diagnostico del transporte para el dashboard."""
        with self._lock:
            tel = self.ultima_telemetria
            return {
                "modo": self.modo,
                "mqtt_conectado": self.mqtt_conectado,
                "nodo_online": self.nodo_online,
                "broker": f"{self._mqtt_host}:{self._mqtt_port}",
                "esp32_host": self.esp32_host,
                "ultimo_ack": self.ultimo_ack,
                "ultima_telemetria_en": (
                    tel.recibido_en.isoformat() if tel else None
                ),
            }

    def cerrar(self) -> None:
        """Cierra limpiamente el cliente MQTT."""
        if self._cliente is not None:
            try:
                self._cliente.loop_stop()
                self._cliente.disconnect()
            except Exception:  # noqa: BLE001
                pass
