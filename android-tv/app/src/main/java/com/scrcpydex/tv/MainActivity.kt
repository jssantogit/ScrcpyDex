package com.scrcpydex.tv

import android.app.Activity
import android.app.AlertDialog
import android.widget.EditText
import android.text.InputType
import com.scrcpydex.tv.adb.PrivateEndpoint
import ernest.ascrcpy.adb.AdbClient
import ernest.ascrcpy.adb.AdbEndpoint
import ernest.ascrcpy.adb.DefaultAdbClient
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.SurfaceView
import android.view.SurfaceHolder
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.Gravity
import android.widget.FrameLayout
import android.graphics.Color
import com.scrcpydex.tv.input.DesktopInput
import com.scrcpydex.tv.protocol.ContentRect
import android.view.KeyEvent
import android.view.MotionEvent
import android.hardware.input.InputManager
import com.scrcpydex.tv.input.GamepadInput
import kotlinx.coroutines.channels.Channel
import com.scrcpydex.tv.session.DexSession
import com.scrcpydex.tv.protocol.TvProfiles
import com.scrcpydex.tv.protocol.StreamProfile
import com.scrcpydex.tv.protocol.VideoCodec
import com.scrcpydex.tv.session.UsbIdentity
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.scrcpydex.tv.adb.UsbAdbClient
import ernest.ascrcpy.adb.AdbConnectionState
import ernest.ascrcpy.adb.transport.UsbAdbTransport
import kotlinx.coroutines.*

class MainActivity : Activity() {
    private val manager by lazy { getSystemService(USB_SERVICE) as UsbManager }
    private val action by lazy { "${packageName}.USB_PERMISSION" }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private var pending: String? = null
    private var deferredPermission: UsbDevice? = null
    private var active: String? = null
    private var job: Job? = null
    private var destroyed = false
    private var streamRequested = false
    private lateinit var root: LinearLayout
    private lateinit var preview: SurfaceView
    private lateinit var stopButton: Button
    private lateinit var stage: FrameLayout
    private lateinit var menu: ScrollView
    private lateinit var overlay: TextView
    private var desktop: DesktopInput? = null
    private var menuOpen = false
    private var lastMetrics = ""
    private var profileIndex = TvProfiles.DEFAULT_INDEX
    private var customProfile = TvProfiles.profiles[TvProfiles.DEFAULT_INDEX]
    private var foreground = false
    private var activeUsbIdentity: UsbIdentity? = null
    private var connectedImage = false
    private var reconnectTicket: UsbIdentity? = null
    private var reconnectJob: Job? = null
    private lateinit var profileButton: Button
    private lateinit var wirelessButton: Button
    private var videoWidth = 0
    private var videoHeight = 0
    private var gamepad: GamepadInput? = null
    private var controls: Channel<ByteArray>? = null
    private val inputs by lazy { getSystemService(INPUT_SERVICE) as InputManager }
    private val inputListener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = Unit
        override fun onInputDeviceChanged(deviceId: Int) { gamepad?.remove(deviceId) }
        override fun onInputDeviceRemoved(deviceId: Int) { gamepad?.remove(deviceId) }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val device = usbDevice(intent) ?: return
            when (intent.action) {
                action -> {
                    if (pending != device.deviceName) return
                    pending = null
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        && manager.hasPermission(device)) {
                        if (foreground) startProbe(device) else deferredPermission = device
                    }
                    else { streamRequested = false; show("Permissão USB recusada. Selecione novamente para tentar.") }
                    refresh()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (pending == device.deviceName) { pending = null; streamRequested = false }
                    if (deferredPermission?.deviceName == device.deviceName) { deferredPermission = null; streamRequested = false }
                    if (active == device.deviceName) {
                        reconnectTicket = if (streamRequested && connectedImage && foreground) activeUsbIdentity else null
                        job?.cancel()
                        show("USB desconectado. Encerrando sessão…")
                    }
                    refresh()
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> refresh()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun usbDevice(intent: Intent): UsbDevice? =
        if (Build.VERSION.SDK_INT >= 33)
            intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        else intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 32)
        }
        root.addView(TextView(this).apply {
            text = "ScrcpyDeX TV"
            textSize = 26f
        })
        root.addView(TextView(this).apply {
            text = "Ative a depuração USB no Galaxy e conecte um cabo de dados. Autorize na TV e no celular."
            textSize = 18f
        })
        root.addView(Button(this).apply {
            text = "Atualizar dispositivos"
            setOnClickListener { refresh() }
            requestFocus()
        })
        profileButton = Button(this).apply {
            text = TvProfiles.labels[profileIndex]
            setOnClickListener {
                if (job != null || pending != null) return@setOnClickListener
                cancelReconnect()
                profileDialog()
            }
        }
        val settings = getPreferences(MODE_PRIVATE)
        // v2 uses new indexes; do not reinterpret the previous three-profile selection.
        profileIndex = settings.getInt("profile_v2",TvProfiles.DEFAULT_INDEX).coerceIn(0,TvProfiles.CUSTOM_INDEX)
        customProfile = runCatching {
            StreamProfile(settings.getInt("custom_size",1920),settings.getInt("custom_fps",60),
                settings.getInt("custom_bitrate",24_000_000),
                VideoCodec.valueOf(settings.getString("custom_codec","H264") ?: "H264"),
                audio=true,control=true)
        }.getOrDefault(TvProfiles.profiles[TvProfiles.DEFAULT_INDEX])
        updateProfileLabel()
        root.addView(profileButton)
        wirelessButton = Button(this).apply {
            text = "Wi-Fi · parear e conectar"
            setOnClickListener { wirelessDialog() }
        }
        root.addView(wirelessButton)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        status = TextView(this).apply { textSize = 18f; text = "Selecione um dispositivo." }
        root.addView(status)
        stopButton = Button(this).apply {
            text = "Encerrar DeX"
            visibility = View.GONE
            setOnClickListener { job?.cancel() }
        }

        preview = SurfaceView(this).apply {
            visibility = View.GONE
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) = Unit
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    if (streamRequested) job?.cancel()
                }
            })
        }
        stage = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(preview,FrameLayout.LayoutParams(-1,-1,Gravity.CENTER))
            addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> fitVideo() }
            visibility = View.GONE
        }
        overlay = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(0xAA000000.toInt())
            setPadding(20,12,20,12)
            textSize = 16f
        }
        stage.addView(overlay,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        stage.addView(stopButton,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.END))
        stage.isFocusableInTouchMode = true
        menu = ScrollView(this).apply { addView(root) }
        setContentView(FrameLayout(this).apply {
            addView(menu,FrameLayout.LayoutParams(-1,-1))
            addView(stage,FrameLayout.LayoutParams(-1,-1))
        })
        val filter = IntentFilter().apply {
            addAction(action)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33)
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else {
            @Suppress("DEPRECATION")
            registerReceiver(receiver, filter)
        }
        inputs.registerInputDeviceListener(inputListener, null)
        refresh()
    }

    private fun show(message: String) {
        if (destroyed) return
        status.text = message
        overlay.text = message + " · Voltar: menu"
        overlay.visibility = if (message == "DeX conectado") View.GONE else View.VISIBLE
        if (message == "DeX conectado" && !menuOpen) { stopButton.visibility = View.GONE; stage.requestFocus() }
        if (menuOpen) { overlay.text = "Enter: retomar · Voltar: encerrar\n" + lastMetrics; overlay.visibility = View.VISIBLE }
    }

    private fun fitVideo() {
        if (stage.width <= 0 || stage.height <= 0 || videoWidth <= 0 || videoHeight <= 0) return
        val rect = ContentRect.fit(stage.width,stage.height,videoWidth,videoHeight)
        val lp = preview.layoutParams as FrameLayout.LayoutParams
        if (lp.width != rect.width || lp.height != rect.height) {
            lp.width = rect.width
            lp.height = rect.height
            preview.layoutParams = lp
        }
    }
    @Suppress("DEPRECATION")
    private fun fullScreen(enabled: Boolean) {
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                if (enabled) {
                    it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    it.hide(WindowInsets.Type.systemBars())
                } else it.show(WindowInsets.Type.systemBars())
            }
        } else window.decorView.systemUiVisibility = if (enabled) 5894 else 0
    }

    private fun refresh() {
        if (destroyed) return
        profileButton.isEnabled = job == null && pending == null
        wirelessButton.isEnabled = job == null && pending == null
        list.removeAllViews()
        val host = packageManager.hasSystemFeature("android.hardware.usb.host")
        val devices = UsbAdbTransport.discover(manager)
        list.addView(TextView(this).apply {
            text = "USB Host: ${if (host) "sim" else "não anunciado"} | USB: ${manager.deviceList.size} | ADB: ${devices.size}"
        })
        for (device in devices.sortedBy { it.deviceName }) {
            list.addView(Button(this).apply {
                text = "Testar USB — %04X:%04X".format(device.vendorId, device.productId)
                isEnabled = job == null && pending == null
                setOnClickListener { request(device, false) }
            })
            list.addView(Button(this).apply {
                text = "Iniciar DeX — %04X:%04X".format(device.vendorId, device.productId)
                isEnabled = job == null && pending == null
                setOnClickListener { request(device, true) }
            })
        }
    }

    private fun request(device: UsbDevice, stream: Boolean) {
        if (job != null || pending != null || !foreground) return
        cancelReconnect()
        streamRequested = stream
        if (manager.hasPermission(device)) startProbe(device)
        else {
            pending = device.deviceName
            val intent = Intent(action).setPackage(packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            try {
                manager.requestPermission(device, PendingIntent.getBroadcast(this, 1, intent, flags))
                show("Aguardando permissão USB na Mi Box.")
            } catch (e: Exception) {
                pending = null
                streamRequested = false
                show("Falha ao solicitar permissão USB: " + e.javaClass.simpleName)
            }
            refresh()
        }
    }

    private fun startProbe(device: UsbDevice) {
        if (job != null || !foreground || !manager.hasPermission(device) || !manager.deviceList.containsKey(device.deviceName)) return
        activeUsbIdentity = usbIdentity(device)
        startConnection(device.deviceName) { client -> client.connectUsb(device) }
    }

    private fun wirelessDialog() {
        if (job != null || pending != null || !foreground) return
        cancelReconnect()
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32,12,32,12) }
        fun field(hint: String, type: Int): EditText = EditText(this).apply {
            this.hint = hint; inputType = type; isSingleLine = true; form.addView(this)
        }
        val host = field("IP do Galaxy (ex.: 192.168.1.20)", InputType.TYPE_CLASS_PHONE)
        val pairing = field("Porta de pareamento",InputType.TYPE_CLASS_NUMBER)
        val code = field("Código de 6 dígitos",InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        val port = field("Porta de conexão (tela principal)",InputType.TYPE_CLASS_NUMBER)
        val dialog = AlertDialog.Builder(this).setTitle("ADB Wi-Fi — experimental")
            .setMessage("Use somente sua rede privada confiável. O Android autentica a TV pela chave pareada, mas o ADB não verifica de forma independente a identidade do Galaxy. Abra Depuração sem fio > Parear com código e copie o IP e as duas portas.")
            .setView(form).setNegativeButton("Cancelar",null).setNeutralButton("Já pareado",null).setPositiveButton("Parear e conectar",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val ip = host.text.toString().trim()
                val connectPort = port.text.toString().toIntOrNull() ?: 0
                if (!PrivateEndpoint.valid(ip,connectPort)) { port.error = "Confira IP privado e porta de conexão"; return@setOnClickListener }
                code.text.clear()
                dialog.dismiss()
                streamRequested = true
                startConnection(null) { client -> client.connectWireless(AdbEndpoint(ip,connectPort)) }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val ip = host.text.toString().trim()
                val pairPort = pairing.text.toString().toIntOrNull() ?: 0
                val connectPort = port.text.toString().toIntOrNull() ?: 0
                val password = code.text.toString().trim()
                if (!PrivateEndpoint.valid(ip,pairPort) || !PrivateEndpoint.valid(ip,connectPort) ||
                    pairPort == connectPort || !PrivateEndpoint.validCode(password)) {
                    code.error = "Confira IP privado, portas distintas e código de seis dígitos"
                    return@setOnClickListener
                }
                code.text.clear()
                dialog.dismiss()
                streamRequested = true
                startConnection(null) { client ->
                    DefaultAdbClient.factory(applicationContext).create().use { pairingClient ->
                        pairingClient.pairWireless(AdbEndpoint(ip,pairPort),password)
                    }
                    client.connectWireless(AdbEndpoint(ip,connectPort))
                }
            }
        }
        dialog.show()
    }

    private fun startConnection(deviceName: String?, connect: suspend (AdbClient) -> Unit) {
        if (job != null) return
        active = deviceName
        val profile = selectedProfile()
        connectedImage = false
        if (deviceName == null) activeUsbIdentity = null
        menuOpen = false
        lastMetrics = ""
        val controlQueue = Channel<ByteArray>(64)
        if (streamRequested) {
            controls = controlQueue
            menu.visibility = View.GONE
            stage.visibility = View.VISIBLE
            fullScreen(true)
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            preview.visibility = View.VISIBLE
            stopButton.visibility = View.VISIBLE
        }
        show(if (deviceName == null) "Pareando Wi-Fi na rede privada…" else "Conectando ADB. Aceite a autorização RSA no Galaxy quando aparecer.")
        job = scope.launch {
            var connectionStage = "autorização ADB"
            try {
                val report = withContext(Dispatchers.IO) {
                    val client = UsbAdbClient.factory(applicationContext)
                    try {
                        withTimeout(90_000) {
                            connect(client)
                            connectionStage = "shell ADB"
                            Probe.commands.map { (label, command) ->
                                "$label: ${Probe.readProperty(client, command)}"
                            }.joinToString("\n").also {
                                check(client.state.value is AdbConnectionState.Connected) { "Conexão ADB perdida" }
                            }
                        }.let { properties ->
                            if (streamRequested) {
                                connectionStage = "sessão DeX"
                                withContext(Dispatchers.Main) {
                                    stopButton.requestFocus()
                                    withTimeout(5000) {
                                        while (!preview.holder.surface.isValid) delay(50)
                                    }
                                }
                                DexSession(client, applicationContext).run(preview.holder.surface,
                                    profile, controlQueue, { width,height ->
                                        scope.launch {
                                            if (controls === controlQueue) {
                                                videoWidth = width; videoHeight = height
                                                desktop?.geometry(width,height)
                                                fitVideo()
                                            }
                                        }
                                    }, { stats ->
                                        scope.launch {
                                            if (controls === controlQueue) {
                                                lastMetrics = stats.label()
                                                if (menuOpen) overlay.text = "Enter: retomar · Voltar: encerrar\n" + lastMetrics
                                            }
                                        }
                                    }) { message ->
                                    scope.launch {
                                        if (controls === controlQueue && message == "DeX conectado" && gamepad == null) {
                                            val send: (ByteArray) -> Boolean = { bytes ->
                                                val ok = controlQueue.trySend(bytes).isSuccess
                                                if (!ok) job?.cancel()
                                                ok
                                            }
                                            connectedImage = true
                                            gamepad = GamepadInput(send)
                                            desktop = DesktopInput(send).apply { geometry(videoWidth,videoHeight) }
                                        }
                                        if (controls === controlQueue) show(message)
                                    }
                                }
                            }
                            properties
                        }
                    } finally {
                        client.close()
                    }
                }
                show("ADB USB autorizado; shell respondeu.\n" + report)
            } catch (e: TimeoutCancellationException) {
                show("Tempo excedido em " + connectionStage + ". Autorize no Galaxy e tente novamente.")
            } catch (e: CancellationException) {
                show(if (reconnectTicket != null) "Aguardando reconexão USB…" else "Sessão encerrada.")
                throw e
            } catch (e: Exception) {
                if (deviceName != null && streamRequested && connectedImage && foreground && !manager.deviceList.containsKey(deviceName))
                    reconnectTicket = activeUsbIdentity
                show("Falha em " + connectionStage + ": " + e.javaClass.simpleName +
                    if (deviceName == null) ". Confira IP, portas e código de pareamento." else ". Confira cabo, depuração USB e autorização.")
            } finally {
                gamepad = null
                desktop = null
                controls = null
                controlQueue.cancel()
                active = null
                activeUsbIdentity = null
                connectedImage = false
                job = null
                streamRequested = false
                menuOpen = false
                preview.visibility = View.GONE
                stopButton.visibility = View.GONE
                stage.visibility = View.GONE
                menu.visibility = View.VISIBLE
                videoWidth = 0; videoHeight = 0
                preview.layoutParams = FrameLayout.LayoutParams(-1,-1,Gravity.CENTER)
                fullScreen(false)
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                refresh()
                val ticket = reconnectTicket
                reconnectTicket = null
                if (ticket != null && foreground && !destroyed) scheduleReconnect(ticket)
            }
        }
        refresh()
    }

    private fun usbIdentity(device: UsbDevice): UsbIdentity? {
        if (!manager.hasPermission(device)) return null
        val serial = runCatching { device.serialNumber }.getOrNull() ?: return null
        return UsbIdentity.create(device.vendorId,device.productId,serial)
    }

    private fun cancelReconnect() {
        reconnectTicket = null
        reconnectJob?.cancel()
        reconnectJob = null
    }

    private fun scheduleReconnect(identity: UsbIdentity) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            show("Reconecte o mesmo Galaxy em até 30 segundos (autorização USB necessária).")
            repeat(60) {
                if (!foreground || destroyed || job != null || pending != null) return@launch
                val candidates = UsbAdbTransport.discover(manager).filter { usbIdentity(it) == identity }
                if (candidates.size == 1) {
                    reconnectJob = null
                    streamRequested = true
                    startProbe(candidates.single())
                    return@launch
                }
                delay(500)
            }
            reconnectJob = null
            show("Reconexão automática indisponível. Selecione o Galaxy e autorize novamente.")
        }
    }

    private fun selectedProfile(): StreamProfile =
        if (profileIndex == TvProfiles.CUSTOM_INDEX) customProfile else TvProfiles.profiles[profileIndex]

    private fun updateProfileLabel() {
        profileButton.text = if (profileIndex == TvProfiles.CUSTOM_INDEX)
            "Personalizado · " + TvProfiles.describe(customProfile) else TvProfiles.labels[profileIndex]
    }

    private fun saveProfile() {
        getPreferences(MODE_PRIVATE).edit().putInt("profile_v2",profileIndex)
            .putInt("custom_size",customProfile.maxSize).putInt("custom_fps",customProfile.fps)
            .putInt("custom_bitrate",customProfile.bitrate).putString("custom_codec",customProfile.codec.name).apply()
        updateProfileLabel()
    }

    private fun profileDialog() {
        AlertDialog.Builder(this).setTitle("Perfil de transmissão")
            .setSingleChoiceItems(TvProfiles.labels.toTypedArray(),profileIndex) { dialog,which ->
                dialog.dismiss()
                if (which == TvProfiles.CUSTOM_INDEX) customDialog()
                else { profileIndex = which; saveProfile() }
            }.setNegativeButton("Cancelar",null).show()
    }

    private fun customDialog() {
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28,12,28,12) }
        fun choice(label: String, values: List<String>, selected: Int): Spinner {
            form.addView(TextView(this).apply { text = label })
            return Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,values)
                setSelection(selected.coerceIn(0,values.lastIndex)); form.addView(this)
            }
        }
        val resolutions = TvProfiles.resolutions
        val fpsValues = TvProfiles.frameRates
        val resolution = choice("Resolução alvo (16:9)",resolutions.map { "${it} × ${it*9/16}" },resolutions.indexOf(customProfile.maxSize))
        val fps = choice("Limite FPS",fpsValues.map { it.toString() },fpsValues.indexOf(customProfile.fps))
        val codec = choice("Codec",listOf("H.264","H.265"),customProfile.codec.ordinal)
        form.addView(TextView(this).apply { text = "Bitrate de vídeo (1–60 Mbps)" })
        val bitrate = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText((customProfile.bitrate/1_000_000).toString()); isSingleLine = true }
        form.addView(bitrate)
        val dialog = AlertDialog.Builder(this).setTitle("Perfil personalizado").setView(form)
            .setNegativeButton("Cancelar",null).setPositiveButton("Salvar",null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val rate = bitrate.text.toString().toIntOrNull()
                if (rate == null || rate !in 1..60) { bitrate.error = "Informe 1 a 60"; return@setOnClickListener }
                customProfile = StreamProfile(resolutions[resolution.selectedItemPosition],fpsValues[fps.selectedItemPosition],
                    rate*1_000_000,VideoCodec.entries[codec.selectedItemPosition],audio=true,control=true)
                profileIndex = TvProfiles.CUSTOM_INDEX
                saveProfile()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (streamRequested && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                if (stopButton.visibility == View.VISIBLE) job?.cancel()
                else {
                    gamepad?.releaseAll(); desktop?.releaseAll()
                    menuOpen = true
                    stopButton.visibility = View.VISIBLE
                    stopButton.requestFocus()
                    overlay.text = "Enter: retomar · Voltar: encerrar\n" + lastMetrics
                    overlay.visibility = View.VISIBLE
                }
            }
            return true
        }
        if (menuOpen && event.keyCode in listOf(KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_ENTER)) {
            if (event.action == KeyEvent.ACTION_UP) {
                menuOpen = false
                stopButton.visibility = View.GONE
                overlay.visibility = View.GONE
                stage.requestFocus()
            }
            return true
        }
        if (stopButton.visibility != View.VISIBLE &&
            (gamepad?.key(event) == true || desktop?.key(event) == true)) return true
        return super.dispatchKeyEvent(event)
    }

    private fun pointer(event: MotionEvent): Boolean {
        if (stopButton.visibility == View.VISIBLE || videoWidth <= 0 || videoHeight <= 0 ||
            stage.width <= 0 || stage.height <= 0) return false
        return desktop?.motion(event,ContentRect.fit(stage.width,stage.height,videoWidth,videoHeight)) == true
    }
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        (stopButton.visibility != View.VISIBLE && gamepad?.motion(event) == true) ||
            pointer(event) || super.dispatchGenericMotionEvent(event)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        pointer(event) || super.dispatchTouchEvent(event)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) { gamepad?.releaseAll(); desktop?.releaseAll() }
    }

    override fun onStart() {
        super.onStart()
        foreground = true
        deferredPermission?.let { device ->
            deferredPermission = null
            if (manager.hasPermission(device) && manager.deviceList.containsKey(device.deviceName)) startProbe(device)
            else streamRequested = false
        }
    }

    override fun onStop() {
        foreground = false
        cancelReconnect()
        // A system USB authorization dialog can stop this activity. Keep only the
        // explicit pending request; never start streaming until foreground again.
        if (job == null && pending == null && deferredPermission == null) streamRequested = false
        job?.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        destroyed = true
        deferredPermission = null
        pending = null
        cancelReconnect()
        inputs.unregisterInputDeviceListener(inputListener)
        unregisterReceiver(receiver)
        scope.cancel()
        super.onDestroy()
    }
}
