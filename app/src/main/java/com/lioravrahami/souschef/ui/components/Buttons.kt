package com.lioravrahami.souschef.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.theme.SousTheme

/** What a button means; decides its colour. */
enum class ButtonRole {
    /** The one thing to do next. */
    PRIMARY,

    /** Everything else. */
    QUIET,

    /** Starts or concerns an experiment. */
    EXPERIMENT,

    /** Starts or stops a timer. */
    TIMER,

    /** Throws something away. */
    DANGER,
}

@Composable
private fun ButtonRole.colors(): ButtonColors {
    val scheme = MaterialTheme.colorScheme
    val accents = SousTheme.accents
    val (container, content) = when (this) {
        ButtonRole.PRIMARY -> scheme.primary to scheme.onPrimary
        ButtonRole.QUIET -> scheme.surfaceContainerHighest to scheme.onSurface
        ButtonRole.EXPERIMENT -> scheme.tertiary to scheme.onTertiary
        ButtonRole.TIMER -> accents.alarm to accents.onAlarm
        ButtonRole.DANGER -> scheme.error to scheme.onError
    }
    return ButtonDefaults.buttonColors(containerColor = container, contentColor = content)
}

/** A big, wide button; the normal button of this app. */
@Composable
fun BigButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: ButtonRole = ButtonRole.PRIMARY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    /** For several buttons side by side: less air inside. */
    tight: Boolean = false,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = role.colors(),
        shape = MaterialTheme.shapes.large,
        contentPadding = PaddingValues(horizontal = if (tight) 6.dp else 24.dp, vertical = 16.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp),
    ) { ButtonContent(text, icon, giant = false) }
}

/** Whether the phone stands on its side: much width, little height. */
@Composable
fun isOnItsSide(): Boolean = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

/** The giant button of the cooking pages: hit it with an elbow. [detail] is a smaller second line. */
@Composable
fun GiantButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    role: ButtonRole = ButtonRole.PRIMARY,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    detail: String? = null,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = role.colors(),
        shape = MaterialTheme.shapes.extraLarge,
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = if (isOnItsSide()) 10.dp else 20.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (isOnItsSide()) 88.dp else 120.dp),
    ) { ButtonContent(text, icon, giant = true, detail) }
}

@Composable
private fun ButtonContent(text: String, icon: ImageVector?, giant: Boolean, detail: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(if (giant) 44.dp else 30.dp))
            Spacer(Modifier.width(if (giant) 16.dp else 12.dp))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text,
                style = (if (giant) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleLarge).copy(lineBreak = LineBreak.Heading),
                textAlign = TextAlign.Center,
            )
            if (detail != null) Text(detail, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        }
    }
}

/** An icon that is still easy to hit: 64 dp. */
@Composable
fun BigIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    enabled: Boolean = true,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(64.dp)) {
        Icon(icon, contentDescription = description, tint = if (enabled) tint else tint.copy(alpha = 0.38f), modifier = Modifier.size(34.dp))
    }
}
