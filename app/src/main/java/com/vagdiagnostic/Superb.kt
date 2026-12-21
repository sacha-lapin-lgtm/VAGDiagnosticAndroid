package com.vagdiagnostic

import android.content.Context
import android.graphics.*
import android.view.View

// Side profile in a fixed 480 x 138 drawing area.
class Superb(context:Context):View(context){
    private fun outline(spec:String):Path {
        val parts=Regex("[MLQZ]|[0-9]+").findAll(spec).map { it.value }.iterator()
        fun n()=parts.next().toFloat()
        return Path().apply {
            while(parts.hasNext()){
                when(parts.next()){
                    "M"->moveTo(n(),n())
                    "L"->lineTo(n(),n())
                    "Q"->quadTo(n(),n(),n(),n())
                    "Z"->close()
                }
            }
        }
    }
    override fun onDraw(c:Canvas){
        val s=minOf(width/480f,height/138f)
        c.save()
        c.translate((width-480*s)/2f,(height-138*s)/2f)
        c.scale(s,s)
        val p=Paint(Paint.ANTI_ALIAS_FLAG)
        fun color(str:String){p.shader=null;p.color=Color.parseColor("#"+str)}
        fun shape(svg:String,shade:String){
            color(shade)
            c.drawPath(outline(svg),p)
        }
        color("0d171a")
        c.drawOval(24f,112f,462f,130f,p)
        p.shader=LinearGradient(0f,20f,0f,112f,intArrayOf(0xff91b7c1.toInt(),0xffe6f4f6.toInt(),0xff738e9b.toInt(),0xff354956.toInt(),0xff839fab.toInt()),floatArrayOf(0f,.45f,.52f,.89f,1f),Shader.TileMode.CLAMP)
        c.drawPath(outline("M15 92 L21 69 Q27 62 110 54 L173 22 Q198 10 298 17 Q323 18 372 48 L449 53 L454 74 L459 82 L455 101 L414 107 L72 109 L16 103 Z"),p)
        shape("M124 54 L178 24 Q206 14 292 20 Q318 21 355 48 Z","10252f")
        shape("M149 51 L186 26 L226 22 L192 51 Z M253 23 L292 24 L311 29 L289 49 L245 49 Z","28414d")
        shape("M226 20 L236 20 L235 52 L222 52 Z M300 21 L305 23 L319 50 L314 50 Z","536b74")
        shape("M18 72 L67 69 L55 79 L19 80 Z","e1fffa")
        shape("M18 88 L48 87 L39 98 L16 97 Z","112329")
        shape("M417 58 L452 57 L453 72 L433 72 Z","bb394a")
        shape("M423 60 L449 60 L448 63 L428 64 Z","ff8880")
        shape("M135 57 Q126 44 156 47 L159 54 Z","435967")
        color("263f48")
        for(x in listOf(209f,304f)) c.drawRoundRect(x,59f,x+16f,62f,1.5f,1.5f,p)
        c.drawLine(231f,55f,228f,101f,p)
        c.drawLine(140f,57f,145f,101f,p)
        color("aacbd0")
        c.drawLine(135f,102f,344f,102f,p)
        for(x in listOf(101f,381f)){
            color("0d141a");c.drawCircle(x,98f,31f,p)
            color("93aeb8");c.drawCircle(x,98f,22f,p)
            color("23343f");c.drawCircle(x,98f,19f,p)
            color("adc3ca");p.strokeWidth=3f
            c.save()
            repeat(10){c.rotate(36f,x,98f);c.drawLine(x,98f,x+4f,79f,p)}
            c.restore()
            c.drawCircle(x,98f,6f,p)
            color("18353e");c.drawCircle(x,98f,3f,p)
        }
        c.restore()
    }
}