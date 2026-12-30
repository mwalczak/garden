package com.mwalczak.garden.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.mwalczak.garden.data.PictureLetter

// Used on every screen in place of the ones of Material, so that texts are set as Polish ones are.

private val LONELY = Regex("""(?<![\p{L}\p{N}])([aiouwzAIOUWZ]) (?=\S)""")

/** Between a number and metres. */
private val MEASURED = Regex("""(?<=\d) (?=m²)""")

/** Ties one-letter words to the next one, and metres to their number, with a no-break space, so that none is left alone in a line. */
fun tied(text: String): String = MEASURED.replace(LONELY.replace(text, "$1\u00A0"), "\u00A0")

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
    val spoken = remember(text) { PictureLetter.spoken(text) }
    if (spoken != text) {
        val content = remember(text) { inline(drawn) }
        return androidx.compose.material3.Text(
            content.first, modifier.semantics { this.text = AnnotatedString(spoken) }, color, fontSize = fontSize, fontWeight = fontWeight, letterSpacing = letterSpacing,
            textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines,
            inlineContent = content.second, onTextLayout = onTextLayout ?: {}, style = style,
        )
    }
    androidx.compose.material3.Text(
        drawn, if (drawn == text) modifier else modifier.semantics { this.text = AnnotatedString(text) }, color, fontSize = fontSize, fontWeight = fontWeight, letterSpacing = letterSpacing,
        textDecoration = textDecoration, textAlign = textAlign, lineHeight = lineHeight, overflow = overflow, softWrap = softWrap, maxLines = maxLines, minLines = minLines, style = style, onTextLayout = onTextLayout,
    )
}

/** A text with its icons as pictures as high as its letters are; emoji stand for those that aren't on the phone any more. */
private fun inline(text: String): Pair<AnnotatedString, Map<String, InlineTextContent>> {
    val pictures = PictureLetter.allIn(text).filter { it.second.picture != null }
    val drawn = buildAnnotatedString {
        var from = 0
        for ((at, one) in pictures) {
            append(PictureLetter.spoken(text.substring(from, at)))
            appendInlineContent(one.letter, one.emoji)
            from = at + one.letter.length
        }
        append(PictureLetter.spoken(text.substring(from)))
    }
    return drawn to pictures.associate { (_, one) ->
        val picture = one.picture!!.asImageBitmap()
        one.letter to InlineTextContent(Placeholder(ICON.em, ICON.em, PlaceholderVerticalAlign.TextCenter)) { Image(picture, null, Modifier.fillMaxSize()) }
    }
}

/** How large an icon is beside letters: a little larger than an emoji, as its lines are finer. */
private const val ICON = 1.3f

/** The picture that stands in a text for an icon, when the text is one. */
@Composable
fun pictureOf(letter: String): ImageBitmap? = remember(letter) { PictureLetter.of(letter)?.picture?.asImageBitmap() }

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
