package com.vagdiagnostic

fun compareFaults(labels:Map<String,String>,report:String):String{
    val code=Regex("""(?m)^([PCBU][0-3][0-9A-F]{3})(?: [0-9A-F]{2})? · """)
    val actual=code.findAll(report).map { it.groupValues[1] }.toSortedSet()
    val fromScan=labels.keys.toSortedSet()
    fun section(name:String,items:Set<String>):String {
        val lines=items.joinToString("\n"){ it+" · "+(labels[it] ?: faultName(it)) }
        return name+" ("+items.size+")\n"+lines.ifEmpty { "—" }
    }
    return listOf(
        section("Только в отчёте VCDS",fromScan-actual),
        section("Только в приложении",actual-fromScan),
        section("Совпали",actual.intersect(fromScan)),
        "Сравниваются только распознанные пятизначные коды. Время чтения и доступность протоколов могут различаться. Записи без P/B/C/U-кода не сравниваются."
    ).joinToString("\n\n")
}