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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import ernest.ascrcpy.adb.DefaultAdbClient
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
        val root = LinearLayout(this).apply {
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
                setOnClickListener { request(device) }
            })
        }
    }

    private fun request(device: UsbDevice) {
        if (job?.isActive == true || pending != null) return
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
        show("Conectando ADB. Aceite a autorização RSA no Galaxy quando aparecer.")
        job = scope.launch {
            var stage = "autorização ADB"
            try {
                val report = withContext(Dispatchers.IO) {
                    val client = DefaultAdbClient.factory(applicationContext).create()
                    try {
                        withTimeout(45_000) {
                            client.connectUsb(device)
                            stage = "shell ADB"
                            Probe.commands.map { (label, command) ->
                                "$label: ${Probe.readProperty(client, command)}"
                            }.joinToString("\n").also {
                                check(client.state.value is AdbConnectionState.Connected) { "Conexão ADB perdida" }
                            }
                        }
                    } finally {
                        client.close()
                    }
                }
                show("ADB USB autorizado; shell respondeu.\n" + report)
            } catch (e: TimeoutCancellationException) {
                show("Tempo excedido em " + stage + ". Autorize no Galaxy e tente novamente.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show("Falha em " + stage + ": " + e.javaClass.simpleName +
                    ". Confira cabo, depuração USB e autorização.")
            } finally {
                active = null
                job = null
                refresh()
            }
        }
        refresh()
    }

    override fun onDestroy() {
        destroyed = true
        unregisterReceiver(receiver)
        scope.cancel()
        super.onDestroy()
    }
}
