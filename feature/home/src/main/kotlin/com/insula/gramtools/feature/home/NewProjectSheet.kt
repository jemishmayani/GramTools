package com.insula.gramtools.feature.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.insula.gramtools.core.model.CanvasFormat
import com.insula.gramtools.core.model.CarouselAspect
import com.insula.gramtools.core.model.NewProjects
import com.insula.gramtools.core.model.Project
import com.insula.gramtools.core.ui.GtIconButton
import com.insula.gramtools.core.ui.R as UiR

private enum class Mode { FORMATS, CAROUSEL, CUSTOM }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewProjectSheet(onDismiss: () -> Unit, onCreate: (Project) -> Unit) {
    var mode by rememberSaveable { mutableStateOf(Mode.FORMATS) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding().imePadding()) {
            when (mode) {
                Mode.FORMATS -> FormatGrid(
                    onFormat = { onCreate(NewProjects.format(it, System.currentTimeMillis())) },
                    onCarousel = { mode = Mode.CAROUSEL },
                    onCustom = { mode = Mode.CUSTOM },
                )
                Mode.CAROUSEL -> CarouselOptions(onBack = { mode = Mode.FORMATS }, onCreate = onCreate)
                Mode.CUSTOM -> CustomOptions(onBack = { mode = Mode.FORMATS }, onCreate = onCreate)
            }
        }
    }
}

@Composable
private fun FormatGrid(onFormat: (CanvasFormat) -> Unit, onCarousel: () -> Unit, onCustom: () -> Unit) {
    val tiles: List<Triple<Int, String, () -> Unit>> = listOf(
        Triple(UiR.drawable.gt_crop_square, "1:1") { onFormat(CanvasFormat.SQUARE) },
        Triple(UiR.drawable.gt_crop_portrait, "4:5") { onFormat(CanvasFormat.PORTRAIT) },
        Triple(UiR.drawable.gt_crop_portrait, "3:4") { onFormat(CanvasFormat.PORTRAIT_3_4) },
        Triple(UiR.drawable.gt_crop_landscape, "1.91:1") { onFormat(CanvasFormat.LANDSCAPE) },
        Triple(UiR.drawable.gt_smartphone, "Story") { onFormat(CanvasFormat.STORY) },
        Triple(UiR.drawable.gt_movie, "Reel") { onFormat(CanvasFormat.REEL) },
        Triple(UiR.drawable.gt_view_carousel, "Carousel", onCarousel),
        Triple(UiR.drawable.gt_aspect_ratio, "Custom", onCustom),
    )
    tiles.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { (icon, label, action) -> FormatTile(icon, label, action, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun FormatTile(@DrawableRes icon: Int, label: String, onClick: () -> Unit, modifier: Modifier) {
    OutlinedCard(onClick = onClick, modifier = modifier, border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant)) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(painterResource(icon), contentDescription = null, Modifier.size(28.dp))
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun SheetHeader(title: String, onBack: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        GtIconButton(UiR.drawable.gt_arrow_back, "Back", onBack)
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun CarouselOptions(onBack: () -> Unit, onCreate: (Project) -> Unit) {
    var aspect by rememberSaveable { mutableStateOf(CarouselAspect.PORTRAIT) }
    var slides by rememberSaveable { mutableIntStateOf(3) }
    SheetHeader("Carousel", onBack)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CarouselAspect.entries.forEach { a ->
            FilterChip(selected = a == aspect, onClick = { aspect = a }, label = { Text(a.label) })
        }
    }
    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        GtIconButton(UiR.drawable.gt_remove, "Fewer slides", { slides-- }, enabled = slides > NewProjects.MIN_SLIDES)
        Text("$slides slides", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(96.dp).padding(horizontal = 8.dp))
        GtIconButton(UiR.drawable.gt_add, "More slides", { slides++ }, enabled = slides < NewProjects.MAX_SLIDES)
    }
    Spacer(Modifier.height(16.dp))
    Button(
        onClick = { onCreate(NewProjects.carousel(aspect, slides, System.currentTimeMillis())) },
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Create") }
}

@Composable
private fun CustomOptions(onBack: () -> Unit, onCreate: (Project) -> Unit) {
    var width by rememberSaveable { mutableStateOf("1080") }
    var height by rememberSaveable { mutableStateOf("1080") }
    val range = NewProjects.MIN_CUSTOM_PX..NewProjects.MAX_CUSTOM_PX
    val w = width.toIntOrNull()
    val h = height.toIntOrNull()
    val valid = w != null && h != null && w in range && h in range
    SheetHeader("Custom size", onBack)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SizeField("Width", width, { width = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f))
        SizeField("Height", height, { height = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f))
    }
    Text(
        "${range.first}–${range.last} px",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp),
    )
    Spacer(Modifier.height(16.dp))
    Button(
        onClick = { onCreate(NewProjects.custom(w!!, h!!, System.currentTimeMillis())) },
        enabled = valid,
        modifier = Modifier.fillMaxWidth(),
    ) { Text("Create") }
}

@Composable
private fun SizeField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
