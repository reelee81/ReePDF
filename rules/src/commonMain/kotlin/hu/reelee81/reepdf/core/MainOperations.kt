package hu.reelee81.reepdf.core

enum class MainFailure {
    CROP,
    ROTATION,
    POSITION,
    LAYOUT,
    DELETE_GROUP,
    DELETE_SELECTED,
    EMPTY_PAGE,
    REORDER,
    IMPORT,
    VIEWER_EDIT,
    SIGN,
    GENERATE,
    SHARE,
    OPEN
}

enum class MainProgressText {
    CROP,
    ROTATION,
    POSITION,
    PAGE_LAYOUT,
    DELETE,
    EMPTY_PAGE,
    REORDER,
    OPENING,
    SIGNING,
    PRINT,
    SHARE,
    PDF_READING,
    SAVE
}

enum class MainDialog {
    SIGNATURE_CHOOSER,
    PASSWORD,
    TIMESTAMP,
    BATTERY_OPTIMIZATION,
    NOTIFICATIONS,
    ABOUT,
    POSITION,
    MAX_COORDINATES,
    IMPORT_WARNINGS,
    EXIT_APP,
    MENU
}

sealed interface MainBack {
    data object Ignore : MainBack
    data object Deselect : MainBack
    data class Close(val dialog: MainDialog) : MainBack
    data object Exit : MainBack
}

enum class MainEnding(val handsOver: Boolean) {
    OUTPUT(false),
    EMPTY(false),
    CLEARED(false),
    APPLIED(true),
    FAILED(false),
    FAILED_RESTORE(false),
    RESTORE(true),
    DISCARDED(false)
}

class MainBusy(
    val operationShown: Boolean,
    val updateShown: Boolean,
    val blocked: Boolean,
    val reloading: Boolean,
    val held: Boolean,
    val working: Boolean,
    val away: Boolean,
    val operation: PdfOperationState
) {
    val takesIncoming: Boolean
        get() = !(operationShown || updateShown || reloading || held || working || away || PdfOperationScreen.isPending(operation))

    val isFree: Boolean
        get() = operation is PdfOperationState.Idle && !blocked && !away

    val startsWork: Boolean
        get() = isFree && !held && !working

    val holdsFinger: Boolean
        get() = isFree && !working

    fun startsOperation(releasesHold: Boolean, continuesWork: Boolean): Boolean =
        isFree && (releasesHold || !held) && (continuesWork || !working)
}

object MainOperations {
    const val PROGRESS_NONE = -2
    const val PROGRESS_INDETERMINATE = -1

    fun progressText(kind: PdfOperationKind): MainProgressText = when (kind) {
        PdfOperationKind.CROP -> MainProgressText.CROP
        PdfOperationKind.ROTATION -> MainProgressText.ROTATION
        PdfOperationKind.POSITION -> MainProgressText.POSITION
        PdfOperationKind.LAYOUT, PdfOperationKind.VIEWER_EDIT -> MainProgressText.PAGE_LAYOUT
        PdfOperationKind.DELETE_GROUP, PdfOperationKind.DELETE_SELECTED -> MainProgressText.DELETE
        PdfOperationKind.EMPTY_PAGE -> MainProgressText.EMPTY_PAGE
        PdfOperationKind.REORDER -> MainProgressText.REORDER
        PdfOperationKind.IMPORT -> MainProgressText.OPENING
        PdfOperationKind.SIGN -> MainProgressText.SIGNING
        PdfOperationKind.PRINT -> MainProgressText.PRINT
        PdfOperationKind.SEND -> MainProgressText.SHARE
        PdfOperationKind.OPEN -> MainProgressText.PDF_READING
        PdfOperationKind.SAVE_EXPORT, PdfOperationKind.SAVE_WRITE -> MainProgressText.SAVE
    }

    fun isOutput(kind: PdfOperationKind?): Boolean =
        kind == PdfOperationKind.PRINT || kind == PdfOperationKind.SEND || kind == PdfOperationKind.OPEN ||
            kind == PdfOperationKind.SAVE_EXPORT || kind == PdfOperationKind.SAVE_WRITE

    fun rewritesSource(kind: PdfOperationKind?): Boolean =
        kind == PdfOperationKind.DELETE_GROUP || kind == PdfOperationKind.DELETE_SELECTED ||
            kind == PdfOperationKind.EMPTY_PAGE || kind == PdfOperationKind.REORDER || kind == PdfOperationKind.SIGN

    fun failure(kind: PdfOperationKind?): MainFailure = when (kind) {
        PdfOperationKind.ROTATION -> MainFailure.ROTATION
        PdfOperationKind.POSITION -> MainFailure.POSITION
        PdfOperationKind.LAYOUT -> MainFailure.LAYOUT
        PdfOperationKind.DELETE_GROUP -> MainFailure.DELETE_GROUP
        PdfOperationKind.DELETE_SELECTED -> MainFailure.DELETE_SELECTED
        PdfOperationKind.EMPTY_PAGE -> MainFailure.EMPTY_PAGE
        PdfOperationKind.REORDER -> MainFailure.REORDER
        PdfOperationKind.IMPORT -> MainFailure.IMPORT
        PdfOperationKind.VIEWER_EDIT -> MainFailure.VIEWER_EDIT
        PdfOperationKind.SIGN -> MainFailure.SIGN
        PdfOperationKind.PRINT -> MainFailure.GENERATE
        PdfOperationKind.SEND -> MainFailure.SHARE
        PdfOperationKind.OPEN -> MainFailure.OPEN
        PdfOperationKind.SAVE_EXPORT, PdfOperationKind.SAVE_WRITE -> MainFailure.GENERATE
        PdfOperationKind.CROP, null -> MainFailure.CROP
    }

    fun keepsSelection(kind: PdfOperationKind?): Boolean =
        kind != PdfOperationKind.DELETE_SELECTED && kind != PdfOperationKind.SIGN

    fun asksForPageWhenEmpty(kind: PdfOperationKind?): Boolean = kind == PdfOperationKind.EMPTY_PAGE

    fun ending(step: PdfOperationScreen.Step.Ended, kind: PdfOperationKind?, changed: Boolean, cleared: Boolean): MainEnding =
        when (step) {
            is PdfOperationScreen.Step.Finish -> when {
                isOutput(kind) -> MainEnding.OUTPUT
                !changed -> MainEnding.EMPTY
                cleared -> MainEnding.CLEARED
                else -> MainEnding.APPLIED
            }
            is PdfOperationScreen.Step.Fail -> if (rewritesSource(kind)) MainEnding.FAILED_RESTORE else MainEnding.FAILED
            is PdfOperationScreen.Step.Restore -> MainEnding.RESTORE
            is PdfOperationScreen.Step.Discarded -> MainEnding.DISCARDED
        }

    fun back(openTopFirst: List<MainDialog>, progressShown: Boolean, working: Boolean, held: Boolean, selected: Boolean): MainBack {
        val dialog = openTopFirst.firstOrNull()
        return when {
            selected -> MainBack.Deselect
            progressShown || held -> MainBack.Ignore
            dialog != null -> MainBack.Close(dialog)
            working -> MainBack.Ignore
            else -> MainBack.Exit
        }
    }

    fun asksBeforeExit(pages: Int, reloading: Boolean): Boolean = pages > 0 || reloading

    fun progressPercent(
        operationOwned: Boolean,
        operationPercent: Int?,
        thumbnailPercent: Int?,
        trackerPercent: () -> Int?,
        pageSizesShare: Int?
    ): Int? =
        if (operationOwned) operationPercent
        else thumbnailPercent ?: ProgressMath.screenPercent(trackerPercent(), pageSizesShare)

    fun notifiesScreenProgress(operationOwned: Boolean, handedOver: Boolean, holding: Boolean): Boolean =
        !operationOwned && (!handedOver || holding)
}
