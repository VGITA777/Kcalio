package com.kcalio.app.ui.theme

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kcalio.app.R

@Composable
private fun AdaptiveIconSample(
    size: Dp,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    // Android adaptive icon masks show the center 72/108 (66.7%) viewport, so scaling the 108dp
    // vector by 1.5x inside the masked container reproduces the exact launcher crop.
    Box(
        modifier = modifier
            .size(size)
            .clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        val fullCanvas = size * 1.5f
        Image(
            painter = painterResource(R.drawable.ic_launcher_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(fullCanvas),
        )
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = "Kcalio launcher icon",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(fullCanvas),
        )
    }
}

@Composable
private fun ThemedMonochromeIconSample(
    size: Dp,
    dark: Boolean,
    modifier: Modifier = Modifier,
) {
    val bgColor = if (dark) SagePrimaryContainerDark else SagePrimaryContainerLight
    val fgColor = if (dark) OnSagePrimaryContainerDark else SagePrimaryLight
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_launcher_monochrome),
            contentDescription = "Kcalio themed monochrome icon",
            tint = fgColor,
            modifier = Modifier.size(size * 1.5f),
        )
    }
}

@Preview(name = "Kcalio Launcher Icon Showcase", widthDp = 420, heightDp = 360, showBackground = true)
@Composable
private fun KcalioLauncherIconShowcasePreview() {
    KcalioTheme(darkTheme = false, dynamicColor = false) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "Kcalio Adaptive Launcher Icon",
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AdaptiveIconSample(size = 88.dp, shape = CircleShape)
                        Text("Circle", style = MaterialTheme.typography.labelSmall)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AdaptiveIconSample(size = 88.dp, shape = RoundedCornerShape(24.dp))
                        Text("Squircle", style = MaterialTheme.typography.labelSmall)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AdaptiveIconSample(size = 48.dp, shape = CircleShape)
                        Text("48dp", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThemedMonochromeIconSample(size = 76.dp, dark = false)
                        Text("Themed Light", style = MaterialTheme.typography.labelSmall)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ThemedMonochromeIconSample(size = 76.dp, dark = true)
                        Text("Themed Dark", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
