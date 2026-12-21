package com.vagdiagnostic

import org.junit.Test
import org.junit.Assert.*

class ModulesTest {
    private fun runScan(d:Diagnostic,reply:(String)->String):List<String>{
        val sent=mutableListOf<String>()
        while(true){
            val q=d.next() ?: return sent
            assertTrue(sent.size<300)
            assertTrue(q.startsWith("AT") || q in setOf("22F187","22F189","220600","1901FF","1902FF"))
            sent.add(q)
            d.accept(q,if(q=="ATDPN") "A6" else reply(q))
        }
    }
    @Test fun allTargets(){
        val d=Diagnostic(Task.MODULES,Module.values().toList())
        val sent=runScan(d){ q->when(q){
            "22F187"->"62F187414243"
            "22F189"->"62F18930303430"
            "220600"->"00B\r0:620600020300\r1:0C24070160"
            "1901FF"->"5901FF000001"
            "1902FF"->"5902FF03010009"
            else->"OK"
        }}
        assertEquals(14,sent.count { it=="ATSH7DF" })
        assertEquals(14,d.scan!!.codes.size)
        assertEquals("0203000C24070160",d.scan!!.codes.last().hex)
        assertTrue(d.report().contains("P0301"))
        assertTrue(sent.contains("ATCRA77D"))
        assertEquals("ATSH7DF",sent.last())
        assertFalse(d.restoreFailed)
    }
    @Test fun adapterFailure(){
        val d=Diagnostic(Task.MODULES,listOf(Module.ABS,Module.DSG))
        val sent=runScan(d){ if(it=="ATCRA77D" || it=="ATCRA" || it=="ATAR") "?" else "OK" }
        assertTrue(sent.all { it.startsWith("AT") })
        assertTrue(d.restoreFailed)
        assertEquals("ATSH7DF",sent.last())
    }
    @Test fun noData(){
        val d=Diagnostic(Task.MODULES,listOf(Module.DSG))
        runScan(d){if(it.startsWith("AT")) "OK" else "NO DATA"}
        assertTrue(d.report().contains("Нет распознанного"))
        assertTrue(d.scan!!.codes.isEmpty())
    }
    @Test fun codeImport(){
        val c=readCoding("Address 01: Engine\nPart No SW: 3T0 907 115 F    HW: A\nComponent: TSI 0040\nCoding: 0203000C24070160\nAddress 09: BCM\nCoding: aabbccdd")
        assertEquals(2,c.size)
        assertEquals("0040",c.first().version)
        assertEquals("3T0 907 115 F",c.first().part)
        assertEquals(Module.BCM,c.last().module)
        assertNull(parseHex("12X3"))
        assertNull(parseHex("123"))
        assertEquals(listOf("0.0","0.7","1.1"),bitChanges("0002","8100"))
        assertEquals(mapOf("6.0" to "CCS","1.7" to "Test"),bitLabels("LC,06,0,CCS\n1.7=Test\n8.0=bad\n2.8=bad",8))
    }
}