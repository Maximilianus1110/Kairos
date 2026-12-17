package de.kairos.mobile.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing

/**
 * Einheitliches Kairos-BottomSheet: dunkle erhöhte Surface (#1A2330), 20 dp obere Radien.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KairosBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        shape = KairosShapes.BottomSheet,
        containerColor = KairosColors.SurfaceElevated,
        contentColor = KairosColors.TextPrimary,
        scrimColor = KairosColors.Background.copy(alpha = 0.72f),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = KairosSpacing.Sm, bottom = KairosSpacing.Xs)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(KairosColors.Border)
            )
        },
        content = content
    )
}
