package hu.reelee81.reepdf.viewer

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import hu.reelee81.reepdf.core.FileNameTemplates
import hu.reelee81.reepdf.core.MainField
import hu.reelee81.reepdf.core.MainFieldError
import hu.reelee81.reepdf.core.MainFields
import hu.reelee81.reepdf.core.MainSavedFields
import hu.reelee81.reepdf.core.MainSetting
import hu.reelee81.reepdf.core.MainSettings
import hu.reelee81.reepdf.core.MainValues
import hu.reelee81.reepdf.core.NupConfig
import hu.reelee81.reepdf.core.NupGeometry
import hu.reelee81.reepdf.core.ProfileLoadRebuild
import hu.reelee81.reepdf.core.ScaleMode
import hu.reelee81.reepdf.core.SettingsProfile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class MainScreenFields internal constructor(
    private val scope: CoroutineScope,
    private val settings: MainScreenSettings,
    private val profiles: MainScreenProfiles,
    private val shell: MainScreenShell,
    private val operations: MainScreenOperations,
    private val list: MainScreenList,
    private val isAlive: () -> Boolean
) {
    private val entered = HashMap<MainField, String>()
    private val profileActions = Mutex()
    private var loading = false
    private var rebuildRequested = false
    private var rebuildWaiting = false
    private var pendingLoads by mutableIntStateOf(0)
    private var focused: MainField? = null
    private var restoredLeave: Pair<MainField, String?>? = null

    var rows by mutableStateOf("")
        private set
    var columns by mutableStateOf("")
        private set
    var margin by mutableStateOf("")
        private set
    var x by mutableStateOf("")
        private set
    var y by mutableStateOf("")
        private set
    var name by mutableStateOf("")
        private set
    var landscape by mutableStateOf(false)
        private set
    var frame by mutableStateOf(false)
        private set
    var scale by mutableStateOf(ScaleMode.OFF)
        private set
    var password by mutableStateOf(false)
        private set

    val isProfileBusy: Boolean
        get() = pendingLoads > 0

    val hint: String
        get() = MainFields.fileNameHint(rows, columns, shell.templates)

    fun text(field: MainField): String = when (field) {
        MainField.ROWS -> rows
        MainField.COLUMNS -> columns
        MainField.MARGIN -> margin
        MainField.X -> x
        MainField.Y -> y
        MainField.NAME -> name
    }

    fun error(field: MainField): MainFieldError? = MainFields.error(field, text(field), landscape)

    fun layout(): NupConfig = MainFields.layout(rows, columns, margin, landscape, frame, scale)

    fun outputTemplate(): String = MainFields.outputTemplate(name, rows, columns, shell.templates)

    fun loadCurrent() {
        val templates = shell.templates
        val stored = settings.locked { MainSettings.readCurrent(it, templates) }
        list.defaultPosition = NupGeometry.validPosition(stored[MainSettings.POSITION])
        list.cropAllPages = stored[MainSettings.CROP]
        takeFields(stored)
        password = stored[MainSettings.PASSWORD_OUT]
        scale = ScaleMode.of(stored[MainSettings.SCALE], stored[MainSettings.FIT])
        assign(MainField.NAME, stored[MainSettings.FILE_NAME_TEMPLATE])
        shell.show(TEXT_FIELDS)
        shell.showSwitches()
    }

    fun storeCurrent() {
        val shown = shown(bothOrientations = false)
        settings.locked { it.write(MainSettings.currentValues(shown)) }
    }

    fun onText(field: MainField, text: String) {
        if (text != text(field)) put(field, text)
        shell.refresh(field)
    }

    fun onFocus(field: MainField, focused: Boolean) {
        if (focused) {
            entered[field] = text(field)
            this.focused = field
            return
        }
        if (this.focused == field) this.focused = null
        left(field, entered[field])
    }

    fun saved(): MainSavedFields {
        val leave = restoredLeave ?: focused?.takeIf { it in LAYOUT_FIELDS }?.let { it to entered[it] }
        return MainSavedFields(
            rows = rows,
            columns = columns,
            margin = margin,
            x = x,
            y = y,
            name = name,
            landscape = landscape,
            frame = frame,
            scale = scale,
            password = password,
            focus = leave?.first,
            entered = leave?.second
        )
    }

    fun restoreSaved(saved: MainSavedFields, languages: List<FileNameTemplates>) {
        assign(MainField.ROWS, saved.rows)
        assign(MainField.COLUMNS, saved.columns)
        assign(MainField.MARGIN, saved.margin)
        assign(MainField.X, saved.x)
        assign(MainField.Y, saved.y)
        assign(MainField.NAME, MainSettings.localizedTemplate(saved.name, languages, shell.templates))
        landscape = saved.landscape
        frame = saved.frame
        scale = saved.scale
        password = saved.password
        restoredLeave = saved.focus?.takeIf { it in LAYOUT_FIELDS }?.let { it to saved.entered }
        shell.show(TEXT_FIELDS)
        shell.showSwitches()
    }

    fun leaveRestored() {
        if (!isAlive()) return
        val (field, enteredText) = restoredLeave ?: return
        restoredLeave = null
        left(field, enteredText)
    }

    fun onLandscape(checked: Boolean) {
        if (checked == landscape) return
        landscape = checked
        swapSignaturePosition()
        shell.show(SIGNATURE_FIELDS)
        settingChanged()
    }

    fun onFrame(checked: Boolean) {
        if (checked == frame) return
        frame = checked
        settingChanged()
    }

    fun onScale(mode: ScaleMode) {
        if (mode == scale) return
        scale = mode
        settingChanged()
    }

    fun onPassword(checked: Boolean) {
        password = checked
    }

    fun saveProfile(profile: SettingsProfile) {
        scope.launch {
            profileActions.withLock {
                operations.awaitStart(MainStarter.PROFILE)
                save(profile)
            }
        }
    }

    fun loadProfile(profile: SettingsProfile) {
        pendingLoads++
        scope.launch {
            try {
                profileActions.withLock {
                    operations.awaitStart(MainStarter.PROFILE)
                    load(profile)
                }
            } finally {
                pendingLoads--
            }
        }
    }

    fun restore(rows: String, columns: String, margin: String, landscape: Boolean, frame: Boolean, scale: ScaleMode) {
        assign(MainField.ROWS, rows)
        assign(MainField.COLUMNS, columns)
        assign(MainField.MARGIN, margin)
        val turned = landscape != this.landscape
        if (turned) {
            this.landscape = landscape
            swapSignaturePosition()
        }
        this.frame = frame
        this.scale = scale
        shell.show(if (turned) NUMBER_FIELDS else LAYOUT_FIELDS)
        shell.showSwitches()
    }

    private suspend fun save(profile: SettingsProfile) {
        val shown = shown(bothOrientations = true)
        val templates = shell.templates
        val values = settings.locked { store ->
            val stored = MainSettings.readCurrent(store, templates)
            store.write(MainSettings.currentValues(shown))
            shown.take(stored, MainSettings.SIGNATURE_DIALOG)
            MainSettings.profileValues(profile, shown)
        }
        shell.clearFocus(NUMBER_FIELDS)
        if (layoutChanged()) settingChanged()
        try {
            withContext(NonCancellable) { profiles.save(values) }
            shell.tell(MainScreenMessage.ProfileSaved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            shell.tell(MainScreenMessage.ProfileSaveFailed(e.message))
        }
    }

    private suspend fun load(profile: SettingsProfile) {
        rebuildRequested = isAlive() && shell.hasWorkFile
        loading = true
        val profilePosition = try {
            readAndShow(profile)
        } finally {
            loading = false
        }
        if (rebuildRequested && shell.hasWorkFile) operations.awaitStart(MainStarter.PROFILE)
        val rebuilt = rebuildRequested && shell.hasWorkFile &&
            ProfileLoadRebuild.isNeeded(list.built, layout(), list.positions, list.defaultPosition, profilePosition) &&
            operations.rebuild(profilePosition, MainStarter.PROFILE)
        if (!rebuilt) list.resetPositions(profilePosition)
    }

    private suspend fun readAndShow(profile: SettingsProfile): Int {
        val editorError = try {
            profiles.loadEditor()
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }
        val data = profiles.read(profile)
        takeFields(data)
        scale = ScaleMode.of(data[MainSettings.SCALE], data[MainSettings.FIT])
        val profilePosition = NupGeometry.validPosition(data[MainSettings.POSITION])
        list.cropAllPages = data[MainSettings.CROP]
        password = data[MainSettings.PASSWORD_OUT]
        assign(MainField.NAME, data[MainSettings.FILE_NAME_TEMPLATE])
        val (shownX, shownY) = MainSettings.signaturePosition(landscape)
        data[shownX] = x
        data[shownY] = y
        data[MainSettings.FILE_NAME_TEMPLATE] = name
        settings.locked { it.write(MainSettings.afterProfileLoad(profile, data)) }
        shell.show(TEXT_FIELDS)
        shell.showSwitches()
        editorError?.let { shell.tell(MainScreenMessage.ProfileLoadFailed(it.message)) }
        return profilePosition
    }

    private fun takeFields(values: MainValues) {
        assign(MainField.ROWS, values[MainSettings.ROWS])
        assign(MainField.COLUMNS, values[MainSettings.COLUMNS])
        assign(MainField.MARGIN, values[MainSettings.MARGIN])
        landscape = !values[MainSettings.PORTRAIT]
        frame = values[MainSettings.DRAW_FRAME]
        val (shownX, shownY) = MainSettings.signaturePosition(landscape)
        assign(MainField.X, values[shownX])
        assign(MainField.Y, values[shownY])
    }

    private fun shown(bothOrientations: Boolean): MainValues {
        val values = MainValues()
        values[MainSettings.ROWS] = rows
        values[MainSettings.COLUMNS] = columns
        values[MainSettings.MARGIN] = margin
        values[MainSettings.PORTRAIT] = !landscape
        values[MainSettings.DRAW_FRAME] = frame
        for (isLand in if (bothOrientations) listOf(false, true) else listOf(landscape)) {
            val (xSetting, ySetting) = MainSettings.signaturePosition(isLand)
            values[xSetting] = if (isLand == landscape) x else stored(xSetting)
            values[ySetting] = if (isLand == landscape) y else stored(ySetting)
        }
        values[MainSettings.SCALE] = scale.scale
        values[MainSettings.FIT] = scale.fit
        values[MainSettings.POSITION] = list.defaultPosition
        values[MainSettings.CROP] = list.cropAllPages
        values[MainSettings.PASSWORD_OUT] = password
        values[MainSettings.FILE_NAME_TEMPLATE] = name
        return values
    }

    private fun swapSignaturePosition() {
        val (leftX, leftY) = MainSettings.signaturePosition(!landscape)
        val left = MainValues()
        left[leftX] = x
        left[leftY] = y
        settings.locked { it.write(MainSettings.currentValues(left)) }
        val (shownX, shownY) = MainSettings.signaturePosition(landscape)
        assign(MainField.X, stored(shownX))
        assign(MainField.Y, stored(shownY))
    }

    private fun stored(setting: MainSetting<String>): String {
        val templates = shell.templates
        return settings.locked { MainSettings.readCurrent(it, setting, templates) }
    }

    private fun left(field: MainField, enteredText: String?) {
        if (field !in LAYOUT_FIELDS || !isAlive() || !shell.hasWorkFile) return
        if (!MainFields.changedOnLeave(field, enteredText, text(field))) return
        if (layoutChanged()) rebuild() else if (!operations.isFree) rebuildLater()
    }

    private fun layoutChanged(): Boolean = list.built != layout()

    private fun settingChanged() {
        if (isAlive() && shell.hasWorkFile) rebuild()
    }

    private fun rebuild() {
        if (loading) {
            rebuildRequested = true
            return
        }
        if (!operations.rebuild(null, MainStarter.FIELDS)) rebuildLater()
    }

    private fun rebuildLater() {
        if (rebuildWaiting) return
        rebuildWaiting = true
        scope.launch {
            try {
                while (true) {
                    operations.awaitStart(MainStarter.FIELDS)
                    if (!isProfileBusy) break
                    delay(RETRY_MS.milliseconds)
                }
            } finally {
                rebuildWaiting = false
            }
            if (isAlive() && shell.hasWorkFile && layoutChanged()) rebuild()
        }
    }

    private fun assign(field: MainField, value: String) = put(field, MainFields.set(field, value))

    private fun put(field: MainField, text: String) {
        when (field) {
            MainField.ROWS -> rows = text
            MainField.COLUMNS -> columns = text
            MainField.MARGIN -> margin = text
            MainField.X -> x = text
            MainField.Y -> y = text
            MainField.NAME -> name = text
        }
    }

    private companion object {
        const val RETRY_MS = 500L
        val LAYOUT_FIELDS = listOf(MainField.ROWS, MainField.COLUMNS, MainField.MARGIN)
        val SIGNATURE_FIELDS = listOf(MainField.X, MainField.Y)
        val NUMBER_FIELDS = LAYOUT_FIELDS + SIGNATURE_FIELDS
        val TEXT_FIELDS = MainField.entries.toList()
    }
}
