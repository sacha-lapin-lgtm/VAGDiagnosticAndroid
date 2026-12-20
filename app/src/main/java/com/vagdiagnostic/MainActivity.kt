package com.vagdiagnostic

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.UUID

class MainActivity : Activity() {
    private lateinit var logView: TextView
    private lateinit var statusView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val devices = linkedMapOf<String, BluetoothDevice>()
    private var selectedAddress: String? = null
    private var gatt: BluetoothGatt? = null
    private var ioCharacteristic: BluetoothGattCharacteristic? = null
    private var writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
    private val pending = ArrayDeque<String>()

    private fun log(message: String) {
        runOnUiThread {
            logView.append("$message\n")
            (logView.parent as? ScrollView)?.post {
                (logView.parent as ScrollView).fullScroll(ScrollView.FOCUS_DOWN)
            }
        }
    }

    private fun status(message: String) { runOnUiThread { statusView.text = message } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 24, 20, 16)
        }
        val title = TextView(this).apply { text = "VAG Diagnostic"; textSize = 26f }
        statusView = TextView(this).apply {
            text = "Адаптер не подключён"
            textSize = 15f
            setPadding(0, 12, 0, 12)
        }
        fun button(label: String, action: () -> Unit) =
            Button(this).apply { text = label; setOnClickListener { action() } }

        root.addView(title)
        root.addView(statusView)
        root.addView(button("Найти BLE-адаптер", ::requestAndScan))
        root.addView(button("Подключить выбранный", ::connectSelected))
        root.addView(button("Инициализация ELM327", ::initializeElm))
        root.addView(button("Обороты двигателя (010C)") { sendElm("010C") })
        root.addView(button("Температура ОЖ (0105)") { sendElm("0105") })
        root.addView(button("Ошибки OBD-II (03)") { sendElm("03") })
        logView = TextView(this).apply {
            textSize = 13f
            typeface = android.graphics.Typeface.MONOSPACE
            setPadding(0, 12, 0, 12)
        }
        val scroll = ScrollView(this).apply { addView(logView) }
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
        ensurePermissions()
    }

    private fun requiredPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) arrayOf(
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT
        ) else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun ensurePermissions() {
        val missing = requiredPermissions().filter {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 100)
    }

    private fun requestAndScan() {
        if (requiredPermissions().any {
            checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
        }) {
            ensurePermissions()
            return
        }
        startScan()
    }

    @SuppressLint("MissingPermission")
    private fun startScan() {
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) {
            log("Bluetooth недоступен или выключен")
            return
        }
        devices.clear()
        selectedAddress = null
        status("Поиск BLE-устройств…")
        log("Сканирование BLE в течение 12 секунд")
        val scanner = adapter.bluetoothLeScanner ?: return
        scanner.startScan(scanCallback)
        handler.postDelayed({
            try { scanner.stopScan(scanCallback) } catch (_: Exception) {}
            status("Поиск завершён. Найдено устройств: ${devices.size}")
        }, 12000)
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            val address = device.address ?: return
            devices[address] = device
            if (selectedAddress == null) selectedAddress = address
            val name = try { device.name ?: result.scanRecord?.deviceName ?: "Без имени" }
                catch (_: SecurityException) { "BLE device" }
            runOnUiThread {
                statusView.text = "Найдено: $name ($address). Для подключения выбрано первое устройство."
            }
        }
        override fun onScanFailed(errorCode: Int) { log("Ошибка BLE scan: $errorCode") }
    }

    @SuppressLint("MissingPermission")
    private fun connectSelected() {
        val address = selectedAddress
        val device = address?.let { devices[it] }
        if (device == null) {
            log("Сначала выполните поиск BLE-адаптера")
            return
        }
        status("Подключение к $address…")
        gatt?.close()
        gatt = device.connectGatt(this, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, statusCode: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                status("BLE подключён; поиск сервисов…")
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                status("Отключено")
                ioCharacteristic = null
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, statusCode: Int) {
            var candidate: BluetoothGattCharacteristic? = null
            for (service in g.services) {
                for (ch in service.characteristics) {
                    val p = ch.properties
                    val canWrite = p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0 ||
                        p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0
                    val canReceive = p and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0 ||
                        p and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0 ||
                        p and BluetoothGattCharacteristic.PROPERTY_READ != 0
                    if (canWrite && canReceive) candidate = ch
                }
            }
            if (candidate == null) {
                log("UART-характеристика автоматически не найдена. Нужен профиль BLE ScanX.")
                status("BLE подключён, ELM UART не найден")
                return
            }
            ioCharacteristic = candidate
            writeType = if (candidate.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT

            if (candidate.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) {
                g.setCharacteristicNotification(candidate, true)
                val cccd = candidate.getDescriptor(
                    UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
                )
                if (cccd != null) {
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    g.writeDescriptor(ccccd)
                }
            }
            status("BLE подключён; UART-кандидат найден")
            log("GATT characteristic: ${candidate.uuid}")
        }

        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic
        ) {
            log("RX: " + characteristic.value?.toString(Charsets.UTF_8)?.trim())
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            statusCode: Int
        ) {
            if (statusCode != BluetoothGatt.GATT_SUCCESS) log("Ошибка записи GATT: $statusCode")
        }
    }

    private fun initializeElm() {
        pending.clear()
        pending.addAll(listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0", "0100"))
        sendNext()
    }

    private fun sendElm(command: String) {
        if (ioCharacteristic == null) {
            log("Нет соединения с ELM. Подключите адаптер.")
            return
        }
        pending.clear()
        pending.add(command)
        sendNext()
    }

    @SuppressLint("MissingPermission")
    private fun sendNext() {
        if (pending.isEmpty()) return
        val command = pending.removeFirst()
        val characteristic = ioCharacteristic ?: return
        characteristic.writeType = writeType
        characteristic.value = (command + "\r").toByteArray(Charsets.US_ASCII)
        val accepted = gatt?.writeCharacteristic(characteristic) ?: false
        if (accepted) log("TX: $command") else log("Не удалось отправить: $command")
        handler.postDelayed({ sendNext() }, 700)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { gatt?.disconnect(); gatt?.close() } catch (_: Exception) {}
    }
}
