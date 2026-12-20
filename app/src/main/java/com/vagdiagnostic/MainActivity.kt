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
    private val data=mutableMapOf<Int,MutableList<Pair<Long,Double>>>()
    private val readings=mutableMapOf<Int,Reading>()
    private val values=mutableMapOf<Int,TextView>()
    private val graphs=mutableListOf<View>()
    private val rows=ArrayDeque<String>()
    private val home=listOf(16,12,6,7,11,5)
    private var ids=listOf<Int>()
    private var plots=emptyList<Int>()
    private lateinit var status:TextView
    private lateinit var faults:TextView
    private lateinit var link:Link
    private lateinit var body:LinearLayout
    private lateinit var nav:LinearLayout
    private lateinit var scroll:ScrollView
    private var page=0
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
        root.fitsSystemWindows=true
        root.setBackgroundColor(ink)
        root.setPadding(dp(10),dp(6),dp(10),dp(6))
        root.put(label("◢◢   VAG   /   DIAGNOSTIC      PRO   0.3",13,green,true))
        status=label("Нет связи",14,Color.WHITE)
        root.put(status)
        body=box()
        scroll=ScrollView(this).apply { addView(body) }
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        nav=box(true)
        root.addView(nav)
        setContentView(root)
        faults=label("Коды OBD-II не запрашивались",16,Color.WHITE)
        link=Link(this,{ msg->
            status.text=msg
            if(!link.ready){
                readings.clear()
                values.values.forEach { it.text="—" }
                graphs.forEach { it.invalidate() }
                if(faults.text=="Чтение…") faults.text="Чтение прервано"
            }
        },::discover,::record,::showCodes)
        render(0)
    }

    private fun discover(list:List<Int>){
        ids=list
        val available=list.filter { Catalog[it].numeric }
        plots=(listOf(16,12).filter { it in available }+available).distinct().take(2)
        render(page)
    }

    private fun panelBox()=box().apply {
        background=shape(panel)
        setPadding(dp(10),dp(8),dp(10),dp(8))
    }
    private fun render(tab:Int){
        page=tab
        body.removeAllViews()
        nav.removeAllViews()
        values.clear()
        graphs.clear()
        scroll.scrollTo(0,0)
        link.priority=if(tab==2) plots else emptyList()
        listOf("Главная","Датчики","Графики","Ошибки").forEachIndexed { i,title->
            nav.put(action(title,tab==i){render(i)}.apply {textSize=12f; setPadding(0,0,0,0)},1f)
        }
        when(tab){
            0->{
                body.put(panelBox().apply{
                    put(label("Škoda Superb II FL",26,Color.WHITE,true))
                    put(label("1.8 TSI   /   CDAB     •     DSG",13,green))
                    put(instrument(true),height=dp(90))
                })
                body.put(box(true).apply {
                    put(action("Найти ScanX",true){connect()},1.6f)
                    put(action(if(demo) "Выйти" else "Демо"){if(demo) reset() else startDemo()},1f)
                    put(action("Стоп"){reset()},1f)
                })
                val tiles=if(ids.isEmpty()) home else (home.filter { it in ids }+ids.filter { Catalog[it].numeric }).distinct().take(6)
                tiles.chunked(2).forEach { pair->
                    body.put(box(true).apply { pair.forEach { put(card(it,false),1f) } })
                }
                body.put(action("Все параметры  ·  "+ids.size){render(1)})
                body.put(action("Читать ошибки"){render(3); requestFaults()})
                body.put(label("Перед новым подключением или демо сохраните журнал. Новый сеанс очищает данные.",12))
            }
            1->{
                if(12 in ids) body.put(instrument(false),height=dp(164))
                body.put(label("Параметры  /  "+ids.size,21,Color.WHITE,true))
                if(ids.isEmpty()) body.put(label("Подключите ScanX или включите демо на главной."))
                else {
                    body.put(label("Нажмите на параметр для расшифровки и просмотра ответа ЭБУ."))
                    val search=EditText(this).apply {
                        hint="Поиск по названию или PID"
                        setHintTextColor(muted)
                        setTextColor(Color.WHITE)
                        setSingleLine()
                    }
                    body.put(search)
                    val cards=ids.associateWith { card(it,true).also { v->body.put(v) } }
                    search.addTextChangedListener(object:android.text.TextWatcher{
                        override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
                        override fun afterTextChanged(s:android.text.Editable?){}
                        override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){
                            val q=s.toString().trim()
                            cards.forEach { (id,v)->
                                val p=Catalog[id]
                                v.visibility=if((p.cmd+" "+p.title+" "+p.help).contains(q,true)) View.VISIBLE else View.GONE
                            }
                        }
                    })
                }
            }
            2->{
                body.put(label("Сравнение",23,Color.WHITE,true))
                body.put(label(if(plots.isEmpty()) "Нет числовых параметров" else if(!link.ready && !demo) "Журнал последнего сеанса" else "На этой вкладке опрашиваются только выбранные датчики. Нажмите на название для замены."))
                plots.forEachIndexed { i,id->
                    body.put(panelBox().apply {
                        put(action(Catalog[id].title+"  ▾"){choose(i)})
                        put(valueView(id))
                        val chart=chart(id)
                        graphs.add(chart)
                        put(chart,height=dp(116))
                    })
                }
                body.put(label("Общая шкала времени за последние 60 секунд журнала. По вертикали у каждого графика свой диапазон.",12))
            }
            3->{
                body.put(label("Ошибки OBD-II",24,Color.WHITE,true))
                body.put(action("Читать ошибки",true){requestFaults()})
                (faults.parent as? ViewGroup)?.removeView(faults)
                body.put(faults)
                body.put(label("Сохранённые коды двигателя · режим 03. Чтение не стирает ошибки."))
            }
        }
        body.put(action("Сохранить CSV"){export()})
    }

    private fun valueView(id:Int)=label(readings[id]?.display ?: "—",19,Color.WHITE,true).also { values[id]=it }

    private fun card(id:Int,full:Boolean)=panelBox().apply{
        val p=Catalog[id]
        put(label((if(full) p.cmd+"   /   " else "")+p.title,14,green))
        put(valueView(id))
        isFocusable=true
        setOnClickListener {
            val r=readings[id]
            val dialog=android.app.AlertDialog.Builder(this@MainActivity)
                .setTitle(p.cmd+" · "+p.title)
                .setMessage((r?.display ?: "—")+"\n\n"+p.help+"\n\n"+(r?.raw ?: "Нет ответа"))
                .setNegativeButton("Закрыть",null)
            if(p.numeric && id in ids) dialog.setPositiveButton("На график"){_,_->
                plots=(listOf(id)+plots).distinct().take(2)
                render(2)
            }
            dialog.show()
        }
    }

    private fun choose(slot:Int){
        val options=ids.filter { Catalog[it].numeric }
        android.app.AlertDialog.Builder(this).setTitle("Выберите параметр")
            .setItems(options.map { it.hex()+" · "+Catalog[it].title }.toTypedArray()){_,index->
                val next=plots.toMutableList()
                val other=next.indexOf(options[index])
                if(other>=0) next[other]=plots[slot]
                next[slot]=options[index]
                plots=next
                render(2)
            }.show()
    }

    private fun instrument(car:Boolean):View {
        val v=object:View(this){
            override fun onDraw(c:Canvas){
                val p=Paint(Paint.ANTI_ALIAS_FLAG)
                val w=width.toFloat()
                val h=height.toFloat()
                if(car){
                    c.scale(w/340f,h/100f)
                    val shell=Path().apply{
                        moveTo(10f,70f);lineTo(14f,49f);lineTo(42f,44f)
                        cubicTo(106f,1f,151f,1f,226f,41f)
                        quadTo(328f,46f,328f,61f);lineTo(331f,76f)
                        lineTo(14f,76f);close()
                    }
                    p.shader=LinearGradient(0f,20f,0f,78f,0xffedf5f5.toInt(),0xff52656b.toInt(),Shader.TileMode.CLAMP)
                    c.drawPath(shell,p)
                    p.shader=null
                    p.color=ink
                    c.drawPath(Path().apply{
                        moveTo(63f,42f);quadTo(123f,-7f,212f,42f);close()
                    },p)
                    p.color=Color.LTGRAY;p.strokeWidth=5f
                    c.drawLine(129f,18f,135f,44f,p)
                    for(x in listOf(70f,269f)){
                        p.color=ink;c.drawCircle(x,73f,23f,p)
                        p.color=Color.LTGRAY;c.drawCircle(x,73f,15f,p)
                        p.color=panel;c.drawCircle(x,73f,10f,p)
                    }
                    p.color=green;c.drawLine(300f,55f,323f,59f,p)
                    p.color=0xffff6057.toInt();c.drawLine(15f,53f,36f,53f,p)
                } else {
                    val radius=min(h*.84f,w*.43f)
                    val rpm=readings[12]?.value
                    p.style=Paint.Style.STROKE
                    p.strokeWidth=dp(8).toFloat()
                    p.color=panel
                    val arc=RectF(w/2-radius,h*.92f-radius,w/2+radius,h*.92f+radius)
                    c.drawArc(arc,180f,180f,false,p)
                    p.color=green
                    c.drawArc(arc,180f,180f*((rpm ?: 0.0)/8000).toFloat().coerceIn(0f,1f),false,p)
                    p.style=Paint.Style.FILL
                    p.textAlign=Paint.Align.CENTER
                    p.textSize=dp(34).toFloat()
                    c.drawText(rpm?.roundToInt()?.toString() ?: "—",w/2,h*.66f,p)
                    p.color=muted;p.textSize=dp(13).toFloat()
                    c.drawText("об/мин   ·   0 – 8000",w/2,h*.86f,p)
                }
            }
        }
        if(!car) graphs.add(v)
        return v
    }

    private fun chart(id:Int)=object:View(this){
        override fun onDraw(c:Canvas){
            val p=Paint(Paint.ANTI_ALIAS_FLAG)
            val end=data.values.mapNotNull { it.lastOrNull()?.first }.maxOrNull() ?: return
            val a=data[id]?.filter { it.first>=end-60000 }?.takeIf { it.isNotEmpty() } ?: return
            val lo=a.minOf { it.second }
            val hi=a.maxOf { it.second }
            p.color=muted;p.textSize=dp(12).toFloat()
            c.drawText(number(lo)+" … "+number(hi)+" "+Catalog[id].unit,0f,p.textSize,p)
            p.color=Color.rgb(45,61,63)
            for(i in 1..4) c.drawLine(0f,height*i/4f,width.toFloat(),height*i/4f,p)
            val path=Path()
            p.color=if(plots.firstOrNull()==id) green else 0xff72cafa.toInt()
            a.forEachIndexed { i,point->
                val x=width*(1f-(end-point.first)/60000f)
                val y=height*(if(hi==lo) .55f else .95f-.72f*((point.second-lo)/(hi-lo)).toFloat())
                if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
                if(i==a.lastIndex) c.drawCircle(x,y,dp(3).toFloat(),p)
            }
            p.style=Paint.Style.STROKE;p.strokeWidth=dp(2).toFloat()
            c.drawPath(path,p)
        }
    }

    private fun requestFaults(){
        when {
            demo->faults.text="ДЕМО · P0171 · Бедная смесь, ряд 1"
            link.ready->{ faults.text="Чтение…"; link.requestCodes() }
            else->faults.text="Подключите адаптер"
        }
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

    private fun record(id:Int,r:Reading){
        readings[id]=r
        values[id]?.text=r.display
        val now=System.currentTimeMillis()
        r.value?.let {
            val a=data.getOrPut(id){ mutableListOf() }
            a.add(now to it)
            while(a.isNotEmpty() && a.first().first<now-60000) a.removeAt(0)
        }
        graphs.forEach { it.invalidate() }
        val mode=if(demo) "DEMO" else "OBD"
        val p=Catalog[id]
        val hex=r.raw.uppercase().lines().joinToString(" | ") { line->
            line.filter { it in "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ :." }
        }
        rows.addLast("$now,$mode,${p.cmd},${p.title},${r.value ?: ""},${p.unit},\"${r.display}\",\"$hex\"")
        if(rows.size>10000) rows.removeFirst()
    }

    private fun reset(clear:Boolean=false){
        timer.removeCallbacksAndMessages(null)
        link.close("Нет связи")
        if(clear || demo){
            rows.clear()
            data.clear()
            ids=emptyList()
            plots=emptyList()
            faults.text="Коды OBD-II не запрашивались"
        }
        demo=false
        render(0)
    }

    private fun startDemo(){
        reset(true)
        demo=true
        status.text="ДЕМО  ·  Синтетические данные"
        val samples=mapOf(3 to "0200",4 to "30",5 to "84",7 to "86",11 to "23",13 to "00",
            15 to "45",17 to "20",35 to "01F4",47 to "93",66 to "36B0",68 to "8000",92 to "7F")
        discover((samples.keys+listOf(6,12,16)).sorted())
        timer.post(object:Runnable{
            override fun run(){
                val t=tick++/4.0
                val dynamic=mapOf(6 to (128+4*sin(2*t)).roundToInt().hex(),
                    12 to ((720+14*sin(t))*4).roundToInt().hex().padStart(4,'0'),
                    16 to (182+12*sin(t)+4*cos(3*t)).roundToInt().hex().padStart(4,'0'))
                (samples+dynamic).forEach { (id,hex)->record(id,Catalog[id].read("41"+id.hex()+hex)) }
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
        csv="timestamp_ms,source,pid,sensor,value,unit,display,response\n"+rows.joinToString("\n")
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