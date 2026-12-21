package com.vagdiagnostic

import org.junit.Test
import org.junit.Assert.*

class DtcBookTest {
    @Test fun integrity(){
        val rows=DtcBook.entries
        assertTrue(rows.size>=9927)
        assertEquals(rows.size,rows.distinctBy { it.code }.size)
        assertTrue(rows.all { it.code.matches(Regex("([PCBU][0-3][0-9A-F]{3}|[0-9]{5})")) && it.title.isNotBlank() })
        assertTrue(rows.count { it.family=="VW" }>=528)
        assertTrue(rows.filter { it.family=="VW" }.all { Regex("[А-Яа-я]").containsMatchIn(it.title) })
        assertTrue(DtcBook.resource("notice.txt").use { it.readText() }.contains("MIT License"))
    }
    @Test fun lookup(){
        for(s in listOf("P0299","р0299","16683","000665","наддув недостаточ"))
            assertEquals("P0299",DtcBook.search(s,true).first().code)
        assertEquals("00778",DtcBook.search("G85",true).first().code)
        assertTrue(faultName("P1570").contains("17978"))
        assertTrue(faultName("P17BF").contains("DSG"))
        assertNull(DtcBook.get("000665"))
        assertNull(DtcBook.get("030100"))
        assertTrue(faultName("PFFFF").contains("Нет точного"))
    }
    @Test fun realReports(){
        val d=Diagnostic(Task.CODES)
        d.accept("03","430215700299")
        assertTrue(d.report().contains("17978"))
        assertTrue(d.report().contains("16683"))
        val m=FaultMemory()
        m.summary("5901FF000001")
        assertTrue(m.report("5902FF15700008").contains("Иммобилайзер"))
    }
}