"""
Pruebas de la maquina de estados agronomica.

Se comprueban las tres propiedades que hacen seguro el sistema:
  1. Antirrebote: ningun evento de vision actua a la primera.
  2. Monotonia: el cultivo nunca retrocede de fase.
  3. Prioridad: la respuesta a patogeno pisa cualquier otra consigna.
"""

from __future__ import annotations

from datetime import datetime, timedelta

import pytest

from app.control.agronomo import ControladorAgronomico
from app.schemas import (
    EstadoActuadores,
    FaseCultivo,
    LecturasSensores,
    ResultadoAnalisis,
    Telemetria,
)


def analisis(verde=0.0, brotes=0, germinada=False, moho=0.0, focos=0, hongo=False):
    return ResultadoAnalisis(
        cobertura_verde_pct=verde,
        n_brotes=brotes,
        germinacion_detectada=germinada,
        cobertura_moho_pct=moho,
        n_focos_moho=focos,
        riesgo_hongo=hongo,
    )


def telemetria(**kwargs):
    defaults = dict(
        temp_aire_c=24.0, humedad_rel_pct=70.0, temp_sustrato_c=25.0,
        humedad_suelo_pct=60.0, deposito_ok=True, bme280_ok=True, ds18b20_ok=True,
    )
    defaults.update(kwargs)
    return Telemetria(
        modo="AUTO",
        sensores=LecturasSensores(**defaults),
        actuadores=EstadoActuadores(),
    )


@pytest.fixture
def agro() -> ControladorAgronomico:
    return ControladorAgronomico(confirmaciones=3)


# ---------------------------------------------------------------------------
# Antirrebote
# ---------------------------------------------------------------------------
def test_un_solo_frame_no_cambia_de_fase(agro):
    """Un frame con brote no debe encender una lampara de 110 V."""
    d = agro.decidir(analisis(verde=2.0, brotes=10, germinada=True), telemetria())
    assert d.fase == FaseCultivo.PREGERMINACION
    assert d.comando.estado_rele_luz is False


def test_tres_frames_consecutivos_confirman_la_germinacion(agro):
    a = analisis(verde=2.0, brotes=10, germinada=True)
    for _ in range(2):
        agro.decidir(a, telemetria())
    d = agro.decidir(a, telemetria())
    assert d.fase == FaseCultivo.GERMINACION
    assert d.cambio_de_fase
    assert agro.fecha_germinacion is not None
    assert any(al.codigo == "GERMINACION" for al in d.alertas)


def test_la_germinacion_enciende_la_lampara(agro):
    a = analisis(verde=2.0, brotes=10, germinada=True)
    momento_diurno = datetime(2026, 6, 1, 12, 0)  # Dentro del fotoperiodo
    for _ in range(3):
        d = agro.decidir(a, telemetria(), ahora=momento_diurno)
    assert d.comando.estado_rele_luz is True
    assert d.comando.pwm_ventilador > 0


def test_un_frame_de_moho_no_dispara_la_alerta(agro):
    d = agro.decidir(analisis(moho=1.0, focos=2, hongo=True), telemetria())
    assert not agro.alerta_hongo_activa
    assert d.comando.pwm_ventilador != 100


def test_tres_frames_de_moho_disparan_la_ventilacion_total(agro):
    a = analisis(moho=1.0, focos=2, hongo=True)
    for _ in range(3):
        d = agro.decidir(a, telemetria())
    assert agro.alerta_hongo_activa
    assert d.comando.pwm_ventilador == 100
    assert any(al.codigo == "HONGO" for al in d.alertas)


def test_la_alerta_de_hongo_cuesta_mas_de_apagar_que_de_encender(agro):
    """Histeresis asimetrica: un falso negativo es mas caro que un falso positivo."""
    for _ in range(3):
        agro.decidir(analisis(moho=1.0, focos=2, hongo=True), telemetria())
    assert agro.alerta_hongo_activa

    limpio = analisis(verde=0.1)
    for _ in range(3):
        agro.decidir(limpio, telemetria())
    assert agro.alerta_hongo_activa, "Aun no debe bajar la guardia"

    for _ in range(3):
        agro.decidir(limpio, telemetria())
    assert not agro.alerta_hongo_activa


# ---------------------------------------------------------------------------
# Monotonia de la fase
# ---------------------------------------------------------------------------
def test_la_fase_nunca_retrocede(agro):
    a = analisis(verde=5.0, brotes=20, germinada=True)
    for _ in range(3):
        agro.decidir(a, telemetria())
    assert agro.fase.orden >= FaseCultivo.GERMINACION.orden

    # Un frame en negro (se apago la luz, alguien tapo la camara).
    for _ in range(5):
        agro.decidir(analisis(verde=0.0), telemetria())
    assert agro.fase.orden >= FaseCultivo.GERMINACION.orden


def test_progresion_por_cobertura_foliar(agro):
    for _ in range(3):
        agro.decidir(analisis(verde=2.0, brotes=10, germinada=True), telemetria())
    assert agro.fase == FaseCultivo.GERMINACION

    agro.decidir(analisis(verde=5.0, brotes=30, germinada=True), telemetria())
    assert agro.fase == FaseCultivo.PLANTULA

    agro.decidir(analisis(verde=20.0, brotes=50, germinada=True), telemetria())
    assert agro.fase == FaseCultivo.VEGETATIVO


# ---------------------------------------------------------------------------
# Riego
# ---------------------------------------------------------------------------
def test_riega_con_sustrato_seco(agro):
    d = agro.decidir(analisis(), telemetria(humedad_suelo_pct=20.0))
    assert d.comando.pulso_riego_ms is not None
    assert d.comando.pulso_riego_ms > 0


def test_no_riega_con_sustrato_humedo(agro):
    d = agro.decidir(analisis(), telemetria(humedad_suelo_pct=60.0))
    assert d.comando.pulso_riego_ms is None


def test_respeta_el_intervalo_minimo_entre_riegos(agro):
    seco = telemetria(humedad_suelo_pct=20.0)
    d1 = agro.decidir(analisis(), seco)
    assert d1.comando.pulso_riego_ms is not None

    d2 = agro.decidir(analisis(), seco)
    assert d2.comando.pulso_riego_ms is None, "Antiinundacion"

    # Pasado el intervalo, vuelve a regar.
    futuro = datetime.now() + timedelta(minutes=31)
    d3 = agro.decidir(analisis(), seco, ahora=futuro)
    assert d3.comando.pulso_riego_ms is not None


def test_la_dosis_crece_con_el_deficit(agro):
    d_leve = agro.decidir(analisis(), telemetria(humedad_suelo_pct=34.0))
    agro2 = ControladorAgronomico(confirmaciones=3)
    d_grave = agro2.decidir(analisis(), telemetria(humedad_suelo_pct=5.0))
    assert d_grave.comando.pulso_riego_ms > d_leve.comando.pulso_riego_ms


def test_no_riega_con_el_deposito_vacio(agro):
    d = agro.decidir(analisis(), telemetria(humedad_suelo_pct=10.0, deposito_ok=False))
    assert d.comando.pulso_riego_ms is None
    assert any(al.codigo == "DEPOSITO_VACIO" for al in d.alertas)


def test_el_hongo_inhibe_el_riego(agro):
    """Anadir agua con micelio presente empeora el foco: prioridad al hongo."""
    for _ in range(3):
        agro.decidir(analisis(moho=1.0, focos=2, hongo=True),
                     telemetria(humedad_suelo_pct=60.0))
    d = agro.decidir(analisis(moho=1.0, focos=2, hongo=True),
                     telemetria(humedad_suelo_pct=10.0))
    assert d.comando.pulso_riego_ms is None
    assert d.comando.pwm_ventilador == 100


# ---------------------------------------------------------------------------
# Clima
# ---------------------------------------------------------------------------
def test_humedad_alta_fuerza_ventilacion(agro):
    d = agro.decidir(analisis(), telemetria(humedad_rel_pct=95.0))
    assert d.comando.pwm_ventilador >= 80
    assert any(al.codigo == "HR_ALTA" for al in d.alertas)


def test_aire_seco_reduce_la_ventilacion_en_germinacion(agro):
    d = agro.decidir(analisis(), telemetria(humedad_rel_pct=30.0))
    assert d.comando.pwm_ventilador <= 25


def test_setpoint_mas_alto_antes_de_germinar(agro):
    d_pre = agro.decidir(analisis(), telemetria())
    for _ in range(3):
        agro.decidir(analisis(verde=15.0, brotes=30, germinada=True), telemetria())
    d_veg = agro.decidir(analisis(verde=15.0, brotes=30, germinada=True), telemetria())
    assert d_pre.comando.setpoint_temp > d_veg.comando.setpoint_temp


def test_avisa_de_sensores_caidos(agro):
    d = agro.decidir(analisis(), telemetria(bme280_ok=False, ds18b20_ok=False))
    codigos = {al.codigo for al in d.alertas}
    assert {"BME280_KO", "DS18B20_KO"} <= codigos


def test_avisa_si_el_nodo_esta_en_contingencia(agro):
    tel = telemetria()
    tel.modo = "FAILSAFE"
    d = agro.decidir(analisis(), tel)
    assert any(al.codigo == "NODO_FAILSAFE" for al in d.alertas)


# ---------------------------------------------------------------------------
# Fotoperiodo
# ---------------------------------------------------------------------------
def test_fotoperiodo_ventana_normal():
    a = ControladorAgronomico(hora_encendido_luz=6, fotoperiodo_horas=12)
    assert a.luz_encendida_ahora(datetime(2026, 6, 1, 10, 0))
    assert not a.luz_encendida_ahora(datetime(2026, 6, 1, 20, 0))
    assert not a.luz_encendida_ahora(datetime(2026, 6, 1, 3, 0))


def test_fotoperiodo_cruzando_medianoche():
    """Con 20 h desde las 6:00, la luz sigue encendida a las 01:00."""
    a = ControladorAgronomico(hora_encendido_luz=6, fotoperiodo_horas=20)
    assert a.luz_encendida_ahora(datetime(2026, 6, 1, 23, 0))
    assert a.luz_encendida_ahora(datetime(2026, 6, 2, 1, 0))
    assert not a.luz_encendida_ahora(datetime(2026, 6, 2, 4, 0))


# ---------------------------------------------------------------------------
# Robustez
# ---------------------------------------------------------------------------
def test_funciona_sin_camara(agro):
    """Sin vision, el clima se sigue gobernando."""
    d = agro.decidir(None, telemetria(humedad_rel_pct=95.0))
    assert d.comando.pwm_ventilador >= 80


def test_funciona_sin_telemetria(agro):
    """Sin sensores, la vision sigue avanzando la fase del cultivo."""
    a = analisis(verde=2.0, brotes=10, germinada=True)
    for _ in range(3):
        d = agro.decidir(a, None)
    assert d.fase == FaseCultivo.GERMINACION


def test_un_analisis_con_error_no_cambia_nada(agro):
    malo = analisis(verde=50.0, brotes=99, germinada=True)
    malo.error = "JPEG corrupto"
    for _ in range(5):
        d = agro.decidir(malo, telemetria())
    assert agro.fase == FaseCultivo.PREGERMINACION
    assert any(al.codigo == "VISION_ERROR" for al in d.alertas)
