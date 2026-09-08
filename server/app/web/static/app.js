/**
 * Dashboard del germinador de precision.
 *
 * Estrategia de datos:
 *   - WebSocket para el estado en vivo (empujado por el servidor).
 *   - REST solo para las series historicas, que son pesadas y cambian poco.
 *   - Si el WebSocket cae, se degrada a sondeo REST cada 5 s y se reintenta
 *     la conexion con espera creciente, para no martillear un servidor caido.
 */

(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);
  const fmt = (v, dec = 1) =>
    v === null || v === undefined || Number.isNaN(v) ? "--" : Number(v).toFixed(dec);

  let ws = null;
  let intentosReconexion = 0;
  let sondeoRest = null;
  let horasGrafica = 24;
  let ultimoEstado = null;
  // Evita que el estado entrante pise un slider mientras se arrastra.
  let arrastrando = false;

  // =====================================================================
  // WebSocket
  // =====================================================================
  function conectar() {
    const proto = location.protocol === "https:" ? "wss:" : "ws:";
    ws = new WebSocket(`${proto}//${location.host}/ws`);

    ws.onopen = () => {
      intentosReconexion = 0;
      if (sondeoRest) { clearInterval(sondeoRest); sondeoRest = null; }
      marcarEnlace(true, "en linea");
      // Ping periodico: mantiene viva la conexion a traves de proxies.
      ws.pingTimer = setInterval(() => {
        if (ws.readyState === WebSocket.OPEN) ws.send("ping");
      }, 25000);
    };

    ws.onmessage = (ev) => {
      try { pintar(JSON.parse(ev.data)); }
      catch (e) { console.error("Estado ilegible", e); }
    };

    ws.onclose = () => {
      clearInterval(ws.pingTimer);
      marcarEnlace(false, "reconectando…");
      // Espera creciente, con tope de 30 s.
      const espera = Math.min(30000, 1000 * 2 ** intentosReconexion++);
      setTimeout(conectar, espera);
      // Mientras tanto, no dejamos el dashboard congelado.
      if (!sondeoRest) {
        sondeoRest = setInterval(async () => {
          try {
            const r = await fetch("/api/estado");
            if (r.ok) pintar(await r.json());
          } catch (_) { /* servidor caido: se reintenta al siguiente tick */ }
        }, 5000);
      }
    };

    ws.onerror = () => ws.close();
  }

  function marcarEnlace(ok, texto) {
    const punto = $("punto-enlace");
    punto.className = `latido w-2.5 h-2.5 rounded-full ${
      ok ? "bg-emerald-400 text-emerald-400" : "bg-red-500 text-red-500"}`;
    $("texto-enlace").textContent = texto;
  }

  // =====================================================================
  // Pintado del estado
  // =====================================================================
  function pintar(estado) {
    ultimoEstado = estado;
    const tel = estado.telemetria;
    const an = estado.analisis;
    const agro = estado.agronomo || {};

    // --- Sensores ---
    if (tel) {
      const s = tel.sensores || {};
      $("v-temp-aire").textContent = fmt(s.temp_aire_c);
      $("v-humedad").textContent = fmt(s.humedad_rel_pct, 0);
      $("v-vpd").textContent = fmt(s.vpd_kpa, 2);
      $("v-temp-sustrato").textContent = fmt(s.temp_sustrato_c);
      $("v-suelo").textContent = fmt(s.humedad_suelo_pct, 0);
      $("barra-suelo").style.width = `${Math.max(0, Math.min(100, s.humedad_suelo_pct || 0))}%`;
      $("v-setpoint").textContent = fmt((tel.consignas || {}).setpoint_temp_c);

      const a = tel.actuadores || {};
      $("a-heat").textContent = `${a.pwm_calefactor || 0}%`;
      $("a-vent").textContent = `${a.pwm_ventilador || 0}%`;
      $("a-luz").textContent = a.rele_luz ? "ENCENDIDA" : "OFF";
      $("a-luz").className = a.rele_luz ? "text-yellow-300" : "text-slate-200";
      $("a-bomba").textContent = a.bomba_activa ? "REGANDO" : "parada";
      $("a-bomba").className = a.bomba_activa ? "text-cyan-300" : "text-slate-200";
      $("a-dep").textContent = s.deposito_ok ? "con agua" : "VACIO";
      $("a-dep").className = s.deposito_ok ? "text-slate-200" : "text-red-400";

      const chip = $("chip-modo");
      chip.textContent = tel.modo;
      chip.className = "px-3 py-1 rounded-full text-xs font-semibold " + ({
        AUTO: "bg-emerald-500/20 text-emerald-300",
        MANUAL: "bg-sky-500/20 text-sky-300",
        FAILSAFE: "bg-amber-500/20 text-amber-300",
        PARO: "bg-red-500/20 text-red-300",
      }[tel.modo] || "bg-slate-700 text-slate-200");

      // Los sliders siguen al hardware salvo mientras el usuario arrastra.
      if (!arrastrando) {
        sincronizarSlider("sld-vent", "lbl-vent", a.pwm_ventilador || 0);
        sincronizarSlider("sld-heat", "lbl-heat", a.pwm_calefactor || 0);
        sincronizarSlider("sld-led", "lbl-led", a.pwm_led || 0);
        const sp = (tel.consignas || {}).setpoint_temp_c;
        if (sp != null) sincronizarSlider("sld-sp", "lbl-sp", sp, 1);
        pintarBotonLuz(a.rele_luz);
      }
    }

    // --- Vision ---
    if (an) {
      $("v-verde").textContent = fmt(an.cobertura_verde_pct, 2);
      $("v-brotes").textContent = an.n_brotes;
      $("v-germ").textContent = an.germinacion_detectada ? "DETECTADA" : "no";
      $("v-germ").className = "font-semibold mt-0.5 " +
        (an.germinacion_detectada ? "text-emerald-400" : "text-slate-400");
      $("v-moho").textContent = an.riesgo_hongo
        ? `RIESGO ${fmt(an.cobertura_moho_pct, 2)}%` : `${fmt(an.cobertura_moho_pct, 2)}%`;
      $("v-moho").className = "font-semibold mt-0.5 " +
        (an.riesgo_hongo ? "text-red-400" : "text-slate-400");
      $("v-motor").textContent = an.motor;
      $("v-ms").textContent = `${fmt(an.ms_proceso, 0)} ms`;
      refrescarFrame();
    }

    // --- Fase ---
    if (agro.fase) {
      const chip = $("chip-fase");
      chip.textContent = agro.fase;
      chip.className = "px-3 py-1 rounded-full text-xs font-semibold " + ({
        PREGERMINACION: "bg-slate-600 text-slate-200",
        GERMINACION: "bg-lime-500/20 text-lime-300",
        PLANTULA: "bg-emerald-500/20 text-emerald-300",
        VEGETATIVO: "bg-green-500/20 text-green-300",
      }[agro.fase] || "bg-slate-700");
    }

    // --- Modo de control ---
    $("chk-auto").checked = estado.control_automatico;
    $("aviso-manual").classList.toggle("hidden", estado.control_automatico);

    pintarAlertas(estado.alertas || []);
    pintarBitacora(agro.eventos || []);
    $("pie-uptime").textContent = estado.uptime_s || 0;
  }

  function sincronizarSlider(idSlider, idEtiqueta, valor, dec = 0) {
    $(idSlider).value = valor;
    $(idEtiqueta).textContent = Number(valor).toFixed(dec);
  }

  function pintarBotonLuz(encendida) {
    const b = $("btn-luz");
    b.textContent = encendida ? "ENCENDIDA" : "APAGADA";
    b.className = "px-4 py-1.5 rounded-lg text-xs font-semibold transition " +
      (encendida ? "bg-yellow-500 text-slate-900 hover:bg-yellow-400"
                 : "bg-slate-700 hover:bg-slate-600");
  }

  function pintarAlertas(alertas) {
    const zona = $("zona-alertas");
    zona.innerHTML = "";
    // Solo la ultima alerta de cada codigo: si el moho lleva 40 ciclos,
    // no queremos 40 banners identicos apilados.
    const porCodigo = new Map();
    alertas.forEach((a) => porCodigo.set(a.codigo, a));

    [...porCodigo.values()].slice(-4).forEach((a) => {
      const estilo = {
        CRITICO: "bg-red-500/15 border-red-500/40 text-red-300",
        AVISO: "bg-amber-500/15 border-amber-500/40 text-amber-300",
        INFO: "bg-sky-500/15 border-sky-500/40 text-sky-300",
      }[a.nivel] || "bg-slate-700 border-slate-600";
      const div = document.createElement("div");
      div.className = `border rounded-lg px-3 py-2 text-sm flex justify-between gap-3 ${estilo}`;
      div.innerHTML = `<span><strong>${a.codigo}</strong> · ${a.mensaje}</span>
        <span class="text-xs opacity-60 whitespace-nowrap">${
          new Date(a.timestamp).toLocaleTimeString("es")}</span>`;
      zona.appendChild(div);
    });
  }

  function pintarBitacora(eventos) {
    const cont = $("bitacora");
    if (!eventos.length) return;
    cont.innerHTML = eventos.slice().reverse().map((e) => `
      <div class="flex gap-3 items-baseline border-b border-slate-800/60 pb-1.5">
        <span class="text-xs text-slate-500 whitespace-nowrap">${
          new Date(e.timestamp).toLocaleString("es")}</span>
        <span class="text-xs px-1.5 py-0.5 rounded bg-slate-800 text-slate-300">${e.codigo}</span>
        <span class="text-slate-300 text-xs">${e.mensaje}</span>
      </div>`).join("");
  }

  function refrescarFrame() {
    const img = $("frame");
    const anotado = $("chk-anotado").checked;
    // El parametro de tiempo rompe la cache del navegador.
    img.src = `/api/frame?anotado=${anotado}&t=${Date.now()}`;
    img.onload = () => $("sin-frame").classList.add("hidden");
    img.onerror = () => $("sin-frame").classList.remove("hidden");
  }

  // =====================================================================
  // Envio de comandos
  // =====================================================================
  async function enviarComando(payload) {
    try {
      const r = await fetch("/api/comando", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(payload),
      });
      if (!r.ok) throw new Error((await r.json()).detail || r.statusText);
      return await r.json();
    } catch (e) {
      alert(`No se pudo enviar el comando: ${e.message}`);
      return null;
    }
  }

  function conectarSlider(idSlider, idEtiqueta, clave, dec = 0, factor = 1) {
    const sld = $(idSlider);
    sld.addEventListener("pointerdown", () => { arrastrando = true; });
    sld.addEventListener("input", () => {
      $(idEtiqueta).textContent = Number(sld.value).toFixed(dec);
    });
    // Se envia al soltar, no en cada pixel: un slider genera cientos de
    // eventos y no vamos a inundar el ESP32 con MQTT.
    sld.addEventListener("change", async () => {
      arrastrando = false;
      await enviarComando({ [clave]: Number(sld.value) * factor });
    });
  }

  // =====================================================================
  // Graficas
  // =====================================================================
  const opcionesBase = {
    responsive: true,
    maintainAspectRatio: false,
    interaction: { mode: "index", intersect: false },
    plugins: {
      legend: { labels: { color: "#94a3b8", boxWidth: 12, font: { size: 11 } } },
      tooltip: { backgroundColor: "#0f172a", borderColor: "#334155", borderWidth: 1 },
    },
    scales: {
      x: { ticks: { color: "#64748b", maxTicksLimit: 8, font: { size: 10 } },
           grid: { color: "#1e293b" } },
      y: { ticks: { color: "#64748b", font: { size: 10 } }, grid: { color: "#1e293b" } },
    },
  };

  let gAmbiente = null;
  let gCrecimiento = null;

  function iniciarGraficas() {
    gAmbiente = new Chart($("grafica-ambiente"), {
      type: "line",
      data: { labels: [], datasets: [
        { label: "Temp. aire (°C)", data: [], borderColor: "#f97316",
          backgroundColor: "#f9731620", tension: 0.3, pointRadius: 0, borderWidth: 2 },
        { label: "Temp. sustrato (°C)", data: [], borderColor: "#ef4444",
          backgroundColor: "#ef444420", tension: 0.3, pointRadius: 0, borderWidth: 2 },
        { label: "Humedad rel. (%)", data: [], borderColor: "#38bdf8",
          backgroundColor: "#38bdf820", tension: 0.3, pointRadius: 0, borderWidth: 2 },
        { label: "Humedad suelo (%)", data: [], borderColor: "#22c55e",
          backgroundColor: "#22c55e20", tension: 0.3, pointRadius: 0, borderWidth: 2 },
      ]},
      options: opcionesBase,
    });

    gCrecimiento = new Chart($("grafica-crecimiento"), {
      type: "line",
      data: { labels: [], datasets: [
        { label: "Cobertura foliar (%)", data: [], borderColor: "#22c55e",
          backgroundColor: "#22c55e30", fill: true, tension: 0.3,
          pointRadius: 0, borderWidth: 2 },
        { label: "Moho (%)", data: [], borderColor: "#ef4444",
          backgroundColor: "#ef444430", fill: true, tension: 0.3,
          pointRadius: 0, borderWidth: 2 },
      ]},
      options: opcionesBase,
    });
  }

  async function cargarGraficas() {
    try {
      const [amb, cre] = await Promise.all([
        fetch(`/api/historico/telemetria?horas=${horasGrafica}`).then((r) => r.json()),
        fetch("/api/historico/crecimiento?horas=720").then((r) => r.json()),
      ]);

      const etiqueta = (ts) => new Date(ts).toLocaleString("es",
        { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" });

      gAmbiente.data.labels = amb.map((f) => etiqueta(f.ts));
      gAmbiente.data.datasets[0].data = amb.map((f) => f.temp_aire_c);
      gAmbiente.data.datasets[1].data = amb.map((f) => f.temp_sustrato_c);
      gAmbiente.data.datasets[2].data = amb.map((f) => f.humedad_rel_pct);
      gAmbiente.data.datasets[3].data = amb.map((f) => f.humedad_suelo_pct);
      gAmbiente.update("none");

      gCrecimiento.data.labels = cre.map((f) => etiqueta(f.ts));
      gCrecimiento.data.datasets[0].data = cre.map((f) => f.cobertura_verde_pct);
      gCrecimiento.data.datasets[1].data = cre.map((f) => f.cobertura_moho_pct);
      gCrecimiento.update("none");
    } catch (e) {
      console.error("No se pudieron cargar las series historicas", e);
    }
  }

  // =====================================================================
  // Arranque
  // =====================================================================
  document.addEventListener("DOMContentLoaded", () => {
    iniciarGraficas();
    conectar();
    cargarGraficas();
    refrescarFrame();
    setInterval(cargarGraficas, 60000);

    conectarSlider("sld-vent", "lbl-vent", "pwm_ventilador");
    conectarSlider("sld-heat", "lbl-heat", "pwm_calefactor");
    conectarSlider("sld-led", "lbl-led", "pwm_led");
    conectarSlider("sld-sp", "lbl-sp", "setpoint_temp", 1);

    $("btn-luz").addEventListener("click", async () => {
      const encendida = $("btn-luz").textContent === "ENCENDIDA";
      pintarBotonLuz(!encendida);
      await enviarComando({ estado_rele_luz: !encendida });
    });

    $("btn-riego").addEventListener("click", async () => {
      const ms = Number($("in-riego").value);
      const r = await fetch(`/api/riego?ms=${ms}`, { method: "POST" });
      if (!r.ok) alert("No se pudo ordenar el riego");
    });

    $("btn-paro").addEventListener("click", async () => {
      if (!confirm("¿Detener todos los actuadores (calefactor, ventilador, "
                 + "lampara y bomba)?")) return;
      await enviarComando({ modo: "PARO" });
    });

    $("chk-auto").addEventListener("change", async (e) => {
      await fetch(`/api/modo-automatico?activar=${e.target.checked}`, { method: "POST" });
    });

    $("btn-analizar").addEventListener("click", async () => {
      const b = $("btn-analizar");
      b.disabled = true; b.textContent = "Analizando…";
      try {
        const r = await fetch("/api/analizar-ahora", { method: "POST" });
        if (!r.ok) alert("La captura fallo: revisa la camara del telefono");
        refrescarFrame();
      } finally {
        b.disabled = false; b.textContent = "Analizar ahora";
      }
    });

    $("chk-anotado").addEventListener("change", refrescarFrame);

    document.querySelectorAll(".btn-rango").forEach((b) => {
      b.addEventListener("click", () => {
        horasGrafica = Number(b.dataset.horas);
        document.querySelectorAll(".btn-rango").forEach((x) =>
          x.className = "btn-rango px-3 py-1 rounded-lg bg-slate-800 hover:bg-slate-700");
        b.className = "btn-rango px-3 py-1 rounded-lg bg-sky-600";
        cargarGraficas();
      });
    });
  });
})();
