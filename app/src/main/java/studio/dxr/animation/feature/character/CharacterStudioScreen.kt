package studio.dxr.animation.feature.character

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import studio.dxr.animation.character.BodyType
import studio.dxr.animation.character.BuiltInCharacterTemplates
import studio.dxr.animation.character.CharacterStyle
import studio.dxr.animation.character.CustomCharacterSpec
import studio.dxr.animation.character.FacialExpression
import studio.dxr.animation.character.FacialStructure
import studio.dxr.animation.character.HairStyle
import studio.dxr.animation.character.HumanToCharStage
import studio.dxr.animation.character.OutfitStyle
import studio.dxr.animation.character.ReadymadeCharacterTemplate
import studio.dxr.animation.human2char.CharacterDraft
import studio.dxr.animation.human2char.HumanToCharUiState
import studio.dxr.animation.recon3d.ReconUiState
import studio.dxr.animation.theme.DxrCyan
import studio.dxr.animation.theme.DxrInkPrimary
import studio.dxr.animation.theme.DxrMagenta
import studio.dxr.animation.theme.DxrPurple
import studio.dxr.animation.theme.DxrRed
import studio.dxr.animation.theme.DxrWarning
import studio.dxr.animation.ui.DxrBadgePill

@Composable
fun CharacterStudioScreen(
    selectedTabIndex: Int,
    selectedTemplateId: String?,
    selectedStyleFilter: CharacterStyle?,
    customSpec: CustomCharacterSpec,
    onSelectTab: (Int) -> Unit,
    onSelectStyleFilter: (CharacterStyle?) -> Unit,
    onSelectTemplate: (ReadymadeCharacterTemplate) -> Unit,
    onUpdateCustomSpec: (CustomCharacterSpec.() -> CustomCharacterSpec) -> Unit,
    modifier: Modifier = Modifier,
    humanToCharState: HumanToCharUiState = HumanToCharUiState(),
    humanToCharActions: HumanToCharActions = HumanToCharActions(),
    reconState: ReconUiState = ReconUiState(),
    reconActions: Recon3DActions = Recon3DActions(),
    latestPhase81Draft: CharacterDraft? = null,
) {
    val tabs = listOf(
        stringResource(R.string.character_tab_readymade),
        stringResource(R.string.character_tab_custom),
        stringResource(R.string.character_tab_human2char),
        stringResource(R.string.character_tab_recon3d),
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 960.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.nav_character_studio),
                        style = MaterialTheme.typography.headlineMedium,
                        color = DxrInkPrimary,
                    )
                    Text(
                        text = "Spec builder, 2D cutout AI & 3D character reconstruction",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DxrBadgePill(text = "Phase 8.2 AI", accent = DxrCyan)
            }

            // Segmented tab bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                tabs.forEachIndexed { idx, label ->
                    val selected = idx == selectedTabIndex
                    Surface(
                        onClick = { onSelectTab(idx) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        border = if (selected) BorderStroke(1.dp, DxrRed) else null,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("character_tab_$idx"),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                        }
                    }
                }
            }

            when (selectedTabIndex) {
                0 -> ReadymadeCharactersSection(
                    selectedTemplateId = selectedTemplateId,
                    selectedStyleFilter = selectedStyleFilter,
                    onSelectStyleFilter = onSelectStyleFilter,
                    onSelectTemplate = onSelectTemplate,
                )
                1 -> CustomCharacterSection(
                    spec = customSpec,
                    onUpdate = onUpdateCustomSpec,
                )
                2 -> HumanToCharacterScreen(
                    state = humanToCharState,
                    actions = humanToCharActions,
                )
                else -> Reconstruction3DScreen(
                    state = reconState,
                    actions = reconActions,
                    latestPhase81Draft = latestPhase81Draft,
                )
            }
        }
    }
}

@Composable
private fun ReadymadeCharactersSection(
    selectedTemplateId: String?,
    selectedStyleFilter: CharacterStyle?,
    onSelectStyleFilter: (CharacterStyle?) -> Unit,
    onSelectTemplate: (ReadymadeCharacterTemplate) -> Unit,
) {
    val filtered = if (selectedStyleFilter == null) {
        BuiltInCharacterTemplates
    } else {
        BuiltInCharacterTemplates.filter { it.style == selectedStyleFilter }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            StyleChip("All Styles", selectedStyleFilter == null) { onSelectStyleFilter(null) }
            CharacterStyle.entries.forEach { style ->
                StyleChip(style.label, selectedStyleFilter == style) { onSelectStyleFilter(style) }
            }
        }

        filtered.forEach { template ->
            val selected = template.id == selectedTemplateId
            Surface(
                onClick = { onSelectTemplate(template) },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(
                    1.dp,
                    if (selected) DxrMagenta else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(template.primaryHex), Color(template.accentHex)),
                                ),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = template.name.take(2).uppercase(),
                            style = MaterialTheme.typography.titleLarge,
                            color = DxrInkPrimary,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = template.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = DxrInkPrimary,
                            )
                            DxrBadgePill(text = template.style.label, accent = Color(template.accentHex))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${template.bodyType.label} • ${template.facialStructure.label} face • ${template.hairStyle.label}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Outfit: ${template.outfitStyle.label} (Template spec)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomCharacterSection(
    spec: CustomCharacterSpec,
    onUpdate: (CustomCharacterSpec.() -> CustomCharacterSpec) -> Unit,
) {
    val outfitPalette = listOf(0xFFFF1E3C, 0xFFE0119D, 0xFF00E5FF, 0xFF8B5CF6, 0xFF2DD4BF, 0xFF2B2B3A)
    val hairPalette = listOf(0xFF1E1E28, 0xFF4A3123, 0xFFC08A48, 0xFF9F1239, 0xFF6D28D9, 0xFFE2E8F0)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Stylized silhouette schematic preview driven by real spec selections
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 96.dp, height = 132.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.verticalGradient(listOf(Color(0xFF151226), Color(0xFF0C0C12))),
                        )
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                        val cx = size.width / 2f
                        // Subtle rim halo
                        drawCircle(
                            color = Color(spec.accentColorHex).copy(alpha = 0.22f),
                            radius = size.minDimension * 0.48f,
                            center = Offset(cx, size.height * 0.3f),
                        )
                        // Hair cap
                        drawCircle(
                            color = Color(spec.hairColorHex),
                            radius = size.minDimension * 0.26f,
                            center = Offset(cx, size.height * 0.2f),
                        )
                        // Head
                        drawCircle(
                            color = Color(spec.skinToneHex),
                            radius = size.minDimension * 0.20f,
                            center = Offset(cx, size.height * 0.23f),
                        )
                        // Body width based on BodyType
                        val torsoW = when (spec.bodyType) {
                            BodyType.SLIM -> size.width * 0.46f
                            BodyType.ATHLETIC -> size.width * 0.56f
                            BodyType.AVERAGE -> size.width * 0.54f
                            BodyType.BROAD -> size.width * 0.68f
                            BodyType.COMPACT -> size.width * 0.60f
                        }
                        drawRoundRect(
                            color = Color(spec.outfitColorHex),
                            topLeft = Offset(cx - torsoW / 2f, size.height * 0.44f),
                            size = Size(torsoW, size.height * 0.44f),
                            cornerRadius = CornerRadius(12f, 12f),
                        )
                        // Accent stripe
                        drawRoundRect(
                            color = Color(spec.accentColorHex),
                            topLeft = Offset(cx - 4f, size.height * 0.48f),
                            size = Size(8f, size.height * 0.36f),
                            cornerRadius = CornerRadius(4f, 4f),
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = spec.name.ifBlank { "Unnamed Character" },
                        style = MaterialTheme.typography.titleLarge,
                        color = DxrInkPrimary,
                    )
                    Text(
                        text = "Style: ${spec.style.label} • ${spec.bodyType.label}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DxrCyan,
                    )
                    Text(
                        text = "Face: ${spec.facialStructure.label} • ${spec.expression.label}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "${spec.hairStyle.label} • ${spec.outfitStyle.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    DxrBadgePill(text = "Schematic Spec Preview", accent = DxrWarning)
                }
            }
        }

        OutlinedTextField(
            value = spec.name,
            onValueChange = { onUpdate { copy(name = it) } },
            label = { Text("Character Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OptionRow("Style Inspiration", CharacterStyle.entries.map { it to it.label }, spec.style) { s ->
            onUpdate { copy(style = s) }
        }
        OptionRow("Body Type", BodyType.entries.map { it to it.label }, spec.bodyType) { b ->
            onUpdate { copy(bodyType = b) }
        }
        OptionRow("Facial Structure", FacialStructure.entries.map { it to it.label }, spec.facialStructure) { f ->
            onUpdate { copy(facialStructure = f) }
        }
        OptionRow("Hairstyle", HairStyle.entries.map { it to it.label }, spec.hairStyle) { h ->
            onUpdate { copy(hairStyle = h) }
        }
        OptionRow("Outfit", OutfitStyle.entries.map { it to it.label }, spec.outfitStyle) { o ->
            onUpdate { copy(outfitStyle = o) }
        }
        OptionRow("Expression", FacialExpression.entries.map { it to it.label }, spec.expression) { e ->
            onUpdate { copy(expression = e) }
        }

        ColorSwatchRow("Outfit Color", outfitPalette, spec.outfitColorHex) { hex ->
            onUpdate { copy(outfitColorHex = hex) }
        }
        ColorSwatchRow("Hair Color", hairPalette, spec.hairColorHex) { hex ->
            onUpdate { copy(hairColorHex = hex) }
        }
    }
}

@Composable
private fun HumanToCharacterSection() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = DxrPurple.copy(alpha = 0.14f),
            border = BorderStroke(1.dp, DxrPurple.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = null,
                    tint = DxrCyan,
                    modifier = Modifier.size(22.dp),
                )
                Column {
                    Text(
                        text = "Architecture Foundation Only — Privacy First",
                        style = MaterialTheme.typography.titleMedium,
                        color = DxrInkPrimary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.character_foundation_notice),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        HumanToCharStage.entries.forEach { stage ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${stage.order}",
                            style = MaterialTheme.typography.labelSmall,
                            color = DxrCyan,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stage.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = DxrInkPrimary,
                        )
                        Text(
                            text = stage.summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Contract prepared for future phase",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StyleChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (selected) DxrMagenta else MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.height(48.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun <T> OptionRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            options.forEach { (item, label) ->
                val isSelected = item == selected
                Surface(
                    onClick = { onSelect(item) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, if (isSelected) DxrRed else MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.height(48.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) DxrInkPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColorSwatchRow(
    title: String,
    colors: List<Long>,
    selectedHex: Long,
    onSelect: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            colors.forEach { hex ->
                val selected = hex == selectedHex
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) DxrCyan else MaterialTheme.colorScheme.outline,
                            shape = CircleShape,
                        )
                        .padding(4.dp)
                        .clip(CircleShape)
                        .background(Color(hex))
                        .clickable { onSelect(hex) },
                )
            }
        }
    }
}
