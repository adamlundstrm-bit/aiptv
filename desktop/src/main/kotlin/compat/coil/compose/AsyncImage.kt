package coil.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale

/** Samma anrop som Coil 2 på Android, men med Coil 3 (som fungerar på datorn). */
@Composable
fun AsyncImage(
    model: Any?, contentDescription: String?, modifier: Modifier = Modifier, contentScale: ContentScale = ContentScale.Fit,
    onSuccess: ((Any) -> Unit)? = null, onError: ((Any) -> Unit)? = null,
) = coil3.compose.AsyncImage(model = model, contentDescription = contentDescription, modifier = modifier, contentScale = contentScale,
    onSuccess = onSuccess?.let { f -> { s -> f(s) } }, onError = onError?.let { f -> { s -> f(s) } })
