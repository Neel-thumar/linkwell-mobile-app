package com.linkwell.app.ui.components

import androidx.compose.runtime.Composable

/** Stands in for a screen of the redesign whose builder has not written it yet. Delete this file when nothing uses it. */
@Deprecated("Replace with the real screen")
@Composable
fun NotBuilt(title: String, back: () -> Unit) = LwScreen(title = title, back = back) { PageIntro("Not ready yet", "This page is being rebuilt.") }
