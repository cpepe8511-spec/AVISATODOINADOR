package com.mio.compromisos

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.media.*
import android.os.*
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import org.json.*
import java.util.*

val OFFS = intArrayOf(0, 10, 30, 60, 1440)
val OFF_NAMES = arrayOf("A la hora", "10 min antes", "30 min antes", "1 hora antes", "1 día antes")
val CATS = arrayOf("General", "Trabajo", "Familia", "Salud", "Pagos", "Cumpleaños")
val CAT_COLORS = intArrayOf(0xFF607D8B.toInt(), 0xFF1976D2.toInt(), 0xFF388E3C.toInt(), 0xFFD32F2F.toInt(), 0xFFF57C00.toInt(), 0xFF8E24AA.toInt())
val REPS = arrayOf("No se repite", "Cada día", "Cada semana", "Cada mes", "Cada año")
val MODES = arrayOf("Alarma + voz", "Solo alarma", "Solo voz")

class Item(var id: Long = 0, var title: String = "", var notes: String = "", var cat: Int = 0, var time: Long = 0,
           var rep: Int = 0, var offs: Int = 3, var birth: Int = 0, var mode: Int = 0,
           var vib: Boolean = true, var insist: Boolean = false, var done: Boolean = false)

object Store {
    fun prefs(c: Context) = c.getSharedPreferences("d", 0)
    fun parse(s: String): MutableList<Item> {
        val l = mutableListOf<Item>(); val a = JSONArray(s)
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            l.add(Item(o.getLong("id"), o.getString("title"), o.optString("notes"), o.optInt("cat").coerceIn(0, 5), o.getLong("time"),
                o.optInt("rep").coerceIn(0, 4), o.optInt("offs", 1), o.optInt("birth"), o.optInt("mode").coerceIn(0, 2),
                o.optBoolean("vib", true), o.optBoolean("insist"), o.optBoolean("done")))
        }
        return l
    }
    fun load(c: Context): MutableList<Item> = try { parse(prefs(c).getString("items", "[]")!!) } catch (e: Exception) { mutableListOf() }
    fun toJson(l: List<Item>): String {
        val a = JSONArray()
        for (x in l) a.put(JSONObject().put("id", x.id).put("title", x.title).put("notes", x.notes).put("cat", x.cat).put("time", x.time)
            .put("rep", x.rep).put("offs", x.offs).put("birth", x.birth).put("mode", x.mode).put("vib", x.vib).put("insist", x.insist).put("done", x.done))
        return a.toString()
    }
    fun save(c: Context, l: List<Item>) { prefs(c).edit().putString("items", toJson(l)).apply(); Sched.all(c) }
    fun nextId(c: Context): Long { val n = prefs(c).getLong("nid", 1); prefs(c).edit().putLong("nid", n + 1).apply(); return n }
}

object Sched {
    fun occ(x: Item, i: Int): Long {
        if (x.rep == 0) return x.time
        val c = Calendar.getInstance(); c.timeInMillis = x.time
        when (x.rep) { 1 -> c.add(Calendar.DAY_OF_YEAR, i); 2 -> c.add(Calendar.DAY_OF_YEAR, 7 * i); 3 -> c.add(Calendar.MONTH, i); else -> c.add(Calendar.YEAR, i) }
        return c.timeInMillis
    }
    fun nextOcc(x: Item, now: Long): Long {
        var i = 0
        while (i < 20000) { val o = occ(x, i); if (o >= now || x.rep == 0) return o; i++ }
        return x.time
    }
    private fun nextFor(x: Item, offMin: Int, now: Long): Long? {
        var i = 0
        while (i < 20000) { val o = occ(x, i); if (o - offMin * 60000L > now) return o; if (x.rep == 0) return null; i++ }
        return null
    }
    fun showPi(c: Context): PendingIntent = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    private fun pi(c: Context, id: Long, idx: Int, off: Int, occ: Long): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java).setAction("a$id-$idx").putExtra("id", id).putExtra("off", off).putExtra("occ", occ)
        return PendingIntent.getBroadcast(c, (id % 100000).toInt() * 8 + idx, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
    private fun set(c: Context, t: Long, p: PendingIntent) {
        try { c.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(t, showPi(c)), p) } catch (e: SecurityException) {}
    }
    fun cancel(c: Context, x: Item) {
        val am = c.getSystemService(AlarmManager::class.java)
        for (idx in OFFS.indices) am.cancel(pi(c, x.id, idx, 0, 0))
    }
    fun all(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java); val now = System.currentTimeMillis()
        for (x in Store.load(c)) for (idx in OFFS.indices) {
            am.cancel(pi(c, x.id, idx, 0, 0))
            if ((x.done && x.rep == 0) || ((x.offs shr idx) and 1) == 0) continue
            val o = nextFor(x, OFFS[idx], now) ?: continue
            set(c, o - OFFS[idx] * 60000L, pi(c, x.id, idx, OFFS[idx], o))
        }
    }
    fun snooze(c: Context, id: Long, min: Int) {
        val i = Intent(c, AlarmReceiver::class.java).setAction("snz$id").putExtra("id", id).putExtra("off", -1).putExtra("occ", 0L)
        set(c, System.currentTimeMillis() + min * 60000L,
            PendingIntent.getBroadcast(c, (id % 100000).toInt() * 8 + 7, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
    }
    fun message(x: Item, off: Int, occ: Long): String {
        var s = x.title
        if (x.birth > 0) {
            val c = Calendar.getInstance(); if (occ > 0) c.timeInMillis = occ
            val a = c.get(Calendar.YEAR) - x.birth; if (a > 0) s += ". Cumple $a años"
        }
        val p = when { off < 0 -> "Recordatorio pospuesto: "; off == 0 -> "Es hora de: "; off == 60 -> "En una hora: "; off == 1440 -> "Mañana: "; else -> "En $off minutos: " }
        return p + s
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        c.startForegroundService(Intent(c, AlarmService::class.java).putExtras(i))
        Sched.all(c)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { Study.stop(c); Sched.all(c) }
}

class AlarmService : Service(), TextToSpeech.OnInitListener {
    private val h = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null
    private var tts: TextToSpeech? = null
    private var vib: Vibrator? = null
    private var ready = false; private var want = false; private var stopped = false
    private var msg = ""; private var insist = false; private var reps = 0
    private val NID = 77

    override fun onBind(i: Intent?): IBinder? = null

    private fun svc(a: String, id: Long): PendingIntent = PendingIntent.getService(this, (id % 1000).toInt() * 2 + (if (a == "STOP") 0 else 1),
        Intent(this, AlarmService::class.java).setAction(a).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    override fun onStartCommand(i: Intent?, f: Int, sid: Int): Int {
        i ?: return START_NOT_STICKY
        val id = i.getLongExtra("id", 0)
        if (i.action == "STOP" || i.action == "SNOOZE") {
            if (i.action == "SNOOZE") Sched.snooze(this, id, 10)
            else { val l = Store.load(this); l.find { it.id == id }?.let { if (it.rep == 0) { it.done = true; Store.save(this, l) } } }
            shutdown(true); return START_NOT_STICKY
        }
        val x = if (id == -1L) Item(-1, "prueba de tu asistente de compromisos") else Store.load(this).find { it.id == id }
        msg = if (x != null) Sched.message(x, i.getIntExtra("off", 0), i.getLongExtra("occ", 0)) else "Recordatorio"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("al", "Avisos", NotificationManager.IMPORTANCE_HIGH).apply { setSound(null, null); enableVibration(false) })
        val n = Notification.Builder(this, "al").setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(msg)
            .setContentText(x?.notes ?: "").setContentIntent(Sched.showPi(this)).setAutoCancel(true).setCategory(Notification.CATEGORY_ALARM)
            .addAction(0, "Ya lo hice", svc("STOP", id)).addAction(0, "Posponer 10 min", svc("SNOOZE", id)).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK) else startForeground(NID, n)
        if (x == null) { shutdown(true); return START_NOT_STICKY }
        cleanup(); stopped = false; reps = 0; insist = x.insist; ready = false; want = false
        if (x.vib) {
            vib = getSystemService(Vibrator::class.java)
            vib?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400), 0))
            h.postDelayed({ vib?.cancel() }, if (insist) 120000L else 15000L)
        }
        if (x.mode != 1) tts = TextToSpeech(this, this)
        when (x.mode) {
            0 -> { playAlarm(); h.postDelayed({ if (!stopped) { stopSound(); speak() } }, 6000) }
            1 -> { playAlarm(); if (!insist) h.postDelayed({ shutdown(false) }, 30000) }
            else -> speak()
        }
        if (insist) h.postDelayed({ shutdown(false) }, 300000)
        return START_NOT_STICKY
    }

    override fun onInit(st: Int) {
        if (st != TextToSpeech.SUCCESS) { if (!stopped) playAlarm(); return }
        tts?.setLanguage(Locale("es", "MX")); ready = true
        if (want) speak()
    }

    private fun speak() {
        if (stopped) return
        if (!ready) { want = true; return }
        want = false
        tts?.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(u: String?) {}
            override fun onError(u: String?) { h.post { finished() } }
            override fun onDone(u: String?) { h.post { finished() } }
        })
        tts?.speak(msg, TextToSpeech.QUEUE_FLUSH, null, "u")
    }

    private fun finished() {
        reps++
        if (stopped) return
        if (insist || reps < 3) h.postDelayed({ speak() }, 4000) else shutdown(false)
    }

    private fun playAlarm() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@AlarmService, uri); isLooping = true; prepare(); start()
            }
        } catch (e: Exception) {}
    }

    private fun stopSound() { try { mp?.release() } catch (e: Exception) {}; mp = null }

    private fun cleanup() {
        h.removeCallbacksAndMessages(null); stopSound(); vib?.cancel()
        tts?.stop(); tts?.shutdown(); tts = null
    }

    private fun shutdown(removeNotif: Boolean) {
        stopped = true; cleanup()
        if (removeNotif) getSystemService(NotificationManager::class.java).cancel(NID)
        stopForeground(if (removeNotif) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH)
        stopSelf()
    }

    override fun onDestroy() { cleanup(); super.onDestroy() }
}
