package com.crowleysimon.rss.ui.components

import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.icons.FamilyIcons
import com.crowleysimon.family.ui.theme.FamilyTheme

import android.content.Context

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleListItem
import org.jsoup.Jsoup
import java.time.Duration

@Composable
fun ArticleRow(
    item: ArticleListItem,
    focused: Boolean,
    now: Long,
    onClick: () -> Unit,
) {
    val colors = FamilyTheme.colors
    FocusableRow(focused = focused, onClick = onClick) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.feedTitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (focused) colors.textSecondaryFocused else colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.article.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val snippet = remember(item.article.feedHtml) {
                    item.article.feedHtml?.let(::plainSnippet)
                }
                if (!snippet.isNullOrBlank()) {
                    Text(
                        text = snippet,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (focused) colors.textSecondaryFocused else colors.textSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = relativeTime(
                        context = LocalContext.current,
                        epochMillis = item.article.publishedAt ?: item.article.firstSeenAt,
                        now = now,
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.textSecondary,
                )
                if (!item.article.read) {
                    val unreadLabel = stringResource(R.string.cd_unread)
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.accent)
                            .testTag("unread-dot")
                            .semantics { contentDescription = unreadLabel },
                    )
                }
                if (item.article.starred) {
                    Icon(
                        imageVector = FamilyIcons.Star,
                        contentDescription = stringResource(R.string.cd_starred),
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier
                            .size(14.dp)
                            .testTag("starred-badge"),
                    )
                }
            }
        }
    }
}

private val urlBoilerplate = Regex(
    """\b(?:Article|Comments)\s+URL\s*:\s*\S+""",
    RegexOption.IGNORE_CASE,
)
private val bareUrl = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
private val whitespace = Regex("""\s+""")

private fun plainSnippet(html: String): String {
    val text = Jsoup.parse(html).text()
        .replace(urlBoilerplate, " ")
        .replace(whitespace, " ")
        .trim()
    return text.takeUnless { it.isEmpty() || bareUrl.replace(it, "").isBlank() }.orEmpty()
}

/**
 * Compact relative time for a dense list. The strings are resources so they can
 * be translated, but the format stays short: "5m" rather than "5 min ago",
 * because a row has little width to spend.
 */
internal fun relativeTime(context: Context, epochMillis: Long, now: Long): String {
    val duration = Duration.ofMillis((now - epochMillis).coerceAtLeast(0))
    return when {
        duration.toMinutes() < 1 -> context.getString(R.string.time_now)
        duration.toHours() < 1 -> context.getString(R.string.time_minutes_short, duration.toMinutes())
        duration.toDays() < 1 -> context.getString(R.string.time_hours_short, duration.toHours())
        duration.toDays() < 7 -> context.getString(R.string.time_days_short, duration.toDays())
        else -> context.getString(R.string.time_weeks_short, duration.toDays() / 7)
    }
}
