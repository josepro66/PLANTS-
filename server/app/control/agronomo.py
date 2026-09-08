"""
Controlador agronomico: convierte "lo que ve la camara y miden los sensores"
en "que debe hacer el hardware".

Es la unica pieza que decide. El pipeline de vision solo describe la imagen y
el transporte solo mueve bytes; toda la politica del cultivo vive aqui, de
forma que se puede razonar sobre ella y probarla sin camara ni hardware.

MAQUINA DE ESTADOS
------------------
    PREGERMINACION --(brote verde confirmado)--> GERMINACION
        oscuridad, 26 C, alta humedad,           lampara ON, ventilacion
        ventilacion minima                       ciclica, 26 C
                                                       |
                                                (cobertura > 3%)
                                                       v
                                                   PLANTULA
                                              fotoperiodo completo, 24 C
                                                       |
                                              (cobertura > 12%)
                                                       v
                                                  VEGETATIVO

La progresion es MONOTONA: nunca se retrocede de fase. Una hoja tapada por
una sombra o un frame borroso no debe devolver el cultivo a oscuridad.

ANTIRREBOTE
-----------
Ningun evento de vision actua a la primera. Se exige `confirmaciones` frames
consecutivos coherentes antes de cambiar de fase o de disparar la alerta de
hongo. Un reflejo del riego o una mano en el encuadre no deben encender una
lampara de 110 V ni poner el ventilador al 100%.
"""

from __future__ import annotations

import logging
from dataclasses import dataclass, field
from datetime import datetime, timedelta

from ..schemas import (
    Alerta,
    ComandoControl,
    FaseCultivo,
    NivelAlerta,
    ResultadoAnalisis,
    Telemetria,
)

log = logging.getLogger(__name__)

#: Cobertura verde (% del ROI) que marca el paso de una fase a la siguiente.
COBERTURA_PLANTULA_PCT = 3.0
COBERTURA_VEGETATIVO_PCT = 12.0


@dataclass
class DecisionAgronomica:
    """Resultado de un ciclo de decision."""

    comando: ComandoControl
    fase: FaseCultivo
    alertas: list[Alerta] = field(default_factory=list)
    motivos: list[str] = field(default_factory=list)
    cambio_de_fase: bool = False

    def to_dict(self) -> dict:
        return {
            "comando": self.comando.payload(),
            "fase": self.fase.value,
            "alertas": [a.to_dict() for a in self.alertas],
            "motivos": self.motivos,
            "cambio_de_fase": self.cambio_de_fase,
        }


class ControladorAgronomico:
    """Maquina de estados del cultivo con antirrebote e historico de eventos."""

    def __init__(
        self,
        temp_germinacion_c: float = 26.0,
        temp_vegetativo_c: float = 24.0,
        humedad_suelo_min_pct: float = 35.0,
        humedad_suelo_objetivo_pct: float = 55.0,
        pulso_riego_ms: int = 3000,
        fotoperiodo_horas: int = 18,
        hora_encendido_luz: int = 6,
        confirmaciones: int = 3,
        intervalo_riego_min: int = 30,
    ) -> None:
        self.temp_germinacion_c = temp_germinacion_c
        self.temp_vegetativo_c = temp_vegetativo_c
        self.humedad_suelo_min_pct = humedad_suelo_min_pct
        self.humedad_suelo_objetivo_pct = humedad_suelo_objetivo_pct
        self.pulso_riego_ms = pulso_riego_ms
        self.fotoperiodo_horas = fotoperiodo_horas
        self.hora_encendido_luz = hora_encendido_luz
        self.confirmaciones = max(1, confirmaciones)
        self.intervalo_riego = timedelta(minutes=intervalo_riego_min)

        # --- Estado persistente entre ciclos ---
        self.fase = FaseCultivo.PREGERMINACION
        self.fecha_germinacion: datetime | None = None
        self.ultimo_riego: datetime | None = None
        self.alerta_hongo_activa = False

        # Contadores de antirrebote.
        self._votos_germinacion = 0
        self._votos_hongo = 0
        self._votos_sin_hongo = 0

        self.historial_eventos: list[dict] = []

    # ------------------------------------------------------------------
    # Utilidades
    # ------------------------------------------------------------------
    def _registrar(self, codigo: str, mensaje: str) -> None:
        evento = {
            "codigo": codigo,
            "mensaje": mensaje,
            "timestamp": datetime.now().isoformat(),
            "fase": self.fase.value,
        }
        self.historial_eventos.append(evento)
        # El historial vive en memoria: se acota para no crecer sin limite.
        if len(self.historial_eventos) > 500:
            self.historial_eventos = self.historial_eventos[-500:]
        log.info("[AGRO] %s: %s", codigo, mensaje)

    def _avanzar_fase(self, nueva: FaseCultivo, motivo: str) -> bool:
        """Avanza de fase si la nueva es posterior. Nunca retrocede."""
        if nueva.orden <= self.fase.orden:
            return False
        anterior = self.fase
        self.fase = nueva
        self._registrar(
            "CAMBIO_FASE", f"{anterior.value} -> {nueva.value} ({motivo})"
        )
        return True

    def luz_encendida_ahora(self, ahora: datetime | None = None) -> bool:
        """
        ¿Toca luz segun el fotoperiodo? Ventana que puede cruzar medianoche.

        Ejemplo: encendido a las 6 h con 18 h de fotoperiodo -> luz de 06:00
        a 24:00. Con 20 h -> de 06:00 a 02:00 del dia siguiente.
        """
        ahora = ahora or datetime.now()
        inicio = self.hora_encendido_luz
        fin = (inicio + self.fotoperiodo_horas) % 24
        h = ahora.hour
        if self.fotoperiodo_horas >= 24:
            return True
        if inicio < fin:
            return inicio <= h < fin
        return h >= inicio or h < fin   # La ventana cruza medianoche

    # ------------------------------------------------------------------
    # Evaluacion de la vision (antirrebote)
    # ------------------------------------------------------------------
    def _evaluar_vision(self, analisis: ResultadoAnalisis) -> tuple[bool, bool]:
        """
        Aplica el antirrebote a los dos veredictos de la vision.

        :return: (germinacion_confirmada, hongo_confirmado)
        """
        # --- Germinacion: solo suma votos, nunca los pierde por un mal frame,
        # porque una plantula no "desgermina"; un frame malo es ruido.
        if analisis.germinacion_detectada:
            self._votos_germinacion += 1
        germinacion = self._votos_germinacion >= self.confirmaciones

        # --- Hongo: histeresis en ambos sentidos. Cuesta 3 frames encender la
        # alerta y el doble apagarla, porque un falso negativo (dejar de
        # ventilar con moho presente) es mucho mas caro que un falso positivo.
        if analisis.riesgo_hongo:
            self._votos_hongo += 1
            self._votos_sin_hongo = 0
        else:
            self._votos_sin_hongo += 1
            if self._votos_sin_hongo >= self.confirmaciones * 2:
                self._votos_hongo = 0

        hongo = self._votos_hongo >= self.confirmaciones
        return germinacion, hongo

    # ------------------------------------------------------------------
    # Ciclo de decision
    # ------------------------------------------------------------------
    def decidir(
        self,
        analisis: ResultadoAnalisis | None,
        telemetria: Telemetria | None,
        ahora: datetime | None = None,
    ) -> DecisionAgronomica:
        """
        Calcula el comando a enviar al ESP32 a partir de vision y telemetria.

        Ambas entradas son opcionales: el sistema debe seguir gobernando el
        clima aunque la camara este caida (y viceversa).
        """
        ahora = ahora or datetime.now()
        alertas: list[Alerta] = []
        motivos: list[str] = []
        cambio = False

        cmd = ComandoControl(modo="AUTO")

        # ==============================================================
        # 1. VISION -> fase del cultivo
        # ==============================================================
        germinacion = hongo = False
        if analisis is not None and analisis.error is None:
            germinacion, hongo = self._evaluar_vision(analisis)

            # --- Primer brote: se conmuta a fase luminica ---
            if germinacion and self.fase == FaseCultivo.PREGERMINACION:
                cambio = self._avanzar_fase(
                    FaseCultivo.GERMINACION,
                    f"brote verde confirmado en {self.confirmaciones} frames "
                    f"({analisis.cobertura_verde_pct:.2f}% de cobertura, "
                    f"{analisis.n_brotes} brotes)",
                )
                if cambio:
                    self.fecha_germinacion = ahora
                    alertas.append(Alerta(
                        NivelAlerta.INFO, "GERMINACION",
                        "Germinacion detectada: se activa la lampara principal "
                        "y la ventilacion ciclica.",
                    ))

            # --- Progresion por cobertura foliar ---
            if self.fase == FaseCultivo.GERMINACION and \
                    analisis.cobertura_verde_pct >= COBERTURA_PLANTULA_PCT:
                cambio |= self._avanzar_fase(
                    FaseCultivo.PLANTULA,
                    f"cobertura {analisis.cobertura_verde_pct:.1f}% "
                    f">= {COBERTURA_PLANTULA_PCT}%",
                )
            elif self.fase == FaseCultivo.PLANTULA and \
                    analisis.cobertura_verde_pct >= COBERTURA_VEGETATIVO_PCT:
                cambio |= self._avanzar_fase(
                    FaseCultivo.VEGETATIVO,
                    f"cobertura {analisis.cobertura_verde_pct:.1f}% "
                    f">= {COBERTURA_VEGETATIVO_PCT}%",
                )

            # --- Alerta de patogeno ---
            if hongo and not self.alerta_hongo_activa:
                self.alerta_hongo_activa = True
                self._registrar(
                    "HONGO",
                    f"Posible moho: {analisis.cobertura_moho_pct:.2f}% del ROI "
                    f"en {analisis.n_focos_moho} focos",
                )
                alertas.append(Alerta(
                    NivelAlerta.CRITICO, "HONGO",
                    f"Posible contaminacion fungica ({analisis.cobertura_moho_pct:.2f}% "
                    f"del area, {analisis.n_focos_moho} focos). Ventilacion al 100% "
                    "para bajar la humedad relativa. Revisa la bandeja.",
                ))
            elif not hongo and self.alerta_hongo_activa:
                self.alerta_hongo_activa = False
                self._registrar("HONGO_RESUELTO", "Sin signos de moho en los "
                                                  "ultimos frames")
        elif analisis is not None and analisis.error:
            alertas.append(Alerta(
                NivelAlerta.AVISO, "VISION_ERROR",
                f"Analisis de imagen fallido: {analisis.error}",
            ))

        # ==============================================================
        # 2. FASE -> consignas base de clima e iluminacion
        # ==============================================================
        if self.fase == FaseCultivo.PREGERMINACION:
            # La mayoria de las semillas germinan mejor en oscuridad, con
            # sustrato calido y humedad alta. Ventilacion al minimo para no
            # secar la superficie donde esta la radicula.
            cmd.setpoint_temp = self.temp_germinacion_c
            cmd.estado_rele_luz = False
            cmd.pwm_led = 0
            cmd.pwm_ventilador = 20
            motivos.append("Pregerminacion: oscuridad, sustrato calido, "
                           "ventilacion minima")
        elif self.fase == FaseCultivo.GERMINACION:
            cmd.setpoint_temp = self.temp_germinacion_c
            cmd.estado_rele_luz = self.luz_encendida_ahora(ahora)
            cmd.pwm_led = 40 if cmd.estado_rele_luz else 0
            # Ventilacion ciclica: alterna cada 15 min entre 30% y 60% para
            # endurecer el tallo sin desecar los cotiledones.
            cmd.pwm_ventilador = 60 if (ahora.minute // 15) % 2 == 0 else 30
            motivos.append("Germinacion: lampara segun fotoperiodo y "
                           "ventilacion ciclica")
        else:  # PLANTULA / VEGETATIVO
            cmd.setpoint_temp = self.temp_vegetativo_c
            cmd.estado_rele_luz = self.luz_encendida_ahora(ahora)
            cmd.pwm_led = 60 if cmd.estado_rele_luz else 0
            cmd.pwm_ventilador = 50 if cmd.estado_rele_luz else 30
            motivos.append(f"{self.fase.value}: fotoperiodo completo "
                           f"y ventilacion de intercambio")

        # ==============================================================
        # 3. TELEMETRIA -> correcciones sobre las consignas base
        # ==============================================================
        if telemetria is not None:
            s = telemetria.sensores

            # --- Exceso de humedad relativa: precursor del damping-off ---
            if s.humedad_rel_pct is not None:
                if s.humedad_rel_pct > 90.0:
                    cmd.pwm_ventilador = max(cmd.pwm_ventilador or 0, 80)
                    motivos.append(f"HR {s.humedad_rel_pct:.0f}% > 90%: "
                                   "ventilacion forzada")
                    alertas.append(Alerta(
                        NivelAlerta.AVISO, "HR_ALTA",
                        f"Humedad relativa {s.humedad_rel_pct:.0f}%: riesgo de "
                        "damping-off. Ventilacion aumentada.",
                    ))
                elif s.humedad_rel_pct < 40.0 and self.fase in (
                    FaseCultivo.PREGERMINACION, FaseCultivo.GERMINACION
                ):
                    # Aire demasiado seco en fase critica: se reduce la
                    # extraccion para conservar la humedad del semillero.
                    cmd.pwm_ventilador = min(cmd.pwm_ventilador or 0, 25)
                    motivos.append(f"HR {s.humedad_rel_pct:.0f}% < 40%: "
                                   "ventilacion reducida")

            # --- Riego por deficit de humedad de sustrato ---
            humedad = s.humedad_suelo_pct
            if humedad is not None and humedad < self.humedad_suelo_min_pct:
                if not s.deposito_ok:
                    alertas.append(Alerta(
                        NivelAlerta.CRITICO, "DEPOSITO_VACIO",
                        "Sustrato seco pero el deposito esta vacio. "
                        "Rellena el tanque de agua.",
                    ))
                elif self.ultimo_riego is None or \
                        (ahora - self.ultimo_riego) >= self.intervalo_riego:
                    # Dosis proporcional al deficit: cuanto mas seco, mas
                    # largo el pulso, con un tope de 2 pulsos base.
                    deficit = self.humedad_suelo_objetivo_pct - humedad
                    factor = min(2.0, max(0.5, deficit / 20.0))
                    cmd.pulso_riego_ms = int(self.pulso_riego_ms * factor)
                    self.ultimo_riego = ahora
                    self._registrar(
                        "RIEGO",
                        f"Pulso de {cmd.pulso_riego_ms} ms "
                        f"(humedad {humedad:.0f}% < {self.humedad_suelo_min_pct:.0f}%)",
                    )
                    motivos.append(f"Riego: {cmd.pulso_riego_ms} ms por deficit "
                                   f"de humedad ({humedad:.0f}%)")
                else:
                    restante = self.intervalo_riego - (ahora - self.ultimo_riego)
                    motivos.append(
                        f"Riego pendiente: faltan {int(restante.total_seconds()//60)} "
                        "min del intervalo minimo"
                    )
            elif humedad is not None and humedad > 85.0:
                alertas.append(Alerta(
                    NivelAlerta.AVISO, "ENCHARCAMIENTO",
                    f"Humedad de sustrato {humedad:.0f}%: riesgo de asfixia "
                    "radicular. Riego suspendido.",
                ))

            # --- Sensores caidos ---
            if not s.bme280_ok:
                alertas.append(Alerta(NivelAlerta.AVISO, "BME280_KO",
                                      "BME280 sin respuesta: sin lectura de "
                                      "temperatura ni humedad ambiente."))
            if not s.ds18b20_ok:
                alertas.append(Alerta(NivelAlerta.AVISO, "DS18B20_KO",
                                      "DS18B20 sin respuesta: el lazo termico "
                                      "usara la temperatura de aire."))

            # --- El nodo se ha ido a contingencia ---
            if telemetria.modo == "FAILSAFE":
                alertas.append(Alerta(
                    NivelAlerta.AVISO, "NODO_FAILSAFE",
                    "El ESP32 esta en contingencia: no recibio comandos "
                    "durante mas de 5 minutos.",
                ))

        # ==============================================================
        # 4. RESPUESTA A PATOGENO (maxima prioridad: pisa lo anterior)
        # ==============================================================
        if self.alerta_hongo_activa:
            # Bajar la humedad es la medida no quimica mas eficaz frente al
            # moho, y ademas es reversible y no danina para las plantulas.
            cmd.pwm_ventilador = 100
            # Se corta el riego programado en el mismo ciclo: anadir agua con
            # micelio presente empeora el foco.
            cmd.pulso_riego_ms = None
            motivos.append("ALERTA HONGO: ventilacion al 100% y riego inhibido")

        return DecisionAgronomica(
            comando=cmd,
            fase=self.fase,
            alertas=alertas,
            motivos=motivos,
            cambio_de_fase=cambio,
        )

    # ------------------------------------------------------------------
    def estado(self) -> dict:
        """Resumen del estado del controlador para la API y el dashboard."""
        return {
            "fase": self.fase.value,
            "fecha_germinacion": (
                self.fecha_germinacion.isoformat() if self.fecha_germinacion else None
            ),
            "dias_desde_germinacion": (
                (datetime.now() - self.fecha_germinacion).days
                if self.fecha_germinacion else None
            ),
            "alerta_hongo_activa": self.alerta_hongo_activa,
            "ultimo_riego": (
                self.ultimo_riego.isoformat() if self.ultimo_riego else None
            ),
            "votos_germinacion": self._votos_germinacion,
            "votos_hongo": self._votos_hongo,
            "confirmaciones_necesarias": self.confirmaciones,
            "eventos": self.historial_eventos[-20:],
        }
