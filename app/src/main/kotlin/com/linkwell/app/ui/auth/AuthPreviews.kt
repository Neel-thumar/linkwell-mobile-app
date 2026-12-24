package com.linkwell.app.ui.auth

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.linkwell.app.ui.components.DialogBody
import com.linkwell.app.ui.components.SheetBody
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.account.DifferentAccountException
import com.linkwell.core.account.Identity
import com.linkwell.core.hub.HubException

// Made-up people, drawn without a phone: see _context/design-system.md.

private val me = Identity("https://example.org", "d1", "LinkWell · Pixel 9", "", "priya", null)
private val fromWeb = me.copy(username = me.deviceName)

@Composable private fun Start(problem: String? = null, pairing: Boolean = false) = StartContent(pairing, problem, null, {}, {})
@Preview(widthDp = 360, heightDp = 760) @Composable fun StartLight() = LinkWellTheme(false, true) { Start() }
@Preview(widthDp = 360, heightDp = 760) @Composable fun StartDark() = LinkWellTheme(true, true) { Start(pairProblem(HubException.NotFound(""))) }
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable fun StartBig() = LinkWellTheme(false, true) { Start() }
@Preview(widthDp = 360, heightDp = 760) @Composable fun StartOpening() = LinkWellTheme(false, true) { Start(pairing = true) }

private fun signIn(fill: SignInForm.() -> Unit) = SignInForm().apply(fill)
private fun signUp(fill: SignUpForm.() -> Unit) = SignUpForm().apply(fill)
@Composable private fun SignIn(fill: SignInForm.() -> Unit = {}) = SignInContent(remember { signIn(fill) }, null, {}, {}, {})
@Preview(widthDp = 360, heightDp = 860) @Composable fun SignInLight() = LinkWellTheme(false, true) { SignIn() }
@Preview(widthDp = 360, heightDp = 860) @Composable fun SignInDark() = LinkWellTheme(true, true) { SignIn { typeUsername("priya"); typePassword("secret"); advanced = true } }
@Preview(widthDp = 360, heightDp = 1700, fontScale = 2f) @Composable fun SignInBig() = LinkWellTheme(false, true) { SignIn { complete() } }

@Composable private fun SignUp(fill: SignUpForm.() -> Unit = {}) = SignUpContent(remember { signUp(fill) }, null, {}, {}, {}, {}, {})
private fun SignUpForm.second() { typeLink("https://example.org/signup#hubi_x"); next() }
@Preview(widthDp = 360, heightDp = 700) @Composable fun SignUpLinkLight() = LinkWellTheme(false, true) { SignUp() }
@Preview(widthDp = 360, heightDp = 700) @Composable fun SignUpLinkWrong() = LinkWellTheme(true, true) { SignUp { typeLink("hello there"); next() } }
@Preview(widthDp = 360, heightDp = 760) @Composable fun SignUpNameLight() = LinkWellTheme(false, true) { SignUp { second(); typeUsername("priya") } }
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable fun SignUpLinkBig() = LinkWellTheme(false, true) { SignUp() }
@Preview(widthDp = 360, heightDp = 1500, fontScale = 2f) @Composable fun SignUpNameBig() = LinkWellTheme(false, true) { SignUp { second() } }

@Composable private fun Again(form: PasswordForm, busy: Boolean = false) = Box(Modifier.background(Color(0xFF777777)).padding(16.dp)) {
  DialogBody(SIGN_IN_AGAIN, { SignInAgainButtons(form, busy, {}, {}) }) { SignInAgainFields(form, busy, {}) }
}
@Preview(widthDp = 360) @Composable fun SignInAgainLight() = LinkWellTheme(false, true) { Again(PasswordForm(me)) }
@Preview(widthDp = 360) @Composable fun SignInAgainRefused() = LinkWellTheme(true, true) { Again(PasswordForm(me).apply { typePassword("x"); failed(HubException.Unauthorized("")) }) }
@Preview(widthDp = 360) @Composable fun SignInAgainOther() = LinkWellTheme(false, true) { Again(PasswordForm(me).apply { typePassword("x"); failed(DifferentAccountException()) }) }
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable fun SignInAgainBig() = LinkWellTheme(false, true) { Again(PasswordForm(fromWeb)) }

@Composable private fun Once(form: PasswordForm, busy: Boolean = false) = Box(Modifier.background(LinkWellTheme.colors.raised).padding(top = 24.dp)) {
  SheetBody("Enter your password once") { PasswordOnce(form, busy) {} }
}
@Preview(widthDp = 360) @Composable fun PasswordOnceLight() = LinkWellTheme(false, true) { Once(PasswordForm(me)) }
@Preview(widthDp = 360) @Composable fun PasswordOnceBusy() = LinkWellTheme(true, true) { Once(PasswordForm(me).apply { typePassword("secret") }, busy = true) }
@Preview(widthDp = 360, fontScale = 2f) @Composable fun PasswordOnceBig() = LinkWellTheme(false, true) { Once(PasswordForm(me)) }

@Composable private fun Unreadable(name: String?, canSignIn: Boolean, still: Boolean = false) = UnreadableContent(PasswordForm(name), canSignIn, still, trying = false, signingIn = false, onTry = {}, onSignIn = {}, onOther = {})
@Preview(widthDp = 360, heightDp = 760) @Composable fun UnreadableLight() = LinkWellTheme(false, true) { Unreadable("neel", true) }
@Preview(widthDp = 360, heightDp = 640) @Composable fun UnreadableWaitDark() = LinkWellTheme(true, true) { Unreadable(null, false, still = true) }
@Preview(widthDp = 360, heightDp = 1400, fontScale = 2f) @Composable fun UnreadableBig() = LinkWellTheme(false, true) { Unreadable(null, true) }
