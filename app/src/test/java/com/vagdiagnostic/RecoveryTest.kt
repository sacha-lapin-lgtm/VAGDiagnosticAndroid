package com.vagdiagnostic

import org.junit.Test
import org.junit.Assert.*

class RecoveryTest {
    @Test fun dsgNoDataAndUnsupportedFilterReset(){
        val d=Diagnostic(Task.MODULES,listOf(Module.DSG))
        val commands=mutableListOf<String>()
        while(true){
            val q=d.next() ?: break
            commands.add(q)
            d.accept(q,when(q){
                "ATDPN"->"A6"
                "ATCRA"->"?"
                "ATAR"->"AT AR\rOK\r"
                else->if(q.startsWith("AT")) "OK" else "NO DATA"
            })
        }
        assertEquals(listOf("ATCRA","ATAR","ATSH7DF"),commands.takeLast(3))
        assertFalse(d.restoreFailed)
        assertTrue(d.report().contains("Нет распознанного"))
        val r=Recovery(false)
        assertEquals("0100",r.next())
        r.accept("0100","41 00 BE 3E B8 13")
        assertTrue(r.ok)
        assertNull(r.next())
    }
    @Test fun oneResetOnly(){
        for(ok in listOf(true,false)){
            val r=Recovery(false)
            r.accept(r.next()!!,"NO DATA")
            val sent=mutableListOf<String>()
            while(true){
                val q=r.next() ?: break
                sent.add(q)
                assertTrue(sent.size<=7)
                r.accept(q,when(q){
                    "ATZ"->"ELM327"
                    "0100"->if(ok) "4100BE3EB813" else "NO DATA"
                    else->"OK"
                })
            }
            assertEquals(elmStartup,sent)
            assertFalse("04" in sent)
            assertEquals(ok,r.ok)
            assertEquals(!ok,r.failure.isNotEmpty())
        }
    }
    @Test fun stopIfAdapterRejectsSetup(){
        val r=Recovery(true)
        assertEquals("ATZ",r.next())
        r.accept("ATZ","ELM327")
        r.accept(r.next()!!,"?")
        assertFalse(r.ok)
        assertTrue(r.failure.contains("ATE0"))
        assertNull(r.next())
    }
}