package hu.reelee81.reepdf.viewer

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.insert
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import hu.reelee81.reepdf.core.FileNameRules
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainFieldRefusal(val field: MainField, val shown: String)

class MainScreenFields internal constructor(
    private val scope: CoroutineScope,
    private val settings: MainScreenSettings,
    private val profiles: MainScreenProfiles,
    private val shell: MainScreenShell,
    private val operations: MainScreenOperations,
    private val works: MainScreenWorks,
    private val list: MainScreenList,
    private val refuses: () -> Boolean,
    private val refusesFocus: (Boolean) -> Boolean,
    private val isAlive: () -> Boolean
) {
    private val entered = HashMap<MainField, String>()
    private val states = MainField.entries.associateWith { TextFieldState() }
    private val typings = MainField.entries.associateWith { field -> MainFieldTyping(field) { charactersRefused(field, it) } }
    private var inProfile = false
    private var rebuildWaiting = false
    private var restoredLeave: Pair<MainField, String?>? = null
    private var restoredRebuild = false

    var focused: MainField? = null
        private set

    val rows: String
        get() = text(MainField.ROWS)
    val columns: String
        get() = text(MainField.COLUMNS)
    val margin: String
        get() = text(MainField.MARGIN)
    val x: String
        get() = text(MainField.X)
    val y: String
        get() = text(MainField.Y)
    val name: String
        get() = text(MainField.NAME)
    var landscape by mutableStateOf(false)
        private set
    var frame by mutableStateOf(false)
        private set
    var scale by mutableStateOf(ScaleMode.OFF)
        private set
    var password by mutableStateOf(false)
        private set
    var refusal: MainFieldRefusal? by mutableStateOf(null)
        private set

    val hint: String
        get() = MainFields.fileNameHint(rows, columns, shell.templates)

    fun text(field: MainField): String = state(field).text.toString()

    fun selection(field: MainField): TextRange = state(field).selection

    internal fun state(field: MainField): TextFieldState = states.getValue(field)

    internal fun typing(field: MainField): InputTransformation = typings.getValue(field)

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
    }

    fun languageChanged() {
        val shown = localized(name)
        if (shown != name) assign(MainField.NAME, shown)
    }

    fun storeCurrent() {
        val shown = shown(bothOrientations = false)
        settings.locked { it.write(MainSettings.currentValues(shown)) }
    }

    fun onFocus(field: MainField, focused: Boolean, pressed: Boolean = false) {
        if (focused) {
            entered[field] = text(field)
            if (refusesFocus(pressed)) {
                shell.clearFocus(listOf(field))
                return
            }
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
            entered = leave?.second,
            rebuilds = rebuildWaiting || restoredRebuild
        )
    }

    fun restoreSaved(saved: MainSavedFields) {
        assign(MainField.ROWS, saved.rows)
        assign(MainField.COLUMNS, saved.columns)
        assign(MainField.MARGIN, saved.margin)
        assign(MainField.X, saved.x)
        assign(MainField.Y, saved.y)
        assign(MainField.NAME, localized(saved.name))
        landscape = saved.landscape
        frame = saved.frame
        scale = saved.scale
        password = saved.password
        restoredLeave = saved.focus?.takeIf { it in LAYOUT_FIELDS }?.let { it to saved.entered }
        restoredRebuild = saved.rebuilds
    }

    fun leaveRestored() {
        if (!isAlive()) return
        val leave = restoredLeave
        val rebuilds = restoredRebuild
        restoredLeave = null
        restoredRebuild = false
        leave?.let { (field, enteredText) -> left(field, enteredText) }
        if (rebuilds && shell.hasWorkFile && layoutChanged()) rebuild()
    }

    fun onLandscape(checked: Boolean) {
        if (checked == landscape || refuses()) return
        landscape = checked
        swapSignaturePosition()
        settingChanged()
    }

    fun onFrame(checked: Boolean) {
        if (checked == frame || refuses()) return
        frame = checked
        settingChanged()
    }

    fun onScale(mode: ScaleMode) {
        if (mode == scale || refuses()) return
        scale = mode
        settingChanged()
    }

    fun onPassword(checked: Boolean) {
        if (checked == password || refuses()) return
        password = checked
    }

    fun done(field: MainField) = shell.clearFocus(listOf(field))

    fun insertIntoName(text: String) {
        state(MainField.NAME).edit {
            val at = selection.start.coerceIn(0, length)
            insert(at, text)
            selection = TextRange(at + text.length)
        }
    }

    fun refusalShown(shown: MainFieldRefusal) {
        if (refusal === shown) refusal = null
    }

    fun chooseFile() {
        if (!refuses()) shell.chooseFile()
    }

    fun saveProfile(profile: SettingsProfile) {
        works.start(MainWorkKind.PROFILE_SAVE) { work -> profileStep { save(profile, work) } }
    }

    fun loadProfile(profile: SettingsProfile) {
        works.start(MainWorkKind.PROFILE_LOAD) { work -> loadProfile(profile, work) }
    }

    suspend fun loadProfile(profile: SettingsProfile, work: MainWork) = profileStep { load(profile, work) }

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
    }

    private suspend fun <T> profileStep(step: suspend () -> T): T {
        val outer = inProfile
        inProfile = true
        try {
            return step()
        } finally {
            inProfile = outer
        }
    }

    private suspend fun save(profile: SettingsProfile, work: MainWork) {
        val shown = shown(bothOrientations = true)
        val templates = shell.templates
        val values = settings.locked { store ->
            val stored = MainSettings.readCurrent(store, templates)
            store.write(MainSettings.currentValues(shown))
            shown.take(stored, MainSettings.SIGNATURE_DIALOG)
            MainSettings.profileValues(profile, shown)
        }
        shell.clearFocus(NUMBER_FIELDS)
        try {
            withContext(NonCancellable) { profiles.save(values) }
            shell.tell(MainScreenMessage.ProfileSaved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            shell.tell(MainScreenMessage.ProfileSaveFailed(e.message))
        }
        if (isAlive() && shell.hasWorkFile && layoutChanged()) rebuildAfter(work, null)
    }

    private suspend fun load(profile: SettingsProfile, work: MainWork) {
        val rebuilds = isAlive() && shell.hasWorkFile
        val profilePosition = readAndShow(profile)
        if (rebuilds && shell.hasWorkFile) work.awaitStart(MainStarter.FIELDS)
        val rebuilt = rebuilds && shell.hasWorkFile &&
            ProfileLoadRebuild.isNeeded(list.built, layout(), list.positions, list.defaultPosition, profilePosition) &&
            rebuildNow(work, profilePosition)
        if (!rebuilt) list.resetPositions(profilePosition)
    }

    private suspend fun rebuildAfter(work: MainWork, profilePosition: Int?) {
        work.awaitStart(MainStarter.FIELDS)
        rebuildNow(work, profilePosition)
    }

    private fun rebuildNow(work: MainWork, profilePosition: Int?): Boolean {
        var started = false
        work.proceed { started = operations.rebuild(profilePosition, MainStarter.FIELDS) }
        return started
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
        assign(MainField.NAME, localized(data[MainSettings.FILE_NAME_TEMPLATE]))
        val (shownX, shownY) = MainSettings.signaturePosition(landscape)
        data[shownX] = x
        data[shownY] = y
        data[MainSettings.FILE_NAME_TEMPLATE] = name
        settings.locked { it.write(MainSettings.afterProfileLoad(profile, data)) }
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
        if (inProfile) return
        if (!operations.rebuild(null, MainStarter.FIELDS)) rebuildLater()
    }

    private fun rebuildLater() {
        if (rebuildWaiting) return
        rebuildWaiting = true
        scope.launch {
            try {
                operations.awaitStart(MainStarter.FIELDS)
            } finally {
                rebuildWaiting = false
            }
            if (isAlive() && shell.hasWorkFile && layoutChanged()) rebuild()
        }
    }

    private fun charactersRefused(field: MainField, chars: String) {
        refusal = MainFieldRefusal(field, FileNameRules.shown(chars))
    }

    private fun localized(template: String): String = MainSettings.localizedTemplate(template, shell.languages, shell.templates)

    private fun assign(field: MainField, value: String) {
        val shown = MainFields.set(field, value)
        state(field).edit {
            replace(0, length, shown)
            selection = TextRange(0)
        }
    }

    private companion object {
        val LAYOUT_FIELDS = listOf(MainField.ROWS, MainField.COLUMNS, MainField.MARGIN)
        val NUMBER_FIELDS = LAYOUT_FIELDS + listOf(MainField.X, MainField.Y)
    }
}
