"""
Motor de analisis del cultivo.

TRES PREGUNTAS QUE RESPONDE EL PIPELINE
---------------------------------------
1. ¿Ha germinado?         -> emergencia de cotiledones verdes sobre sustrato.
2. ¿Cuanto ha crecido?    -> % de area foliar (cobertura verde del ROI).
3. ¿Hay patogeno?         -> filamentos blanquecinos/grisaceos de moho.

POR QUE INDICE ExG Y NO SOLO HSV
--------------------------------
El umbral HSV puro es muy sensible al balance de blancos del telefono: bajo
una lampara LED de cultivo (fuerte componente rojo/azul) el verde se desplaza
de tono y la mascara se rompe. El indice de exceso de verde
`ExG = 2G - R - B`, normalizado por la suma de canales, es un indice
cromatico invariante a la intensidad de iluminacion y muy usado en
fenotipado de plantas. Aqui se combinan ambos: ExG aporta robustez frente al
cambio de luz y HSV descarta grises y reflejos con saturacion baja que ExG
puede dejar pasar.

DETECCION DE MOHO
-----------------
El moho (Pythium, Botrytis, damping-off) aparece como una mancha muy clara,
poco saturada y de textura algodonosa sobre un sustrato oscuro. Se busca:
  - Valor (V) alto y saturacion (S) baja  -> blanquecino/grisaceo.
  - Fuera de la mascara de vegetacion     -> no confundir con reflejo de hoja.
  - Textura localmente rugosa (varianza del laplaciano alta) -> descarta las
    etiquetas de plastico, perlita y bordes de bandeja, que son lisos.
  - Baja rectangularidad -> descarta etiquetas, marcadores y el borde de la
    bandeja, que son rectangulos casi perfectos. Ojo: NO se usa la solidez
    como filtro, porque una colonia de micelio joven es tan compacta como una
    etiqueta y ambas dan solidez ~1; la solidez solo pondera la confianza.

El detector clasico funciona siempre. Si se configura un modelo YOLOv8-nano
entrenado, sus detecciones se anaden y la confianza de cada region mejora,
pero el sistema nunca depende de que el modelo este disponible.
"""

from __future__ import annotations

import logging
import time

import cv2
import numpy as np

from ..schemas import Deteccion, ResultadoAnalisis

log = logging.getLogger(__name__)

# ---------------------------------------------------------------------------
# Umbrales del espacio HSV (OpenCV: H 0..179, S 0..255, V 0..255)
# ---------------------------------------------------------------------------
VERDE_HSV_MIN = np.array([25, 40, 35], dtype=np.uint8)    # Verde amarillento
VERDE_HSV_MAX = np.array([95, 255, 255], dtype=np.uint8)  # Verde azulado

MOHO_S_MAX = 60      # Poco saturado: blanco/gris, no un color vivo
MOHO_V_MIN = 165     # Claramente mas claro que el sustrato
#: Cociente area/area del rectangulo rotado minimo. Un rectangulo real da ~1,
#: un circulo ~0.785 y una colonia irregular menos. Por encima de este valor la
#: mancha se considera un objeto artificial (etiqueta, marcador, borde).
MOHO_RECTANGULARIDAD_MAX = 0.93

#: Umbral del indice ExG normalizado. 0.05 filtra el ruido cromatico del
#: sensor del telefono sin perder cotiledones pequenos.
EXG_UMBRAL = 0.05

COLOR_BROTE = (0, 255, 0)     # BGR
COLOR_MOHO = (0, 0, 255)
COLOR_TEXTO = (255, 255, 255)


# ---------------------------------------------------------------------------
# Funciones de bajo nivel (puras y testeables por separado)
# ---------------------------------------------------------------------------
def indice_exceso_verde(imagen_bgr: np.ndarray) -> np.ndarray:
    """
    Calcula el indice ExG normalizado en float32, rango aproximado [-1, 2].

    ExG = 2*g - r - b, con r,g,b las componentes cromaticas normalizadas
    (cada canal dividido por la suma de los tres). Al normalizar, el indice
    deja de depender de la intensidad de la luz y solo mide "cuanto mas verde
    que gris" es cada pixel.
    """
    img = imagen_bgr.astype(np.float32)
    b, g, r = cv2.split(img)
    total = b + g + r
    # +1e-6 evita la division por cero en pixeles completamente negros.
    total = np.maximum(total, 1e-6)
    return (2.0 * g - r - b) / total


def mascara_vegetacion(imagen_bgr: np.ndarray) -> np.ndarray:
    """
    Mascara binaria (0/255) de la vegetacion, combinando ExG y HSV.

    Se aplica apertura (quita ruido de sal y pimienta del sensor) seguida de
    cierre (rellena los huecos internos de una hoja con brillo especular).
    """
    exg = indice_exceso_verde(imagen_bgr)
    mask_exg = (exg > EXG_UMBRAL).astype(np.uint8) * 255

    hsv = cv2.cvtColor(imagen_bgr, cv2.COLOR_BGR2HSV)
    mask_hsv = cv2.inRange(hsv, VERDE_HSV_MIN, VERDE_HSV_MAX)

    mask = cv2.bitwise_and(mask_exg, mask_hsv)

    kernel = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (3, 3))
    mask = cv2.morphologyEx(mask, cv2.MORPH_OPEN, kernel, iterations=1)
    kernel_cierre = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5))
    mask = cv2.morphologyEx(mask, cv2.MORPH_CLOSE, kernel_cierre, iterations=1)
    return mask


def mascara_moho(imagen_bgr: np.ndarray, mask_verde: np.ndarray) -> np.ndarray:
    """
    Mascara binaria de zonas candidatas a moho.

    :param mask_verde: mascara de vegetacion, que se excluye para no marcar
                       como hongo el brillo especular de una hoja mojada.
    """
    hsv = cv2.cvtColor(imagen_bgr, cv2.COLOR_BGR2HSV)
    s = hsv[:, :, 1]
    v = hsv[:, :, 2]

    # Blanquecino: claro y poco saturado.
    candidatos = ((s < MOHO_S_MAX) & (v > MOHO_V_MIN)).astype(np.uint8) * 255

    # Fuera de la vegetacion (dilatada, para dejar margen alrededor de la hoja).
    kernel_dil = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (7, 7))
    verde_ancho = cv2.dilate(mask_verde, kernel_dil, iterations=1)
    candidatos = cv2.bitwise_and(candidatos, cv2.bitwise_not(verde_ancho))

    # El micelio es difuso: el cierre une los filamentos en una mancha unica.
    kernel = cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5))
    candidatos = cv2.morphologyEx(candidatos, cv2.MORPH_OPEN, kernel, iterations=1)
    candidatos = cv2.morphologyEx(candidatos, cv2.MORPH_CLOSE, kernel, iterations=2)
    return candidatos


def rugosidad_local(gris: np.ndarray, x: int, y: int, w: int, h: int) -> float:
    """
    Varianza del laplaciano dentro de una caja: medida de textura.

    Un plastico o una etiqueta son lisos (varianza baja); el micelio algodonoso
    tiene microestructura y da varianza alta. Es el mismo estimador que se usa
    para medir el enfoque de una imagen.
    """
    recorte = gris[y:y + h, x:x + w]
    if recorte.size < 16:
        return 0.0
    return float(cv2.Laplacian(recorte, cv2.CV_64F).var())


def _solidez(contorno: np.ndarray) -> float:
    """
    Area del contorno dividida entre el area de su envolvente convexa.

    Mide lo "deshilachado" del borde: el micelio maduro emite filamentos y
    baja de 1, pero una colonia joven sigue siendo compacta. Por eso solo se
    usa para ponderar la confianza, nunca para descartar.
    """
    area = cv2.contourArea(contorno)
    envolvente = cv2.convexHull(contorno)
    area_env = cv2.contourArea(envolvente)
    if area_env <= 0:
        return 1.0
    return float(area / area_env)


def _rectangularidad(contorno: np.ndarray) -> float:
    """
    Area del contorno entre el area de su rectangulo rotado minimo.

    Invariante a la rotacion, a diferencia del `boundingRect` recto: una
    etiqueta pegada en diagonal sobre el sustrato sigue puntuando ~1.
    """
    area = cv2.contourArea(contorno)
    (_, (w, h), _) = cv2.minAreaRect(contorno)
    area_rect = w * h
    if area_rect <= 0:
        return 1.0
    return float(area / area_rect)


# ---------------------------------------------------------------------------
# Analizador
# ---------------------------------------------------------------------------
class AnalizadorCultivo:
    """
    Encapsula el pipeline completo y el modelo opcional de YOLO.

    Se instancia una sola vez (el modelo pesa) y se reutiliza en cada ciclo.
    """

    def __init__(
        self,
        area_min_brote_px: int = 40,
        area_min_moho_px: int = 60,
        umbral_moho_pct: float = 0.35,
        umbral_germinacion_pct: float = 0.8,
        min_brotes: int = 3,
        yolo_model_path: str = "",
        yolo_conf: float = 0.35,
    ) -> None:
        self.area_min_brote_px = area_min_brote_px
        self.area_min_moho_px = area_min_moho_px
        self.umbral_moho_pct = umbral_moho_pct
        self.umbral_germinacion_pct = umbral_germinacion_pct
        self.min_brotes = min_brotes
        self.yolo_conf = yolo_conf
        self._yolo = self._cargar_yolo(yolo_model_path)

    # -- Modelo opcional -------------------------------------------------
    @staticmethod
    def _cargar_yolo(ruta: str):
        """Carga YOLOv8-nano si esta configurado y disponible; si no, None."""
        if not ruta:
            return None
        try:
            from ultralytics import YOLO  # Import perezoso: dependencia opcional

            modelo = YOLO(ruta)
            log.info("Modelo YOLO cargado desde %s", ruta)
            return modelo
        except Exception as exc:  # noqa: BLE001
            log.warning(
                "No se pudo cargar YOLO (%s). Se usa el detector clasico.", exc
            )
            return None

    @property
    def motor(self) -> str:
        return "yolo+cv" if self._yolo is not None else "cv"

    def _detecciones_yolo(self, imagen_bgr: np.ndarray) -> list[Deteccion]:
        """Ejecuta el modelo y traduce sus cajas al esquema comun."""
        if self._yolo is None:
            return []
        try:
            resultados = self._yolo.predict(
                imagen_bgr, conf=self.yolo_conf, verbose=False
            )
        except Exception as exc:  # noqa: BLE001
            log.warning("Inferencia YOLO fallida: %s", exc)
            return []

        salida: list[Deteccion] = []
        for res in resultados:
            nombres = getattr(res, "names", {}) or {}
            for caja in getattr(res, "boxes", []):
                x1, y1, x2, y2 = (int(v) for v in caja.xyxy[0].tolist())
                idx = int(caja.cls[0])
                # Se normaliza el nombre de clase del modelo a nuestro dominio.
                bruto = str(nombres.get(idx, idx)).lower()
                clase = "moho" if ("mold" in bruto or "moho" in bruto
                                   or "hongo" in bruto) else "brote"
                salida.append(
                    Deteccion(
                        clase=clase,
                        x=x1, y=y1, w=x2 - x1, h=y2 - y1,
                        area_px=(x2 - x1) * (y2 - y1),
                        confianza=float(caja.conf[0]),
                        origen="yolo",
                    )
                )
        return salida

    # -- Pipeline principal ----------------------------------------------
    def analizar(self, imagen: np.ndarray) -> ResultadoAnalisis:
        """
        Analiza un frame BGR y devuelve el diagnostico completo del cultivo.

        No lanza excepciones: cualquier fallo se reporta en `resultado.error`,
        para que un frame malo nunca tumbe el bucle de control.
        """
        t0 = time.perf_counter()
        res = ResultadoAnalisis(motor=self.motor)

        if imagen is None or imagen.size == 0:
            res.error = "Imagen vacia"
            return res
        if imagen.ndim != 3 or imagen.shape[2] != 3:
            res.error = f"Se esperaba una imagen BGR de 3 canales, no {imagen.shape}"
            return res

        try:
            alto, ancho = imagen.shape[:2]
            res.alto, res.ancho = alto, ancho
            total_px = float(alto * ancho)

            # Desenfoque suave: elimina el ruido de alta frecuencia del sensor
            # del movil sin difuminar los cotiledones, que ocupan decenas de px.
            suave = cv2.GaussianBlur(imagen, (5, 5), 0)
            gris = cv2.cvtColor(suave, cv2.COLOR_BGR2GRAY)

            # ---------------- Vegetacion ----------------
            mask_verde = mascara_vegetacion(suave)
            px_verde = int(cv2.countNonZero(mask_verde))
            res.cobertura_verde_pct = round(100.0 * px_verde / total_px, 3)
            exg = indice_exceso_verde(suave)
            res.indice_exg_medio = round(float(np.mean(exg)), 4)

            contornos, _ = cv2.findContours(
                mask_verde, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE
            )
            for c in contornos:
                area = cv2.contourArea(c)
                if area < self.area_min_brote_px:
                    continue
                x, y, w, h = cv2.boundingRect(c)
                # Confianza heuristica: crece con el area hasta saturar en 1.
                conf = min(1.0, 0.45 + area / (self.area_min_brote_px * 20.0))
                res.detecciones.append(
                    Deteccion("brote", x, y, w, h, int(area), round(conf, 3))
                )
            res.n_brotes = sum(1 for d in res.detecciones if d.clase == "brote")

            # ---------------- Patogenos ----------------
            mask_m = mascara_moho(suave, mask_verde)
            contornos_m, _ = cv2.findContours(
                mask_m, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE
            )
            px_moho = 0
            for c in contornos_m:
                area = cv2.contourArea(c)
                if area < self.area_min_moho_px:
                    continue
                x, y, w, h = cv2.boundingRect(c)

                # Filtro de textura: descarta superficies lisas (plastico).
                rug = rugosidad_local(gris, x, y, w, h)
                if rug < 12.0:
                    continue
                # Filtro de forma: descarta rectangulos casi perfectos, que en
                # una bandeja son siempre objetos artificiales.
                if _rectangularidad(c) > MOHO_RECTANGULARIDAD_MAX:
                    continue
                sol = _solidez(c)

                px_moho += int(area)
                # La confianza combina rugosidad e irregularidad del contorno.
                conf = min(1.0, 0.35 + rug / 400.0 + (1.0 - sol))
                res.detecciones.append(
                    Deteccion("moho", x, y, w, h, int(area), round(conf, 3))
                )
            res.n_focos_moho = sum(1 for d in res.detecciones if d.clase == "moho")
            res.cobertura_moho_pct = round(100.0 * px_moho / total_px, 3)

            # ---------------- Modelo neuronal opcional ----------------
            res.detecciones.extend(self._detecciones_yolo(imagen))
            res.n_brotes = sum(1 for d in res.detecciones if d.clase == "brote")
            res.n_focos_moho = sum(1 for d in res.detecciones if d.clase == "moho")

            # ---------------- Veredictos ----------------
            # Doble condicion: ni un solo pixel verde suelto declara germinacion,
            # ni una sola mancha grande sin cobertura relevante declara hongo.
            res.germinacion_detectada = (
                res.cobertura_verde_pct >= self.umbral_germinacion_pct
                and res.n_brotes >= self.min_brotes
            )
            res.riesgo_hongo = (
                res.cobertura_moho_pct >= self.umbral_moho_pct
                and res.n_focos_moho >= 1
            )

        except Exception as exc:  # noqa: BLE001
            log.exception("Fallo en el analisis de imagen")
            res.error = f"{type(exc).__name__}: {exc}"

        res.ms_proceso = round((time.perf_counter() - t0) * 1000.0, 2)
        return res

    # -- Anotacion --------------------------------------------------------
    @staticmethod
    def anotar(imagen: np.ndarray, res: ResultadoAnalisis) -> np.ndarray:
        """Dibuja las detecciones y un panel resumen sobre una copia del frame."""
        salida = imagen.copy()

        for d in res.detecciones:
            color = COLOR_BROTE if d.clase == "brote" else COLOR_MOHO
            grosor = 2 if d.clase == "moho" else 1
            cv2.rectangle(salida, (d.x, d.y), (d.x + d.w, d.y + d.h), color, grosor)
            # Solo se etiqueta el moho y los brotes grandes: con 200 cajas de
            # cotiledon, el texto taparia la imagen entera.
            if d.clase == "moho" or d.area_px > 400:
                cv2.putText(
                    salida, f"{d.clase} {d.confianza:.2f}",
                    (d.x, max(12, d.y - 4)),
                    cv2.FONT_HERSHEY_SIMPLEX, 0.4, color, 1, cv2.LINE_AA,
                )

        # Panel semitransparente con el resumen numerico.
        alto_panel = 96
        panel = salida[0:alto_panel, 0:salida.shape[1]].copy()
        cv2.rectangle(panel, (0, 0), (salida.shape[1], alto_panel), (0, 0, 0), -1)
        cv2.addWeighted(panel, 0.55, salida[0:alto_panel], 0.45, 0,
                        salida[0:alto_panel])

        lineas = [
            f"Cobertura verde: {res.cobertura_verde_pct:.2f}%   Brotes: {res.n_brotes}",
            f"Moho: {res.cobertura_moho_pct:.2f}%   Focos: {res.n_focos_moho}",
            f"Germinacion: {'SI' if res.germinacion_detectada else 'no'}   "
            f"Riesgo hongo: {'SI' if res.riesgo_hongo else 'no'}   "
            f"[{res.motor}, {res.ms_proceso:.0f} ms]",
        ]
        for i, linea in enumerate(lineas):
            cv2.putText(salida, linea, (10, 26 + i * 26),
                        cv2.FONT_HERSHEY_SIMPLEX, 0.55, COLOR_TEXTO, 1, cv2.LINE_AA)
        return salida


# ---------------------------------------------------------------------------
# API funcional pedida en la especificacion
# ---------------------------------------------------------------------------
_analizador_por_defecto: AnalizadorCultivo | None = None


def analizar_cultivo(imagen: np.ndarray, **kwargs) -> ResultadoAnalisis:
    """
    Analiza un frame del cultivo con la configuracion por defecto.

    Envoltorio de conveniencia sobre `AnalizadorCultivo` que reutiliza una
    instancia global, para no recargar el modelo en cada llamada.
    """
    global _analizador_por_defecto
    if _analizador_por_defecto is None or kwargs:
        _analizador_por_defecto = AnalizadorCultivo(**kwargs)
    return _analizador_por_defecto.analizar(imagen)
