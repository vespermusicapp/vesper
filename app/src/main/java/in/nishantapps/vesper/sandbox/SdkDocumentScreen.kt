package `in`.nishantapps.vesper.sandbox

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.draw.blur
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.flow.collect
import `in`.nishantapps.vesper.ui.components.rememberGlassRefraction
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.zIndex
import `in`.nishantapps.vesper.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import vesper.sdk.*
import vesper.sdk.ui.*

/** Rendering capability and resource checks are performed on Core, after wire validation. */
internal object SdkRendererProfile {
    fun supports(document: UiDocument, assets: PackVisualAssets, grants: Set<Capability>): Boolean {
        fun node(n: UiNode, modal: Boolean = false): Boolean {
            if (!modal && n.kind in setOf(UiKind.SHEET, UiKind.DIALOG)) return false
            if (n.style.fontAsset?.let { it !in assets.fonts } == true) return false
            if (n.iconAsset?.let { it !in assets.vectors } == true) return false
            when (val image = n.image) {
                is UiImage.PackAsset -> if (n.kind != UiKind.IMAGE || image.path !in assets.images) return false
                is UiImage.MediaArtwork -> if (n.kind != UiKind.ARTWORK || Capability.ARTWORK_READ !in grants) return false
                null -> if (n.kind in setOf(UiKind.IMAGE, UiKind.ARTWORK)) return false
            }
            if (n.timedWords.isNotEmpty() && Capability.LYRICS_READ !in grants) return false
            if (n.kind == UiKind.VINYL && !grants.containsAll(setOf(Capability.PLAYER_READ, Capability.ARTWORK_READ))) return false
            if (n.kind == UiKind.VINYL && n.enabled && UiEventKind.CHANGE in n.events && Capability.PLAYER_CONTROL !in grants) return false
            if (n.kind == UiKind.VIDEO_SURFACE && (Capability.VIDEO_READ !in grants || n.style.fit == UiFit.FILL)) return false
            val taps = setOf(UiEventKind.CLICK, UiEventKind.LONG_PRESS, UiEventKind.DOUBLE_TAP, UiEventKind.BACK)
            val swipes = setOf(UiEventKind.SWIPE_LEFT, UiEventKind.SWIPE_RIGHT, UiEventKind.SWIPE_UP, UiEventKind.SWIPE_DOWN)
            val events = when (n.kind) {
                UiKind.BUTTON -> setOf(UiEventKind.CLICK, UiEventKind.BACK)
                UiKind.TEXT_FIELD -> setOf(UiEventKind.INPUT, UiEventKind.SUBMIT, UiEventKind.BACK)
                UiKind.SLIDER, UiKind.CHECKBOX, UiKind.VINYL -> setOf(UiEventKind.CHANGE, UiEventKind.BACK)
                UiKind.SHEET, UiKind.DIALOG -> setOf(UiEventKind.DISMISS, UiEventKind.BACK)
                UiKind.LAZY_COLUMN -> taps + UiEventKind.REORDER + UiEventKind.REFRESH
                UiKind.LAZY_ROW, UiKind.GRID -> taps + UiEventKind.REORDER
                UiKind.VIDEO_SURFACE -> setOf(UiEventKind.BACK) // gestures belong on a sibling overlay
                else -> taps + if (n.style.scroll) emptySet() else swipes
            }
            return events.containsAll(n.events) && n.children.all { node(it) }
        }
        if (document.backdrop == UiBackdrop.ARTWORK_FLUID &&
            !grants.containsAll(setOf(Capability.PLAYER_READ, Capability.ARTWORK_READ))) return false
        return node(document.root) && (document.floating.navigation?.let { node(it) } != false) &&
            (document.floating.miniPlayer?.let { node(it) } != false) && document.overlays.all {
            it.kind in setOf(UiKind.SHEET, UiKind.DIALOG) && node(it, modal = true)
        }
    }
}

/** Per-screen image cache; avoids requesting the same host artwork on every document revision. */
private class SdkArtCache(private val sdk: VesperSdk) {
    private val permits = Semaphore(3)
    private val cache = object : LruCache<String, ImageBitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    suspend fun load(token: String): ImageBitmap? = permits.withPermit {
        cache.get(token)?.let { return@withPermit it }
        val art = (sdk.catalog.artwork(token, 256) as? Reply.Value)?.data ?: return@withPermit null
        val bitmap = withContext(Dispatchers.Default) {
            if (art.mimeType != "image/jpeg" || art.bytes.size !in 1..(256 * 1024) ||
                art.width !in 1..512 || art.height !in 1..512) return@withContext null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(art.bytes, 0, art.bytes.size, options)
            if (options.outWidth != art.width || options.outHeight != art.height) return@withContext null
            BitmapFactory.decodeByteArray(art.bytes, 0, art.bytes.size)?.asImageBitmap()
        }
        bitmap?.also { cache.put(token, it) }
    }
}

private class RenderContext(
    val document: UiDocument, val assets: PackVisualAssets, val art: SdkArtCache,
    val reducedMotion: Boolean,
    val video: @Composable (UiNode, Modifier) -> Unit,
    val vinyl: @Composable (UiNode, Modifier, (Float) -> Unit) -> Unit,
    val lyricPosition: State<Long>,
    val send: (UiEvent) -> Unit
) {
    fun emit(node: UiNode, kind: UiEventKind, text: String? = null, value: Float? = null,
        from: Int? = null, to: Int? = null) {
        if (node.enabled && kind in node.events) {
            send(UiEvent(document.revision, node.id, kind, text, value, from, to))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SdkDocumentScreen(document: UiDocument, sdk: VesperSdk, assets: PackVisualAssets,
    reducedMotion: Boolean, renderVideo: @Composable (UiNode, Modifier) -> Unit,
    renderVinyl: @Composable (UiNode, Modifier, (Float) -> Unit) -> Unit,
    backdrop: @Composable (Modifier) -> Unit = {},
    refraction: Boolean = false,
    send: (UiEvent) -> Unit, openPicker: () -> Unit) {
    val art = remember(sdk) { SdkArtCache(sdk) }
    fun hasTimed(node: UiNode): Boolean = node.timedWords.isNotEmpty() || node.children.any(::hasTimed)
    val wordClockNeeded = Capability.LYRICS_READ in sdk.media.grants &&
        (hasTimed(document.root) || document.overlays.any(::hasTimed))
    val lyricPosition = produceState(0L, sdk, wordClockNeeded) {
        if (wordClockNeeded) sdk.lyrics.timedLyrics.collect { reply ->
            if (reply is Reply.Value) value = reply.data.positionMs
        }
    }
    val render = RenderContext(document, assets, art, reducedMotion, renderVideo, renderVinyl, lyricPosition, send)
    fun backTarget(node: UiNode): UiNode? =
        node.children.asReversed().firstNotNullOfOrNull(::backTarget)
            ?: node.takeIf { it.enabled && UiEventKind.BACK in it.events }
    fun dismiss(overlay: UiNode) {
        if (UiEventKind.DISMISS in overlay.events && overlay.enabled) render.emit(overlay, UiEventKind.DISMISS)
        else openPicker()
    }
    BackHandler {
        val overlay = document.overlays.lastOrNull()
        val target = if (overlay != null) backTarget(overlay) else
            document.floating.navigation?.let(::backTarget) ?: document.floating.miniPlayer?.let(::backTarget) ?: backTarget(document.root)
        if (target != null) render.emit(target, UiEventKind.BACK)
        else if (overlay != null) dismiss(overlay) else openPicker()
    }
    @Composable fun Escape(modifier: Modifier = Modifier) {
        Surface(modifier.zIndex(100f), shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = .98f)) {
            TextButton(onClick = openPicker) { Text(stringResource(R.string.pack_heading)) }
        }
    }
    @Composable fun Body(modifier: Modifier) {
        BoxWithConstraints(modifier) {
            val width = maxWidth.value.toInt().coerceIn(1, 2048)
            val height = maxHeight.value.toInt().coerceIn(1, 2048)
            val floating = document.floating
            var origin by remember { mutableStateOf(Offset.Zero) }
            var navRect by remember(floating.navigation?.id, document.screenKey) { mutableStateOf<Rect?>(null) }
            var miniRect by remember(floating.miniPlayer?.id, document.screenKey) { mutableStateOf<Rect?>(null) }
            val lens = rememberGlassRefraction(
                navRect?.takeIf { floating.navigation != null }?.translate(-origin),
                miniRect?.takeIf { floating.miniPlayer != null }?.translate(-origin),
                null, null, null, null, null, refraction,
                miniCornerRadius = (floating.miniPlayer?.style?.cornerDp ?: 28).dp)
            Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }
                .graphicsLayer { renderEffect = lens }.then(if (document.overlays.isNotEmpty()) Modifier.blur(18.dp) else Modifier)) {
                if (document.backdrop == UiBackdrop.ARTWORK_FLUID) backdrop(Modifier.fillMaxSize())
                // Enter-only transition: old interactive documents are never mounted behind the new one.
                key(document.screenKey) {
                    val motion = !reducedMotion && document.transition != UiScreenTransition.NONE
                    val enter = remember { Animatable(if (motion) 0f else 1f) }
                    LaunchedEffect(motion) { if (motion) enter.animateTo(1f, tween(280)) else enter.snapTo(1f) }
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        alpha = enter.value
                        translationY = if (document.transition == UiScreenTransition.SLIDE)
                            (1f - enter.value) * 22.dp.toPx() else 0f
                    }) { SdkNode(document.root, render, width, height) }
                }
            }
            if (floating.navigation != null || floating.miniPlayer != null) {
                Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    floating.miniPlayer?.let { item ->
                        key(item.id) {
                            SdkNode(item, render, width, height, Modifier.onGloballyPositioned {
                                val p = it.positionInRoot()
                                miniRect = Rect(p, androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()))
                            })
                        }
                    }
                    floating.navigation?.let { item ->
                        key(item.id) {
                            SdkNode(item, render, width, height, Modifier.onGloballyPositioned {
                                val p = it.positionInRoot()
                                navRect = Rect(p, androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat()))
                            })
                        }
                    }
                }
            }
            document.overlays.forEach { overlay ->
                key(overlay.id) {
                    val content: @Composable () -> Unit = {
                        Column(Modifier.fillMaxWidth().heightIn(max = (height * .8f).dp)
                            .verticalScroll(rememberScrollState()).padding(12.dp)) {
                            if (!overlay.text.isNullOrBlank()) Text(overlay.text.orEmpty(), style = MaterialTheme.typography.titleLarge)
                            SdkNode(overlay.copy(kind = UiKind.COLUMN, events = emptySet()), render, width, height)
                            Escape(Modifier.align(Alignment.End))
                        }
                    }
                    when (overlay.kind) {
                        UiKind.SHEET -> ModalBottomSheet(onDismissRequest = { dismiss(overlay) },
                            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                            containerColor = overlay.style.background?.let { Color(it) } ?: MaterialTheme.colorScheme.surface) {
                            content()
                        }
                        UiKind.DIALOG -> Dialog(onDismissRequest = { dismiss(overlay) }) {
                            Surface(shape = RoundedCornerShape(overlay.style.cornerDp.coerceAtLeast(16).dp)) { content() }
                        }
                        else -> Unit // rejected by profile
                    }
                }
            }
        }
    }
    if (document.chrome == UiChrome.IMMERSIVE) {
        Box(Modifier.fillMaxSize()) {
            Body(Modifier.fillMaxSize())
            Escape(Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(8.dp))
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            Escape(Modifier.align(Alignment.End))
            Body(Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SdkNode(node: UiNode, render: RenderContext, width: Int, height: Int,
    parentModifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    fun role(value: UiColorRole?) = when (value) {
        UiColorRole.ACCENT -> scheme.primary.toArgb()
        UiColorRole.ON_ACCENT -> scheme.onPrimary.toArgb()
        UiColorRole.SURFACE -> scheme.surface.toArgb()
        null -> null
    }
    val style = node.style.copy(
        foreground = role(node.style.foregroundRole) ?: node.style.foreground,
        background = role(node.style.backgroundRole) ?: node.style.background)
    val shape = RoundedCornerShape(style.cornerDp.dp)
    var mod = parentModifier.sdkStyle(node.copy(style = style), width, height, render.reducedMotion)
    if (style.blurDp > 0f) mod = mod.blur(style.blurDp.dp)
    val currentRender by rememberUpdatedState(render)
    val currentNode by rememberUpdatedState(node)
    if (node.kind != UiKind.BUTTON && node.enabled && node.events.any {
            it in setOf(UiEventKind.CLICK, UiEventKind.LONG_PRESS, UiEventKind.DOUBLE_TAP)
        }) {
        mod = mod.combinedClickable(
            onClick = { currentRender.emit(currentNode, UiEventKind.CLICK) },
            onLongClick = if (UiEventKind.LONG_PRESS in node.events) ({ currentRender.emit(currentNode, UiEventKind.LONG_PRESS) }) else null,
            onDoubleClick = if (UiEventKind.DOUBLE_TAP in node.events) ({ currentRender.emit(currentNode, UiEventKind.DOUBLE_TAP) }) else null
        )
    }
    mod = mod.sdkSwipe(node) { currentRender.emit(currentNode, it) }
    if (node.description != null && node.kind !in setOf(UiKind.IMAGE, UiKind.ARTWORK, UiKind.ICON, UiKind.TEXT_FIELD)) {
        val description = node.description.orEmpty()
        mod = mod.semantics { contentDescription = description }
    }
    if (node.selected) mod = mod.semantics { selected = true }
    mod = mod.sdkPadding(style.padding ?: UiInsets(style.paddingDp, style.paddingDp, style.paddingDp, style.paddingDp))
    val color = style.foreground?.let { Color(it) } ?: LocalContentColor.current
    val horizontal = when (style.alignment) {
        UiAlign.CENTER -> Alignment.CenterHorizontally
        UiAlign.END -> Alignment.End
        else -> Alignment.Start
    }
    val vertical = when (style.alignment) {
        UiAlign.CENTER -> Alignment.CenterVertically
        UiAlign.END -> Alignment.Bottom
        else -> Alignment.Top
    }
    val textStyle = TextStyle(
        color = color,
        fontSize = style.textSp.sp,
        fontWeight = style.fontWeight?.let { FontWeight(it) } ?: if (style.bold) FontWeight.Bold else FontWeight.Normal,
        fontFamily = style.fontAsset?.let { render.assets.fonts[it] } ?: when (style.font) {
            UiFont.APP -> MaterialTheme.typography.bodyMedium.fontFamily
            UiFont.SANS -> FontFamily.SansSerif
            UiFont.SERIF -> FontFamily.Serif
            UiFont.MONO -> FontFamily.Monospace
        },
        lineHeight = style.lineHeightSp?.sp ?: androidx.compose.ui.unit.TextUnit.Unspecified,
        letterSpacing = style.letterSpacingSp.sp,
        textAlign = when (style.textAlign) {
            UiTextAlign.START -> TextAlign.Start
            UiTextAlign.CENTER -> TextAlign.Center
            UiTextAlign.END -> TextAlign.End
        }
    )
    val gap = style.gapDp.dp
    val childWidth = style.widthDp?.coerceAtMost(width)?.coerceAtLeast(1) ?: width
    val childHeight = style.heightDp?.coerceAtMost(height)?.coerceAtLeast(1) ?: height
    @Composable fun Child(child: UiNode, modifier: Modifier = Modifier) {
        key(child.id) { SdkNode(child, render, childWidth, childHeight, modifier) }
    }
    fun reorder(from: Int, to: Int) = currentRender.emit(currentNode, UiEventKind.REORDER, from = from, to = to)
    CompositionLocalProvider(LocalContentColor provides color, LocalTextStyle provides textStyle) {
        when (node.kind) {
            UiKind.COLUMN -> Column(if (style.scroll) mod.verticalScroll(rememberScrollState()) else mod,
                verticalArrangement = Arrangement.spacedBy(gap), horizontalAlignment = horizontal) {
                node.children.forEach { child ->
                    Child(child, if (child.style.weight > 0f && !style.scroll) Modifier.weight(child.style.weight)
                        else if (style.alignment == UiAlign.STRETCH) Modifier.fillMaxWidth() else Modifier)
                }
            }
            UiKind.ROW -> Row(if (style.scroll) mod.horizontalScroll(rememberScrollState()) else mod,
                horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = vertical) {
                node.children.forEach { child ->
                    Child(child, if (child.style.weight > 0f && !style.scroll) Modifier.weight(child.style.weight)
                        else if (style.alignment == UiAlign.STRETCH) Modifier.fillMaxHeight() else Modifier)
                }
            }
            UiKind.BOX -> Box(mod, contentAlignment = when (style.alignment) {
                UiAlign.CENTER -> Alignment.Center
                UiAlign.END -> Alignment.BottomEnd
                else -> Alignment.TopStart
            }) { node.children.forEach { Child(it) } }
            UiKind.LAZY_COLUMN -> {
                val state = rememberLazyListState()
                @Composable fun ListBody(modifier: Modifier) {
                    LazyColumn(modifier, state = state, verticalArrangement = Arrangement.spacedBy(gap),
                        horizontalAlignment = horizontal) {
                        itemsIndexed(node.children, key = { _, item -> item.id }) { index, child ->
                            SdkReorderItem(node, child, index, render.reducedMotion,
                                centers = { state.layoutInfo.visibleItemsInfo.map { it.index to Offset(0f, it.offset + it.size / 2f) } },
                                move = ::reorder) { Child(child, it) }
                        }
                    }
                }
                if (node.enabled && UiEventKind.REFRESH in node.events) {
                    PullToRefreshBox(isRefreshing = node.checked == true,
                        onRefresh = { currentRender.emit(currentNode, UiEventKind.REFRESH) }, modifier = mod) {
                        ListBody(Modifier.fillMaxSize())
                    }
                } else ListBody(mod)
            }
            UiKind.LAZY_ROW -> {
                val state = rememberLazyListState()
                LazyRow(mod, state = state, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = vertical) {
                    itemsIndexed(node.children, key = { _, item -> item.id }) { index, child ->
                        SdkReorderItem(node, child, index, render.reducedMotion,
                            centers = { state.layoutInfo.visibleItemsInfo.map { it.index to Offset(it.offset + it.size / 2f, 0f) } },
                            move = ::reorder) { Child(child, it) }
                    }
                }
            }
            UiKind.GRID -> {
                val state = rememberLazyGridState()
                LazyVerticalGrid(GridCells.Fixed(node.columns), mod, state = state,
                    verticalArrangement = Arrangement.spacedBy(gap), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    itemsIndexed(node.children, key = { _, item -> item.id }) { index, child ->
                        SdkReorderItem(node, child, index, render.reducedMotion,
                            centers = { state.layoutInfo.visibleItemsInfo.map {
                                it.index to Offset(it.offset.x + it.size.width / 2f, it.offset.y + it.size.height / 2f)
                            } }, move = ::reorder) { Child(child, it) }
                    }
                }
            }
            UiKind.TEXT -> {
                if (node.timedWords.isEmpty()) Text(node.text.orEmpty(), mod, style = textStyle,
                    maxLines = style.maxLines, overflow = TextOverflow.Ellipsis)
                else {
                    val now = render.lyricPosition.value
                    val highlight = if (node.wordArtworkHighlight) scheme.primary
                        else node.wordHighlight?.let { Color(it) } ?: Color.White
                    val rich = buildAnnotatedString {
                        append(node.text.orEmpty())
                        node.timedWords.forEach { word ->
                            if (now >= word.startMs) {
                                val fraction = ((now - word.startMs).toDouble() /
                                    (word.endMs - word.startMs).coerceAtLeast(1L)).toFloat().coerceIn(0f, 1f)
                                addStyle(SpanStyle(color = if (now < word.endMs)
                                    lerp(color, highlight, .55f + .45f * fraction) else highlight.copy(alpha = .78f)),
                                    word.from, word.to)
                            }
                        }
                    }
                    Text(rich, mod, style = textStyle, maxLines = style.maxLines, overflow = TextOverflow.Ellipsis)
                }
            }
            UiKind.BUTTON -> Button(onClick = { currentRender.emit(currentNode, UiEventKind.CLICK) },
                modifier = mod, enabled = node.enabled && UiEventKind.CLICK in node.events, shape = shape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (style.effect == UiEffect.GLASS) Color.Transparent else style.background?.let { Color(it) } ?: MaterialTheme.colorScheme.primary,
                    contentColor = style.foreground?.let { Color(it) } ?: MaterialTheme.colorScheme.onPrimary)) {
                if (node.text != null) Text(node.text.orEmpty(), style = textStyle)
                node.children.forEach { Child(it) }
            }
            UiKind.TEXT_FIELD -> {
                // A controlled value changes only when the extension publishes a new value.
                // A stable node ID preserves editing state across unrelated document updates.
                var value by remember(node.id) { mutableStateOf(node.text.orEmpty()) }
                LaunchedEffect(node.text) { if (node.text.orEmpty() != value) value = node.text.orEmpty() }
                val focus = remember(node.id) { FocusRequester() }
                val keyboard = LocalSoftwareKeyboardController.current
                LaunchedEffect(node.id, node.focusOnMount, node.enabled) {
                    if (node.focusOnMount && node.enabled) focus.requestFocus()
                }
                OutlinedTextField(value, { next ->
                    if (next.length <= 4096 && next.encodeToByteArray().size <= 4096 && next.none { it.isISOControl() }) {
                        value = next
                        currentRender.emit(currentNode, UiEventKind.INPUT, text = next)
                    }
                }, modifier = mod.focusRequester(focus), textStyle = textStyle, singleLine = true,
                    enabled = node.enabled && (UiEventKind.INPUT in node.events || UiEventKind.SUBMIT in node.events),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        currentRender.emit(currentNode, UiEventKind.SUBMIT, text = value)
                        keyboard?.hide()
                    }),
                    label = { node.description?.let { Text(it) } })
            }
            UiKind.SLIDER -> {
                var position by remember(node.id, node.min, node.max) { mutableFloatStateOf(node.value ?: node.min) }
                var dragging by remember(node.id) { mutableStateOf(false) }
                LaunchedEffect(node.value) { if (!dragging) position = node.value ?: node.min }
                Slider(position, { dragging = true; position = it }, modifier = mod,
                    onValueChangeFinished = {
                        dragging = false
                        currentRender.emit(currentNode, UiEventKind.CHANGE, value = position)
                    }, valueRange = node.min..node.max, enabled = node.enabled && UiEventKind.CHANGE in node.events)
            }
            UiKind.CHECKBOX -> Checkbox(node.checked ?: false, {
                currentRender.emit(currentNode, UiEventKind.CHANGE, value = if (it) 1f else 0f)
            }, modifier = mod, enabled = node.enabled && UiEventKind.CHANGE in node.events)
            UiKind.DIVIDER -> HorizontalDivider(mod, color = color)
            UiKind.SPACER -> Spacer(mod)
            UiKind.IMAGE -> Image(render.assets.images.getValue((node.image as UiImage.PackAsset).path),
                node.description, mod, contentScale = style.fit.contentScale())
            UiKind.ARTWORK -> {
                val token = (node.image as UiImage.MediaArtwork).token
                val bitmap by produceState<ImageBitmap?>(null, render.art, token) {
                    value = null
                    value = render.art.load(token)
                }
                val picture = bitmap
                if (picture != null) Image(picture, node.description, mod, contentScale = style.fit.contentScale())
                else Box(mod.defaultMinSize(72.dp, 72.dp).background(Color.DarkGray, shape))
            }
            UiKind.ICON -> SdkIcon(node, mod, color, render.assets, render.reducedMotion)
            UiKind.VINYL -> render.vinyl(node, mod) { currentRender.emit(currentNode, UiEventKind.CHANGE, value = it) }
            UiKind.CANVAS -> SdkCanvas(node, mod)
            UiKind.VIDEO_SURFACE -> render.video(node, mod)
            UiKind.SHEET, UiKind.DIALOG -> Unit // rendered as trusted modal windows by Body.
        }
    }
}
