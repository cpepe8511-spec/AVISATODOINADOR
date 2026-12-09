package com.mio.compromisos

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.*
import android.widget.*
import java.text.SimpleDateFormat
import java.util.*

class MainActivity : Activity() {
    private var items: MutableList<Item> = mutableListOf()
    private var inEdit = false
    private val loc = Locale("es", "MX")
    private val df = SimpleDateFormat("EEE d MMM yyyy, h:mm a", loc)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }
    private fun lbl(t: String) = TextView(this).apply { text = t; textSize = 13f; setTextColor(0xFF555555.toInt()); setPadding(0, dp(14), 0, 0) }
    private fun spin(a: Array<String>, sel: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, a); setSelection(sel)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        if (Build.VERSION.SDK_INT >= 31 && !getSystemService(AlarmManager::class.java).canScheduleExactAlarms())
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        Sched.all(this); showList()
    }

    override fun onBackPressed() { if (inEdit) showList() else super.onBackPressed() }

    private fun showList() {
        inEdit = false; items = Store.load(this)
        val now = System.currentTimeMillis()
        val eod = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59) }.timeInMillis
        val pend = items.filter { !it.done }
        val over = pend.filter { it.rep == 0 && it.time < now }.sortedBy { it.time }
        val rest = pend.filter { it !in over }
        val today = rest.filter { Sched.nextOcc(it, now) <= eod }.sortedBy { Sched.nextOcc(it, now) }
        val upc = rest.filter { Sched.nextOcc(it, now) > eod }.sortedBy { Sched.nextOcc(it, now) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xFFF5F5F5.toInt()) }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(28), dp(8), dp(8)) }
        top.addView(TextView(this).apply { text = "Mis compromisos"; textSize = 22f; setTypeface(null, Typeface.BOLD); setTextColor(Color.BLACK) }, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(btn("⋯") { menu() })
        root.addView(top)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), dp(12)) }
        sec(col, "VENCIDOS", over, now); sec(col, "HOY", today, now); sec(col, "PRÓXIMOS", upc, now); sec(col, "HECHOS", items.filter { it.done }, now)
        if (items.isEmpty()) col.addView(TextView(this).apply { text = "Aún no tienes compromisos.\nToca “＋ Nuevo” o “🎤 Por voz”."; textSize = 16f; setPadding(dp(8), dp(40), dp(8), 0) })
        root.addView(ScrollView(this).apply { addView(col) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = LinearLayout(this).apply { setPadding(dp(8), dp(4), dp(8), dp(8)) }
        bar.addView(btn("＋ Nuevo") { edit(null) }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(btn("🎤 Voz") { voice() }, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(btn("📚 Estudio") { showStudy() }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(bar)
        setContentView(root)
    }

    private fun sec(col: LinearLayout, t: String, l: List<Item>, now: Long) {
        if (l.isEmpty()) return
        col.addView(TextView(this).apply { text = t; textSize = 13f; setTypeface(null, Typeface.BOLD); setTextColor(0xFF555555.toInt()); setPadding(dp(4), dp(16), 0, 0) })
        l.forEach { col.addView(card(it, now)) }
    }

    private fun card(x: Item, now: Long): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(0, 0, dp(8), 0)
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(12).toFloat() }
        }
        row.addView(View(this).apply { setBackgroundColor(CAT_COLORS[x.cat]) }, LinearLayout.LayoutParams(dp(6), dp(64)))
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(10), dp(8), dp(10)) }
        tx.addView(TextView(this).apply { text = (if (x.birth > 0) "🎂 " else "") + x.title; textSize = 17f; setTypeface(null, Typeface.BOLD); setTextColor(Color.BLACK) })
        val late = x.rep == 0 && !x.done && x.time < now
        tx.addView(TextView(this).apply {
            text = df.format(Date(Sched.nextOcc(x, now))) + (if (x.rep > 0) " · " + REPS[x.rep] else "")
            textSize = 13f; setTextColor(if (late) Color.RED else Color.DKGRAY)
        })
        if (x.notes.isNotEmpty()) tx.addView(TextView(this).apply { text = x.notes; textSize = 12f; setTextColor(Color.GRAY) })
        row.addView(tx, LinearLayout.LayoutParams(0, -2, 1f))
        if (x.rep == 0 && !x.done) row.addView(Button(this).apply { text = "✓"; setOnClickListener { x.done = true; Store.save(this@MainActivity, items); showList() } })
        row.setOnClickListener { edit(x) }
        row.layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
        return row
    }

    private fun edit(x0: Item?) {
        inEdit = true
        val x = x0 ?: Item(time = Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0) }.timeInMillis)
        val isNew = x.id == 0L
        val cal = Calendar.getInstance().apply { timeInMillis = x.time }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(28), dp(16), dp(24)) }
        val title = EditText(this).apply { hint = "¿Qué compromiso es? (se dirá en voz alta)"; setText(x.title) }
        val notes = EditText(this).apply { hint = "Notas (teléfono, dirección…)"; setText(x.notes) }
        val dBtn = Button(this); val tBtn = Button(this)
        fun refresh() {
            dBtn.text = "📅 " + SimpleDateFormat("EEEE d 'de' MMMM yyyy", loc).format(cal.time)
            tBtn.text = "⏰ " + SimpleDateFormat("h:mm a", loc).format(cal.time)
        }
        refresh()
        dBtn.setOnClickListener { DatePickerDialog(this, { _, y, mo, d -> cal.set(y, mo, d); refresh() }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show() }
        tBtn.setOnClickListener { TimePickerDialog(this, { _, hh, mm -> cal.set(Calendar.HOUR_OF_DAY, hh); cal.set(Calendar.MINUTE, mm); refresh() }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), false).show() }
        val catS = spin(CATS, x.cat); val repS = spin(REPS, x.rep); val modeS = spin(MODES, x.mode)
        val cbs = OFF_NAMES.mapIndexed { i, n -> CheckBox(this).apply { text = n; isChecked = ((x.offs shr i) and 1) == 1 } }
        val bday = CheckBox(this).apply { text = "🎂 Es cumpleaños (se repite cada año)"; isChecked = x.birth > 0 || (x.cat == 5 && x.rep == 4) }
        val birthY = EditText(this).apply { hint = "Año de nacimiento (opcional, para decir la edad)"; inputType = InputType.TYPE_CLASS_NUMBER; if (x.birth > 0) setText(x.birth.toString()) }
        val vibC = CheckBox(this).apply { text = "Vibrar"; isChecked = x.vib }
        val insC = CheckBox(this).apply { text = "Insistir hasta que lo apague (máx. 5 min)"; isChecked = x.insist }
        col.addView(title); col.addView(notes); col.addView(dBtn); col.addView(tBtn)
        col.addView(lbl("Categoría")); col.addView(catS)
        col.addView(lbl("Repetir")); col.addView(repS); col.addView(bday); col.addView(birthY)
        col.addView(lbl("Avisarme")); cbs.forEach { col.addView(it) }
        col.addView(lbl("Tipo de aviso")); col.addView(modeS); col.addView(vibC); col.addView(insC)
        col.addView(btn("Guardar") {
            val tt = title.text.toString().trim()
            if (tt.isEmpty()) { toast("Escribe el compromiso"); return@btn }
            cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            x.title = tt; x.notes = notes.text.toString().trim(); x.time = cal.timeInMillis
            x.cat = if (bday.isChecked && catS.selectedItemPosition == 0) 5 else catS.selectedItemPosition
            x.rep = if (bday.isChecked) 4 else repS.selectedItemPosition
            x.offs = cbs.foldIndexed(0) { i, a, c -> if (c.isChecked) a or (1 shl i) else a }; if (x.offs == 0) x.offs = 1
            x.birth = if (bday.isChecked) birthY.text.toString().toIntOrNull() ?: 0 else 0
            x.mode = modeS.selectedItemPosition; x.vib = vibC.isChecked; x.insist = insC.isChecked; x.done = false
            if (isNew) { x.id = Store.nextId(this); items.add(x) }
            Store.save(this, items); toast("Guardado"); showList()
        })
        if (!isNew) col.addView(btn("Eliminar") {
            AlertDialog.Builder(this).setMessage("¿Eliminar este compromiso?").setPositiveButton("Eliminar") { _, _ ->
                Sched.cancel(this, x); items.remove(x); Store.save(this, items); showList()
            }.setNegativeButton("No", null).show()
        })
        col.addView(btn("Cancelar") { showList() })
        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun num(v: Int) = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(v.toString()) }

    private fun showStudy() {
        inEdit = true
        val pr = Study.p(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(28), dp(16), dp(24)) }
        col.addView(TextView(this).apply { text = "📚 Bloques de estudio"; textSize = 22f; setTypeface(null, Typeface.BOLD); setTextColor(Color.BLACK) })
        col.addView(TextView(this).apply {
            text = "Ciclo: Estudio → Descanso → Repaso → Estudio. En el repaso intenta recordar lo estudiado sin mirar tus apuntes. Una voz te avisa cada cambio, aunque el teléfono esté bloqueado. Cada 4 bloques el descanso es largo (3 veces el normal)."
            textSize = 13f; setPadding(0, dp(8), 0, dp(8))
        })
        val s = num(pr.getInt("s", 25)); val b = num(pr.getInt("b", 5)); val r = num(pr.getInt("r", 5)); val n = num(pr.getInt("n", 4))
        fun preset(a: Int, bb: Int, rr: Int, nn: Int) { s.setText("$a"); b.setText("$bb"); r.setText("$rr"); n.setText("$nn") }
        val row = LinearLayout(this)
        row.addView(btn("25 / 5") { preset(25, 5, 5, 4) }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(btn("50 / 10") { preset(50, 10, 5, 3) }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(btn("90 / 20") { preset(90, 20, 10, 2) }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(lbl("Preajustes (estudio / descanso en minutos)")); col.addView(row)
        col.addView(lbl("Estudio (min)")); col.addView(s)
        col.addView(lbl("Descanso (min)")); col.addView(b)
        col.addView(lbl("Repaso (min)")); col.addView(r)
        col.addView(lbl("Número de bloques de estudio")); col.addView(n)
        if (Study.active(this)) {
            val ph = Study.current(this).getOrNull(pr.getInt("idx", 0))
            if (ph != null) col.addView(TextView(this).apply {
                text = "▶ En curso: " + Study.NAMES[ph.kind] + " · termina a las " + SimpleDateFormat("h:mm a", loc).format(Date(pr.getLong("end", 0)))
                textSize = 15f; setTextColor(0xFF2E7D32.toInt()); setPadding(0, dp(16), 0, 0)
            })
        }
        col.addView(btn("▶ Iniciar sesión") {
            val a = s.text.toString().toIntOrNull() ?: 0; val bb = b.text.toString().toIntOrNull() ?: 0
            val rr = r.text.toString().toIntOrNull() ?: 0; val nn = n.text.toString().toIntOrNull() ?: 0
            if (a !in 1..180 || bb !in 1..60 || rr !in 1..60 || nn !in 1..12) { toast("Revisa los números (estudio 1–180, descanso y repaso 1–60, bloques 1–12)"); return@btn }
            pr.edit().putInt("s", a).putInt("b", bb).putInt("r", rr).putInt("n", nn).apply()
            startForegroundService(Intent(this, StudyService::class.java).setAction("START"))
            toast("Sesión iniciada: " + Study.phases(a, bb, rr, nn).sumOf { it.min } + " min en total. Puedes bloquear el teléfono.")
            showList()
        })
        col.addView(btn("■ Detener sesión") { Study.stop(this); getSystemService(NotificationManager::class.java).cancel(88); toast("Sesión detenida"); showList() })
        col.addView(btn("Volver") { showList() })
        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun menu() {
        AlertDialog.Builder(this).setItems(arrayOf("Probar aviso con voz", "Exportar respaldo", "Importar respaldo", "Hacer los avisos confiables")) { _, w ->
            when (w) { 0 -> startForegroundService(Intent(this, AlarmService::class.java).putExtra("id", -1L).putExtra("off", 0).putExtra("occ", 0L))
                1 -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Store.toJson(items)), "Guardar respaldo"))
                2 -> imp(); 3 -> battery() }
        }.show()
    }

    private fun imp() {
        val e = EditText(this); e.hint = "Pega aquí tu respaldo"
        AlertDialog.Builder(this).setTitle("Importar respaldo").setView(e).setPositiveButton("Importar") { _, _ ->
            try {
                val l = Store.parse(e.text.toString()); val mx = l.maxOfOrNull { it.id } ?: 0
                val p = Store.prefs(this); if (p.getLong("nid", 1) <= mx) p.edit().putLong("nid", mx + 1).apply()
                Store.save(this, l); showList(); toast("Importados: ${l.size}")
            } catch (ex: Exception) { toast("Respaldo no válido") }
        }.setNegativeButton("Cancelar", null).show()
    }

    private fun battery() {
        AlertDialog.Builder(this).setTitle("Avisos confiables").setMessage(
            "1) Permite “sin restricciones” de batería para esta app.\n\n2) En tu Honor: Ajustes > Batería > Inicio de apps > Compromisos > Administrar manualmente y activa las 3 opciones.\n\n3) Deja las notificaciones activadas.")
            .setPositiveButton("Continuar") { _, _ ->
                try { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } catch (e: Exception) {}
            }.show()
    }

    private fun voice() {
        try {
            startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "Ej: junta mañana a las 5 de la tarde"), 7)
        } catch (e: Exception) { toast("Tu teléfono no tiene dictado por voz disponible") }
    }

    override fun onActivityResult(r: Int, c: Int, d: Intent?) {
        super.onActivityResult(r, c, d)
        if (r == 7 && c == RESULT_OK) {
            val t = d?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() ?: return
            edit(parseVoice(t))
        }
    }

    private fun parseVoice(s: String): Item {
        var t = s.lowercase(loc)
        val c = Calendar.getInstance().apply { set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        var h = 9; var m = 0
        val re = Regex("a las? (\\d{1,2})(?:[: ](\\d{2}))?\\s*(de la mañana|de la tarde|de la noche|de la madrugada|a\\. ?m\\.?|p\\. ?m\\.?|am|pm)?")
        re.find(t)?.let { r ->
            h = r.groupValues[1].toInt(); m = r.groupValues[2].ifEmpty { "0" }.toInt()
            val p = r.groupValues[3]
            val pm = p.contains("tarde") || p.contains("noche") || p.startsWith("p")
            val am = p.contains("mañana") || p.contains("madrugada") || p.startsWith("a")
            if (pm && h < 12) h += 12 else if (am && h == 12) h = 0 else if (p.isEmpty() && h in 1..7) h += 12
            t = t.replace(r.value, "")
        }
        var d = 0; var hasDay = true
        if (t.contains("pasado mañana")) { d = 2; t = t.replace("pasado mañana", "") }
        else if (t.contains("mañana")) { d = 1; t = t.replace("mañana", "") }
        else if (t.contains("hoy")) { t = t.replace("hoy", "") } else hasDay = false
        c.add(Calendar.DAY_OF_YEAR, d); c.set(Calendar.HOUR_OF_DAY, h.coerceIn(0, 23)); c.set(Calendar.MINUTE, m.coerceIn(0, 59))
        if (!hasDay && c.timeInMillis < System.currentTimeMillis()) c.add(Calendar.DAY_OF_YEAR, 1)
        t = t.replace(Regex("^\\s*(recuérdame|recuerdame|agéndame|agendame|agenda|agendar|tengo que|tengo)\\s*(que|de)?\\s*"), "")
            .replace(Regex("\\s+(para|el|a|en|de)\\s*$"), "").replace(Regex("\\s+"), " ").trim().trim(',')
        val title = if (t.isEmpty()) "Compromiso" else t.replaceFirstChar { it.uppercase() }
        return Item(title = title, time = c.timeInMillis)
    }
}
