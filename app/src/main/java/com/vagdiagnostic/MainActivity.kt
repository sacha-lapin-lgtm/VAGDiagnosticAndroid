package com.vagdiagnostic

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.view.*
import android.widget.*
import java.util.Locale
import kotlin.math.*

class MainActivity:Activity() {
    private val green=Color.rgb(99,248,175)
    private val ink=Color.rgb(9,15,17)
    private val muted=Color.rgb(162,181,183)
    private val panel=Color.rgb(23,33,36)
    private val timer=Handler(Looper.getMainLooper())
    private val data=Sensor.entries.associateWith { mutableListOf<Double>() }
    private val values=mutableMapOf<Sensor,TextView>()
    private val tiles=mutableMapOf<Sensor,LinearLayout>()
    private val rows=ArrayDeque<String>()
    private lateinit var status:TextView
    private lateinit var plot:View
    private lateinit var caption:TextView
    private lateinit var faults:TextView
    private lateinit var demoButton:TextView
    private lateinit var link:Link
    private var focusSensor=Sensor.MAF
    private var demo=false
    private var csv=""
    private var tick=0
    private fun dp(i:Int)=(resources.displayMetrics.density*i).roundToInt()
    private fun shape(color:Int, selected:Boolean=false)=GradientDrawable().apply {
        cornerRadius=dp(16).toFloat()
        setColor(color)
        if(selected) setStroke(dp(1),green)
    }
    private fun box(horizontal:Boolean=false)=LinearLayout(this).apply {
        orientation=if(horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
    }
    private fun LinearLayout.put(v:View,weight:Float=0f,height:Int=-2) {
        addView(v,LinearLayout.LayoutParams(if(weight>0) 0 else -1,height,weight).apply {
            setMargins(dp(4),dp(4),dp(4),dp(4))
        })
    }
    private fun label(s:String,size:Int=14,color:Int=muted,bold:Boolean=false)=TextView(this).apply {
        text=s
        textSize=size.toFloat()
        setTextColor(color)
        if(bold) typeface=Typeface.DEFAULT_BOLD
    }
    private fun action(s:String,primary:Boolean=false,fn:()->Unit)=label(s,14,if(primary) ink else green,true).apply {
        gravity=Gravity.CENTER
        background=shape(if(primary) green else panel)
        minHeight=dp(48)
        setPadding(dp(6),dp(8),dp(6),dp(8))
        isFocusable=true
        setOnClickListener { fn() }
    }

    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val root=box()
        root.setPadding(dp(12),dp(18),dp(12),dp(24))
        val scroll=ScrollView(this).apply {
            setBackgroundColor(ink)
            fitsSystemWindows=true
            addView(root)
        }
        setContentView(scroll)
        root.put(label("◢◢   VAG   /   DIAGNOSTIC     0.2",13,green,true))
        root.put(label("Superb II FL",30,Color.WHITE,true))
        root.put(label("1.8 TSI   ·   CDAB   /   DSG",14))
        status=label("Нет связи",15,Color.WHITE)
        root.put(status)
        demoButton=action("Демо"){ if(demo) reset() else startDemo() }
        root.put(box(true).apply {
            put(action("Найти ScanX",true){ connect() },1.6f)
            put(demoButton,1f)
            put(action("Стоп"){reset()},1f)
        })
        caption=label("",15,green,true)
        plot=object:View(this){
            private val p=Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas:Canvas){
                val a=data.getValue(focusSensor)
                val w=width.toFloat()
                val h=height.toFloat()
                p.shader=null
                p.color=Color.rgb(45,61,63)
                p.strokeWidth=1f
                for(i in 1..4) canvas.drawLine(0f,h*i/5,w,h*i/5,p)
                if(a.size<2) return
                val low=a.min()
                val span=max(a.max()-low,0.001)
                val line=Path()
                a.forEachIndexed { i,n ->
                    val x=w*i/a.lastIndex
                    val y=if(a.max()==low) h/2 else h*(0.85f-0.7f*((n-low)/span).toFloat())
                    if(i==0) line.moveTo(x,y) else line.lineTo(x,y)
                }
                p.style=Paint.Style.STROKE
                p.color=green
                p.strokeWidth=dp(2).toFloat()
                canvas.drawPath(line,p)
                line.lineTo(w,h)
                line.lineTo(0f,h)
                line.close()
                p.style=Paint.Style.FILL
                p.shader=LinearGradient(0f,0f,0f,h,0x7763f8af,0x0063f8af,Shader.TileMode.CLAMP)
                canvas.drawPath(line,p)
            }
        }
        root.put(box().apply {
            background=shape(panel)
            setPadding(dp(10),dp(8),dp(10),dp(8))
            put(caption)
            put(plot,height=dp(92))
        })
        root.put(label("Нажми на показатель для графика",13))
        for(pair in Sensor.entries.chunked(2)){
            val row=box(true)
            for(s in pair){
                val card=box()
                tiles[s]=card
                card.setPadding(dp(8),dp(7),dp(8),dp(7))
                card.put(label(s.title,14))
                val v=label("—",26,Color.WHITE,true)
                values[s]=v
                card.put(v)
                card.put(label(s.unit,12))
                card.isFocusable=true
                card.setOnClickListener { focusSensor=s; refresh() }
                row.put(card,1f)
            }
            root.put(row)
        }
        faults=label("Коды OBD-II не запрашивались")
        root.put(box(true).apply {
            put(action("Читать ошибки"){
                when {
                    demo -> faults.text="ДЕМО · P0171 · Бедная смесь, ряд 1"
                    link.ready -> { faults.text="Чтение…"; link.requestCodes() }
                    else -> faults.text="Подключите адаптер"
                }
            },1f)
            put(action("Сохранить CSV"){ export() },1f)
        })
        root.put(faults)
        root.put(label("Анализ холостого хода",18,Color.WHITE,true))
        root.put(label("На прогретом моторе сравни расход воздуха с оборотами и коррекциями STFT и LTFT. Одного значения ДМРВ для вывода о неисправности недостаточно."))
        root.put(label("График показывает до 60 последних измерений. CSV хранит до 10 000 записей текущего сеанса. Перед новым поиском сохрани данные.",12))
        link=Link(this,{ msg ->
            status.text=msg
            if(!link.ready) {
                values.values.forEach { it.text="—" }
                if(faults.text=="Чтение…") faults.text="Чтение прервано"
            }
        },::record,::showCodes)
        refresh()
    }

    private fun showCodes(raw:String){
        val descriptions=mapOf("P0171" to "Бедная смесь, ряд 1","P0172" to "Богатая смесь, ряд 1",
            "P0101" to "Диапазон сигнала ДМРВ","P0300" to "Множественные пропуски зажигания",
            "P0299" to "Недостаточный наддув")
        val list=codes(raw)
        faults.text=when {
            list==null -> "Ответ не распознан\n"+raw.take(300)
            list.isEmpty() -> "Сохранённых кодов OBD-II в ответе нет"
            else -> list.joinToString("\n") { code ->
                val desc=descriptions[code] ?: if(code.matches(Regex("P030[1-4]")))
                    "Пропуски зажигания, цилиндр "+code.last() else "Код OBD-II"
                "$code · $desc"
            }
        }
    }

    private fun format(s:Sensor,n:Double)=String.format(Locale.US,when(s){
        Sensor.MAF -> "%.2f"
        Sensor.STFT,Sensor.LTFT -> "%+.1f"
        else -> "%.0f"
    },n).replace('.',',')

    private fun refresh(){
        val s=focusSensor
        val a=data.getValue(s)
        val range=if(a.isEmpty()) "Нет данных" else format(s,a.min())+" … "+format(s,a.max())+" "+s.unit
        caption.text=(if(demo) "ДЕМО  /  " else "")+s.name+"   ·   "+range
        tiles.forEach { (k,v)->v.background=shape(if(k==s) Color.rgb(18,49,41) else panel,k==s) }
        plot.invalidate()
    }

    private fun record(s:Sensor,n:Double?){
        values.getValue(s).text=if(n==null) "—" else format(s,n)
        if(n==null) return
        val a=data.getValue(s)
        a.add(n)
        if(a.size>60) a.removeAt(0)
        if(s==focusSensor) refresh()
        val mode=if(demo) "DEMO" else "OBD"
        rows.addLast(System.currentTimeMillis().toString()+",$mode,"+s.name+",$n,"+s.unit)
        if(rows.size>10000) rows.removeFirst()
    }

    private fun reset(clear:Boolean=false){
        timer.removeCallbacksAndMessages(null)
        link.close("Нет связи")
        demoButton.text="Демо"
        if(clear || demo){
            rows.clear()
            data.values.forEach { it.clear() }
            faults.text="Коды OBD-II не запрашивались"
        }
        demo=false
        refresh()
    }

    private fun startDemo(){
        reset(true)
        demo=true
        status.text="ДЕМО  ·  Синтетические данные"
        demoButton.text="Выйти"
        timer.post(object:Runnable{
            override fun run(){
                val t=tick++/4.0
                val a=listOf(1.82+0.12*sin(t)+0.04*cos(3*t),720+14*sin(t),3*sin(2*t),4.7,35+cos(t),92.0)
                Sensor.entries.forEach { record(it,a[it.ordinal]) }
                timer.postDelayed(this,500)
            }
        })
    }

    private fun connect(){
        val permissions=if(Build.VERSION.SDK_INT>=31)
            arrayOf(Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT)
            else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if(permissions.any {checkSelfPermission(it)!=0}) {
            requestPermissions(permissions,42)
            return
        }
        reset(true)
        link.search()
    }
    override fun onRequestPermissionsResult(code:Int,permissions:Array<out String>,results:IntArray){
        super.onRequestPermissionsResult(code,permissions,results)
        if(code==42 && results.isNotEmpty() && results.all {it==0}) connect()
        else toast("Нет разрешения для поиска BLE")
    }
    private fun toast(msg:String)=Toast.makeText(this,msg,Toast.LENGTH_SHORT).show()
    private fun export(){
        if(rows.isEmpty()) return toast("Пока нет измерений")
        csv="timestamp_ms,source,sensor,value,unit\n"+rows.joinToString("\n")
        val prefix=if(demo) "DEMO" else "OBD"
        startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type="text/csv"
            putExtra(Intent.EXTRA_TITLE,prefix+"-CDAB-"+System.currentTimeMillis()+".csv")
        },12)
    }
    override fun onActivityResult(request:Int,result:Int,intent:Intent?){
        super.onActivityResult(request,result,intent)
        if(request!=12 || result!=RESULT_OK || csv.isEmpty()) return
        val uri=intent?.data ?: return
        val snapshot=csv
        Thread {
            val ok=runCatching { checkNotNull(contentResolver.openOutputStream(uri)).bufferedWriter().use {it.write(snapshot)} }.isSuccess
            runOnUiThread { toast(if(ok) "CSV сохранён" else "Ошибка записи CSV") }
        }.start()
    }
    override fun onDestroy(){
        timer.removeCallbacksAndMessages(null)
        link.close("Нет связи")
        super.onDestroy()
    }
}