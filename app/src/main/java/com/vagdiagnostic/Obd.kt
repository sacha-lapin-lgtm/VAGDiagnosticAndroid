package com.vagdiagnostic

fun Int.hex()=toString(16).uppercase().padStart(2,'0')
// ELM with CAN auto-formatting and headers disabled prints a length
// followed by numbered lines for longer replies. Reject incomplete sets.
internal fun longFrames(raw:String):List<String>{
    val result=mutableListOf<String>()
    var size=0
    var index=0
    var bytes=""
    for(line in raw.uppercase().lines()){
        val s=line.replace(" ","").trim('>','\t')
        when {
            s.matches(Regex("[0-9A-F]{3}"))->{
                size=s.toInt(16)*2
                index=0
                bytes=""
            }
            size>0 && s.startsWith(index.toString(16).uppercase()+":")->{
                val chunk=s.substringAfter(':')
                if(chunk.length%2!=0 || !chunk.matches(Regex("[0-9A-F]+"))) break
                bytes+=chunk
                index++
                if(bytes.length>=size){
                    result.add(bytes.take(size))
                    size=0
                }
            }
            s.isNotEmpty()->size=0
        }
    }
    return result
}

private fun payloads(pid:Int,raw:String):List<String>{
    val key="41"+pid.hex()
    return (frames(raw)+if(':' in raw) longFrames(raw) else emptyList()).filter { it.startsWith(key) && it.length>4 && it.length%2==0 }.map { it.drop(4) }
}

fun supported(base:Int,raw:String):List<Int>? {
    val masks=payloads(base,raw).filter { it.length==8 }.map { it.toLong(16) }
    if(masks.isEmpty()) return null
    val bits=masks.reduce { x,y -> x or y }
    return (1..32).filter { bits and (1L shl (32-it)) != 0L }.map { base+it }
}

data class Reading(val display:String,val value:Double?=null,val raw:String="")
fun number(n:Double)=String.format(java.util.Locale.US,"%.3f",n).trimEnd('0').trimEnd('.').replace('.',',')
private fun trimFuel(a:Int)=(a-128)*100.0/128
private fun fault(pair:String):String {
    val n=pair.first().digitToInt(16)
    return "PCBU"[n/4].toString()+(n%4)+pair.drop(1)
}

class Pid(val id:Int,val title:String,val unit:String,val help:String,
          val size:Int,val numeric:Boolean,val decodeBytes:(List<Int>)->Reading) {
    val cmd="01"+id.hex()
    fun read(raw:String):Reading {
        val replies=payloads(id,raw).distinct()
        val hex=replies.firstOrNull() ?: return Reading(if("NO DATA" in raw.uppercase()) "Нет данных" else "Нет разбора",raw=raw.trim())
        val result=if(hex.length<size*2) Reading("Короткий ответ") else decodeBytes(hex.chunked(2).map { it.toInt(16) })
        return result.copy(display=result.display+if(replies.size>1) " · 1 из "+replies.size else "",raw=raw.trim())
    }
}

object Catalog {
    private val known=mutableMapOf<Int,Pid>()
    private val extra=mapOf(
        95 to "Экологические требования",101 to "Вспомогательные входы и выходы",
        105 to "Контур EGR",106 to "Воздушная заслонка дизеля",107 to "Температура EGR",
        108 to "Управление дросселем",109 to "Регулировка давления топлива",110 to "Давление впрыска",
        111 to "Давление перед компрессором",112 to "Регулировка наддува",113 to "Геометрия турбины",
        114 to "Перепускной клапан турбины",115 to "Давление выпуска",116 to "Обороты турбины",
        117 to "Температура турбины 1",118 to "Температура турбины 2",119 to "Охладитель наддува",
        122 to "Перепад давления DPF",123 to "Сажевый фильтр",124 to "Температура DPF",
        125 to "Контроль NOx",126 to "Контроль частиц",127 to "Время работы мотора",
        129 to "Время AECD 1–5",130 to "Время AECD 6–10",131 to "Датчик NOx",
        132 to "Температура коллектора",133 to "Реагент NOx",134 to "Датчик частиц",
        135 to "Давление впуска",136 to "Система SCR",137 to "Время AECD 11–15",
        138 to "Время AECD 16–20",139 to "Очистка выхлопа дизеля",140 to "Широкополосный зонд",
        143 to "Частицы по рядам",144 to "Система WWH-OBD",145 to "Система WWH-OBD",
        146 to "Управление топливом",147 to "Счётчики WWH-OBD",148 to "Предупреждения NOx",
        152 to "Температура выпуска",153 to "Температура выпуска",154 to "Батарея гибрида",
        155 to "Реагент AdBlue",156 to "Кислородные датчики",157 to "Подача топлива",
        158 to "Поток выхлопных газов",159 to "Использование топливной системы",
        161 to "Скорректированный NOx",163 to "Давление EVAP",167 to "NOx 3 и 4",
        168 to "Скорректированный NOx 3 и 4",195 to "Уровень топлива A/B",196 to "Контроль частиц"
    )
    operator fun get(id:Int)=known.getOrPut(id){
        Pid(id,extra[id] ?: "Параметр "+id.hex(),"","Нет проверенной формулы. Ниже показан ответ адаптера.",1,false){
            Reading("HEX "+it.joinToString(" "){ b->b.hex() })
        }
    }
    private fun scalar(id:Int,title:String,unit:String,help:String,size:Int=1,f:(Int)->Double={it.toDouble()}){
        known[id]=Pid(id,title,unit,help,size,true){ bytes->
            val n=f(if(size==2) bytes[0]*256+bytes[1] else bytes[0])
            Reading(number(n)+" "+unit,n)
        }
    }
    private fun status(id:Int,title:String,help:String,size:Int,fn:(List<Int>)->String){
        known[id]=Pid(id,title,"",help,size,false){ Reading(fn(it)) }
    }
    init {
        val pct:(Int)->Double={it*100.0/255}
        val temp:(Int)->Double={it-40.0}
        scalar(4,"Нагрузка двигателя","%","Расчётная доля доступной нагрузки при текущих оборотах.",1,pct)
        scalar(5,"Температура ОЖ","°C","Температура охлаждающей жидкости двигателя.",1,temp)
        for(i in 6..9) scalar(i,(if(i%2==0) "STFT" else "LTFT")+" · ряд "+(1+(i-6)/2),"%",
            (if(i%2==0) "Мгновенная" else "Накопленная")+" коррекция смеси. Плюс означает добавление топлива, минус — уменьшение.",1,::trimFuel)
        scalar(10,"Давление топлива","кПа","Избыточное давление относительно атмосферы."){it*3.0}
        scalar(11,"MAP · давление","кПа","Абсолютное давление во впускном коллекторе, включая атмосферное.")
        scalar(12,"Обороты RPM","об/мин","Частота вращения коленвала. Сравнивайте с расходом воздуха.",2){it/4.0}
        scalar(13,"Скорость","км/ч","Скорость автомобиля по данным ЭБУ.")
        scalar(14,"Угол зажигания","°","Угол опережения зажигания первого цилиндра."){it/2.0-64}
        scalar(15,"Воздух на впуске","°C","Температура воздуха на входе в двигатель.",1,temp)
        scalar(16,"MAF · ДМРВ","г/с","Масса воздуха за секунду. На прогретом моторе сопоставьте с RPM, STFT и LTFT. Одного значения для диагноза мало.",2){it/100.0}
        scalar(17,"Дроссель","%","Абсолютное положение заслонки по датчику.",1,pct)
        scalar(31,"После запуска","с","Время работы с последнего запуска двигателя.",2)
        scalar(33,"Пробег с MIL","км","Путь с включённым индикатором Check Engine.",2)
        scalar(34,"Рампа относительно впуска","кПа","Разность давлений в рампе и коллекторе.",2){it*0.079}
        scalar(35,"Давление в рампе","кПа","Избыточное давление топлива в рампе прямого впрыска.",2){it*10.0}
        scalar(44,"Запрос EGR","%","Команда рециркуляции выхлопных газов.",1,pct)
        scalar(45,"Отклонение EGR","%","Расхождение фактической и заданной рециркуляции.",1,::trimFuel)
        scalar(46,"Продувка адсорбера","%","Команда клапану системы улавливания паров бензина.",1,pct)
        scalar(47,"Уровень топлива","%","Доля заполнения бака.",1,pct)
        scalar(48,"Прогревы","циклов","Число прогревов после удаления ошибок.")
        scalar(49,"После сброса","км","Путь с момента удаления ошибок.",2)
        scalar(50,"Давление EVAP","Па","Давление паров топлива в системе EVAP.",2){it.toShort()/4.0}
        scalar(51,"Барометр","кПа","Атмосферное давление по данным ЭБУ.")
        for(i in 60..63) scalar(i,"Катализатор · ряд "+(1+i%2)+" / "+(1+(i-60)/2),"°C","Температура катализатора. Второе число обозначает датчик.",2){it/10.0-40}
        scalar(66,"Питание ЭБУ","В","Напряжение на блоке управления двигателем.",2){it/1000.0}
        scalar(67,"Абсолютная нагрузка","%","Наполнение цилиндров относительно эталона. Может превышать 100 %.",2,pct)
        scalar(68,"Заданная λ","λ","Целевой коэффициент состава смеси. Единица соответствует стехиометрии.",2){it/32768.0}
        scalar(69,"Дроссель · относит.","%","Открытие относительно закрытого положения.",1,pct)
        scalar(70,"За бортом","°C","Температура окружающего воздуха.",1,temp)
        for(i in 71..75) scalar(i,(if(i<73) "Дроссель " else "Педаль газа ")+('B'+(i-71)),"%","Сигнал соответствующего канала датчика положения.",1,pct)
        scalar(76,"Привод дросселя","%","Заданное ЭБУ открытие заслонки.",1,pct)
        scalar(77,"Работа с MIL","мин","Время работы с включённой лампой Check Engine.",2)
        scalar(78,"Время после сброса","мин","Время работы после очистки ошибок.",2)
        scalar(80,"Предел MAF","г/с","Верхняя граница шкалы расходомера.",4){it*10.0}
        scalar(82,"Этанол","%","Содержание этанола в топливе.",1,pct)
        scalar(83,"EVAP · абс.","кПа","Абсолютное давление паров топлива.",2){it/200.0}
        scalar(84,"EVAP · пары","Па","Давление в системе улавливания паров.",2){it.toShort().toDouble()}
        scalar(89,"Рампа · абс.","кПа","Абсолютное давление в топливной рампе.",2){it*10.0}
        scalar(90,"Педаль газа","%","Положение относительно отпущенной педали.",1,pct)
        scalar(91,"Батарея гибрида","%","Остаточный ресурс тяговой батареи.",1,pct)
        scalar(92,"Масло двигателя","°C","Температура моторного масла.",1,temp)
        scalar(93,"Угол впрыска","°","Момент подачи топлива в градусах поворота коленвала.",2){it/128.0-210}
        scalar(94,"Расход топлива","л/ч","Подача топлива за час при текущем режиме.",2){it/20.0}
        for(i in 97..98) scalar(i,if(i==97) "Запрос момента" else "Текущий момент","%","Доля эталонного крутящего момента."){it-125.0}
        scalar(99,"Эталонный момент","Н·м","База для перевода относительного момента в Н·м.",2)
        scalar(141,"Дроссель G","%","Положение заслонки по каналу G.",1,pct)
        scalar(142,"Трение двигателя","%","Потери на трение в долях эталонного момента."){it-125.0}
        status(1,"Check Engine","Состояние лампы и число сохранённых кодов. Для списка откройте «Ошибки».",4){
            (if(it[0]>=128) "Горит" else "Погашена")+" · кодов "+(it[0] and 127)
        }
        status(2,"Стоп-кадр","Код неисправности, при которой сохранён снимок параметров.",2){
            if(it[0]+it[1]==0) "Нет кода" else fault(it[0].hex()+it[1].hex())
        }
        status(3,"Контур смеси","Замкнутый контур использует обратную связь лямбда-зонда.",2){ a->
            a.take(2).joinToString(" / "){when(it){
                0->"Неактивен"; 1->"Прогрев"; 2->"Замкнут"; 4->"Разомкнут по нагрузке"
                8->"Разомкнут из-за сбоя"; 16->"Замкнут со сбоем"; else->it.hex()
            }}
        }
        status(18,"Вторичный воздух","Направление подачи дополнительного воздуха в выпуск.",1){
            when(it[0]){1->"До катализатора";2->"После катализатора";4->"Выкл.";8->"По запросу";else->it[0].hex()}
        }
        for(i in listOf(19,29)) status(i,"Лямбда-зонды","Перечень установленных датчиков по рядам цилиндров.",1){ a->
            val count=if(i==19) 4 else 2
            (0..7).filter { a[0] and (1 shl it)!=0 }.joinToString { "Р"+(1+it/count)+" Д"+(1+it%count) }.ifEmpty{"Нет"}
        }
        for(i in 20..27) known[i]=Pid(i,"Зонд "+(i-19),"В","Напряжение кислородного датчика и быстрая коррекция смеси.",2,true){
            val v=it[0]/200.0
            Reading(number(v)+" В"+if(it[1]==255) "" else " · "+number(trimFuel(it[1]))+" %",v)
        }
        for(i in (36..43)+(52..59)) known[i]=Pid(i,"Широкополосный зонд "+(1+i%16-4),"λ","Коэффициент состава смеси и сигнал зонда. График показывает λ.",4,true){
            val v=(it[0]*256+it[1])/32768.0
            val signal=it[2]*256+it[3]
            Reading("λ "+number(v)+" · "+if(i<52) number(signal/8192.0)+" В" else number(signal/256.0-128)+" мА",v)
        }
        status(28,"Стандарт OBD","Стандарт бортовой диагностики автомобиля.",1){
            listOf("—","OBD-II CARB","OBD EPA","OBD и OBD-II","OBD-I","Без OBD","EOBD","EOBD и OBD-II","EOBD и OBD","EOBD, OBD и OBD-II","JOBD").getOrNull(it[0]) ?: "Код "+it[0]
        }
        status(30,"Вал отбора мощности","Статус привода вспомогательного оборудования.",1){if(it[0] and 1==1) "Включён" else "Выключен"}
        status(65,"Самопроверки","Незавершённые проверки за текущую поездку из числа включённых.",4){ a->
            val names=if(a[1] and 8==0) listOf("Катализатор","Нагрев","EVAP","Воздух","Кондиционер","Зонды","Нагрев зондов","EGR") else listOf("NMHC","NOx","—","Наддув","—","Выпуск","Фильтр","EGR")
            val pending=(0..7).filter { (a[2] and a[3] and (1 shl it))!=0 }.map { names[it] }+
                (0..2).filter { (a[1] and (a[1] shr 4) and (1 shl it))!=0 }.map { listOf("Пропуски","Топливо","Компоненты")[it] }
            pending.joinToString().ifEmpty{"Нет незавершённых"}
        }
        status(79,"Пределы измерений","Верхние границы шкал λ, напряжения, тока и давления впуска.",4){
            "λ "+it[0]+" · "+it[1]+" В · "+it[2]+" мА · "+it[3]*10+" кПа"
        }
        status(81,"Тип топлива","Вид топлива по данным блока управления.",1){
            listOf("Не указан","Бензин","Метанол","Этанол","Дизель","Пропан-бутан","Метан","Пропан","Электричество").getOrNull(it[0]) ?: "Код "+it[0]
        }
        for(i in 85..88) status(i,if(i%2==1) "Вторичная STFT" else "Вторичная LTFT","Коррекция по задним зондам в процентах. Ряды "+if(i<87) "1 и 3" else "2 и 4",2){ a->
            a.take(2).joinToString(" / "){number(trimFuel(it))+" %"}
        }
        status(100,"Карта момента","Проценты на холостом ходу и в четырёх опорных точках.",5){it.take(5).joinToString { b->(b-125).toString()+" %" }}
        for(i in 102..104) status(i,listOf("Расход воздуха","Температура ОЖ","Воздух на впуске")[i-102],"Каналы датчиков 1 и 2.",if(i==102) 5 else 3){ a->
            (0..1).filter { a[0] and (1 shl it)!=0 }.joinToString { k->
                (k+1).toString()+" · "+if(i==102) number((a[1+2*k]*256+a[2+2*k])/32.0)+" г/с" else (a[k+1]-40).toString()+" °C"
            }.ifEmpty{"Нет каналов"}
        }
        for(i in 120..121) status(i,"Температура выпуска · ряд "+(i-119),"Температура отработавших газов по доступным датчикам.",9){ a->
            (0..3).filter { (a[0] and (1 shl it))!=0 }.joinToString { k->
                (k+1).toString()+" · "+number((a[1+k*2]*256+a[2+k*2])/10.0-40)+" °C"
            }.ifEmpty { "Нет каналов" }
        }
        scalar(162,"Топливо на такт","мг/такт","Масса топлива на рабочий такт цилиндра.",2){it/32.0}
        known[164]=Pid(164,"Передаточное отношение","","Отношение скоростей валов. По нему нельзя однозначно определить номер передачи DSG.",4,true){
            if((it[0] and 2)==0) Reading("Нет канала") else {
                val ratio=(it[2]*256+it[3])/1000.0
                Reading(number(ratio),ratio)
            }
        }
        status(165,"Запрос AdBlue","Заданная дозировка реагента дизельного двигателя.",4){
            if((it[0] and 1)==0) "Нет канала" else number(it[1]/2.0)+" %"
        }
        status(169,"Кнопка отключения ABS","Состояние переключателя по данным OBD.",4){
            if((it[0] and 1)==0) "Нет канала" else if((it[1] and 1)==1) "Да" else "Нет"
        }
        known[112]=Pid(112,"Наддув A · задание и факт","кПа","Давление канала A. График показывает фактическое давление. Δ = факт минус задание.",10,true,::boostReading)
        known[166]=Pid(166,"Одометр","км","Пробег, сообщаемый ЭБУ.",4,true){
            val km=it.take(4).fold(0L){n,b->n*256+b}/10.0
            Reading(number(km)+" км",km)
        }
    }
}
private fun frames(raw:String) = raw.uppercase().lines().map {
    it.replace("SEARCHING...","").replace(" ","").trim('>','\t')
}.filter { it.matches(Regex("[0-9A-F]+")) }

// Mode 03 on CAN, headers off. Reject incomplete or ambiguous replies.
fun codes(raw:String):List<String>? {
    val result = mutableSetOf<String>()
    val replies = frames(raw).filter { it.startsWith("43") }
    if(replies.isEmpty() || ':' in raw) return null
    for(line in replies) {
        if(line.length<4) return null
        val count = line.substring(2,4).toInt(16)
        val rest = line.drop(4)
        if(rest.length < count*4 || rest.drop(count*4).any { it!='0' }) return null
        for(pair in rest.take(count*4).chunked(4)) {
            if(pair=="0000") return null
            val n = pair.first().digitToInt(16)
            result += "PCBU"[n/4].toString() + (n%4) + pair.drop(1)
        }
    }
    return result.toList()
}
