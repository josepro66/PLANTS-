"""
Pruebas del pipeline de vision sobre imagenes sinteticas.

No se usan fotos reales a proposito: las imagenes generadas dejan claro que
propiedad concreta esta comprobando cada test (color, textura o forma), y las
pruebas siguen funcionando en un CI sin dataset.
"""

from __future__ import annotations

import cv2
import numpy as np
import pytest

from app.vision.analyzer import (
    AnalizadorCultivo,
    indice_exceso_verde,
    mascara_vegetacion,
)

ALTO, ANCHO = 480, 640


def sustrato(semilla: int = 0) -> np.ndarray:
    """Turba oscura con grano: el fondo tipico de una bandeja de germinacion."""
    rng = np.random.default_rng(semilla)
    base = np.full((ALTO, ANCHO, 3), (45, 55, 65), dtype=int)
    ruido = rng.integers(-15, 15, (ALTO, ANCHO, 3))
    return np.clip(base + ruido, 0, 255).astype(np.uint8)


def con_cotiledones(img: np.ndarray, n: int = 25, r: int = 8) -> np.ndarray:
    """Anade n discos verdes que imitan cotiledones emergentes."""
    rng = np.random.default_rng(1)
    out = img.copy()
    for _ in range(n):
        cx = int(rng.integers(r * 2, ANCHO - r * 2))
        cy = int(rng.integers(r * 2, ALTO - r * 2))
        cv2.circle(out, (cx, cy), r, (60, 180, 70), -1)
    return out


def con_moho(img: np.ndarray, cx: int = 330, cy: int = 230, r: int = 28) -> np.ndarray:
    """Mancha clara, poco saturada y de textura rugosa: micelio."""
    rng = np.random.default_rng(2)
    out = img.copy()
    lado = 2 * r + 4
    patch = np.clip(
        np.full((lado, lado, 3), 215, dtype=int) + rng.integers(-40, 40, (lado, lado, 3)),
        0, 255,
    ).astype(np.uint8)
    mascara = np.zeros((lado, lado), np.uint8)
    cv2.circle(mascara, (r + 2, r + 2), r, 255, -1)
    region = out[cy - r - 2:cy + r + 2, cx - r - 2:cx + r + 2]
    out[cy - r - 2:cy + r + 2, cx - r - 2:cx + r + 2] = np.where(
        mascara[..., None] > 0, patch, region
    )
    return out


@pytest.fixture
def analizador() -> AnalizadorCultivo:
    return AnalizadorCultivo()


# ---------------------------------------------------------------------------
# Indices y mascaras
# ---------------------------------------------------------------------------
def test_exg_distingue_verde_de_gris():
    """El ExG debe ser claramente positivo en verde y ~0 en gris neutro."""
    verde = np.full((10, 10, 3), (40, 200, 40), dtype=np.uint8)   # BGR
    gris = np.full((10, 10, 3), 128, dtype=np.uint8)
    assert indice_exceso_verde(verde).mean() > 0.4
    assert abs(float(indice_exceso_verde(gris).mean())) < 0.01


def test_exg_es_invariante_a_la_intensidad():
    """
    El mismo verde a media luz debe dar practicamente el mismo indice.

    Es justo la propiedad por la que se usa ExG y no un umbral HSV a secas:
    la lampara de cultivo cambia el brillo a lo largo del dia.
    """
    brillante = np.full((10, 10, 3), (40, 200, 40), dtype=np.uint8)
    oscuro = (brillante * 0.5).astype(np.uint8)
    assert abs(float(indice_exceso_verde(brillante).mean())
               - float(indice_exceso_verde(oscuro).mean())) < 0.05


def test_mascara_vegetacion_ignora_el_sustrato_desnudo():
    mask = mascara_vegetacion(sustrato())
    # Menos del 1% de falsos positivos sobre turba limpia.
    assert cv2.countNonZero(mask) < 0.01 * ALTO * ANCHO


# ---------------------------------------------------------------------------
# Germinacion
# ---------------------------------------------------------------------------
def test_sustrato_limpio_no_declara_germinacion(analizador):
    res = analizador.analizar(sustrato())
    assert not res.germinacion_detectada
    assert not res.riesgo_hongo
    assert res.error is None


def test_detecta_germinacion_con_cotiledones(analizador):
    res = analizador.analizar(con_cotiledones(sustrato()))
    assert res.germinacion_detectada
    assert res.n_brotes >= 3
    assert res.cobertura_verde_pct > 1.0


def test_la_cobertura_crece_con_el_follaje(analizador):
    """La cobertura foliar debe ser monotona respecto al tamano de la planta."""
    pequena = analizador.analizar(con_cotiledones(sustrato(), n=10, r=6))
    grande = analizador.analizar(con_cotiledones(sustrato(), n=10, r=14))
    assert grande.cobertura_verde_pct > pequena.cobertura_verde_pct


def test_pocos_brotes_no_bastan_para_germinacion(analizador):
    """Un unico punto verde (un reflejo, una hoja caida) no es germinacion."""
    res = analizador.analizar(con_cotiledones(sustrato(), n=1, r=6))
    assert not res.germinacion_detectada


# ---------------------------------------------------------------------------
# Patogenos
# ---------------------------------------------------------------------------
def test_detecta_moho_sobre_sustrato(analizador):
    res = analizador.analizar(con_moho(sustrato()))
    assert res.riesgo_hongo
    assert res.n_focos_moho >= 1


def test_etiqueta_lisa_no_es_moho(analizador):
    """Una etiqueta de plastico es clara y poco saturada, pero SIN textura."""
    img = sustrato()
    cv2.rectangle(img, (300, 200), (360, 260), (235, 235, 235), -1)
    res = analizador.analizar(img)
    assert not res.riesgo_hongo, "El filtro de textura deberia descartarla"


def test_rectangulo_rugoso_no_es_moho(analizador):
    """Una superficie rugosa pero perfectamente rectangular es artificial."""
    rng = np.random.default_rng(3)
    img = sustrato()
    parche = np.clip(
        np.full((60, 60, 3), 230, dtype=int) + rng.integers(-40, 40, (60, 60, 3)),
        0, 255,
    ).astype(np.uint8)
    img[200:260, 300:360] = parche
    res = analizador.analizar(img)
    assert not res.riesgo_hongo, "El filtro de rectangularidad deberia descartarlo"


def test_hoja_verde_brillante_no_es_moho(analizador):
    """El brillo especular sobre una hoja mojada no debe contar como micelio."""
    img = con_cotiledones(sustrato(), n=20, r=12)
    cv2.circle(img, (320, 240), 10, (245, 245, 245), -1)  # Reflejo sobre hoja
    res = analizador.analizar(img)
    assert not res.riesgo_hongo


# ---------------------------------------------------------------------------
# Robustez
# ---------------------------------------------------------------------------
def test_imagen_vacia_no_lanza(analizador):
    res = analizador.analizar(np.zeros((0, 0, 3), dtype=np.uint8))
    assert res.error is not None


def test_imagen_en_gris_es_rechazada(analizador):
    """Un frame de un canal debe reportarse como error, no reventar el bucle."""
    res = analizador.analizar(np.zeros((100, 100), dtype=np.uint8))
    assert res.error is not None


def test_anotar_conserva_las_dimensiones(analizador):
    img = con_cotiledones(sustrato())
    res = analizador.analizar(img)
    salida = AnalizadorCultivo.anotar(img, res)
    assert salida.shape == img.shape
    # Debe ser una copia: el frame original no se toca.
    assert not np.array_equal(salida, img)
