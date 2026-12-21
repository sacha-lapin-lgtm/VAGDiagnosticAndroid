package com.vagdiagnostic

val elmStartup=listOf("ATZ","ATE0","ATL0","ATS0","ATH0","ATSP0","0100")

// Start only after the previous ELM prompt. Never repeat the user's diagnostic job.
class Recovery(forceReset:Boolean){
    private val pending=ArrayDeque<String>()
    private var reset=false
    var ok=false
        private set
    var failure=""
        private set
    init {
        if(forceReset) restart() else pending.add("0100")
    }
    private fun restart(){
        pending.clear()
        reset=true
        pending.addAll(elmStartup)
    }
    fun next()=pending.removeFirstOrNull()
    fun accept(cmd:String,raw:String){
        when(cmd){
            "ATZ"->Unit
            "0100"->{
                val ids=supported(0,raw)
                if(ids?.any { it in 1..31 }==true) ok=true
                else if(!reset) restart()
                else failure="ЭБУ не ответил на 0100"
            }
            else->if(raw.uppercase().lines().none { it.trim()=="OK" }){
                pending.clear()
                failure="Нет подтверждения "+cmd
            }
        }
    }
}