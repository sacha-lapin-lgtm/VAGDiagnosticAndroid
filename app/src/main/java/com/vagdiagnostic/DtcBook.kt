package com.vagdiagnostic

data class FaultEntry(val code:String,val family:String,val aliases:String,val title:String){
    val numbers=listOf(code,aliases.replace(" "," / ")).filter { it.isNotBlank() }.joinToString(" / ")
    val text=if(aliases.isBlank()) title else "$title (VAG $aliases)"
    val index=(numbers+" "+title+" "+family).lowercase().replace('ё','е')
}

// Numeric identifiers are only resolved in the reference screen, never as raw UDS records.
object DtcBook {
    fun resource(name:String)=checkNotNull(DtcBook::class.java.getResourceAsStream("/dtc/"+name))
        .bufferedReader(Charsets.UTF_8)
    val entries by lazy {
        resource("codes.tsv").useLines { lines->
            lines.filter { it.isNotBlank() }.map { row->
                val f=row.split('\t',limit=4)
                FaultEntry(f[0],f[1],f[2],f[3])
            }.toList()
        }
    }
    private val byCode by lazy { entries.associateBy { it.code } }
    fun get(code:String)=byCode[code.trim().uppercase()]
    fun search(query:String,vagOnly:Boolean=false):List<FaultEntry>{
        val q=query.trim().lowercase().replace('ё','е')
        val normalized=if(q.matches(Regex("[рpсcвbуu][0-3][0-9a-f]{0,3}")))
            q.replace('р','p').replace('с','c').replace('в','b').replace('у','u') else q
        val tokens=normalized.split(Regex("""[\s/]+""")).filter { it.isNotBlank() }
        val exact=normalized.uppercase()
        val hits=entries.filter { item->
            (!vagOnly || item.family!="OBD" || item.aliases.isNotBlank()) &&
            tokens.all { item.index.contains(it) }
        }
        if(exact.length !in 5..6) return hits
        val (first,rest)=hits.partition { it.code==exact || it.aliases.split(' ').contains(exact) }
        return first+rest
    }
}