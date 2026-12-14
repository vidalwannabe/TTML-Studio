package com.vidal.ttmldownloader.ui.download

import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vidal.ttmldownloader.R

/**
 * Botão conectado "Copy content" (prancheta), pensado para ir imediatamente à direita de
 * qualquer botão Download no padrão M3 Expressive (lado esquerdo reto/6dp, lado direito circular).
 * Usa [MaterialTheme.colorScheme.tertiaryContainer] e deslocamento óptico de -1.5 dp para compensar
 * a assimetria do formato conectado.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CopyContentButton(
    onClick: () -> Unit,
    height: Dp = 56.dp,
    width: Dp = height,
    iconSize: Dp = 20.dp,
    contentDescription: String = "Download and copy lyrics",
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val view = LocalView.current
    val trailing = ButtonGroupDefaults.connectedTrailingButtonShapes()
    Button(
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        },
        shapes = ButtonDefaults.shapes(shape = trailing.shape, pressedShape = trailing.pressedShape),
        colors = ButtonDefaults.buttonColors(
            containerColor = colors.tertiaryContainer,
            contentColor = colors.onTertiaryContainer,
        ),
        contentPadding = PaddingValues(0.dp),
        modifier = modifier
            .width(width)
            .height(height)
            .semantics { this.contentDescription = contentDescription },
    ) {
        Icon(
            painterResource(R.drawable.ic_clipboard),
            contentDescription = null,
            modifier = Modifier.size(iconSize).offset(x = (-1.5).dp),
        )
    }
}

@Composable
internal fun CopyAction(visible: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
            expandFrom = Alignment.Start) + fadeIn(tween(140)),
        exit = shrinkHorizontally(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMedium),
            shrinkTowards = Alignment.Start) + fadeOut(tween(90)),
    ) {
        Row {
            Spacer(Modifier.width(2.dp))
            CopyContentButton(onClick, height = if (compact) 48.dp else 56.dp,
                iconSize = if (compact) 20.dp else 22.dp)
        }
    }
}
