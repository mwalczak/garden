package com.mwalczak.garden.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDefaults
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

// Used on every screen in place of the ones of Material, so that texts are set as Polish ones are.

private val LONELY = Regex("""(?<![\p{L}\p{N}])([aiouwzAIOUWZ]) (?=\S)""")

/** Ties one-letter words to the next one with a no-break space, so that none is left at the end of a line. */
fun tied(text: String): String = LONELY.replace(text, "$1\u00A0")

/** Only what is drawn is tied: the text itself, also as screen readers get it, stays as it was written. */
@Composable
fun Text(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    style: TextStyle = LocalTextStyle.current,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    val drawn = remember(text) { tied(text) }
    androidx.compose.material3.Text(
        drawn, if (drawn == text) modifier else modifier.semantics { this.text = AnnotatedString(text) }, color, fontSize = fontSize, fontWeight = fontWeight, letterSpacing = letterSpacing,
        textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines, style = style, onTextLayout = onTextLayout,
    )
}

/** Messages at the bottom of the screen. */
@Composable
fun SnackbarHost(state: SnackbarHostState, modifier: Modifier = Modifier) = androidx.compose.material3.SnackbarHost(state, modifier) { shown ->
    Snackbar(
        Modifier.padding(12.dp),
        action = shown.visuals.actionLabel?.let { label ->
            { TextButton(shown::performAction, colors = ButtonDefaults.textButtonColors(contentColor = SnackbarDefaults.actionColor)) { Text(label) } }
        },
    ) { Text(shown.visuals.message) }
}
