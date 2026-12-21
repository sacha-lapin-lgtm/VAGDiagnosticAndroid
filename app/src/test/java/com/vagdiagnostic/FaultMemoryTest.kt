package com.vagdiagnostic

import org.junit.Test
import org.junit.Assert.*

class FaultMemoryTest {
    @Test fun scanAndRestore(){
        val d=Diagnostic(Task.CODES)
        val answers=linkedMapOf("03" to "43010171","07" to "4700","0A" to "4A00","ATDPN" to "A6",
            "ATSH7E0" to "OK","1901FF" to "5901FF000002","1902FF" to "00B\r0:5902FF201500\r1:0903020004",
            "ATSH7DF" to "OK")
        for((cmd,raw) in answers){
            assertEquals(cmd,d.next())
            d.accept(cmd,raw)
        }
        assertNull(d.next())
        assertFalse(d.restoreFailed)
        for(word in listOf("P0171","P2015","18447","P0302","ожидающая","подтверждена"))
            assertTrue(d.report().contains(word))
    }
    @Test fun incompleteAndNegative(){
        val m=FaultMemory()
        m.summary("5901FF000001")
        for(s in listOf("NO DATA","00B\r0:5902FF201500","5902FF01","5902FF\r5902FF"))
            assertTrue(m.report(s).contains("не прочитана"))
        assertTrue(m.report("7F1911").contains("NRC 11"))
        assertTrue(m.report("5902FF").contains("неполный"))
    }
    @Test fun proprietary(){
        val m=FaultMemory()
        m.summary("5901FF010001")
        val report=m.report("5902FF03020008")
        assertTrue(report.contains("030200"))
        assertFalse(report.contains("P0302"))
    }
    @Test fun unsupported(){
        val d=Diagnostic(Task.CODES)
        d.accept("03","43010301")
        d.accept("ATDPN","A7")
        assertTrue(d.report().contains("P0301"))
        assertFalse(d.report().contains("Кодов нет"))
    }
    @Test fun importEngine(){
        val text="Address 01: Engine\n008213 - Flap position\n P2015 00 [001]\nAddress 02: Transmission\n12345 - Ignore\n P2015 00"
        assertEquals(mapOf("P2015" to "Flap position"),vcdsLabels(text))
        assertEquals(mapOf("P0301" to "Пропуски"),vcdsLabels("Адрес 01: Двигатель\n 16685 - Пропуски\n P0301 - 000"))
    }
}