package com.vagdiagnostic

fun boostReading(bytes:List<Int>):Reading {
    fun pressure(offset:Int)=(bytes[offset]*256+bytes[offset+1])/32.0
    val target=if(bytes[0] and 1!=0) pressure(1) else null
    val actual=if(bytes[0] and 2!=0) pressure(3) else null
    fun show(v:Double?)=v?.let { number(it)+" кПа" } ?: "—"
    val diff=if(target!=null && actual!=null) "\nΔ "+show(actual-target) else ""
    return Reading("Задано "+show(target)+"\nФакт "+show(actual)+diff,actual)
}

// Legacy VCDS CSV, explicit group headers. Use a single row for each pair of measurements.
fun engineLog(input:String):String {
    val rows=input.lines()
    val group=Regex("""(?i)(?:Group|Группа)\s+[A-CА-В]\s*:""")
    val header=rows.indexOfFirst { group.containsMatchIn(it) }
    if(header<0) return "Не найден заголовок Group A: или Группа A:"
    val sep=listOf('\t',';',',').maxByOrNull { ch->rows[header].count { it==ch } }!!
    fun fields(line:String)=line.split(sep).map { it.trim(' ','"','\'') }
    val titles=fields(rows[header])
    val output=mutableListOf<String>()
    for(i in titles.indices){
        if(!group.matches(titles[i])) continue
        val id=titles.getOrNull(i+1)?.toIntOrNull() ?: continue
        if(id !in listOf(20,91,115)) continue
        var n=0
        var delta=0.0
        var last=listOf<Double>()
        val max=DoubleArray(4)
        for(line in rows.drop(header+1)){
            if(group.containsMatchIn(line)) break
            val cells=fields(line)
            fun value(j:Int)=cells.getOrNull(j)?.replace(',','.')?.toDoubleOrNull()?.takeIf { it.isFinite() }
            if(value(i)==null) continue
            val values=(1..4).mapNotNull { value(i+it) }
            if(values.size!=4) continue
            last=values
            n++
            for(k in 0..3) max[k]=maxOf(max[k],kotlin.math.abs(values[k]))
            delta=maxOf(delta,kotlin.math.abs(values[3]-values[2]))
        }
        if(n==0) continue
        val result=if(id==20){
            "020 · Максимальная коррекция по модулю\n"+max.indices.joinToString("\n"){ k->
                "Цилиндр "+(k+1)+" · "+number(max[k])+"°"
            }
        } else {
            val unit=if(id==115) " мбар" else "°"
            val name=if(id==115) "115 · Наддув" else "091 · Фазы впуска"
            name+" · последняя строка\nЗадано "+number(last[2])+unit+" · факт "+number(last[3])+unit+
                "\nМакс. |Δ| за запись "+number(delta)+unit
        }
        output.add(result+"\nСтрок · "+n)
    }
    return output.joinToString("\n\n").ifEmpty { "Нет полных числовых строк групп 020, 091 или 115" }
}