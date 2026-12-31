package com.crowleysimon.rss.ui.screens.articleactions

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.crowleysimon.rss.R
import com.crowleysimon.rss.reader.ArticleLink
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.EmptyState
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.components.SoftkeyBar
import com.crowleysimon.family.ui.icons.FamilyIcons
import com.crowleysimon.rss.ui.screens.reader.ReaderViewModel

@Composable
fun LinksScreen(
    articleId: String,
    onBack: () -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val links by viewModel.links.collectAsStateWithLifecycle()

    LaunchedEffect(articleId) { viewModel.observe(articleId) }

    var selected by rememberSaveable(links.size) { mutableIntStateOf(0) }

    val openLink = { link: ArticleLink ->
        context.startActivity(Intent(Intent.ACTION_VIEW, link.url.toUri()))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.title_links),
            subtitle = pluralStringResource(R.plurals.links_found, links.size, links.size),
        )
        if (links.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.links_empty),
                icon = FamilyIcons.Globe,
                modifier = Modifier.weight(1f),
            )
        } else {
            DpadList(
                items = links,
                keyOf = { it.url },
                selectedIndex = selected,
                onSelectedIndexChange = { selected = it },
                onConfirm = openLink,
                modifier = Modifier.weight(1f),
            ) { link, focused ->
                FocusableRow(
                    focused = focused,
                    onClick = { openLink(link) },
                ) {
                    Text(
                        text = link.text,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = link.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        SoftkeyBar()
    }
}
