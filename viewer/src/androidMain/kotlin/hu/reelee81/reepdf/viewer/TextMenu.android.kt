package hu.reelee81.reepdf.viewer

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.Looper
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.textclassifier.TextClassificationManager
import android.view.textclassifier.TextClassifier
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.contextmenu.data.ProcessTextKey
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuComponent
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuItem
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuKeys
import androidx.compose.foundation.text.contextmenu.data.TextContextMenuSession
import androidx.compose.foundation.text.contextmenu.modifier.filterTextContextMenuComponents
import androidx.compose.foundation.text.contextmenu.provider.LocalTextContextMenuToolbarProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuDataProvider
import androidx.compose.foundation.text.contextmenu.provider.TextContextMenuProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal actual fun TextMenu(
    actions: List<TextMenuAction>,
    onAction: (TextMenuAction) -> Unit,
    apps: List<ViewerTextApp>,
    onApp: (ViewerTextApp) -> Unit,
    owner: Any,
    made: () -> Any?,
    content: () -> Rect?
) {
    val view = LocalView.current
    val turn = LocalTextMenuTurn.current
    val menu = rememberFloatingTextMenu(view, turn, owner)
    val offered by rememberUpdatedState(actions)
    val chosen by rememberUpdatedState(onAction)
    val offeredApps by rememberUpdatedState(apps)
    val chosenApp by rememberUpdatedState(onApp)
    val placed by rememberUpdatedState(content)
    val selected by rememberUpdatedState(made)
    val shown by remember { derivedStateOf { offered.isNotEmpty() && placed() != null } }
    LaunchedEffect(turn, owner) { turn.claimWhenShown(owner) { shown } }
    LaunchedEffect(menu, shown) {
        if (!shown) return@LaunchedEffect
        menu.show(
            items = {
                offered.map { action -> FloatingTextMenu.Item(action.id, view.resources.getString(action.label)) { chosen(action) } } +
                    offeredApps.mapIndexed { index, app -> FloatingTextMenu.Item(index + 1, app.label) { chosenApp(app) } }
            },
            content = { placed() },
            made = { selected() }
        )
    }
}

@Composable
internal actual fun TextMenuClaim(owner: Any, isActive: Boolean, asked: Any?, made: Any?, touched: Any?) {
    val turn = LocalTextMenuTurn.current
    LaunchedEffect(turn, owner, asked) { turn.ask(owner) }
    LaunchedEffect(turn, owner, touched) { turn.touch(owner) }
    if (!isActive) return
    DisposableEffect(turn, owner) {
        onDispose { turn.release(owner) }
    }
    LaunchedEffect(turn, owner, made) { turn.answered(owner) }
}

internal actual fun Modifier.withoutTextApps(): Modifier = filterTextContextMenuComponents { !isTextApp(it) }

internal fun isTextApp(component: TextContextMenuComponent): Boolean = component.key is ProcessTextKey

@Composable
internal actual fun WithoutTextClassifier(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val silent = remember(context) { SilentClassifierContext(context) }
    CompositionLocalProvider(LocalContext provides silent, content = content)
}

private class SilentClassifierContext(base: Context) : ContextWrapper(base) {
    private val silent = base.createConfigurationContext(Configuration()).getSystemService(TextClassificationManager::class.java)
        ?.also { manager -> TextClassifier.NO_OP.let(manager::setTextClassifier) }

    override fun getSystemService(name: String): Any? =
        silent.takeIf { name == TEXT_CLASSIFICATION_SERVICE } ?: super.getSystemService(name)
}

@Composable
internal fun FieldTextMenus(keyboardCover: (() -> Int)? = null, content: @Composable () -> Unit) {
    val turn = remember { TextMenuTurn() }
    val owner = remember { Any() }
    val menu = rememberFloatingTextMenu(LocalView.current, turn, owner)
    val density = LocalDensity.current
    val cover by rememberUpdatedState(keyboardCover)
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    val provider = remember(menu, density) {
        val handles = with(density) { FIELD_HANDLE.toPx() }
        val room = with(density) { TextMenuPlacement.ROOM.toPx() }
        FieldTextMenu(menu, { coordinates?.takeIf { it.isAttached } }) { selection, size ->
            val area = cover?.let { Rect(0f, 0f, size.width.toFloat(), (size.height - it()).toFloat()) }
            area?.let { TextMenuPlacement.content(selection, it, ViewerHandleReach(above = 0f, below = handles), room) } ?: selection.copy(bottom = selection.bottom + handles)
        }
    }
    CompositionLocalProvider(LocalTextContextMenuToolbarProvider provides provider, LocalTextMenuTurn provides turn) {
        Box(
            Modifier
                .onGloballyPositioned { coordinates = it }
                .onFocusChanged { turn.focusChanged(owner, it.hasFocus) },
            propagateMinConstraints = true
        ) { content() }
    }
}

@Composable
private fun rememberFloatingTextMenu(view: View, turn: TextMenuTurn, owner: Any): FloatingTextMenu {
    val window = LocalWindowInfo.current
    val menu = remember(view, turn, window, owner) { FloatingTextMenu(view, turn, owner) { window.isWindowFocused } }
    DisposableEffect(menu) {
        menu.start()
        onDispose { menu.stop() }
    }
    LaunchedEffect(turn, window) {
        snapshotFlow { window.isWindowFocused }.first { it }
        turn.sawWindowFocus = true
    }
    LaunchedEffect(menu, LocalConfiguration.current) { menu.renew() }
    return menu
}

private class FieldTextMenu(
    private val menu: FloatingTextMenu,
    private val coordinates: () -> LayoutCoordinates?,
    private val place: (Rect, IntSize) -> Rect
) : TextContextMenuProvider {
    private val session = object : TextContextMenuSession {
        override fun close() = menu.close()
    }

    override suspend fun showTextContextMenu(dataProvider: TextContextMenuDataProvider) {
        menu.request(items = { items(dataProvider) }, content = { content(dataProvider) })
    }

    private fun items(source: TextContextMenuDataProvider): List<FloatingTextMenu.Item> =
        source.data().components.filterIsInstance<TextContextMenuItem>().mapIndexed { index, item ->
            FloatingTextMenu.Item(id(item.key) ?: (index + 1), item.label) { item.onClick(session) }
        }

    private fun content(source: TextContextMenuDataProvider): Rect? {
        val host = coordinates() ?: return null
        return place(source.contentBounds(host).translate(host.positionInRoot()), host.size)
    }

    private fun id(key: Any): Int? = when (key) {
        TextContextMenuKeys.CutKey -> TextMenuAction.CUT.id
        TextContextMenuKeys.CopyKey -> TextMenuAction.COPY.id
        TextContextMenuKeys.PasteKey -> TextMenuAction.PASTE.id
        TextContextMenuKeys.SelectAllKey -> TextMenuAction.SELECT_ALL.id
        TextContextMenuKeys.AutofillKey -> android.R.id.autofill
        else -> null
    }
}

internal fun interface TextMenuShowing {
    fun giveWay()
}

internal class TextMenuTurn(private val clock: TimeSource = TimeSource.Monotonic) {
    private var owner by mutableStateOf<Any?>(null)
    private var touched by mutableStateOf<Any?>(null)
    private var asked: Any? = null
    private var showing: TextMenuShowing? = null
    private var focused: Any? = null
    private var interrupted: Any? = null
    private var closing: TimeMark? = null
    var sawWindowFocus = false

    fun allows(claim: Any): Boolean = owner == null || owner === claim

    fun take(claim: Any, menu: TextMenuShowing) {
        showing?.takeIf { it !== menu }?.giveWay()
        showing = menu
        owner = claim
    }

    fun touch(asker: Any) {
        touched = asker
        if (asked !== asker) asked = null
    }

    fun ask(asker: Any) {
        asked = asker
    }

    fun answered(asker: Any) {
        if (asked === asker) claim(asker)
    }

    fun claim(claim: Any) {
        touch(claim)
        if (owner === claim) return
        showing?.giveWay()
        owner = claim
    }

    suspend fun claimWhenShown(asker: Any, shown: () -> Boolean) {
        snapshotFlow { shown() && touched === asker }.collect { if (it) claim(asker) }
    }

    fun focusChanged(asker: Any, hasFocus: Boolean) {
        focused = asker.takeIf { hasFocus }
        if (!hasFocus) release(asker)
    }

    fun request(asker: Any): Boolean {
        if (focused !== asker) return false
        if (interrupted === asker) interrupted = null else claim(asker)
        return true
    }

    fun requestEnded(asker: Any, windowFocused: Boolean) {
        if (focused !== asker) return
        interrupted = asker.takeUnless { windowFocused }
        if (windowFocused) touch(asker)
    }

    fun closed(menu: TextMenuShowing) {
        closing = clock.markNow()
        if (showing === menu) showing = null
    }

    suspend fun awaitGone(menu: TextMenuShowing): Boolean {
        showing?.takeIf { it !== menu }?.giveWay()
        val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        val rest = closing?.let { CLOSING_TIME * scale.toDouble() - it.elapsedNow() } ?: return false
        if (!rest.isPositive()) return false
        delay(rest)
        return true
    }

    fun release(claim: Any) {
        if (owner === claim) owner = null
        if (interrupted === claim) interrupted = null
    }

    companion object {
        val CLOSING_TIME = 250.milliseconds
    }
}

private val LocalTextMenuTurn = staticCompositionLocalOf { TextMenuTurn() }

private class FloatingTextMenu(
    private val view: View,
    private val turn: TextMenuTurn,
    private val owner: Any,
    private val isWindowFocused: () -> Boolean
) : TextMenuShowing {
    class Item(val id: Int, val label: String, val onClick: () -> Unit)

    private val turns = MutatorMutex()
    private val reads = SnapshotStateObserver { changed ->
        val handler = view.handler
        if (handler?.looper === Looper.myLooper()) changed() else handler?.post(changed)
    }
    private val itemsChanged: (String) -> Unit = { mode?.invalidate() }
    private val contentChanged: (String) -> Unit = { if (isOutdated()) renew() else mode?.invalidateContentRect() }
    private var mode: ActionMode? = null
    private var reopens = false
    private var isOutdated: () -> Boolean = { false }

    fun start() = reads.start()

    fun stop() {
        reads.stop()
        reads.clear()
        close()
    }

    fun close() {
        mode?.finish()
    }

    override fun giveWay() = renew()

    fun renew() {
        if (mode != null) reopens = true
        close()
    }

    suspend fun request(items: () -> List<Item>, content: () -> Rect?) {
        if (!turn.request(owner)) return
        try {
            show(items, content)
        } finally {
            turn.requestEnded(owner, isWindowFocused())
        }
    }

    suspend fun show(items: () -> List<Item>, content: () -> Rect?, made: () -> Any? = { null }) {
        turns.mutate {
            do awaitPlace(content) while (open(items, content, made))
        }
    }

    private suspend fun awaitPlace(content: () -> Rect?) {
        do {
            snapshotFlow { (isWindowFocused() || !turn.sawWindowFocus) && turn.allows(owner) && content() != null }.first { it }
        } while (turn.awaitGone(this))
    }

    private suspend fun open(items: () -> List<Item>, content: () -> Rect?, made: () -> Any?): Boolean {
        val ended = CompletableDeferred<Unit>()
        val callback = Callback(items, content) {
            mode = null
            turn.closed(this)
            ended.complete(Unit)
        }
        val shownFor = made()
        isOutdated = { made() != shownFor }
        reopens = false
        val started = view.startActionMode(callback, ActionMode.TYPE_FLOATING) ?: return false
        turn.take(owner, this)
        mode = started
        try {
            coroutineScope {
                val left = launch {
                    snapshotFlow(isWindowFocused).dropWhile { !it }.first { !it }
                    renew()
                }
                ended.await()
                left.cancel()
            }
        } finally {
            reads.clear()
            if (!ended.isCompleted) started.finish()
        }
        return reopens
    }

    private inner class Callback(
        private val items: () -> List<Item>,
        private val content: () -> Rect?,
        private val ended: () -> Unit
    ) : ActionMode.Callback2() {
        private var shown = Rect.Zero

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean = fill(menu)

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = fill(menu)

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean = false

        override fun onDestroyActionMode(mode: ActionMode) = ended()

        override fun onGetContentRect(mode: ActionMode, view: View?, outRect: android.graphics.Rect) {
            reads.observeReads(CONTENT, contentChanged) { if (!isOutdated()) content()?.let { shown = it } }
            val left = shown.left.roundToInt()
            val top = shown.top.roundToInt()
            outRect.set(left, top, max(left + 1, shown.right.roundToInt()), max(top + 1, shown.bottom.roundToInt()))
        }

        private fun fill(menu: Menu): Boolean {
            var offered = emptyList<Item>()
            reads.observeReads(ITEMS, itemsChanged) { offered = items() }
            if (offered.isEmpty()) return false
            menu.clear()
            offered.forEachIndexed { index, item ->
                val entry = menu.add(Menu.NONE, item.id, index, item.label)
                entry.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                entry.setOnMenuItemClickListener {
                    turn.touch(owner)
                    item.onClick()
                    true
                }
            }
            return true
        }
    }

    private companion object {
        const val ITEMS = "items"
        const val CONTENT = "content"
    }
}

private val TextMenuAction.id: Int
    get() = when (this) {
        TextMenuAction.CUT -> android.R.id.cut
        TextMenuAction.COPY -> android.R.id.copy
        TextMenuAction.PASTE -> android.R.id.paste
        TextMenuAction.SELECT_ALL -> android.R.id.selectAll
    }

private val TextMenuAction.label: Int
    get() = when (this) {
        TextMenuAction.CUT -> android.R.string.cut
        TextMenuAction.COPY -> android.R.string.copy
        TextMenuAction.PASTE -> android.R.string.paste
        TextMenuAction.SELECT_ALL -> android.R.string.selectAll
    }

private val FIELD_HANDLE = 25.dp
