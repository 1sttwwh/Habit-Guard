package com.example.habitguard

import android.content.Context
import java.time.LocalDate

object Store {
    private fun p(c: Context) = c.getSharedPreferences("habitguard", Context.MODE_PRIVATE)

    fun habits(c: Context): List<String> =
        p(c).getString("habits", "")!!.split("\n").filter { it.isNotBlank() }

    private fun saveHabits(c: Context, list: List<String>) =
        p(c).edit().putString("habits", list.joinToString("\n")).apply()

    fun addHabit(c: Context, name: String) {
        val n = name.trim().replace("\n", " ")
        if (n.isNotEmpty() && n !in habits(c)) saveHabits(c, habits(c) + n)
    }

    fun deleteHabit(c: Context, name: String) = saveHabits(c, habits(c) - name)

    private fun done(c: Context): Set<String> = p(c).getStringSet("done", emptySet())!!

    private fun key(habit: String, d: LocalDate) = "$d::$habit"

    fun isDone(c: Context, habit: String, d: LocalDate = LocalDate.now()) =
        key(habit, d) in done(c)

    fun toggle(c: Context, habit: String, d: LocalDate = LocalDate.now()) {
        val s = done(c).toMutableSet()
        val k = key(habit, d)
        if (!s.add(k)) s.remove(k)
        p(c).edit().putStringSet("done", s).apply()
    }

    fun doneCount(c: Context, d: LocalDate): Int {
        val hs = habits(c)
        return hs.count { isDone(c, it, d) }
    }

    fun streak(c: Context, habit: String): Int {
        var d = LocalDate.now()
        if (!isDone(c, habit, d)) d = d.minusDays(1)
        var n = 0
        while (isDone(c, habit, d)) { n++; d = d.minusDays(1) }
        return n
    }

    var blockIg: (Context) -> Boolean = { p(it).getBoolean("blockIg", true) }
    var blockYt: (Context) -> Boolean = { p(it).getBoolean("blockYt", true) }
    fun setBlockIg(c: Context, v: Boolean) = p(c).edit().putBoolean("blockIg", v).apply()
    fun setBlockYt(c: Context, v: Boolean) = p(c).edit().putBoolean("blockYt", v).apply()

    fun blockedCount(c: Context) = p(c).getInt("blocked", 0)
    fun bumpBlocked(c: Context) = p(c).edit().putInt("blocked", blockedCount(c) + 1).apply()

    // ---- usage stats (per day) ----
    fun addStat(c: Context, kind: String, amount: Int) {
        val k = "stat:$kind:${LocalDate.now()}"
        p(c).edit().putInt(k, p(c).getInt(k, 0) + amount).apply()
    }

    fun stat(c: Context, kind: String, d: LocalDate = LocalDate.now()): Int =
        p(c).getInt("stat:$kind:$d", 0)

    fun fmtSecs(s: Int): String =
        if (s >= 3600) "${s / 3600}h ${(s % 3600) / 60}m" else "${s / 60}m ${s % 60}s"

    // ---- extra settings ----
    fun overlayOn(c: Context) = p(c).getBoolean("overlay", true)
    fun setOverlayOn(c: Context, v: Boolean) = p(c).edit().putBoolean("overlay", v).apply()
    fun allowDm(c: Context) = p(c).getBoolean("allowDm", true)
    fun setAllowDm(c: Context, v: Boolean) = p(c).edit().putBoolean("allowDm", v).apply()

    // ---- generic flags ----
    fun flag(c: Context, key: String, def: Boolean) = p(c).getBoolean(key, def)
    fun setFlag(c: Context, key: String, v: Boolean) = p(c).edit().putBoolean(key, v).apply()

    // ---- reels / shorts stats (kind = "reels" or "shorts") ----
    fun addCount(c: Context, kind: String) {
        val k = "cnt:$kind:${LocalDate.now()}"
        p(c).edit().putInt(k, p(c).getInt(k, 0) + 1).apply()
    }
    fun getCount(c: Context, kind: String, d: LocalDate = LocalDate.now()) =
        p(c).getInt("cnt:$kind:$d", 0)

    fun addSeconds(c: Context, kind: String, s: Int) {
        val k = "sec:$kind:${LocalDate.now()}"
        p(c).edit().putInt(k, p(c).getInt(k, 0) + s).apply()
    }
    fun getSeconds(c: Context, kind: String, d: LocalDate = LocalDate.now()) =
        p(c).getInt("sec:$kind:$d", 0)

    fun fmt(sec: Int): String =
        if (sec >= 3600) "${sec / 3600}h ${sec % 3600 / 60}m" else "${sec / 60}m ${sec % 60}s"

    fun allDone(c: Context, d: LocalDate = LocalDate.now()): Boolean {
        val hs = habits(c)
        return hs.isNotEmpty() && hs.all { isDone(c, it, d) }
    }

    // ---- debug info shown in the Blocker tab ----
    fun setDebug(c: Context, text: String) = p(c).edit().putString("debug", text).apply()
    fun debug(c: Context): String =
        p(c).getString("debug", "(nothing yet - open Instagram, then open a reel)")!!
    fun setOverlayStatus(c: Context, text: String) = p(c).edit().putString("ovstatus", text).apply()
    fun overlayStatus(c: Context): String = p(c).getString("ovstatus", "(overlay not tried yet)")!!

    // ---- draggable overlay position (-1 = default) ----
    fun overlayX(c: Context) = p(c).getInt("ovx", -1)
    fun overlayY(c: Context) = p(c).getInt("ovy", -1)
    fun setOverlayPos(c: Context, x: Int, y: Int) = p(c).edit().putInt("ovx", x).putInt("ovy", y).apply()

    fun setScrollLog(c: Context, text: String) = p(c).edit().putString("scrolllog", text).apply()
    fun scrollLog(c: Context): String = p(c).getString("scrolllog", "(no scroll events yet)")!!
}
