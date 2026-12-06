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
import app.ridecompanion.core.Favourite
import app.ridecompanion.core.Geo
import app.ridecompanion.core.Rider
import app.ridecompanion.core.RiderView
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
import app.ridecompanion.databinding.PanelMusicBinding
import app.ridecompanion.databinding.PanelRidingBinding
import app.ridecompanion.databinding.PanelWhereToBinding
import app.ridecompanion.databinding.ItemRiderChipBinding
import app.ridecompanion.databinding.ItemRiderRowBinding
import app.ridecompanion.databinding.PanelGroupAlertBinding
import app.ridecompanion.databinding.PanelRegroupBinding
import app.ridecompanion.databinding.PanelRidersBinding
import app.ridecompanion.databinding.PanelSosBinding
import android.view.MotionEvent

/**
 * Map first: Google Maps has the whole screen and Ride Companion waits as a slim handle on the left edge.
 * Tap or swipe the handle and the panel (design C1 screens, sized for gloves) slides out over the map; it slides
 * away again after a few idle seconds or a tap on the map. Calls open it by themselves. While folded, the tab also shows
 * what's playing.
 */
class OverlayPanel(
    private val context: Context,
    private val controller: RideController,
    private val settings: RideSettings,
    /** Rider held the speed readout: end the ride. */
    private val onEndRide: () -> Unit,
    /** The group ride: riders, alerts, SOS and regroup. */
    private val group: GroupRide,
) {
    private enum class Screen(val autoHideMs: Long) {
        RIDING(6_000), MUSIC(6_000), WHERE_TO(15_000), CONFIRM(15_000), CALL(0), // 0: stays while the call lasts
        RIDERS(10_000), ALERT(15_000), REGROUP(15_000), SOS(0), // SOS stays until the rider acts on it
    }

    /** What is on screen: the folded tab (chevron, plus what's playing), or the full panel. */
    private enum class Mode { HANDLE, PANEL }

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
    private val riders = PanelRidersBinding.inflate(inflater, root, false)
    private val alert = PanelGroupAlertBinding.inflate(inflater, root, false)
    private val regroup = PanelRegroupBinding.inflate(inflater, root, false)
    private val sos = PanelSosBinding.inflate(inflater, root, false)
    private val riderChips: List<ItemRiderChipBinding> = listOf(riding.rider1, riding.rider2, riding.rider3)

    private var groupState: GroupPanelState? = null
    private var prompt: GroupPrompt? = null

    private val headers: List<ModuleHeaderBinding> = listOf(music.header, whereTo.header, confirm.header, call.header)

    private val panelWidth = context.resources.getDimensionPixelSize(R.dimen.panel_width)
    private val handleHeight = context.resources.getDimensionPixelSize(R.dimen.handle_touch_height)

    private var mode = Mode.HANDLE
    private var screen = Screen.RIDING
    private var attached = false

    private var callState: CallState = CallState.Idle
    private var status = StatusState()
    private var now: NowPlaying? = null

    // The folded tab shows the song's title only while riding: Maps navigating and the map left alone for a bit.
    // Touching the map (searching, panning) or browsing Maps without a route keeps it compact.
    private var navigating = false
    private var mapTouchedAt = 0L
    private var peekUntil = 0L
    private val refreshNote = Runnable { renderNote() }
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
        // END on the status row: tap once, it asks SURE? for a moment; tap again to end the ride.
        val endButton = riding.status.endButton
        val resetEnd = Runnable { endButton.setText(R.string.end_caps) }
        endButton.setOnClickListener {
            if (endButton.text == context.getString(R.string.end_sure)) {
                root.removeCallbacks(resetEnd)
                onEndRide()
            } else {
                endButton.setText(R.string.end_sure)
                root.postDelayed(resetEnd, END_CONFIRM_MS)
            }
        }
        handle.root.setOnClickListener { show(Screen.RIDING) }
        // With gesture navigation, a swipe in from the left edge means Back, which would end navigation in Maps.
        // Claim the handle's area so the swipe opens the panel instead (Android allows up to 200 dp per edge).
        if (Build.VERSION.SDK_INT >= 29) { // gesture navigation (and this API) arrived in Android 10
            handle.root.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val edge = context.resources.getDimensionPixelSize(R.dimen.handle_touch_width)
                v.systemGestureExclusionRects = listOf(Rect(0, 0, minOf(edge, v.width), v.height))
            }
        }
        handle.nowPlaying.setOnClickListener { show(Screen.MUSIC) }
        handle.groupAlert.setOnClickListener { prompt?.let { show(screenFor(it)) } }
        // Short screens: the crew / riders label above the chips gets clipped, so drop it when it doesn't fit.
        // The area's height comes from the screen, not its content, so hiding the label can't change it.
        riding.crewArea.addOnLayoutChangeListener { v, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top == oldBottom - oldTop) return@addOnLayoutChangeListener
            val label = riding.favouritesLabel
            label.measure(View.MeasureSpec.makeMeasureSpec(v.width, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED)
            val needed = label.measuredHeight + dp(6) + context.resources.getDimensionPixelSize(R.dimen.target_min)
            val fits = bottom - top >= needed
            if (fits != labelFits) { labelFits = fits; v.post { applyLabel() } }
        }
        wireGroup()
        renderNote()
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
        if (attached) runCatching { windowManager.removeView(root) }
        attached = false
    }

    /** Re-reads favourites after the rider changes them in setup. */
    fun refreshSettings() {
        if (groupState != null) return // the riders strip has the row during a group ride
        val favourites = settings.favourites
        labelWanted = favourites.isNotEmpty()
        applyLabel()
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

        // A new track shows its title for a moment, even while the rider is using Maps.
        if (now != null && previousTitle != null && now.title != previousTitle) peekUntil = SystemClock.uptimeMillis() + PEEK_MS
        renderNote()
    }

    /** While a player has a track (playing or paused), the folded tab grows to show it; otherwise it's just the chevron. */
    private fun renderNote() {
        root.removeCallbacks(refreshNote)
        // A group alert has the tab until it is answered.
        if (prompt != null) { handle.nowPlaying.visibility = View.GONE; return }
        val now = now
        handle.nowPlaying.visibility = if (now == null) View.GONE else View.VISIBLE
        if (now == null) return
        handle.nowLabel.setText(if (now.isPlaying) R.string.now_in_helmet else R.string.paused_caps)
        handle.nowTitle.text = joined(now.title, now.artist)
        handle.nowPlaying.contentDescription = context.getString(R.string.open_music_now, now.title)

        val t = SystemClock.uptimeMillis()
        val quietAt = mapTouchedAt + MAP_QUIET_MS
        val peeking = t < peekUntil
        val riding = navigating && t >= quietAt
        val expanded = peeking || riding
        handle.nowText.visibility = if (expanded) View.VISIBLE else View.GONE
        handle.nowPlaying.setPaddingRelative(
            handle.nowPlaying.paddingStart, 0, dp(if (expanded) 24 else 10), 0,
        )
        // Come back when the state can change by itself: the peek ends, or the map has been quiet long enough.
        val next = listOfNotNull(peekUntil.takeIf { peeking }, quietAt.takeIf { navigating && !riding }).minOrNull()
        if (next != null) root.postDelayed(refreshNote, next - t)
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
        val wasNavigating = navigating
        navigating = nav != null
        if (navigating != wasNavigating) renderNote()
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

    /** Folds the panel back into the handle. Never during a call, nor over an SOS (unless [force]d). */
    private fun collapse(force: Boolean = false) {
        root.removeCallbacks(autoHide)
        if (mode != Mode.PANEL || callState !is CallState.Idle) return
        if (screen == Screen.SOS && !force) return
        val view = root.getChildAt(0) ?: return
        view.animate().translationX(-view.width.toFloat()).setDuration(SLIDE_MS).withEndAction {
            view.translationX = 0f
            screen = Screen.RIDING
            setMode(Mode.HANDLE)
        }.start()
    }

    private fun setMode(next: Mode) {
        mode = next
        val view = when (next) {
            Mode.HANDLE -> handle.root
            Mode.PANEL -> screenView(screen)
        }
        root.removeAllViews()
        root.addView(view)
        params.apply {
            when (next) {
                Mode.PANEL -> { width = panelWidth; height = WindowManager.LayoutParams.MATCH_PARENT; gravity = Gravity.START or Gravity.TOP }
                Mode.HANDLE -> { width = WindowManager.LayoutParams.WRAP_CONTENT; height = handleHeight; gravity = Gravity.START or Gravity.CENTER_VERTICAL }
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
        Screen.RIDERS -> riders.root
        Screen.ALERT -> alert.root
        Screen.REGROUP -> regroup.root
        Screen.SOS -> sos.root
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
            gesture == PanelGesture.SWIPE_DOWN && screen == Screen.RIDERS -> show(Screen.RIDING)
            // Swiping an SOS away means "heard it": it stops being said and folds.
            gesture == PanelGesture.SWIPE_DOWN && screen == Screen.SOS -> { group.dismiss(); collapse(force = true) }
        }
    }

    /** A tap on the Google Maps side: the rider wants the map back. */
    /** A touch on the Google Maps side: fold the panel away, or keep the folded tab compact while Maps is in use. */
    private fun onOutsideTap() {
        if (mode == Mode.PANEL) { collapse(); return }
        mapTouchedAt = SystemClock.uptimeMillis()
        renderNote()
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

    // ---- Group ride ----

    /** Riders strip in place of the crew row, and the Riders screen, from the group's latest state. */
    fun renderGroup(state: GroupPanelState?) {
        val previousCode = groupState?.code
        val wasInGroup = previousCode != null
        groupState = state
        // An alert can arrive before the group's details; draw it again so its label has the code.
        if (state != null && state.code != previousCode) prompt?.let(::bindPrompt)
        riding.crewRow.visibility = if (state == null) View.VISIBLE else View.GONE
        riding.ridersRow.visibility = if (state == null) View.GONE else View.VISIBLE
        if (state == null) {
            if (wasInGroup) { riding.favouritesLabel.setText(R.string.call_a_favourite); refreshSettings() }
            if (screen == Screen.RIDERS) show(Screen.RIDING)
            return
        }
        labelWanted = true
        applyLabel()
        if (!flashingLabel) riding.favouritesLabel.text = context.getString(R.string.group_strip, state.code)
        riderChips.forEachIndexed { i, chip ->
            val view = state.riders.getOrNull(i)
            chip.root.visibility = if (view == null) View.INVISIBLE else View.VISIBLE
            if (view != null) bindChip(chip, view)
        }
        renderRiders(state)
    }

    private fun bindChip(chip: ItemRiderChipBinding, view: RiderView) {
        chip.name.text = view.rider.name
        chip.distance.text = view.distanceM?.let(Geo::formatDistance) ?: context.getString(R.string.no_value)
        chip.distance.setTextColor(themed.themeColor(if (view.alert) R.attr.rcWarn else R.attr.rcTextMuted))
        chip.root.setBackgroundResource(if (view.alert) R.drawable.bg_alert_chip else R.drawable.bg_search_bar)
        chip.arrowDot.setBackgroundResource(if (view.alert) R.drawable.bg_arrow_dot_alert else R.drawable.bg_arrow_dot)
        chip.arrow.imageTintList = ColorStateList.valueOf(themed.themeColor(if (view.alert) R.attr.rcOnAccent else R.attr.rcBg))
        pointArrow(chip.arrow, view.arrowDeg)
        chip.root.contentDescription = "${view.rider.name}, ${chip.distance.text}"
        chip.root.setOnClickListener { show(Screen.RIDERS) }
        chip.root.setOnLongClickListener { callRider(view.rider); true }
    }

    private fun renderRiders(state: GroupPanelState) {
        riders.title.text = context.getString(R.string.group_title, state.code)
        riders.count.text = context.getString(R.string.riders_live, state.riders.size + 1)
        riders.youText.setText(if (state.hasFix) R.string.you_sharing else R.string.you_no_fix)
        val list = riders.list
        while (list.childCount > state.riders.size) list.removeViewAt(list.childCount - 1)
        state.riders.forEachIndexed { i, view ->
            val row = (list.getChildAt(i)?.tag as? ItemRiderRowBinding)
                ?: ItemRiderRowBinding.inflate(inflater, list, false).also { it.root.tag = it; list.addView(it.root) }
            bindRow(row, view)
        }
        // SOS button: hold to send; once sent, solid red and hold again to cancel.
        val sent = state.mySos != null
        riders.sosButton.setBackgroundResource(if (sent) R.drawable.bg_sos_button_on else R.drawable.bg_sos_button)
        val sosText = themed.themeColor(if (sent) R.attr.rcOnSos else R.attr.rcSos)
        riders.sosLabel.setTextColor(sosText)
        riders.sosSub.setTextColor(sosText)
        if (!sosHolding) riders.sosSub.setText(if (sent) R.string.sos_cancel_hint else R.string.hold_3s)
    }

    private fun bindRow(row: ItemRiderRowBinding, view: RiderView) {
        row.name.text = view.rider.name
        row.lead.visibility = if (view.isLead) View.VISIBLE else View.GONE
        row.distance.text = view.distanceM?.let(Geo::formatDistance) ?: context.getString(R.string.no_value)
        val parts = mutableListOf<String>()
        if (view.distanceM == null) parts += context.getString(R.string.no_signal)
        else parts += context.getString(if (view.ahead) R.string.ahead else R.string.behind)
        if (view.stoppedMs >= 60_000) parts += context.getString(R.string.stopped_min, (view.stoppedMs / 60_000).toInt())
        else view.speedKmh?.let { parts += context.getString(R.string.speed_kmh, it) }
        view.seenAgoMs?.let { parts += ago(it) }
        row.sub.text = parts.joinToString(" · ")
        val warn = themed.themeColor(R.attr.rcWarn)
        row.sub.setTextColor(if (view.alert) warn else themed.themeColor(R.attr.rcTextMuted))
        row.distance.setTextColor(if (view.alert) warn else themed.themeColor(R.attr.rcText))
        row.row.setBackgroundResource(if (view.alert) R.drawable.bg_rider_alert_row else R.drawable.bg_row)
        row.arrowDot.setBackgroundResource(if (view.alert) R.drawable.bg_arrow_dot_alert else R.drawable.bg_arrow_dot)
        row.arrow.imageTintList = ColorStateList.valueOf(themed.themeColor(if (view.alert) R.attr.rcOnAccent else R.attr.rcBg))
        pointArrow(row.arrow, view.arrowDeg)
        row.row.contentDescription = "${view.rider.name}, ${row.sub.text}, ${row.distance.text}"
        row.row.setOnClickListener { flashLabel(riders.youText, context.getString(R.string.hold_to_call, view.rider.name), restore = {
            riders.youText.setText(if (groupState?.hasFix == true) R.string.you_sharing else R.string.you_no_fix)
        }) }
        row.row.setOnLongClickListener { callRider(view.rider); true }
    }

    /** An alert, regroup point or SOS: opens the panel by itself (and takes the folded tab until answered). */
    fun renderPrompt(p: GroupPrompt?) {
        val previous = prompt
        prompt = p
        root.removeCallbacks(expirePrompt)
        if (p == null) {
            handle.groupAlert.visibility = View.GONE
            if (screen == Screen.ALERT || screen == Screen.REGROUP || screen == Screen.SOS) collapse(force = true)
            renderNote()
            return
        }
        bindPrompt(p)
        // A quiet alert left alone gives the tab back after a while; an SOS stays.
        if (p !is GroupPrompt.Sos) root.postDelayed(expirePrompt, PROMPT_TAB_MS)
        if (p != previous) show(screenFor(p))
    }

    private val expirePrompt = Runnable { group.dismiss() }

    private fun bindPrompt(p: GroupPrompt) {
        when (p) {
            is GroupPrompt.Sos -> bindSos(p)
            is GroupPrompt.Regroup -> bindRegroup(p)
            is GroupPrompt.Stopped, is GroupPrompt.Behind -> bindAlert(p)
        }
        bindTabAlert(p)
    }

    private fun screenFor(p: GroupPrompt) = when (p) {
        is GroupPrompt.Sos -> Screen.SOS
        is GroupPrompt.Regroup -> Screen.REGROUP
        else -> Screen.ALERT
    }

    private fun bindAlert(p: GroupPrompt) {
        val code = groupState?.code.orEmpty()
        val stopped = p as? GroupPrompt.Stopped
        alert.label.text = context.getString(if (stopped != null) R.string.alert_stopped_label else R.string.alert_behind_label, code)
        alert.initial.text = initial(p.rider.name)
        alert.name.text = p.rider.name
        alert.status.text = if (stopped != null) context.getString(R.string.stopped_for, stopped.minutes) else context.getString(R.string.fell_behind)
        alert.distance.text = distanceText(p)
        pointArrow(alert.pointer, p.arrowDeg)
        alert.note.text = context.getString(R.string.said_in_helmet, p.spoken)
        alert.rideButton.text = context.getString(
            if (isAhead(p.arrowDeg)) R.string.ride_to else R.string.ride_back_to, p.rider.name.uppercase(),
        )
    }

    private fun bindRegroup(p: GroupPrompt.Regroup) {
        regroup.label.text = context.getString(R.string.regroup_label, groupState?.code.orEmpty(), p.rider.name.uppercase())
        regroup.distance.text = distanceText(p)
        val speed = maxOf(status.speedKmh ?: 0, 30)
        val minutes = p.distanceM?.let { ((it / 1000) / speed * 60).toInt().coerceAtLeast(1) } ?: 1
        regroup.sub.text = context.getString(R.string.regroup_sub, minutes, ago(System.currentTimeMillis() - p.event.timeMs))
        regroup.note.text = context.getString(R.string.regroup_note, p.spoken)
    }

    private fun bindSos(p: GroupPrompt.Sos) {
        sos.label.text = context.getString(R.string.sos_label, groupState?.code.orEmpty())
        sos.initial.text = initial(p.rider.name)
        sos.name.text = p.rider.name
        sos.distance.text = context.getString(R.string.sos_sub, distanceText(p), ago(System.currentTimeMillis() - p.event.timeMs))
        pointArrow(sos.pointer, p.arrowDeg)
        sos.rideButton.text = context.getString(R.string.ride_to, p.rider.name.uppercase())
        sos.callButton.text = context.getString(R.string.call_name, p.rider.name.uppercase())
        sos.callButton.alpha = if (p.rider.phone == null) 0.5f else 1f
    }

    private fun bindTabAlert(p: GroupPrompt) {
        handle.nowPlaying.visibility = View.GONE
        handle.groupAlert.visibility = View.VISIBLE
        handle.alertLabel.text = when (p) {
            is GroupPrompt.Stopped -> context.getString(R.string.alert_tab_stopped, p.minutes)
            is GroupPrompt.Behind -> context.getString(R.string.alert_tab_behind)
            is GroupPrompt.Regroup -> context.getString(R.string.alert_tab_regroup)
            is GroupPrompt.Sos -> context.getString(R.string.alert_tab_sos)
        }
        handle.alertText.text = context.getString(R.string.alert_tab_text, p.rider.name, distanceText(p).lowercase())
        pointArrow(handle.alertArrow, p.arrowDeg)
    }

    private fun wireGroup() {
        riders.back.setOnClickListener { show(Screen.RIDING) }
        riding.favouritesLabel.setOnClickListener { if (groupState != null) show(Screen.RIDERS) }
        riders.regroupButton.setOnClickListener {
            if (group.sendRegroup()) flashLabel(riders.youText, context.getString(R.string.regroup_sent)) {
                riders.youText.setText(R.string.you_sharing)
            }
        }
        wireSosHold()

        alert.rideButton.setOnClickListener { prompt?.let(::rideToPrompt) }
        alert.callButton.setOnClickListener { flashLabel(alert.note, context.getString(R.string.hold_to_call, prompt?.rider?.name.orEmpty())) {} }
        alert.callButton.setOnLongClickListener { prompt?.let { callRider(it.rider) }; group.dismiss(); true }
        alert.okButton.setOnClickListener { group.dismiss() }

        regroup.rideButton.setOnClickListener { prompt?.let(::rideToPrompt) }
        regroup.laterButton.setOnClickListener { group.dismiss() }

        sos.rideButton.setOnClickListener { prompt?.let(::rideToPrompt) }
        sos.callButton.setOnClickListener { prompt?.let { callRider(it.rider) }; group.dismiss() }
        // 112 needs a hold: a stray glove tap must never call emergency services.
        sos.emergencyButton.setOnClickListener { sos.emergencyButton.setText(R.string.hold_to_call_caps); root.postDelayed({ sos.emergencyButton.setText(R.string.call_112) }, 2000) }
        sos.emergencyButton.setOnLongClickListener {
            controller.handle(RideAction.CallFavourite(Favourite("112", "112")))
            group.dismiss()
            true
        }
    }

    private var sosHolding = false
    private var sosCountdown = 0
    private val sosTick = object : Runnable {
        override fun run() {
            sosCountdown--
            if (sosCountdown > 0) {
                riders.sosSub.text = context.getString(R.string.hold_n, sosCountdown)
                root.postDelayed(this, 1000)
                return
            }
            sosHolding = false
            if (groupState?.mySos != null) group.cancelSos()
            else if (!group.sendSos()) flashLabel(riders.youText, context.getString(R.string.you_no_fix)) {}
            groupState?.let(::renderRiders)
        }
    }

    /** SOS fires after a 3 s hold (counting down on the button); letting go early does nothing. */
    @SuppressLint("ClickableViewAccessibility")
    private fun wireSosHold() {
        riders.sosButton.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    sosHolding = true
                    sosCountdown = SOS_HOLD_S
                    riders.sosSub.text = context.getString(R.string.hold_n, sosCountdown)
                    root.postDelayed(sosTick, 1000)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    if (sosHolding) {
                        sosHolding = false
                        root.removeCallbacks(sosTick)
                        groupState?.let(::renderRiders)
                    }
                }
            }
            true
        }
    }

    private fun rideToPrompt(p: GroupPrompt) {
        group.dismiss()
        collapse(force = true)
        controller.handle(RideAction.Navigate(Destination(p.rider.name, "${p.lat},${p.lng}")))
    }

    /** Hold a rider: call them if they shared a number. */
    private fun callRider(rider: Rider) {
        val phone = rider.phone
        if (phone.isNullOrBlank()) {
            flashLabel(riding.favouritesLabel, context.getString(R.string.number_not_shared, rider.name)) {
                groupState?.let { riding.favouritesLabel.text = context.getString(R.string.group_strip, it.code) }
            }
            return
        }
        controller.handle(RideAction.CallFavourite(Favourite(rider.name, phone)))
    }

    private var flashingLabel = false
    /** The label has something to say (crew, or a group). */
    private var labelWanted = true
    /** The screen is tall enough for the label above the chips. */
    private var labelFits = true

    private fun applyLabel() {
        riding.favouritesLabel.visibility = when {
            !labelFits -> View.GONE
            labelWanted -> View.VISIBLE
            else -> View.INVISIBLE
        }
    }

    private fun flashLabel(view: android.widget.TextView, text: String, restore: () -> Unit) {
        flashingLabel = view == riding.favouritesLabel
        view.text = text
        root.postDelayed({ flashingLabel = false; restore() }, 2000)
    }

    private fun pointArrow(arrow: View, deg: Float?) {
        arrow.visibility = if (deg == null) View.INVISIBLE else View.VISIBLE
        arrow.rotation = deg ?: 0f
    }

    private fun isAhead(deg: Float?) = deg != null && (deg < 90f || deg > 270f)

    private fun distanceText(p: GroupPrompt): String {
        val d = p.distanceM?.let(Geo::formatDistance)?.uppercase() ?: return ""
        return context.getString(if (isAhead(p.arrowDeg)) R.string.distance_ahead else R.string.distance_behind, d)
    }

    private fun ago(ms: Long): String = when {
        ms < 10_000 -> context.getString(R.string.now_lower)
        ms < 60_000 -> context.getString(R.string.secs_ago, (ms / 1000).toInt())
        else -> context.getString(R.string.mins_ago, (ms / 60_000).toInt())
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
        /** The card tucks in next to the handle's visible tab rather than its wider touch area. */
        private const val SLIDE_MS = 180L
        /** How long the map must be left alone before the folded tab shows the song again. */
        private const val MAP_QUIET_MS = 8_000L
        /** How long a new track's title shows on the folded tab while Maps is in use. */
        private const val PEEK_MS = 5_000L
        /** A group alert (not SOS) left unanswered gives the folded tab back after this. */
        private const val PROMPT_TAB_MS = 120_000L
        private const val SOS_HOLD_S = 3
        /** How long END waits for the second tap. */
        private const val END_CONFIRM_MS = 3_000L
    }
}
