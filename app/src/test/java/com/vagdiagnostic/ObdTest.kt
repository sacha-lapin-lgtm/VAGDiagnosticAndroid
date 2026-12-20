package com.vagdiagnostic
import org.junit.Test
import org.junit.Assert.*

class ObdTest {
    @Test fun sensors(){
        assertEquals(1.82,Catalog[16].read("0110\r41 10 00 B6\r>").value!!,0.001)
        assertEquals(720.0,Catalog[12].read("410C0B40").value!!,0.01)
        assertEquals(-6.25,Catalog[6].read("410678").value!!,0.01)
        assertEquals(90.0,Catalog[5].read("410582").value!!,0.01)
        assertNull(Catalog[16].read("411000").value)
        assertNull(Catalog[11].read("NO DATA").value)
        assertEquals(14.0,Catalog[66].read("414236B0").value!!,0.001)
        assertEquals(-1.0,Catalog[50].read("4132FFFC").value!!,0.001)
        assertEquals(1.0,Catalog[36].read("412480001000").value!!,0.001)
        assertEquals("HEX 01 AB",Catalog[221].read("41DD01AB").display)
    }
    @Test fun extendedFrames(){
        val egt=Catalog[120]
        assertEquals("1 · 60 °C",egt.read("00B\r0:41780103E800\r1:0000000000\r>").display)
        assertEquals("Нет разбора",egt.read("00B\r0:41780103E800\r>").display)
        assertNull(Catalog[164].read("41A400001000").value)
        assertEquals(4.096,Catalog[164].read("41A402001000").value!!,0.001)
    }
    @Test fun pages(){
        assertEquals(listOf(1,12,16,32),supported(0,"0100\rSEARCHING...41 00 80 11 00 01\r>"))
        assertEquals(listOf(33,63),supported(32,"412080000000\r412000000002"))
        assertNull(supported(32,"4100FFFFFFFF"))
        assertNull(supported(0,"4100FF"))
        assertEquals(listOf(225,255),supported(224,"41E080000002"))
    }
    @Test fun shortenedFrames(){
        for(id in 1..255){
            val p=Catalog[id]
            val raw="41"+id.hex()
            assertNull(p.read(raw).value)
            assertTrue(p.read(raw+"FF".repeat(p.size)).display.isNotBlank())
        }
    }
    @Test fun troubleCodes() {
        assertEquals(listOf("P0171","P0302"), codes("43 02 01 71 03 02"))
        assertEquals(emptyList<String>(),codes("4300"))
        assertNull(codes("43020171"))
        assertNull(codes("NO DATA"))
    }
}