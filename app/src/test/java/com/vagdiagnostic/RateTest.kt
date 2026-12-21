package com.vagdiagnostic

import org.junit.Test
import org.junit.Assert.*

class RateTest {
    @Test fun comparison(){
        val text=compareFaults(mapOf("P0301" to "A","P0302" to "B"),
            "P0301 · X\nP0301 01 · X\nP0299 00 · Y\nDTC 000100")
        assertTrue(text.contains("Только в отчёте VCDS (1)\nP0302"))
        assertTrue(text.contains("Только в приложении (1)\nP0299"))
        assertTrue(text.contains("Совпали (1)\nP0301"))
    }
    @Test fun rolling(){
        val r=Rate()
        assertNull(r.sample(0))
        assertEquals(2.0,r.sample(500)!!,0.001)
        for(i in 1..8) r.sample(500L+i*100)
        assertEquals(10.0,r.sample(1400)!!,0.001)
        assertNull(r.sample(1400))
        assertNull(r.sample(40000))
    }
}