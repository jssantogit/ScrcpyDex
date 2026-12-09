package com.scrcpydex.tv

import android.app.Activity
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
import android.view.KeyEvent
import android.view.MotionEvent
import android.hardware.input.InputManager
import com.scrcpydex.tv.input.GamepadInput
import kotlinx.coroutines.channels.Channel
import com.scrcpydex.tv.session.DexSession
import com.scrcpydex.tv.protocol.StreamProfile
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
    private var active: String? = null
    private var job: Job? = null
    private var destroyed = false
    private var streamRequested = false
    private lateinit var root: LinearLayout
    private lateinit var preview: SurfaceView
    private lateinit var stopButton: Button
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
                        && manager.hasPermission(device)) startProbe(device)
                    else show("Permissão USB recusada. Selecione novamente para tentar.")
                    refresh()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (pending == device.deviceName) pending = null
                    if (active == device.deviceName) {
                        job?.cancel()
                        show("USB desconectado. Aguarde a limpeza e reconecte.")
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
            text = "ScrcpyDeX TV — Diagnóstico USB"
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
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(list)
        status = TextView(this).apply { textSize = 18f; text = "Selecione um dispositivo." }
        root.addView(status)
        stopButton = Button(this).apply {
            text = "Encerrar DeX"
            visibility = View.GONE
            setOnClickListener { job?.cancel() }
        }
        root.addView(stopButton)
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
        root.addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.72).toInt()))
        setContentView(ScrollView(this).apply { addView(root) })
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

    private fun show(message: String) { if (!destroyed) status.text = message }

    private fun refresh() {
        if (destroyed) return
        list.removeAllViews()
        val host = packageManager.hasSystemFeature("android.hardware.usb.host")
        val devices = UsbAdbTransport.discover(manager)
        list.addView(TextView(this).apply {
            text = "USB Host: ${if (host) "sim" else "não anunciado"} | USB: ${manager.deviceList.size} | ADB: ${devices.size}"
        })
        for (device in devices.sortedBy { it.deviceName }) {
            list.addView(Button(this).apply {
                text = "Testar USB — %04X:%04X".format(device.vendorId, device.productId)
                isEnabled = job?.isActive != true && pending == null
                setOnClickListener { request(device, false) }
            })
            list.addView(Button(this).apply {
                text = "Iniciar DeX — %04X:%04X".format(device.vendorId, device.productId)
                isEnabled = job?.isActive != true && pending == null
                setOnClickListener { request(device, true) }
            })
        }
    }

    private fun request(device: UsbDevice, stream: Boolean) {
        if (job?.isActive == true || pending != null) return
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
                show("Falha ao solicitar permissão USB: " + e.javaClass.simpleName)
            }
            refresh()
        }
    }

    private fun startProbe(device: UsbDevice) {
        if (job?.isActive == true || !manager.hasPermission(device)) return
        active = device.deviceName
        val controlQueue = Channel<ByteArray>(64)
        if (streamRequested) {
            controls = controlQueue
            preview.visibility = View.VISIBLE
            stopButton.visibility = View.VISIBLE
        }
        show("Conectando ADB. Aceite a autorização RSA no Galaxy quando aparecer.")
        job = scope.launch {
            var stage = "autorização ADB"
            try {
                val report = withContext(Dispatchers.IO) {
                    val client = UsbAdbClient.factory(applicationContext)
                    try {
                        withTimeout(45_000) {
                            client.connectUsb(device)
                            stage = "shell ADB"
                            Probe.commands.map { (label, command) ->
                                "$label: ${Probe.readProperty(client, command)}"
                            }.joinToString("\n").also {
                                check(client.state.value is AdbConnectionState.Connected) { "Conexão ADB perdida" }
                            }
                        }.let { properties ->
                            if (streamRequested) {
                                stage = "sessão DeX"
                                withContext(Dispatchers.Main) {
                                    stopButton.requestFocus()
                                    withTimeout(5000) {
                                        while (!preview.holder.surface.isValid) delay(50)
                                    }
                                }
                                DexSession(client, assets).run(preview.holder.surface,
                                    StreamProfile(audio = true, control = true), controlQueue) { message ->
                                    scope.launch {
                                        if (controls === controlQueue && message == "DeX conectado" && gamepad == null) {
                                            gamepad = GamepadInput { bytes ->
                                                val ok = controlQueue.trySend(bytes).isSuccess
                                                if (!ok) job?.cancel()
                                                ok
                                            }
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
                show("Tempo excedido em " + stage + ". Autorize no Galaxy e tente novamente.")
            } catch (e: CancellationException) {
                show("Sessão encerrada.")
                throw e
            } catch (e: Exception) {
                show("Falha em " + stage + ": " + e.javaClass.simpleName +
                    ". Confira cabo, depuração USB e autorização.")
            } finally {
                gamepad = null
                controls = null
                controlQueue.cancel()
                active = null
                job = null
                streamRequested = false
                preview.visibility = View.GONE
                stopButton.visibility = View.GONE
                refresh()
            }
        }
        refresh()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean =
        gamepad?.key(event) == true || super.dispatchKeyEvent(event)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean =
        gamepad?.motion(event) == true || super.dispatchGenericMotionEvent(event)

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) gamepad?.releaseAll()
    }

    override fun onStop() {
        if (streamRequested) job?.cancel()
        super.onStop()
    }

    override fun onDestroy() {
        destroyed = true
        inputs.unregisterInputDeviceListener(inputListener)
        unregisterReceiver(receiver)
        scope.cancel()
        super.onDestroy()
    }
}
