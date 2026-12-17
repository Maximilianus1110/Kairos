package de.kairos.mobile.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.kairos.mobile.R
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosFontFamily
import de.kairos.mobile.ui.theme.KairosSpacing

/**
 * Kairos-Markenzeichen: facettiertes Play-Dreieck im Cyan-Blau-Verlauf + Wortmarke.
 */
@Composable
fun KairosLogo(
    modifier: Modifier = Modifier,
    iconSize: Dp = 28.dp,
    showWordmark: Boolean = true
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KairosSpacing.Xs)
    ) {
        Image(
            painter = painterResource(id = R.drawable.ic_kairos_logo),
            contentDescription = if (showWordmark) null else stringResource(R.string.app_name),
            modifier = Modifier.size(iconSize)
        )
        if (showWordmark) {
            Text(
                text = stringResource(R.string.app_name),
                fontFamily = KairosFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 21.sp,
                letterSpacing = 0.4.sp,
                color = KairosColors.TextPrimary
            )
        }
    }
}
