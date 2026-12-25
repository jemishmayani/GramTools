package com.insula.gramtools.feature.carousel

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.editing.Brand
import com.insula.gramtools.core.editing.CarouselText
import com.insula.gramtools.core.editing.Script
import com.insula.gramtools.core.editing.TextCarousel
import com.insula.gramtools.core.editing.TextCarouselStyle
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.render.DocumentRenderer
import com.insula.gramtools.core.render.TextMeasurer
import com.insula.gramtools.core.render.Thumbnails
import com.insula.gramtools.core.render.TypefaceSource
import com.insula.gramtools.core.storage.ProjectStorage
import com.insula.gramtools.core.ui.Choice
import com.insula.gramtools.core.ui.PopIconButton
import com.insula.gramtools.core.ui.popBorder
import com.insula.gramtools.core.ui.R as UiR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The most text taken: many times what twenty slides can hold. */
private const val MOST_TEXT = 20_000
private const val PREVIEW_WIDTH = 324

/** What the script makes with the choices as they are: the design, and a small picture of each slide. */
private class Shown(val script: Script, val made: TextCarousel?, val pictures: List<Bitmap>)

/**
 * Carousel from text: a pasted or typed script on top, how it'll look underneath, redrawn as it
 * changes. Create saves it as an ordinary design and opens it in the editor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarouselTextScreen(storage: ProjectStorage, brand: Brand?, typefaces: TypefaceSource?, onCreated: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var text by rememberSaveable { mutableStateOf("") }
    var style by rememberSaveable { mutableStateOf(TextCarouselStyle.CLEAN) }
    var aspect by rememberSaveable { mutableStateOf(CarouselAspect.PORTRAIT) }
    var useBrand by rememberSaveable { mutableStateOf(true) }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val chosenBrand = brand.takeIf { useBrand }

    fun make(script: Script): TextCarousel {
        val measurer = TextMeasurer(typefaces)
        return CarouselText.make(script, style, aspect, System.currentTimeMillis(), chosenBrand) { measurer.height(it) }
    }

    val shown by produceState<Shown?>(null, text, style, aspect, chosenBrand) {
        // Not at every letter: once typing rests a moment.
        if (value != null) delay(350)
        value = withContext(Dispatchers.Default) {
            val script = CarouselText.read(text)
            if (script.slides.isEmpty()) return@withContext Shown(script, null, emptyList())
            val made = make(script)
            val renderer = DocumentRenderer().apply { fonts = typefaces }
            val pictures = made.project.slides.indices.map { i ->
                ensureActive()
                val r = made.project.slideRect(i)
                val k = PREVIEW_WIDTH / r.width
                Bitmap.createBitmap(PREVIEW_WIDTH, (r.height * k).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { bmp ->
                    val canvas = android.graphics.Canvas(bmp)
                    canvas.scale(k, k)
                    renderer.render(canvas, made.project, r, pixelScale = k)
                }
            }
            Shown(script, made, pictures)
        }
    }

    fun create() {
        val script = CarouselText.read(text)
        if (working || script.slides.isEmpty()) return
        working = true
        problem = null
        scope.launch {
            try {
                val id = withContext(Dispatchers.IO) {
                    val project = make(script).project
                    storage.making(project.id) {
                        val saved = storage.save(project)
                        runCatching { Thumbnails.write(Thumbnails.render(saved, renderer = DocumentRenderer().apply { fonts = typefaces }), storage.thumbnailFile(saved.id)) }
                    }
                    project.id
                }
                onCreated(id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                problem = "Couldn't make it. Check the phone has free space and try again."
                working = false
            }
        }
    }

    Scaffold(
        bottomBar = {
            val made = shown
            CreateBar(
                when (val n = made?.script?.slides?.size ?: 0) {
                    0 -> "No slides yet"
                    1 -> "1 slide"
                    else -> "$n slides"
                },
                if (made?.made == null) "Type or paste your script" else style.label, if (working) "Creating\u2026" else "Create",
                enabled = !working && made?.made != null, onCreate = ::create,
            )
        },
        topBar = {
            TopAppBar(
                title = { Text("Carousel from text") },
                navigationIcon = { PopIconButton(UiR.drawable.gt_arrow_back, "Back", onBack, modifier = Modifier.padding(start = 8.dp, end = 4.dp)) },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = text, onValueChange = { text = it.take(MOST_TEXT) },
                label = { Text("Your script") },
                placeholder = { Text("A title\n\nFirst point\nWhat to say about it\n\nSecond point\nWhat to say about it") },
                minLines = 7, maxLines = 12, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
                    val pasted = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    if (pasted.isBlank()) problem = "There's no text to paste. Copy your script first."
                    else {
                        problem = null
                        text = (if (text.isBlank()) pasted else text.trimEnd() + "\n\n" + pasted).take(MOST_TEXT)
                    }
                }) { Text("Paste") }
                if (text.isNotEmpty()) TextButton(onClick = { text = "" }) { Text("Clear") }
            }
            Text(
                "An empty line starts a new slide, and so does --- or \u201cSlide 2:\u201d. The first line of a slide is its heading. A part that starts \u201cCaption:\u201d becomes the caption.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }

            Text("Style", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextCarouselStyle.entries.forEach { s -> Choice(selected = s == style, onClick = { style = s }, label = { Text(s.label) }) }
            }
            Text("Slide shape", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CarouselAspect.entries.forEach { a -> Choice(selected = a == aspect, onClick = { aspect = a }, label = { Text(a.label) }) }
            }
            if (brand != null) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Use my Brand Kit", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Switch(checked = useBrand, onCheckedChange = { useBrand = it })
                }
            }
            val now = shown
            if (now != null && now.pictures.isNotEmpty()) {
                val shape = RoundedCornerShape(12.dp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    items(now.pictures.indices.toList()) { i ->
                        val p = now.pictures[i]
                        Box(Modifier.height(220.dp).width((220f * p.width / p.height).dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).popBorder(shape)) {
                            Image(p.asImageBitmap(), contentDescription = "Slide ${i + 1}", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
                slideWords(now).takeIf { it.isNotEmpty() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/** What to know about the slides as they'll be made. */
private fun slideWords(shown: Shown): String {
    val script = shown.script
    val crowded = shown.made?.crowded.orEmpty().map { it + 1 }
    return listOfNotNull(
        if (script.slides.size == 1) "1 slide so far, and a carousel needs 2, so an empty one is added." else null,
        if (script.leftOut == 0) null else "A carousel holds 20, so the last ${if (script.leftOut == 1) "part is" else "${script.leftOut} parts are"} left out.",
        when (crowded.size) {
            0 -> null
            1 -> "Slide ${crowded[0]} has a lot of words, so its text is small."
            else -> "Slides ${crowded.dropLast(1).joinToString(", ")} and ${crowded.last()} have a lot of words, so their text is small."
        },
        if (script.caption.isEmpty()) null else "The caption is kept for Export.",
    ).joinToString(" ")
}
