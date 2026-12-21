package com.vagdiagnostic

enum class Task { MODULES, CODES, MISFIRE, TESTS, FREEZE, INFO, VAG, CLEAR, CONFIRMED_CLEAR }

private fun linesOf(raw:String)=raw.uppercase().lines().map {
    it.replace(" ","").trim('>','\t')
}.filter { it.isNotEmpty() }

private fun packets(raw:String)=linesOf(raw).filter {
    it.length%2==0 && it.matches(Regex("[A-F0-9]+"))
}+longFrames(raw)

fun faultName(code:String):String=DtcBook.get(code)?.text ?: "Нет точного описания · сверьте с VCDS"

fun readDtc(header:String,raw:String):List<String>?{
    val replies=packets(raw)
    if(replies.isEmpty() || replies.any { !it.startsWith(header) }) return null
    if(':' in raw && longFrames(raw).size!=linesOf(raw).count { it.startsWith("0:") }) return null
    return codes(replies.joinToString("\r"){ "43"+it.drop(2) })
}

fun monitor(mid:Int,raw:String):String {
    val key=mid.hex()
    val title=when(mid){
        in 0xA2..0xA5->"Цилиндр "+(mid-0xA1)
        0xA1->"Общие пропуски"
        in 1..16->"Кислородный датчик · "+key
        in 0x21..0x24->"Катализатор · "+key
        else->"Монитор "+key
    }
    val records=packets(raw).filter { it.startsWith("46"+key) }.flatMap { line->
        val payload=line.drop(2)
        if(payload.length%18!=0) emptyList() else payload.chunked(18)
    }.filter { it.startsWith(key) }
    if(records.isEmpty()) return "$title  ·  нет данных"
    return title+"\n"+records.distinct().joinToString("\n"){ r->
        val test=r.substring(2,4)
        val scale=r.substring(4,6)
        val count=r.substring(6,10).toInt(16)
        when {
            mid in 0xA2..0xA5 && scale=="24" && test=="0C"->"Последний / текущий цикл · $count"
            mid in 0xA2..0xA5 && scale=="24" && test=="0B"->"Взвешенное среднее за 10 циклов · $count"
            else->"Тест $test · шкала $scale · HEX "+r.drop(6).chunked(4).joinToString(" / ")
        }
    }
}

// One transaction at a time. A reset is never retried, including after disconnect.
class Diagnostic(val task:Task,targets:List<Module> = emptyList()){
    val scan=if(task==Task.MODULES) ModuleScan(targets) else null
    fun engineCoding()=Coding(Module.ENGINE,part,revision,coding)
    private var part=""
    private var revision=""
    private var calibration=""
    fun profile():String {
        if(task==Task.INFO){
            val cal=compact(calibration)
            return when(cal){
                "3T0907115F0040"->"CAL ID совпадает с профилем · 3T0 907 115 F / 0040"
                "3T0907115F"->"CAL ID содержит номер профиля · версия неизвестна"
                else->"По CAL ID профиль не подтверждён. Попробуйте идентификацию VAG."
            }
        }
        if(task!=Task.VAG) return ""
        val a=compact(part)
        val v=compact(revision)
        fun check(actual:String,expected:String)=when(actual){
            ""->"нет ответа"
            expected->"совпадает"
            else->"отличается"
        }
        val title=when {
            (a.isNotEmpty() && a!="3T0907115F") || (v.isNotEmpty() && v!="0040")->"Есть расхождение с профилем"
            a.isEmpty() || v.isEmpty()->"Профиль подтверждён не полностью"
            else->"Номер и версия ПО совпадают"
        }
        return title+"\n3T0 907 115 F · "+check(a,"3T0907115F")+"\n0040 · "+check(v,"0040")
    }
    private fun compact(s:String)=s.uppercase().replace(Regex("[ ._-]"),"")
    var vin=""
        private set
    var extraConfirmation=false
        private set
    private var speed=0
    var coding=""
        private set
    var restoreFailed=false
        private set
    private val identity=linkedMapOf("F187" to "Номер детали VAG","F189" to "Версия ПО",
        "F191" to "Номер оборудования","F197" to "Название системы","F19E" to "ASAM / ODX",
        "F1A2" to "Версия ODX","F190" to "VIN","0600" to "Кодировка")
    private val pending=ArrayDeque<String>()
    private val results=mutableListOf<String>()
    private val memory=FaultMemory()
    private val dtcs=listOf("03","07","0A")
    private val names=mapOf("03" to "Сохранённые","07" to "Ожидающие","0A" to "Постоянные")
    private val headers=mapOf("03" to "43","07" to "47","0A" to "4A")
    private val trace=mutableListOf<String>()
    var sentClear=false
        private set
    init {
        when(task){
            Task.MODULES->Unit
            Task.CODES->pending.addAll(dtcs+"ATDPN")
            Task.MISFIRE->pending.addAll(listOf("06A2","06A3","06A4","06A5"))
            Task.TESTS->pending.add("0600")
            Task.VAG->pending.add("ATDPN")
            Task.INFO->pending.addAll(listOf("0902","0904","0906","090A"))
            Task.FREEZE->pending.add("020200")
            Task.CLEAR,Task.CONFIRMED_CLEAR->pending.add("010D")
        }
    }
    var obdFallback=false
        private set
    private var engineHeaderRestored=false
    fun next():String? {
        scan?.next()?.let { return it }
        if(!obdFallback && !restoreFailed &&
            (scan?.engineFallback==true || (task==Task.VAG && engineHeaderRestored &&
                part.isBlank() && revision.isBlank() && coding.isBlank() && vin.isBlank()))){
            obdFallback=true
            results.add("Общий запрос OBD-II · 7DF\nОтветы могут поступать от нескольких блоков. Длинная кодировка через OBD-II недоступна.")
            pending.addAll(listOf("0100","0902","0904","090A"))
            if(scan!=null) pending.addAll(dtcs)
        }
        return pending.removeFirstOrNull()
    }
    fun report()=listOfNotNull(scan?.report(),results.joinToString("\n\n")).filter { it.isNotBlank() }
        .joinToString("\n\n").ifBlank { "ЭБУ не вернул данные" }
    fun recordRecovery(cmd:String,raw:String){
        trace.add("OBD · "+cmd+" → "+raw.trim().lines().joinToString(" / "))
    }
    fun log()=trace.joinToString("\n")
    fun accept(cmd:String,raw:String){
        trace.add(cmd+"  →  "+raw.trim().lines().joinToString(" / "))
        if(scan!=null && !obdFallback){
            scan.accept(cmd,raw)
            restoreFailed=scan.restoreFailed
            return
        }
        when(cmd){
            "ATDPN"->if(linesOf(raw).singleOrNull() in listOf("6","A6")){
                pending.add("ATSH7E0")
            } else results.add("Нужен CAN 11 бит / 500 кбит/с. Попробуйте «Данные ЭБУ».")
            "ATSH7E0"->{
                if(linesOf(raw)==listOf("OK")) {
                    if(task==Task.VAG) identity.keys.forEach { pending.add("22"+it) }
                    else pending.addAll(listOf("1901FF","1902FF"))
                }
                else results.add("Не удалось выбрать адрес двигателя")
                pending.add("ATSH7DF")
            }
            "1901FF"->memory.summary(raw)
            "1902FF"->results.add(memory.report(raw))
            "ATSH7DF"->{
                restoreFailed=linesOf(raw)!=listOf("OK")
                engineHeaderRestored=!restoreFailed
            }
            "0100"->results.add(if(!supported(0,raw).isNullOrEmpty()) "OBD-II отвечает" else "Нет карты PID · проверяю остальные запросы")
            "010D","010C"->{
                val speedQuery=cmd=="010D"
                val reply=linesOf(raw).distinct().singleOrNull()
                val pattern=if(speedQuery) "410D[0-9A-F]{2}" else "410C[0-9A-F]{4}"
                if(reply==null || !reply.matches(Regex(pattern))){
                    results.add("Сброс отменён · не удалось проверить скорость или обороты")
                } else if(speedQuery){
                    speed=reply.drop(4).toInt(16)
                    pending.add("010C")
                } else {
                    val rpm=reply.drop(4).toInt(16)/4.0
                    if(task==Task.CLEAR && (rpm>0 || speed>0)){
                        extraConfirmation=true
                        results.add("Скорость $speed км/ч · "+number(rpm)+" об/мин")
                    } else if(task==Task.CONFIRMED_CLEAR || task==Task.CLEAR) pending.add("04")
                }
            }
            "04"->{
                sentClear=true
                val lines=linesOf(raw)
                results.add(when {
                    "7F0422" in lines->"ЭБУ отказал · условия сброса не выполнены (22). Остановитесь и заглушите двигатель."
                    lines.isNotEmpty() && lines.all { it=="44" }->"Получено подтверждение сброса. Повторное чтение ниже."
                    else->"Сброс не подтверждён. Проверьте повторное чтение."
                })
                pending.addAll(dtcs+"ATDPN")
            }
            in dtcs->{
                val list=readDtc(headers.getValue(cmd),raw)
                val text=when {
                    list==null->"Нет корректного ответа"
                    list.isEmpty()->"Кодов нет"
                    else->list.joinToString("\n"){ it+" · "+faultName(it) }
                }
                results.add(names.getValue(cmd)+"\n"+text)
            }
            "0902","0904","0906","090A"->{
                val title=mapOf("0902" to "VIN","0904" to "Калибровка","0906" to "CVN","090A" to "Имя ЭБУ").getValue(cmd)
                val vals=packets(raw).filter { it.startsWith("49"+cmd.takeLast(2)) }.map { it.drop(6) }.map { hex->
                    if(cmd=="0906") hex.chunked(8).joinToString() else hex.chunked(2).map { it.toInt(16).toChar() }.joinToString("").replace(Regex("[^ -~]+")," ").trim()
                }
                if(cmd=="0904") calibration=vals.distinct().singleOrNull().orEmpty()
                if(cmd=="0902") vin=vals.distinct().singleOrNull()?.takeIf(::validVin).orEmpty()
                results.add(title+" · "+vals.joinToString(" / ").ifBlank { "нет данных" })
            }
            in identity.keys.map { "22"+it }->{
                val did=cmd.drop(2)
                val response=packets(raw).singleOrNull()
                val hex=response?.takeIf { it.startsWith("62"+did) }?.drop(6).orEmpty()
                val value=when{
                    hex.isEmpty()->"нет данных"
                    did=="0600"->{ coding=hex; hex }
                    else->hex.chunked(2).map { it.toInt(16).toChar() }.joinToString("").replace(Regex("[^ -~]+")," ").trim().ifEmpty { hex }
                }
                if(did=="F187" && hex.isNotEmpty()) part=value
                if(did=="F189" && hex.isNotEmpty()) revision=value
                if(did=="F190" && validVin(value)) vin=value
                results.add(identity.getValue(did)+" · "+value)
            }
            else->{
                val id=cmd.substring(2,4).toInt(16)
                val freeze=cmd.startsWith("02")
                val prefix=(if(freeze) "42" else "46")+id.hex()+if(freeze) "00" else ""
                val replies=packets(raw).filter { it.startsWith(prefix) }.map { it.drop(prefix.length) }
                if(id%32==0){
                    val page=supported(id,replies.joinToString("\r"){ "41"+id.hex()+it })
                    if(page==null) results.add("Нет карты доступности · "+id.hex())
                    page.orEmpty().filter { it<256 && !(freeze && it==2) }.forEach {
                        pending.add(if(freeze) "02"+it.hex()+"00" else "06"+it.hex())
                    }
                } else if(freeze){
                    val p=Catalog[id]
                    val reading=p.read(replies.joinToString("\r"){ "41"+id.hex()+it })
                    results.add(p.title+" · "+reading.display)
                    if(id==2 && replies.any { it.length>=4 && it.take(4)!="0000" }) pending.add("020000")
                } else results.add(monitor(id,raw))
            }
        }
    }
}

fun estimatedHp(text:String):Double? {
    val maf=text.trim().replace(',','.').toDoubleOrNull() ?: return null
    if(!maf.isFinite() || maf<=0 || maf>655.35) return null
    return maf/0.8
}

fun validVin(value:String)=value.matches(Regex("[A-HJ-NPR-Z0-9]{17}"))
