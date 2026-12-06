package com.crowleysimon.rss.ui.screens.preview

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.input.numberedSemantics
import com.crowleysimon.family.ui.input.shortcutNumberFor
import com.crowleysimon.rss.R
import com.crowleysimon.rss.network.FeedUrl
import com.crowleysimon.rss.settings.NotificationPermissionPolicy
import com.crowleysimon.rss.ui.nav.FeedPreviewArgs
import com.crowleysimon.rss.ui.screens.settings.SettingsViewModel

private data class PreviewAction(
    val key: String,
    val label: String,
    val action: () -> Unit,
)

@Composable
fun FeedPreviewScreen(
    args: FeedPreviewArgs,
    onSubscribed: () -> Unit,
    onOpenFeed: (String) -> Unit,
    viewModel: FeedPreviewViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val feedUrl by viewModel.feedUrl.collectAsStateWithLifecycle()
    val title by viewModel.title.collectAsStateWithLifecycle()
    val description by viewModel.description.collectAsStateWithLifecycle()
    val siteUrl by viewModel.siteUrl.collectAsStateWithLifecycle()
    val iconUrl by viewModel.iconUrl.collectAsStateWithLifecycle()
    val articleCount by viewModel.articleCount.collectAsStateWithLifecycle()
    val subscribers by viewModel.subscribers.collectAsStateWithLifecycle()
    val loading by viewModel.loading.collectAsStateWithLifecycle()
    val unreachable by viewModel.unreachable.collectAsStateWithLifecycle()
    val existingFeedId by viewModel.existingFeedId.collectAsStateWithLifecycle()
    val notificationsPrompted by settingsViewModel.notificationsPrompted.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(args) { viewModel.load(args) }

    var awaitingPermission by rememberSaveable { mutableStateOf(false) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        settingsViewModel.setNotificationsEnabled(granted)
        if (awaitingPermission) {
            awaitingPermission = false
            onSubscribed()
        }
    }

    val requestNotificationPermission = {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (NotificationPermissionPolicy.shouldRequestOnSubscribe(granted, notificationsPrompted)) {
            settingsViewModel.markNotificationsPrompted()
            awaitingPermission = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            onSubscribed()
        }
    }

    val shareFeedLabel = stringResource(R.string.preview_share_feed)
    val actions = listOf(
        PreviewAction(
            key = "subscribe",
            label = stringResource(
                if (existingFeedId != null) R.string.preview_open_feed else R.string.preview_subscribe,
            ),
            action = {
                val existing = existingFeedId
                if (existing != null) {
                    onOpenFeed(existing)
                } else {
                    viewModel.subscribe { feedId, alreadySubscribed ->
                        if (alreadySubscribed) {
                            onOpenFeed(feedId)
                        } else {
                            requestNotificationPermission()
                        }
                    }
                }
            },
        ),
        PreviewAction(
            key = "website",
            label = stringResource(R.string.preview_open_website),
            action = { context.startActivity(Intent(Intent.ACTION_VIEW, (siteUrl ?: feedUrl).toUri())) },
        ),
        PreviewAction(
            key = "share",
            label = shareFeedLabel,
            action = {
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, feedUrl)
                }
                context.startActivity(Intent.createChooser(share, shareFeedLabel))
            },
        ),
    )
    val indexed = actions.mapIndexed { index, action -> index to action }
    val displayTitle = title?.takeIf { it.isNotBlank() } ?: feedUrl

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.title_feed_preview),
            subtitle = if (loading) stringResource(R.string.preview_loading) else null,
        )
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FeedIcon(url = iconUrl, title = displayTitle.trim())
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(
                    text = displayTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                FeedUrl.displayHost(siteUrl ?: feedUrl)?.let { host ->
                    Text(
                        text = host,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                val metadata = buildList {
                    articleCount?.let { count ->
                        add(pluralStringResource(R.plurals.preview_article_count, count, count))
                    }
                    subscribers?.let { count ->
                        add(stringResource(R.string.addfeed_readers, formatCompactCount(count)))
                    }
                }
                if (metadata.isNotEmpty()) {
                    Text(
                        text = if (metadata.size > 1) {
                            stringResource(R.string.addfeed_subtitle_pair, metadata[0], metadata[1])
                        } else {
                            metadata[0]
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        description?.let { html ->
            Text(
                text = runCatching { AnnotatedString.fromHtml(html).text }.getOrElse { html },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        if (unreachable) {
            Text(
                text = stringResource(R.string.preview_unreachable),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        DpadList(
            items = indexed,
            keyOf = { (_, action) -> action.key },
            selectedIndex = selected,
            onSelectedIndexChange = { selected = it },
            onConfirm = { (_, action) -> action.action() },
            numberedItems = indexed.size.coerceAtMost(9),
            modifier = Modifier.weight(1f),
        ) { (index, item), focused ->
            FocusableRow(
                focused = focused,
                onClick = item.action,
                shortcutNumber = shortcutNumberFor(index),
                hideShortcutSemantics = true,
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (item.key == "subscribe") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.numberedSemantics(index, item.label),
                )
            }
        }
        HintBar(hints = emptyList())
    }
}

@Composable
private fun FeedIcon(url: String?, title: String) {
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (url == null || failed) {
            Text(
                text = title.take(1).uppercase(),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        if (url != null && !failed) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onState = { failed = it is AsyncImagePainter.State.Error },
            )
        }
    }
}
