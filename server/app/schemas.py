"""
Modelos de datos compartidos entre el pipeline de vision, el controlador
agronomico, el transporte y la API web.

Se usan dataclasses/pydantic en lugar de diccionarios sueltos para que el
contrato entre capas sea explicito y verificable.
"""

from __future__ import annotations

from dataclasses import dataclass, field, asdict
from datetime import datetime
from enum import Enum
from typing import Any

from pydantic import BaseModel, Field


# ---------------------------------------------------------------------------
# Fases del cultivo
# ---------------------------------------------------------------------------
class FaseCultivo(str, Enum):
    """Fase fenologica detectada. El orden es monotono: no se retrocede."""

    PREGERMINACION = "PREGERMINACION"  # Semilla sembrada, sin brote visible
    GERMINACION = "GERMINACION"        # Radicula / cotiledones emergiendo
    PLANTULA = "PLANTULA"              # Cotiledones abiertos, empieza la luz
    VEGETATIVO = "VEGETATIVO"          # Hoja verdadera, cobertura creciente

    @property
    def orden(self) -> int:
        return list(FaseCultivo).index(self)


class NivelAlerta(str, Enum):
    INFO = "INFO"
    AVISO = "AVISO"
    CRITICO = "CRITICO"


# ---------------------------------------------------------------------------
# Resultado del analisis de imagen
# ---------------------------------------------------------------------------
@dataclass
class Deteccion:
    """Una region detectada en la imagen (brote o mancha sospechosa)."""

    clase: str                 # "brote" | "moho"
    x: int
    y: int
    w: int
    h: int
    area_px: int
    confianza: float
    origen: str = "cv"         # "cv" (clasico) | "yolo" (red neuronal)

    def to_dict(self) -> dict[str, Any]:
        return asdict(self)


@dataclass
class ResultadoAnalisis:
    """Salida completa de `analizar_cultivo()`."""

    # --- Vegetacion ---
    cobertura_verde_pct: float = 0.0    # % del ROI cubierto por verde
    indice_exg_medio: float = 0.0       # Excess Green medio del ROI
    n_brotes: int = 0
    germinacion_detectada: bool = False

    # --- Patologia ---
    cobertura_moho_pct: float = 0.0
    n_focos_moho: int = 0
    riesgo_hongo: bool = False

    # --- Metadatos ---
    detecciones: list[Deteccion] = field(default_factory=list)
    ancho: int = 0
    alto: int = 0
    ms_proceso: float = 0.0
    motor: str = "cv"
    timestamp: datetime = field(default_factory=datetime.now)
    error: str | None = None

    def to_dict(self) -> dict[str, Any]:
        d = asdict(self)
        d["timestamp"] = self.timestamp.isoformat()
        d["detecciones"] = [x.to_dict() for x in self.detecciones]
        return d


# ---------------------------------------------------------------------------
# Telemetria recibida del ESP32
# ---------------------------------------------------------------------------
class LecturasSensores(BaseModel):
    temp_aire_c: float | None = None
    humedad_rel_pct: float | None = None
    presion_hpa: float | None = None
    temp_sustrato_c: float | None = None
    vpd_kpa: float | None = None
    humedad_suelo_pct: float | None = None
    humedad_suelo_zonas: list[float | None] = Field(default_factory=list)
    deposito_ok: bool = True
    bme280_ok: bool = False
    ds18b20_ok: bool = False


class EstadoActuadores(BaseModel):
    pwm_calefactor: int = 0
    pwm_ventilador: int = 0
    pwm_led: int = 0
    rele_luz: bool = False
    bomba_activa: bool = False


class Telemetria(BaseModel):
    """Frame JSON tal y como lo publica el firmware."""

    device_id: str = "desconocido"
    fw: str = ""
    modo: str = "DESCONOCIDO"
    uptime_s: int = 0
    sensores: LecturasSensores = Field(default_factory=LecturasSensores)
    actuadores: EstadoActuadores = Field(default_factory=EstadoActuadores)
    consignas: dict[str, Any] = Field(default_factory=dict)
    diag: dict[str, Any] = Field(default_factory=dict)
    recibido_en: datetime = Field(default_factory=datetime.now)


# ---------------------------------------------------------------------------
# Comandos hacia el ESP32
# ---------------------------------------------------------------------------
class ComandoControl(BaseModel):
    """
    Comando de control ambiental. Todos los campos son opcionales: solo se
    envian las claves presentes, de forma que un slider del dashboard no pisa
    las demas consignas.
    """

    modo: str | None = Field(default=None, pattern="^(AUTO|MANUAL|FAILSAFE|PARO)$")
    pwm_ventilador: int | None = Field(default=None, ge=0, le=100)
    pwm_calefactor: int | None = Field(default=None, ge=0, le=100)
    pwm_led: int | None = Field(default=None, ge=0, le=100)
    estado_rele_luz: bool | None = None
    setpoint_temp: float | None = Field(default=None, ge=15.0, le=30.0)
    histeresis: float | None = Field(default=None, ge=0.1, le=5.0)
    pulso_riego_ms: int | None = Field(default=None, ge=0, le=15000)

    def payload(self) -> dict[str, Any]:
        """Diccionario listo para serializar, sin las claves no fijadas."""
        return self.model_dump(exclude_none=True)


# ---------------------------------------------------------------------------
# Alertas
# ---------------------------------------------------------------------------
@dataclass
class Alerta:
    nivel: NivelAlerta
    codigo: str
    mensaje: str
    timestamp: datetime = field(default_factory=datetime.now)

    def to_dict(self) -> dict[str, Any]:
        return {
            "nivel": self.nivel.value,
            "codigo": self.codigo,
            "mensaje": self.mensaje,
            "timestamp": self.timestamp.isoformat(),
        }
