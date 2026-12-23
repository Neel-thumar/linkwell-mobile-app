package com.linkwell.app.ui.auth

import androidx.compose.runtime.Composable
import androidx.navigation3.runtime.NavKey

/**
 * STUB (package A): the first screen, signed out. One decision: "I'm new" (SignUpKey) or "I already use LinkWell" (SignInKey);
 * small: scan a code (rememberCodeScanner), AI agent (AgentRoomsKey). Spec 4.1. Until then the old sign-in screen.
 */
@Composable
fun StartScreen(open: (NavKey) -> Unit) = SignInScreen(open, back = {})
