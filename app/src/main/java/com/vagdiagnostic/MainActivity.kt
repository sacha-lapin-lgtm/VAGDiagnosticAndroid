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
    private val rates=mutableMapOf<Int,Rate>()
    private val rateViews=mutableMapOf<Int,TextView>()
    private fun rateView(id:Int)=label("Частота · —",12).also { rateViews[id]=it }
    private fun clearRates(){
        rates.clear()
        rateViews.values.forEach { it.text="Частота · —" }
    }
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
    private var retryShown=false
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
        Thread { DtcBook.get("P0300") }.start()
        val root=box()
        root.fitsSystemWindows=true
        root.setBackgroundColor(ink)
        root.setPadding(dp(10),dp(6),dp(10),dp(6))
        root.put(label("◢◢   VAG   /   DIAGNOSTIC      PRO   0.8.2",13,green,true))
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
                codingCache.clear()
                clearRates()
                scanReport=""
                readings.clear()
                values.values.forEach { it.text="—" }
                graphs.forEach { it.invalidate() }
                if(busy) faults.text="Связь прервана. Проверьте коды повторно."
                busy=false
            }
            if(page==0 && retryShown!=link.canRetry) render(0)
        },::discover,::record,::showReport)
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
    private var loopBox:CheckBox?=null
    private val repeatMisfire=object:Runnable {
        override fun run(){
            if(loopBox?.isChecked!=true || page!=3) return
            if(!demo && !link.ready){ loopBox?.isChecked=false; return }
            if(!busy) diagnose(Task.MISFIRE)
            timer.postDelayed(this,2000)
        }
    }
    private fun engineDialog(){
        val edit=EditText(this).apply {
            minLines=3
            maxLines=6
            hint="Вставьте CSV с заголовком Group A:"
            filters=arrayOf(android.text.InputFilter.LengthFilter(250000))
        }
        android.app.AlertDialog.Builder(this).setTitle("Журнал VCDS · CDAB")
            .setMessage("Только классический формат с четырьмя полями. Проверьте столбцы перед разбором.\n020 · коррекции цилиндров 1–4, °\n091 · поля 3/4, фазы впуска, задание и факт, °\n115 · поля 3/4, задание и факт, мбар\nДо 250 000 символов.")
            .setView(edit).setNegativeButton("Отмена",null)
            .setPositiveButton("Разобрать"){_,_->
                val report=engineLog(edit.text.toString())
                android.app.AlertDialog.Builder(this).setTitle("Из журнала VCDS")
                    .setMessage(report).setPositiveButton("Закрыть",null).show()
            }.show()
    }

    private fun render(tab:Int){
        loopBox?.isChecked=false
        loopBox=null
        page=tab
        body.removeAllViews()
        nav.removeAllViews()
        rates.clear()
        rateViews.clear()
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
                    put(label("Профиль ЭБУ   ·   3T0 907 115 F   /   0040",13))
                    put(label("3T   /   2014     •     4 цилиндра",12))
                    put(Superb(this@MainActivity),height=dp(92))
                    put(instrument(true),height=dp(52))
                })
                body.put(box(true).apply {
                    put(action("Найти ScanX",true){connect()},1.6f)
                    put(action(if(demo) "Выйти" else "Демо"){if(demo) reset() else startDemo()},1f)
                    put(action("Стоп"){reset()},1f)
                })
                retryShown=link.canRetry
                if(link.canRetry) body.put(action("Вернуть связь с ЭБУ",true){link.retryEngine()})
                body.put(action("ДМРВ   →   Мощность, л.с."){converter()})
                val tiles=if(ids.isEmpty()) home else (home.filter { it in ids }+ids.filter { Catalog[it].numeric }).distinct().take(6)
                link.priority=tiles
                tiles.chunked(2).forEach { pair->
                    body.put(box(true).apply { pair.forEach { put(card(it,false),1f) } })
                }
                body.put(action("Все параметры  ·  "+ids.size){render(1)})
                body.put(action("Читать ошибки"){render(3); requestFaults()})
                body.put(label("Перед новым подключением или демо сохраните журнал. Новый сеанс очищает данные.",12))
            }
            1->{
                body.put(action("Журнал двигателя VCDS · 020 / 091 / 115"){engineDialog()})
                if(112 in ids) body.put(action("Наддув · задание и факт"){plots=listOf(112);render(2)})
                body.put(action("Пропуски по цилиндрам"){render(3); diagnose(Task.MISFIRE)})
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
                            clearRates()
                            link.priority=cards.filterValues { it.visibility==View.VISIBLE }.keys.toList()
                        }
                    })
                }
            }
            2->{
                body.put(label("Сравнение",23,Color.WHITE,true))
                body.put(label(if(plots.isEmpty()) "Нет числовых параметров" else if(!link.ready && !demo) "Журнал последнего сеанса" else "На этой вкладке опрашиваются только выбранные датчики. Нажмите на название для замены."))
                if(plots.isNotEmpty() && ids.count { Catalog[it].numeric }>1){
                    body.put(action(if(plots.size>1) "Ускорить · только первый график" else "Добавить второй график"){
                        plots=if(plots.size>1) plots.take(1) else plots+ids.first { Catalog[it].numeric && it !in plots }
                        render(2)
                    })
                }
                plots.forEachIndexed { i,id->
                    body.put(panelBox().apply {
                        put(action(Catalog[id].title+"  ▾"){choose(i)})
                        put(valueView(id))
                        put(rateView(id))
                        val chart=chart(id)
                        graphs.add(chart)
                        put(chart,height=dp(116))
                    })
                }
                body.put(label("Общая шкала времени за последние 60 секунд журнала. По вертикали у каждого графика свой диапазон.",12))
            }
            3->{
                body.put(label("Ошибки · OBD-II и UDS",24,Color.WHITE,true))
                body.put(action("Читать ошибки",true){requestFaults()})
                body.put(action("Справочник ошибок VAG и OBD-II"){openBook()})
                body.put(action("Импорт и сравнение с VCDS"){importLabels()})
                body.put(label("UDS · двигатель 01, если доступен. Сброс выполняется только через OBD-II.",12))
                body.put(action("Пропуски · цилиндры 1–4"){diagnose(Task.MISFIRE)})
                body.put(CheckBox(this).apply {
                    text="Повторять Mode 06 · пауза 2 с"
                    setTextColor(green)
                    loopBox=this
                    setOnCheckedChangeListener { _,enabled->
                        timer.removeCallbacks(repeatMisfire)
                        if(enabled){
                            if(!demo && !link.ready){ isChecked=false; toast("Подключите адаптер") }
                            else timer.post(repeatMisfire)
                        }
                    }
                })
                body.put(box(true).apply{
                    put(action("Стоп-кадр"){diagnose(Task.FREEZE)},1f)
                    put(action("Данные ЭБУ"){diagnose(Task.INFO)},1f)
                })
                body.put(action("Двигатель · проверка UDS и OBD-II"){diagnose(Task.MODULES,listOf(Module.ENGINE))})
                body.put(action("Блоки · сканирование UDS",true){moduleMenu()})
                body.put(label("Чтение номера, ПО, кодировки и ошибок. Для блоков KWP / TP 2.0 требуется другой транспорт. Очистка ниже относится только к OBD-II.",12))
                body.put(action("01 · Идентификация и кодировка VAG"){diagnose(Task.VAG)})
                body.put(action("Сверить VIN автомобиля"){profileVin()})
                body.put(action("Кодировки и функции"){codingMenu()})
                body.put(action("Все доступные тесты · Mode 06"){diagnose(Task.TESTS)})
                body.put(action("Сбросить OBD-II"){confirmClear()}.apply {setTextColor(0xffff9487.toInt())})
                (faults.parent as? ViewGroup)?.removeView(faults)
                body.put(faults)
                body.put(action("Ответы ЭБУ"){
                    android.app.AlertDialog.Builder(this).setTitle("Последний запрос")
                        .setMessage(lastLog.ifEmpty { "Нет данных" })
                        .setNeutralButton("Копировать"){_,_->
                            getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                                android.content.ClipData.newPlainText("Ответы ЭБУ",lastLog))
                        }.setPositiveButton("Закрыть",null).show()
                })
            }
        }
        body.put(action("Сохранить CSV"){export()})
    }

    private fun valueView(id:Int)=label(readings[id]?.display ?: "—",19,Color.WHITE,true).also { values[id]=it }

    private fun card(id:Int,full:Boolean)=panelBox().apply{
        val p=Catalog[id]
        put(label((if(full) p.cmd+"   /   " else "")+p.title,14,green))
        put(valueView(id))
        if(p.numeric) put(rateView(id))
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
                    val rpm=readings[12]?.value
                    p.textSize=dp(19).toFloat()
                    p.color=Color.WHITE
                    c.drawText((rpm?.roundToInt()?.toString() ?: "—")+" об/мин",0f,h*.45f,p)
                    p.textSize=dp(13).toFloat()
                    p.textAlign=Paint.Align.RIGHT
                    p.color=muted
                    c.drawText("0 – 8 000",w,h*.45f,p)
                    for(i in 0..39){
                        p.color=if(i*200<(rpm ?: 0.0)) green else Color.rgb(51,71,74)
                        c.drawRoundRect(w*i/40f,h*.7f,w*(i+.73f)/40f,h*.95f,2f,2f,p)
                    }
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
        graphs.add(v)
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

    private var ecuVin=""
    private fun profileVin(){
        val prefs=getSharedPreferences("vehicle",MODE_PRIVATE)
        val field=EditText(this).apply{
            setSingleLine()
            hint="17 символов VIN"
            setText(prefs.getString("vin",""))
        }
        android.app.AlertDialog.Builder(this).setTitle("Мой Superb · VIN")
            .setMessage(if(ecuVin.isEmpty()) "Сначала запросите «Данные ЭБУ» или идентификацию VAG. Эталон хранится локально." else "VIN блока · "+ecuVin)
            .setView(field).setPositiveButton("Сверить"){_,_->
                val entered=field.text.toString().trim().uppercase()
                if(!validVin(entered)) toast("Неверный формат VIN") else{
                    prefs.edit().putString("vin",entered).apply()
                    toast(vinStatus(entered))
                }
            }.setNegativeButton("Отмена",null).setNeutralButton("Забыть"){_,_->prefs.edit().remove("vin").apply()}.show()
    }
    private fun vinStatus(expected:String)=when{
        ecuVin.isEmpty()->"VIN блока не получен"
        expected==ecuVin->"VIN совпадает"
        else->"Внимание · VIN отличается"
    }
    private val codingCache=linkedMapOf<Module,Coding>()
    private fun moduleMenu(){
        if(busy) return toast("Дождитесь окончания чтения")
        loopBox?.isChecked=false
        val list=Module.values().toList()
        android.app.AlertDialog.Builder(this).setTitle("Диагностика UDS · только чтение")
            .setItems((listOf("Опросить все · "+list.size)+list.map { it.nameLine }).toTypedArray()){_,i->
                diagnose(Task.MODULES,if(i==0) list else listOf(list[i-1]))
            }.setNegativeButton("Отмена",null).show()
    }

    private fun codingMenu(){
        loopBox?.isChecked=false
        val list=codingCache.values.toList()
        val options=listOf("Справка · функции по байтам","Вставить Auto-Scan VCDS","Открыть строку HEX вручную")+
            list.map { "Прочитано · "+it.title }
        android.app.AlertDialog.Builder(this).setTitle("Длинная кодировка · локально")
            .setItems(options.toTypedArray()){_,i->when(i){
                0->{
                    val info=referenceBits.entries.joinToString("\n\n"){ (module,map)->
                        module.nameLine+"\n"+map.entries.joinToString("\n"){ (k,v)->"Байт "+k.substringBefore(".")+" · бит "+k.last()+" — "+v }
                    }
                    android.app.AlertDialog.Builder(this).setTitle("Примеры VAG · не проверены для 0040")
                        .setMessage("Байты считаются с нуля слева. Бит 0 — крайний справа. Один параметр может занимать несколько бит. Примеры из VCDS-VAG.pdf для других конфигураций. Сверяйте номер блока и ПО. Для 09 варианты 16.1 и 16.2 взаимоисключающие.\n\n"+info)
                        .setPositiveButton("Закрыть",null).show()
                }
                1->paste("Отчёт VCDS","Вставьте текст Auto-Scan с адресами и строками Coding"){ raw->
                    val codes=readCoding(raw)
                    if(codes.isEmpty()) toast("Подходящие длинные кодировки не найдены")
                    else android.app.AlertDialog.Builder(this).setTitle("Из отчёта VCDS")
                        .setItems(codes.map { it.title }.toTypedArray()){_,n->editor(codes[n],"VCDS")}.show()
                }
                2->android.app.AlertDialog.Builder(this).setTitle("Выберите блок")
                    .setItems(Module.values().map { it.nameLine }.toTypedArray()){_,n->
                        paste("Исходная кодировка","HEX без префикса, по два знака на байт"){ value->
                            val hex=parseHex(value)
                            if(hex==null) toast("Некорректная строка HEX")
                            else editor(Coding(Module.values()[n],"","",hex),"Вручную")
                        }
                    }.show()
                else->editor(list[i-3],if(demo) "ДЕМО" else "ScanX")
            }}.setNegativeButton("Закрыть",null).show()
    }
    private fun paste(title:String,hintText:String,accept:(String)->Unit){
        val input=EditText(this).apply { hint=hintText; maxLines=8 }
        android.app.AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("Принять"){_,_->accept(input.text.toString())}
            .setNegativeButton("Отмена",null).show()
    }

    private fun editor(source:Coding,origin:String){
        val original=source.hex
        val key=origin+"|"+source.key+"|"+original
        val prefs=getSharedPreferences("coding",MODE_PRIVATE)
        val saved=prefs.getString(key,"").orEmpty()
        val bytes=original.chunked(2).map { it.toInt(16) }.toMutableList()
        val form=panelBox()
        val preview=label("",15,green,true).apply {setTextIsSelectable(true)}
        val bits=box()
        var pos=0
        var labels=bitLabels(prefs.getString(key+"labels","").orEmpty(),bytes.size)
        fun hex()=bytes.joinToString(""){ it.hex() }
        fun refresh(){
            val diff=bitChanges(original,hex())
            preview.text="Исходная\n"+original+"\nЧерновик\n"+hex()+"\n"+
                diff.joinToString("\n"){ k->
                    val i=k.substringBefore(".").toInt()
                    val b=k.last().digitToInt()
                    val value=bytes[i] shr b and 1
                    "Байт $i · бит $b · "+(1-value)+" → "+value+"  "+labels[k].orEmpty()
                }.ifEmpty{"Без изменений"}
        }
        fun drawBits(){
            bits.removeAllViews()
            val status=label("",16,Color.WHITE,true)
            bits.put(status)
            fun header(){
                status.text="Байт $pos / "+bytes.lastIndex+"   ·   "+bytes[pos].hex()+"   ·   "+bytes[pos].toString(2).padStart(8,'0')
            }
            header()
            for(b in 0..7){
                val k="$pos.$b"
                val mask=1 shl b
                bits.put(CheckBox(this).apply {
                    text="$b   ·   0x"+mask.hex()+"   "+(labels[k] ?: "Назначение не подтверждено")
                    setTextColor(if(k in labels) green else Color.WHITE)
                    isChecked=bytes[pos] and mask!=0
                    setOnCheckedChangeListener { _,checked->
                        bytes[pos]=if(checked) bytes[pos] or mask else bytes[pos] and mask.inv()
                        header()
                        refresh()
                    }
                })
            }
            refresh()
        }
        form.put(label(origin+" · "+source.title,15,green,true))
        form.put(label("Галочка = 1. Биты 7…0 в двоичной строке. Изменения только в телефоне. Подписи из вашего файла не проверяются автоматически.",13))
        form.put(box(true).apply{
            put(action("‹"){if(pos>0){pos--;drawBits()}},1f)
            put(action("Байт…"){
                android.app.AlertDialog.Builder(this@MainActivity).setTitle("Перейти к байту")
                    .setItems(bytes.indices.map { "$it · "+bytes[it].hex() }.toTypedArray()){_,i->pos=i;drawBits()}.show()
            },2f)
            put(action("›"){if(pos<bytes.lastIndex){pos++;drawBits()}},1f)
        })
        form.put(bits)
        form.put(preview)
        fun applyHex(s:String){
            val clean=parseHex(s)
            if(clean==null || clean.length!=original.length) return toast("Нужно байтов · "+bytes.size)
            clean.chunked(2).forEachIndexed { i,v->bytes[i]=v.toInt(16) }
            drawBits()
        }
        form.put(action("Сравнить с другой кодировкой"){
            paste("Заменить черновик","HEX той же длины",::applyHex)
        })
        form.put(action("Вставить подписи битов"){
            paste("Подписи для этого блока","По строке на бит, например 6.0=Название или LC,06,0,Название"){ raw->
                val map=bitLabels(raw,bytes.size)
                if(map.isEmpty()) toast("Нет корректных строк")
                else {
                    labels=map
                    prefs.edit().putString(key+"labels",map.entries.joinToString("\n"){ it.key+"="+it.value }).apply()
                    drawBits()
                    toast("Загружено подписей · "+labels.size)
                }
            }
        })
        form.put(action("Убрать подписи"){labels=emptyMap();prefs.edit().remove(key+"labels").apply();drawBits()})
        if(saved.isNotEmpty()) form.put(action("Загрузить черновик"){applyHex(saved)})
        form.put(action("Вернуть оригинал"){applyHex(original)})
        form.put(action("Сохранить черновик",true){
            prefs.edit().putString(key,hex()).putString(key+"original",original).apply()
            toast("Сохранено локально")
        })
        form.put(action("Копировать HEX черновика"){
            getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(android.content.ClipData.newPlainText("Черновик "+source.module.addr,hex()))
            toast("Черновик скопирован")
        })
        drawBits()
        android.app.AlertDialog.Builder(this).setTitle("Кодировка · "+source.module.addr)
            .setView(ScrollView(this).apply {addView(form)}).setNegativeButton("Закрыть",null).show()
    }

    private var peak=0.0
    private var demoClear=false
    private var lastLog=""
    private var busy=false

    private fun converter(){
        val form=panelBox()
        val field=EditText(this).apply{
            setTextColor(Color.WHITE)
            setHintTextColor(muted)
            hint="Пиковый расход, г/с"
            inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val result=label("120 г/с ≈ 150 л.с.",22,green,true)
        form.put(label("Оценка по пику ДМРВ при полной нагрузке вблизи уровня моря. На холостом ходу и при частичной нагрузке неприменима."))
        form.put(field)
        form.put(box(true).apply {
            put(action("Текущий"){
                readings[16]?.value?.let { field.setText(number(it)) } ?: toast("Нет показаний ДМРВ")
            },1f)
            put(action("Пик сеанса"){
                if(peak>0) field.setText(number(peak)) else toast("Нет показаний ДМРВ")
            },1f)
        })
        val confirm=CheckBox(this).apply{
            text="Это пик при полной нагрузке"
            setTextColor(Color.WHITE)
        }
        form.put(confirm)
        form.put(action("Рассчитать",true){
            val hp=estimatedHp(field.text.toString())
            result.text=when{
                hp==null->"Введите от 0,01 до 655,35 г/с"
                !confirm.isChecked->"Подтвердите условия замера"
                else->"≈ "+hp.roundToInt()+" л.с."
            }
        })
        form.put(result)
        form.put(label("Формула Ross-Tech · г/с ÷ 0,8. Это ориентир, без поправок на смесь и прошивку. Пик сеанса может оказаться неполным.",12))
        field.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun afterTextChanged(s:android.text.Editable?){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){
                confirm.isChecked=false
                result.text="—"
            }
        })
        android.app.AlertDialog.Builder(this).setTitle(if(demo) "ДЕМО · Мощность" else "Мощность по ДМРВ")
            .setView(ScrollView(this).apply { addView(form) }).setNegativeButton("Закрыть",null).show()
    }

    private fun requestFaults()=diagnose(Task.CODES)
    private fun diagnose(task:Task,targets:List<Module> = emptyList()){
        if(task!=Task.MISFIRE) loopBox?.isChecked=false
        if(busy) return toast("Дождитесь завершения запроса")
        if(demo){
            val d=Diagnostic(task,targets)
            if(task==Task.CLEAR) demoClear=true
            while(true){
                val cmd=d.next() ?: break
                val raw=when(cmd){
                    "ATDPN"->"A6"
                    "ATSH7E0","ATSH7DF"->"OK"
                    "22F187"->"62F18733543039303731313546"
                    "22F189"->"62F18930303430"
                    "220600"->"6206000203000C24070160"
                    "010C"->"410C0000"
                    "010D"->"410D00"
                    "04"->"44"
                    "1901FF"->if(demoClear) "5901FF000000" else "5901FF000002"
                    "1902FF"->if(demoClear) "5902FF" else "00B\r0:5902FF017100\r1:0903020004"
                    "03"->if(demoClear) "4300" else "43010171"
                    "07"->if(demoClear) "4700" else "47010302"
                    "0A"->"4A00"
                    "0600","0620","0640","0660","0680"->"46"+cmd.takeLast(2)+"00000001"
                    "06A0"->"46A078000000"
                    "06A2","06A3","06A4","06A5"->"46"+cmd.takeLast(2)+"0C2400"+(if(cmd=="06A3" && !demoClear) "03" else "00")+"0000FFFF"
                    "020200"->if(demoClear) "4202000000" else "4202000171"
                    "020000"->"42000008110000"
                    "020500"->"42050084"
                    "020C00"->"420C000B40"
                    "021000"->"421000BC"
                    "090A"->"490A0143444142"
                    "0904"->"4904013354303930373131354630303430"
                    else->if(cmd.startsWith("AT")) "OK" else "NO DATA"
                }
                val synthetic=if(task==Task.MODULES && cmd=="22F187") "62F18744454D4F" else raw
                d.accept(cmd,synthetic)
            }
            showReport(d)
        } else if(!link.ready) faults.text="Подключите адаптер"
        else if(link.request(task,targets)){
            clearRates()
            if(task==Task.CODES || task==Task.CLEAR || task==Task.CONFIRMED_CLEAR) scanReport=""
            busy=true
            faults.text=if(task==Task.CLEAR) "Проверка условий сброса…" else "Чтение…"
        }
    }

    private var scanReport=""
    private fun openBook(){
        loopBox?.isChecked=false
        val content=box().apply { setBackgroundColor(ink); setPadding(dp(14),dp(10),dp(14),0) }
        val input=EditText(this).apply {
            hint="P0299, 16683, G85, наддув"
            setTextColor(Color.WHITE)
            setHintTextColor(muted)
            setSingleLine()
            filters=arrayOf(android.text.InputFilter.LengthFilter(80))
        }
        val only=CheckBox(this).apply { text="Только VAG и коды с номером VAG";setTextColor(green) }
        val summary=label("",13)
        val results=ListView(this)
        content.put(input)
        val recent=Regex("""(?m)^([PCBU][0-3][0-9A-F]{3})\b""").findAll(scanReport)
            .map { it.groupValues[1] }.distinct().toList()
        if(recent.isNotEmpty()){
            val chips=box(true)
            recent.forEach { code->
                val chip=action(code){ input.setText(code); input.setSelection(code.length) }
                chips.addView(chip,LinearLayout.LayoutParams(dp(88),dp(48)).apply { marginEnd=dp(6) })
            }
            content.put(HorizontalScrollView(this).apply { addView(chips) })
        }
        content.put(only)
        content.put(summary)
        content.addView(results,LinearLayout.LayoutParams(-1,0,1f))
        var matches=emptyList<FaultEntry>()
        val adapter=object:BaseAdapter(){
            override fun getCount()=matches.size
            override fun getItem(position:Int)=matches[position]
            override fun getItemId(position:Int)=position.toLong()
            override fun getView(position:Int,convertView:View?,parent:ViewGroup):View{
                val item=getItem(position)
                val cell=convertView as? TextView ?: label("",15,Color.WHITE).apply {
                    setPadding(dp(4),dp(12),dp(4),dp(12))
                }
                cell.text=item.numbers+"   ·   "+item.family+"\n"+item.title
                return cell
            }
        }
        results.adapter=adapter
        results.setOnItemClickListener { _,_,index,_->
            val entry=matches[index]
            val extra=getSharedPreferences("engineLabels",MODE_PRIVATE).getString(entry.code,null)
            val note=if(extra==null) "" else "\n\nИз вашего отчёта VCDS · "+extra
            val details=label(entry.title+note+"\n\nСверьте блок и подкод. Числовые номера относятся к отчётам VAG. Не вводите сюда сырые байты UDS.",16,Color.WHITE).apply {
                setTextIsSelectable(true)
                setBackgroundColor(ink)
                setPadding(dp(20),dp(18),dp(20),dp(18))
            }
            android.app.AlertDialog.Builder(this).setTitle(entry.numbers)
                .setView(ScrollView(this).apply { addView(details) })
                .setPositiveButton("Закрыть",null).show()
        }
        val refresh=Runnable {
            matches=DtcBook.search(input.text.toString(),only.isChecked)
            summary.text="Найдено "+matches.size+" из "+DtcBook.entries.size+" · офлайн"
            adapter.notifyDataSetChanged()
            results.setSelection(0)
        }
        input.addTextChangedListener(object:android.text.TextWatcher{
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
            override fun afterTextChanged(s:android.text.Editable?){}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){
                input.removeCallbacks(refresh)
                input.postDelayed(refresh,150)
            }
        })
        only.setOnCheckedChangeListener { _,_-> refresh.run() }
        val dialog=android.app.Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val sources=action("Источники"){}
        content.put(box(true).apply {
            put(sources,1f)
            put(action("Закрыть",true){dialog.dismiss()},1f)
        })
        dialog.setContentView(content)
        dialog.setOnDismissListener { input.removeCallbacks(refresh) }
        dialog.show()
        dialog.window?.apply {
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        sources.setOnClickListener {
            android.app.AlertDialog.Builder(this).setTitle("Справочник")
                .setMessage(DtcBook.resource("notice.txt").use { it.readText() })
                .setPositiveButton("Закрыть",null).show()
        }
        refresh.run()
    }

    private fun importLabels(){
        val prefs=getSharedPreferences("engineLabels",MODE_PRIVATE)
        val input=EditText(this).apply {
            hint="Вставьте текст раздела 01 из Auto-Scan"
            minLines=3
            maxLines=8
            filters=arrayOf(android.text.InputFilter.LengthFilter(250000))
        }
        android.app.AlertDialog.Builder(this).setTitle("VCDS · двигатель 01")
            .setMessage("Сохранено описаний · "+prefs.all.size+"\nЛокально сохраняются только пары код — описание. Для сравнения сначала прочитайте ошибки на машине, затем вставьте свежий отчёт.")
            .setView(input).setNegativeButton("Отмена",null)
            .setNeutralButton("Забыть описания"){_,_->prefs.edit().clear().apply()}
            .setPositiveButton("Импорт"){_,_->
                val labels=vcdsLabels(input.text.toString())
                if(labels.isEmpty()) toast("Не найдены строки с номером, описанием и кодом на следующей строке")
                else {
                    val edit=prefs.edit()
                    labels.forEach { (k,v)->edit.putString(k,v) }
                    edit.apply()
                    if(scanReport.isEmpty() || demo) toast("Обработано описаний · "+labels.size)
                    else {
                        faults.text=withLabels(scanReport)
                        val message=label(compareFaults(labels,scanReport),15,Color.WHITE).apply {
                            setPadding(dp(20),dp(12),dp(20),dp(12))
                            setBackgroundColor(ink)
                            setTextIsSelectable(true)
                        }
                        android.app.AlertDialog.Builder(this).setTitle("Сравнение · двигатель 01")
                            .setView(ScrollView(this).apply { addView(message) })
                            .setPositiveButton("Закрыть",null).show()
                    }
                }
            }.show()
    }

    private fun withLabels(report:String):String{
        val labels=getSharedPreferences("engineLabels",MODE_PRIVATE).all
        if(labels.isEmpty()) return report
        val pattern=Regex("""^([PCBU][0-3][0-9A-F]{3})(?: [0-9A-F]{2})? · """)
        return report.lines().joinToString("\n"){ line->
            val code=pattern.find(line)?.groupValues?.get(1)
            val label=code?.let { labels[it] }
            if(label==null) line else line+"\nVCDS · "+label
        }
    }

    private fun showReport(d:Diagnostic){
        busy=false
        lastLog=d.log()
        if(!demo && (d.task==Task.CODES || d.sentClear)) scanReport=d.report()
        if(d.extraConfirmation){
            faults.text=d.report()+"\nОжидание подтверждения"
            android.app.AlertDialog.Builder(this).setTitle("Повторное подтверждение")
                .setMessage(d.report()+"\n\nПри движении управлять приложением может только пассажир. Рекомендуется остановиться и заглушить двигатель. ЭБУ может отклонить запрос. Коды, результаты тестов и стоп-кадры могут быть удалены.")
                .setNegativeButton("Отмена"){_,_->faults.text="Сброс отменён"}
                .setOnCancelListener { faults.text="Сброс отменён" }
                .setPositiveButton("Отправить запрос"){_,_->diagnose(Task.CONFIRMED_CLEAR)}.show()
            return
        }
        d.scan?.let { scan->
            if(d.obdFallback){
                if(d.vin.isNotEmpty()) ecuVin=d.vin
                if(!demo) scanReport=d.report().substringAfterLast("Общий запрос OBD-II")
            }
            scan.targets.forEach { codingCache.remove(it) }
            scan.codes.forEach { codingCache[it.module]=it }
            faults.text=(if(demo) "ДЕМО · синтетические ответы\n" else "")+d.report()
            return
        }
        if(d.task==Task.VAG){
            codingCache.remove(Module.ENGINE)
            if(d.coding.isNotEmpty()) codingCache[Module.ENGINE]=d.engineCoding()
        }
        val profile=d.profile()
        faults.text=(if(demo) "ДЕМО · пример ответа\n" else "")+
            (if(profile.isEmpty()) "" else profile+"\n\n")+withLabels(d.report())
        if(d.task==Task.INFO || d.task==Task.VAG){
            ecuVin=d.vin
            val expected=getSharedPreferences("vehicle",MODE_PRIVATE).getString("vin","").orEmpty()
            if(expected.isNotEmpty()) faults.append("\n"+vinStatus(expected))
        }
        if(d.sentClear && !demo){
            readings.clear()
            values.values.forEach { it.text="—" }
        }
    }

    private fun confirmClear(){
        loopBox?.isChecked=false
        if(!demo && !link.ready) return toast("Подключите адаптер")
        if(busy) return toast("Дождитесь завершения запроса")
        android.app.AlertDialog.Builder(this)
            .setTitle(if(demo) "Сбросить демо-коды?" else "Удалить ошибки OBD-II?")
            .setMessage(if(demo) "Имитация без отправки команд автомобилю." else
                "Сохраните коды и стоп-кадр. Рекомендуется остановиться, заглушить двигатель и включить зажигание. Не пользуйтесь телефоном за рулём.\n\nКоманда 04 удалит сбрасываемые коды и стоп-кадры, обнулит готовность мониторов в ответивших блоках OBD-II. Постоянные коды останутся. Отменить удаление нельзя.")
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Сбросить"){_,_->diagnose(Task.CLEAR)}.show()
    }

    override fun onPause(){
        loopBox?.isChecked=false
        if(::link.isInitialized) link.abortClear()
        super.onPause()
    }

    private fun record(id:Int,r:Reading){
        rateViews[id]?.let { view->
            if(r.value==null){
                rates.remove(id)
                view.text="Частота · —"
            } else {
                val hz=rates.getOrPut(id){Rate()}.sample(SystemClock.elapsedRealtime())
                view.text=if(hz==null) "Частота · …" else String.format(Locale.US,"%.2f Гц",hz)
            }
        }
        readings[id]=r
        if(id==16) peak=max(peak,r.value ?: 0.0)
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
            scanReport=""
            lastLog=""
            ecuVin=""
            codingCache.clear()
            peak=0.0
            demoClear=false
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
        val samples=mapOf(112 to "030C800F000000000000",1 to "81070000",14 to "8C",31 to "0350",33 to "000A",46 to "20",49 to "013D",51 to "64",60 to "19A0",67 to "0027",69 to "05",70 to "40",73 to "26",76 to "14",89 to "01FE",90 to "00",94 to "0010",97 to "8D",98 to "89",99 to "00FA",3 to "0200",4 to "30",5 to "84",7 to "86",11 to "23",13 to "00",
            15 to "45",17 to "20",35 to "01F4",47 to "93",66 to "36B0",68 to "8000",92 to "7F")
        discover((samples.keys+listOf(6,12,16)).sorted())
        timer.post(object:Runnable{
            override fun run(){
                val t=tick++/4.0
                val dynamic=mapOf(6 to (128+4*sin(2*t)).roundToInt().hex(),
                    12 to ((720+14*sin(t))*4).roundToInt().hex().padStart(4,'0'),
                    16 to (182+12*sin(t)+4*cos(3*t)).roundToInt().hex().padStart(4,'0'))
                (samples+dynamic+(1 to if(demoClear) "00070000" else "81070000")).forEach { (id,hex)->record(id,Catalog[id].read("41"+id.hex()+hex)) }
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