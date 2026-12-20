package com.vagdiagnostic
import org.junit.Test
import org.junit.Assert.*

class ObdTest {
    @Test fun sensors() {
        assertEquals(1.82, Sensor.MAF.decode("0110\r41 10 00 B6\r>")!!,0.001)
        assertEquals(720.0,Sensor.RPM.decode("410C0B40")!!,0.01)
        assertEquals(-6.25,Sensor.STFT.decode("410678")!!,0.01)
        assertEquals(90.0,Sensor.TEMP.decode("410582")!!,0.01)
        assertNull(Sensor.MAF.decode("411000"))
        assertNull(Sensor.MAP.decode("NO DATA"))
    }
    @Test fun troubleCodes() {
        assertEquals(listOf("P0171","P0302"), codes("43 02 01 71 03 02"))
        assertEquals(emptyList<String>(),codes("4300"))
        assertNull(codes("43020171"))
        assertNull(codes("NO DATA"))
    }
}