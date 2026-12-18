package de.kairos.mobile.ui.screens.home

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.kairos.mobile.R
import de.kairos.mobile.ui.components.KairosBottomSheet
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles
import de.kairos.shared.model.HomeSectionId

@StringRes
fun HomeSectionId.labelRes(): Int = when (this) {
    HomeSectionId.CONTINUE_WATCHING -> R.string.home_section_continue
    HomeSectionId.RECOMMENDATIONS -> R.string.home_section_recommendations
    HomeSectionId.POPULAR_MOVIES -> R.string.home_section_popular
    HomeSectionId.NEW_MOVIES -> R.string.home_section_new
    HomeSectionId.POPULAR_SERIES -> R.string.home_section_series_popular
    HomeSectionId.ANIME -> R.string.home_section_anime
    HomeSectionId.DOCS -> R.string.home_section_docs
    HomeSectionId.ACTION -> R.string.home_section_action
    HomeSectionId.SCIFI -> R.string.home_section_scifi
    HomeSectionId.TOP_RATED_MOVIES -> R.string.home_section_top_movies
    HomeSectionId.TOP_RATED_SERIES -> R.string.home_section_top_series
    HomeSectionId.COMEDY -> R.string.home_section_comedy
    HomeSectionId.THRILLER -> R.string.home_section_thriller
    HomeSectionId.HORROR -> R.string.home_section_horror
    HomeSectionId.DRAMA -> R.string.home_section_drama
    HomeSectionId.FAMILY -> R.string.home_section_family
}

/**
 * Bottom-Sheet zum Ein-/Ausblenden und Umsortieren der Startseiten-Kategorien.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeCategoriesSheet(
    order: List<HomeSectionId>,
    hidden: Set<HomeSectionId>,
    onToggleVisible: (HomeSectionId, Boolean) -> Unit,
    onMove: (HomeSectionId, Int) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    KairosBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KairosSpacing.Md)
                .padding(bottom = KairosSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.home_edit_categories),
                    style = KairosTextStyles.SectionTitle,
                    color = KairosColors.TextPrimary
                )
                TextButton(onClick = onReset) {
                    Text(
                        text = stringResource(R.string.home_edit_reset),
                        style = KairosTextStyles.Button,
                        color = KairosColors.Primary
                    )
                }
            }

            Text(
                text = stringResource(R.string.home_edit_categories_hint),
                style = KairosTextStyles.Metadata,
                color = KairosColors.TextSecondary
            )

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                contentPadding = PaddingValues(vertical = KairosSpacing.Xxs),
                verticalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
            ) {
                itemsIndexed(order, key = { _, section -> section.name }) { index, section ->
                    val visible = section !in hidden
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(KairosShapes.Card)
                            .background(KairosColors.Surface)
                            .border(
                                1.dp,
                                if (visible) KairosColors.Border else KairosColors.Border.copy(alpha = 0.45f),
                                KairosShapes.Card
                            )
                            .clickable { onToggleVisible(section, !visible) }
                            .padding(start = KairosSpacing.Md, end = KairosSpacing.Xs, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
                    ) {
                        Text(
                            text = stringResource(section.labelRes()),
                            style = KairosTextStyles.CardTitle,
                            color = if (visible) KairosColors.TextPrimary else KairosColors.TextMuted,
                            modifier = Modifier.weight(1f)
                        )

                        KairosIconButton(
                            icon = Icons.Outlined.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.home_move_up),
                            enabled = index > 0,
                            onClick = { onMove(section, -1) },
                            modifier = Modifier.size(40.dp)
                        )

                        KairosIconButton(
                            icon = Icons.Outlined.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.home_move_down),
                            enabled = index < order.lastIndex,
                            onClick = { onMove(section, 1) },
                            modifier = Modifier.size(40.dp)
                        )

                        Switch(
                            checked = visible,
                            onCheckedChange = { onToggleVisible(section, it) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = KairosColors.TextPrimary,
                                checkedTrackColor = KairosColors.Primary,
                                uncheckedThumbColor = KairosColors.TextSecondary,
                                uncheckedTrackColor = KairosColors.SurfaceElevated,
                                uncheckedBorderColor = KairosColors.Border
                            )
                        )
                    }
                }
            }
        }
    }
}
