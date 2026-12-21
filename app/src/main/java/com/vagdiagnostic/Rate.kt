package com.vagdiagnostic

// Last eight intervals between valid numeric readings, elapsed time in milliseconds.
class Rate {
    private val times=ArrayDeque<Long>()
    fun sample(now:Long):Double? {
        val previous=times.lastOrNull()
        if(previous!=null && (now<=previous || now-previous>30000)) times.clear()
        times.addLast(now)
        if(times.size>9) times.removeFirst()
        if(times.size<2) return null
        return (times.size-1)*1000.0/(now-times.first())
    }
}