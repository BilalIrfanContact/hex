package ly.anoma.hex

import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.roundToInt
import ly.anoma.hex.floating.ButtonSize
import ly.anoma.hex.floating.fitMark
import ly.anoma.hex.floating.floatingButtonSize
import ly.anoma.hex.floating.micButton

/** Settings › Labs › Floating mic size: a live preview of the floating mic's button, a slider from a small "A" to a
 * large one (ButtonSize's range) and Reset, which goes back to the default. The size is saved when a drag ends or on
 * Reset; the floating mic takes it the next time it shows. */
@Composable internal fun FloatingMicSizePage() {
    val context = LocalContext.current
    var size by remember { mutableIntStateOf(context.floatingButtonSize) }
    val px = with(LocalDensity.current) { size.dp.roundToPx() }
    val name = stringResource(R.string.floating_mic_size)
    val ink = colorResource(R.color.ink)
    val track = colorResource(R.color.modifier)
    Card {
        // As tall as the largest button, so the slider stays put while the preview grows.
        Box(Modifier.fillMaxWidth().height((ButtonSize.MAX + 32).dp), contentAlignment = Alignment.Center) {
            AndroidView(factory = { micButton(it, px).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO } },
                update = { it.fitMark(px) }, modifier = Modifier.size(size.dp))
        }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            // The two A's only picture small and large; the slider is named for TalkBack.
            Label("A", size = 13, mod = Modifier.clearAndSetSemantics {})
            Slider(value = size.toFloat(),
                onValueChange = { size = ButtonSize.of(it.roundToInt()) },
                onValueChangeFinished = { context.floatingButtonSize = size },
                valueRange = ButtonSize.MIN.toFloat()..ButtonSize.MAX.toFloat(),
                colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = track),
                modifier = Modifier.weight(1f).semantics { contentDescription = name })
            Label("A", size = 22, mod = Modifier.clearAndSetSemantics {})
        }
        Rule()
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(stringResource(R.string.floating_mic_size_note), size = 13, muted = true, lines = Int.MAX_VALUE,
                mod = Modifier.weight(1f))
            Action(stringResource(R.string.floating_mic_size_reset)) {
                size = ButtonSize.DEFAULT
                context.floatingButtonSize = size
            }
        }
    }
}
