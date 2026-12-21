package com.vagdiagnostic

// Public Ross-Tech Wiki cross-references. These are legacy aliases, not UDS event IDs.
private val extraFaults=mapOf(
    "P2015" to "Заслонки впуска · недостоверное положение, ряд 1 (VAG 18447)",
    "P2187" to "Бедная смесь на холостом ходу, ряд 1 (VAG 18619)",
    "P2279" to "Негерметичность впуска (VAG 18711)",
    "P2188" to "Богатая смесь на холостом ходу, ряд 1",
    "P0088" to "Давление в рампе выше нормы",
    "P0191" to "Датчик давления в рампе · диапазон сигнала",
    "P2293" to "Регулятор давления топлива 2 · отклонение",
    "P0100" to "Цепь расходомера воздуха",
    "P0102" to "Расходомер · низкий сигнал",
    "P0103" to "Расходомер · высокий сигнал",
    "P0106" to "Датчик давления во впуске · диапазон сигнала",
    "P0116" to "Датчик температуры ОЖ · диапазон сигнала",
    "P0128" to "Температура ОЖ ниже порога термостата",
    "P0130" to "Цепь первого лямбда-зонда, ряд 1",
    "P0136" to "Цепь второго лямбда-зонда, ряд 1",
    "P0010" to "Цепь привода фаз впуска, ряд 1",
    "P0011" to "Фазы впуска · чрезмерное опережение, ряд 1",
    "P0012" to "Фазы впуска · чрезмерное запаздывание, ряд 1",
    "P0327" to "Датчик детонации 1 · низкий сигнал",
    "P0335" to "Цепь датчика положения коленвала",
    "P0341" to "Датчик распредвала A · диапазон сигнала, ряд 1",
    "P0441" to "Неверный поток продувки адсорбера",
    "P0455" to "Крупная утечка в системе улавливания паров топлива",
    "P0506" to "Обороты холостого хода ниже заданных",
    "P0562" to "Низкое напряжение питания",
    "P0563" to "Высокое напряжение питания",
    "P2004" to "Заслонки впуска застряли открытыми, ряд 1",
    "P2006" to "Заслонки впуска застряли закрытыми, ряд 1",
    "P2261" to "Перепускной клапан турбины · механическая неисправность",
    "P2563" to "Датчик положения привода наддува · диапазон сигнала",
    "U0100" to "Потеря связи с блоком двигателя",
    "U0101" to "Потеря связи с блоком трансмиссии",
    "U0121" to "Потеря связи с ABS"
)
fun extraFault(code:String)=extraFaults[code] ?: "Нет точного описания · сверьте с VCDS"

private val flags=listOf("тест не пройден","сбой в этом цикле","ожидающая","подтверждена",
    "тест не завершён после сброса","сбой после сброса","тест не завершён в этом цикле","запрос индикатора")
private val hexLine=Regex("[0-9A-F]+")
private fun udsPacket(raw:String):String? {
    val rows=raw.uppercase().lines().map { it.replace(" ","").trim('>','\t') }.filter { it.isNotBlank() }
    if(rows.size==1) return rows.first().takeIf { hexLine.matches(it) && it.length%2==0 }
    val len=rows.firstOrNull()?.takeIf { it.length==3 && hexLine.matches(it) }?.toInt(16) ?: return null
    val data=StringBuilder()
    for((i,row) in rows.drop(1).withIndex()){
        val prefix=(i%16).toString(16).uppercase()+":"
        if(!row.startsWith(prefix)) return null
        val part=row.drop(prefix.length)
        if(!hexLine.matches(part) || part.length%2!=0 || data.length>=len*2) return null
        data.append(part)
    }
    return data.toString().takeIf { it.length>=len*2 && it.drop(len*2).all { c->c=='0' } }?.take(len*2)
}

class FaultMemory {
    private var format=""
    private var count:Int?=null
    fun summary(raw:String){
        val s=udsPacket(raw) ?: return
        if(s.length==12 && s.startsWith("5901")){
            format=s.substring(6,8)
            count=s.takeLast(4).toInt(16)
        }
    }
    fun report(raw:String):String {
        val s=udsPacket(raw)
        val head="01 · Память двигателя UDS\n"
        if(s!=null && s.startsWith("7F19") && s.length==6)
            return head+"ЭБУ отклонил запрос · NRC "+s.takeLast(2)
        if(s==null || !s.startsWith("5902") || s.length<6 || (s.length-6)%8!=0)
            return head+"Память не прочитана · нет полного ответа. Проверьте «Ответы ЭБУ»."
        val mask=s.substring(4,6).toInt(16)
        val records=s.drop(6).chunked(8)
        val note=when {
            mask==0->"ЭБУ не сообщил поддерживаемые статусы"
            count!=null && count!=records.size->"Число записей изменилось или ответ неполный · ожидалось "+count
            records.isEmpty()->"По поддерживаемым статусам кодов нет"
            else->"Записей · "+records.size
        }
        return head+note+records.joinToString("") { r->
            val dtc=r.take(6)
            val status=r.takeLast(2).toInt(16) and mask
            val labels=flags.filterIndexed { i,_-> (status and (1 shl i))!=0 }
            val decoded=if(format=="00" || format=="04"){
                val n=r.first().digitToInt(16)
                val code="PCBU"[n/4].toString()+(n%4)+r.substring(1,4)
                code+" "+r.substring(4,6)+" · "+faultName(code)+"\n"
            } else "Нужна таблица ЭБУ · формат "+format.ifEmpty { "неизвестен" }+"\n"
            "\n\n"+decoded+"DTC "+dtc+" · статус "+r.takeLast(2)+"\n"+labels.joinToString(", ")
        }
    }
}

// Parse the engine section only. Never associate a UDS event number with a P-code by arithmetic.
fun vcdsLabels(input:String):Map<String,String>{
    val address=Regex("""(?i)^(?:Address|Адрес|Адресный блок)\s+([0-9a-f]{2})\b""")
    val title=Regex("""^\d{4,7}\s*[-–:]\s*(.{2,180})$""")
    val code=Regex("""(?i)^([PCBU][0-3][0-9A-F]{3})\b""")
    val rows=input.lines().map { it.trim() }
    var engine=rows.none { address.containsMatchIn(it) }
    var description=""
    val result=linkedMapOf<String,String>()
    for(row in rows){
        val block=address.find(row)
        if(block!=null){
            engine=block.groupValues[1]=="01"
            description=""
        } else if(engine && row.isNotEmpty()){
            val c=code.find(row)?.value?.uppercase()
            if(c!=null && description.isNotBlank()) result[c]=description
            description=title.matchEntire(row)?.groupValues?.get(1).orEmpty()
        }
    }
    return result
}
