package com.vagdiagnostic

import org.junit.Test
import org.junit.Assert.*

class EngineFallbackTest {
    private fun replay(d:Diagnostic,restore:String="OK"):List<String>{
        val sent=mutableListOf<String>()
        while(true){
            val q=d.next() ?: return sent
            sent.add(q)
            assertTrue(sent.size<30)
            d.accept(q,when(q){
                "ATDPN"->"A6"
                "ATSH7E0"->"OK"
                "ATSH7DF"->restore
                "ATCRA"->"?"
                "0100"->"4100BE3EB813"
                "0904"->"4904013354303930373131354630303430"
                "03"->"43010302"
                "07"->"4700"
                "0A"->"4A00"
                else->"NO DATA"
            })
        }
    }
    @Test fun scanXNoUds(){
        val d=Diagnostic(Task.MODULES,listOf(Module.ENGINE))
        assertEquals(listOf("ATDPN","ATSH7E0","22F187","22F189","220600","1901FF","1902FF",
            "ATSH7DF","0100","0902","0904","090A","03","07","0A"),replay(d))
        assertFalse(d.restoreFailed)
        for(word in listOf("Нет распознанного","OBD-II отвечает","3T0907115F0040","P0302"))
            assertTrue(d.report().contains(word))
        assertTrue(d.scan!!.codes.isEmpty())
    }
    @Test fun noBroadcastUntilRestored(){
        val d=Diagnostic(Task.MODULES,listOf(Module.ENGINE))
        assertEquals("ATSH7DF",replay(d,"?").last())
        assertTrue(d.restoreFailed)
        assertFalse(d.obdFallback)
    }
    @Test fun identityOnly(){
        val d=Diagnostic(Task.VAG)
        val sent=replay(d)
        assertTrue("0904" in sent)
        assertFalse("03" in sent)
        assertTrue(d.coding.isBlank())
    }
}