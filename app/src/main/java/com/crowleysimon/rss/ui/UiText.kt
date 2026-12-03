package com.crowleysimon.rss.ui

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/**
 * A user-facing message named by a string resource rather than formatted in place.
 *
 * A ViewModel has no `Context`, so it cannot call `stringResource`, and the fix is not
 * to hand it one: the copy belongs in `strings.xml` so it can be translated, and the
 * Composable is the only place that can resolve it. So the ViewModel emits *which*
 * message and the Composable renders it.
 *
 * This is what lets the status text on More, Add feed, Feeds, the reader and Settings
 * reach the resource table at all. Before it, every one of those messages was a Kotlin
 * literal that a non-English locale showed in English.
 *
 * A count goes in [Count], never in [Label] with a `%d`: the rule is a plural where a
 * count appears, and one is also the only form that can be translated -- languages
 * pluralise on rules English does not have.
 */
sealed interface UiText {
    /** [Label] for a fixed string, [Count] for a plural. */
    val resId: Int

    /** The resource's format arguments; see [Label]. */
    val args: List<Any>

    /**
     * Whether the screen should render this in its error colour.
     *
     * The ViewModel sets it, because it is the only layer that knows whether the action
     * failed. The screen used to infer it by sniffing the English text
     * (`startsWith("Could not")`), which is a check that silently stops working the
     * moment the copy is translated -- the message would render in the neutral colour.
     */
    val isError: Boolean

    /**
     * [args] are the resource's format arguments. A nested [UiText] is resolved first,
     * which is what lets a summary be built from two plurals -- "3 imported, 1 skipped"
     * is two counts, and each has to pick its own plural form.
     */
    data class Label(
        @StringRes override val resId: Int,
        override val args: List<Any> = emptyList(),
        override val isError: Boolean = false,
    ) : UiText

    data class Count(
        @PluralsRes override val resId: Int,
        val quantity: Int,
        override val args: List<Any> = emptyList(),
        override val isError: Boolean = false,
    ) : UiText
}

/**
 * Resolves the message against the current configuration's locale.
 *
 * Composable-only, which is the point: resolution needs resources, and only a
 * Composable can reach them.
 */
@Composable
fun UiText.resolve(): String = when (this) {
    is UiText.Label -> stringResource(resId, *resolvedArgs())
    is UiText.Count -> pluralStringResource(resId, quantity, *resolvedArgs())
}

/**
 * A nested [UiText] argument is a count the summary is built from, so it is resolved
 * before it is substituted -- otherwise a summary would print the resource id's
 * toString instead of "3 imported".
 */
@Composable
private fun UiText.resolvedArgs(): Array<Any> = args.map {
    if (it is UiText) it.resolve() else it
}.toTypedArray()
