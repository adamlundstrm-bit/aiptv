package se.aiptv.tv.ui.components

import se.aiptv.tv.ui.Ui
import androidx.compose.foundation.ExperimentalFoundationApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import coil.compose.AsyncImage
import se.aiptv.tv.ui.C

/**
 * Grundstenen för fjärrkontrollen: en ruta som kan få fokus, växer lite och får vit ram.
 * OK = onClick, håll in OK = onLongClick.
 */
/** Sant när innehållet ligger bakom en annan sida (t.ex. filmsidan) – då går det inte att flytta fokus dit. */
val LocalFocusBlocked = androidx.compose.runtime.compositionLocalOf { false }

/** Kommer ihåg vilken ruta man tryckte på, så att fokus hamnar där igen när man backar. */
object FocusMemory {
    var tabLast: FocusRequester? = null
    fun restore() { try { tabLast?.requestFocus() } catch (_: Exception) {} }
}

@Composable
fun Focusable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(14.dp),
    scale: Float = 1.06f,
    border: Boolean = true,
    bg: Color = Color.Transparent,
    focusedBg: Color = bg,
    focusRequester: FocusRequester? = null,
    onFocus: (() -> Unit)? = null,
    focusDown: FocusRequester? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val blocked = LocalFocusBlocked.current
    val own = focusRequester ?: remember { FocusRequester() }
    fun mark() { if (se.aiptv.tv.ui.Nav.stack.isEmpty()) FocusMemory.tabLast = own }
    var focused by remember { mutableStateOf(false) }
    var longFired by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (focused) scale else 1f, label = "focusScale")
    // Pekskärm och mus: tryck = OK, håll in = håll in OK. Inget händer på innehåll som ligger bakom en annan sida.
    val tap by androidx.compose.runtime.rememberUpdatedState(onClick)
    val longTap by androidx.compose.runtime.rememberUpdatedState(onLongClick)
    val blockedNow by androidx.compose.runtime.rememberUpdatedState(blocked)
    Box(
        modifier
            .zIndex(if (focused) 1f else 0f)
            .graphicsLayer { scaleX = s; scaleY = s }
            .focusRequester(own)
            .focusProperties { canFocus = !blocked; if (focusDown != null) down = focusDown }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocus?.invoke()
            }
            .onPreviewKeyEvent { ev ->
                val k = ev.key
                if (k == Key.DirectionCenter || k == Key.Enter || k == Key.NumPadEnter) {
                    when (ev.type) {
                        KeyEventType.KeyDown -> {
                            if (ev.nativeKeyEvent.repeatCount == 1 && onLongClick != null && !longFired) {
                                longFired = true
                                mark(); onLongClick()
                            }
                            true
                        }
                        KeyEventType.KeyUp -> {
                            if (!longFired) { mark(); onClick() }
                            longFired = false
                            true
                        }
                        else -> false
                    }
                } else false
            }
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { if (!blockedNow) { mark(); tap() } },
                    onLongPress = { if (!blockedNow) { mark(); (longTap ?: tap)() } },
                )
            }
            .clip(shape)
            .background(if (focused) focusedBg else bg)
            .then(if (focused && border) Modifier.border(3.dp, Color.White, shape) else Modifier)
    ) { content(focused) }
}

/** Knapp i Apple TV-stil: vit när den har fokus. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    focusRequester: FocusRequester? = null,
    leading: (@Composable () -> Unit)? = null,
) {
    Focusable(
        onClick = onClick, modifier = modifier, shape = RoundedCornerShape(12.dp), scale = 1.07f, border = false,
        bg = if (primary) C.Text.copy(alpha = 0.92f) else C.Glass, focusedBg = C.Text, focusRequester = focusRequester,
    ) { f ->
        Row(Modifier.padding(horizontal = 22.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) { leading(); Spacer(Modifier.width(8.dp)) }
            Text(text, style = MaterialTheme.typography.titleMedium, color = if (f || primary) Color(0xFF0A0B0F) else C.Text)
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, onFocus: (() -> Unit)? = null) {
    Focusable(onClick = onClick, onFocus = onFocus, modifier = modifier, shape = RoundedCornerShape(30.dp), scale = 1.05f, border = false,
        bg = if (selected) C.Text else C.Glass, focusedBg = C.Text) { f ->
        Text(text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge,
            color = if (f || selected) Color(0xFF0A0B0F) else C.Text.copy(alpha = 0.85f), maxLines = 1)
    }
}

@Composable
fun ImdbBadge(rating: Float, votes: Int = 0) {
    Row(Modifier.clip(RoundedCornerShape(6.dp)).background(C.Imdb.copy(alpha = 0.16f)).padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Star, null, tint = C.Imdb, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(String.format("%.1f", rating).replace('.', ',') + " IMDb", color = C.Imdb, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        if (votes > 0) Text("  " + formatVotes(votes), color = C.Muted, fontSize = 12.sp)
    }
}

fun formatVotes(v: Int): String = when {
    v >= 1_000_000 -> String.format("%.1f mn röster", v / 1e6).replace('.', ',')
    v >= 1_000 -> "${v / 1000} tn röster"
    else -> "$v röster"
}

@Composable
fun Tag(text: String, color: Color = C.Text.copy(alpha = 0.16f), textColor: Color = C.Text) {
    Text(text, Modifier.clip(RoundedCornerShape(5.dp)).background(color).padding(horizontal = 7.dp, vertical = 2.dp),
        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = textColor, maxLines = 1)
}

/** Affisch 2:3 med bild, platshållare med titel, förloppsstapel och "sedd"-markering. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    title: String, image: String?, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = 140.dp,
    subtitle: String? = null, progress: Float? = null, watched: Boolean = false, onLongClick: (() -> Unit)? = null, onFocus: (() -> Unit)? = null,
    badge: String? = null, badgeColor: Color = Color(0xFFF5A524), fill: Boolean = false,
) {
    // Hela kortet (omslag + titel + år) rullas in i bild när det markeras – inte bara omslaget.
    val biv = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    // Mobil: lite mindre kort så att fler får plats. fill = kortet fyller sin ruta i ett rutnät.
    val w = if (se.aiptv.tv.ui.LocalPhone.current) width * 0.8f else width
    Column((if (fill) modifier.fillMaxWidth() else modifier.width(w)).bringIntoViewRequester(biv)) {
        Focusable(onClick = onClick, onLongClick = onLongClick, onFocus = { scope.launch { delay(30); biv.bringIntoView() }; onFocus?.invoke() },
            modifier = if (fill) Modifier.fillMaxWidth().aspectRatio(2f / 3f) else Modifier.width(w).height(w * 1.5f), shape = RoundedCornerShape(12.dp), bg = C.Panel2) {
            Text(title, Modifier.align(Alignment.Center).padding(10.dp), color = C.Faint, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 4)
            if (!image.isNullOrBlank()) AsyncImage(model = posterUrl(image), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (progress != null) ProgressBar(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp))
            if (badge != null) Text(badge, Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(5.dp)).background(badgeColor).padding(horizontal = 6.dp, vertical = 2.dp),
                color = if (badgeColor == Color(0xFFF5A524)) Color(0xFF1A1200) else Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
            if (watched) Box(Modifier.align(Alignment.TopStart).padding(6.dp).size(20.dp).clip(CircleShape).background(C.Ok), contentAlignment = Alignment.Center) {
                Text("✓", color = Color(0xFF002010), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.labelMedium, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Liggande kort 16:9 (Fortsätt titta, kanaler, matcher). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WideCard(
    title: String, image: String?, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = 220.dp,
    subtitle: String? = null, progress: Float? = null, badge: String? = null, badgeColor: Color = C.Live,
    fallback: Brush = Brush.linearGradient(listOf(Color(0xFF26324A), Color(0xFF151A24))), imageFit: ContentScale = ContentScale.Crop,
    onLongClick: (() -> Unit)? = null,
) {
    val biv = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    val w = if (se.aiptv.tv.ui.LocalPhone.current) width * 0.8f else width
    Column(modifier.width(w).bringIntoViewRequester(biv)) {
        Focusable(onClick = onClick, onLongClick = onLongClick, onFocus = { scope.launch { delay(30); biv.bringIntoView() } }, modifier = Modifier.width(w).height(w * 9f / 16f), shape = RoundedCornerShape(12.dp)) {
            Box(Modifier.fillMaxSize().background(fallback))
            if (!image.isNullOrBlank()) AsyncImage(model = image, contentDescription = null, contentScale = imageFit,
                modifier = Modifier.fillMaxSize().padding(if (imageFit == ContentScale.Fit) 22.dp else 0.dp))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)), startY = 60f)))
            Text(title, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = if (progress != null) 14.dp else 10.dp),
                fontWeight = FontWeight.Bold, fontSize = if (se.aiptv.tv.ui.LocalPhone.current) 13.sp else 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (badge != null) Box(Modifier.align(Alignment.TopStart).padding(8.dp)) { Tag(badge, badgeColor) }
            if (progress != null) ProgressBar(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp), color = if (badge != null) badgeColor else C.Accent)
        }
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ProgressBar(p: Float, modifier: Modifier = Modifier, color: Color = C.Accent) {
    Box(modifier.background(Color(0x73000000))) {
        Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(4.dp).background(color))
    }
}

@Composable
fun RowTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = Ui.edge, bottom = if (Ui.phone) 8.dp else 10.dp, top = 6.dp), style = MaterialTheme.typography.headlineMedium.copy(fontSize = if (Ui.phone) 17.sp else 19.sp))
}

@Composable
fun Placeholder(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
        Text(text, color = C.Muted, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
fun Avatar(initials: String, image: String?, size: Dp = 72.dp, colors: List<Color> = listOf(Color(0xFF5A6E8E), Color(0xFF252D3C))) {
    Box(Modifier.size(size).clip(CircleShape).background(Brush.linearGradient(colors)), contentAlignment = Alignment.Center) {
        Text(initials, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.3f).sp)
        if (!image.isNullOrBlank()) AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 19.sp))
        content()
    }
}

fun initials(name: String): String = name.split(' ', '-').filter { it.isNotBlank() }.take(2).joinToString("") { it.first().uppercase() }


/**
 * Omslag i rätt storlek: TMDB-bilder (även de leverantören länkar till) hämtas i 342 px bredd i stället
 * för originalstorlek – 5–10 gånger mindre och laddas mycket snabbare.
 */
private val TMDB_SIZE = Regex("(image\\.tmdb\\.org/t/p/)(original|w\\d+|w\\d+_and_h\\d+_[a-z]+)/")
fun posterUrl(url: String): String = TMDB_SIZE.replace(url) { it.groupValues[1] + "w342/" }


/** Knapprad: på mobilen bryts knapparna till en ny rad när de inte får plats. TV:n är oförändrad. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ButtonRow(content: @Composable () -> Unit) {
    if (se.aiptv.tv.ui.LocalPhone.current) androidx.compose.foundation.layout.FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { content() }
}

/** Mobil och dator: tillbaka-pil uppe till vänster på sidor som ligger ovanpå flikarna (film, serie). TV:n har bakåtknappen. */
@Composable
fun PhoneBack(modifier: Modifier = Modifier) {
    if (!se.aiptv.tv.ui.LocalPhone.current && !se.aiptv.tv.ui.LocalKeyboardFirst.current) return
    Focusable(onClick = { se.aiptv.tv.ui.Nav.back() }, modifier = modifier.padding(8.dp), shape = CircleShape, scale = 1f, border = false, bg = Color(0x99141820)) { _ ->
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Tillbaka", tint = C.Text, modifier = Modifier.size(22.dp))
        }
    }
}


/**
 * Vågrät rad med kort. På TV och mobil är det en vanlig LazyRow. På datorn visas pilar i radens kanter när
 * musen är över raden (klick bläddrar en skärmbredd), och hjulet med Shift eller styrplattans sidsvep flyttar raden.
 */
@Composable
fun ScrollRow(
    modifier: Modifier = Modifier,
    state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    contentPadding: androidx.compose.foundation.layout.PaddingValues = androidx.compose.foundation.layout.PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit,
) {
    if (!se.aiptv.tv.ui.LocalKeyboardFirst.current) {
        androidx.compose.foundation.lazy.LazyRow(modifier, state, contentPadding, horizontalArrangement = horizontalArrangement, verticalAlignment = verticalAlignment, content = content)
        return
    }
    val hover = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun page(dir: Int) {
        val w = state.layoutInfo.viewportSize.width
        scope.launch { state.animateScrollBy(dir * w * 0.8f) }
    }
    Box(Modifier.hoverable(hover)) {
        androidx.compose.foundation.lazy.LazyRow(modifier, state, contentPadding, horizontalArrangement = horizontalArrangement, verticalAlignment = verticalAlignment, content = content)
        if (hovered && state.canScrollBackward) RowArrow(false, Modifier.align(Alignment.CenterStart)) { page(-1) }
        if (hovered && state.canScrollForward) RowArrow(true, Modifier.align(Alignment.CenterEnd)) { page(1) }
    }
}

@Composable
private fun RowArrow(right: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.padding(horizontal = 8.dp).size(48.dp).clip(CircleShape).background(Color(0xCC0A0B0F))
        .border(1.dp, Color(0x33FFFFFF), CircleShape)
        .clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(if (right) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            if (right) "Nästa" else "Föregående", tint = C.Text, modifier = Modifier.size(30.dp))
    }
}
