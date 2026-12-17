package de.kairos.mobile.ui.screens.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import de.kairos.mobile.R
import de.kairos.mobile.ui.components.KairosIconButton
import de.kairos.mobile.ui.components.KairosLogo
import de.kairos.mobile.ui.components.KairosPrimaryButton
import de.kairos.mobile.ui.theme.KairosColors
import de.kairos.mobile.ui.theme.KairosShapes
import de.kairos.mobile.ui.theme.KairosSpacing
import de.kairos.mobile.ui.theme.KairosTextStyles

/**
 * Start-Einrichtung zur einmaligen Hinterlegung des TMDB API Read Access Tokens.
 * Der Token wird über Android Keystore verschlüsselt auf dem Gerät gespeichert.
 */
@Composable
fun TmdbSetupScreen(
    isVerifying: Boolean,
    errorMessage: String?,
    onSubmitToken: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var tokenInput by rememberSaveable { mutableStateOf("") }
    var revealToken by rememberSaveable { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(KairosColors.Background)
    ) {
        // Dezenter Markenverlauf am oberen Rand
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            KairosColors.PrimaryDeep.copy(alpha = 0.24f),
                            KairosColors.Background
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = KairosSpacing.Lg, vertical = KairosSpacing.Xl),
            verticalArrangement = Arrangement.Center
        ) {
            KairosLogo(iconSize = 36.dp)

            Spacer(Modifier.height(KairosSpacing.Lg))

            Text(
                text = stringResource(R.string.setup_title),
                style = KairosTextStyles.Hero,
                color = KairosColors.TextPrimary
            )

            Spacer(Modifier.height(KairosSpacing.Xs))

            Text(
                text = stringResource(R.string.app_tagline),
                style = KairosTextStyles.CardTitle,
                color = KairosColors.PrimaryLight
            )

            Spacer(Modifier.height(KairosSpacing.Md))

            Text(
                text = stringResource(R.string.setup_subtitle),
                style = KairosTextStyles.Body,
                color = KairosColors.TextSecondary
            )

            Spacer(Modifier.height(KairosSpacing.Lg))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KairosShapes.Card)
                    .background(KairosColors.Surface)
                    .border(1.dp, KairosColors.Border, KairosShapes.Card)
                    .padding(KairosSpacing.Md),
                verticalArrangement = Arrangement.spacedBy(KairosSpacing.Sm)
            ) {
                Text(
                    text = stringResource(R.string.setup_token_label),
                    style = KairosTextStyles.CardTitle,
                    color = KairosColors.TextPrimary
                )

                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = !isVerifying,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.setup_token_placeholder),
                            style = KairosTextStyles.Body,
                            color = KairosColors.TextMuted
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Key,
                            contentDescription = null,
                            tint = KairosColors.TextMuted
                        )
                    },
                    trailingIcon = {
                        KairosIconButton(
                            icon = if (revealToken) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = stringResource(R.string.setup_token_label),
                            onClick = { revealToken = !revealToken }
                        )
                    },
                    visualTransformation = if (revealToken) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            if (tokenInput.isNotBlank() && !isVerifying) {
                                onSubmitToken(tokenInput.trim())
                            }
                        }
                    ),
                    shape = KairosShapes.Button,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = KairosColors.Primary,
                        unfocusedBorderColor = KairosColors.Border,
                        focusedContainerColor = KairosColors.SurfaceElevated,
                        unfocusedContainerColor = KairosColors.SurfaceElevated,
                        focusedTextColor = KairosColors.TextPrimary,
                        unfocusedTextColor = KairosColors.TextPrimary,
                        cursorColor = KairosColors.Primary
                    )
                )

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage,
                        style = KairosTextStyles.Metadata,
                        color = KairosColors.Error
                    )
                }

                Text(
                    text = stringResource(R.string.setup_hint),
                    style = KairosTextStyles.Metadata,
                    color = KairosColors.TextMuted
                )

                Spacer(Modifier.height(KairosSpacing.Xs))

                KairosPrimaryButton(
                    text = stringResource(
                        if (isVerifying) R.string.setup_verifying else R.string.setup_action_verify
                    ),
                    onClick = { onSubmitToken(tokenInput.trim()) },
                    enabled = tokenInput.isNotBlank(),
                    loading = isVerifying,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
