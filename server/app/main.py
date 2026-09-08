"""
Servidor central del germinador de precision.

Orquesta las tres capas:
    smartphone (camara IP)  ->  pipeline de vision  ->  controlador agronomico
                                                            |
                                        MQTT/HTTP           v
                                    <--------------------  ESP32-S3
                                          telemetria

Y expone:
    * Dashboard web en `/`.
    * API REST en `/api/*` para control manual e historico.
    * WebSocket en `/ws` que empuja el estado completo al navegador.

Arranque:
    cd server && uvicorn app.main:app --host 0.0.0.0 --port 8000
"""

from __future__ import annotations

import asyncio
import contextlib
import json
import logging
from contextlib import asynccontextmanager
from datetime import datetime
from pathlib import Path

from fastapi import FastAPI, HTTPException, Request, WebSocket, WebSocketDisconnect
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse
from fastapi.staticfiles import StaticFiles
from fastapi.templating import Jinja2Templates

from .config import settings
from .control import ControladorAgronomico, TransporteESP32
from .schemas import Alerta, ComandoControl, NivelAlerta, ResultadoAnalisis
from .storage import Historico
from .vision import AnalizadorCultivo, CapturaCamara, CapturaError

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
)
log = logging.getLogger("germinador")

WEB_DIR = Path(__file__).parent / "web"
FRAME_ANOTADO = settings.capturas_dir / "ultimo_anotado.jpg"
FRAME_CRUDO = settings.capturas_dir / "ultimo_crudo.jpg"


# ===========================================================================
# Gestor de conexiones WebSocket
# ===========================================================================
class GestorWebSocket:
    """Difunde el estado a todos los navegadores conectados."""

    def __init__(self) -> None:
        self._conexiones: set[WebSocket] = set()
        self._lock = asyncio.Lock()

    async def conectar(self, ws: WebSocket) -> None:
        await ws.accept()
        async with self._lock:
            self._conexiones.add(ws)
        log.info("Dashboard conectado (%d activos)", len(self._conexiones))

    async def desconectar(self, ws: WebSocket) -> None:
        async with self._lock:
            self._conexiones.discard(ws)

    async def difundir(self, mensaje: dict) -> None:
        """Envia a todos; descarta las conexiones muertas sin romper el bucle."""
        if not self._conexiones:
            return
        datos = json.dumps(mensaje, default=str)
        async with self._lock:
            conexiones = list(self._conexiones)
        caidas = []
        for ws in conexiones:
            try:
                await ws.send_text(datos)
            except Exception:  # noqa: BLE001 - navegador cerrado sin avisar
                caidas.append(ws)
        if caidas:
            async with self._lock:
                for ws in caidas:
                    self._conexiones.discard(ws)

    @property
    def n_clientes(self) -> int:
        return len(self._conexiones)


# ===========================================================================
# Estado del servidor
# ===========================================================================
class Sistema:
    """Contenedor de los componentes vivos y del ultimo estado conocido."""

    def __init__(self) -> None:
        self.camara = CapturaCamara(
            settings.camara_url, settings.camara_timeout_s,
            settings.camara_usuario, settings.camara_password,
        )
        self.analizador = AnalizadorCultivo(
            area_min_brote_px=settings.area_min_brote_px,
            area_min_moho_px=settings.area_min_moho_px,
            umbral_moho_pct=settings.umbral_moho_pct,
            umbral_germinacion_pct=settings.umbral_germinacion_pct,
            min_brotes=settings.min_brotes_germinacion,
            yolo_model_path=settings.yolo_model_path,
            yolo_conf=settings.yolo_conf,
        )
        self.agronomo = ControladorAgronomico(
            temp_germinacion_c=settings.temp_germinacion_c,
            temp_vegetativo_c=settings.temp_vegetativo_c,
            humedad_suelo_min_pct=settings.humedad_suelo_min_pct,
            humedad_suelo_objetivo_pct=settings.humedad_suelo_objetivo_pct,
            pulso_riego_ms=settings.pulso_riego_ms,
            fotoperiodo_horas=settings.fotoperiodo_horas,
            hora_encendido_luz=settings.hora_encendido_luz,
            confirmaciones=settings.confirmaciones_necesarias,
        )
        self.historico = Historico(settings.db_path)
        self.ws = GestorWebSocket()
        self.transporte = TransporteESP32(
            device_id=settings.device_id,
            modo=settings.transporte,
            mqtt_host=settings.mqtt_host,
            mqtt_port=settings.mqtt_port,
            mqtt_user=settings.mqtt_user,
            mqtt_password=settings.mqtt_password,
            esp32_host=settings.esp32_host,
            on_telemetria=self._on_telemetria,
        )

        self.ultimo_analisis: ResultadoAnalisis | None = None
        self.ultima_decision: dict | None = None
        self.alertas: list[Alerta] = []
        #: En modo manual el bucle de vision sigue analizando y alertando,
        #: pero no envia consignas: manda el operador.
        self.control_automatico = True
        self.arrancado_en = datetime.now()

    # -- Callback del hilo MQTT (¡no es el bucle asincrono!) --------------
    def _on_telemetria(self, tel) -> None:
        # Se persiste aqui, en el hilo de paho, porque `Historico` es
        # thread-safe. La difusion al navegador la hace el bucle asincrono.
        try:
            self.historico.guardar_telemetria(tel)
        except Exception:  # noqa: BLE001
            log.exception("No se pudo guardar la telemetria")

    def registrar_alertas(self, alertas: list[Alerta]) -> None:
        for a in alertas:
            self.alertas.append(a)
            try:
                self.historico.guardar_alerta(a)
            except Exception:  # noqa: BLE001
                log.exception("No se pudo guardar la alerta")
        self.alertas = self.alertas[-100:]

    def estado_completo(self) -> dict:
        """Instantanea que consumen el WebSocket y `GET /api/estado`."""
        tel = self.transporte.ultima_telemetria
        return {
            "ts": datetime.now().isoformat(),
            "telemetria": tel.model_dump(mode="json") if tel else None,
            "analisis": self.ultimo_analisis.to_dict() if self.ultimo_analisis else None,
            "decision": self.ultima_decision,
            "agronomo": self.agronomo.estado(),
            "transporte": self.transporte.estado(),
            "camara": self.camara.estadisticas,
            "alertas": [a.to_dict() for a in self.alertas[-15:]],
            "control_automatico": self.control_automatico,
            "clientes_ws": self.ws.n_clientes,
            "uptime_s": int((datetime.now() - self.arrancado_en).total_seconds()),
        }


sistema: Sistema | None = None


# ===========================================================================
# Bucles de fondo
# ===========================================================================
async def bucle_vision() -> None:
    """
    Captura -> analiza -> decide -> ordena. El corazon del sistema.

    Cada etapa esta protegida: una camara caida no impide gobernar el clima,
    y un fallo de red no detiene el analisis.
    """
    assert sistema is not None
    log.info("Bucle de vision arrancado (cada %d s)", settings.periodo_vision_s)

    while True:
        try:
            # --- 1. Captura (bloqueante: va a un hilo aparte) ---
            try:
                frame = await asyncio.to_thread(sistema.camara.obtener_frame)
            except CapturaError as exc:
                log.warning("Sin frame en este ciclo: %s", exc)
                sistema.registrar_alertas([Alerta(
                    NivelAlerta.AVISO, "CAMARA_KO",
                    f"No se pudo capturar del smartphone: {exc}",
                )])
                await sistema.ws.difundir(sistema.estado_completo())
                await asyncio.sleep(settings.periodo_vision_s)
                continue

            # --- 2. ROI + analisis (CPU: tambien a un hilo) ---
            roi = CapturaCamara.recortar_roi(
                frame, settings.roi_x0, settings.roi_y0,
                settings.roi_x1, settings.roi_y1,
            )
            analisis = await asyncio.to_thread(sistema.analizador.analizar, roi)
            sistema.ultimo_analisis = analisis

            # --- 3. Decision agronomica y envio de consignas ---
            # Va ANTES de guardar imagenes a proposito: gobernar el clima es
            # critico y no puede depender de que se escriba un JPEG de
            # previsualizacion en el disco.
            telemetria = sistema.transporte.ultima_telemetria
            decision = sistema.agronomo.decidir(analisis, telemetria)
            sistema.ultima_decision = decision.to_dict()
            sistema.registrar_alertas(decision.alertas)

            # --- 4. Envio de consignas (solo en automatico) ---
            if sistema.control_automatico:
                ok = await asyncio.to_thread(
                    sistema.transporte.enviar_comando, decision.comando
                )
                if not ok:
                    sistema.registrar_alertas([Alerta(
                        NivelAlerta.CRITICO, "ENLACE_KO",
                        "No se pudo entregar el comando al ESP32. El nodo "
                        "pasara a contingencia si el silencio supera 5 min.",
                    )])
                elif decision.cambio_de_fase:
                    log.info("Nueva fase del cultivo: %s", decision.fase.value)

            # --- 5. Persistencia y frame anotado (mejor esfuerzo) ---
            # Aislado en su propio try: un disco lleno o un fallo de codec
            # degrada el dashboard, pero jamas detiene el control ambiental.
            try:
                anotado = await asyncio.to_thread(
                    sistema.analizador.anotar, roi, analisis
                )
                await asyncio.to_thread(CapturaCamara.guardar, frame, FRAME_CRUDO)
                await asyncio.to_thread(CapturaCamara.guardar, anotado, FRAME_ANOTADO)
                await asyncio.to_thread(
                    sistema.historico.guardar_analisis,
                    analisis, decision.fase.value, FRAME_ANOTADO.name,
                )
            except Exception:  # noqa: BLE001
                log.exception("No se pudo guardar el frame o el analisis "
                              "(el control ambiental sigue activo)")

            await sistema.ws.difundir(sistema.estado_completo())

        except asyncio.CancelledError:
            log.info("Bucle de vision detenido")
            raise
        except Exception:  # noqa: BLE001 - el bucle nunca debe morir
            log.exception("Error inesperado en el bucle de vision")

        await asyncio.sleep(settings.periodo_vision_s)


async def bucle_telemetria() -> None:
    """
    Refresca el dashboard y mantiene vivo el watchdog de enlace del ESP32.

    Va mas rapido que el bucle de vision porque la temperatura cambia en
    segundos y la germinacion en dias.
    """
    assert sistema is not None
    ultimo_latido = 0.0

    while True:
        try:
            await asyncio.to_thread(sistema.transporte.leer_telemetria)

            # Latido periodico: sin el, el firmware caeria en FAILSAFE aunque
            # el servidor este perfectamente vivo.
            ahora = asyncio.get_running_loop().time()
            if ahora - ultimo_latido >= settings.periodo_heartbeat_s:
                ultimo_latido = ahora
                if sistema.control_automatico:
                    await asyncio.to_thread(sistema.transporte.latido)

            await sistema.ws.difundir(sistema.estado_completo())

        except asyncio.CancelledError:
            raise
        except Exception:  # noqa: BLE001
            log.exception("Error en el bucle de telemetria")

        await asyncio.sleep(5)


async def bucle_mantenimiento() -> None:
    """Purga diaria del historico segun la politica de retencion."""
    assert sistema is not None
    while True:
        await asyncio.sleep(6 * 3600)
        try:
            await asyncio.to_thread(sistema.historico.purgar, settings.retencion_dias)
        except asyncio.CancelledError:
            raise
        except Exception:  # noqa: BLE001
            log.exception("Fallo la purga del historico")


# ===========================================================================
# Ciclo de vida de la aplicacion
# ===========================================================================
@asynccontextmanager
async def lifespan(app: FastAPI):
    global sistema
    log.info("Arrancando el servidor del germinador...")
    sistema = Sistema()

    tareas = [
        asyncio.create_task(bucle_vision(), name="vision"),
        asyncio.create_task(bucle_telemetria(), name="telemetria"),
        asyncio.create_task(bucle_mantenimiento(), name="mantenimiento"),
    ]
    log.info("Servidor listo en http://%s:%d", settings.host, settings.port)

    yield

    log.info("Cerrando el servidor...")
    for t in tareas:
        t.cancel()
    for t in tareas:
        with contextlib.suppress(asyncio.CancelledError):
            await t
    sistema.transporte.cerrar()
    sistema.historico.cerrar()


app = FastAPI(
    title="Germinador de Precision",
    description="Servidor central y motor de IA local para cultivo automatizado",
    version="1.0.0",
    lifespan=lifespan,
)

app.mount("/static", StaticFiles(directory=WEB_DIR / "static"), name="static")
templates = Jinja2Templates(directory=str(WEB_DIR / "templates"))


def _sistema() -> Sistema:
    """Devuelve el sistema o falla con 503 si aun no ha arrancado."""
    if sistema is None:
        raise HTTPException(503, "El sistema aun no ha terminado de arrancar")
    return sistema


# ===========================================================================
# Rutas
# ===========================================================================
@app.get("/", response_class=HTMLResponse)
async def dashboard(request: Request):
    """Sirve el dashboard."""
    # Firma moderna de Starlette (>=0.29): la peticion va primero.
    return templates.TemplateResponse(
        request, "index.html", {"device_id": settings.device_id}
    )


@app.get("/api/estado")
async def api_estado():
    """Instantanea completa del sistema."""
    return _sistema().estado_completo()


@app.get("/api/frame")
async def api_frame(anotado: bool = True):
    """Ultimo frame cenital, con o sin anotaciones."""
    ruta = FRAME_ANOTADO if anotado else FRAME_CRUDO
    if not ruta.exists():
        raise HTTPException(404, "Todavia no hay ninguna captura")
    # Sin cache: el navegador debe pedir el frame nuevo en cada refresco.
    return FileResponse(ruta, media_type="image/jpeg",
                        headers={"Cache-Control": "no-store"})


@app.post("/api/comando")
async def api_comando(comando: ComandoControl):
    """
    Control manual desde el dashboard.

    Enviar cualquier comando manual desactiva el automatico, para que el
    siguiente ciclo de vision no pise inmediatamente lo que pidio el operador.
    """
    s = _sistema()
    s.control_automatico = False
    ok = await asyncio.to_thread(s.transporte.enviar_comando, comando)
    if not ok:
        raise HTTPException(502, "No se pudo entregar el comando al ESP32")
    await asyncio.to_thread(s.historico.guardar_evento, "COMANDO_MANUAL",
                            comando.payload())
    await s.ws.difundir(s.estado_completo())
    return {"ok": True, "enviado": comando.payload(),
            "control_automatico": s.control_automatico}


@app.post("/api/modo-automatico")
async def api_modo_automatico(activar: bool = True):
    """Devuelve (o quita) el mando al controlador agronomico."""
    s = _sistema()
    s.control_automatico = activar
    await asyncio.to_thread(s.historico.guardar_evento, "MODO_CONTROL",
                            {"automatico": activar})
    await s.ws.difundir(s.estado_completo())
    return {"ok": True, "control_automatico": activar}


@app.post("/api/riego")
async def api_riego(ms: int = 3000):
    """Fuerza un pulso de riego. El firmware valida cuota, nivel e intervalo."""
    if not 100 <= ms <= 15000:
        raise HTTPException(400, "El pulso debe estar entre 100 y 15000 ms")
    s = _sistema()
    ok = await asyncio.to_thread(
        s.transporte.enviar_comando, ComandoControl(pulso_riego_ms=ms)
    )
    if not ok:
        raise HTTPException(502, "No se pudo entregar la orden de riego")
    await asyncio.to_thread(s.historico.guardar_evento, "RIEGO_MANUAL", {"ms": ms})
    return {"ok": True, "pulso_ms": ms}


@app.post("/api/analizar-ahora")
async def api_analizar_ahora():
    """Captura y analiza un frame bajo demanda, sin esperar al ciclo."""
    s = _sistema()
    try:
        frame = await asyncio.to_thread(s.camara.obtener_frame)
    except CapturaError as exc:
        raise HTTPException(502, str(exc)) from exc

    roi = CapturaCamara.recortar_roi(
        frame, settings.roi_x0, settings.roi_y0, settings.roi_x1, settings.roi_y1
    )
    analisis = await asyncio.to_thread(s.analizador.analizar, roi)
    anotado = await asyncio.to_thread(s.analizador.anotar, roi, analisis)
    await asyncio.to_thread(CapturaCamara.guardar, anotado, FRAME_ANOTADO)
    await asyncio.to_thread(CapturaCamara.guardar, frame, FRAME_CRUDO)
    s.ultimo_analisis = analisis
    await s.ws.difundir(s.estado_completo())
    return analisis.to_dict()


@app.get("/api/historico/telemetria")
async def api_historico_telemetria(horas: int = 24):
    """Serie temporal de las variables ambientales."""
    if not 1 <= horas <= 720:
        raise HTTPException(400, "El rango debe estar entre 1 y 720 horas")
    return await asyncio.to_thread(_sistema().historico.serie_telemetria, horas)


@app.get("/api/historico/crecimiento")
async def api_historico_crecimiento(horas: int = 168):
    """Curva de crecimiento: cobertura foliar frente al tiempo."""
    return await asyncio.to_thread(_sistema().historico.serie_analisis, horas)


@app.get("/api/alertas")
async def api_alertas(limite: int = 50):
    return await asyncio.to_thread(_sistema().historico.alertas_recientes, limite)


@app.post("/api/alertas/atender")
async def api_atender_alertas():
    s = _sistema()
    n = await asyncio.to_thread(s.historico.marcar_alertas_atendidas)
    s.alertas.clear()
    await s.ws.difundir(s.estado_completo())
    return {"ok": True, "atendidas": n}


@app.get("/api/salud")
async def api_salud():
    """Sonda de salud para monitorizacion externa."""
    s = _sistema()
    tel = s.transporte.ultima_telemetria
    return JSONResponse({
        "ok": True,
        "nodo_online": s.transporte.nodo_online,
        "camara_ok": s.camara.estadisticas["ultimo_error"] is None,
        "ultima_telemetria": tel.recibido_en.isoformat() if tel else None,
        "fase": s.agronomo.fase.value,
    })


@app.websocket("/ws")
async def websocket_endpoint(ws: WebSocket):
    """Empuja el estado al dashboard en tiempo real."""
    s = _sistema()
    await s.ws.conectar(ws)
    try:
        await ws.send_text(json.dumps(s.estado_completo(), default=str))
        while True:
            # El cliente solo manda pings; sirve para detectar la desconexion.
            await ws.receive_text()
    except WebSocketDisconnect:
        pass
    except Exception:  # noqa: BLE001
        log.debug("WebSocket cerrado con error", exc_info=True)
    finally:
        await s.ws.desconectar(ws)


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("app.main:app", host=settings.host, port=settings.port, reload=False)
