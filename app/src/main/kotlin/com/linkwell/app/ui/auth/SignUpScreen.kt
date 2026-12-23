package com.linkwell.app.ui.auth

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavKey

/** STUB (package A): "I'm new": 1. sign-up link, 2. username and password. Success switches to the signed-in stack by itself. Spec 4.1. */
@Composable
fun SignUpScreen(open: (NavKey) -> Unit, back: () -> Unit) = SignInScreen(open, back)
