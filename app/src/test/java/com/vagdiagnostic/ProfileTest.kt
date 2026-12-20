package com.vagdiagnostic
import org.junit.Test
import org.junit.Assert.*

class ProfileTest {
    @Test fun versionCheck(){
        val d=Diagnostic(Task.VAG)
        d.accept("22F187","62F18733543020393037203131352046")
        d.accept("22F189","NO DATA")
        assertTrue(d.profile().contains("не полностью"))
        d.accept("22F189","62F18930303430")
        assertTrue(d.profile().contains("Номер и версия ПО совпадают"))
        d.accept("22F189","62F18930303431")
        assertTrue(d.profile().contains("расхождение"))
    }
    @Test fun calId(){
        val d=Diagnostic(Task.INFO)
        d.accept("0904","4904013354303930373131354630303430")
        assertTrue(d.profile().contains("CAL ID совпадает"))
        d.accept("0904","NO DATA")
        assertFalse(d.profile().contains("CAL ID совпадает"))
    }
}
