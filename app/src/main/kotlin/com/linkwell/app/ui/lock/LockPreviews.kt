package com.linkwell.app.ui.lock

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.linkwell.app.ui.theme.LinkWellTheme

@Preview(widthDp = 360, heightDp = 700) @Composable fun LockLight() = LinkWellTheme(false, true) { LockedContent {} }
@Preview(widthDp = 360, heightDp = 700) @Composable fun LockDark() = LinkWellTheme(true, true) { LockedContent(LockedCall.Ringing) {} }
@Preview(widthDp = 360, heightDp = 700, fontScale = 2f) @Composable fun LockBig() = LinkWellTheme(false, true) { LockedContent(LockedCall.On) {} }
