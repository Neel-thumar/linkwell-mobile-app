package com.linkwell.app.ui.intro

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.SkeletonChatRow
import com.linkwell.app.ui.components.shimmerBrush
import com.linkwell.app.ui.theme.LinkWellTheme

// Rendered without a device by `android --no-metrics preview` (agents check the look this way).

@Preview(name = "Welcome light", widthDp = 360, heightDp = 780, showBackground = true)
@Composable private fun WelcomeLight() = LinkWellTheme(darkTheme = false) { WelcomeScreen {} }

@Preview(name = "Welcome dark", widthDp = 360, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable private fun WelcomeDark() = LinkWellTheme(darkTheme = true) { WelcomeScreen {} }

@Preview(name = "Launch", widthDp = 360, heightDp = 780)
@Composable private fun LaunchPreview() = LinkWellTheme { LaunchAnimation {} }

@Preview(name = "Skeleton", widthDp = 360, heightDp = 400, showBackground = true)
@Composable private fun SkeletonPreview() = LinkWellTheme(darkTheme = false) {
  Column(Modifier.background(MaterialTheme.colorScheme.background)) { val b = shimmerBrush(); listOf(150, 110, 170).forEach { SkeletonChatRow(b, it.dp) } }
}
