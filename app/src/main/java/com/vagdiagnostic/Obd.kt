package com.vagdiagnostic

enum class Sensor(val cmd:String, val title:String, val unit:String) {
    MAF("0110","Расход воздуха","г/с"), RPM("010C","Обороты","об/мин"),
    STFT("0106","STFT","%"), LTFT("0107","LTFT","%"),
    MAP("010B","MAP абс.","кПа"), TEMP("0105","Охлаждение","°C");

    fun decode(raw:String):Double? {
        val key = "41"+cmd.takeLast(2)
        val data = frames(raw).firstOrNull { it.startsWith(key) }?.drop(4) ?: return null
        val len = if (this==MAF || this==RPM) 4 else 2
        if(data.length < len) return null
        val n = data.take(len).toIntOrNull(16) ?: return null
        return when(this) {
            MAF -> n/100.0
            RPM -> n/4.0
            STFT,LTFT -> (n-128)*100.0/128
            MAP -> n.toDouble()
            TEMP -> n-40.0
        }
    }
}

private fun frames(raw:String) = raw.uppercase().lines().map {
    it.replace("SEARCHING...","").replace(" ","").trim('>','\t')
}.filter { it.matches(Regex("[0-9A-F]+")) }

// Mode 03 on CAN, headers off. Reject incomplete or ambiguous replies.
fun codes(raw:String):List<String>? {
    val result = mutableSetOf<String>()
    val replies = frames(raw).filter { it.startsWith("43") }
    if(replies.isEmpty() || ':' in raw) return null
    for(line in replies) {
        if(line.length<4) return null
        val count = line.substring(2,4).toInt(16)
        val rest = line.drop(4)
        if(rest.length < count*4 || rest.drop(count*4).any { it!='0' }) return null
        for(pair in rest.take(count*4).chunked(4)) {
            if(pair=="0000") return null
            val n = pair.first().digitToInt(16)
            result += "PCBU"[n/4].toString() + (n%4) + pair.drop(1)
        }
    }
    return result.toList()
}
