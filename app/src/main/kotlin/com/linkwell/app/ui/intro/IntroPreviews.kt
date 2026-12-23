package com.linkwell.app.ui.intro

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.linkwell.app.ui.theme.LinkWellTheme

// Rendered without a device by `android --no-metrics preview` (agents check the look this way).

@Preview(widthDp = 360, heightDp = 780) @Composable fun Launch() = LinkWellTheme(false) { LaunchAnimation {} }
