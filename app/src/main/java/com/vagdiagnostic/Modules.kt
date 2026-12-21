package com.vagdiagnostic

// Candidate ISO-TP address pairs from https://github.com/ConnorHowell/vag-uds-ids.
// Availability depends on the platform and transport. No KWP/TP2.0 fallback.
enum class Module(val addr:String,val title:String,val tx:String,val rx:String){
    ENGINE("01","Двигатель","7E0","7E8"),
    DSG("02","Коробка передач / DSG","7E1","7E9"),
    ABS("03","ABS / ESP","713","77D"),
    HVAC("08","Климат","746","7B0"),
    BCM("09","Бортовая сеть","70E","778"),
    PARK("10","Парковочный ассистент","70A","774"),
    SRS("15","Подушки безопасности","715","77F"),
    COLUMN("16","Рулевая колонка","70C","776"),
    DASH("17","Комбинация приборов","714","77E"),
    GATEWAY("19","Шлюз CAN","710","77A"),
    DRIVER("42","Дверь водителя","74A","7B4"),
    EPS("44","Усилитель руля","712","77C"),
    COMFORT("46","Комфорт","70D","777"),
    PASSENGER("52","Передняя пассажирская дверь","74B","7B5");
    val nameLine get()="$addr · $title"
}

data class Coding(val module:Module,val part:String,val version:String,val hex:String){
    val title get()=module.nameLine+" · "+part.ifBlank { "номер неизвестен" }+" / "+version.ifBlank { "ПО неизвестно" }
    val key get()=module.addr+"|"+part+"|"+version+"|"+hex.length
}

class ModuleScan(val targets:List<Module>){
    private val pending=ArrayDeque<String>()
    private val reports=mutableListOf<String>()
    private val current=mutableListOf<String>()
    private var index=0
    private var part=""
    private var version=""
    private var hex=""
    private var memory=FaultMemory()
    private var answered=false
    private var restoring=false
    private var failed=false
    var engineFallback=false
        private set
    var restoreFailed=false
        private set
    val codes=mutableListOf<Coding>()
    private val module get()=targets[index]
    val progress get()="UDS · "+(index+1)+"/"+targets.size+" · "+module.nameLine
    init {
        require(targets.isNotEmpty())
        pending.add("ATDPN")
    }
    fun next()=pending.removeFirstOrNull()
    fun report()=reports.joinToString("\n\n")
    private fun start(){
        val m=module
        part=""; version=""; hex=""; memory=FaultMemory(); answered=false
        current.clear()
        pending.add("ATSH"+m.tx)
        // The ScanX accepts CRA7E8 but rejects bare CRA. Engine requests
        // use the ordinary OBD receive range, like the existing 01 reader.
        if(m!=Module.ENGINE) pending.add("ATCRA"+m.rx)
        if(m.tx!="7E0" && m.tx!="7E1") pending.addAll(listOf("ATFCSH"+m.tx,"ATFCSD300000","ATFCSM1"))
        pending.addAll(listOf("22F187","22F189","220600","1901FF","1902FF"))
    }
    private fun restore(){
        restoring=true
        pending.clear()
        if(module.tx!="7E0" && module.tx!="7E1") pending.add("ATFCSM0")
        if(module!=Module.ENGINE) pending.add("ATCRA")
        pending.add("ATSH7DF")
    }
    fun accept(cmd:String,raw:String){
        val answer=raw.uppercase().lines().map { it.trim().replace(" ","") }
            .filter { it.isNotEmpty() && it!=cmd }.singleOrNull().orEmpty()
        if(cmd=="ATDPN"){
            if(answer in listOf("6","A6")) start()
            else reports.add("Для сканирования нужен CAN 11 бит / 500 кбит/с")
            return
        }
        if(restoring){
            if(cmd=="ATCRA" && answer!="OK"){
                pending.addFirst("ATAR")
                return
            }
            if(answer!="OK"){
                restoreFailed=true
                reports.add("ScanX не подтвердил "+cmd)
            }
            if(pending.isEmpty()){
                if(restoreFailed) reports.add("Опрос блоков приостановлен для восстановления OBD-II.")
                else if(!failed && index+1<targets.size){
                    index++
                    restoring=false
                    start()
                }
            }
            return
        }
        if(cmd.startsWith("AT")){
            if(answer!="OK"){
                reports.add(module.nameLine+"\nАдаптер не принял "+cmd+" · сканирование остановлено")
                failed=true
                restore()
            }
            return
        }
        val s=udsPacket(raw).orEmpty()
        if(s.startsWith("7F"+cmd.take(2)) && s.length==6){
            answered=true
            current.add(cmd+" · отказ NRC "+s.takeLast(2))
        }
        if(cmd.startsWith("22") && s.startsWith("62"+cmd.drop(2)) && s.length>6){
            val bytes=s.drop(6)
            answered=true
            val text=bytes.chunked(2).map { it.toInt(16).toChar() }.joinToString("").trim(' ','\u0000')
                .takeIf { it.isNotEmpty() && it.all { c-> c in ' '..'~' } } ?: bytes
            when(cmd){
                "22F187"->part=text
                "22F189"->version=text
                "220600"->if(bytes.length<=512) hex=bytes
            }
        }
        if(cmd=="1901FF"){
            if(s.startsWith("5901")) answered=true
            memory.summary(raw)
        }
        if(cmd=="1902FF"){
            if(s.startsWith("5902")) answered=true
            val m=module
            if(m==Module.ENGINE && !s.startsWith("5902")) engineFallback=true
            if(hex.isNotEmpty()) codes.add(Coding(m,part,version,hex))
            val title=m.nameLine+"  ["+m.tx+" → "+m.rx+"]"
            reports.add(if(!answered) title+"\nНет распознанного ответа UDS. Блок может использовать другой протокол."
                else listOf(title,"Номер "+part.ifEmpty { "—" }+" · ПО "+version.ifEmpty { "—" },
                    "Кодировка "+hex.ifEmpty { "недоступна" },current.joinToString("\n"),
                    memory.report(raw).replace("01 · Память двигателя UDS","Память UDS")).filter { it.isNotEmpty() }.joinToString("\n"))
            restore()
        }
    }
}