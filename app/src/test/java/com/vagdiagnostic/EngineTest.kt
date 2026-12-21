package com.vagdiagnostic

import org.junit.Test
import org.junit.Assert.*

class EngineTest {
    @Test fun boost(){
        val r=Catalog[112].read("00C\r0:4170030C800F\r1:000000000000")
        assertEquals(120.0,r.value!!,0.01)
        assertTrue(r.display.contains("Δ 20"))
        assertNull(Catalog[112].read("4170010C800F000000000000").value)
        assertNull(Catalog[112].read("41700300").value)
    }
    @Test fun csv(){
        val report=engineLog(" ;Group A:;'020;;;;Group B:;'115\n;0,2;1;2;-3;4;0,3;3000;78;1800;1750")
        assertTrue(report.contains("Цилиндр 3 · 3°"))
        assertTrue(report.contains("50 мбар"))
        assertTrue(engineLog(",Group A:,'091\n,1,1000,10,ON,4").contains("Нет полных"))
    }
}