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
import android.widget.ImageView
import com.scrcpydex.tv.ui.TvUi
import com.scrcpydex.tv.ui.DeviceArtwork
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
    private lateinit var sessionText: TextView
    private lateinit var sessionPanel: LinearLayout
    private lateinit var resumeButton: Button
    private lateinit var brand: TvUi
    private lateinit var deviceImage: ImageView
    private lateinit var deviceTitle: TextView
    private lateinit var deviceSubtitle: TextView
    private lateinit var connectionBadge: TextView
    private lateinit var profileStats: TextView
    private lateinit var rescanButton: Button
    private var selectedUsb: String? = null
    private var verifiedUsb: String? = null
    private var verifiedModel: String? = null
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
        brand = TvUi(this)
        root = brand.column().apply {
            setPadding(brand.dp(40),brand.dp(28),brand.dp(40),brand.dp(28))
            setBackgroundColor(brand.canvas)
        }
        val header = brand.row()
        val wordmark = brand.image("brand/app_transparent.png","Logotipo ScrcpyDeX")
        header.addView(wordmark,LinearLayout.LayoutParams(brand.dp(44),brand.dp(44)).apply { marginEnd = brand.dp(14) })
        val titles = brand.column()
        titles.addView(brand.text("SCRCPYDEX",22f,brand.accent,true).apply { letterSpacing = 0.08f })
        titles.addView(brand.text("Samsung DeX na TV",14f,brand.secondary))
        header.addView(titles,LinearLayout.LayoutParams(0,-2,1f))
        connectionBadge = brand.text("SEM DISPOSITIVO",14f,brand.primary,true).apply {
            background = brand.panel(brand.elevated,13)
            setPadding(brand.dp(14),brand.dp(9),brand.dp(14),brand.dp(9))
        }
        header.addView(connectionBadge)
        root.addView(header,LinearLayout.LayoutParams(-1,-2))
        root.addView(brand.rule(),LinearLayout.LayoutParams(-1,brand.dp(1)).apply { topMargin=brand.dp(18); bottomMargin=brand.dp(18) })

        val body = brand.row().apply { gravity = Gravity.TOP }
        val left = brand.column().apply {
            background = brand.panel(brand.well,20)
            setPadding(brand.dp(20),brand.dp(20),brand.dp(20),brand.dp(20))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        deviceImage = brand.image(null,"Representação do dispositivo")
        left.addView(deviceImage,LinearLayout.LayoutParams(-1,brand.dp(192)))
        deviceTitle = brand.text("Seu Galaxy",24f,brand.primary,true).apply { gravity=Gravity.CENTER }
        deviceSubtitle = brand.text("Conecte um cabo de dados ou use Wi-Fi",15f,brand.secondary).apply { gravity=Gravity.CENTER }
        left.addView(deviceTitle,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(12) })
        left.addView(deviceSubtitle,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(6) })
        left.addView(brand.text("Ative a depuração USB ou a depuração sem fio nas opções do desenvolvedor.",14f,brand.secondary).apply { gravity=Gravity.CENTER },LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(18) })
        body.addView(left,LinearLayout.LayoutParams(0,-2,0.84f).apply { marginEnd=brand.dp(24) })

        val right = brand.column()
        right.addView(brand.text("Dispositivos",22f,brand.primary,true))
        val actions = brand.row()
        rescanButton = brand.button("Buscar",icon=R.drawable.tv_refresh) { refresh() }
        wirelessButton = brand.button("Wi-Fi",icon=R.drawable.tv_wifi) { wirelessDialog() }
        actions.addView(rescanButton,brand.weighted())
        actions.addView(wirelessButton,brand.weighted(10))
        right.addView(actions,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(10) })
        list = brand.column()
        right.addView(list,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(10) })
        val profileCard = brand.column().apply {
            background = brand.panel(brand.card,14)
            setPadding(brand.dp(16),brand.dp(14),brand.dp(16),brand.dp(14))
        }
        profileCard.addView(brand.text("TRANSMISSÃO",13f,brand.secondary,true).apply { letterSpacing=0.06f })
        profileStats = brand.text("",24f,brand.primary,true)
        profileCard.addView(profileStats,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(8) })
        profileButton = brand.button("Configurações",icon=R.drawable.tv_gear) {
            if (job == null && pending == null) { cancelReconnect(); profileDialog() }
        }
        profileCard.addView(profileButton,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(10) })
        right.addView(profileCard,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(14) })
        status = brand.text("Selecione um dispositivo.",15f,brand.secondary).apply {
            setPadding(brand.dp(4),brand.dp(4),brand.dp(4),brand.dp(4))
            setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE)
        }
        right.addView(status,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(10) })
        body.addView(right,LinearLayout.LayoutParams(0,-2,1.6f))
        root.addView(body,LinearLayout.LayoutParams(-1,-2))
        val settings = getPreferences(MODE_PRIVATE)
        profileIndex = settings.getInt("profile_v2",TvProfiles.DEFAULT_INDEX).coerceIn(0,TvProfiles.CUSTOM_INDEX)
        customProfile = runCatching {
            StreamProfile(settings.getInt("custom_size",1920),settings.getInt("custom_fps",60),
                settings.getInt("custom_bitrate",24_000_000),
                VideoCodec.valueOf(settings.getString("custom_codec","H264") ?: "H264"),
                audio=true,control=true)
        }.getOrDefault(TvProfiles.profiles[TvProfiles.DEFAULT_INDEX])
        updateProfileLabel()
        stopButton = brand.button("Encerrar DeX",destructive=true,icon=R.drawable.tv_stop) { job?.cancel() }.apply { visibility=View.GONE }
        resumeButton = brand.button("Retomar",primary=true,icon=R.drawable.tv_play) { resumeSession() }.apply { visibility=View.GONE }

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
        sessionText = brand.text("",17f,brand.primary)
        sessionPanel = brand.column().apply {
            background=brand.panel(0xF216161C.toInt(),14)
            setPadding(brand.dp(20),brand.dp(16),brand.dp(20),brand.dp(16))
            addView(brand.text("SCRCPYDEX  /  SESSÃO",13f,brand.accent,true))
            addView(sessionText,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(8) })
            addView(brand.row().apply {
                addView(resumeButton,brand.weighted())
                addView(stopButton,brand.weighted(10))
            },LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(14) })
            visibility=View.GONE
        }
        stage.addView(sessionPanel,FrameLayout.LayoutParams(brand.dp(440),-2,Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin=brand.dp(24)
        })
        stage.isFocusableInTouchMode = true
        menu = ScrollView(this).apply { isFillViewport=true; setBackgroundColor(brand.canvas); addView(root) }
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
        rescanButton.requestFocus()
    }

    private fun show(message: String) {
        if (destroyed) return
        status.text = message
        if (!streamRequested || stage.visibility != View.VISIBLE) return
        if (message == "DeX conectado" && !menuOpen) {
            sessionPanel.visibility=View.GONE
            stopButton.visibility=View.GONE
            resumeButton.visibility=View.GONE
            stage.requestFocus()
        } else {
            sessionPanel.visibility=View.VISIBLE
            sessionText.text=if (menuOpen) sessionSummary() else message
        }
    }

    private fun sessionSummary(): String =
        TvProfiles.describe(selectedProfile()) + (if (lastMetrics.isBlank()) "" else "\n" + lastMetrics)

    private fun resumeSession() {
        if (!menuOpen) return
        menuOpen=false
        stopButton.visibility=View.GONE
        resumeButton.visibility=View.GONE
        sessionPanel.visibility=View.GONE
        stage.requestFocus()
    }

    private fun updateDeviceArtwork(model: String?) {
        val name=DeviceArtwork.filename(model)
        brand.setImage(deviceImage,name?.let { "devices/" + it })
    }

    private fun deviceName(device: UsbDevice): String {
        if (verifiedUsb == device.deviceName && !verifiedModel.isNullOrBlank()) return DeviceArtwork.displayName(verifiedModel!!)
        return runCatching { device.productName }.getOrNull()?.takeIf { it.isNotBlank() }?.let(DeviceArtwork::displayName) ?: "Dispositivo ADB"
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

    private fun presentDevice(selected: UsbDevice?) {
        val verified = selected != null && selected.deviceName == verifiedUsb && !verifiedModel.isNullOrBlank()
        connectionBadge.text=when { selected==null -> "SEM DISPOSITIVO"; verified -> "● ADB VERIFICADO"; else -> "● USB DETECTADO" }
        connectionBadge.setTextColor(if (selected==null) brand.secondary else brand.accent)
        deviceTitle.text=selected?.let { deviceName(it) } ?: "Seu Galaxy"
        deviceSubtitle.text=when {
            selected==null -> "Conecte via USB ou Wi-Fi"
            verified -> "USB · diagnóstico concluído"
            manager.hasPermission(selected) -> "USB · permissão concedida"
            else -> "USB · autorização necessária"
        }
        updateDeviceArtwork(selected?.let { deviceName(it) })
    }

    private fun refresh() {
        if (destroyed) return
        val enabled=job == null && pending == null
        profileButton.isEnabled=enabled
        wirelessButton.isEnabled=enabled
        rescanButton.isEnabled=enabled
        val focusTag=currentFocus?.tag
        val hadListFocus=currentFocus?.let { it.tag is String && (it.tag as String).startsWith("device:") } == true
        list.removeAllViews()
        val host=packageManager.hasSystemFeature("android.hardware.usb.host")
        val devices=UsbAdbTransport.discover(manager).sortedBy { it.deviceName }
        if (devices.none { it.deviceName == selectedUsb }) selectedUsb=devices.firstOrNull()?.deviceName
        if (devices.none { it.deviceName == verifiedUsb }) { verifiedUsb=null; verifiedModel=null }
        val selected=devices.firstOrNull { it.deviceName==selectedUsb }
        presentDevice(selected)
        if (devices.isEmpty()) {
            list.addView(brand.text(if (host) "Nenhum dispositivo ADB encontrado." else "USB Host não anunciado pela TV.",16f,brand.secondary).apply {
                background=brand.panel(brand.card,14)
                setPadding(brand.dp(16),brand.dp(16),brand.dp(16),brand.dp(16))
            })
        }
        for (device in devices) {
            val card=brand.column().apply {
                background=brand.panel(brand.card,14)
                setPadding(brand.dp(14),brand.dp(12),brand.dp(14),brand.dp(12))
            }
            card.addView(brand.text(deviceName(device),18f,brand.primary,true))
            card.addView(brand.text("USB · %04X:%04X".format(device.vendorId,device.productId),13f,brand.secondary))
            val row=brand.row()
            val launch=brand.button("Iniciar DeX",primary=true,icon=R.drawable.tv_play) {
                selectedUsb=device.deviceName
                request(device,true)
            }.apply { tag="device:" + device.deviceName + ":start"; isEnabled=enabled }
            val test=brand.button("Diagnóstico",icon=R.drawable.tv_terminal) {
                selectedUsb=device.deviceName
                request(device,false)
            }.apply { tag="device:" + device.deviceName + ":probe"; isEnabled=enabled }
            val selectOnFocus = View.OnFocusChangeListener { _, focused ->
                if (focused) { selectedUsb=device.deviceName; presentDevice(device) }
            }
            launch.onFocusChangeListener=selectOnFocus
            test.onFocusChangeListener=selectOnFocus
            row.addView(launch,brand.weighted())
            row.addView(test,brand.weighted(10))
            card.addView(row,LinearLayout.LayoutParams(-1,-2).apply { topMargin=brand.dp(10) })
            list.addView(card,LinearLayout.LayoutParams(-1,-2).apply { bottomMargin=brand.dp(8) })
        }
        if (hadListFocus && enabled) {
            val restore=focusTag?.let { list.findViewWithTag<View>(it) }
            (restore ?: rescanButton).requestFocus()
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
            .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Cancelar",null).setNeutralButton("Já pareado",null).setPositiveButton("Parear e conectar",null).create()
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
            sessionPanel.visibility=View.VISIBLE
            resumeButton.visibility=View.GONE
            stopButton.visibility = View.VISIBLE
        }
        show(if (deviceName == null) "Conectando por Wi-Fi na rede privada…" else "Conectando ADB. Aceite a autorização RSA no Galaxy quando aparecer.")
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
                            if (deviceName != null) withContext(Dispatchers.Main) {
                                verifiedUsb=deviceName
                                verifiedModel=properties.lineSequence().firstOrNull { it.startsWith("Modelo: ") }?.removePrefix("Modelo: ")
                                refresh()
                            }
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
                                                if (menuOpen) sessionText.text = sessionSummary()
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
                resumeButton.visibility = View.GONE
                sessionPanel.visibility = View.GONE
                stage.visibility = View.GONE
                menu.visibility = View.VISIBLE
                videoWidth = 0; videoHeight = 0
                preview.layoutParams = FrameLayout.LayoutParams(-1,-1,Gravity.CENTER)
                fullScreen(false)
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                refresh()
                if (!destroyed) rescanButton.requestFocus()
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
        val p=selectedProfile()
        profileStats.text=(p.maxSize*9/16).toString() + "p   ·   " + p.fps + " FPS   ·   " + p.bitrate/1_000_000 + " Mbps"
        profileButton.text=if (profileIndex == TvProfiles.CUSTOM_INDEX) "Personalizado · " + p.codec.option.uppercase() else "Configurações · " + TvProfiles.labels[profileIndex].substringBefore(" · ")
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
        val dialog = AlertDialog.Builder(this).setTitle("Perfil personalizado").setView(ScrollView(this).apply { addView(form) })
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
        if (streamRequested && stage.visibility == View.VISIBLE && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                if (menuOpen) resumeSession()
                else if (!connectedImage) job?.cancel()
                else {
                    gamepad?.releaseAll(); desktop?.releaseAll()
                    menuOpen=true
                    sessionPanel.visibility=View.VISIBLE
                    stopButton.visibility=View.VISIBLE
                    resumeButton.visibility=View.VISIBLE
                    sessionText.text=sessionSummary()
                    resumeButton.requestFocus()
                }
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
