package com.tml.pockethoster.ui.components

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp

/**
 * Smallest size a [FitText] may shrink to, as a share of its normal size.
 * Below this the text would be hard to read, so it is cut with "…" instead.
 */
private const val FIT_TEXT_MIN_SCALE = 0.65f

/** Absolute floor for [FitText], whatever the normal size is. */
private const val FIT_TEXT_MIN_SP = 9f

/** How finely [FitText] steps the size down while looking for a size that fits. */
private const val FIT_TEXT_STEP_SP = 0.5f

/**
 * The shrink range for a label whose normal size is [fontSize] (or the style's size).
 * Returns null when the size is not in sp (or is already at the floor), so the text keeps its size.
 */
@Composable
private fun rememberFitAutoSize(fontSize: TextUnit, style: TextStyle): TextAutoSize? {
    val normal = if (fontSize.isSpecified) fontSize else style.fontSize
    return remember(normal) {
        if (!normal.isSp) {
            null
        } else {
            val max = normal.value
            val min = maxOf(max * FIT_TEXT_MIN_SCALE, FIT_TEXT_MIN_SP)
            if (min >= max) {
                null
            } else {
                TextAutoSize.StepBased(
                    minFontSize = min.sp,
                    maxFontSize = max.sp,
                    stepSize = FIT_TEXT_STEP_SP.sp,
                )
            }
        }
    }
}

/**
 * A drop-in for Material 3 [Text] for labels that must stay on their line(s): buttons, tabs, chips,
 * card titles, list rows, field labels and placeholders. Instead of cutting the text with "…",
 * it shrinks the font (down to 65% of its normal size, never below 9 sp) until the text fits.
 * Only text that still does not fit at that smallest size is cut with [overflow].
 *
 * Takes the same parameters as [Text], except that it defaults to one line with an ellipsis.
 */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    softWrap: Boolean = true,
    maxLines: Int = 1,
    minLines: Int = 1,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    style: TextStyle = LocalTextStyle.current,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        autoSize = rememberFitAutoSize(fontSize, style),
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = onTextLayout,
        style = style,
    )
}

/** [FitText] for styled text; see the [String] version. */
@Composable
fun FitText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    softWrap: Boolean = true,
    maxLines: Int = 1,
    minLines: Int = 1,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    onTextLayout: (TextLayoutResult) -> Unit = {},
    style: TextStyle = LocalTextStyle.current,
) {
    Text(
        text = text,
        modifier = modifier,
        color = color,
        autoSize = rememberFitAutoSize(fontSize, style),
        fontSize = fontSize,
        fontStyle = fontStyle,
        fontWeight = fontWeight,
        fontFamily = fontFamily,
        letterSpacing = letterSpacing,
        textDecoration = textDecoration,
        textAlign = textAlign,
        lineHeight = lineHeight,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        inlineContent = inlineContent,
        onTextLayout = onTextLayout,
        style = style,
    )
}
