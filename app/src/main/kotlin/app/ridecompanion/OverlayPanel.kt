package app.ridecompanion

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import app.ridecompanion.core.CallState
import app.ridecompanion.core.Destination
import app.ridecompanion.core.GestureMap
import app.ridecompanion.core.NavigationStatus
import app.ridecompanion.core.MediaSource
import app.ridecompanion.core.NowPlaying
import app.ridecompanion.core.PanelGesture
import app.ridecompanion.core.RideAction
import app.ridecompanion.core.RideController
import app.ridecompanion.core.SafetyPolicy
import app.ridecompanion.core.TypingDecision
import app.ridecompanion.databinding.ItemFavouriteBinding
import app.ridecompanion.databinding.ItemPlaceBinding
import app.ridecompanion.databinding.ItemSourceBinding
import app.ridecompanion.databinding.ModuleHeaderBinding
import app.ridecompanion.databinding.ModuleStatusBinding
import app.ridecompanion.databinding.PanelCallBinding
import app.ridecompanion.databinding.PanelConfirmBinding
import app.ridecompanion.databinding.PanelHandleBinding
import app.ridecompanion.databinding.PanelNoteBinding
import app.ridecompanion.databinding.PanelMusicBinding
import app.ridecompanion.databinding.PanelRidingBinding
import app.ridecompanion.databinding.PanelWhereToBinding

/**
 * Map first: Google Maps has the whole screen and Ride Companion waits as a slim handle on the left edge.
 * Tap or swipe the handle and the panel (design C1 screens, sized for gloves) slides out over the map; it slides
 * away again after a few idle seconds or a tap on the map. Calls open it by themselves, track changes show a
 * short note out of the handle.
 */
class OverlayPanel(
    private val context: Context,
    private val controller: RideController,
    private val settings: RideSettings,
    /** Rider held the speed readout: end the ride. */
    private val onEndRide: () -> Unit,
) {
    private enum class Screen(val autoHideMs: Long) {
        RIDING(6_000), MUSIC(6_000), WHERE_TO(15_000), CONFIRM(15_000), CALL(0) // 0: stays while the call lasts
    }

    /** What is on screen: just the handle, the handle grown into a track note, or the full panel. */
    private enum class Mode { HANDLE, NOTE, PANEL }

    private val windowManager = context.getSystemService(WindowManager::class.java)
    // Services have no theme; wrap so layouts get the Ride Companion look.
    private val themed = ContextThemeWrapper(context, Looks.theme(context))

    /** The look this panel was built in; the service rebuilds the panel when the rider's look changes. */
    val theme = Looks.theme(context)
    private val inflater = LayoutInflater.from(themed)
    private val root = PanelRoot(themed, ::onGesture, ::onOutsideTap, ::onAnyTouch)

    private val riding = PanelRidingBinding.inflate(inflater, root, false)
    private val music = PanelMusicBinding.inflate(inflater, root, false)
    private val whereTo = PanelWhereToBinding.inflate(inflater, root, false)
    private val confirm = PanelConfirmBinding.inflate(inflater, root, false)
    private val call = PanelCallBinding.inflate(inflater, root, false)
    private val handle = PanelHandleBinding.inflate(inflater, root, false)
    private val note = PanelNoteBinding.inflate(inflater, root, false)

    private val headers: List<ModuleHeaderBinding> = listOf(music.header, whereTo.header, confirm.header, call.header)

    private val panelWidth = context.resources.getDimensionPixelSize(R.dimen.panel_width)
    private val handleHeight = context.resources.getDimensionPixelSize(R.dimen.handle_touch_height)

    private var mode = Mode.HANDLE
    private var screen = Screen.RIDING
    private var attached = false

    private var callState: CallState = CallState.Idle
    private var status = StatusState()
    private var now: NowPlaying? = null
    private var pending: Destination? = null
    private var searchConfirmUntil = 0L

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        handleHeight,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        // Not focusable: keys and the keyboard stay with Google Maps. Watch-outside: a tap on the map folds
        // the panel away. Keep-screen-on: the dashboard must not sleep mid-ride.
        // Layout-in-screen: like Google Maps, the panel runs from the very top, under the status bar.
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        // Still keep clear of the navigation bar (when shown) and the camera cutout; only the status bar is drawn over.
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = WindowInsets.Type.navigationBars() or WindowInsets.Type.displayCutout()
    }

    /** Moves the progress bar once a second, only while the Music screen is up and a track is playing. */
    private val progressTick = object : Runnable {
        override fun run() {
            renderProgress()
            if (attached && mode == Mode.PANEL && screen == Screen.MUSIC && now?.isPlaying == true) root.postDelayed(this, 1000)
        }
    }

    private val resetSearchText = Runnable { whereTo.searchText.setText(R.string.search_in_maps) }
    private val resetFavouritesLabel = Runnable { riding.favouritesLabel.setText(R.string.call_a_favourite) }
    private val autoHide = Runnable { collapse() }
    private val endNote = Runnable { if (mode == Mode.NOTE) setMode(Mode.HANDLE) }

    init {
        wireRiding()
        wireMusic()
        wireWhereTo()
        wireConfirm()
        call.answerButton.setOnClickListener { controller.handle(RideAction.AnswerCall) }
        call.declineButton.setOnClickListener { controller.handle(RideAction.DeclineCall) }
        setHeader(music.header, R.string.in_the_helmet)
        setHeader(whereTo.header, R.string.where_to_caps, R.drawable.ic_close, R.string.close) { show(Screen.RIDING) }
        setHeader(confirm.header, R.string.ready_to_ride_caps, R.drawable.ic_arrow_back, R.string.back) { openWhereTo() }
        setHeader(call.header, R.string.incoming_call_caps)
        // Holding the speed readout ends the ride from the map.
        (listOf(riding.status.speedBox) + headers.map { it.speedBox }).forEach { box ->
            box.setOnLongClickListener { onEndRide(); true }
        }
        handle.root.setOnClickListener { show(Screen.RIDING) }
        // With gesture navigation, a swipe in from the left edge means Back, which would end navigation in Maps.
        // Claim the handle's area so the swipe opens the panel instead (Android allows up to 200 dp per edge).
        if (Build.VERSION.SDK_INT >= 29) { // gesture navigation (and this API) arrived in Android 10
            handle.root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                v.systemGestureExclusionRects = listOf(Rect(0, 0, v.width, v.height))
            }
        }
        note.root.setOnClickListener { show(Screen.MUSIC) }
        refreshSettings()
        setMode(Mode.HANDLE)
    }

    fun show() {
        if (attached) return
        windowManager.addView(root, params)
        attached = true
        restartProgressTick()
    }

    /** Takes the panel off screen. [show] brings it back as it was. */
    fun hide() {
        root.removeCallbacks(progressTick)
        root.removeCallbacks(autoHide)
        root.removeCallbacks(endNote)
        if (attached) runCatching { windowManager.removeView(root) }
        attached = false
    }

    /** Re-reads favourites after the rider changes them in setup. */
    fun refreshSettings() {
        val favourites = settings.favourites
        riding.favouritesLabel.visibility = if (favourites.isEmpty()) View.INVISIBLE else View.VISIBLE
        listOf(riding.fav1, riding.fav2, riding.fav3).forEachIndexed { i, chip: ItemFavouriteBinding ->
            val fav = favourites.getOrNull(i)
            chip.root.visibility = if (fav == null) View.INVISIBLE else View.VISIBLE
            if (fav == null) return@forEachIndexed
            chip.avatar.text = initial(fav.name)
            chip.name.text = fav.name
            chip.root.contentDescription = context.getString(R.string.hold_to_call, fav.name)
            // Long press to call, so a stray tap with a glove never dials.
            chip.root.setOnClickListener {
                riding.favouritesLabel.text = context.getString(R.string.hold_to_call, fav.name)
                root.removeCallbacks(resetFavouritesLabel)
                root.postDelayed(resetFavouritesLabel, 2000)
            }
            chip.root.setOnLongClickListener { controller.handle(RideAction.CallFavourite(fav)); true }
        }
    }

    // ---- Rendering ----

    fun renderNowPlaying(now: NowPlaying?) {
        val previousTitle = this.now?.title
        this.now = now
        val title = now?.title ?: context.getString(R.string.nothing_playing)
        val playing = now?.isPlaying == true
        val icon = if (playing) R.drawable.ic_pause else R.drawable.ic_play
        val label = context.getString(if (playing) R.string.pause else R.string.play)

        riding.trackTitle.text = title
        riding.trackArtist.text = joined(now?.artist, now?.source)
        riding.playButton.setImageResource(icon)
        riding.playButton.contentDescription = label

        music.trackTitle.text = title
        music.trackArtist.text = joined(now?.artist, now?.album)
        music.playButton.setImageResource(icon)
        music.playButton.contentDescription = label
        restartProgressTick()

        // New track while the panel is folded away: say so briefly out of the handle.
        if (mode != Mode.PANEL && now != null && previousTitle != null && now.title != previousTitle) {
            note.noteTitle.text = now.title
            note.noteSubtitle.text = joined(now.artist, now.source)
            setMode(Mode.NOTE)
            root.postDelayed(endNote, NOTE_MS)
        }
    }

    fun renderSources(sources: List<MediaSource>) {
        val row = music.sourceSwitch
        row.removeAllViews()
        row.visibility = if (sources.isEmpty()) View.INVISIBLE else View.VISIBLE
        music.sourceLabel.visibility = row.visibility
        sources.forEachIndexed { i, source ->
            val cell = ItemSourceBinding.inflate(inflater, row, false)
            if (i > 0) (cell.root.layoutParams as LinearLayout.LayoutParams).marginStart = dp(8)
            cell.name.text = source.name
            cell.check.visibility = if (source.selected) View.VISIBLE else View.GONE
            cell.root.isSelected = source.selected
            cell.name.isSelected = source.selected
            cell.root.setOnClickListener { if (!source.selected) controller.handle(RideAction.SelectSource(source)) }
            row.addView(cell.root)
        }
    }

    fun renderStatus(status: StatusState) {
        this.status = status
        val speed = status.speedKmh?.toString() ?: context.getString(R.string.no_value)
        val s: ModuleStatusBinding = riding.status
        s.speedText.text = speed
        s.audioChip.setText(if (status.headsetConnected) R.string.headset_on else R.string.headset_off)
        s.audioChip.compoundDrawableTintList = ColorStateList.valueOf(
            themed.themeColor(if (status.headsetConnected) R.attr.rcAccent else R.attr.rcWarn),
        )
        s.batteryChip.text = status.batteryPercent?.let { "$it%" } ?: context.getString(R.string.no_value)
        s.batteryChip.compoundDrawableTintList = ColorStateList.valueOf(
            themed.themeColor(if ((status.batteryPercent ?: 100) <= 20) R.attr.rcWarn else R.attr.rcAccent),
        )
        headers.forEach { it.speedText.text = speed }
        renderCallSubtitle()
    }

    /**
     * While Google Maps navigates, the Where to card shows the next step and ETA instead of the prompt.
     * Tapping it still opens Where to, to change the destination.
     */
    fun renderNavigation(nav: NavigationStatus?) {
        if (nav == null) {
            riding.whereToTitle.setText(R.string.where_to)
            riding.whereToTitle.textSize = 24f
            riding.whereToSub.visibility = View.GONE
            riding.whereToIcon.setImageResource(R.drawable.ic_search)
            riding.whereToButton.setBackgroundResource(R.drawable.bg_search_board)
            riding.whereToButton.contentDescription = null
            return
        }
        // Navigating: the card becomes a highway sign with the next step.
        riding.whereToButton.setBackgroundResource(R.drawable.bg_sign_board)
        riding.whereToTitle.text = joined(nav.nextStep, nav.road)
        riding.whereToTitle.textSize = 20f
        riding.whereToSub.text = nav.summary
        riding.whereToSub.visibility = if (nav.summary.isBlank()) View.GONE else View.VISIBLE
        riding.whereToIcon.setImageResource(R.drawable.ic_navigation)
        riding.whereToButton.contentDescription = context.getString(R.string.navigating_change)
    }

    fun renderCall(state: CallState) {
        callState = state
        val caller = when (state) {
            is CallState.Ringing -> state.caller
            is CallState.Active -> state.caller
            CallState.Idle -> {
                if (screen == Screen.CALL) collapse()
                return
            }
        }
        val ringing = state is CallState.Ringing
        call.callerName.text = caller.name
        call.callerAvatar.text = initial(caller.name)
        call.answerButton.visibility = if (ringing) View.VISIBLE else View.GONE
        call.answerSpacer.visibility = if (ringing) View.GONE else View.VISIBLE
        call.declineLabel.setText(if (ringing) R.string.decline_caps else R.string.end_call_caps)
        call.header.headerLabel.setText(if (ringing) R.string.incoming_call_caps else R.string.on_call_caps)
        renderCallSubtitle()
        show(Screen.CALL)
    }

    private fun renderCallSubtitle() {
        val ringing = callState is CallState.Ringing
        call.callerSub.setText(
            when {
                ringing && status.headsetConnected -> R.string.ringing_in_helmet
                ringing -> R.string.ringing_on_phone
                status.headsetConnected -> R.string.on_call_in_helmet
                else -> R.string.on_call
            },
        )
    }

    private fun renderProgress() {
        val progress = now?.progressAt(SystemClock.elapsedRealtime())
        music.progress.visibility = if (progress == null) View.INVISIBLE else View.VISIBLE
        if (progress != null) music.progress.progress = (progress * 1000).toInt()
        val duration = now?.durationMs ?: 0
        music.progressNow.text = if (progress == null || duration <= 0) "" else clock((progress * duration).toLong())
        music.progressTotal.text = if (duration <= 0) "" else clock(duration)
    }

    private fun restartProgressTick() {
        root.removeCallbacks(progressTick)
        progressTick.run()
    }

    // ---- Screens ----

    /** Opens the panel on [next], sliding it out if it was folded away. */
    private fun show(next: Screen) {
        val changed = screen != next
        screen = next
        if (mode != Mode.PANEL) {
            setMode(Mode.PANEL)
            return
        }
        if (changed) {
            root.removeAllViews()
            root.addView(screenView(next))
        }
        scheduleAutoHide()
        restartProgressTick()
    }

    /** Folds the panel back into the handle. Never during a call. */
    private fun collapse() {
        root.removeCallbacks(autoHide)
        if (mode != Mode.PANEL || callState !is CallState.Idle) return
        val view = root.getChildAt(0) ?: return
        view.animate().translationX(-view.width.toFloat()).setDuration(SLIDE_MS).withEndAction {
            view.translationX = 0f
            screen = Screen.RIDING
            setMode(Mode.HANDLE)
        }.start()
    }

    private fun setMode(next: Mode) {
        root.removeCallbacks(endNote)
        mode = next
        val view = when (next) {
            Mode.HANDLE -> handle.root
            Mode.NOTE -> note.root
            Mode.PANEL -> screenView(screen)
        }
        root.removeAllViews()
        root.addView(view)
        params.apply {
            when (next) {
                Mode.PANEL -> { width = panelWidth; height = WindowManager.LayoutParams.MATCH_PARENT; gravity = Gravity.START or Gravity.TOP }
                Mode.HANDLE -> { width = WindowManager.LayoutParams.WRAP_CONTENT; height = handleHeight; gravity = Gravity.START or Gravity.CENTER_VERTICAL }
                Mode.NOTE -> { width = WindowManager.LayoutParams.WRAP_CONTENT; height = WindowManager.LayoutParams.WRAP_CONTENT; gravity = Gravity.START or Gravity.CENTER_VERTICAL }
            }
        }
        if (attached) windowManager.updateViewLayout(root, params)
        if (next == Mode.PANEL) {
            view.translationX = -panelWidth.toFloat()
            view.animate().translationX(0f).setDuration(SLIDE_MS).start()
            scheduleAutoHide()
        } else {
            root.removeCallbacks(autoHide)
        }
        restartProgressTick()
    }

    private fun screenView(s: Screen): View = when (s) {
        Screen.RIDING -> riding.root
        Screen.MUSIC -> music.root
        Screen.WHERE_TO -> whereTo.root
        Screen.CONFIRM -> confirm.root
        Screen.CALL -> call.root
    }.also(::padBelowStatusBar)

    /** The panel's background reaches the top of the screen; its content starts below the status bar. */
    private fun padBelowStatusBar(view: View) {
        val base = view.getTag(R.id.base_padding_top) as? Int ?: view.paddingTop.also { view.setTag(R.id.base_padding_top, it) }
        view.setPadding(view.paddingLeft, base + statusBarHeight(), view.paddingRight, view.paddingBottom)
    }

    private fun statusBarHeight(): Int {
        if (Build.VERSION.SDK_INT >= 30) {
            return windowManager.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.statusBars()).top
        }
        @SuppressLint("DiscouragedApi", "InternalInsetResource")
        val id = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }

    private fun scheduleAutoHide() {
        root.removeCallbacks(autoHide)
        if (mode == Mode.PANEL && screen.autoHideMs > 0) root.postDelayed(autoHide, screen.autoHideMs)
    }

    /** Every touch on the open panel restarts its idle timer. */
    private fun onAnyTouch() {
        if (mode == Mode.PANEL) scheduleAutoHide()
    }

    private fun onGesture(gesture: PanelGesture) {
        // Folded away: a swipe out of the handle opens the panel; nothing else.
        if (mode != Mode.PANEL) {
            if (gesture == PanelGesture.SWIPE_RIGHT) show(Screen.RIDING)
            return
        }
        val action = GestureMap.actionFor(gesture, callState)
        when {
            // Track swipes only where music is on screen, so scrolling places never skips a song.
            action is RideAction.DeclineCall || (action != null && (screen == Screen.RIDING || screen == Screen.MUSIC)) ->
                controller.handle(action)
            gesture == PanelGesture.SWIPE_UP && screen == Screen.RIDING -> show(Screen.MUSIC)
            gesture == PanelGesture.SWIPE_DOWN && screen == Screen.MUSIC -> show(Screen.RIDING)
        }
    }

    /** A tap on the Google Maps side: the rider wants the map back. */
    private fun onOutsideTap() {
        if (mode == Mode.PANEL) collapse()
    }

    private fun wireRiding() {
        riding.playButton.setOnClickListener { controller.handle(RideAction.PlayPause) }
        riding.nextButton.setOnClickListener { controller.handle(RideAction.NextTrack) }
        riding.prevButton.setOnClickListener { controller.handle(RideAction.PreviousTrack) }
        riding.trackInfo.setOnClickListener { show(Screen.MUSIC) }
        riding.trackInfo.setOnLongClickListener { openVoice(); true }
        riding.whereToButton.setOnClickListener { openWhereTo() }
        riding.whereToMic.setOnClickListener { openVoice() }
    }

    private fun wireMusic() {
        music.playButton.setOnClickListener { controller.handle(RideAction.PlayPause) }
        music.nextButton.setOnClickListener { controller.handle(RideAction.NextTrack) }
        music.prevButton.setOnClickListener { controller.handle(RideAction.PreviousTrack) }
        music.trackInfo.setOnClickListener { show(Screen.RIDING) }
        music.trackInfo.setOnLongClickListener { openVoice(); true }
    }

    private fun wireWhereTo() {
        whereTo.micButton.setOnClickListener { openVoice() }
        whereTo.searchButton.setOnClickListener {
            // Searching means typing. Gentle asks once, Strict refuses, both only while moving.
            val speed = status.speedKmh?.toFloat() ?: 0f
            when (SafetyPolicy.typing(settings.safetyLevel, speed)) {
                TypingDecision.ALLOW -> openSearch()
                TypingDecision.CONFIRM_ONCE ->
                    if (SystemClock.uptimeMillis() < searchConfirmUntil) openSearch()
                    else {
                        searchConfirmUntil = SystemClock.uptimeMillis() + CONFIRM_WINDOW_MS
                        flashSearchText(R.string.search_confirm)
                    }
                TypingDecision.BLOCK -> flashSearchText(R.string.search_blocked)
            }
        }
    }

    private fun flashSearchText(text: Int) {
        whereTo.searchText.setText(text)
        root.removeCallbacks(resetSearchText)
        root.postDelayed(resetSearchText, CONFIRM_WINDOW_MS)
    }

    private fun openSearch() {
        searchConfirmUntil = 0
        root.removeCallbacks(resetSearchText)
        resetSearchText.run()
        collapse()
        controller.handle(RideAction.OpenMapSearch)
    }

    private fun openWhereTo() {
        whereTo.placesList.removeAllViews()
        val places = settings.savedPlaces(context.getString(R.string.place_home), context.getString(R.string.place_office))
        whereTo.emptyText.visibility = if (places.isEmpty()) View.VISIBLE else View.GONE
        places.forEachIndexed { i, place ->
            val row = ItemPlaceBinding.inflate(inflater, whereTo.placesList, false)
            val saved = place.kind != PlaceKind.RECENT
            row.title.text = place.destination.label
            row.row.contentDescription = context.getString(
                if (saved) R.string.saved_place else R.string.recent_place,
            ).let { "${place.destination.label}, $it" }
            row.divider.visibility = if (i == places.lastIndex) View.GONE else View.VISIBLE
            row.icon.setImageResource(
                when (place.kind) {
                    PlaceKind.HOME -> R.drawable.ic_home
                    PlaceKind.OFFICE -> R.drawable.ic_work
                    PlaceKind.RECENT -> R.drawable.ic_history
                },
            )
            row.icon.setBackgroundResource(if (saved) R.drawable.bg_sign_icon else R.drawable.bg_box_outline)
            row.icon.imageTintList = ColorStateList.valueOf(
                themed.themeColor(if (saved) R.attr.rcOnBoard else R.attr.rcTextMuted),
            )
            row.row.setOnClickListener { openConfirm(place.destination) }
            whereTo.placesList.addView(row.root)
        }
        show(Screen.WHERE_TO)
    }

    private fun wireConfirm() {
        confirm.startButton.setOnClickListener {
            val dest = pending ?: return@setOnClickListener
            // Avoid tolls / highways: Google Maps' own route options apply, so this screen stays one tap.
            settings.remember(dest)
            collapse()
            controller.handle(RideAction.Navigate(dest))
        }
    }

    private fun openConfirm(destination: Destination) {
        pending = destination
        confirm.destinationName.text = destination.label
        show(Screen.CONFIRM)
    }

    /** Google Assistant: "navigate to…", "call…". Ride Companion's own voice commands come in Phase 3. */
    private fun openVoice() {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VOICE_COMMAND).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Panel header: green [label], optional close/back [icon] on the left, the speed on the right. */
    private fun setHeader(header: ModuleHeaderBinding, label: Int, icon: Int = 0, description: Int = 0, onAction: (() -> Unit)? = null) {
        header.headerLabel.setText(label)
        if (icon == 0) return
        header.headerAction.visibility = View.VISIBLE
        header.headerAction.setImageResource(icon)
        header.headerAction.contentDescription = context.getString(description)
        header.headerAction.setOnClickListener { onAction?.invoke() }
    }

    private fun clock(ms: Long): String {
        val total = ms / 1000
        return "%d:%02d".format(total / 60, total % 60)
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private fun initial(name: String) = name.trim().firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?"

    private fun joined(vararg parts: String?) = parts.filterNot { it.isNullOrBlank() }.joinToString(" · ")

    companion object {
        private const val CONFIRM_WINDOW_MS = 5000L
        private const val NOTE_MS = 2500L
        private const val SLIDE_MS = 180L
    }
}
