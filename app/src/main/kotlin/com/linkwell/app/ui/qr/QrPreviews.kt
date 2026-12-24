package com.linkwell.app.ui.qr

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.linkwell.app.ui.theme.LinkWellTheme
import com.linkwell.core.account.SignUpInvite
import com.linkwell.core.account.SignUpInvites

private const val SAMPLE = "linkwell://join?v=1&s=https%3A%2F%2Fexample.org&t=this-is-only-a-sample-token&k=sample-sample-sample-sample-sample&d=1"
private const val OFFLINE = "Couldn't connect. Check your internet, or try again in a minute."

@Composable private fun Person(frame: Frame, friend: String? = null) = PersonCode(frame, null, friend, null, {}, {}, {})
@Composable private fun Question(state: Join, busy: Boolean = false) = JoinContent(state, busy, null, {}, {}, {}, {}, {}, {})
private val priya = Join.Ask("Priya", null, approval = false, noKey = false, signedIn = true)

@Preview(widthDp = 360, heightDp = 760) @Composable fun PersonLight() = LinkWellTheme(false, true) { Person(Frame.Ready(SAMPLE)) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun PersonDark() = LinkWellTheme(true, true) { Person(Frame.Ready(SAMPLE), "Priya") }
@Preview(widthDp = 360, heightDp = 1000, fontScale = 2f) @Composable fun PersonBig() = LinkWellTheme(false, true) { Person(Frame.Ready(SAMPLE)) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun PersonMakingDark() = LinkWellTheme(true, true) { Person(Frame.Making) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun PersonOffline() = LinkWellTheme(false, true) { Person(Frame.Problem(OFFLINE)) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun GroupLight() = LinkWellTheme(false, true) { GroupCode("Goa trip", Frame.Ready(SAMPLE), null, 3, "Ravi", null, {}, {}, {}, {}) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun PairDark() = LinkWellTheme(true, true) { PairCode("Priya", Frame.Ready(SAMPLE), null, null, {}, {}, {}) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun PhoneLight() = LinkWellTheme(false, true) { PhoneCodeContent(Frame.Ready(SAMPLE.repeat(8)), 0, null, {}, {}) { CountdownLine(581) } }
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable fun PhoneExpiredBig() = LinkWellTheme(true, true) { PhoneCodeContent(Frame.Problem("This code is too old now.", "Make a new code"), 0, null, {}, {}) {} }
@Preview(widthDp = 360, heightDp = 640) @Composable fun JoinLight() = LinkWellTheme(false, true) { Question(priya) }
@Preview(widthDp = 360, heightDp = 640) @Composable fun JoinGroupDark() = LinkWellTheme(true, true) { Question(Join.Ask("Priya", "Goa trip", approval = false, noKey = true, signedIn = true), busy = true) }
@Preview(widthDp = 360, heightDp = 640) @Composable fun JoinSignedOut() = LinkWellTheme(false, true) { Question(priya.copy(signedIn = false)) }
@Preview(widthDp = 360, heightDp = 760, fontScale = 2f) @Composable fun JoinSignedOutBig() = LinkWellTheme(false, true) { Question(priya.copy(signedIn = false)) }
@Preview(widthDp = 360, heightDp = 640) @Composable fun JoinUsed() = LinkWellTheme(false, true) { Question(Join.Used) }

private fun invite(id: String, link: String? = "https://example.org/signup#hubi_0123456789abcdef0123456789abcdef.this-is-only-a-sample-token-0000000000000000") =
  SignUpInvite(id, "2026-12-24T09:05:00Z", "2026-12-31T09:05:00Z", "https://example.org", link)
private val someInvites = SignUpInvites(listOf(invite("a"), invite("b", null)), 5, 2)
@Composable private fun Invite(invites: SignUpInvites?, problem: String? = null, ending: String? = null) =
  InviteContent(invites, problem, ending != null, false, ending, {}, {}, {}, {}, {})
@Preview(widthDp = 360, heightDp = 760) @Composable fun InviteLight() = LinkWellTheme(false, true) { Invite(someInvites) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun InviteDark() = LinkWellTheme(true, true) { Invite(someInvites, ending = "b") }
@Preview(widthDp = 360, heightDp = 1160, fontScale = 2f) @Composable fun InviteBig() = LinkWellTheme(false, true) { Invite(someInvites) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun InviteNoneLeft() = LinkWellTheme(false, true) { Invite(SignUpInvites(listOf(invite("a")), 5, 0), inviteProblem(com.linkwell.core.hub.HubException.Conflict(""))) }
@Preview(widthDp = 360, heightDp = 760) @Composable fun InviteOffline() = LinkWellTheme(true, true) { Invite(null, OFFLINE) }
@Preview(widthDp = 360, heightDp = 860) @Composable fun InviteCodeLight() = LinkWellTheme(false, true) { InviteCode(invite("a"), {}, {}) }
@Preview(widthDp = 360, heightDp = 860) @Composable fun InviteCodeDark() = LinkWellTheme(true, true) { InviteCode(invite("a"), {}, {}) }
@Preview(widthDp = 360, heightDp = 1160, fontScale = 2f) @Composable fun InviteCodeBig() = LinkWellTheme(false, true) { InviteCode(invite("a"), {}, {}) }
