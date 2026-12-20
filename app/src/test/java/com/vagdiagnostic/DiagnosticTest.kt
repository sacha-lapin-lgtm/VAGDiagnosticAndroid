package com.vagdiagnostic
import org.junit.Test
import org.junit.Assert.*

class DiagnosticTest {
    @Test fun gates(){
        for(speed in listOf("NO DATA","410D00\r410D02","7F0112","")){
            val d=Diagnostic(Task.CLEAR)
            d.accept(d.next()!!,speed)
            assertNull(d.next())
        }
        val d=Diagnostic(Task.CLEAR)
        d.accept(d.next()!!,"410D00")
        d.accept(d.next()!!,"410C0B40")
        assertNull(d.next())
        assertTrue(d.extraConfirmation)
        val moving=Diagnostic(Task.CLEAR)
        moving.accept(moving.next()!!,"410D10")
        moving.accept(moving.next()!!,"410C0000")
        assertTrue(moving.extraConfirmation)
        assertNull(moving.next())
        val confirmed=Diagnostic(Task.CONFIRMED_CLEAR)
        confirmed.accept(confirmed.next()!!,"410D10")
        confirmed.accept(confirmed.next()!!,"410C0B40")
        assertEquals("04",confirmed.next())
        confirmed.accept("04","7F0422")
        assertTrue(confirmed.report().contains("отказал"))
        assertEquals("03",confirmed.next())
        val ok=Diagnostic(Task.CLEAR)
        ok.accept(ok.next()!!,"410D00")
        ok.accept(ok.next()!!,"410C0000")
        assertEquals("04",ok.next())
        ok.accept("04","44")
        assertEquals("03",ok.next())
    }
    @Test fun misfire(){
        assertTrue(monitor(163,"00A\r0:46A30C240003\r1:0000FFFF").contains("цикл · 3"))
        assertTrue(monitor(163,"NO DATA").contains("нет данных"))
        assertFalse(monitor(163,"46A30C0100030000FFFF").contains("цикл · 3"))
        assertEquals(listOf("P0302"),readDtc("47","47010302"))
        assertEquals(listOf("P0301","P0302","P0303","P0304"),readDtc("43","00A\r0:430403010302\r1:03030304"))
    }
    @Test fun vag(){
        val d=Diagnostic(Task.VAG)
        d.accept(d.next()!!,"A6")
        assertEquals("ATSH7E0",d.next())
        d.accept("ATSH7E0","OK")
        while(true){
            val c=d.next() ?: break
            if(c=="ATSH7DF"){ d.accept(c,"OK"); break }
            assertTrue(c.startsWith("22"))
            d.accept(c,if(c=="220600") "620600001234" else "NO DATA")
        }
        assertEquals("001234",d.coding)
        assertFalse(d.restoreFailed)
        assertNull(d.next())
    }
    @Test fun vin(){
        val d=Diagnostic(Task.INFO)
        d.accept("0902","4902013132333435363738394142434445464748")
        assertEquals("123456789ABCDEFGH",d.vin)
        assertFalse(validVin("123"))
    }
    @Test fun maf(){
        assertEquals(150.0,estimatedHp("120,0")!!,0.01)
        assertNull(estimatedHp("NaN"))
        assertNull(estimatedHp("-1"))
    }
}
