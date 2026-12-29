@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.chan24.android.presentation

import app.chan24.android.data.SecurePrefs
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowUp

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.content.Intent
import android.net.Uri
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.draw.blur
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import app.chan24.android.domain.ThreadPost
import app.chan24.android.domain.MediaKind
import app.chan24.android.data.MediaRepository
import app.chan24.android.data.ContentFilterStore
import app.chan24.android.data.ContentFilterEvaluator
import app.chan24.android.data.ThreadLibraryStore
import app.chan24.android.data.ThreadCollectionsStore
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat

@androidx.media3.common.util.UnstableApi
@Composable
internal fun PostCard(
    post: ThreadPost,
    boardId: String,
    threadNumber: Int,
    allowCopyLink: Boolean,
    onReply: () -> Unit,
    onReplyWithQuote: () -> Unit,
    mediaRepository: MediaRepository,
    mediaIndicesByPost: Map<Int, Map<String, Int>>,
    isOwnPost: Boolean,
    isReplyToOwnPost: Boolean,
    filtered: Boolean,
    onAllowPost: () -> Unit,
    hideMediaInFeed: Boolean,
    expandMedia: Boolean,
    showMediaExt: Boolean,
    showMediaSize: Boolean,
    videoInline: Boolean,
    readingDensity: Int,
    replyCount: Int,
    onReplies: () -> Unit,
    onNavigateToPost: (Int) -> Unit,
    onOpenMedia: (Int) -> Unit,
    onSaveMedia: (app.chan24.android.domain.MediaAttachment, Int) -> Unit,
    onSaveMediaToGallery: (app.chan24.android.domain.MediaAttachment, Int) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val metrics = LocalReaderMetrics.current
    val clipboard = LocalClipboardManager.current
    val postContext = androidx.compose.ui.platform.LocalContext.current
    var postMenuExpanded by remember(post.number) { mutableStateOf(false) }
    val postLink = remember(boardId, threadNumber, post.number) {
        PostWebLinkBuilder.url(boardId, threadNumber, post.number)
    }
    var spoilersRevealed by remember(post.number) { mutableStateOf(false) }
    val hasSpoilers = remember(post.html) {
        post.html.contains("spoiler", ignoreCase = true)
    }
    val currentNavigate = rememberUpdatedState(onNavigateToPost)
    val richText by produceState(
        AnnotatedString(post.plainText),
        post.html,
        post.plainText,
        spoilersRevealed,
        colors
    ) {
        val navigate = currentNavigate
        val html = post.html.ifBlank { post.plainText }
        val quoteColor = colors.tertiary
        val linkColor = colors.primary
        val normalColor = colors.onSurface
        val spoilerBackground = colors.onSurface.copy(alpha = 0.12f).compositeOver(colors.surface)
        value = withContext(kotlinx.coroutines.Dispatchers.Default) {
            ThreadMarkupParser.parse(
                html,
                quoteColor = quoteColor,
                linkColor = linkColor,
                normalColor = normalColor,
                spoilerBackground = spoilerBackground,
                revealSpoilers = spoilersRevealed,
                onReplyLink = { number -> navigate.value(number) }
            )
        }
    }

    // References already present in the server HTML are rendered as part of the post body.
    // Show only references omitted from HTML, and place them before attachments/body.
    val visibleReferences = remember(post.references, richText.text) {
        RenderedPostReferences.missing(post.references, richText.text)
    }

    val mediaIndexByPath = mediaIndicesByPost[post.number].orEmpty()

    val readerStyle = LocalReaderStyle.current
    val postPalette = LocalReaderPostPalette.current
    val classicStyle = readerStyle == ReaderStyle.DVACH || readerStyle == ReaderStyle.FOUR_CHAN
    val densityDelta = when (readingDensity) { 0 -> -2; 2 -> 3; else -> 0 }
    val cardPadding = if (readerStyle == ReaderStyle.MODERN) {
        when (readingDensity) { 0 -> 7; 2 -> 14; else -> 10 }
    } else maxOf(5, metrics.cardPadding + densityDelta)
    val elementSpacing = if (readerStyle == ReaderStyle.MODERN) {
        when (readingDensity) { 0 -> 5; 2 -> 12; else -> 8 }
    } else maxOf(3, metrics.postElementSpacing + densityDelta)
    val cardColor = when {
        readerStyle == ReaderStyle.MODERN -> colors.surface
        classicStyle -> postPalette.opSurface
        post.isOriginalPost -> postPalette.opSurface
        else -> postPalette.replySurface
    }
    val cardShape = when {
        classicStyle -> androidx.compose.ui.graphics.RectangleShape
        readerStyle == ReaderStyle.MODERN -> androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
        else -> MaterialTheme.shapes.medium
    }

    Surface(
        modifier = Modifier.fillMaxWidth().drawWithContent {
            drawContent()
            drawLine(
                color = postPalette.separator,
                start = androidx.compose.ui.geometry.Offset(0f, size.height),
                end = androidx.compose.ui.geometry.Offset(size.width, size.height),
                strokeWidth = 1.dp.toPx()
            )
        },
        shape = cardShape,
        color = cardColor,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp
    ) {
        Column(
            Modifier.padding(cardPadding.dp),
            verticalArrangement = Arrangement.spacedBy(elementSpacing.dp)
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        val badgeStyle = MaterialTheme.typography.labelMedium.copy(fontSize = metrics.metadataFontSize.sp, fontFamily = metrics.fontFamily, fontWeight = FontWeight.Bold)
                        Text("№ ${post.number}", style = badgeStyle.copy(fontWeight = FontWeight.Normal), color = colors.onSurfaceVariant)
                        if (post.isOriginalPost) Text("# OP", style = badgeStyle, color = colors.tertiary)
                        if (isOwnPost) Text("# Вы", style = badgeStyle, color = colors.primary)
                        if (isReplyToOwnPost) Text("→ вам", style = badgeStyle, color = colors.secondary)
                    }
                }
                if (readingDensity != 0) Text(
                    formatPostDate(post, metrics.relativeTime, metrics.dateUS),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = metrics.metadataFontSize.sp,
                        fontFamily = metrics.fontFamily
                    ),
                    color = colors.onSurfaceVariant
                )
                Box {
                    IconButton(onClick = { postMenuExpanded = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "Действия с постом")
                    }
                    ModernDropdownMenu(expanded = postMenuExpanded, onDismissRequest = { postMenuExpanded = false }) {
                        ModernDropdownMenuItem(text = { Text("Ответить") }, onClick = {
                            postMenuExpanded = false
                            onReply()
                        })
                        ModernDropdownMenuItem(text = { Text("Ответить с цитатой") }, onClick = {
                            postMenuExpanded = false
                            onReplyWithQuote()
                        })
                        ModernDropdownMenuItem(text = { Text("Копировать") }, onClick = {
                            postMenuExpanded = false
                            clipboard.setText(AnnotatedString(
                                listOf(post.subject, post.plainText).filter { it.isNotBlank() }.joinToString("\n")
                            ))
                        })

                        if (allowCopyLink && postLink != null) {
                            ModernDropdownMenuItem(text = { Text("Скопировать ссылку на пост") }, onClick = {
                                postMenuExpanded = false
                                clipboard.setText(AnnotatedString(postLink))
                            })
                        }
                        post.files.forEachIndexed { i, file ->
                            ModernDropdownMenuItem(text = { Text(if (post.files.size > 1) "Сохранить файл ${i + 1} в приложении" else "Сохранить в приложении") }, onClick = {
                                postMenuExpanded = false
                                onSaveMedia(file, post.number)
                            })
                            if (file.kind in setOf(MediaKind.IMAGE, MediaKind.GIF, MediaKind.VIDEO, MediaKind.VLC)) {
                                ModernDropdownMenuItem(text = { Text(if (post.files.size > 1) "Файл ${i + 1} в галерею телефона" else "Сохранить в галерею телефона") }, onClick = {
                                    postMenuExpanded = false
                                    onSaveMediaToGallery(file, post.number)
                                })
                            }
                        }
                        if (filtered) {
                            ModernDropdownMenuItem(text = { Text("Не скрывать этот пост") }, onClick = {
                                postMenuExpanded = false
                                onAllowPost()
                            })
                        }
                    }
                }
            }
            val flagEmoji = remember(post.countryCode) { countryFlagEmoji(post.countryCode) }
            val showRemoteIcons = remember(postContext) { !SecurePrefs.open(postContext, "app-settings").getBoolean("paranoia", false) }
            val flagUrl = post.flagPath?.takeIf { showRemoteIcons }?.let { if (it.startsWith("http")) it else "https://2ch.su" + (if (it.startsWith("/")) it else "/$it") }
            val iconUrl = post.iconPath?.takeIf { showRemoteIcons && post.flagPath == null }?.let { if (it.startsWith("http")) it else "https://2ch.su" + (if (it.startsWith("/")) it else "/$it") }
            val metaParts = listOfNotNull(
                post.displayName,
                post.trip,
                post.posterId?.let { "ID: $it" },
                post.boardFlagName ?: post.boardFlagCode,
                post.capcode?.replace('_', ' ')?.replaceFirstChar { it.uppercase() }
            )
            if (metaParts.isNotEmpty() || flagUrl != null || iconUrl != null || flagEmoji != null || post.countryName != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    if (flagUrl != null) {
                        coil3.compose.AsyncImage(model = flagUrl, contentDescription = post.countryName ?: "Флаг страны", modifier = Modifier.size(width = 18.dp, height = 13.dp))
                    } else if (flagEmoji != null) {
                        Text(flagEmoji, fontSize = metrics.metadataFontSize.sp)
                    } else if (post.countryName != null) {
                        Text(post.countryName, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                    if (iconUrl != null) {
                        coil3.compose.AsyncImage(model = iconUrl, contentDescription = "Значок автора", modifier = Modifier.size(18.dp))
                    }
                    if (metaParts.isNotEmpty()) Text(
                        metaParts.joinToString("  ·  "),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = metrics.metadataFontSize.sp,
                            fontFamily = metrics.fontFamily
                        ),
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
            }
            if (post.subject.isNotBlank()) {
                Text(post.subject, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            if (post.files.isNotEmpty() && !hideMediaInFeed) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    post.files.forEach { file ->
                        val isStill = file.kind == MediaKind.IMAGE || file.kind == MediaKind.GIF
                        val hasPreview = file.thumbnail.isNotBlank() && file.kind != MediaKind.AUDIO
                        val mediaIndex = mediaIndexByPath[file.path] ?: -1
                        if (videoInline && file.kind == MediaKind.VIDEO) {
                            Box(Modifier.fillMaxWidth()) {
                                ThreadInlineMediaPlayer(
                                    boardId, file, mediaRepository,
                                    onOpenFullScreen = { if (mediaIndex >= 0) onOpenMedia(mediaIndex) }
                                )
                            }
                        } else {
                            val tile = metrics.thumbSize
                            Box(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))) {
                                if (isStill || hasPreview) {
                                    MediaThumbnail(
                                        boardId, file, mediaRepository,
                                        expanded = expandMedia,
                                        thumbSize = tile,
                                        blur = metrics.blurThumbs,
                                        square = !expandMedia
                                    ) { if (mediaIndex >= 0) onOpenMedia(mediaIndex) }
                                } else {
                                    Surface(
                                        modifier = Modifier.size(tile.dp).clickable { if (mediaIndex >= 0) onOpenMedia(mediaIndex) },
                                        color = colors.surfaceVariant
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(androidx.compose.material.icons.Icons.Filled.PlayArrow, contentDescription = file.kind.name)
                                        }
                                    }
                                }
                                val badge = when (file.kind) {
                                    MediaKind.VIDEO, MediaKind.VLC, MediaKind.AUDIO -> "▶" + if (file.duration.isNotBlank()) " ${file.duration}" else ""
                                    MediaKind.GIF -> "GIF"
                                    else -> null
                                }
                                if (badge != null) {
                                    Text(
                                        badge,
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.65f), androidx.compose.foundation.shape.CircleShape)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = androidx.compose.ui.graphics.Color.White
                                    )
                                }
                                val caption = listOfNotNull(
                                    if (showMediaExt) file.extension.uppercase().ifBlank { null } else null,
                                    if (showMediaSize && file.sizeKb > 0) "${file.sizeKb} КБ" else null
                                ).joinToString(" · ")
                                if (caption.isNotEmpty()) {
                                    Text(
                                        caption,
                                        modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                                            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.65f), androidx.compose.foundation.shape.CircleShape)
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = androidx.compose.ui.graphics.Color.White
                                    )
                                }
                            }
                        }
                    }
                }
            }
            if (visibleReferences.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    visibleReferences.forEach { number ->
                        TextButton(
                            onClick = { onNavigateToPost(number) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) { Text(">>$number") }
                    }
                }
            }
            if (richText.isNotEmpty()) {
                SelectionContainer {
                    Text(
                        richText,
                        modifier = if (hasSpoilers && !spoilersRevealed) Modifier.clickable { spoilersRevealed = true } else Modifier,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = metrics.postFontSize.sp,
                            fontFamily = metrics.fontFamily,
                            fontWeight = if (metrics.lightFont) FontWeight.Light else FontWeight.Normal
                        )
                    )
                }
            }
            if (hasSpoilers) {
                TextButton(onClick = { spoilersRevealed = !spoilersRevealed }) {
                    Text(if (spoilersRevealed) "Скрыть спойлеры" else "Показать спойлеры")
                }
            }
            if (metrics.showReactions && !boardId.startsWith("4:") && (post.likes != null || post.dislikes != null)) {
                PostReactions(boardId, post, metrics.metadataFontSize)
            }
            if (filtered) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Скрыт фильтром", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                    TextButton(onClick = onAllowPost) { Text("Не скрывать") }
                }
            }
            if (replyCount > 0) {
                TextButton(
                    onClick = onReplies,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) { Text(replyCountLabel(replyCount)) }
            }
        }
    }
}

