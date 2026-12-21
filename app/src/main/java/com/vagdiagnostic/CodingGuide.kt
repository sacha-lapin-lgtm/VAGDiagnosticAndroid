package com.vagdiagnostic

// Reference only. Source: https://only-skoda.ru/_fr/8/VCDS-VAG.pdf, sections 1.25–1.42 and LCode example.
val referenceBits=mapOf(
    Module.ENGINE to linkedMapOf(
        "6.0" to "Наличие обычного круиз-контроля",
        "6.1" to "Наличие адаптивного круиз-контроля",
        "6.2" to "Регулируемая подвеска",
        "6.3" to "Тягово-сцепное устройство"),
    Module.BCM to linkedMapOf(
        "12.1" to "Отключение ДХО при дальнем свете",
        "14.0" to "Передние противотуманные фары",
        "14.2" to "Отключение ПТФ при дальнем свете",
        "14.7" to "Подсветка поворота через ПТФ",
        "15.3" to "Отключение ДХО при аварийной сигнализации",
        "16.1" to "Сигнал резкого торможения стоп-сигналами",
        "16.2" to "Сигнал резкого торможения поворотниками",
        "17.0" to "Учёт поворотника при работе Corner",
        "17.5" to "Сопровождающее освещение Coming Home",
        "17.6" to "Встречающее освещение Leaving Home",
        "17.7" to "Отключение проверки подсветки номера",
        "20.1" to "Свет в салоне при открытии багажника",
        "25.3" to "Отключение проверки подсветки ног",
        "26.6" to "Подсветка поворотов при заднем ходе",
        "27.2" to "Отключение проверки ДХО")
)
fun parseHex(value:String):String?=value.uppercase().replace(Regex("""\s"""),"")
    .takeIf { it.length in 2..512 && it.length%2==0 && it.matches(Regex("[A-F0-9]+")) }

fun bitChanges(before:String,after:String):List<String>{
    require(before.length==after.length)
    return before.chunked(2).flatMapIndexed { i,s->
        val old=s.toInt(16)
        val new=after.substring(i*2,i*2+2).toInt(16)
        (0..7).filter { (old xor new) and (1 shl it)!=0 }.map { "$i.$it" }
    }
}

// Plain-text labels only. Also accepts standard single-bit LC,byte,bit,description lines.
fun bitLabels(text:String,size:Int):Map<String,String>{
    val rule=Regex("""(?i)^(?:LC,)?([0-9]{1,3})[.,]([0-7])[,=]\s*(.{1,180})$""")
    val labels=linkedMapOf<String,String>()
    for(line in text.lines()){
        val m=rule.matchEntire(line.trim())?.groupValues ?: continue
        val byte=m[1].toInt()
        if(byte<size) labels["$byte."+m[2]]=m[3].trim()
    }
    return labels
}
fun readCoding(text:String):List<Coding>{
    val address=Regex("""(?i)^(?:Address|Адрес|Адресный блок)\s+([0-9a-f]{2})\b""")
    val field=Regex("""(?i)^(?:Coding|Кодировка|Кодирование)\s*:\s*([0-9A-F ]+)$""")
    val number=Regex("""(?i)(?:Part No SW|Part No|Номер детали ПО|Номер детали)\s*:\s*(.+?)(?:\s+HW:|\s+АО:|$)""")
    val version=Regex("""(?i)^(?:Component|Компонент):.*\s([0-9]{4})$""")
    var module:Module?=null
    var part=""
    var sw=""
    val output=mutableListOf<Coding>()
    for(x in text.lines()){
        val line=x.trim()
        val addr=address.find(line)
        if(addr!=null){
            module=Module.values().firstOrNull { it.addr==addr.groupValues[1].uppercase() }
            part=""; sw=""
            continue
        }
        val m=module ?: continue
        number.find(line)?.let { part=it.groupValues[1].trim().take(60) }
        version.matchEntire(line)?.let { sw=it.groupValues[1] }
        val hex=field.matchEntire(line)?.groupValues?.get(1)?.let(::parseHex) ?: continue
        if(hex.length>=8) output.add(Coding(m,part,sw,hex))
        module=null
    }
    return output
}