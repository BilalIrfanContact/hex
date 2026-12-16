package ly.anoma.hex

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import ly.anoma.hex.speech.ModelStore
import ly.anoma.hex.speech.SpeechPreferences

/** Labs › Hinglish dictation and, while it is on, its download row, as Faster English dictation's: the download starts
 * on a tap, waits for Wi-Fi on a network that charges for data unless the person taps Use mobile data, and Delete
 * download turns the lab off. Off stops a download under way and drops its partial file; a finished one stays until
 * Delete download. Nothing is loaded or downloaded while it is off. */
@Composable internal fun HinglishRows(on: Boolean, model: ModelStore.State, speech: SpeechPreferences) {
    val context = LocalContext.current
    val store = ModelStore.hinglish
    val size = store.megabytes
    Toggle(stringResource(R.string.hinglish), stringResource(R.string.hinglish_detail, size), on, noteLines = Int.MAX_VALUE) {
        speech.hinglish = it
        if (!it && model != ModelStore.State.Ready) store.delete(context)
    }
    Rule()
    // Its licence asks for this line where the model is offered.
    Entry(stringResource(R.string.hinglish_credit), titleLines = 2)
    if (!on) return
    Rule()
    when (model) {
        ModelStore.State.Available -> Entry(stringResource(R.string.fast_english_download, size), value = "",
            action = { store.download(context) })
        ModelStore.State.WaitingForWifi -> Entry(stringResource(R.string.fast_english_waiting_wifi, size),
            value = stringResource(R.string.model_use_mobile_data), action = { store.useMobileData(context) }, titleLines = 2)
        is ModelStore.State.Loading -> Entry(stringResource(R.string.fast_english_loading, size, model.percent))
        is ModelStore.State.Retry -> Entry(stringResource(fastEnglishProblem(model.problem)),
            value = stringResource(R.string.model_try_again), action = { store.download(context) })
        ModelStore.State.Ready -> Entry(stringResource(R.string.fast_english_ready, size),
            value = stringResource(R.string.fast_english_delete), action = { store.delete(context); speech.hinglish = false })
    }
}
