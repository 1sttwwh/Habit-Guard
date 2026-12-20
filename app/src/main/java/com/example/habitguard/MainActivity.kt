package com.example.habitguard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

// ------------------------------------------------------------------ palette
private val Bg = Color(0xFF0B0B12)
private val CardBg = Color(0xFF151521)
private val CardHi = Color(0xFF1E1E2E)
private val Stroke1 = Color(0xFF26263A)
private val Violet = Color(0xFF8B7CFF)
private val Violet2 = Color(0xFF5B4BDB)
private val Mint = Color(0xFF3DDC97)
private val Amber = Color(0xFFFFB84D)
private val Rose = Color(0xFFFF6B8A)
private val TextHi = Color(0xFFF4F4FA)
private val TextLo = Color(0xFF9A9AB0)
private val Ink = Color(0xFF06241A)

private val Scheme = darkColorScheme(
    primary = Violet, onPrimary = Color.White,
    secondary = Mint, tertiary = Amber,
    background = Bg, onBackground = TextHi,
    surface = CardBg, onSurface = TextHi,
    surfaceVariant = CardHi, onSurfaceVariant = TextLo,
    outline = Stroke1, error = Rose
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent { MaterialTheme(colorScheme = Scheme) { App() } }
    }
}

fun openUrl(c: Context, url: String) {
    try {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {}
}

fun serviceEnabled(c: Context): Boolean {
    val enabled = Settings.Secure.getString(
        c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.contains("${c.packageName}/${BlockerService::class.java.name}")
}

// ------------------------------------------------------------------ small building blocks
@Composable
private fun Txt(
    text: String,
    color: Color = TextHi,
    size: Int = 14,
    weight: FontWeight = FontWeight.Medium,
    modifier: Modifier = Modifier,
    align: TextAlign? = null
) = Text(text, modifier = modifier, color = color, fontSize = size.sp, fontWeight = weight, textAlign = align)

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(CardBg)
            .border(1.dp, Stroke1, shape)
            .padding(18.dp),
        content = content
    )
}

@Composable
private fun Ring(
    progress: Float, diameter: Dp, stroke: Dp, track: Color, brush: Brush,
    content: @Composable () -> Unit
) {
    val anim by animateFloatAsState(progress, animationSpec = tween(700), label = "ring")
    Box(Modifier.size(diameter), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = stroke.toPx()
            val arc = Size(this.size.width - s, this.size.height - s)
            val tl = Offset(s / 2, s / 2)
            drawArc(
                color = track, startAngle = -90f, sweepAngle = 360f, useCenter = false,
                topLeft = tl, size = arc, style = Stroke(width = s, cap = StrokeCap.Round)
            )
            if (anim > 0.001f) {
                drawArc(
                    brush = brush, startAngle = -90f, sweepAngle = 360f * anim, useCenter = false,
                    topLeft = tl, size = arc, style = Stroke(width = s, cap = StrokeCap.Round)
                )
            }
        }
        content()
    }
}

@Composable
private fun CheckCircle(done: Boolean, size: Dp = 28.dp) {
    val ring by animateColorAsState(if (done) Mint else Color(0xFF3A3A52), label = "ring")
    val fill by animateColorAsState(if (done) Mint else Color.Transparent, label = "fill")
    Box(
        Modifier.size(size).clip(CircleShape).background(fill).border(2.dp, ring, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (done) Icon(Icons.Rounded.Check, null, tint = Ink, modifier = Modifier.size(size - 10.dp))
    }
}

// ------------------------------------------------------------------ root
@Composable
fun App() {
    var tab by remember { mutableIntStateOf(0) }
    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = CardBg, tonalElevation = 0.dp) {
                val items = listOf(
                    Triple("Today", Icons.Rounded.Home, 0),
                    Triple("Calendar", Icons.Rounded.DateRange, 1),
                    Triple("Focus", Icons.Rounded.Lock, 2)
                )
                items.forEach { (label, icon, index) ->
                    NavigationBarItem(
                        selected = tab == index,
                        onClick = { tab = index },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, fontWeight = FontWeight.SemiBold) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.White,
                            selectedTextColor = Violet,
                            indicatorColor = Violet2,
                            unselectedIconColor = TextLo,
                            unselectedTextColor = TextLo
                        )
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> TodayScreen()
                1 -> CalendarScreen()
                else -> FocusScreen()
            }
        }
    }
}

// ------------------------------------------------------------------ TODAY
@Composable
fun TodayScreen() {
    val c = LocalContext.current
    var habits by remember { mutableStateOf(Store.habits(c)) }
    var tick by remember { mutableIntStateOf(0) }
    var newHabit by remember { mutableStateOf("") }

    @Suppress("UNUSED_VARIABLE") val refresh = tick
    val doneMap = habits.associateWith { Store.isDone(c, it) }
    val streaks = habits.associateWith { Store.streak(c, it) }
    val total = habits.size
    val done = doneMap.values.count { it }
    val progress = if (total == 0) 0f else done.toFloat() / total

    val hour = LocalTime.now().hour
    val greeting = when {
        hour < 5 -> "Still up?"
        hour < 12 -> "Good morning"
        hour < 18 -> "Good afternoon"
        else -> "Good evening"
    }
    val dateText = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM"))

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(12.dp))

        // hero
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.linearGradient(listOf(Violet2, Color(0xFF241A63))))
                .padding(22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Txt(greeting, Color.White.copy(alpha = 0.75f), 14)
                Spacer(Modifier.height(2.dp))
                Txt(dateText, Color.White, 22, FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Txt(
                    if (total == 0) "Add your first habit below" else "$done of $total done today",
                    Color.White.copy(alpha = 0.9f), 15, FontWeight.SemiBold
                )
            }
            Ring(
                progress, 96.dp, 10.dp, Color.White.copy(alpha = 0.15f),
                Brush.linearGradient(listOf(Mint, Color(0xFF9CFFD3)))
            ) {
                Txt("${(progress * 100).toInt()}%", Color.White, 20, FontWeight.Bold)
            }
        }

        Spacer(Modifier.height(16.dp))

        if (total > 0 && done == total) {
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Mint.copy(alpha = 0.14f))
                    .border(1.dp, Mint.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Txt("🌙", size = 20)
                Spacer(Modifier.width(10.dp))
                Txt("All done! Today is checked off on your calendar ✓", Mint, 14, FontWeight.SemiBold)
            }
            Spacer(Modifier.height(16.dp))
        }

        // add habit
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = newHabit,
                onValueChange = { newHabit = it },
                placeholder = { Text("Add a new habit…") },
                singleLine = true,
                shape = RoundedCornerShape(18.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = CardHi, unfocusedContainerColor = CardHi,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = Violet,
                    focusedTextColor = TextHi, unfocusedTextColor = TextHi,
                    focusedPlaceholderColor = TextLo, unfocusedPlaceholderColor = TextLo
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(18.dp))
                    .background(Brush.linearGradient(listOf(Violet, Violet2)))
                    .clickable {
                        Store.addHabit(c, newHabit); newHabit = ""; habits = Store.habits(c)
                    },
                contentAlignment = Alignment.Center
            ) { Icon(Icons.Rounded.Add, "Add habit", tint = Color.White) }
        }

        Spacer(Modifier.height(20.dp))
        Txt("YOUR HABITS", TextLo, 12, FontWeight.Bold)
        Spacer(Modifier.height(10.dp))

        if (habits.isEmpty()) {
            Panel {
                Txt("Nothing here yet", TextHi, 16, FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Txt("Try “Read 10 pages”, “Workout” or “No scrolling after 10pm”.", TextLo, 14)
            }
        }

        habits.forEach { h ->
            key(h) {
                HabitRow(
                    name = h,
                    done = doneMap[h] == true,
                    streak = streaks[h] ?: 0,
                    onToggle = { Store.toggle(c, h); tick++ },
                    onDelete = { Store.deleteHabit(c, h); habits = Store.habits(c); tick++ }
                )
                Spacer(Modifier.height(10.dp))
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun HabitRow(name: String, done: Boolean, streak: Int, onToggle: () -> Unit, onDelete: () -> Unit) {
    val bg by animateColorAsState(if (done) Color(0xFF123226) else CardBg, label = "bg")
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(bg)
            .border(1.dp, if (done) Mint.copy(alpha = 0.35f) else Stroke1, shape)
            .clickable { onToggle() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CheckCircle(done)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Txt(name, if (done) TextHi.copy(alpha = 0.7f) else TextHi, 16, FontWeight.SemiBold)
            Txt(if (streak > 0) "$streak day streak" else "Start your streak today", TextLo, 12)
        }
        if (streak > 0) {
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(Amber.copy(alpha = 0.16f))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            ) { Txt("🔥 $streak", Amber, 13, FontWeight.Bold) }
            Spacer(Modifier.width(6.dp))
        }
        Box(Modifier.size(36.dp).clip(CircleShape).clickable { onDelete() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Delete, "Delete", tint = TextLo, modifier = Modifier.size(20.dp))
        }
    }
}

// ------------------------------------------------------------------ CALENDAR
@Composable
fun CalendarScreen() {
    val c = LocalContext.current
    var month by remember { mutableStateOf(YearMonth.now()) }
    var selected by remember { mutableStateOf(LocalDate.now()) }
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_VARIABLE") val refresh = tick

    val habits = Store.habits(c)
    val days = month.lengthOfMonth()
    val offset = month.atDay(1).dayOfWeek.value - 1
    val rows = (offset + days + 6) / 7
    val counts = (1..days).associateWith { Store.doneCount(c, month.atDay(it)) }
    val perfect = if (habits.isEmpty()) 0 else counts.values.count { it == habits.size }
    val selDone = habits.associateWith { Store.isDone(c, it, selected) }
    val today = LocalDate.now()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Txt(
                    month.month.getDisplayName(TextStyle.FULL, Locale.getDefault()),
                    TextHi, 30, FontWeight.Bold
                )
                Txt("${month.year}  ·  $perfect perfect ${if (perfect == 1) "day" else "days"}", TextLo, 14)
            }
            NavButton("‹") { month = month.minusMonths(1) }
            Spacer(Modifier.width(8.dp))
            NavButton("›") { month = month.plusMonths(1) }
        }

        Spacer(Modifier.height(16.dp))

        Panel {
            Row(Modifier.fillMaxWidth()) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach {
                    Txt(it, TextLo, 12, FontWeight.Bold, Modifier.weight(1f), TextAlign.Center)
                }
            }
            Spacer(Modifier.height(6.dp))
            for (r in 0 until rows) {
                Row(Modifier.fillMaxWidth()) {
                    for (col in 0..6) {
                        val day = r * 7 + col - offset + 1
                        if (day in 1..days) {
                            val date = month.atDay(day)
                            DayCell(
                                day = day,
                                done = counts[day] ?: 0,
                                total = habits.size,
                                selected = date == selected,
                                isToday = date == today,
                                onClick = { selected = date }
                            )
                        } else {
                            Spacer(Modifier.weight(1f).aspectRatio(1f))
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Panel {
            val sd = selDone.values.count { it }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Txt(selected.format(DateTimeFormatter.ofPattern("EEEE, d MMM")), TextHi, 18, FontWeight.Bold)
                    Txt(
                        if (habits.isEmpty()) "No habits yet" else "$sd of ${habits.size} habits done",
                        TextLo, 13
                    )
                }
                if (habits.isNotEmpty() && sd == habits.size) {
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(Mint.copy(alpha = 0.16f))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) { Txt("✓ Perfect day", Mint, 13, FontWeight.Bold) }
                }
            }
            Spacer(Modifier.height(10.dp))
            habits.forEach { h ->
                key(h) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .clickable { Store.toggle(c, h, selected); tick++ }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CheckCircle(selDone[h] == true, 24.dp)
                        Spacer(Modifier.width(12.dp))
                        Txt(h, TextHi, 15, FontWeight.Medium)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Stroke1))
            Spacer(Modifier.height(12.dp))
            Row {
                MiniStat(
                    "Reels", Store.getCount(c, "reels", selected).toString(),
                    Store.fmt(Store.getSeconds(c, "reels", selected)), Violet, Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                MiniStat(
                    "Shorts", Store.getCount(c, "shorts", selected).toString(),
                    Store.fmt(Store.getSeconds(c, "shorts", selected)), Rose, Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun NavButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp).clip(CircleShape).background(CardHi).clickable { onClick() },
        contentAlignment = Alignment.Center
    ) { Txt(label, TextHi, 22, FontWeight.Bold) }
}

@Composable
private fun MiniStat(label: String, count: String, time: String, accent: Color, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(accent.copy(alpha = 0.12f)).padding(12.dp)
    ) {
        Txt(label, accent, 12, FontWeight.Bold)
        Txt(count, TextHi, 22, FontWeight.Bold)
        Txt(time, TextLo, 12)
    }
}

@Composable
private fun RowScope.DayCell(
    day: Int, done: Int, total: Int, selected: Boolean, isToday: Boolean, onClick: () -> Unit
) {
    val full = total > 0 && done == total
    val part = done > 0 && !full
    val shape = RoundedCornerShape(14.dp)
    val fill = when {
        full -> Modifier.background(Brush.linearGradient(listOf(Mint, Color(0xFF1FB57A))), shape)
        part -> Modifier.background(Violet.copy(alpha = 0.28f), shape)
        else -> Modifier.background(CardHi, shape)
    }
    val outline = when {
        selected -> Modifier.border(2.dp, Color.White, shape)
        isToday -> Modifier.border(1.5.dp, Violet, shape)
        else -> Modifier
    }
    Box(
        Modifier.weight(1f).aspectRatio(1f).padding(3.dp)
            .then(fill).then(outline)
            .clip(shape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Txt("$day", if (full) Ink else TextHi, 14, FontWeight.SemiBold)
            if (full) Txt("✓", Ink, 11, FontWeight.Bold)
        }
    }
}

// ------------------------------------------------------------------ FOCUS
@Composable
fun FocusScreen() {
    val c = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    var ig by remember { mutableStateOf(Store.blockIg(c)) }
    var yt by remember { mutableStateOf(Store.blockYt(c)) }
    var dm by remember { mutableStateOf(Store.flag(c, "allowDm", true)) }
    var ov by remember { mutableStateOf(Store.flag(c, "overlay", true)) }
    var showDebug by remember { mutableStateOf(false) }
    var testMsg by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current

    // live refresh while this tab is open
    LaunchedEffect(Unit) {
        while (true) { delay(1500); refresh++ }
    }
    @Suppress("UNUSED_VARIABLE") val r = refresh

    val enabled = serviceEnabled(c)
    val running = BlockerService.instance != null
    val reels = Store.getCount(c, "reels")
    val reelsSec = Store.getSeconds(c, "reels")
    val shorts = Store.getCount(c, "shorts")
    val shortsSec = Store.getSeconds(c, "shorts")
    val blocked = Store.blockedCount(c)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(12.dp))
        Txt("Focus", TextHi, 30, FontWeight.Bold)
        Txt("Take back your attention", TextLo, 14)
        Spacer(Modifier.height(16.dp))

        // status hero
        val ok = enabled && running
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(
                    if (ok) Brush.linearGradient(listOf(Color(0xFF138A5B), Color(0xFF0B4D36)))
                    else Brush.linearGradient(listOf(Color(0xFF9C2F4A), Color(0xFF4D1426)))
                )
                .padding(22.dp)
        ) {
            Txt(if (ok) "🛡️  Shield active" else "⚠️  Shield is off", Color.White, 22, FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Txt(
                when {
                    ok -> "Blocking and counting is running in the background."
                    enabled && !running -> "Enabled in settings but not running. Switch HabitGuard off and on again in Accessibility."
                    else -> "Turn on the HabitGuard accessibility service so it can see Reels and Shorts."
                },
                Color.White.copy(alpha = 0.85f), 14
            )
            if (!ok) {
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Color.White)
                        .clickable {
                            c.startActivity(
                                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) { Txt("Open Accessibility settings", Color(0xFF4D1426), 14, FontWeight.Bold) }
                Spacer(Modifier.height(8.dp))
                Txt(
                    "If it's greyed out: App info → ⋮ → Allow restricted settings.",
                    Color.White.copy(alpha = 0.7f), 12
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Txt("TODAY", TextLo, 12, FontWeight.Bold)
        Spacer(Modifier.height(10.dp))

        Row {
            BigStat("Reels", reels.toString(), Store.fmt(reelsSec), Violet, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            BigStat("Shorts", shorts.toString(), Store.fmt(shortsSec), Rose, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Txt(
            "In Instagram ${Store.fmt(Store.getSeconds(c, "app_reels"))}  ·  In YouTube ${Store.fmt(Store.getSeconds(c, "app_shorts"))}",
            TextLo, 13
        )
        Spacer(Modifier.height(2.dp))
        Txt("Blocked $blocked ${if (blocked == 1) "time" else "times"} so far", TextLo, 13)

        Spacer(Modifier.height(20.dp))
        Txt("SETTINGS", TextLo, 12, FontWeight.Bold)
        Spacer(Modifier.height(10.dp))

        Panel {
            SwitchRow("Block Instagram Reels", "Press Back once when Reels opens", ig) {
                ig = it; Store.setBlockIg(c, it)
            }
            Divider1()
            SwitchRow("Block YouTube Shorts", "YouTube, Vanced and ReVanced", yt) {
                yt = it; Store.setBlockYt(c, it)
            }
            Divider1()
            SwitchRow("Allow reels from friends", "Reels opened from a DM are never blocked", dm) {
                dm = it; Store.setFlag(c, "allowDm", it)
            }
            Divider1()
            SwitchRow("Counter overlay", "Draggable badge with your watch timer – shows only while blocking is off for that app", ov) {
                ov = it; Store.setFlag(c, "overlay", it)
            }
        }

        Spacer(Modifier.height(16.dp))

        Panel {
            Txt("Overlay check", TextHi, 16, FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Txt("Shows the badge for 6 seconds. Drag the badge anywhere to move it – it remembers the spot.", TextLo, 13)
            Spacer(Modifier.height(12.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50))
                    .background(Brush.linearGradient(listOf(Violet, Violet2)))
                    .clickable {
                        val s = BlockerService.instance
                        testMsg = if (s == null)
                            "Service isn't running. Open Accessibility settings, switch HabitGuard off, then on."
                        else {
                            s.testOverlay()
                            "Look at the top of your screen…"
                        }
                    }
                    .padding(horizontal = 20.dp, vertical = 11.dp)
            ) { Txt("Test overlay", Color.White, 14, FontWeight.Bold) }
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(CardHi)
                    .clickable {
                        BlockerService.instance?.resetOverlayPosition()
                        testMsg = "Badge position reset"
                    }
                    .padding(horizontal = 20.dp, vertical = 11.dp)
            ) { Txt("Reset badge position", TextHi, 14, FontWeight.Bold) }
            if (testMsg.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Txt(testMsg, Amber, 13)
            }
        }

        Spacer(Modifier.height(16.dp))

        Panel {
            Row(
                Modifier.fillMaxWidth().clickable { showDebug = !showDebug },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Txt("Debug info", TextHi, 16, FontWeight.Bold, Modifier.weight(1f))
                Txt(if (showDebug) "Hide" else "Show", Violet, 14, FontWeight.SemiBold)
            }
            if (showDebug) {
                val ovStatus = Store.overlayStatus(c)
                val debug = Store.debug(c) + "\n\nLast scroll events:\n" + Store.scrollLog(c)
                Spacer(Modifier.height(10.dp))
                Txt(ovStatus, Amber, 12)
                Spacer(Modifier.height(8.dp))
                SelectionContainer { Txt(debug.take(1500), TextLo, 11) }
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(CardHi)
                        .clickable { clipboard.setText(AnnotatedString(ovStatus + "\n\n" + debug)) }
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) { Txt("Copy debug info", TextHi, 13, FontWeight.Bold) }
            }
        }

        Spacer(Modifier.height(16.dp))
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(Violet, Violet2))),
                    contentAlignment = Alignment.Center
                ) { Txt("🛡️", size = 22) }
                Spacer(Modifier.width(12.dp))
                Column {
                    Txt("HabitGuard", TextHi, 17, FontWeight.Bold)
                    Txt("Version 1.0 · made by 1sttwwh", TextLo, 12)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row {
                LinkButton("GitHub", Modifier.weight(1f)) {
                    openUrl(c, "https://github.com/1sttwwh/Habit-Guard")
                }
                Spacer(Modifier.width(10.dp))
                LinkButton("Instagram", Modifier.weight(1f)) {
                    openUrl(c, "https://www.instagram.com/1sttwwh/")
                }
            }
            Spacer(Modifier.height(12.dp))
            Txt(
                "Not affiliated with Instagram, Meta or YouTube/Google. Everything runs on your device.",
                TextLo, 11
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LinkButton(label: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier.clip(shape).background(CardHi).border(1.dp, Stroke1, shape)
            .clickable { onClick() }.padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) { Txt(label, TextHi, 14, FontWeight.Bold) }
}

@Composable
private fun Divider1() {
    Spacer(Modifier.height(4.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Stroke1))
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun BigStat(label: String, count: String, time: String, accent: Color, modifier: Modifier) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier.clip(shape)
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.22f), CardBg)))
            .border(1.dp, accent.copy(alpha = 0.3f), shape)
            .padding(18.dp)
    ) {
        Txt(label.uppercase(), accent, 12, FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Txt(count, TextHi, 40, FontWeight.Bold)
        Txt(time, TextLo, 13)
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Txt(title, TextHi, 15, FontWeight.SemiBold)
            Txt(subtitle, TextLo, 12)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Violet, checkedThumbColor = Color.White,
                uncheckedTrackColor = CardHi, uncheckedThumbColor = TextLo,
                uncheckedBorderColor = Color(0xFF34344A)
            )
        )
    }
}
