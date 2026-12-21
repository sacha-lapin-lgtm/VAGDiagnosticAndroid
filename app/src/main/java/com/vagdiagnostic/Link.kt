@file:Suppress("DEPRECATION")
package com.vagdiagnostic

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.bluetooth.le.*
import android.os.*
import java.util.UUID

@SuppressLint("MissingPermission")
class Link(private val host:Activity, val state:(String)->Unit,
           val foundPids:(List<Int>)->Unit, val sample:(Int,Reading)->Unit, val trouble:(Diagnostic)->Unit) {
    private val h=Handler(Looper.getMainLooper())
    private var scan:ScanCallback?=null
    private var scanner:BluetoothLeScanner?=null
    private var gatt:BluetoothGatt?=null
    private var tx:BluetoothGattCharacteristic?=null
    private var rx:BluetoothGattCharacteristic?=null
    private val queue=ArrayDeque<String>()
    private val buffer=StringBuilder()
    private var active=""
    private var index=0
    private val ids=sortedSetOf<Int>()
    var priority=listOf<Int>()
        set(value){ field=value; index=0 }
    private var writing=false
    private var deferred=false
    private fun advance(){
        if(writing){ deferred=true; h.postDelayed(timeout,3000L) } else next()
    }
    private var partial=false
    var ready=false
        private set
    private var job:Diagnostic?=null
    private var running=false
    private var command=""
    private var started=0L
    fun abortClear(){
        if((job?.task==Task.CLEAR || job?.task==Task.CONFIRMED_CLEAR) && !job!!.sentClear) close("Операция прервана. Проверьте коды.")
    }
    private var recovery:Recovery?=null
    private var retryAllowed=false
    val canRetry get()=retryAllowed
    private val timeout=Runnable { handleTimeout() }

    private fun handleTimeout(){
        if(!writing && (recovery!=null || (running && job?.scan!=null))){
            job?.recordRecovery(active,"Тайм-аут")
            finishRecovery(false,"Тайм-аут "+active)
        } else close("Нет ответа. Проверьте зажигание и ScanX")
    }
    private fun beginRecovery(reset:Boolean){
        retryAllowed=false
        recovery=Recovery(reset)
        running=false
        state(if(reset) "Повторная настройка ScanX…" else "Проверка связи с двигателем…")
    }
    fun retryEngine():Boolean{
        if(!retryAllowed || gatt==null || tx==null || writing || active.isNotEmpty()) return false
        beginRecovery(true)
        advance()
        return true
    }
    private fun finishRecovery(ok:Boolean,reason:String){
        val completed=job
        job=null
        running=false
        active=""
        command=""
        recovery=null
        ready=ok
        retryAllowed=!ok
        completed?.let { trouble(it) }
        state(if(ok) "●  ЭБУ · "+ids.size+" PID · опрос возобновлён"
              else "ScanX подключён · "+reason+". На главной нажмите «Вернуть связь с ЭБУ».")
    }

    fun close(reason:String) {
        h.removeCallbacksAndMessages(null)
        runCatching { scan?.let { scanner?.stopScan(it) } }
        scan=null
        runCatching { gatt?.close() }
        gatt=null
        recovery=null
        retryAllowed=false
        writing=false
        deferred=false
        tx=null
        rx=null
        ready=false
        job=null
        running=false
        command=""
        queue.clear()
        active=""
        index=0
        ids.clear()
        partial=false
        state(reason)
    }

    fun search() {
        close("Поиск BLE · 8 секунд")
        val adapter=host.getSystemService(BluetoothManager::class.java)?.adapter
        val s=adapter?.bluetoothLeScanner ?: return close("Включите Bluetooth")
        scanner=s
        val found=linkedMapOf<String,BluetoothDevice>()
        val cb=object:ScanCallback(){
            override fun onScanResult(type:Int,r:ScanResult) {
                if(scan!==this) return
                val name=r.scanRecord?.deviceName ?: r.device.name ?: "Без имени"
                found[name+"\n"+r.device.address]=r.device
            }
            override fun onScanFailed(errorCode:Int) {
                if(scan===this) close("Ошибка поиска BLE · $errorCode")
            }
        }
        scan=cb
        s.startScan(cb)
        h.postDelayed({
            if(scan!==cb) return@postDelayed
            close("Выберите адаптер")
            if(found.isEmpty()) return@postDelayed state("Нет устройств. Проверьте Bluetooth и геолокацию")
            val keys=found.keys.sortedByDescending { Regex("rokodil|scanx|obd|elm",RegexOption.IGNORE_CASE).containsMatchIn(it) }
            AlertDialog.Builder(host).setTitle("Ваш OBD-адаптер")
                .setItems(keys.toTypedArray()){_,i ->
                    state("Подключение BLE…")
                    h.postDelayed(timeout,15000)
                    gatt=found.getValue(keys[i]).connectGatt(host,false,callback,BluetoothDevice.TRANSPORT_LE)
                }.setOnCancelListener { state("Нет связи") }.show()
        },8000)
    }

    private fun dispatch(g:BluetoothGatt, task:()->Unit) {
        h.post { if(g===gatt) task() }
    }

    private val callback=object:BluetoothGattCallback(){
        override fun onConnectionStateChange(g:BluetoothGatt,s:Int,n:Int)=dispatch(g){
            if(s!=0 || n==BluetoothProfile.STATE_DISCONNECTED) close("Связь потеряна · $s")
            else if(n==BluetoothProfile.STATE_CONNECTED && !g.discoverServices()) close("Ошибка GATT")
        }
        override fun onServicesDiscovered(g:BluetoothGatt,s:Int)=dispatch(g){
            if(s!=0) close("Ошибка сервисов · $s") else subscribe(g)
        }
        override fun onDescriptorWrite(g:BluetoothGatt,d:BluetoothGattDescriptor,s:Int)=dispatch(g){
            if(s!=0) close("Ошибка подписки · $s")
            else {
                state("Проверка ELM327 и ЭБУ…")
                queue.addAll(elmStartup)
                next()
            }
        }
        override fun onCharacteristicWrite(g:BluetoothGatt,c:BluetoothGattCharacteristic,s:Int)=dispatch(g){
            writing=false
            if(s!=0) close("Ошибка передачи · $s")
            else if(deferred){ deferred=false; next() }
        }
        override fun onCharacteristicChanged(g:BluetoothGatt,c:BluetoothGattCharacteristic){
            val part=c.value?.toString(Charsets.US_ASCII) ?: return
            dispatch(g){ if(c===rx) receive(part) }
        }
    }

    private fun subscribe(g:BluetoothGatt) {
        val id=UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val services=g.services.filter { it.uuid.toString().startsWith("0000fff") ||
            it.uuid.toString().startsWith("0000ffe") || it.uuid.toString().startsWith("6e400001") }
        for(service in services) {
            val chars=service.characteristics
            val out=chars.filter { it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or
                BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE)!=0 }
                .maxByOrNull { if(it.uuid.toString().startsWith("0000fff2")) 1 else 0 } ?: continue
            val input=chars.firstOrNull { it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or
                BluetoothGattCharacteristic.PROPERTY_INDICATE)!=0 && it.getDescriptor(id)!=null } ?: continue
            val d=input.getDescriptor(id) ?: continue
            tx=out
            rx=input
            out.writeType=if(out.properties and BluetoothGattCharacteristic.PROPERTY_WRITE!=0)
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            d.value=if(input.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY!=0)
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            if(!g.setCharacteristicNotification(input,true) || !g.writeDescriptor(d)) close("Ошибка подписки BLE")
            return
        }
        close("Профиль BLE не поддерживается")
    }

    fun request(task:Task,targets:List<Module> = emptyList()):Boolean{
        if(!ready || job!=null || recovery!=null) return false
        job=Diagnostic(task,targets)
        started=SystemClock.elapsedRealtime()
        command=job!!.next()!!
        return true
    }

    private fun next(){
        val out=tx ?: return
        active=when {
            recovery!=null->checkNotNull(recovery?.next())
            queue.isNotEmpty()->queue.removeFirst()
            job!=null->{
                if(command=="04" && (SystemClock.elapsedRealtime()-started>5000 || !host.hasWindowFocus()))
                    return close("Сброс отменён · повторите проверку")
                if(command=="ATDPN" || command.startsWith("ATSH") && command!="ATSH7DF") job?.scan?.let { state(it.progress) }
                if(command=="0100" && job?.obdFallback==true) state("Проверяю обычный OBD-II…")
                running=true
                command
            }
            else->{
                val fast=priority.filter { it in ids }
                val sequence=fast.ifEmpty { ids.toList() }
                Catalog[sequence[index++ % sequence.size]].cmd
            }
        }
        buffer.clear()
        h.removeCallbacks(timeout)
        h.postDelayed(timeout,if(active=="0100") 20000L else 6000L)
        out.value=(active+"\r").toByteArray(Charsets.US_ASCII)
        writing=true
        if(gatt?.writeCharacteristic(out)!=true) close("Сбой записи BLE")
    }

    private fun receive(part:String){
        if(active.isEmpty()) return
        buffer.append(part)
        if(buffer.length>16384) return close("Слишком длинный ответ")
        if('>' !in buffer) return
        h.removeCallbacks(timeout)
        val raw=buffer.toString().substringBefore('>')
        val delay=when {
            active=="04"->1500L
            !running && ready && active.startsWith("01")->5L
            else->100L
        }
        val repair=recovery
        if(repair!=null){
            job?.recordRecovery(active,raw)
            repair.accept(active,raw)
            if(repair.failure.isNotEmpty()) return finishRecovery(false,repair.failure)
            if(repair.ok) finishRecovery(true,"")
            else if(active=="0100") state("Повторная настройка ScanX…")
        } else if(running){
            val current=checkNotNull(job)
            current.accept(active,raw)
            running=false
            command=current.next().orEmpty()
            if(command.isEmpty()){
                if(current.restoreFailed || current.scan!=null || current.obdFallback || active=="ATSH7DF"){
                    beginRecovery(current.restoreFailed)
                } else {
                    job=null
                    trouble(current)
                }
            }
        } else when(active){
            "ATZ"->Unit
            else->if(active.startsWith("AT")){
                if("OK" !in raw.uppercase()) return close("ELM не принял $active")
            } else {
                val id=active.takeLast(2).toInt(16)
                if(id%32==0){
                    val page=supported(id,raw)
                    if(page==null) partial=true
                    ids.addAll(page.orEmpty().filter { it<256 && it%32!=0 })
                    if(id<224 && id+32 in page.orEmpty()) {
                        state("Поиск параметров · "+ids.size)
                        queue.addLast("01"+(id+32).hex())
                    } else {
                        if(ids.isEmpty()) return close("Нет параметров OBD-II. Проверьте зажигание")
                        ready=true
                        foundPids(ids.toList())
                        state("●  ЭБУ · "+ids.size+" PID"+if(partial) " · поиск неполный" else "")
                    }
                } else sample(id,Catalog[id].read(raw))
            }
        }
        active=""
        h.postDelayed({advance()},delay)
    }
}
