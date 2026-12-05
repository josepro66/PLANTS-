package com.relojv45.app.watch

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.text.format.DateFormat
import com.inuker.bluetooth.library.Code
import com.inuker.bluetooth.library.Constants
import com.inuker.bluetooth.library.search.SearchResult
import com.inuker.bluetooth.library.search.response.SearchResponse
import com.relojv45.app.data.HalfHour
import com.relojv45.app.data.HistoryStore
import com.relojv45.app.data.Prefs
import com.relojv45.app.data.SleepNight
import com.relojv45.app.service.AutoTasks
import com.relojv45.app.service.CallControl
import com.relojv45.app.service.FindPhoneAlarm
import com.relojv45.app.service.MediaBridge
import com.relojv45.app.service.PhoneAlerts
import com.veepoo.protocol.VPOperateManager
import com.veepoo.protocol.listener.base.IABleConnectStatusListener
import com.veepoo.protocol.listener.base.IBleWriteResponse
import com.veepoo.protocol.listener.base.IConnectResponse
import com.veepoo.protocol.listener.base.INotifyResponse
import com.veepoo.protocol.listener.data.IAlarm2DataListListener
import com.veepoo.protocol.listener.data.IAlarmDataListener
import com.veepoo.protocol.listener.data.IBPDetectDataListener
import com.veepoo.protocol.listener.data.IBatteryDataListener
import com.veepoo.protocol.listener.data.ICustomSettingDataListener
import com.veepoo.protocol.listener.data.IDeviceFuctionDataListener
import com.veepoo.protocol.listener.data.IFindDevicelistener
import com.veepoo.protocol.listener.data.IFindPhonelistener
import com.veepoo.protocol.listener.data.IHeartDataListener
import com.veepoo.protocol.listener.data.IHeartWaringDataListener
import com.veepoo.protocol.listener.data.ILanguageDataListener
import com.veepoo.protocol.listener.data.ILongSeatDataListener
import com.veepoo.protocol.listener.data.IMotorOperateListener
import com.veepoo.protocol.listener.data.IMusicControlListener
import com.veepoo.protocol.listener.data.IScreenStyleListener
import com.veepoo.protocol.model.datas.MotorLevelData
import com.veepoo.protocol.model.enums.EMotorLevel
import com.veepoo.protocol.model.enums.EUIFromType
import com.veepoo.protocol.listener.data.INightTurnWristeDataListener
import com.veepoo.protocol.listener.data.IOriginData3Listener
import com.veepoo.protocol.listener.data.IOriginDataListener
import com.veepoo.protocol.listener.data.IPersonInfoDataListener
import com.veepoo.protocol.listener.data.IPhoneListener
import com.veepoo.protocol.listener.data.IPwdDataListener
import com.veepoo.protocol.listener.data.ISleepDataListener
import com.veepoo.protocol.listener.data.ISocialMsgDataListener
import com.veepoo.protocol.listener.data.ISpo2hDataListener
import com.veepoo.protocol.listener.data.IScreenLightTimeListener
import com.veepoo.protocol.listener.data.IScreenLightListener
import com.veepoo.protocol.model.datas.ScreenLightData
import com.veepoo.protocol.model.enums.EScreenLight
import com.veepoo.protocol.model.settings.ScreenSetting
import com.veepoo.protocol.listener.data.ISportDataListener
import com.veepoo.protocol.listener.data.IWeatherStatusDataListener
import com.veepoo.protocol.model.datas.AlarmData
import com.veepoo.protocol.model.datas.AlarmData2
import com.veepoo.protocol.model.datas.DeviceFunctionPackage1
import com.veepoo.protocol.model.datas.DeviceFunctionPackage2
import com.veepoo.protocol.model.datas.DeviceFunctionPackage3
import com.veepoo.protocol.model.datas.DeviceFunctionPackage4
import com.veepoo.protocol.model.datas.DeviceFunctionPackage5
import com.veepoo.protocol.model.datas.FunctionDeviceSupportData
import com.veepoo.protocol.model.datas.FunctionSocailMsgData
import com.veepoo.protocol.model.datas.HRVOriginData
import com.veepoo.protocol.model.datas.MusicData
import com.veepoo.protocol.model.datas.OriginData
import com.veepoo.protocol.model.datas.OriginData3
import com.veepoo.protocol.model.datas.OriginHalfHourData
import com.veepoo.protocol.model.datas.PersonInfoData
import com.veepoo.protocol.model.datas.PwdData
import com.veepoo.protocol.model.datas.SleepData
import com.veepoo.protocol.model.datas.Spo2hOriginData
import com.veepoo.protocol.model.datas.TimeData
import com.veepoo.protocol.model.datas.weather.WeatherData
import com.veepoo.protocol.model.enums.EBPDetectModel
import com.veepoo.protocol.model.enums.EFunctionStatus
import com.veepoo.protocol.model.enums.EHeartStatus
import com.veepoo.protocol.model.enums.ELanguage
import com.veepoo.protocol.model.enums.EPwdStatus
import com.veepoo.protocol.model.enums.ESex
import com.veepoo.protocol.model.enums.ESocailMsg
import com.veepoo.protocol.model.enums.EWeatherType
import com.veepoo.protocol.model.settings.Alarm2Setting
import com.veepoo.protocol.model.settings.AlarmSetting
import com.veepoo.protocol.model.settings.ContentPhoneSetting
import com.veepoo.protocol.model.settings.ContentSetting
import com.veepoo.protocol.model.settings.ContentSmsSetting
import com.veepoo.protocol.model.settings.ContentSocailSetting
import com.veepoo.protocol.model.settings.HeartWaringSetting
import com.veepoo.protocol.model.settings.LongSeatSetting
import com.veepoo.protocol.model.settings.WeatherStatusSetting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

enum class Conn(val label: String) {
    DESCONECTADO("Desconectado"),
    CONECTANDO("Conectando…"),
    VERIFICANDO("Verificando…"),
    CONECTADO("Conectado"),
}

data class FoundDevice(val name: String, val mac: String, val rssi: Int)

data class DeviceInfo(
    val firmware: String = "",
    val deviceNumber: Int = 0,
    val watchDays: Int = 3,
    val bp: Boolean = false,
    val spo2: Boolean = false,
    val findDevice: Boolean = true,
    val heartAlarm: Boolean = false,
    val longSeat: Boolean = false,
    val alarm2: Boolean = false,
    val weather: Boolean = false,
    val music: Boolean = false,
    val motor: Boolean = false,
    val faces: Int = 0,
    val currentFace: Int = -1,
    /** Nombres internos de todas las funciones que el reloj dice tener. */
    val features: List<String> = emptyList(),
    val contacts: Boolean = false,
    val textAlarms: Boolean = false,
    val reminders: Boolean = false,
)

/** Interruptor interno del reloj (pulso automatico, aviso de desconexion…). */
data class WatchSwitch(val key: String, val label: String, val on: Boolean)

data class WatchContact(val id: Int, val name: String, val number: String)

/** Alarma del reloj. [repeat] tiene 7 caracteres '0'/'1' de lunes a domingo (todo '0' = una vez). */
data class WatchAlarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val repeat: String = "0000000",
    val enabled: Boolean = true,
    val label: String = "",
)

/** Recordatorio de salud del reloj (beber agua, medicina…): cada [interval] minutos entre [from] y [to]. */
data class WatchReminder(
    val type: com.veepoo.protocol.model.enums.HealthRemindType,
    val label: String,
    val fromH: Int, val fromM: Int, val toH: Int, val toM: Int,
    val interval: Int,
    val enabled: Boolean,
)

data class Actividad(val steps: Int = 0, val km: Double = 0.0, val kcal: Double = 0.0, val updatedAt: String = "")

enum class Measure(val label: String) { PULSO("Pulso"), OXIGENO("Oxígeno"), PRESION("Presión") }

data class LiveReading(
    val measure: Measure? = null,
    val value: String = "",
    val status: String = "",
    val progress: Int = 0,
)

/**
 * Todo lo que habla con el reloj pasa por aqui. Envuelve el SDK oficial de
 * Veepoo (el mismo que usa HBand) y expone el estado como StateFlows para la UI.
 *
 * El reloj no admite operaciones simultaneas, asi que las lecturas se
 * serializan con un Mutex.
 */
@SuppressLint("MissingPermission")
object WatchManager {
    private lateinit var appContext: Context
    private val vp: VPOperateManager get() = VPOperateManager.getInstance()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mutex = Mutex()

    private val _conn = MutableStateFlow(Conn.DESCONECTADO)
    val conn: StateFlow<Conn> = _conn.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _found = MutableStateFlow<List<FoundDevice>>(emptyList())
    val found: StateFlow<List<FoundDevice>> = _found.asStateFlow()

    private val _info = MutableStateFlow(DeviceInfo())
    val info: StateFlow<DeviceInfo> = _info.asStateFlow()

    private val _battery = MutableStateFlow<String?>(null)
    val battery: StateFlow<String?> = _battery.asStateFlow()

    private val _activity = MutableStateFlow(Actividad())
    val activity: StateFlow<Actividad> = _activity.asStateFlow()

    private val _live = MutableStateFlow(LiveReading())
    val live: StateFlow<LiveReading> = _live.asStateFlow()

    private val _syncProgress = MutableStateFlow<String?>(null)
    val syncProgress: StateFlow<String?> = _syncProgress.asStateFlow()

    private val _historyVersion = MutableStateFlow(0)
    val historyVersion: StateFlow<Int> = _historyVersion.asStateFlow()

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val logLines: StateFlow<List<String>> = _log.asStateFlow()

    private val _forwardedCount = MutableStateFlow(0)
    val forwardedCount: StateFlow<Int> = _forwardedCount.asStateFlow()

    private var wantConnected = false
    private var reconnectJob: Job? = null
    private var reconnectDelayMs = 5_000L
    private var measureJob: Job? = null
    private var statusListenerMac: String? = null
    private var socialMsgData: FunctionSocailMsgData? = null
    private var customSettingData: com.veepoo.protocol.model.settings.CustomSettingData? = null

    // Estabilidad: vigilancia de la conexion
    private var connectWatchdog: Job? = null
    private var healthJob: Job? = null
    private var pingFailures = 0
    private var supportsAlarm2 = false
    private var supportsWeather = false
    private var logFile: File? = null

    private val writeResponse = IBleWriteResponse { code ->
        if (code != Code.REQUEST_SUCCESS) log("Escritura fallida (código $code)")
    }

    fun init(context: Context) {
        appContext = context.applicationContext
        logFile = File(appContext.filesDir, "registro.txt")
        // Recupera el registro anterior (sobrevive a reinicios de la app)
        runCatching {
            logFile?.takeIf { it.exists() }?.readLines()?.takeLast(300)?.reversed()?.let { _log.value = it }
        }
        vp.init(appContext)
        log("App iniciada")
        registerBluetoothReceiver()
    }

    fun log(msg: String) {
        val t = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault()).format(Date())
        val line = "$t  $msg"
        _log.value = (listOf(line) + _log.value).take(300)
        runCatching {
            val f = logFile ?: return@runCatching
            f.appendText(line + "\n")
            if (f.length() > 400_000) f.writeText(f.readLines().takeLast(1500).joinToString("\n") + "\n")
        }
    }

    /** Reacciona al encender/apagar el Bluetooth del telefono. */
    private fun registerBluetoothReceiver() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                    BluetoothAdapter.STATE_ON -> {
                        log("Bluetooth encendido: reconectando")
                        reconnectDelayMs = 5_000L
                        if (wantConnected || Prefs.mac != null) {
                            wantConnected = true
                            scope.launch {
                                delay(2_000)
                                doConnect()
                            }
                        }
                    }

                    BluetoothAdapter.STATE_OFF -> {
                        log("Bluetooth apagado")
                        markDisconnected(countIt = false)
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            appContext,
            receiver,
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    val isConnected: Boolean get() = _conn.value == Conn.CONECTADO

    internal fun appContextForTasks(): Context = appContext

    /** Ejecuta una operacion larga (p. ej. enviar una esfera) sin que nada mas hable con el reloj a la vez. */
    suspend fun <T> exclusive(block: suspend () -> T): T = mutex.withLock { block() }

    fun bluetoothOn(): Boolean {
        val bm = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        return bm?.adapter?.isEnabled == true
    }

    // ------------------------------------------------------------------ busqueda

    fun startScan() {
        if (!bluetoothOn()) {
            log("Bluetooth apagado: actívalo para buscar el reloj")
            return
        }
        _found.value = emptyList()
        _scanning.value = true
        log("Buscando relojes…")
        vp.startScanDevice(object : SearchResponse {
            override fun onSearchStarted() {}

            override fun onDeviceFounded(result: SearchResult) {
                val mac = result.address ?: return
                val name = runCatching { result.name }.getOrNull().orEmpty().ifBlank { "Sin nombre" }
                val item = FoundDevice(name, mac, result.rssi)
                _found.value = (_found.value.filterNot { it.mac == mac } + item).sortedByDescending { it.rssi }
            }

            override fun onSearchStopped() {
                _scanning.value = false
            }

            override fun onSearchCanceled() {
                _scanning.value = false
            }
        })
    }

    fun stopScan() {
        if (_scanning.value) vp.stopScanDevice()
        _scanning.value = false
    }

    // ------------------------------------------------------------------ conexion

    /** Vincula un reloj nuevo y se conecta. */
    fun connectTo(device: FoundDevice) {
        stopScan()
        if (Prefs.mac != device.mac) {
            disconnect()
            Prefs.mac = device.mac
            Prefs.deviceName = device.name
        }
        wantConnected = true
        reconnectDelayMs = 5_000L
        doConnect()
    }

    /** Conecta con el reloj guardado si no lo esta ya (se llama al abrir la app y desde los servicios). */
    fun ensureConnected() {
        if (Prefs.mac == null) return
        wantConnected = true
        if (_conn.value == Conn.DESCONECTADO) doConnect()
    }

    private fun doConnect() {
        val mac = Prefs.mac ?: return
        if (_conn.value != Conn.DESCONECTADO) return
        if (!bluetoothOn()) {
            log("Bluetooth apagado")
            scheduleReconnect()
            return
        }
        reconnectJob?.cancel()
        _conn.value = Conn.CONECTANDO
        log("Conectando con ${Prefs.deviceName} ($mac)…")

        // Si en 35 s no quedo verificada, se reinicia el intento (evita quedarse "Conectando…" para siempre)
        connectWatchdog?.cancel()
        connectWatchdog = scope.launch {
            delay(35_000)
            if (_conn.value == Conn.CONECTANDO || _conn.value == Conn.VERIFICANDO) {
                log("La conexión se quedó a medias: reiniciando")
                hardReset()
            }
        }

        if (statusListenerMac != mac) {
            vp.registerConnectStatusListener(mac, connectStatusListener)
            statusListenerMac = mac
        }
        // Reconexion sin pedir confirmacion en la pantalla del reloj
        vp.setDeviceShowConfirm(false)

        vp.connectDevice(
            mac,
            Prefs.deviceName,
            IConnectResponse { code, _, isOad ->
                if (code == Code.REQUEST_SUCCESS) {
                    log("Bluetooth conectado" + if (isOad) " (modo actualización)" else "")
                } else {
                    log("No se pudo conectar (código $code)")
                    markDisconnected(countIt = false)
                    scheduleReconnect()
                }
            },
            INotifyResponse { state ->
                if (state == Code.REQUEST_SUCCESS) {
                    _conn.value = Conn.VERIFICANDO
                    verifyPassword()
                } else {
                    log("Canal de datos no disponible (código $state)")
                    hardReset()
                }
            },
        )
    }

    private val connectStatusListener = object : IABleConnectStatusListener() {
        override fun onConnectStatusChanged(mac: String?, status: Int) {
            if (status == Constants.STATUS_DISCONNECTED) {
                val since = Prefs.connectedSince
                val mins = if (since > 0) (System.currentTimeMillis() - since) / 60_000 else -1
                log("Reloj desconectado" + if (mins >= 0) " (estuvo conectado $mins min)" else "")
                markDisconnected(countIt = true)
                scheduleReconnect()
            }
        }
    }

    /** Pasa a "desconectado" y limpia todo lo que dependia de la conexion. */
    private fun markDisconnected(countIt: Boolean) {
        val wasConnected = _conn.value == Conn.CONECTADO
        _conn.value = Conn.DESCONECTADO
        _live.value = LiveReading()
        healthJob?.cancel()
        connectWatchdog?.cancel()
        Prefs.connectedSince = 0L
        if (wasConnected && countIt) {
            Prefs.countDisconnect()
            if (wantConnected) PhoneAlerts.scheduleAntiLoss(appContext)
        }
    }

    /**
     * Reinicio completo de la conexion: el SDK a veces se queda "colgado" tras horas en
     * segundo plano (issue #41 del SDK oficial) y solo responde tras reconectar desde cero.
     */
    private fun hardReset() {
        val mac = Prefs.mac ?: return
        log("Reinicio completo de la conexión")
        runCatching { vp.disconnectWatch(writeResponse) }
        runCatching { vp.clearCache(mac) }
        markDisconnected(countIt = false)
        reconnectDelayMs = 5_000L
        scheduleReconnect()
    }

    /** Comprueba cada 4 minutos que el reloj sigue respondiendo de verdad. */
    private fun startHealthCheck() {
        healthJob?.cancel()
        pingFailures = 0
        healthJob = scope.launch {
            while (true) {
                delay(4 * 60_000L)
                if (!isConnected) break
                // No molestar si hay una medicion o una sincronizacion en marcha
                if (_live.value.measure != null || _syncProgress.value != null || mutex.isLocked) continue
                if (readBattery()) {
                    pingFailures = 0
                } else {
                    pingFailures++
                    log("El reloj no responde ($pingFailures/2)")
                    if (pingFailures >= 2) {
                        hardReset()
                        break
                    }
                }
            }
        }
    }

    private fun scheduleReconnect() {
        if (!wantConnected || Prefs.mac == null) return
        reconnectJob?.cancel()
        val wait = reconnectDelayMs
        reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(60_000L)
        reconnectJob = scope.launch {
            delay(wait)
            doConnect()
        }
    }

    private fun verifyPassword() {
        val is24 = DateFormat.is24HourFormat(appContext)
        vp.confirmDevicePwd(
            writeResponse,
            object : IPwdDataListener {
                override fun onPwdDataChange(data: PwdData) {
                    val ok = data.getmStatus() == EPwdStatus.CHECK_SUCCESS ||
                        data.getmStatus() == EPwdStatus.CHECK_AND_TIME_SUCCESS
                    if (ok) {
                        _info.value = _info.value.copy(
                            firmware = data.deviceVersion ?: "",
                            deviceNumber = data.deviceNumber,
                        )
                        onVerified()
                    } else if (data.getmStatus() == EPwdStatus.CHECK_FAIL) {
                        log("Contraseña del reloj incorrecta (se usa ${Prefs.password})")
                        wantConnected = false
                        disconnect()
                    }
                }

                override fun onConnectionConfirmTimeout() {
                    log("El reloj no confirmó la conexión a tiempo")
                    disconnect()
                }
            },
            object : IDeviceFuctionDataListener {
                override fun onFunctionSupportDataChange(f: FunctionDeviceSupportData) {
                    _info.value = _info.value.copy(
                        watchDays = f.wathcDay.takeIf { it in 1..30 } ?: 3,
                        bp = f.bp.has(),
                        spo2 = f.spo2H.has(),
                        findDevice = f.findDeviceByPhone?.let { it.has() } ?: true,
                        heartAlarm = f.heartWaring.has(),
                        longSeat = f.longseat.has(),
                    )
                    supportsAlarm2 = f.alarm2.has()
                    supportsWeather = f.weatherFunction.has()
                    _info.value = _info.value.copy(
                        alarm2 = supportsAlarm2,
                        weather = supportsWeather,
                        music = f.musicStyle > 0,
                        features = supportedFeatures(f),
                        contacts = runCatching { f.contactFunction.has() }.getOrDefault(false),
                        textAlarms = runCatching { f.textAlarm.has() }.getOrDefault(false),
                        reminders = runCatching { f.healthRemind.has() }.getOrDefault(false),
                        motor = f.motor.has(),
                        faces = if (f.screenStyleFunction.has()) f.screenstyle.coerceIn(0, 30) else 0,
                    )
                }

                override fun onDeviceFunctionPackage1Report(p: DeviceFunctionPackage1) {}
                override fun onDeviceFunctionPackage2Report(p: DeviceFunctionPackage2) {}
                override fun onDeviceFunctionPackage3Report(p: DeviceFunctionPackage3) {}
                override fun onDeviceFunctionPackage4Report(p: DeviceFunctionPackage4) {}
                override fun onDeviceFunctionPackage5Report(p: DeviceFunctionPackage5) {}
            },
            socialListener,
            ICustomSettingDataListener { d -> customSettingData = d },
            Prefs.password,
            is24,
        )
    }

    private fun EFunctionStatus?.has(): Boolean = this != null && this.isHaveFunction

    private val socialListener = object : ISocialMsgDataListener {
        override fun onSocialMsgSupportDataChange(data: FunctionSocailMsgData) {
            socialMsgData = data
        }

        override fun onSocialMsgSupportDataChange2(data: FunctionSocailMsgData) {
            socialMsgData = data
        }
    }

    private fun onVerified() {
        if (_conn.value == Conn.CONECTADO) return
        _conn.value = Conn.CONECTADO
        connectWatchdog?.cancel()
        reconnectDelayMs = 5_000L
        Prefs.connectedSince = System.currentTimeMillis()
        PhoneAlerts.cancelAntiLoss(appContext)
        log("Conectado y verificado. Firmware ${_info.value.firmware}")
        startHealthCheck()
        vp.settingMusicControlListener(musicListener)
        vp.settingPhoneListener(object : IPhoneListener {
            override fun rejectPhone() {
                log("El reloj pide colgar la llamada")
                CallControl.reject(appContext)
            }

            override fun cliencePhone() {
                log("El reloj pide silenciar la llamada")
                CallControl.silence(appContext)
            }

            override fun appAnswerCall() {
                log("El reloj pide contestar la llamada")
                CallControl.answer(appContext)
            }
        })
        vp.settingFindPhoneListener(object : IFindPhonelistener {
            override fun findPhone() {
                log("El reloj está buscando el teléfono")
                FindPhoneAlarm.start(appContext)
            }

            override fun deviceFindingCYPhone() {
                FindPhoneAlarm.start(appContext)
            }
        })
        scope.launch {
            delay(1_500)
            syncPersonInfo()
            refresh()
            AutoTasks.onConnected()
        }
    }

    fun disconnect() {
        wantConnected = false
        reconnectJob?.cancel()
        stopMeasure()
        if (_conn.value != Conn.DESCONECTADO) {
            vp.disconnectWatch(writeResponse)
        }
        markDisconnected(countIt = false)
    }

    /** Desconecta sin olvidar la intencion de estar conectado (para vincular como complementario). */
    fun pauseForPairing() {
        reconnectJob?.cancel()
        wantConnected = false
        if (_conn.value != Conn.DESCONECTADO) vp.disconnectWatch(writeResponse)
        markDisconnected(countIt = false)
    }

    fun forget() {
        disconnect()
        Prefs.forgetDevice()
        statusListenerMac = null
        _info.value = DeviceInfo()
        _battery.value = null
        _activity.value = Actividad()
        log("Reloj olvidado")
    }

    // ------------------------------------------------------------------ utilidades

    /**
     * Ejecuta una operacion de pregunta/respuesta contra el reloj, de una en una.
     * Devuelve null si no hay conexion o si el reloj no contesta a tiempo.
     */
    private suspend fun <T> call(label: String, timeoutMs: Long = 8_000, block: (done: (T) -> Unit) -> Unit): T? =
        mutex.withLock {
            if (!isConnected || _live.value.measure != null) return@withLock null
            val result = withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<T> { cont ->
                    val fired = AtomicBoolean(false)
                    block { value -> if (fired.compareAndSet(false, true) && cont.isActive) cont.resume(value) }
                }
            }
            if (result == null) log("$label: sin respuesta del reloj")
            delay(200)
            result
        }

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private fun TimeData?.hhmm(): String =
        if (this == null) "" else String.format(Locale.US, "%02d:%02d", hour, minute)

    private fun TimeData.ymd(): String = String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

    // ------------------------------------------------------------------ lecturas

    fun refreshAsync() {
        scope.launch { refresh() }
    }

    suspend fun refresh() {
        readBattery()
        readSteps()
    }

    /** Lee la bateria del reloj. Devuelve false si el reloj no contesta (sirve de "ping"). */
    private suspend fun readBattery(): Boolean {
        val b = call<com.veepoo.protocol.model.datas.BatteryData>("Batería") { done ->
            vp.readBattery(writeResponse, IBatteryDataListener { done(it) })
        } ?: return false
        _battery.value = when {
            b.isPercent -> "${b.batteryPercent}%"
            else -> "${b.batteryLevel}/4"
        }
        val percent = if (b.isPercent) b.batteryPercent else b.batteryLevel * 25
        PhoneAlerts.checkLowBattery(appContext, percent)
        return true
    }

    private suspend fun readSteps() {
        val s = call<com.veepoo.protocol.model.datas.SportData>("Pasos") { done ->
            vp.readSportStep(writeResponse, ISportDataListener { done(it) })
        } ?: return
        val now = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        _activity.value = Actividad(s.step, s.dis, s.kcal, now)
    }

    /** Lee sueno y datos de cada media hora (pulso, pasos) y los guarda en el historial. */
    fun syncHistory() {
        if (_syncProgress.value != null) return
        scope.launch {
            _syncProgress.value = "Leyendo sueño…"
            val nights = readSleep()
            nights.forEach { HistoryStore.saveSleep(it) }
            _syncProgress.value = "Leyendo pulso y pasos…"
            val halfHours = readHalfHours()
            halfHours.forEach { (date, items) -> HistoryStore.saveHalfHours(date, items) }
            log("Historial: ${nights.size} noches, ${halfHours.size} días de pulso/pasos")
            _syncProgress.value = null
            _historyVersion.value++
        }
    }

    private suspend fun readSleep(): List<SleepNight> {
        val nights = mutableListOf<SleepNight>()
        call<Unit>("Sueño", timeoutMs = 90_000) { done ->
            vp.readSleepData(writeResponse, object : ISleepDataListener {
                override fun onSleepDataChange(day: String?, data: SleepData?) {
                    if (data == null) return
                    val date = data.sleepUp?.ymd() ?: day ?: return
                    nights += SleepNight(
                        date = date,
                        sleepDown = data.sleepDown.hhmm(),
                        sleepUp = data.sleepUp.hhmm(),
                        totalMin = data.allSleepTime,
                        deepMin = data.deepSleepTime,
                        lightMin = data.lowSleepTime,
                        wakeCount = data.wakeCount,
                        quality = data.sleepQulity,
                    )
                }

                override fun onSleepProgress(progress: Float) {
                    _syncProgress.value = "Leyendo sueño… ${(progress * 100).toInt()}%"
                }

                override fun onSleepProgressDetail(day: String?, packageNumber: Int) {}
                override fun onReadSleepComplete() = done(Unit)
            }, _info.value.watchDays)
        }
        return nights
    }

    private suspend fun readHalfHours(): Map<String, List<HalfHour>> {
        val byDate = mutableMapOf<String, List<HalfHour>>()

        fun collect(data: OriginHalfHourData?) {
            if (data == null) return
            val rates = data.halfHourRateDatas.orEmpty()
            val sports = data.halfHourSportDatas.orEmpty()
            val times = (rates.map { it.time.hhmm() } + sports.map { it.time.hhmm() }).toSortedSet()
            val items = times.map { t ->
                HalfHour(
                    time = t,
                    bpm = rates.firstOrNull { it.time.hhmm() == t }?.rateValue ?: 0,
                    steps = sports.firstOrNull { it.time.hhmm() == t }?.stepValue ?: 0,
                )
            }
            val date = data.date ?: rates.firstOrNull()?.date ?: today()
            byDate[date] = items
        }

        call<Unit>("Pulso y pasos", timeoutMs = 180_000) { done ->
            // Implementa ambas versiones del protocolo: el SDK usa la que soporte el reloj.
            val listener = object : IOriginDataListener, IOriginData3Listener {
                override fun onOringinFiveMinuteDataChange(data: OriginData?) {}
                override fun onOringinHalfHourDataChange(data: OriginHalfHourData?) = collect(data)
                override fun onOriginFiveMinuteListDataChange(list: MutableList<OriginData3>?) {}
                override fun onOriginHalfHourDataChange(data: OriginHalfHourData?) = collect(data)
                override fun onOriginHRVOriginListDataChange(list: MutableList<HRVOriginData>?) {}
                override fun onOriginSpo2OriginListDataChange(list: MutableList<Spo2hOriginData>?) {}
                override fun onReadOriginProgressDetail(day: Int, date: String?, all: Int, current: Int) {}
                override fun onReadOriginProgress(progress: Float) {
                    _syncProgress.value = "Leyendo pulso y pasos… ${(progress * 100).toInt()}%"
                }

                override fun onReadOriginComplete() = done(Unit)
                override fun onReadTimeout(day: Int) {
                    log("Tiempo agotado leyendo el día $day")
                    done(Unit)
                }
            }
            vp.readOriginData(writeResponse, listener, _info.value.watchDays)
        }
        return byDate
    }

    // ------------------------------------------------------------------ mediciones en vivo

    fun startMeasure(m: Measure) {
        if (!isConnected) return
        stopMeasure()
        scope.launch {
            mutex.withLock {
                _live.value = LiveReading(m, "", "Coloca bien el reloj y no te muevas…")
                when (m) {
                    Measure.PULSO -> vp.startDetectHeart(writeResponse, IHeartDataListener { d ->
                        val st = d.heartStatus
                        _live.value = when {
                            st == EHeartStatus.STATE_HEART_WEAR_ERROR -> _live.value.copy(status = "Ajusta el reloj a la muñeca")
                            st == EHeartStatus.STATE_LOW_BATTERY -> _live.value.copy(status = "Batería baja")
                            st == EHeartStatus.STATE_HEART_BUSY -> _live.value.copy(status = "El reloj está ocupado")
                            d.data > 0 -> _live.value.copy(value = "${d.data} lpm", status = "Midiendo…")
                            else -> _live.value
                        }
                    })

                    Measure.OXIGENO -> vp.startDetectSPO2H(writeResponse, ISpo2hDataListener { d ->
                        val v = d.value
                        _live.value = _live.value.copy(
                            value = if (v > 0) "$v %" else _live.value.value,
                            progress = d.checkingProgress,
                            status = if (d.isChecking) "Calibrando… ${d.checkingProgress}%" else "Midiendo…",
                        )
                    })

                    Measure.PRESION -> vp.startDetectBP(writeResponse, IBPDetectDataListener { d ->
                        val done = d.progress >= 100 && d.highPressure > 0
                        _live.value = _live.value.copy(
                            value = if (d.highPressure > 0) "${d.highPressure}/${d.lowPressure} mmHg" else _live.value.value,
                            progress = d.progress,
                            status = if (done) "Listo" else "Midiendo… ${d.progress}%",
                        )
                        if (done) stopMeasure(keepValue = true)
                    }, EBPDetectModel.DETECT_MODEL_PUBLIC)
                }
            }
        }
        // Parada automatica para no gastar bateria
        measureJob = scope.launch {
            delay(if (m == Measure.PRESION) 90_000 else 60_000)
            stopMeasure(keepValue = true)
        }
    }

    fun stopMeasure(keepValue: Boolean = false) {
        val current = _live.value
        val m = current.measure ?: return
        measureJob?.cancel()
        when (m) {
            Measure.PULSO -> vp.stopDetectHeart(writeResponse)
            Measure.OXIGENO -> vp.stopDetectSPO2H(writeResponse, ISpo2hDataListener { })
            Measure.PRESION -> vp.stopDetectBP(writeResponse, EBPDetectModel.DETECT_MODEL_PUBLIC)
        }
        _live.value = if (keepValue && current.value.isNotEmpty()) {
            LiveReading(null, current.value, "Última medición de ${m.label.lowercase()}")
        } else {
            LiveReading()
        }
    }

    // ------------------------------------------------------------------ buscar reloj

    fun findWatch() {
        if (!isConnected) return
        vp.startFindDeviceByPhone(writeResponse, object : IFindDevicelistener {
            override fun unSupportFindDeviceByPhone() = log("Este reloj no admite 'buscar reloj'")
            override fun findedDevice() = log("Reloj encontrado")
            override fun unFindDevice() = log("No se encontró el reloj")
            override fun findingDevice() = log("El reloj está vibrando…")
        })
        scope.launch {
            delay(15_000)
            vp.stopFindDeviceByPhone(writeResponse, object : IFindDevicelistener {
                override fun unSupportFindDeviceByPhone() {}
                override fun findedDevice() {}
                override fun unFindDevice() {}
                override fun findingDevice() {}
            })
        }
    }

    // ------------------------------------------------------------------ notificaciones

    /** Envia una notificacion al reloj. Devuelve true si se entrego al reloj. */
    suspend fun sendToWatch(content: ContentSetting): Boolean {
        val code = call<Int>("Aviso", timeoutMs = 5_000) { done ->
            vp.sendSocialMsgContent(IBleWriteResponse { done(it) }, content)
        }
        val ok = code == Code.REQUEST_SUCCESS
        if (ok) _forwardedCount.value++
        return ok
    }

    fun sendTextAsync(title: String, text: String, type: ESocailMsg = ESocailMsg.OTHER) {
        scope.launch {
            val ok = sendToWatch(ContentSocailSetting(type, title, text))
            log(if (ok) "Mensaje enviado al reloj" else "No se pudo enviar el mensaje")
        }
    }

    fun forwardNotification(type: ESocailMsg, title: String, text: String) {
        scope.launch {
            val content: ContentSetting = when (type) {
                ESocailMsg.PHONE -> ContentPhoneSetting(ESocailMsg.PHONE, title, "")
                ESocailMsg.SMS -> ContentSmsSetting(ESocailMsg.SMS, title, "", text)
                else -> ContentSocailSetting(type, title, text)
            }
            val ok = sendToWatch(content)
            if (!ok) log("No se pudo reenviar: $title")
        }
    }

    /** Activa en el reloj todos los tipos de aviso que soporte (llamadas, SMS, WhatsApp, otros…). */
    fun enableAllWatchNotifications() {
        scope.launch {
            val data = socialMsgData ?: vp.functionSocailMsgData ?: call<FunctionSocailMsgData>("Avisos") { done ->
                vp.readSocialMsg(writeResponse, object : ISocialMsgDataListener {
                    override fun onSocialMsgSupportDataChange(d: FunctionSocailMsgData) = done(d)
                    override fun onSocialMsgSupportDataChange2(d: FunctionSocailMsgData) = done(d)
                })
            }
            if (data == null) {
                log("No se pudo leer la configuración de avisos")
                return@launch
            }
            // FunctionSocailMsgData tiene un par get/set por cada app; se recorren por reflexion
            // para no depender de la lista exacta de apps de cada version del SDK.
            var opened = 0
            data.javaClass.methods
                .filter { it.name.startsWith("set") && it.parameterTypes.contentEquals(arrayOf(EFunctionStatus::class.java)) }
                .forEach { setter ->
                    val getter = data.javaClass.methods.firstOrNull {
                        it.name == "get" + setter.name.removePrefix("set") && it.parameterTypes.isEmpty()
                    } ?: return@forEach
                    val current = runCatching { getter.invoke(data) as? EFunctionStatus }.getOrNull()
                    if (current != null && current.isHaveFunction && current != EFunctionStatus.SUPPORT_OPEN) {
                        runCatching { setter.invoke(data, EFunctionStatus.SUPPORT_OPEN); opened++ }
                    }
                }
            val r = call<FunctionSocailMsgData>("Activar avisos") { done ->
                vp.settingSocialMsg(writeResponse, object : ISocialMsgDataListener {
                    override fun onSocialMsgSupportDataChange(d: FunctionSocailMsgData) = done(d)
                    override fun onSocialMsgSupportDataChange2(d: FunctionSocailMsgData) = done(d)
                }, data)
            }
            if (r != null) socialMsgData = r
            log("Avisos del reloj activados ($opened cambiados)")
        }
    }

    // ------------------------------------------------------------------ ajustes

    suspend fun syncPersonInfo(): Boolean {
        val info = PersonInfoData(
            if (Prefs.isMan) ESex.MAN else ESex.WOMEN,
            Prefs.heightCm, Prefs.weightKg, Prefs.age, Prefs.stepGoal, Prefs.sleepGoalMin,
        )
        val r = call<Any>("Perfil") { done ->
            vp.syncPersonInfo(writeResponse, IPersonInfoDataListener { done(it) }, info)
        }
        return r != null
    }

    fun syncPersonInfoAsync() {
        scope.launch { log(if (syncPersonInfo()) "Perfil enviado al reloj" else "No se pudo enviar el perfil") }
    }

    fun setSpanish() {
        scope.launch {
            val r = call<Any>("Idioma") { done ->
                vp.settingDeviceLanguage(writeResponse, ILanguageDataListener { done(it) }, ELanguage.SPANISH)
            }
            log(if (r != null) "Reloj en español" else "No se pudo cambiar el idioma")
        }
    }

    fun setWristRaise(enabled: Boolean) {
        scope.launch {
            val r = call<Any>("Girar muñeca") { done ->
                vp.settingNightTurnWriste(writeResponse, INightTurnWristeDataListener { done(it) }, enabled)
            }
            log(if (r != null) "Girar muñeca: ${if (enabled) "activado" else "desactivado"}" else "No se pudo cambiar 'girar muñeca'")
        }
    }

    fun setSedentary(enabled: Boolean, startHour: Int, endHour: Int, minutes: Int) {
        scope.launch {
            val setting = LongSeatSetting(startHour, 0, endHour, 0, minutes, enabled)
            val r = call<Any>("Sedentarismo") { done ->
                vp.settingLongSeat(writeResponse, setting, ILongSeatDataListener { done(it) })
            }
            log(if (r != null) "Aviso de sedentarismo guardado" else "No se pudo guardar el aviso de sedentarismo")
        }
    }

    fun setHeartAlarm(enabled: Boolean, high: Int, low: Int) {
        scope.launch {
            val r = call<Any>("Alarma de pulso") { done ->
                vp.settingHeartWarning(writeResponse, IHeartWaringDataListener { done(it) }, HeartWaringSetting(high, low, enabled))
            }
            log(if (r != null) "Alarma de pulso guardada" else "No se pudo guardar la alarma de pulso")
        }
    }

    // ------------------------------------------------------------------ musica

    private val musicListener = object : IMusicControlListener {
        override fun nextMusic() = MediaBridge.next(appContext)
        override fun previousMusic() = MediaBridge.previous(appContext)
        override fun pauseAndPlayMusic() = MediaBridge.playPause(appContext)
        override fun pauseMusic() = MediaBridge.pause(appContext)
        override fun playMusic() = MediaBridge.play(appContext)
        override fun voiceUp() = MediaBridge.volumeUp(appContext)
        override fun voiceDown() = MediaBridge.volumeDown(appContext)
        override fun oprateMusicSuccess() {}
        override fun oprateMusicFail() {}
    }

    private var lastMusicKey = ""

    /** Muestra en el reloj la cancion que suena en el telefono. */
    fun sendMusicInfo(artist: String, title: String, album: String, volumePercent: Int, playing: Boolean) {
        if (!isConnected) return
        val key = "$artist|$title|$playing|$volumePercent"
        if (key == lastMusicKey) return
        lastMusicKey = key
        scope.launch {
            mutex.withLock {
                if (!isConnected || _live.value.measure != null) return@withLock
                runCatching {
                    vp.settingMusicData(
                        writeResponse,
                        MusicData(artist.take(30), title.take(40), album.take(30), volumePercent.coerceIn(0, 100), if (playing) 1 else 2),
                        musicListener,
                    )
                }
                delay(200)
            }
        }
    }

    // ------------------------------------------------------------------ alarmas

    private var alarm2Raw: List<Alarm2Setting> = emptyList()

    private fun Alarm2Setting.toWatchAlarm() = WatchAlarm(
        id = alarmId,
        hour = alarmHour,
        minute = alarmMinute,
        // El SDK guarda el patron con el lunes a la derecha; la app lo usa con el lunes a la izquierda
        repeat = (repeatStatus ?: "0000000").padStart(7, '0').takeLast(7).reversed(),
        enabled = isOpen(),
    )

    private fun onAlarm2(d: AlarmData2?): List<WatchAlarm>? {
        val list = d?.alarm2SettingList ?: return null
        alarm2Raw = list
        return list.sortedBy { it.alarmHour * 60 + it.alarmMinute }.map { it.toWatchAlarm() }
    }

    /** Lee las alarmas del reloj (null si no contesta). */
    suspend fun readAlarms(): List<WatchAlarm>? {
        if (supportsAlarm2) {
            return call<List<WatchAlarm>>("Alarmas") { done ->
                vp.readAlarm2(writeResponse, IAlarm2DataListListener { d -> onAlarm2(d)?.let(done) })
            }
        }
        return call<List<WatchAlarm>>("Alarmas") { done ->
            vp.readAlarm(writeResponse, IAlarmDataListener { d: AlarmData ->
                done(d.alarmSettingList.orEmpty().mapIndexed { i, a -> WatchAlarm(i, a.hour, a.minute, "1111111", a.isOpen) })
            })
        }
    }

    private fun unRepeatDateFor(a: WatchAlarm): String {
        if (a.repeat.contains('1')) return "0000-00-00"
        val cal = java.util.Calendar.getInstance()
        val now = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        if (a.hour * 60 + a.minute <= now) cal.add(java.util.Calendar.DAY_OF_MONTH, 1)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }

    /** Crea o modifica una alarma (id < 0 = nueva). Devuelve la lista actualizada. */
    suspend fun saveAlarm(a: WatchAlarm, current: List<WatchAlarm>): List<WatchAlarm>? {
        if (supportsAlarm2) {
            val sdkRepeat = a.repeat.reversed()
            val existing = alarm2Raw.firstOrNull { it.alarmId == a.id }
            return call<List<WatchAlarm>>("Guardar alarma") { done ->
                val l = IAlarm2DataListListener { d -> onAlarm2(d)?.let(done) }
                if (a.id < 0 || existing == null) {
                    vp.addAlarm2(writeResponse, l, Alarm2Setting(a.hour, a.minute, sdkRepeat, 0, unRepeatDateFor(a), a.enabled))
                } else {
                    existing.alarmHour = a.hour
                    existing.alarmMinute = a.minute
                    existing.repeatStatus = sdkRepeat
                    existing.unRepeatDate = unRepeatDateFor(a)
                    existing.setOpen(a.enabled)
                    vp.modifyAlarm2(writeResponse, l, existing)
                }
            }
        }
        // Relojes antiguos: 3 alarmas diarias fijas
        val list = current.toMutableList()
        val i = list.indexOfFirst { it.id == a.id }
        if (i >= 0) list[i] = a else if (list.size < 3) list += a.copy(id = list.size) else return null
        return writeSimpleAlarms(list)
    }

    suspend fun deleteAlarm(a: WatchAlarm, current: List<WatchAlarm>): List<WatchAlarm>? {
        if (supportsAlarm2) {
            val existing = alarm2Raw.firstOrNull { it.alarmId == a.id } ?: return null
            return call<List<WatchAlarm>>("Borrar alarma") { done ->
                vp.deleteAlarm2(writeResponse, IAlarm2DataListListener { d -> onAlarm2(d)?.let(done) }, existing)
            }
        }
        return writeSimpleAlarms(current.filterNot { it.id == a.id }.mapIndexed { i, x -> x.copy(id = i) })
    }

    private suspend fun writeSimpleAlarms(list: List<WatchAlarm>): List<WatchAlarm>? {
        val padded = list.map { AlarmSetting(it.hour, it.minute, it.enabled) } +
            List((3 - list.size).coerceAtLeast(0)) { AlarmSetting(0, 0, false) }
        val r = call<AlarmData>("Guardar alarmas") { done ->
            vp.settingAlarm(writeResponse, IAlarmDataListener { done(it) }, padded)
        }
        return if (r != null) list else null
    }

    // ------------------------------------------------------------------ clima

    /** Envia el pronostico al reloj. Devuelve true si el reloj lo acepto. */
    suspend fun sendWeather(data: WeatherData): Boolean {
        if (!isConnected) return false
        // Activa el clima en el reloj (en grados C) y despues manda los datos
        call<Any>("Activar clima", timeoutMs = 5_000) { done ->
            vp.settingWeatherStatusInfo(writeResponse, WeatherStatusSetting(0, true, EWeatherType.C), IWeatherStatusDataListener { done(it ?: Unit) })
        }
        val r = call<Any>("Clima", timeoutMs = 10_000) { done ->
            vp.settingWeatherData(writeResponse, data, IWeatherStatusDataListener { done(it ?: Unit) })
        }
        log(if (r != null) "Clima enviado al reloj (${data.cityName})" else "El reloj no aceptó el clima")
        return r != null
    }

    // ------------------------------------------------------------------ pantalla

    fun setScreenOnTime(seconds: Int) {
        scope.launch {
            val r = SdkForce.forcing(SdkForce.SCREEN_TIME) {
                call<Any>("Tiempo de pantalla") { done ->
                    vp.setScreenLightTime(writeResponse, IScreenLightTimeListener { done(it ?: Unit) }, seconds)
                }
            }
            log(if (r != null) "Pantalla encendida $seconds s" else "Este reloj no permite cambiar el tiempo de pantalla")
        }
    }

    /** Brillo actual del reloj, o null si no lo permite. */
    suspend fun readBrightness(): WatchBrightness? {
        val d = SdkForce.forcing(SdkForce.SCREEN_LIGHT) {
            call<ScreenLightData>("Leer brillo") { done ->
                vp.readScreenLight(writeResponse, IScreenLightListener { done(it) })
            }
        } ?: return null
        val s = d.screenSetting ?: return null
        if (d.status == EScreenLight.READ_FAIL) return null
        return WatchBrightness.from(s).also { brightness = it; log("Brillo del reloj: $s") }
    }

    /** Cambia el brillo. day = resto del día, night = franja nocturna. */
    suspend fun setBrightness(b: WatchBrightness): Boolean {
        val setting = if (b.auto == 0) {
            ScreenSetting(b.nightFromH, b.nightFromM, b.nightToH, b.nightToM, b.night, b.day)
        } else {
            ScreenSetting(b.nightFromH, b.nightFromM, b.nightToH, b.nightToM, b.night, b.day, if (b.autoOn) 1 else 2)
        }
        val d = SdkForce.forcing(SdkForce.SCREEN_LIGHT) {
            call<ScreenLightData>("Brillo") { done ->
                vp.settingScreenLight(writeResponse, IScreenLightListener { done(it) }, setting)
            }
        }
        val ok = d != null && d.status != EScreenLight.SETTING_FAIL
        if (ok) brightness = b
        log(if (ok) "Brillo: día ${b.day}/${b.max}, noche ${b.night}/${b.max}${if (b.autoOn) " (automático)" else ""}" else "El reloj no aceptó el brillo")
        return ok
    }

    @Volatile var brightness: WatchBrightness? = null
        private set

    /**
     * Deja el reloj configurado de una vez: perfil, espanol, girar muneca, sedentarismo,
     * alarma de pulso y todos los tipos de aviso. Devuelve cuantos ajustes acepto el reloj.
     */
    suspend fun autoConfigure(): Int {
        if (!isConnected) return 0
        var ok = 0
        if (syncPersonInfo()) ok++
        if (call<Any>("Idioma") { done -> vp.settingDeviceLanguage(writeResponse, ILanguageDataListener { done(it) }, ELanguage.SPANISH) } != null) ok++
        if (call<Any>("Girar muñeca") { done -> vp.settingNightTurnWriste(writeResponse, INightTurnWristeDataListener { done(it) }, true) } != null) ok++
        if (call<Any>("Sedentarismo") { done ->
                vp.settingLongSeat(writeResponse, LongSeatSetting(9, 0, 18, 0, 60, true), ILongSeatDataListener { done(it) })
            } != null
        ) ok++
        if (call<Any>("Alarma de pulso") { done ->
                vp.settingHeartWarning(writeResponse, IHeartWaringDataListener { done(it) }, HeartWaringSetting(120, 45, true))
            } != null
        ) ok++
        // Interruptores internos recomendados
        val recommended = setOf("AutoHeartDetect", "DisconnectRemind", "MessageScreenLight", "MusicControl", "FindPhoneUi", "AutoHrv", "LowSpo2hRemain", "Ppg")
        readSwitches()?.filter { it.key in recommended && !it.on }?.forEach { setSwitch(it.key, true) }
        enableAllWatchNotifications()
        log("Configuración automática del reloj: $ok de 5 ajustes aceptados")
        return ok
    }

    // ------------------------------------------------------------------ vibracion y esfera

    /** Intensidad de vibracion del reloj: 0 debil, 1 media, 2 fuerte. */
    suspend fun setVibration(level: Int): Boolean {
        val e = when (level) {
            0 -> EMotorLevel.WEAK
            1 -> EMotorLevel.MEDIUM
            else -> EMotorLevel.STRONG
        }
        val r = call<MotorLevelData>("Vibración") { done ->
            vp.setMotorLevel(e, writeResponse, object : IMotorOperateListener {
                override fun onMotorLevelRead(d: MotorLevelData) {}
                override fun onMotorLevelSetting(d: MotorLevelData) = done(d)
                override fun onMotorLevelReport(d: MotorLevelData) {}
            })
        }
        val ok = r != null && r.isSuccess
        log(if (ok) "Vibración del reloj: ${listOf("suave", "media", "fuerte")[level.coerceIn(0, 2)]}" else "Este reloj no permite cambiar la vibración")
        if (ok) Prefs.motorLevel = level
        return ok
    }

    /** Lee cual de las esferas de fabrica esta puesta. */
    suspend fun readWatchFace(): Int? {
        val d = call<com.veepoo.protocol.model.datas.ScreenStyleData>("Esfera") { done ->
            vp.readScreenStyle(writeResponse, IScreenStyleListener { done(it) })
        } ?: return null
        _info.value = _info.value.copy(currentFace = d.screenIndex)
        return d.screenIndex
    }

    /** Cambia la esfera del reloj (las que trae de fabrica). */
    suspend fun setWatchFace(index: Int): Boolean {
        val d = call<com.veepoo.protocol.model.datas.ScreenStyleData>("Esfera") { done ->
            vp.settingScreenStyle(writeResponse, IScreenStyleListener { done(it) }, index, EUIFromType.DEFAULT)
        }
        val ok = d != null && d.status == com.veepoo.protocol.model.enums.EScreenStyle.SETTING_SUCCESS
        log(if (ok) "Esfera ${index + 1} puesta" else "No se pudo cambiar la esfera")
        if (ok) {
            Prefs.watchFace = index
            _info.value = _info.value.copy(currentFace = index)
        }
        return ok
    }

    // ------------------------------------------------------------------ funciones del reloj

    /** Lista (por reflexion, valida para cualquier version del SDK) de las funciones que tiene el reloj. */
    private fun supportedFeatures(f: FunctionDeviceSupportData): List<String> =
        f.javaClass.methods
            .filter { it.name.startsWith("get") && it.parameterTypes.isEmpty() && it.returnType == EFunctionStatus::class.java }
            .mapNotNull { m ->
                val st = runCatching { m.invoke(f) as? EFunctionStatus }.getOrNull()
                if (st != null && st.isHaveFunction) m.name.removePrefix("get") else null
            }
            .sorted()

    private fun switchesOf(d: com.veepoo.protocol.model.settings.CustomSettingData): List<WatchSwitch> =
        d.javaClass.methods
            .filter { it.name.startsWith("get") && it.parameterTypes.isEmpty() && it.returnType == EFunctionStatus::class.java }
            .mapNotNull { m ->
                val st = runCatching { m.invoke(d) as? EFunctionStatus }.getOrNull() ?: return@mapNotNull null
                if (!st.isHaveFunction) return@mapNotNull null
                val key = m.name.removePrefix("get")
                WatchSwitch(key, WatchLabels.switchLabel(key), st == EFunctionStatus.SUPPORT_OPEN)
            }
            .sortedBy { it.label }

    /** Lee los interruptores internos del reloj. */
    suspend fun readSwitches(): List<WatchSwitch>? {
        val d = call<com.veepoo.protocol.model.settings.CustomSettingData>("Funciones") { done ->
            vp.readCustomSetting(writeResponse, ICustomSettingDataListener { done(it) })
        } ?: customSettingData ?: return null
        customSettingData = d
        return switchesOf(d)
    }

    /** Enciende o apaga un interruptor interno del reloj. Devuelve la lista actualizada. */
    suspend fun setSwitch(key: String, on: Boolean): List<WatchSwitch>? {
        val d = customSettingData ?: run { readSwitches(); customSettingData } ?: return null
        val setter = d.javaClass.methods.firstOrNull {
            it.name == "set$key" && it.parameterTypes.contentEquals(arrayOf(EFunctionStatus::class.java))
        } ?: return null
        setter.invoke(d, if (on) EFunctionStatus.SUPPORT_OPEN else EFunctionStatus.SUPPORT_CLOSE)
        val r = call<com.veepoo.protocol.model.settings.CustomSettingData>("Cambiar función") { done ->
            vp.changeCustomSetting(writeResponse, ICustomSettingDataListener { done(it) }, com.veepoo.protocol.model.settings.CustomSetting(d))
        }
        log(if (r != null) "${WatchLabels.switchLabel(key)}: ${if (on) "activado" else "desactivado"}" else "El reloj no aceptó el cambio")
        if (r != null) customSettingData = r
        return (r ?: d).let { switchesOf(it) }
    }

    // ------------------------------------------------------------------ contactos (llamadas desde el reloj)

    private fun contactListener(done: (List<WatchContact>?) -> Unit, readAfter: Boolean): com.veepoo.protocol.listener.data.IContactOptListener = object : com.veepoo.protocol.listener.data.IContactOptListener {
        override fun onContactOptSuccess(opt: com.veepoo.protocol.model.enums.EContactOpt, crc: Int) {
            if (readAfter) vp.readContact(-1, contactListener(done, false), writeResponse) else done(null)
        }
        override fun onContactOptFailed(opt: com.veepoo.protocol.model.enums.EContactOpt) = done(null)
        override fun onContactReadSuccess(list: List<com.veepoo.protocol.model.datas.Contact>) {
            lastContacts = list.toList()
            done(list.map { WatchContact(it.contactID, it.name.orEmpty(), it.phoneNumber.orEmpty()) })
        }
        override fun onContactReadASSameCRC() = done(lastContacts.map { WatchContact(it.contactID, it.name.orEmpty(), it.phoneNumber.orEmpty()) })
        override fun onContactReadFailed() = done(null)
    }

    private var lastContacts: List<com.veepoo.protocol.model.datas.Contact> = emptyList()

    suspend fun readContacts(): List<WatchContact>? =
        call<List<WatchContact>?>("Contactos", timeoutMs = 15_000) { done -> vp.readContact(-1, contactListener(done, false), writeResponse) }

    suspend fun addContact(name: String, number: String): List<WatchContact>? {
        val id = (lastContacts.maxOfOrNull { it.contactID } ?: 0) + 1
        val c = com.veepoo.protocol.model.datas.Contact(id, name.take(20), number.filter { it.isDigit() || it == '+' }.take(20), false, false)
        return call<List<WatchContact>?>("Añadir contacto", timeoutMs = 15_000) { done -> vp.addContact(c, contactListener(done, true), writeResponse) }
    }

    suspend fun deleteContact(id: Int): List<WatchContact>? {
        val c = lastContacts.firstOrNull { it.contactID == id } ?: return null
        return call<List<WatchContact>?>("Borrar contacto", timeoutMs = 15_000) { done -> vp.deleteContact(c, contactListener(done, true), writeResponse) }
    }

    // ------------------------------------------------------------------ audio de llamadas (Bluetooth clasico)

    /** Estado del Bluetooth de llamadas del reloj (los relojes con llamadas usan un segundo Bluetooth para el audio). */
    suspend fun readCallAudio(): String? {
        val info = call<com.veepoo.protocol.model.datas.BTInfo?>("Audio de llamadas") { done ->
            vp.readBTInfo(writeResponse, object : com.veepoo.protocol.listener.data.IDeviceBTInfoListener {
                override fun onDeviceBTFunctionNotSupport() = done(null)
                override fun onDeviceBTInfoSettingSuccess(i: com.veepoo.protocol.model.datas.BTInfo) {}
                override fun onDeviceBTInfoSettingFailed() {}
                override fun onDeviceBTInfoReadSuccess(i: com.veepoo.protocol.model.datas.BTInfo) = done(i)
                override fun onDeviceBTInfoReadFailed() = done(null)
                override fun onDeviceBTInfoReport(i: com.veepoo.protocol.model.datas.BTInfo) {}
            })
        } ?: return null
        return when {
            !info.isBTOpen -> "El Bluetooth de llamadas del reloj está apagado"
            info.isHavePairInfo -> "Emparejado para llamadas ✓"
            else -> "Aún no emparejado para llamadas"
        }
    }

    /** Empareja el Bluetooth de llamadas del reloj con el telefono (Android pedira confirmar). */
    fun connectCallAudio(onState: (String) -> Unit) {
        val mac = Prefs.mac ?: return
        runCatching {
            vp.connectBT(mac, object : com.veepoo.protocol.listener.data.IDeviceBTConnectionListener {
                override fun onDeviceBTConnecting() = onState("Conectando… acepta el emparejamiento si Android lo pide")
                override fun onDeviceBTConnected() = onState("Audio de llamadas conectado ✓")
                override fun onDeviceBTDisconnected() = onState("Audio de llamadas desconectado")
                override fun onDeviceBTConnectTimeout() = onState("No respondió. Empareja \"${Prefs.deviceName}\" en Ajustes → Bluetooth")
            })
        }.onFailure { onState("Este reloj no tiene llamadas por Bluetooth") }
    }

    // ------------------------------------------------------------------ recordatorios de salud

    private fun remindLabel(t: com.veepoo.protocol.model.enums.HealthRemindType) = when (t.name) {
        "SEDENTARY" -> "🪑 Levantarte y moverte"
        "DRINK_WATER" -> "💧 Beber agua"
        "OVERLOOK" -> "👀 Descansar la vista"
        "SPORTS" -> "🏃 Hacer ejercicio"
        "TAKE_MEDICINE" -> "💊 Tomar la medicina"
        "READING" -> "📖 Leer"
        "GOING_OUT" -> "🚶 Salir a caminar"
        "WASH" -> "🧼 Lavarte las manos"
        else -> t.name
    }

    private fun com.veepoo.protocol.model.datas.HealthRemind.toReminder() = WatchReminder(
        remindType, remindLabel(remindType),
        startTime.hour, startTime.minute, endTime.hour, endTime.minute, interval, status,
    )

    /** Lee todos los recordatorios de salud del reloj. */
    suspend fun readReminders(): List<WatchReminder>? {
        val found = mutableListOf<com.veepoo.protocol.model.datas.HealthRemind>()
        val ok = call<Boolean>("Recordatorios", timeoutMs = 15_000) { done ->
            vp.readHealthRemind(com.veepoo.protocol.model.enums.HealthRemindType.ALL, object : com.veepoo.protocol.listener.IHealthRemindListener {
                override fun functionNotSupport() = done(false)
                override fun onHealthRemindRead(r: com.veepoo.protocol.model.datas.HealthRemind) { found += r }
                override fun onHealthRemindReadingComplete() = done(true)
                override fun onHealthRemindReadFailed() = done(found.isNotEmpty())
                override fun onHealthRemindReport(r: com.veepoo.protocol.model.datas.HealthRemind) {}
                override fun onHealthRemindReportFailed() {}
                override fun onHealthRemindSettingSuccess(r: com.veepoo.protocol.model.datas.HealthRemind) {}
                override fun onHealthRemindSettingFailed(t: com.veepoo.protocol.model.enums.HealthRemindType) {}
            }, writeResponse)
        }
        if (ok == null && found.isEmpty()) return null
        return found.filter { it.remindType.name != "ALL" }.distinctBy { it.remindType }.map { it.toReminder() }
    }

    suspend fun saveReminder(r: WatchReminder): Boolean {
        val hr = com.veepoo.protocol.model.datas.HealthRemind(
            r.type, TimeData(r.fromH, r.fromM), TimeData(r.toH, r.toM), r.interval.coerceIn(15, 240), r.enabled,
        )
        val ok = call<Boolean>("Guardar recordatorio") { done ->
            vp.settingHealthRemind(hr, object : com.veepoo.protocol.listener.IHealthRemindListener {
                override fun functionNotSupport() = done(false)
                override fun onHealthRemindRead(x: com.veepoo.protocol.model.datas.HealthRemind) {}
                override fun onHealthRemindReadingComplete() {}
                override fun onHealthRemindReadFailed() {}
                override fun onHealthRemindReport(x: com.veepoo.protocol.model.datas.HealthRemind) {}
                override fun onHealthRemindReportFailed() {}
                override fun onHealthRemindSettingSuccess(x: com.veepoo.protocol.model.datas.HealthRemind) = done(true)
                override fun onHealthRemindSettingFailed(t: com.veepoo.protocol.model.enums.HealthRemindType) = done(false)
            }, writeResponse)
        } == true
        log(if (ok) "Recordatorio guardado: ${r.label}" else "El reloj no aceptó el recordatorio ${r.label}")
        return ok
    }

    // ------------------------------------------------------------------ alarmas con texto

    private var textAlarmRaw: List<com.veepoo.protocol.model.settings.TextAlarm2Setting> = emptyList()

    private fun onTextAlarms(d: com.veepoo.protocol.model.datas.TextAlarmData?): List<WatchAlarm>? {
        val list = d?.textAlarm2SettingList ?: return null
        textAlarmRaw = list
        return list.sortedBy { it.alarmHour * 60 + it.alarmMinute }.map {
            WatchAlarm(
                it.alarmId, it.alarmHour, it.alarmMinute,
                (it.repeatStatus ?: "0000000").padStart(7, '0').takeLast(7).reversed(),
                it.isOpen(), it.content.orEmpty(),
            )
        }
    }

    private fun textListener(done: (List<WatchAlarm>) -> Unit): com.veepoo.protocol.listener.data.ITextAlarmDataListener =
        object : com.veepoo.protocol.listener.data.ITextAlarmDataListener {
            override fun onAlarmDataChangeListListener(d: com.veepoo.protocol.model.datas.TextAlarmData?) {
                onTextAlarms(d)?.let(done)
            }
        }

    suspend fun readTextAlarms(): List<WatchAlarm>? =
        call<List<WatchAlarm>>("Alarmas con texto") { done -> vp.readTextAlarm(writeResponse, textListener(done)) }

    suspend fun saveTextAlarm(a: WatchAlarm): List<WatchAlarm>? {
        val existing = textAlarmRaw.firstOrNull { it.alarmId == a.id && a.id >= 0 }
        val t = existing ?: com.veepoo.protocol.model.settings.TextAlarm2Setting()
        t.alarmHour = a.hour
        t.alarmMinute = a.minute
        t.repeatStatus = a.repeat.reversed()
        t.unRepeatDate = unRepeatDateFor(a)
        t.scene = 0
        t.setOpen(a.enabled)
        t.content = a.label.take(30)
        return call<List<WatchAlarm>>("Guardar alarma con texto") { done ->
            if (existing == null) vp.addTextAlarm(writeResponse, textListener(done), t)
            else vp.modifyTextAlarm(writeResponse, textListener(done), t)
        }
    }

    suspend fun deleteTextAlarm(a: WatchAlarm): List<WatchAlarm>? {
        val existing = textAlarmRaw.firstOrNull { it.alarmId == a.id } ?: return null
        return call<List<WatchAlarm>>("Borrar alarma con texto") { done -> vp.deleteTextAlarm(writeResponse, textListener(done), existing) }
    }

    /** Sincroniza el historial y espera a que termine (para las tareas automaticas). */
    suspend fun syncHistoryNow(): Boolean {
        if (!isConnected || _syncProgress.value != null) return false
        _syncProgress.value = "Sincronizando…"
        return try {
            val nights = readSleep()
            nights.forEach { HistoryStore.saveSleep(it) }
            val halfHours = readHalfHours()
            halfHours.forEach { (date, items) -> HistoryStore.saveHalfHours(date, items) }
            log("Sincronización automática: ${nights.size} noches, ${halfHours.size} días")
            _historyVersion.value++
            true
        } finally {
            _syncProgress.value = null
        }
    }
}

/** Brillo de la pantalla del reloj: un nivel para la franja nocturna y otro para el resto del día. */
data class WatchBrightness(
    val day: Int,
    val night: Int,
    val max: Int,
    val nightFromH: Int = 22,
    val nightFromM: Int = 0,
    val nightToH: Int = 7,
    val nightToM: Int = 0,
    /** 0 = protocolo antiguo (sin automático), 1 = automático, 2 = manual. */
    val auto: Int = 0,
) {
    val autoOn: Boolean get() = auto == 1

    companion object {
        fun from(s: ScreenSetting): WatchBrightness {
            val max = maxOf(s.maxLevel, s.level, s.otherLeverl, 1).let { if (s.maxLevel <= 0) maxOf(it, 4) else it }
            return WatchBrightness(
                day = s.otherLeverl.coerceIn(1, max),
                night = s.level.coerceIn(1, max),
                max = max,
                nightFromH = s.startHour, nightFromM = s.startMinute,
                nightToH = s.endHour, nightToM = s.endMinute,
                auto = s.auto,
            )
        }
    }
}
