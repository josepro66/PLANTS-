"""
Configuracion central del servidor.

Todos los parametros se pueden sobrescribir por variables de entorno o por un
fichero `.env` situado en `server/`. Ver `.env.example`.
"""

from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

BASE_DIR = Path(__file__).resolve().parent
DATA_DIR = BASE_DIR.parent / "data"


class Settings(BaseSettings):
    """Parametros de ejecucion del servidor."""

    model_config = SettingsConfigDict(
        env_file=BASE_DIR.parent / ".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    # ---------------------------------------------------------------
    # Camara (smartphone corriendo IP Webcam / DroidCam)
    # ---------------------------------------------------------------
    camara_url: str = "http://192.168.1.50:8080/shot.jpg"
    camara_timeout_s: float = 8.0
    camara_usuario: str | None = None
    camara_password: str | None = None
    #: Periodo del ciclo de vision. La germinacion es lenta: mirar cada
    #: 60 s ya es generoso y ahorra bateria del telefono.
    periodo_vision_s: int = 60

    # ---------------------------------------------------------------
    # Region de interes (ROI) de la bandeja, en fraccion de la imagen
    # (x0, y0, x1, y1). Recortar fuera del sustrato evita que las hojas
    # de plantas vecinas o el suelo verde falseen el indice de cobertura.
    # ---------------------------------------------------------------
    roi_x0: float = 0.0
    roi_y0: float = 0.0
    roi_x1: float = 1.0
    roi_y1: float = 1.0

    # ---------------------------------------------------------------
    # Controlador ESP32-S3
    # ---------------------------------------------------------------
    esp32_host: str = "192.168.1.60"
    device_id: str = "germinador-01"
    #: "mqtt" (recomendado) o "http" (REST directo contra el ESP32).
    transporte: str = "mqtt"
    mqtt_host: str = "127.0.0.1"
    mqtt_port: int = 1883
    mqtt_user: str | None = None
    mqtt_password: str | None = None

    #: Cadencia del latido hacia el ESP32. DEBE ser bastante menor que el
    #: watchdog de enlace del firmware (5 min) o el nodo caera en FAILSAFE.
    periodo_heartbeat_s: int = 60

    # ---------------------------------------------------------------
    # Umbrales del pipeline de vision
    # ---------------------------------------------------------------
    #: % de cobertura verde a partir del cual se declara germinacion.
    umbral_germinacion_pct: float = 0.8
    #: Numero minimo de brotes distintos para confirmar la germinacion.
    min_brotes_germinacion: int = 3
    #: % de pixeles sospechosos de moho que dispara la alerta.
    umbral_moho_pct: float = 0.35
    #: Area minima (px) de un contorno para contarlo como brote.
    area_min_brote_px: int = 40
    #: Area minima (px) de una mancha para considerarla moho.
    area_min_moho_px: int = 60
    #: Confirmaciones consecutivas necesarias antes de actuar. Evita que un
    #: reflejo puntual o una sombra cambien la fase del cultivo.
    confirmaciones_necesarias: int = 3

    # ---------------------------------------------------------------
    # Consignas agronomicas por fase
    # ---------------------------------------------------------------
    temp_germinacion_c: float = 26.0
    temp_vegetativo_c: float = 24.0
    humedad_suelo_min_pct: float = 35.0
    humedad_suelo_objetivo_pct: float = 55.0
    pulso_riego_ms: int = 3000
    fotoperiodo_horas: int = 18
    hora_encendido_luz: int = 6  # Hora local de inicio del fotoperiodo

    # ---------------------------------------------------------------
    # Almacenamiento
    # ---------------------------------------------------------------
    db_path: Path = DATA_DIR / "cultivo.db"
    capturas_dir: Path = DATA_DIR / "capturas"
    #: Dias de historico de telemetria que se conservan.
    retencion_dias: int = 30

    # ---------------------------------------------------------------
    # Modelo de IA opcional
    # ---------------------------------------------------------------
    #: Ruta a un .pt de YOLOv8-nano entrenado para brotes/moho. Si esta
    #: vacia o ultralytics no esta instalado, se usa el detector clasico.
    yolo_model_path: str = ""
    yolo_conf: float = 0.35

    # ---------------------------------------------------------------
    # Servidor
    # ---------------------------------------------------------------
    host: str = "0.0.0.0"
    port: int = 8000


settings = Settings()

# Los directorios de datos se crean al importar: el resto del codigo puede
# asumir que existen.
settings.capturas_dir.mkdir(parents=True, exist_ok=True)
settings.db_path.parent.mkdir(parents=True, exist_ok=True)
