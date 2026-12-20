package com.example.habitguard

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Instagram Reels / YouTube Shorts guard.
 *
 *  - Block ON for an app: presses Back (once per visit, re-checked every second).
 *  - Block OFF for an app: lets you watch, counts reels/shorts and times how long
 *    you really watch, and shows a draggable badge with that timer.
 *  - Reels opened from a DM are never blocked (if enabled).
 *
 * Detection runs both from accessibility events AND from a 1-second poll, so the
 * timer keeps working even when the app is quiet (e.g. a reel just playing).
 */
class BlockerService : AccessibilityService() {

    companion object {
        @Volatile var instance: BlockerService? = null
    }

    private val handler = Handler(Looper.getMainLooper())

    private var appKind: String? = null   // "reels" (Instagram) or "shorts" (YouTube) when in front
    private var inReels = false           // Reels/Shorts player visible
    private var watching = false          // ...and allowed -> timer runs
    private var kind = "reels"
    private var lastDmSeenAt = 0L
    private var lastIds = ""
    private var lastScroll = 0L
    private var lastProcess = 0L
    private var blockedAt = 0L
    private var testUntil = 0L
    private var lastReelsSeen = 0L        // last time the player was seen on screen
    private var lastVisitEndAt = 0L
    private var visitStartAt = 0L
    // "new reels only": highest pager index reached. Going back and forth over reels
    // you've already seen never counts again.
    private var maxIndex = -1
    private var lastItemCount = -1
    // fallback when the app doesn't report page indexes: net swipe distance
    private var vpos = 0
    private var vmax = 0
    private var gestureDelta = 0
    private var gestureAt = 0L
    private var lastCountAt = 0L
    private var lastLogAt = 0L
    private val scrollLog = ArrayDeque<String>()
    // scroll events only count if they come from the reel pager, not comments / carousels
    private val pagerKeywords = listOf(
        "clips_viewer", "view_pager", "clips_swipe", "reel_recycler",
        "reel_player", "shorts_player", "reel_watch"
    )

    private var overlay: View? = null
    private var overlayTime: TextView? = null
    private var overlaySub: TextView? = null

    private val instagramIds = listOf(
        "clips_viewer_view_pager", "clips_viewer_container",
        "clips_swipe_refresh_container", "root_clips_layout"
    )
    private val youtubeIds = listOf(
        "reel_recycler", "reel_player_page_container", "reel_watch_fragment_root",
        "shorts_player_container", "reel_player_underlay", "reel_time_bar", "reel_dyn_remix"
    )
    private val youtubeKeywords = listOf("reel_player", "reel_recycler", "reel_watch", "shorts_player")
    private val instagramKeywords = listOf("clips_viewer", "root_clips")

    // ------------------------------------------------------------ lifecycle

    private val ticker = object : Runnable {
        override fun run() {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (!pm.isInteractive) {
                leaveApp()
            } else {
                syncForeground()
                reconcile()
                if (watching) {
                    Store.addSeconds(this@BlockerService, kind, 1)
                    flushGesture(System.currentTimeMillis())
                }
                appKind?.let { Store.addSeconds(this@BlockerService, "app_$it", 1) }
                updateOverlay()
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        handler.removeCallbacks(ticker)
        hideOverlay()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        handler.removeCallbacks(ticker)
        hideOverlay()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    fun testOverlay() {
        testUntil = System.currentTimeMillis() + 6000
        handler.post { updateOverlay() }
    }

    fun resetOverlayPosition() {
        Store.setOverlayPos(this, -1, -1)
        handler.post { hideOverlay(); updateOverlay() }
    }

    // ------------------------------------------------------------ helpers

    private fun isInstagram(pkg: String) = pkg == "com.instagram.android" || pkg == "com.instagram.lite"
    private fun isYoutube(pkg: String) = pkg.endsWith(".android.youtube")
    private fun isIgnorable(pkg: String) = pkg.startsWith("com.android.systemui") ||
        pkg.contains("inputmethod") || pkg.contains("keyboard")

    private fun blockOnFor(k: String) = if (k == "reels") Store.blockIg(this) else Store.blockYt(this)

    private fun detectOnReels(root: AccessibilityNodeInfo, pkg: String): Boolean =
        if (isInstagram(pkg))
            hasAnyId(root, pkg, instagramIds) || scan(root, instagramKeywords, 0)
        else
            hasAnyId(root, pkg, youtubeIds) || scan(root, youtubeKeywords, 0)

    private fun leaveApp() {
        inReels = false
        watching = false
        appKind = null
        updateOverlay()
    }

    /** Ask Android which app is really in front (self-healing). */
    private fun syncForeground() {
        var fg: String? = null
        try { fg = rootInActiveWindow?.packageName?.toString() } catch (_: Exception) {}
        if (fg == null) return
        when {
            isInstagram(fg) -> appKind = "reels"
            isYoutube(fg) -> appKind = "shorts"
            fg != packageName && isIgnorable(fg) -> { }
            else -> leaveApp()
        }
    }

    /**
     * Runs every second, independent of events:
     *  - notices Reels/Shorts opening or closing (timer start/stop)
     *  - re-blocks a blocked visit that is still on screen
     */
    private fun reconcile() {
        if (appKind == null) return
        var root: AccessibilityNodeInfo? = null
        try { root = rootInActiveWindow } catch (_: Exception) {}
        if (root == null) return
        val pkg = root.packageName?.toString() ?: return
        if (!isInstagram(pkg) && !isYoutube(pkg)) return

        val onReels = detectOnReels(root, pkg)
        val now = System.currentTimeMillis()
        if (onReels) {
            lastReelsSeen = now
            if (!inReels) {
                startVisit(pkg, root, now)
            } else if (!watching) {
                if (!blockOnFor(kind)) {
                    watching = true                       // block was switched off
                } else if (now - blockedAt > 1500) {
                    blockedAt = now                       // still stuck on it -> Back again
                    Store.bumpBlocked(this)
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
            }
        } else if (inReels && (!watching || now - lastReelsSeen > 2000)) {
            endVisit(now)
        }
    }

    private fun endVisit(now: Long) {
        inReels = false
        watching = false
        lastVisitEndAt = now
    }

    private fun startVisit(pkg: String, root: AccessibilityNodeInfo, now: Long) {
        val isIg = isInstagram(pkg)
        inReels = true
        if (now - lastVisitEndAt > 5000) {
            maxIndex = -1; lastItemCount = -1
            vpos = 0; vmax = 0; gestureDelta = 0
        }
        visitStartAt = now
        lastReelsSeen = now
        kind = if (isIg) "reels" else "shorts"

        val dmRecent = isIg && now - lastDmSeenAt < 2500
        val allowDm = isIg && Store.flag(this, "allowDm", true) && dmRecent
        val blockOn = blockOnFor(kind)

        val here = LinkedHashSet<String>(); collect(root, here, 0)
        Store.setDebug(this,
            "app=$pkg\nblockOn=$blockOn allowDmSetting=${Store.flag(this, "allowDm", true)}\n" +
            "dmSeenMsAgo=${if (lastDmSeenAt == 0L) -1 else now - lastDmSeenAt}\n" +
            "decision=${if (blockOn && !allowDm) "BLOCKED" else "ALLOWED"}\n\n" +
            "IDs on previous screen:\n$lastIds\n\nIDs on reels screen:\n${here.joinToString(", ")}")

        if (blockOn && !allowDm) {
            watching = false
            blockedAt = now
            Store.bumpBlocked(this)
            performGlobalAction(GLOBAL_ACTION_BACK)
        } else {
            watching = true
            // a visit that starts right after the previous one is a flicker, not a new reel
            if (now - lastVisitEndAt > 5000) countReel(now)
        }
    }

    private fun countReel(now: Long) {
        lastCountAt = now
        Store.addCount(this, kind)
    }

    /**
     * Counts a reel only when you reach one you haven't seen yet in this visit.
     * Swiping back to a previous reel, and then forward over reels you already saw,
     * does NOT count; only going past the furthest reel reached does.
     */
    private fun countSwipe(event: AccessibilityEvent, now: Long) {
        val id = try { event.source?.viewIdResourceName ?: "" } catch (_: Exception) { "" }
        val cls = event.className?.toString() ?: ""
        val fromPager = pagerKeywords.any { id.contains(it) } || cls.contains("ViewPager")
        val idx = event.fromIndex
        val n = event.itemCount
        val dy = if (Build.VERSION.SDK_INT >= 28) event.scrollDeltaY else 0
        var verdict = "ignored (not the reel pager)"

        if (fromPager) {
            if (idx >= 0) {
                if (n in 0 until (lastItemCount - 1)) {
                    // the whole list was replaced (refresh) -> start over without counting
                    maxIndex = idx
                    verdict = "list reset"
                } else if (maxIndex == -1) {
                    // first indexed event: just learn where we are (the first reel was
                    // already counted when the visit started). Drag down = we're on idx+1.
                    maxIndex = if (dy < 0) idx + 1 else idx
                    verdict = "baseline max=$maxIndex"
                } else if (idx > maxIndex) {
                    maxIndex = idx
                    countReel(now)
                    verdict = "COUNTED new reel"
                } else {
                    verdict = "not counted: already seen (idx=$idx max=$maxIndex)"
                }
                if (n >= 0) lastItemCount = n
            } else if (dy != 0) {
                gestureDelta += dy
                gestureAt = now
                verdict = "gesture dy=$dy (sum=$gestureDelta)"
            } else if (now - lastCountAt > 1200) {
                countReel(now)
                verdict = "COUNTED (no index info)"
            } else verdict = "ignored (too soon)"
        }

        if (now - lastLogAt > 300 || verdict.startsWith("COUNTED")) {
            lastLogAt = now
            scrollLog.addLast("id=${id.substringAfter(":id/")} cls=${cls.substringAfterLast('.')} " +
                "from=$idx to=${event.toIndex} n=$n dy=$dy -> $verdict")
            while (scrollLog.size > 8) scrollLog.removeFirst()
            Store.setScrollLog(this, scrollLog.joinToString("\n"))
        }
    }

    /** Fallback without page indexes: a swipe is a net move of ~half a screen; only forward past the furthest counts. */
    private fun flushGesture(now: Long) {
        if (gestureDelta == 0 || now - gestureAt < 400) return
        val d = gestureDelta
        gestureDelta = 0
        if (Math.abs(d) < resources.displayMetrics.heightPixels * 0.45) return
        if (d > 0) {
            vpos++
            if (vpos > vmax) { vmax = vpos; countReel(now) }
        } else {
            vpos--
        }
    }

    // ------------------------------------------------------------ events

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        val isIg = isInstagram(pkg)
        if (!isIg && !isYoutube(pkg)) return

        appKind = if (isIg) "reels" else "shorts"

        val type = event.eventType
        val now = System.currentTimeMillis()
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && now - lastProcess < 250) return
        lastProcess = now

        val root = rootInActiveWindow ?: return
        val onReels = detectOnReels(root, pkg)

        if (onReels) {
            lastReelsSeen = now
            if (!inReels) {
                startVisit(pkg, root, now)
            } else if (watching && type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                countSwipe(event, now)                 // swiped to the next reel / short
            }
        } else {
            if (inReels && (!watching || now - lastReelsSeen > 2000)) endVisit(now)
            if (isIg) {
                val ids = LinkedHashSet<String>()
                collect(root, ids, 0)
                lastIds = ids.joinToString(", ")
                if (isDmScreen(ids)) lastDmSeenAt = now
            }
        }
        updateOverlay()
    }

    private fun isDmScreen(ids: Set<String>): Boolean = ids.any {
        it.contains("direct_thread") || it.contains("row_thread") ||
            it.contains("thread_message") || it.contains("thread_title") ||
            it.contains("direct_text") || it.contains("message_list") ||
            (it.startsWith("EDITTEXT[") && it.lowercase().contains("message"))
    }

    // ------------------------------------------------------------ overlay

    private fun updateOverlay() {
        val testing = System.currentTimeMillis() < testUntil
        val ak = appKind
        // Badge only appears while blocking is OFF for the app in front.
        val show = testing || (ak != null && Store.flag(this, "overlay", true) && !blockOnFor(ak))
        if (!show) { hideOverlay(); return }

        val timeText: String
        val subText: String
        if (testing || ak == null) {
            timeText = "It works ✓"
            subText = "drag me anywhere"
        } else {
            val label = if (ak == "reels") "Reels" else "Shorts"
            timeText = Store.fmt(Store.getSeconds(this, ak))
            subText = "$label watched · ${Store.getCount(this, ak)}" + if (watching) "  ●" else ""
        }

        try {
            if (overlay == null) addOverlay()
            overlayTime?.text = timeText
            overlaySub?.text = subText
        } catch (e: Exception) {
            overlay = null
            Store.setOverlayStatus(this, "overlay FAILED: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun addOverlay() {
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(18), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xF01B1630.toInt(), 0xF0332A7A.toInt())
            ).apply {
                cornerRadius = dp(30).toFloat()
                setStroke(dp(1), 0x668B7CFF)
            }
        }

        val icon = ImageView(this)
        try { icon.setImageDrawable(packageManager.getApplicationIcon(packageName)) } catch (_: Exception) {}
        row.addView(icon, LinearLayout.LayoutParams(dp(38), dp(38)))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        val t = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        }
        val s = TextView(this).apply {
            setTextColor(0xFFB9B3FF.toInt()); textSize = 11f
        }
        col.addView(t); col.addView(s)
        row.addView(col)
        overlayTime = t
        overlaySub = s

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val dm = resources.displayMetrics
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val sx = Store.overlayX(this@BlockerService)
            val sy = Store.overlayY(this@BlockerService)
            x = if (sx >= 0) sx else dm.widthPixels / 5
            y = if (sy >= 0) sy else 150
        }

        row.setOnTouchListener(object : View.OnTouchListener {
            var startX = 0
            var startY = 0
            var downX = 0f
            var downY = 0f
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = lp.x; startY = lp.y
                        downX = e.rawX; downY = e.rawY
                    }
                    MotionEvent.ACTION_MOVE -> {
                        lp.x = (startX + (e.rawX - downX).toInt())
                            .coerceIn(0, maxOf(0, dm.widthPixels - v.width))
                        lp.y = (startY + (e.rawY - downY).toInt())
                            .coerceIn(0, maxOf(0, dm.heightPixels - v.height))
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                    }
                    MotionEvent.ACTION_UP ->
                        Store.setOverlayPos(this@BlockerService, lp.x, lp.y)
                }
                return true
            }
        })

        wm.addView(row, lp)
        overlay = row
        Store.setOverlayStatus(this, "overlay added OK")
    }

    private fun hideOverlay() {
        val v = overlay ?: return
        try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(v) } catch (_: Exception) {}
        overlay = null
        overlayTime = null
        overlaySub = null
    }

    // ------------------------------------------------------------ tree helpers

    private fun hasAnyId(root: AccessibilityNodeInfo, pkg: String, ids: List<String>): Boolean {
        val prefixes = if (isYoutube(pkg)) listOf(pkg, "com.google.android.youtube") else listOf(pkg)
        for (p in prefixes) for (id in ids) {
            if (root.findAccessibilityNodeInfosByViewId("$p:id/$id").any { it.isVisibleToUser }) return true
        }
        return false
    }

    private fun scan(node: AccessibilityNodeInfo?, keys: List<String>, depth: Int): Boolean {
        if (node == null || depth > 30) return false
        val id = node.viewIdResourceName
        if (id != null && node.isVisibleToUser && keys.any { id.contains(it) }) return true
        for (i in 0 until node.childCount) {
            if (scan(node.getChild(i), keys, depth + 1)) return true
        }
        return false
    }

    private fun collect(node: AccessibilityNodeInfo?, out: MutableSet<String>, depth: Int) {
        if (node == null || depth > 30 || out.size > 300) return
        node.viewIdResourceName?.let { out.add(it.substringAfter(":id/")) }
        if (node.className?.toString()?.endsWith("EditText") == true) {
            val label = (node.hintText?.toString() ?: node.text?.toString() ?: "").take(30)
            out.add("EDITTEXT[$label]")
        }
        for (i in 0 until node.childCount) collect(node.getChild(i), out, depth + 1)
    }
}
